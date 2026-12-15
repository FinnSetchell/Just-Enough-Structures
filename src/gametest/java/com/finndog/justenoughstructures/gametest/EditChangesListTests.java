package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.EditDataTests.check;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.server.BlockData;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

/**
 * The list of a player's changes in an edit plot, as the screen before a save shows it: each change once,
 * with where it is, what the mod placed there and what's there now, those a save leaves out too, and the
 * same changes the save then keeps.
 */
public final class EditChangesListTests {
    private EditChangesListTests() {
    }

    /**
     * An unchanged plot lists nothing. Then a block is put in an empty spot, a solid one taken out, the
     * template's loot chest given items and a block put outside every piece: each is listed once, though
     * the first three are copied into other copies of their piece. The save keeps the three in pieces,
     * each as the list has it, and the one outside is still listed after.
     */
    public static void editChangesListShowsEachChange(GameTestHelper helper) {
        List<EditDataTests.Target> spots = new ArrayList<>();
        BlockPos[] outside = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    check(EditSessions.changes(plot.player()).isEmpty(), "the plot as placed lists changes: " + EditSessions.changes(plot.player()));
                    spots.add(EditDataTests.copied(plot, spot -> spot.expected().isAir()).get(0));
                    spots.add(EditDataTests.solid(plot, 1).get(0));
                    spots.add(EditDataTests.ownChest(plot));
                    BoundingBox area = plot.placed().area();
                    outside[0] = new BlockPos(area.minX(), area.maxY() - 1, area.minZ());
                    check(plot.placed().spotAt(outside[0]) == null && !plot.placed().inCodeBuilt(outside[0]), "the plot's corner is in a piece");
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.GOLD_BLOCK.defaultBlockState(), EditDataTests.FLAGS);
                    plot.level().setBlock(plot.first(spots.get(1)), Blocks.AIR.defaultBlockState(), EditDataTests.FLAGS);
                    EditDataTests.container(plot, spots.get(2)).setItem(3, new ItemStack(Items.DIAMOND, 5));
                    plot.level().setBlock(outside[0], Blocks.GLASS.defaultBlockState(), EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    List<PlacedStructure.Listed> listed = EditSessions.changes(plot.player());
                    check(listed.size() == 4, "4 changes are listed as " + listed.size() + ": " + names(listed));
                    PlacedStructure.Listed placed = inPiece(plot, listed, spots.get(0));
                    check(placed.before().isAir() && placed.after().is(Blocks.GOLD_BLOCK) && placed.afterData() == null,
                            "the gold block put in an empty spot is listed as " + name(placed));
                    PlacedStructure.Listed removed = inPiece(plot, listed, spots.get(1));
                    check(!removed.before().isAir() && removed.after().isAir(), "the block taken out is listed as " + name(removed));
                    PlacedStructure.Listed chest = inPiece(plot, listed, spots.get(2));
                    check(chest.before().is(Blocks.CHEST) && chest.after().is(Blocks.CHEST), "the chest is listed as " + name(chest));
                    check(chest.beforeData() != null && chest.beforeData().toString().contains("LootTable") && !chest.beforeData().toString().contains("diamond"),
                            "the chest is listed as the mod placed it with " + chest.beforeData());
                    check(chest.afterData() != null && chest.afterData().toString().contains("minecraft:diamond"), "the chest is listed as holding " + chest.afterData());
                    PlacedStructure.Listed glass = listed.stream().filter(change -> change.world().equals(outside[0])).findFirst()
                            .orElseThrow(() -> new IllegalStateException("the glass outside the pieces isn't listed: " + names(listed)));
                    check(glass.kind() == PlacedStructure.Kind.OUTSIDE && glass.spot() == null && glass.before().isAir() && glass.after().is(Blocks.GLASS),
                            "the glass outside the pieces is listed as " + name(glass));
                    plot.save(3, "the three changes in pieces");
                    for (PlacedStructure.Listed change : listed) {
                        if (change.kind() == PlacedStructure.Kind.IN_PIECE) {
                            saved(plot, change);
                        }
                    }
                    List<PlacedStructure.Listed> left = EditSessions.changes(plot.player());
                    check(left.size() == 1 && left.get(0).world().equals(outside[0]), "after the save, the list holds " + names(left));
                    return true;
                }), () -> {
        });
    }

    /**
     * The desert pyramid is built by its code. A block of the pyramid taken away is listed as a change in
     * a code-built piece, and a chest of its hidden room, below the piece's box, as one outside the
     * pieces, with the chest and loot table the structure placed there. A save leaves both out.
     */
    public static void editChangesListShowsCodeBuilt(GameTestHelper helper) {
        ResourceLocation pyramid = Ids.parse("desert_pyramid");
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(TestSupport.packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        EditSessions.Result entered = EditSessions.enter(player, pyramid);
        String[] problem = {null};
        helper.succeedWhen(() -> {
            if (problem[0] == null) {
                PlacedStructure placed = entered.done() ? EditCopyTests.placedInRealTime(pyramid) : null;
                helper.assertTrue(!entered.done() || placed != null, "the desert pyramid isn't placed yet");
                try {
                    problem[0] = placed == null ? "" : codeBuiltListed(level, player, placed);
                } finally {
                    EditSessions.leave(player);
                    ServerConfig.set(before);
                }
            }
            helper.assertTrue(entered.done(), "editing the desert pyramid was refused: " + entered.message().getString());
            helper.assertTrue(problem[0].isEmpty(), problem[0]);
        });
    }

    /** Takes a block of the pyramid and a chest away, and gives what's wrong with how they're listed, or nothing. */
    private static String codeBuiltListed(ServerLevel level, ServerPlayer player, PlacedStructure placed) {
        BlockPos block = BlockPos.betweenClosedStream(placed.area()).map(BlockPos::immutable)
                .filter(pos -> placed.inCodeBuilt(pos) && !level.getBlockState(pos).isAir() && !level.getBlockState(pos).hasBlockEntity()).findFirst().orElse(null);
        BlockPos chest = BlockPos.betweenClosedStream(placed.area()).map(BlockPos::immutable)
                .filter(pos -> level.getBlockState(pos).is(Blocks.CHEST)).findFirst().orElse(null);
        if (block == null || chest == null) {
            return "the desert pyramid has no block in a code-built piece (" + block + ") or no chest (" + chest + ")";
        }
        BlockState built = level.getBlockState(block);
        level.setBlock(block, Blocks.AIR.defaultBlockState(), EditDataTests.FLAGS);
        level.removeBlockEntity(chest);
        level.setBlock(chest, Blocks.AIR.defaultBlockState(), EditDataTests.FLAGS);
        List<PlacedStructure.Listed> listed = EditSessions.changes(player);
        PlacedStructure.Listed taken = at(listed, block);
        PlacedStructure.Listed emptied = at(listed, chest);
        if (taken == null || emptied == null) {
            return "the block taken from " + block.toShortString() + " or the chest from " + chest.toShortString() + " isn't listed: " + names(listed);
        }
        if (taken.kind() != PlacedStructure.Kind.CODE_BUILT || taken.spot() != null || !taken.before().equals(built) || !taken.after().isAir()) {
            return "the block taken from the pyramid is listed as " + name(taken);
        }
        PlacedStructure.Kind kind = placed.inCodeBuilt(chest) ? PlacedStructure.Kind.CODE_BUILT : PlacedStructure.Kind.OUTSIDE;
        if (emptied.kind() != kind || emptied.spot() != null || !emptied.before().is(Blocks.CHEST) || !emptied.after().isAir() || emptied.afterData() != null) {
            return "the chest taken away is listed as " + name(emptied) + " with " + emptied.afterData() + ", not as " + kind;
        }
        if (emptied.beforeData() == null || !emptied.beforeData().toString().contains("minecraft:chests/desert_pyramid")) {
            return "the chest taken away is listed as placed with " + emptied.beforeData();
        }
        return "";
    }

    private static PlacedStructure.Listed at(List<PlacedStructure.Listed> listed, BlockPos pos) {
        return listed.stream().filter(change -> change.world().equals(pos)).findFirst().orElse(null);
    }

    /** The one listed change at the first place in the plot that shows a template spot, which must be one the save keeps. */
    private static PlacedStructure.Listed inPiece(EditDataTests.Plot plot, List<PlacedStructure.Listed> listed, EditDataTests.Target target) {
        PlacedStructure.Spot spot = new PlacedStructure.Spot(target.template(), target.palette(), target.local());
        List<PlacedStructure.Listed> found = listed.stream().filter(change -> spot.equals(change.spot())).toList();
        check(found.size() == 1, target + " is listed " + found.size() + " times: " + names(listed));
        PlacedStructure.Listed change = found.get(0);
        check(change.kind() == PlacedStructure.Kind.IN_PIECE && plot.copies(target).contains(change.world()),
                target + " is listed as " + change.kind() + " at " + change.world().toShortString() + ", not a place showing it: " + plot.copies(target));
        return change;
    }

    /** Checks that what the save kept for a listed change is the change listed: the mod's block, the player's, and its data. */
    private static void saved(EditDataTests.Plot plot, PlacedStructure.Listed change) {
        BlockPatches.Patch patch = BlockPatches.find(change.spot().template(), change.spot().palette(), change.spot().local());
        check(patch != null, "nothing was saved for " + name(change));
        StructurePlaceSettings settings = plot.placed().spotAt(change.world()).piece().settings();
        check(Objects.equals(shown(patch.original(), settings), change.before()), "the save has the mod's block as " + patch.original() + " where the list has " + name(change));
        check(Objects.equals(shown(patch.block(), settings), change.after()), "the save has " + patch.block() + " where the list has " + name(change));
        check(BlockData.same(patch.nbt(), change.afterData()), "the save has data " + patch.nbt() + " where the list has " + change.afterData());
    }

    /** A block of a template as the plot shows it, turned as its piece is: a structure void for none. */
    private static BlockState shown(BlockState block, StructurePlaceSettings settings) {
        return block == null ? Blocks.STRUCTURE_VOID.defaultBlockState() : block.mirror(settings.getMirror()).rotate(settings.getRotation());
    }

    private static List<String> names(List<PlacedStructure.Listed> listed) {
        return listed.stream().map(EditChangesListTests::name).toList();
    }

    private static String name(PlacedStructure.Listed change) {
        return change.kind() + " " + change.world().toShortString() + " " + change.before() + " -> " + change.after();
    }
}
