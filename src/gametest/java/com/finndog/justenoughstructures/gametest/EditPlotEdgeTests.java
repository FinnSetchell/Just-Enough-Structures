package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.EditDataTests.OUTPOST;
import static com.finndog.justenoughstructures.gametest.EditDataTests.check;
import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.capture.EditLayout;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The edges of editing a placed structure: a second player arrives beside it, outlines come back when
 * shown again, undo leaves alone what holds no change and puts back a locked jigsaw at every copy,
 * as the list shows it once, saves that can't be made say why, a reroll waits for unsaved mobs, a code-built chest comes
 * back with its loot, the grid shows each palette of a piece, and a mob saved from a turned or mirrored
 * piece faces in its template the way that puts it back as it stood.
 */
public final class EditPlotEdgeTests {
    private static final ResourceLocation PYRAMID = Ids.parse("desert_pyramid");
    private static final ResourceLocation SHIPWRECK = Ids.parse("shipwreck");
    private static final String TAG = "jes_plot_edges";
    private static final ResourceLocation COW = Ids.parse("cow");

    private EditPlotEdgeTests() {
    }

    /** How many blocks an undo said it put back. */
    private static int putBack(EditSessions.Result undone) {
        check(undone.done() && undone.message().getContents() instanceof TranslatableContents, "undo said " + undone.message().getString());
        return Integer.parseInt(String.valueOf(((TranslatableContents) undone.message().getContents()).getArgs()[0]));
    }

    private static void note(List<String> problems, boolean ok, String problem) {
        if (!ok) {
            problems.add(problem);
        }
    }

