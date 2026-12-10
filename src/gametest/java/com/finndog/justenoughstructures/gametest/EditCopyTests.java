package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Live copy in edit plots: a block changed in one copy of a piece shows in every other copy of the
 * same template and palette by the next tick, turned and mirrored as that copy is, and counts as one
 * change, however many copies show it.
 */
public final class EditCopyTests {
    private static final ResourceLocation VILLAGE = Ids.parse("village_plains");
    private static final ResourceLocation BASTION = Ids.parse("bastion_remnant");
    /** Ticks given for a change to reach the other copies: it's copied at the end of the tick it's made in. */
    private static final int COPY_TICKS = 2;
    /** The flags the edit tests place with: no shape updates, so only the block set changes. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private EditCopyTests() {
    }

    /** One spot of a template, and the world spot it is in each copy that owns it there, and in each that doesn't. */
    private record Target(PlacedStructure.Piece edited, BlockPos local, List<PlacedStructure.Piece> owning, List<BlockPos> owned,
                          List<BlockPos> notOwned) {
    }

    /**
     * In the plains village, a stair set in one copy of a piece shows in the others, facing the way that
     * copy's turn gives it, with copies turned differently from each other where the layout has them;
     * the bar counts it once, a save keeps one change, and a second save finds nothing new.
     */
    public static void editChangesShowInEveryCopy(GameTestHelper helper) {
        copies(helper, VILLAGE, false);
    }

    /**
     * In the bastion, whose pieces overlap: a change copies only into the copies that own the spot, and a
     * copy where another piece fills that spot keeps that piece's block.
     */
    public static void editOverlapsAreNotCopied(GameTestHelper helper) {
        copies(helper, BASTION, true);
    }

    /**
     * The structure placed in the edit plot, or null while it's being placed. Each placing takes real time,
     * while game test servers can run ticks as fast as they can, so the whole timeout could pass in a few
     * seconds. Each tick spent waiting is held to a twentieth of a second, so the wait is real time on every
     * build.
     */
    private static PlacedStructure placedInRealTime(ResourceLocation structure) {
        PlacedStructure placed = EditSessions.placed(structure);
        if (placed == null) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return placed;
    }

