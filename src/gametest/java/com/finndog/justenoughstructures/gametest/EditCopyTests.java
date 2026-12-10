package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.server.EditCopies;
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
        copies(helper, VILLAGE, false, false);
    }

    /**
     * The same, with the stair written straight into the chunk, as WorldEdit and other building mods do
     * for //set and //paste, without the level's setBlock.
     */
    public static void editChunkWritesShowInEveryCopy(GameTestHelper helper) {
        copies(helper, VILLAGE, false, true);
    }

    /**
     * In the bastion, whose pieces overlap: a change copies only into the copies that own the spot, and a
     * copy where another piece fills that spot keeps that piece's block.
     */
    public static void editOverlapsAreNotCopied(GameTestHelper helper) {
        copies(helper, BASTION, true, false);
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

    private static void copies(GameTestHelper helper, ResourceLocation structure, boolean overlap, boolean inChunk) {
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
                if (inChunk) {
                    BlockPos at = t.owned().get(0);
                    //? if >=26.1 {
                    /*level.getChunkAt(at).setBlockState(at, set[0], 0);
                    *///?} else {
                    level.getChunkAt(at).setBlockState(at, set[0], false);
                    //?}
                } else {
                    level.setBlock(t.owned().get(0), set[0], FLAGS);
                }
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

    /** Single edits made for the cost, a few each tick, as a player building fast would. */
    private static final int EDITS = 200;
    private static final int EDITS_PER_TICK = 20;
    /** Calls of the change hook timed off the edit dimension, where it only checks the dimension. */
    private static final int HOOK_CALLS = 2_000_000;

    /**
     * What live copy costs, measured in the bastion: the change hook off the edit dimension (every block
     * set in every level pays it), single edits a few a tick, and one fill of a whole copy of the piece
     * with the most copies in one tick, which is spread over ticks. Written to the log; fails only if
     * the fill isn't copied within 100 ticks or a single edit takes over 5 ms on average.
     */
    public static void editCopyCost(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-copy-cost"));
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
        EditSessions.Result entered = EditSessions.enter(player, BASTION);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + BASTION + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        int[] phase = {0};
        List<BlockPos> singles = new ArrayList<>();
        List<BlockPos> fill = new ArrayList<>();
        int[] next = {0};
        long[] single = new long[4];
        long[] filled = new long[4];
        int[] fillTicks = {0};
        String[] fillPiece = {""};
        double[] hookNanos = {0};
        int[] fillChanged = {0};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = placedInRealTime(BASTION);
            helper.assertTrue(placed != null, BASTION + " isn't placed yet");
            try {
                long[] cost = EditCopies.cost();
                switch (phase[0]) {
                    case 0 -> {
                        hookNanos[0] = hook(helper.getLevel());
                        spots(placed, singles, fill, fillPiece);
                        helper.assertTrue(singles.size() >= EDITS / 2 && !fill.isEmpty(), "the bastion has too few spots in pieces with copies: "
                                + singles.size() + " and a fill of " + fill.size());
                        phase[0] = 1;
                    }
                    case 1 -> {
                        add(single, cost);
                        for (int i = 0; i < EDITS_PER_TICK && next[0] < singles.size(); i++) {
                            level.setBlock(singles.get(next[0]++), Blocks.GOLD_BLOCK.defaultBlockState(), FLAGS);
                        }
                        if (next[0] >= singles.size()) {
                            phase[0] = 2;
                        }
                    }
                    case 2 -> {
                        add(single, cost);
                        // Only blocks that change are noted, so only those are waited for.
                        for (BlockPos pos : fill) {
                            if (level.setBlock(pos, Blocks.STONE.defaultBlockState(), FLAGS)) {
                                fillChanged[0]++;
                            }
                        }
                        phase[0] = 3;
                    }
                    default -> {
                        if (cost[0] > 0) {
                            fillTicks[0]++;
                        }
                        add(filled, cost);
                        helper.assertTrue(fillTicks[0] < 100, "the fill of " + fillChanged[0] + " blocks wasn't copied in 100 ticks: " + filled[0] + " taken");
                        if (filled[0] < fillChanged[0]) {
                            throw new IllegalStateException("waiting");
                        }
                        double perEdit = single[2] / 1000.0 / Math.max(1, single[0]);
                        JustEnoughStructures.LOGGER.info(String.format(java.util.Locale.ROOT,
                                "Live copy cost: change hook %.1f ns a call off the edit dimension; %d single edits wrote %d blocks, %.1f us an edit, "
                                        + "%.2f us a block written, most %.2f ms in a tick; a fill of %d blocks in %s wrote %d blocks over %d ticks, %.2f ms in all, "
                                        + "%.2f us a block written, most %.2f ms in a tick",
                                hookNanos[0], single[0], single[1], perEdit, single[2] / 1000.0 / Math.max(1, single[1]), single[3] / 1e6,
                                fillChanged[0], fillPiece[0], filled[1], fillTicks[0], filled[2] / 1e6, filled[2] / 1000.0 / Math.max(1, filled[1]), filled[3] / 1e6));
                        helper.assertTrue(perEdit < 5000, "a single edit took " + perEdit + " us to copy on average");
                        phase[0] = 4;
                        after.run();
                    }
                }
            } catch (IllegalStateException e) {
                throw new RuntimeException("waiting for the fill to be copied");
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                after.run();
                throw e;
            }
            helper.assertTrue(phase[0] == 4, "measuring");
        });
    }

    private static void add(long[] total, long[] cost) {
        total[0] += cost[0];
        total[1] += cost[1];
        total[2] += cost[2];
        total[3] = Math.max(total[3], cost[3]);
    }

    /** The change hook's own time, in nanoseconds a call, in a level that isn't the edit dimension. */
    private static double hook(ServerLevel other) {
        BlockPos pos = BlockPos.ZERO;
        for (int i = 0; i < HOOK_CALLS / 10; i++) {
            EditCopies.changed(other, pos);
        }
        long start = System.nanoTime();
        for (int i = 0; i < HOOK_CALLS; i++) {
            EditCopies.changed(other, pos);
        }
        return (System.nanoTime() - start) / (double) HOOK_CALLS;
    }

    /**
     * Spots for the cost: up to {@link #EDITS} single spots in the first copy of pieces that have
     * copies, spread over the templates, and every spot the first copy of the piece with the most copies owns, for the fill.
     */
    private static void spots(PlacedStructure placed, List<BlockPos> singles, List<BlockPos> fill, String[] fillPiece) {
        Map<String, List<PlacedStructure.Piece>> groups = new LinkedHashMap<>();
        for (PlacedStructure.Piece piece : placed.pieces()) {
            groups.computeIfAbsent(piece.template().id() + "#" + piece.palette(), key -> new ArrayList<>()).add(piece);
        }
        List<PlacedStructure.Piece> most = null;
        List<List<BlockPos>> perGroup = new ArrayList<>();
        for (List<PlacedStructure.Piece> copies : groups.values()) {
            if (copies.size() < 2) {
                continue;
            }
            PlacedStructure.Piece first = copies.get(0);
            List<BlockPos> owned = new ArrayList<>();
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(first)) {
                if (info.state().isAir() || info.state().is(Blocks.JIGSAW) || info.state().hasBlockEntity()) {
                    continue;
                }
                BlockPos world = StructureTemplate.calculateRelativePosition(first.settings(), info.pos()).offset(first.offset());
                PlacedStructure.Change spot = placed.spotAt(world);
                if (spot != null && spot.piece() == first) {
                    owned.add(world);
                }
            }
            perGroup.add(owned);
            if (most == null || copies.size() * (long) owned.size() > most.size() * (long) fillOf(placed, most).size()) {
                most = copies;
            }
        }
        // Single spots round-robin over the templates, so the cost covers many pieces, then the fill from the biggest.
        for (int i = 0; singles.size() < EDITS && perGroup.stream().anyMatch(list -> !list.isEmpty()); i++) {
            List<BlockPos> list = perGroup.get(i % perGroup.size());
            if (!list.isEmpty()) {
                singles.add(list.remove(list.size() - 1));
            }
        }
        if (most != null) {
            fill.addAll(fillOf(placed, most));
            fill.removeAll(singles);
            fillPiece[0] = most.get(0).template().id() + " (" + most.size() + " copies)";
        }
    }

    private static List<BlockPos> fillOf(PlacedStructure placed, List<PlacedStructure.Piece> copies) {
        PlacedStructure.Piece first = copies.get(0);
        List<BlockPos> owned = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(first)) {
            if (info.state().is(Blocks.JIGSAW) || info.state().hasBlockEntity()) {
                continue;
            }
            BlockPos world = StructureTemplate.calculateRelativePosition(first.settings(), info.pos()).offset(first.offset());
            PlacedStructure.Change spot = placed.spotAt(world);
            if (spot != null && spot.piece() == first) {
                owned.add(world);
            }
        }
        return owned;
    }

    private static Rotation inverse(Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> rotation;
        };
    }
}
