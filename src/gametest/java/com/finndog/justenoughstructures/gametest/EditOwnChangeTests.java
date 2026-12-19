package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.EditDataTests.FLAGS;
import static com.finndog.justenoughstructures.gametest.EditDataTests.at;
import static com.finndog.justenoughstructures.gametest.EditDataTests.check;
import static com.finndog.justenoughstructures.gametest.EditDataTests.container;
import static com.finndog.justenoughstructures.gametest.EditDataTests.data;

import com.finndog.justenoughstructures.gametest.EditDataTests.Plot;
import com.finndog.justenoughstructures.gametest.EditDataTests.Target;
import com.finndog.justenoughstructures.server.EditCopies;
import com.finndog.justenoughstructures.server.EditSessions;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** What an edit plot takes for the pack maker's change when the game has had a hand in the same block. */
public final class EditOwnChangeTests {
    private EditOwnChangeTests() {
    }

    /**
     * Once an opened loot chest is replaced, or saved with other items, what the game rolled in it is
     * forgotten: the same items in it again are the player's, not its loot table. Here the first one's
     * table rolls nothing, so a new empty chest holds the same.
     */
    public static void editRolledLootIsForgotten(GameTestHelper helper) {
        List<Target> spots = new ArrayList<>();
        List<ItemStack> loot = new ArrayList<>();
        EditDataTests.play(helper, List.of(
                plot -> {
                    spots.addAll(EditDataTests.solid(plot, 2));
                    for (Target spot : spots) {
                        plot.level().setBlock(plot.first(spot), Blocks.CHEST.defaultBlockState(), FLAGS);
                    }
                    plot.command("data merge block " + at(plot.first(spots.get(0))) + " {LootTable:\"minecraft:empty\"}");
                    plot.command("data merge block " + at(plot.first(spots.get(1))) + " {LootTable:\"minecraft:chests/simple_dungeon\"}");
                    return true;
                },
                plot -> {
                    plot.save(2, "two loot chests");
                    for (Target spot : spots) {
                        ((RandomizableContainerBlockEntity) plot.level().getBlockEntity(plot.first(spot))).unpackLootTable(plot.player());
                        check(!data(plot, plot.first(spot)).contains("LootTable"), "opening the chest didn't roll its loot: " + data(plot, plot.first(spot)));
                    }
                    for (int slot = 0; slot < container(plot, spots.get(1)).getContainerSize(); slot++) {
                        loot.add(container(plot, spots.get(1)).getItem(slot).copy());
                    }
                    return true;
                },
                plot -> {
                    check(plot.unsaved() == 0, "two opened chests count as " + plot.unsaved() + " unsaved");
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.AIR.defaultBlockState(), FLAGS);
                    container(plot, spots.get(1)).clearContent();
                    container(plot, spots.get(1)).setItem(0, new ItemStack(Items.DIAMOND));
                    return true;
                },
                plot -> {
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.CHEST.defaultBlockState(), FLAGS);
                    return true;
                },
                plot -> {
                    check(plot.unsaved() == 2, "an empty chest in place of a loot chest, and one filled by hand, count as " + plot.unsaved() + " unsaved, not 2");
                    plot.save(2, "an empty chest and one filled by hand");
                    check(!String.valueOf(spots.get(0).patch().nbt()).contains("LootTable"), "the empty chest is kept as " + spots.get(0).patch().nbt());
                    for (int slot = 0; slot < loot.size(); slot++) {
                        container(plot, spots.get(1)).setItem(slot, loot.get(slot).copy());
                    }
                    return true;
                },
                plot -> {
                    plot.save(1, "the items the chest rolled before, put in by hand");
                    check(!String.valueOf(spots.get(1).patch().nbt()).contains("LootTable"), "the chest filled by hand is kept as " + spots.get(1).patch().nbt());
                    return true;
                }), () -> { });
    }

    /** A loot barrel put on a hopper keeps its loot table, though the hopper has its loot rolled and takes it, also once a player touches it. */
    public static void editHoppersLeaveLootTables(GameTestHelper helper) {
        Target[] spots = {null, null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    List<Target> solid = EditDataTests.copied(plot, spot -> EditDataTests.isSolid(plot, spot));
                    spots[0] = solid.stream().filter(under -> solid.contains(over(under))).findFirst().orElseThrow();
                    spots[1] = over(spots[0]);
                    plot.level().setBlock(plot.first(spots[0]), Blocks.HOPPER.defaultBlockState(), FLAGS);
                    plot.level().setBlock(plot.first(spots[1]), Blocks.BARREL.defaultBlockState(), FLAGS);
                    check(plot.first(spots[0]).above().equals(plot.first(spots[1])), "the barrel isn't on the hopper");
                    plot.command("data merge block " + at(plot.first(spots[1])) + " {LootTable:\"minecraft:chests/simple_dungeon\"}");
                    return true;
                },
                plot -> {
                    if (container(plot, spots[0]).isEmpty()) {
                        return false;
                    }
                    check(!data(plot, plot.first(spots[1])).contains("LootTable"), "the hopper took items without rolling the barrel's loot");
                    plot.level().getBlockEntity(plot.first(spots[1])).setChanged();
                    return true;
                },
                plot -> {
                    plot.save(2, "the hopper and the barrel");
                    check(String.valueOf(spots[1].patch().nbt()).contains("minecraft:chests/simple_dungeon"), "the barrel is kept as " + spots[1].patch().nbt());
                    return true;
                }), () -> { });
    }

    private static Target over(Target target) {
        return new Target(target.template(), target.palette(), target.local().above());
    }

    /**
     * A furnace that lights or burns out by itself isn't changed, and isn't copied over the others, which
     * burn their own. One lit or put out by hand is.
     */
    public static void editFurnacesBurningAreNotChanges(GameTestHelper helper) {
        List<Target> spots = new ArrayList<>();
        BlockState unlit = Blocks.FURNACE.defaultBlockState();
        BlockState lit = unlit.setValue(AbstractFurnaceBlock.LIT, true);
        EditDataTests.play(helper, List.of(
                plot -> {
                    spots.addAll(EditDataTests.solid(plot, 4));
                    // One about to light, one about to burn out, and two to light and put out by hand.
                    for (int i = 0; i < 4; i++) {
                        plot.level().setBlock(plot.first(spots.get(i)), i % 2 == 0 ? unlit : lit, FLAGS);
                    }
                    container(plot, spots.get(0)).setItem(0, new ItemStack(Items.RAW_IRON, 8));
                    container(plot, spots.get(0)).setItem(1, new ItemStack(Items.COAL, 8));
                    plot.command("data merge block " + at(plot.first(spots.get(1))) + burning());
                    plot.save(4, "four furnaces");
                    for (int i = 0; i < 4; i++) {
                        boolean kept = spots.get(i).patch().block().getValue(AbstractFurnaceBlock.LIT);
                        check(kept == (i % 2 == 1), "furnace " + i + " is kept as " + spots.get(i).patch().block());
                    }
                    EditCopies.cost();
                    return true;
                },
                plot -> {
                    if (plot.copies(spots.get(0)).stream().anyMatch(copy -> !isLit(plot, copy)) || plot.copies(spots.get(1)).stream().anyMatch(copy -> isLit(plot, copy))) {
                        return false;
                    }
                    long written = EditCopies.cost()[1];
                    check(written == 0, "furnaces that lit and burnt out by themselves were copied " + written + " times");
                    check(plot.unsaved() == 0, "furnaces that lit and burnt out by themselves count as " + plot.unsaved() + " unsaved");
                    plot.save(0, "furnaces that lit and burnt out by themselves");
                    plot.level().setBlock(plot.first(spots.get(2)), lit, FLAGS);
                    plot.level().setBlock(plot.first(spots.get(3)), unlit, FLAGS);
                    // Still burning, so this one is kept lit, though only what's in it was changed.
                    container(plot, spots.get(0)).setItem(0, new ItemStack(Items.RAW_GOLD, 8));
                    return true;
                },
                plot -> {
                    for (BlockPos copy : plot.copies(spots.get(0))) {
                        check(isLit(plot, copy) && data(plot, copy).contains("raw_gold"), "the burning furnace at " + copy.toShortString() + " is "
                                + plot.level().getBlockState(copy) + " with " + data(plot, copy));
                    }
                    check(plot.unsaved() == 3, "a furnace lit by hand, one put out and one filled count as " + plot.unsaved() + " unsaved, not 3");
                    plot.save(3, "a furnace lit by hand, one put out and one filled");
                    for (int i = 0; i < 4; i++) {
                        boolean kept = i != 1 && spots.get(i).patch().block().getValue(AbstractFurnaceBlock.LIT);
                        check(kept == (i == 0 || i == 2), "furnace " + i + " is then kept as " + spots.get(i).patch().block());
                    }
                    check(plot.unsaved() == 0, "right after the save " + plot.unsaved() + " furnaces count as unsaved");
                    // One lit by hand once the game has put it out, so it's lit with nothing left to burn, and one the game lit replaced.
                    plot.level().setBlock(plot.first(spots.get(1)), lit, FLAGS);
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.SMOKER.defaultBlockState(), FLAGS);
                    return true;
                },
                plot -> {
                    plot.save(2, "a furnace lit again and a smoker in place of another");
                    String again = String.valueOf(spots.get(1).patch().nbt());
                    check(spots.get(1).patch().block().getValue(AbstractFurnaceBlock.LIT) && !again.contains(":40s"), "the furnace lit again is kept as "
                            + spots.get(1).patch().block() + " with " + again);
                    check(spots.get(0).patch().block().is(Blocks.SMOKER), "the smoker is kept as " + spots.get(0).patch().block());
                    return true;
                }), () -> { });
    }

    private static boolean isLit(Plot plot, BlockPos pos) {
        return plot.level().getBlockState(pos).getValue(AbstractFurnaceBlock.LIT);
    }

    /** A furnace's data with two seconds left to burn and nothing to smelt. */
    private static String burning() {
        //? if >=1.21.11 {
        /*return " {lit_time_remaining:40s,lit_total_time:1600s}";
        *///?} else {
        return " {BurnTime:40s}";
        //?}
    }

    /** Two heads with one name, or one id and no name, but other skins are different heads: giving one another skin is a change. */
    public static void editHeadsWithOtherSkinsAreChanges(GameTestHelper helper) {
        List<Target> spots = new ArrayList<>();
        EditDataTests.play(helper, List.of(
                plot -> {
                    spots.addAll(EditDataTests.solid(plot, 2));
                    spots.forEach(spot -> plot.level().setBlock(plot.first(spot), Blocks.PLAYER_HEAD.defaultBlockState(), FLAGS));
                    EditDataTests.skin(plot, plot.first(spots.get(0)), "YQ==");
                    EditDataTests.namelessSkin(plot, plot.first(spots.get(1)), "YQ==");
                    return true;
                },
                plot -> {
                    plot.save(2, "two heads");
                    spots.forEach(spot -> plot.level().getBlockEntity(plot.first(spot)).setChanged());
                    return true;
                },
                plot -> {
                    check(plot.unsaved() == 0, "two heads as they were saved count as " + plot.unsaved() + " unsaved");
                    EditDataTests.skin(plot, plot.first(spots.get(0)), "Yg==");
                    EditDataTests.namelessSkin(plot, plot.first(spots.get(1)), "Yg==");
                    return true;
                },
                plot -> {
                    check(plot.unsaved() == 2, "two heads with other skins count as " + plot.unsaved() + " unsaved, not 2");
                    return true;
                }), () -> { });
    }

    /** Two copies of a jigsaw block changed in different ways while they're locked, then saved unlocked: the one the save didn't keep is still unsaved. */
    public static void editCopiesLeftOutOfASaveStayUnsaved(GameTestHelper helper) {
        Target[] jigsaw = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    jigsaw[0] = EditDataTests.copied(plot, spot -> spot.expected().is(Blocks.JIGSAW)).get(0);
                    for (int i = 0; i < 2; i++) {
                        plot.command("data merge block " + at(plot.copies(jigsaw[0]).get(i)) + " {pool:\"minecraft:pool_" + i + "\"}");
                    }
                    return true;
                },
                plot -> {
                    check(EditSessions.jigsaws(plot.player(), true).done(), "unlocking the jigsaw blocks was refused");
                    plot.save(1, "a jigsaw block changed in two ways");
                    String kept = String.valueOf(jigsaw[0].patch().nbt());
                    List<BlockPos> left = plot.placed().changes(plot.level(), true).inPieces().stream().map(change -> change.world()).toList();
                    check(left.size() == 1 && !kept.contains("pool_" + plot.copies(jigsaw[0]).indexOf(left.get(0))),
                            "with " + kept + " saved, the copies left unsaved are " + left);
                    return true;
                }), () -> { });
    }
}
