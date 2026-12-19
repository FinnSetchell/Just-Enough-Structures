package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplateManagerAccessor;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * What a block holds besides its state (a sign's text, a chest's items, a pot's sherds, a spawner's mob)
 * in an edit plot: a player's change to it is counted, copied and saved as a changed block is, and what
 * the game does by itself, as burning fuel or rolling loot, isn't taken for one.
 */
public final class EditDataTests {
    static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** Ticks between two steps: a change is copied at the end of the tick it's made in. */
    private static final int STEP_TICKS = 2;

    private EditDataTests() {
    }

    /** One template spot, which several copies of its piece show. */
    record Target(ResourceLocation template, int palette, BlockPos local) {
        BlockPatches.Patch patch() {
            return BlockPatches.find(template, palette, local);
        }
    }

    /** The outpost's plot, as each step of a test finds it. */
    record Plot(MinecraftServer server, ServerLevel level, ServerPlayer player, Path folder) {
        PlacedStructure placed() {
            return EditSessions.placed(OUTPOST);
        }

        int unsaved() {
            return placed().unsaved(level, false);
        }

        /** Every place in the plot that shows a template spot. */
        List<BlockPos> copies(Target target) {
            List<BlockPos> copies = found(this, spot -> true).get(target);
            check(copies != null, "nothing in the plot shows " + target);
            return copies;
        }

        BlockPos first(Target target) {
            return copies(target).get(0);
        }

        /** Saves, and checks how many changes it kept: 0 when there's nothing to save. */
        void save(int changes, String what) {
            EditSessions.Saved saved = EditSessions.save(player);
            Object count = saved.done() ? ((TranslatableContents) saved.message().getContents()).getArgs()[0] : 0;
            check(String.valueOf(count).equals(String.valueOf(changes)), what + ": the save kept " + count + " changes, not " + changes + " (" + saved.message().getString() + ")");
        }