    /** The test's cows: the plots hold no others. */
    private static List<Entity> tagged(ServerLevel level, BoundingBox area) {
        return level.getEntitiesOfClass(Entity.class, AABB.of(area).inflate(2), entity -> COW.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())));
    }

    private static void summon(EditDataTests.Plot plot, Vec3 at, float yaw) {
        plot.command("summon minecraft:cow " + at.x + " " + at.y + " " + at.z + " {NoAI:1b,NoGravity:1b,Silent:1b,Rotation:[" + yaw + "f,0f],Tags:[\"" + TAG + "\"]}");
    }

    private static void clear(EditDataTests.Plot plot) {
        plot.command("kill @e[type=minecraft:cow,distance=0..]");
    }

    /**
     * In the outpost's plot: a second player arrives beside the placed structure; outlines shown again
     * are sent again; undo where nothing changed writes nothing, and undo of one copy of a locked jigsaw
     * puts back every copy, after which undo of the other has nothing left to do; a block save refused as changes are turned off, and a mob save that
     * can't be written, stop the save; a reroll waits while a mob added isn't saved.
     */
    public static void editPlacedPlotEdges(GameTestHelper helper) {
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        List<BlockPos> jigsaws = new ArrayList<>();
        EditDataTests.Target[] gold = {null};
        Path[] mobsFile = {null};
        List<String> problems = new ArrayList<>();
        EditDataTests.play(helper, List.of(
                plot -> {
                    ServerPlayer second = TestPlayers.mock(helper);
                    second.setGameMode(GameType.SURVIVAL);
                    EditSessions.Result entered = EditSessions.enter(second, OUTPOST);
                    BlockPos arrival = plot.placed().arrival();
                    boolean arrived = entered.done() && second.blockPosition().equals(arrival);
                    String where = second.blockPosition().toShortString();
                    EditSessions.leave(second);
                    note(problems, arrived, "a second player editing the placed outpost is at " + where + ", not at its arrival " + arrival.toShortString());

                    JesNetwork.setServerCanSend((target, channel) -> target == plot.player() || canSendBefore.test(target, channel));
                    try {
                        List<byte[]> hidden = MessageTests.sent(plot.player(), JesNetwork.EDIT_BOXES, () -> EditSessions.boxes(plot.player(), false));
                        List<byte[]> shown = MessageTests.sent(plot.player(), JesNetwork.EDIT_BOXES, () -> EditSessions.boxes(plot.player(), true));
                        note(problems, hidden.size() == 1 && shown.size() == 1 && shown.get(0).length > hidden.get(0).length,
                                "showing the outlines again sent " + shown.size() + " messages, hiding them " + hidden.size());
                    } finally {
                        JesNetwork.setServerCanSend(canSendBefore);
                    }
                    return true;
                },
                plot -> {
                    // Nothing changed: a place outside every piece and a spot in a piece.
                    PlacedStructure placed = plot.placed();
                    BlockPos outside = new BlockPos(placed.area().minX(), placed.area().maxY(), placed.area().minZ());
                    note(problems, placed.spotAt(outside) == null && plot.level().getBlockState(outside).isAir(), "the outpost's plot corner isn't empty and outside its pieces");
                    BlockPos inPiece = plot.first(EditDataTests.solid(plot, 1).get(0));
                    int written = putBack(EditSessions.undo(plot.player(), List.of(outside, inPiece)));
                    note(problems, written == 0, "undo where nothing changed put back " + written + " blocks");

                    // Two copies of a locked jigsaw broken.
                    EditDataTests.Target jigsaw = EditDataTests.copied(plot, spot -> spot.expected().is(Blocks.JIGSAW)).stream().findFirst()
                            .orElseThrow(() -> new IllegalStateException("the outpost has no jigsaw block shown in two copies"));
                    jigsaws.addAll(plot.copies(jigsaw).subList(0, 2));
                    jigsaws.forEach(pos -> plot.level().setBlock(pos, Blocks.STONE.defaultBlockState(), EditDataTests.FLAGS));
                    return true;
                },
                plot -> {
                    int written = putBack(EditSessions.undo(plot.player(), List.of(jigsaws.get(0))));
                    boolean first = plot.level().getBlockState(jigsaws.get(0)).is(Blocks.JIGSAW);
                    boolean second = plot.level().getBlockState(jigsaws.get(1)).is(Blocks.JIGSAW);
                    int again = putBack(EditSessions.undo(plot.player(), List.of(jigsaws.get(1))));
                    note(problems, written == 2 && first && second, "undo of one copy of a locked jigsaw put back " + written + " blocks, the named copy "
                            + (first ? "back" : "not back") + " and the other " + (second ? "back" : "not"));
                    note(problems, again == 0, "undo of the other copy of the jigsaw, already back, put back " + again + " blocks");

                    gold[0] = EditDataTests.solid(plot, 1).get(0);
                    plot.level().setBlock(plot.first(gold[0]), Blocks.GOLD_BLOCK.defaultBlockState(), EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    ServerConfig.set(packToolsFor(0, false));
                    EditSessions.Saved off;
                    try {
                        off = EditSessions.save(plot.player());
                    } finally {
                        ServerConfig.set(packToolsFor(0));
                    }
                    note(problems, !off.done() && TestSupport.key(off.message()).endsWith("block.turned_off"), "saving with changes turned off said " + off.message().getString());
                    note(problems, gold[0].patch() == null, "saving with changes turned off saved the block anyway");
                    putBack(EditSessions.undo(plot.player(), List.of(plot.first(gold[0]))));

                    // A mob added to a piece.
                    BoundingBox first = plot.placed().pieces().get(0).box();
                    summon(plot, new Vec3((first.minX() + first.maxX()) / 2 + 0.5, (first.minY() + first.maxY()) / 2, (first.minZ() + first.maxZ()) / 2 + 0.5), 0.0F);
                    return true;
                },
                plot -> {
                    note(problems, plot.placed().unsaved(plot.level(), false) == 1, "the cow added isn't the one change unsaved: " + plot.placed().unsaved(plot.level(), false));
                    EditSessions.Result rerolled = EditSessions.reroll(plot.player(), null);
                    note(problems, !rerolled.done() && TestSupport.key(rerolled.message()).endsWith("edit.reroll_unsaved_mobs"),
                            "rerolling with a mob added and not saved said " + rerolled.message().getString());
                    note(problems, plot.placed() != null, "the refused reroll took the structure away");
                    mobsFile[0] = plot.folder().resolve("mobs.json");
                    try {
                        Files.createDirectories(mobsFile[0]);
                        Files.writeString(mobsFile[0].resolve("keeps-it-a-folder"), "");
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    EditSessions.Saved unwritten = EditSessions.save(plot.player());
                    note(problems, !unwritten.done() && TestSupport.key(unwritten.message()).endsWith("override.save_failed"),
                            "saving a mob that can't be written said " + unwritten.message().getString());
                    check(problems.isEmpty(), String.join("; ", problems));
                    return true;
                }),
                () -> {
                    JesNetwork.setServerCanSend(canSendBefore);
                    ServerLevel level = EditPlots.level(helper.getLevel().getServer());
                    level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                            "kill @e[type=minecraft:cow,distance=0..]");
                    if (mobsFile[0] != null) {
                        deleteFolder(mobsFile[0]);
                    }
                });
    }

    /**
     * In the desert pyramid, built by its code: undo of a chest taken away puts it back with its loot
     * table, and a mob standing in a code-built piece isn't a change.
     */
    public static void editCodeBuiltChestsComeBack(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        EditSessions.Result entered = EditSessions.enter(player, PYRAMID);
        String[] problem = {null};
        helper.succeedWhen(() -> {
            if (problem[0] == null) {
                PlacedStructure placed = entered.done() ? EditCopyTests.placedInRealTime(PYRAMID) : null;
                helper.assertTrue(!entered.done() || placed != null, "the desert pyramid isn't placed yet");
                try {
                    problem[0] = placed == null ? "" : codeBuilt(level, player, placed);
                } catch (RuntimeException e) {
                    problem[0] = e.toString();
                } finally {
                    level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                            "kill @e[type=minecraft:cow,distance=0..]");
                    EditSessions.leave(player);
                    ServerConfig.set(before);
                }
            }
            helper.assertTrue(entered.done(), "editing the desert pyramid was refused: " + entered.message().getString());
            helper.assertTrue(problem[0].isEmpty(), problem[0]);
        });
    }

    private static String codeBuilt(ServerLevel level, ServerPlayer player, PlacedStructure placed) {
        List<String> problems = new ArrayList<>();
        BlockPos chest = BlockPos.betweenClosedStream(placed.area()).map(BlockPos::immutable)
                .filter(pos -> level.getBlockState(pos).is(Blocks.CHEST)).findFirst().orElse(null);
        BlockPos open = BlockPos.betweenClosedStream(placed.area()).map(BlockPos::immutable)
                .filter(pos -> placed.inCodeBuilt(pos) && level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir()).findFirst().orElse(null);
        if (chest == null || open == null) {
            return "the desert pyramid has no chest (" + chest + ") or no room in a code-built piece (" + open + ")";
        }
        level.removeBlockEntity(chest);
        level.setBlock(chest, Blocks.AIR.defaultBlockState(), EditDataTests.FLAGS);
        int written = putBack(EditSessions.undo(player, List.of(chest)));
        CompoundTag data = dataAt(level, chest);
        if (written != 1 || !level.getBlockState(chest).is(Blocks.CHEST) || data == null || !data.toString().contains("minecraft:chests/desert_pyramid")) {
            problems.add("undo of the chest taken away put back " + written + " blocks, " + level.getBlockState(chest) + " with " + data);
        }
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                "summon minecraft:cow " + (open.getX() + 0.5) + " " + open.getY() + " " + (open.getZ() + 0.5) + " {NoAI:1b,NoGravity:1b,Silent:1b,Tags:[\"" + TAG + "\"]}");
        if (tagged(level, placed.area()).isEmpty()) {
            problems.add("the cow wasn't summoned in the code-built piece");
        }
        try {
            List<PlacedStructure.MobChange> mobs = placed.mobChanges(level);
            if (!mobs.isEmpty()) {
                problems.add("a mob in a code-built piece counts as a change: " + mobs);
            }
        } catch (RuntimeException e) {
            problems.add("listing the mobs with one in a code-built piece threw " + e);
        }
        return String.join("; ", problems);
    }

    /** The grid beside a shipwreck shows each of a piece's palettes once, each cell with its own palette's blocks. */
    public static void editGridShowsEveryPalette(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        EditSessions.Result entered = EditSessions.enter(player, SHIPWRECK);
        String[] problem = {null};
        helper.succeedWhen(() -> {
            if (problem[0] == null) {
                PlacedStructure placed = entered.done() ? EditCopyTests.placedInRealTime(SHIPWRECK) : null;
                helper.assertTrue(!entered.done() || placed != null, "the shipwreck isn't placed yet");
                try {
                    problem[0] = placed == null ? "" : palettes(level, placed);
                } catch (RuntimeException e) {
                    problem[0] = e.toString();
                } finally {
                    EditSessions.leave(player);
                    ServerConfig.set(before);
                }
            }
            helper.assertTrue(entered.done(), "editing the shipwreck was refused: " + entered.message().getString());
            helper.assertTrue(problem[0].isEmpty(), problem[0]);
        });
    }

    private static String palettes(ServerLevel level, PlacedStructure placed) {
        PlacedStructure.Piece first = placed.grid().stream().filter(cell -> paletteCount(cell) > 1).findFirst().orElse(null);
        if (first == null) {
            return "the shipwreck's grid has no piece with more than one palette";
        }
        ResourceLocation id = first.template().id();
        List<PlacedStructure.Piece> cells = placed.grid().stream().filter(cell -> cell.template().id().equals(id)).toList();
        int count = paletteCount(first);
        Set<Integer> shown = new HashSet<>();
        List<String> problems = new ArrayList<>();
        for (PlacedStructure.Piece cell : cells) {
            shown.add(cell.palette());
            int best = bestPalette(level, cell);
            if (best != cell.palette()) {
                problems.add("the grid cell for palette " + cell.palette() + " of " + id + " shows palette " + best + "'s blocks");
            }
        }
        if (shown.size() != count || cells.size() != count) {
            problems.add("the grid has " + cells.size() + " cells of " + id + " for palettes " + shown + ", not one for each of its " + count);
        }
        return String.join("; ", problems);
    }

    private static int paletteCount(PlacedStructure.Piece cell) {
        return ((StructureTemplateAccessor) cell.template().template()).justenoughstructures$palettes().size();
    }

    /** The palette whose blocks a grid cell, which is never turned, holds most of; the first of several that hold as many. */
    private static int bestPalette(ServerLevel level, PlacedStructure.Piece cell) {
        List<StructureTemplate.Palette> palettes = ((StructureTemplateAccessor) cell.template().template()).justenoughstructures$palettes();
        int best = -1;
        int most = -1;
        for (int i = 0; i < palettes.size(); i++) {
            int matched = 0;
            for (StructureTemplate.StructureBlockInfo info : palettes.get(i).blocks()) {
                if (level.getBlockState(cell.offset().offset(info.pos())).equals(info.state())) {
                    matched++;
                }
            }
            if (matched > most) {
                most = matched;
                best = i;
            }
        }
        return best;
    }

    /**
     * A mob added to a piece that's turned or mirrored is saved facing the way that, placed again
     * through that piece's turn and mirror as the game places a template's mobs, stands as it stood.
     * Its place comes back the same way. The pieces are one of the outpost's templates, laid out
     * again in the outpost's plot with each turn and mirror, one above the other.
     */
    public static void editMobsFaceTheWayTheyStood(GameTestHelper helper) {
        float yaw = 30.0F;
        List<PlacedStructure> laidOut = new ArrayList<>();
        EditDataTests.play(helper, List.of(
                plot -> {
                    EditLayout layout = plot.placed().layout();
                    EditLayout.Template base = layout.templates().stream().min(Comparator.comparingInt(template -> volume(template.box())))
                            .orElseThrow(() -> new IllegalStateException("the outpost has no templates"));
                    Rotation[] rotations = {Rotation.CLOCKWISE_90, Rotation.COUNTERCLOCKWISE_90, Rotation.CLOCKWISE_180, Rotation.NONE, Rotation.NONE, Rotation.CLOCKWISE_90};
                    Mirror[] mirrors = {Mirror.NONE, Mirror.NONE, Mirror.NONE, Mirror.LEFT_RIGHT, Mirror.FRONT_BACK, Mirror.FRONT_BACK};
                    int step = base.box().getYSpan() + 4;
                    List<EditLayout.Template> templates = new ArrayList<>();
                    for (int i = 0; i < rotations.length; i++) {
                        templates.add(new EditLayout.Template(base.id(), base.template(), base.offset().above(step * (i + 1)), rotations[i], mirrors[i], base.pivot()));
                    }
                    PlacedStructure turned = PlacedStructure.in(EditSessions.plot(OUTPOST), new EditLayout(layout.snapshot(), templates, List.of()), Map.of(), plot.level());
                    laidOut.add(turned);
                    for (PlacedStructure.Piece piece : turned.pieces()) {
                        BoundingBox box = piece.box();
                        summon(plot, new Vec3(box.minX() + box.getXSpan() / 2.0 + 0.25, box.minY() + 0.5, box.minZ() + box.getZSpan() / 2.0 + 0.25), yaw);
                    }
                    List<Entity> cows = tagged(plot.level(), turned.area());
                    check(cows.size() == rotations.length, cows.size() + " cows were summoned, not " + rotations.length);

                    List<String> problems = new ArrayList<>();
                    List<PlacedStructure.MobChange> changes = turned.mobChanges(plot.level()).stream()
                            .filter(change -> change.type().equals(Ids.parse("cow"))).toList();
                    Set<PlacedStructure.Piece> pieces = new HashSet<>();
                    for (PlacedStructure.MobChange change : changes) {
                        pieces.add(change.piece());
                        EditLayout.Template template = change.piece().template();
                        String turn = template.rotation() + " and " + template.mirror();
                        Vec3 back = StructureTemplate.transform(change.local(), template.mirror(), template.rotation(), template.pivot())
                                .add(change.piece().offset().getX(), change.piece().offset().getY(), change.piece().offset().getZ());
                        Entity cow = cows.stream().filter(one -> one.position().distanceTo(back) < 0.01).findFirst().orElse(null);
                        if (cow == null) {
                            problems.add("a cow in the piece turned " + turn + " is saved at " + change.local() + ", which places it at " + back);
                            continue;
                        }
                        float saved = savedYaw(change.nbt());
                        // As the game places a template's mob: StructureTemplate.placeEntities.
                        cow.setYRot(saved);
                        float placedYaw = cow.rotate(template.rotation());
                        placedYaw += cow.mirror(template.mirror()) - cow.getYRot();
                        cow.setYRot(yaw);
                        if (Math.abs(Mth.wrapDegrees(placedYaw - yaw)) > 0.01F) {
                            problems.add("a cow facing " + yaw + " in the piece turned " + turn + " is saved facing " + saved + ", which places it facing " + Mth.wrapDegrees(placedYaw));
                        }
                    }
                    if (pieces.size() != rotations.length) {
                        problems.add("the cows are saved in " + pieces.size() + " pieces, not " + rotations.length + ": " + changes.size() + " changes");
                    }
                    check(problems.isEmpty(), String.join("; ", problems));
                    return true;
                }),
                () -> {
                    ServerLevel level = EditPlots.level(helper.getLevel().getServer());
                    level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                            "kill @e[type=minecraft:cow,distance=0..]");
                });
    }

    private static CompoundTag dataAt(ServerLevel level, BlockPos pos) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) {
            return null;
        }
        //? if >=1.21 {
        /*return blockEntity.saveWithoutMetadata(level.registryAccess());
        *///?} else {
        return blockEntity.saveWithoutMetadata();
        //?}
    }

    private static int volume(BoundingBox box) {
        return box.getXSpan() * box.getYSpan() * box.getZSpan();
    }

    /** The way a saved mob faces in its template. */
    private static float savedYaw(CompoundTag nbt) {
        ListTag rotation = Nbt.list(nbt, "Rotation", Tag.TAG_FLOAT);
        //? if >=1.21.5 {
        /*return rotation.getFloatOr(0, Float.NaN);
        *///?} else {
        return rotation.isEmpty() ? Float.NaN : rotation.getFloat(0);
        //?}
    }

    private static void deleteFolder(Path path) {
        if (!Files.isDirectory(path)) {
            return;
        }
        try (var walk = Files.walk(path)) {
            for (Path each : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(each);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