    private static void copies(GameTestHelper helper, ResourceLocation structure, boolean overlap) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-copy"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        BlockPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        Runnable after = () -> {
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.load();
            ServerConfig.set(before);
        };
        EditSessions.Result entered = EditSessions.enter(player, structure);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + structure + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        Target[] target = {null};
        BlockState[] set = {null};
        BlockState[] hidden = {null};
        long[] editedAt = {-1};
        boolean[] done = {false};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            if (done[0]) {
                return;
            }
            PlacedStructure placed = placedInRealTime(structure);
            helper.assertTrue(placed != null, structure + " isn't placed yet");
            if (target[0] == null) {
                Target t = find(placed, level, overlap);
                if (t == null) {
                    failed[0] = "no template in " + structure + " has a spot to test: "
                            + (overlap ? "owned in two copies and by another piece in a third" : "owned in two copies")
                            + " (" + placed.pieces().size() + " pieces, " + copyCounts(placed) + ")";
                    after.run();
                    helper.fail(failed[0]);
                    return;
                }
                target[0] = t;
                hidden[0] = t.notOwned().isEmpty() ? null : level.getBlockState(t.notOwned().get(0));
                // A stair facing north, straight: every turn and mirror gives it another facing.
                set[0] = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH);
                level.setBlock(t.owned().get(0), set[0], FLAGS);
                editedAt[0] = level.getGameTime();
                JustEnoughStructures.LOGGER.info("Live copy test: set {} in {} at {} ({} copies own the spot, rotations {}, {} don't)",
                        set[0], t.edited().template().id(), t.local().toShortString(), t.owning().size(),
                        t.owning().stream().map(piece -> piece.settings().getRotation()).toList(), t.notOwned().size());
            }
            helper.assertTrue(level.getGameTime() - editedAt[0] >= COPY_TICKS, "waiting for the change to be copied");
            try {
                check(helper, level, player, placed, target[0], set[0], hidden[0]);
                done[0] = true;
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                throw e;
            } finally {
                after.run();
            }
        });
    }

    private static void check(GameTestHelper helper, ServerLevel level, ServerPlayer player, PlacedStructure placed, Target target,
                              BlockState set, BlockState hidden) {
        StructurePlaceSettings edited = target.edited().settings();
        BlockState template = set.rotate(inverse(edited.getRotation())).mirror(edited.getMirror());
        List<String> wrong = new ArrayList<>();
        for (int i = 1; i < target.owning().size(); i++) {
            StructurePlaceSettings settings = target.owning().get(i).settings();
            BlockState expected = template.mirror(settings.getMirror()).rotate(settings.getRotation());
            BlockState here = level.getBlockState(target.owned().get(i));
            if (!here.equals(expected)) {
                wrong.add(target.owned().get(i).toShortString() + " (turned " + settings.getRotation() + ", mirrored " + settings.getMirror()
                        + ") holds " + here + ", not " + expected);
            }
        }
        helper.assertTrue(wrong.isEmpty(), "the change wasn't copied to " + wrong.size() + " of " + (target.owning().size() - 1)
                + " other copies: " + String.join("; ", wrong));
        if (hidden != null) {
            BlockState here = level.getBlockState(target.notOwned().get(0));
            helper.assertTrue(here.equals(hidden), "a copy where another piece fills the spot was changed: "
                    + target.notOwned().get(0).toShortString() + " holds " + here + ", was " + hidden);
        }
        int unsaved = placed.unsaved(level, false);
        helper.assertTrue(unsaved == 1, "one change shown in " + target.owning().size() + " copies counts as " + unsaved + " unsaved, not 1");
        EditSessions.Saved saved = EditSessions.save(player);
        helper.assertTrue(saved.done(), "the save failed: " + saved.message().getString());
        Object[] args = ((TranslatableContents) saved.message().getContents()).getArgs();
        helper.assertTrue(args.length > 0 && "1".equals(String.valueOf(args[0])), "a save of one change in every copy says " + saved.message().getString());
        BlockPatches.Patch patch = BlockPatches.find(target.edited().template().id(), target.edited().palette(), target.local());
        helper.assertTrue(patch != null && template.equals(patch.block()), "the saved change at " + target.local().toShortString() + " is " + patch
                + ", not " + template);
        EditSessions.Saved again = EditSessions.save(player);
        helper.assertTrue(!again.done(), "a second save found something new: " + again.message().getString());
    }

    /** How many templates are placed how many times, for a failure's message: {2=5, 3=1}. */
    private static Map<Integer, Integer> copyCounts(PlacedStructure placed) {
        Map<String, Integer> copies = new LinkedHashMap<>();
        for (PlacedStructure.Piece piece : placed.pieces()) {
            copies.merge(piece.template().id() + "#" + piece.palette(), 1, Integer::sum);
        }
        Map<Integer, Integer> counts = new TreeMap<>();
        copies.values().forEach(n -> counts.merge(n, 1, Integer::sum));
        return counts;
    }

    /**
     * A template spot to change: one with a block (not air, a jigsaw or a block entity) owned by at least
     * two copies of one template and palette, preferring copies turned differently. For {@code overlap},
     * one also owned by another piece, or built by code, in a third copy: there the spot may also be air
     * or left empty in the template, as one piece mostly reaches into another where the other is empty.
     */
    private static Target find(PlacedStructure placed, ServerLevel level, boolean overlap) {
        Map<String, List<PlacedStructure.Piece>> groups = new LinkedHashMap<>();
        for (PlacedStructure.Piece piece : placed.pieces()) {
            groups.computeIfAbsent(piece.template().id() + "#" + piece.palette(), key -> new ArrayList<>()).add(piece);
        }
        Target best = null;
        for (List<PlacedStructure.Piece> copies : groups.values()) {
            if (copies.size() < (overlap ? 3 : 2)) {
                continue;
            }
            Map<BlockPos, BlockState> spots = new LinkedHashMap<>();
            if (overlap) {
                Vec3i size = copies.get(0).template().template().getSize();
                BlockPos.betweenClosed(0, 0, 0, size.getX() - 1, size.getY() - 1, size.getZ() - 1)
                        .forEach(local -> spots.put(local.immutable(), Blocks.STRUCTURE_VOID.defaultBlockState()));
            }
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(copies.get(0))) {
                spots.put(info.pos(), info.state());
            }
            for (Map.Entry<BlockPos, BlockState> entry : spots.entrySet()) {
                BlockState state = entry.getValue();
                if (state.isAir() && !overlap || state.is(Blocks.JIGSAW) || state.hasBlockEntity() || state.is(Blocks.OAK_STAIRS)) {
                    continue;
                }
                List<PlacedStructure.Piece> owning = new ArrayList<>();
                List<BlockPos> owned = new ArrayList<>();
                List<BlockPos> notOwned = new ArrayList<>();
                for (PlacedStructure.Piece copy : copies) {
                    BlockPos world = StructureTemplate.calculateRelativePosition(copy.settings(), entry.getKey()).offset(copy.offset());
                    PlacedStructure.Change spot = placed.spotAt(world);
                    if (spot != null && spot.piece() == copy) {
                        owning.add(copy);
                        owned.add(world);
                    } else {
                        notOwned.add(world);
                    }
                }
                if (owning.size() < 2 || overlap && notOwned.isEmpty()) {
                    continue;
                }
                Target found = new Target(owning.get(0), entry.getKey(), owning, owned, notOwned);
                if (owning.stream().map(piece -> piece.settings().getRotation()).distinct().count() > 1) {
                    return found;
                }
                best = best == null ? found : best;
            }
        }
        return best;
    }

    private static Rotation inverse(Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> rotation;
        };
    }
}