        void command(String command) {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), command);
        }
    }

    /**
     * A sign, a chest, a pot and a spawner are put in one copy of a piece and only then get their text,
     * items, sherds and mob, as a player goes about it: those reach the other copies, each counts as one
     * change and is in what the save keeps. Text changed on the saved sign is a change too, stays after a
     * discard once it's saved, and comes along with a reroll when it isn't.
     */
    public static void editBlockDataIsCopiedAndSaved(GameTestHelper helper) {
        List<Target> spots = new ArrayList<>();
        BlockState[] blocks = {Blocks.OAK_SIGN.defaultBlockState(), Blocks.CHEST.defaultBlockState(), Blocks.DECORATED_POT.defaultBlockState(),
                Blocks.SPAWNER.defaultBlockState()};
        String[] held = {"first words", "minecraft:diamond", "minecraft:arms_up_pottery_sherd", "minecraft:pig"};
        play(helper, List.of(
                plot -> {
                    spots.addAll(solid(plot, blocks.length));
                    for (int i = 0; i < blocks.length; i++) {
                        plot.level().setBlock(plot.first(spots.get(i)), blocks[i], FLAGS);
                    }
                    return true;
                },
                plot -> {
                    write(plot, plot.first(spots.get(0)), held[0]);
                    container(plot, spots.get(1)).setItem(3, new ItemStack(Items.DIAMOND, 5));
                    plot.command("data merge block " + at(plot.first(spots.get(2))) + sherds(held[2]));
                    EditContainerTests.use(plot.player(), plot.level(), plot.first(spots.get(3)), new ItemStack(Items.PIG_SPAWN_EGG));
                    return true;
                },
                plot -> {
                    for (int i = 0; i < blocks.length; i++) {
                        for (BlockPos copy : plot.copies(spots.get(i))) {
                            check(data(plot, copy).contains(held[i]), blocks[i].getBlock() + " at " + copy.toShortString() + " doesn't hold " + held[i] + ": " + data(plot, copy));
                        }
                    }
                    check(plot.unsaved() == blocks.length, blocks.length + " changed spots count as " + plot.unsaved() + " unsaved");
                    plot.save(blocks.length, "the new blocks");
                    for (int i = 0; i < blocks.length; i++) {
                        BlockPatches.Patch patch = spots.get(i).patch();
                        check(patch != null && String.valueOf(patch.nbt()).contains(held[i]), "the save kept " + patch + ", without " + held[i]);
                    }
                    check(plot.unsaved() == 0, plot.unsaved() + " changes are left right after the save");
                    plot.save(0, "a second save");
                    // Only the text changes, on a sign already saved, and in another copy than before.
                    write(plot, plot.copies(spots.get(0)).get(1), "second words");
                    return true;
                },
                plot -> {
                    check(data(plot, plot.first(spots.get(0))).contains("second words"), "new text in one copy isn't in the first: " + data(plot, plot.first(spots.get(0))));
                    check(plot.unsaved() == 1, "new text on a saved sign counts as " + plot.unsaved() + " unsaved, not 1");
                    plot.save(1, "the sign's new text");
                    check(String.valueOf(spots.get(0).patch().nbt()).contains("second words"), "the save kept " + spots.get(0).patch());
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    for (BlockPos copy : plot.copies(spots.get(0))) {
                        check(data(plot, copy).contains("second words"), "after a discard the saved sign at " + copy.toShortString() + " holds " + data(plot, copy));
                    }
                    check(plot.unsaved() == 0, plot.unsaved() + " changes count as unsaved after a discard");
                    plot.save(0, "a save right after a discard");
                    write(plot, plot.first(spots.get(0)), "third words");
                    // With the same seed, so the same pieces are placed at the same spots.
                    EditSessions.Result rerolled = EditSessions.reroll(plot.player(), EditSessions.seed(OUTPOST));
                    check(rerolled.done(), "rerolling was refused: " + rerolled.message().getString());
                    return true;
                },
                plot -> {
                    for (BlockPos copy : plot.copies(spots.get(0))) {
                        check(data(plot, copy).contains("third words"), "after a reroll the sign at " + copy.toShortString() + " lost its unsaved text: " + data(plot, copy));
                    }
                    check(plot.unsaved() == 1, "after a reroll the sign's unsaved text counts as " + plot.unsaved() + " changes, not 1");
                    return true;
                }), () -> { });
    }

    /**
     * What the game does with a block's data by itself isn't a change: a furnace burning, loot rolled as
     * a player opens a chest or brushes suspicious sand, the loot seeds that differ between two copies of
     * the template's own chest, and, where the game still does that, a player head getting its skin, whether
     * it has its player's name or only their id. So is loot rolled outside the pieces. Items put in the
     * opened chest are a change.
     */
    public static void editDataTheGameChangesIsNotCounted(GameTestHelper helper) {
        List<Target> spots = new ArrayList<>();
        play(helper, List.of(
                plot -> {
                    spots.addAll(solid(plot, 5));
                    // Not with /setblock, which updates the blocks beside them too.
                    plot.level().setBlock(plot.first(spots.get(0)), Blocks.CHEST.defaultBlockState(), FLAGS);
                    plot.command("data merge block " + at(plot.first(spots.get(0))) + " {LootTable:\"minecraft:chests/simple_dungeon\"}");
                    plot.level().setBlock(plot.first(spots.get(1)), Blocks.SUSPICIOUS_SAND.defaultBlockState(), FLAGS);
                    plot.command("data merge block " + at(plot.first(spots.get(1))) + " {LootTable:\"minecraft:archaeology/desert_pyramid\"}");
                    plot.level().setBlock(plot.first(spots.get(2)), Blocks.FURNACE.defaultBlockState(), FLAGS);
                    container(plot, spots.get(2)).setItem(0, new ItemStack(Items.RAW_IRON, 8));
                    container(plot, spots.get(2)).setItem(1, new ItemStack(Items.COAL, 8));
                    plot.level().setBlock(plot.first(spots.get(3)), Blocks.PLAYER_HEAD.defaultBlockState(), FLAGS);
                    skin(plot, plot.first(spots.get(3)), null);
                    plot.level().setBlock(plot.first(spots.get(4)), Blocks.PLAYER_HEAD.defaultBlockState(), FLAGS);
                    namelessSkin(plot, plot.first(spots.get(4)), null);
                    return true;
                },
                plot -> {
                    if (!plot.level().getBlockState(plot.first(spots.get(2))).getValue(AbstractFurnaceBlock.LIT)) {
                        return false;
                    }
                    plot.save(5, "the new blocks");
                    return true;
                },
                plot -> {
                    if (container(plot, spots.get(2)).getItem(2).isEmpty()) {
                        return false;
                    }
                    check(plot.unsaved() == 0, "a furnace burning by itself counts as " + plot.unsaved() + " unsaved");
                    // As a player opening it does.
                    ((RandomizableContainerBlockEntity) plot.level().getBlockEntity(plot.first(spots.get(0)))).unpackLootTable(plot.player());
                    brush(plot, plot.first(spots.get(1)));
                    //? if <1.21.11 {
                    skin(plot, plot.first(spots.get(3)), "Yg==");
                    namelessSkin(plot, plot.first(spots.get(4)), "Yg==");
                    //?}
                    rollOutsidePieces(plot);
                    // Each copy of the template's chest got a loot seed of its own; noted as changed, with nothing in it changed.
                    plot.copies(ownChest(plot)).forEach(copy -> plot.level().getBlockEntity(copy).setChanged());
                    return true;
                },
                plot -> {
                    String opened = data(plot, plot.first(spots.get(0)));
                    check(!opened.contains("LootTable") && opened.contains("minecraft:"), "opening the chest didn't roll its loot: " + opened);
                    String brushed = data(plot, plot.first(spots.get(1)));
                    check(!brushed.contains("LootTable"), "brushing the sand didn't roll its loot: " + brushed);
                    check(plot.unsaved() == 0, "rolled loot, loot seeds or a head's skin count as " + plot.unsaved() + " unsaved: "
                            + plot.placed().changes(plot.level(), false).inPieces());
                    plot.save(0, "a save after only opening and brushing");
                    container(plot, spots.get(0)).clearContent();
                    container(plot, spots.get(0)).setItem(0, new ItemStack(Items.DIAMOND));
                    return true;
                },
                plot -> {
                    check(plot.unsaved() == 1, "an item put in an opened loot chest counts as " + plot.unsaved() + " unsaved, not 1");
                    plot.save(1, "the opened chest with a diamond");
                    String kept = String.valueOf(spots.get(0).patch().nbt());
                    check(kept.contains("minecraft:diamond") && !kept.contains("LootTable"), "the save kept " + kept + " for a chest opened and filled by hand");
                    return true;
                }), () -> { });
    }

    /** The chests a structure's code builds, as the desert pyramid's are, are placed with their loot. */
    public static void editCodeBuiltChestsHaveTheirLoot(GameTestHelper helper) {
        ResourceLocation pyramid = Ids.parse("desert_pyramid");
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        EditSessions.Result entered = EditSessions.enter(player, pyramid);
        List<String> chests = new ArrayList<>();
        boolean[] looked = {false};
        helper.succeedWhen(() -> {
            if (!looked[0]) {
                PlacedStructure placed = entered.done() ? EditCopyTests.placedInRealTime(pyramid) : null;
                helper.assertTrue(!entered.done() || placed != null, "the desert pyramid isn't placed yet");
                if (placed != null) {
                    BlockPos.betweenClosedStream(placed.area()).filter(pos -> level.getBlockState(pos).is(Blocks.CHEST))
                            .forEach(pos -> chests.add(String.valueOf(level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity chest
                                    ? data(new Plot(level.getServer(), level, player, null), chest.getBlockPos()) : null)));
                }
                looked[0] = true;
                EditSessions.leave(player);
                ServerConfig.set(before);
            }
            helper.assertTrue(entered.done(), "editing the desert pyramid was refused: " + entered.message().getString());
            helper.assertTrue(chests.size() == 4 && chests.stream().allMatch(data -> data.contains("minecraft:chests/desert_pyramid")),
                    "the desert pyramid's chests hold " + chests);
        });
    }

    /**
     * The mod's own data of a changed block is known: the template's loot chest broken and saved, then put
     * back with other items, is saved with them and has them after /reload. Given its own loot back, it
     * takes the saved change back, and shows its loot when it's placed again before the next /reload.
     * An entry from before the mod's own data was kept still works, and is then never taken back for it.
     */
    public static void editDataGoesBackToTheModsOwn(GameTestHelper helper) {
        Target[] chest = {null};
        BlockState[] state = {null};
        String[] table = {null};
        List<CompletableFuture<Void>> reloading = new ArrayList<>();
        int[] reloadsBefore = {0};
        MinecraftServer main = helper.getLevel().getServer();
        play(helper, List.of(
                plot -> {
                    chest[0] = ownChest(plot);
                    state[0] = plot.level().getBlockState(plot.first(chest[0]));
                    table[0] = Nbt.string(tag(plot, plot.first(chest[0])), "LootTable");
                    // Templates can leave out which block entity their data is for.
                    plot.placed().spotAt(plot.first(chest[0])).nbt().remove("id");
                    container(plot, chest[0]).setChanged();
                    return true;
                },
                plot -> {
                    check(plot.unsaved() == 0, "a chest whose template doesn't say what its data is for counts as " + plot.unsaved() + " unsaved");
                    plot.level().setBlock(plot.first(chest[0]), Blocks.AIR.defaultBlockState(), FLAGS);
                    return true;
                },
                plot -> {
                    plot.save(1, "the broken chest");
                    plot.level().setBlock(plot.first(chest[0]), state[0], FLAGS);
                    container(plot, chest[0]).setItem(0, new ItemStack(Items.DIAMOND));
                    return true;
                },
                plot -> {
                    plot.save(1, "the chest put back with a diamond");
                    BlockPatches.Patch patch = chest[0].patch();
                    check(patch != null && String.valueOf(patch.nbt()).contains("minecraft:diamond"), "the chest put back with a diamond was saved as " + patch);
                    EditSessions.leave(plot.player());
                    reloadsBefore[0] = JesServer.reloads();
                    reloading.add(TestSupport.reload(plot.server()));
                    return true;
                },
                plot -> {
                    if (!reloading.get(0).isDone() || JesServer.reloads() <= reloadsBefore[0]) {
                        return false;
                    }
                    // JES read server.json5 again for the /reload, which doesn't give the test's player Pack tools.
                    ServerConfig.set(packToolsFor(0));
                    String loaded = loaded(plot, chest[0]);
                    check(loaded.contains("minecraft:diamond") && !loaded.contains("LootTable"), "after /reload the template's chest holds " + loaded);
                    EditSessions.Result entered = EditSessions.enter(plot.player(), OUTPOST);
                    check(entered.done(), "editing again was refused: " + entered.message().getString());
                    return true;
                },
                plot -> {
                    BlockPos first = plot.first(chest[0]);
                    state[0] = plot.level().getBlockState(first);
                    check(data(plot, first).contains("minecraft:diamond"), "placed again after /reload the chest holds " + data(plot, first));
                    check(plot.unsaved() == 0, plot.unsaved() + " changes count as unsaved after the /reload");
                    ownLoot(plot, chest[0], table[0]);
                    return true;
                },
                plot -> {
                    plot.save(1, "the chest with its own loot again");
                    check(chest[0].patch() == null, "the chest has its own loot again, but the saved change is still there: " + chest[0].patch());
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    for (BlockPos copy : plot.copies(chest[0])) {
                        String now = data(plot, copy);
                        check(now.contains(table[0]) && !now.contains("minecraft:diamond"), "placed again before /reload the chest at " + copy.toShortString() + " holds " + now);
                    }
                    check(plot.unsaved() == 0, plot.unsaved() + " changes count as unsaved after the change was taken back");
                    container(plot, chest[0]).setItem(0, new ItemStack(Items.EMERALD));
                    return true;
                },
                plot -> {
                    plot.save(1, "the chest with an emerald");
                    changeOriginals(plot.folder(), "{not data");
                    check(chest[0].patch() != null && chest[0].patch().originalNbt() == null, "an entry whose own data is broken is read as " + chest[0].patch());
                    changeOriginals(plot.folder(), null);
                    check(chest[0].patch() != null, "an entry without the mod's own data isn't read");
                    ownLoot(plot, chest[0], table[0]);
                    return true;
                },
                plot -> {
                    plot.save(1, "the chest's own loot over an entry that doesn't know it");
                    BlockPatches.Patch patch = chest[0].patch();
                    check(patch != null && String.valueOf(patch.nbt()).contains(table[0]), "with the mod's own data unknown, the save kept " + patch);
                    return true;
                }), () -> {
                    // As after a /reload: the changed template and what was worked out from it are dropped, so later tests get their own.
                    if (chest[0] != null) {
                        ((StructureTemplateManagerAccessor) main.getStructureManager()).justenoughstructures$loaded().remove(chest[0].template());
                    }
                    JesServer.invalidate();
                    LootIndexStore.refresh(main);
                });
    }

    /**
     * Plays {@code steps} in the outpost's plot, each {@link #STEP_TICKS} after the one before and once the
     * structure is placed, if the player is editing, again each tick while it says false. {@code after}
     * tidies up, however it ends.
     */
    static void play(GameTestHelper helper, List<Predicate<Plot>> steps, Runnable after) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        Path folder;
        try {
            folder = Files.createTempDirectory("jes-edit-data");
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        LootOverrides.setFolder(folder);
        BlockPatches.reloaded();
        MobPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        ServerLevel level = EditPlots.level(server);
        Plot plot = new Plot(server, level, player, folder);
        String[] failed = {null};
        int[] step = {0};
        long[] last = {level.getGameTime()};
        Runnable tidy = () -> {
            step[0] = steps.size();
            EditSessions.leave(player);
            LootOverrides.setFolder(null);
            BlockPatches.reloaded();
            MobPatches.reloaded();
            ServerConfig.set(before);
            after.run();
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            tidy.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            if (step[0] == steps.size()) {
                return;
            }
            if (player.level().dimension().equals(EditPlots.LEVEL) && EditCopyTests.placedInRealTime(OUTPOST) == null) {
                // What a reroll carries along reaches the other copies the tick after it's placed.
                last[0] = level.getGameTime();
            }
            helper.assertTrue(level.getGameTime() - last[0] >= STEP_TICKS, "step " + step[0] + " waits");
            try {
                if (steps.get(step[0]).test(plot)) {
                    step[0]++;
                    last[0] = level.getGameTime();
                }
            } catch (RuntimeException e) {
                failed[0] = "step " + step[0] + ": " + (e instanceof IllegalStateException ? e.getMessage() : e.toString());
                tidy.run();
                helper.fail(failed[0]);
            }
            helper.assertTrue(step[0] == steps.size(), "step " + step[0] + " is next");
            tidy.run();
        });
    }

    static void check(boolean ok, String problem) {
        if (!ok) {
            throw new IllegalStateException(problem);
        }
    }

    /** {@code count} spots holding full blocks without data, each shown by at least two copies of its piece. */
    static List<Target> solid(Plot plot, int count) {
        List<Target> solid = copied(plot, spot -> isSolid(plot, spot));
        check(solid.size() >= count, "the outpost has only " + solid.size() + " solid spots in two copies");
        return solid.subList(0, count);
    }

    static boolean isSolid(Plot plot, EditPlaceTests.Spot spot) {
        return !spot.expected().isAir() && !spot.expected().is(Blocks.JIGSAW) && !spot.expected().hasBlockEntity()
                && spot.expected().isCollisionShapeFullBlock(plot.level(), BlockPos.ZERO);
    }

    /** The template's own loot chest, shown by at least two copies of its piece. */
    static Target ownChest(Plot plot) {
        return copied(plot, spot -> spot.expected().is(Blocks.CHEST)).stream().filter(target -> data(plot, plot.first(target)).contains("LootTable"))
                .findFirst().orElseThrow(() -> new IllegalStateException("the outpost has no loot chest in two copies"));
    }

    static List<Target> copied(Plot plot, Predicate<EditPlaceTests.Spot> wanted) {
        return found(plot, wanted).entrySet().stream().filter(entry -> entry.getValue().size() > 1).map(Map.Entry::getKey).toList();
    }

    /** The template spots wanted, with each place in the plot that shows one, lowest first so it's the same each time. */
    static Map<Target, List<BlockPos>> found(Plot plot, Predicate<EditPlaceTests.Spot> wanted) {
        Map<Target, List<BlockPos>> found = new LinkedHashMap<>();
        EditPlaceTests.owned(plot.placed()).entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            EditPlaceTests.Spot spot = entry.getValue();
            BlockPos world = BlockPos.of(entry.getKey());
            PlacedStructure.Change owner = plot.placed().spotAt(world);
            if (owner != null && owner.piece() == spot.piece() && wanted.test(spot)) {
                found.computeIfAbsent(new Target(spot.piece().template().id(), spot.piece().palette(), spot.local()), target -> new ArrayList<>()).add(world);
            }
        });
        return found;
    }

    static Container container(Plot plot, Target target) {
        return (Container) plot.level().getBlockEntity(plot.first(target));
    }

    static String at(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static void write(Plot plot, BlockPos pos, String text) {
        SignBlockEntity sign = (SignBlockEntity) plot.level().getBlockEntity(pos);
        //? if >=26.3 {
        /*List<Component> lines = List.of(Component.literal(text), Component.empty(), Component.empty(), Component.empty());
        sign.updateText(old -> new net.minecraft.world.level.block.entity.SignText(lines, lines, old.getColor(), old.hasGlowingText()),
                net.minecraft.world.level.block.entity.SignTextSlot.FRONT);
        *///?} else {
        sign.updateText(old -> old.setMessage(0, Component.literal(text)), true);
        //?}
    }

    /** A pot's data with one sherd in it, as the game keeps it. */
    private static String sherds(String sherd) {
        //? if >=26.3 {
        /*return " {sherds:{front:{id:\"" + sherd + "\"}}}";
        *///?} else {
        return " {sherds:[\"" + sherd + "\",\"minecraft:brick\",\"minecraft:brick\",\"minecraft:brick\"]}";
        //?}
    }

    /** Brushes suspicious sand once, which rolls its loot, then puts its block back as it was. */
    private static void brush(Plot plot, BlockPos pos) {
        BrushableBlockEntity sand = (BrushableBlockEntity) plot.level().getBlockEntity(pos);
        //? if >=1.21.11 {
        /*sand.brush(plot.level().getGameTime(), plot.level(), plot.player(), Direction.UP, new ItemStack(Items.BRUSH));
        *///?} else {
        sand.brush(plot.level().getGameTime(), plot.player(), Direction.UP);
        //?}
        plot.level().setBlock(pos, Blocks.SUSPICIOUS_SAND.defaultBlockState(), FLAGS);
    }

    /**
     * Gives a player head an owner, whose skin has arrived unless that's null, as the game has it some
     * time after a head is placed. From 26.1 it doesn't, so there only a command or another mod does.
     * No player can have this name, so the game finds no other skin.
     */
    static void skin(Plot plot, BlockPos pos, String texture) {
        //? if <1.21.11 {
        com.mojang.authlib.GameProfile profile = new com.mojang.authlib.GameProfile(
                java.util.UUID.nameUUIDFromBytes(String.valueOf(texture).getBytes(java.nio.charset.StandardCharsets.UTF_8)), "not-a-player");
        if (texture != null) {
            profile.getProperties().put("textures", new com.mojang.authlib.properties.Property("textures", texture));
        }
        net.minecraft.world.level.block.entity.SkullBlockEntity head = (net.minecraft.world.level.block.entity.SkullBlockEntity) plot.level().getBlockEntity(pos);
        //? if >=1.21 {
        /*head.setOwner(new net.minecraft.world.item.component.ResolvableProfile(profile));
        *///?} else {
        head.setOwner(profile);
        //?}
        //?} else {
        /*String skin = texture == null ? "" : ",properties:[{name:\"textures\",value:\"" + texture + "\"}]";
        plot.command("data merge block " + at(pos) + " {profile:{name:\"not-a-player\"" + skin + "}}");
        check(texture == null || data(plot, pos).contains(texture), "the head holds " + data(plot, pos));
        *///?}
    }

    private static CompoundTag tag(Plot plot, BlockPos pos) {
        BlockEntity blockEntity = plot.level().getBlockEntity(pos);
        check(blockEntity != null, "nothing at " + pos.toShortString() + " holds data: " + plot.level().getBlockState(pos));
        //? if >=1.21 {
        /*return blockEntity.saveWithoutMetadata(plot.level().registryAccess());
        *///?} else {
        return blockEntity.saveWithoutMetadata();
        //?}
    }

    static String data(Plot plot, BlockPos pos) {
        return tag(plot, pos).toString();
    }

    /** Gives a head a player it has only the id of, with their skin unless that's null. */
    static void namelessSkin(Plot plot, BlockPos pos, String texture) {
        //? if >=1.21 {
        /*String skin = texture == null ? "" : ",properties:[{name:\"textures\",value:\"" + texture + "\"}]";
        plot.command("data merge block " + at(pos) + " {profile:{id:[I;1,2,3,4]" + skin + "}}");
        *///?} else {
        String skin = texture == null ? "" : ",Properties:{textures:[{Value:\"" + texture + "\"}]}";
        plot.command("data merge block " + at(pos) + " {SkullOwner:{Id:[I;1,2,3,4]" + skin + "}}");
        //?}
        check(texture == null || data(plot, pos).contains(texture), "the nameless head holds " + data(plot, pos));
    }

    /** Opens a loot chest put between the pieces, and takes it away again. */
    private static void rollOutsidePieces(Plot plot) {
        BlockPos between = BlockPos.betweenClosedStream(plot.placed().area()).map(BlockPos::immutable)
                .filter(pos -> plot.placed().spotAt(pos) == null && plot.placed().pieceAt(pos) == null && plot.level().getBlockState(pos).isAir())
                .findFirst().orElseThrow(() -> new IllegalStateException("there's no room between the pieces"));
        plot.level().setBlock(between, Blocks.CHEST.defaultBlockState(), FLAGS);
        plot.command("data merge block " + at(between) + " {LootTable:\"minecraft:chests/simple_dungeon\"}");
        ((RandomizableContainerBlockEntity) plot.level().getBlockEntity(between)).unpackLootTable(plot.player());
        check(!data(plot, between).contains("LootTable"), "opening the chest between the pieces didn't roll its loot");
        plot.level().removeBlockEntity(between);
        plot.level().setBlock(between, Blocks.AIR.defaultBlockState(), FLAGS);
    }

    /** Takes the chest's items out and gives it the loot table its template had, as it was before anyone changed it. */
    private static void ownLoot(Plot plot, Target chest, String table) {
        container(plot, chest).clearContent();
        plot.command("data merge block " + at(plot.first(chest)) + " {LootTable:\"" + table + "\"}");
    }

    /** What the template loaded now has in a spot's data. */
    private static String loaded(Plot plot, Target target) {
        StructureTemplate template = plot.server().getStructureManager().get(target.template()).orElseThrow();
        for (StructureTemplate.StructureBlockInfo info : ((StructureTemplateAccessor) template).justenoughstructures$palettes().get(target.palette()).blocks()) {
            if (info.pos().equals(target.local())) {
                return String.valueOf(info.nbt());
            }
        }
        return "nothing";
    }

    /** Puts {@code data} as the mod's own in every entry in blocks.json, or takes it out if that's null, as entries saved before it was kept have none. */
    private static void changeOriginals(Path folder, String data) {
        Path file = folder.resolve("blocks.json");
        try {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            json.getAsJsonArray("patches").forEach(entry -> {
                entry.getAsJsonObject().remove("original_nbt");
                if (data != null) {
                    entry.getAsJsonObject().addProperty("original_nbt", data);
                }
            });
            Files.writeString(file, json.toString());
        } catch (IOException e) {
            throw new IllegalStateException("couldn't change blocks.json", e);
        }
        BlockPatches.load();
    }
}
