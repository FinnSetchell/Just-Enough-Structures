package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.copy;
import static com.finndog.justenoughstructures.gametest.TestSupport.key;
import static com.finndog.justenoughstructures.gametest.TestSupport.reload;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Blocks changed in one palette of a structure template, saved in blocks.json. A shipwreck piece is
 * used, as it has eight palettes, one for each kind of wood. Tests that write files use a fresh
 * temporary folder.
 */
public final class BlockEditTests {
    private static final ResourceLocation WRECK = Ids.parse("shipwreck/upsidedown_backhalf");
    /** The palette edited. Not the first, so a mix-up with palette 0 shows. */
    private static final int PALETTE = 2;
    private static final String LOOT = "minecraft:chests/igloo_chest";

    private BlockEditTests() {
    }

    /** Three changes to one palette: one block replaced, one taken out, and a barrel with loot added where there was nothing. */
    private record Spots(BlockPos replaced, BlockPos removed, BlockPos added) {
        List<BlockPatches.Edit> edits() {
            CompoundTag barrel = new CompoundTag();
            barrel.putString("LootTable", LOOT);
            return List.of(new BlockPatches.Edit(replaced, Blocks.GOLD_BLOCK.defaultBlockState(), null),
                    new BlockPatches.Edit(removed, null, null),
                    new BlockPatches.Edit(added, Blocks.BARREL.defaultBlockState(), barrel));
        }
    }

    private static Path freshFolder() {
        try {
            Path dir = Files.createTempDirectory("jes-blocks");
            LootOverrides.setFolder(dir);
            BlockPatches.load();
            return dir;
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
    }

    private static void leaveFolder() {
        LootOverrides.setFolder(null);
        BlockPatches.load();
    }

    private static List<StructureTemplate.Palette> palettes(StructureTemplate template) {
        return ((StructureTemplateAccessor) template).justenoughstructures$palettes();
    }

    private static StructureTemplate.StructureBlockInfo at(StructureTemplate.Palette palette, BlockPos pos) {
        for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
            if (info.pos().equals(pos)) {
                return info;
            }
        }
        return null;
    }

    /** Two plain blocks in the edited palette, and a spot inside the piece where it has none. */
    private static Spots spots(StructureTemplate template) {
        StructureTemplate.Palette palette = palettes(template).get(PALETTE);
        List<BlockPos> plain = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
            if (info.nbt() == null && !info.state().isAir() && !info.state().is(Blocks.GOLD_BLOCK)) {
                plain.add(info.pos());
            }
        }
        BlockPos empty = null;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(template.getSize().getX() - 1, template.getSize().getY() - 1, template.getSize().getZ() - 1))) {
            if (at(palette, pos) == null) {
                empty = pos.immutable();
                break;
            }
        }
        if (plain.size() < 2 || empty == null) {
            throw new AssertionError("the shipwreck piece doesn't have two plain blocks and an empty spot in palette " + PALETTE);
        }
        return new Spots(plain.get(0), plain.get(plain.size() - 1), empty);
    }

    /** Null if palette {@link #PALETTE} of {@code edited} has exactly the three changes on top of {@code own}, else what's wrong. */
    private static String checkEdited(StructureTemplate own, StructureTemplate edited, Spots spots) {
        StructureTemplate.Palette palette = palettes(edited).get(PALETTE);
        StructureTemplate.StructureBlockInfo replaced = at(palette, spots.replaced());
        if (replaced == null || !replaced.state().is(Blocks.GOLD_BLOCK)) {
            return "the replaced block is " + replaced + ", not gold";
        }
        if (palette.blocks(Blocks.GOLD_BLOCK).stream().noneMatch(info -> info.pos().equals(spots.replaced()))) {
            return "the palette's blocks by kind don't have the gold block";
        }
        if (at(palette, spots.removed()) != null) {
            return "the taken out block is still there: " + at(palette, spots.removed());
        }
        StructureTemplate.StructureBlockInfo added = at(palette, spots.added());
        if (added == null || !added.state().is(Blocks.BARREL) || added.nbt() == null || !LOOT.equals(Nbt.string(added.nbt(), "LootTable"))) {
            return "the added barrel is " + added;
        }
        // Block entities go last, as the game places them after the blocks around them.
        List<StructureTemplate.StructureBlockInfo> blocks = palette.blocks();
        int barrel = blocks.indexOf(added);
        for (int i = barrel + 1; i < blocks.size(); i++) {
            if (blocks.get(i).nbt() == null) {
                return "a plain block comes after the added barrel: " + blocks.get(i);
            }
        }
        List<StructureTemplate.StructureBlockInfo> others = new ArrayList<>(palettes(own).get(PALETTE).blocks());
        others.removeIf(info -> info.pos().equals(spots.replaced()) || info.pos().equals(spots.removed()));
        List<StructureTemplate.StructureBlockInfo> rest = new ArrayList<>(blocks);
        rest.removeIf(info -> info.pos().equals(spots.replaced()) || info.pos().equals(spots.added()));
        if (!others.equals(rest)) {
            return "blocks the edits don't name were changed or moved";
        }
        return otherPalettesAsTheyWere(own, edited);
    }

    private static String otherPalettesAsTheyWere(StructureTemplate own, StructureTemplate edited) {
        if (palettes(own).size() != palettes(edited).size()) {
            return "the piece has " + palettes(edited).size() + " palettes, not " + palettes(own).size();
        }
        for (int i = 0; i < palettes(own).size(); i++) {
            if (i != PALETTE && !palettes(own).get(i).blocks().equals(palettes(edited).get(i).blocks())) {
                return "palette " + i + " was changed by an edit to palette " + PALETTE;
            }
        }
        return null;
    }

    private static String allAsTheyWere(StructureTemplate own, StructureTemplate edited) {
        if (!palettes(own).get(PALETTE).blocks().equals(palettes(edited).get(PALETTE).blocks())) {
            return "palette " + PALETTE + " was changed";
        }
        return otherPalettesAsTheyWere(own, edited);
    }

    /**
     * Edits saved through the API change only their own palette, with the template's own blocks
     * remembered in the file. One whose spot no longer holds the block it was made against, one for a
     * block from a mod that isn't there, and nonsense change nothing, and without the file nothing
     * changes either.
     */
    public static void blockEditsChangeOnlyTheirPalette(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        // Loaded before any edit exists, so the copy the game shares is never edited by this test.
        StructureTemplate wreck = server.getStructureManager().get(WRECK).orElse(null);
        helper.assertTrue(wreck != null && palettes(wreck).size() > PALETTE, "the shipwreck piece didn't load with its palettes");
        Spots spots = spots(wreck);
        StructureTemplate own = copy(wreck);
        BlockState removedState = at(palettes(wreck).get(PALETTE), spots.removed()).state();
        Path dir = freshFolder();
        try {
            Component saved = BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, spots.edits());
            helper.assertTrue(key(saved).endsWith("block.saved"), "saving got " + saved.getString());
            Path file = dir.resolve("blocks.json");
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            JsonArray patches = json.getAsJsonArray("patches");
            helper.assertTrue(patches.size() == 3, "the file has " + patches.size() + " edits, not 3: " + json);
            JsonObject removed = patches.get(1).getAsJsonObject();
            helper.assertTrue(removed.get("palette").getAsInt() == PALETTE && "void".equals(removed.get("block").getAsString())
                    && removed.getAsJsonObject("original").get("Name").getAsString().equals(BuiltInRegistries.BLOCK.getKey(removedState.getBlock()).toString()),
                    "the taken out block was saved as " + removed);
            helper.assertTrue("void".equals(patches.get(2).getAsJsonObject().get("original").getAsString()),
                    "the added barrel's spot wasn't saved as empty: " + patches.get(2));

            StructureTemplate edited = copy(wreck);
            // The palette's blocks by kind are filled before the edits, so a stale copy would show.
            palettes(edited).get(PALETTE).blocks(Blocks.GOLD_BLOCK);
            BlockPatches.apply(WRECK, edited);
            String problem = checkEdited(own, edited, spots);
            helper.assertTrue(problem == null, String.valueOf(problem));
            helper.assertTrue(allAsTheyWere(own, wreck) == null, "editing a copy changed the loaded piece");

            // The mod changed the block since (here: the edit was made against emerald), a block from a mod that's
            // gone, a palette the piece doesn't have, and nonsense: none of them apply, each is logged once, and nothing throws.
            BlockPos far = spots.added().above();
            Files.writeString(file, """
                    {"patches": [
                      {"template": "%1$s", "palette": %2$d, "pos": [%3$d, %4$d, %5$d], "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}},
                      {"template": "%1$s", "palette": %2$d, "pos": [%6$d, %7$d, %8$d], "original": "void", "block": {"Name": "nosuchmod:thing"}},
                      {"template": "%1$s", "palette": 99, "pos": [0, 0, 0], "original": "void", "block": {"Name": "minecraft:gold_block"}},
                      {"template": "%1$s", "palette": %2$d, "pos": "here"},
                      7
                    ]}
                    """.formatted(WRECK, PALETTE, spots.replaced().getX(), spots.replaced().getY(), spots.replaced().getZ(), far.getX(), far.getY(), far.getZ()));
            BlockPatches.load();
            StructureTemplate stale = copy(wreck);
            BlockPatches.apply(WRECK, stale);
            BlockPatches.apply(WRECK, stale);
            helper.assertTrue(allAsTheyWere(own, stale) == null, "an edit that no longer fits changed the piece: " + allAsTheyWere(own, stale));
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(WRECK, PALETTE, spots.replaced())), "the edit that no longer fits wasn't logged");
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(WRECK, PALETTE, far)), "the edit with a missing block wasn't logged");
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(WRECK, 99, BlockPos.ZERO)), "the edit for a missing palette wasn't logged");

            // Without the file, nothing changes.
            Files.delete(file);
            BlockPatches.load();
            StructureTemplate untouched = copy(wreck);
            BlockPatches.apply(WRECK, untouched);
            helper.assertTrue(allAsTheyWere(own, untouched) == null, "the piece changed with no file of edits");

            // Taking the edits back keeps them in the file's list of removed ones.
            BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, spots.edits());
            Component back = BlockPatches.remove(WRECK, PALETTE, List.of(spots.replaced(), spots.removed(), spots.added()));
            helper.assertTrue(key(back).endsWith("block.removed"), "taking the edits back got " + back.getString());
            json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            helper.assertTrue(json.getAsJsonArray("patches").isEmpty() && json.getAsJsonArray("removed").size() == 3,
                    "the edits taken back weren't kept aside: " + json);
            helper.assertTrue(key(BlockPatches.remove(WRECK, PALETTE, List.of(spots.replaced()))).endsWith("block.none"), "taking an edit back twice didn't say so");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * After /reload the game's own copy of the piece has the edits, so placing it puts them in the
     * world, and its other palettes are as they were. After taking them back and another /reload, the
     * piece is its own again.
     */
    public static void blockEditsApplyOnReload(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        StructureTemplate wreck = server.getStructureManager().get(WRECK).orElse(null);
        helper.assertTrue(wreck != null && palettes(wreck).size() > PALETTE, "the shipwreck piece didn't load with its palettes");
        Spots spots = spots(wreck);
        StructureTemplate own = copy(wreck);
        freshFolder();
        Component saved = BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, spots.edits());
        if (!key(saved).endsWith("block.saved")) {
            leaveFolder();
            helper.fail("saving the edits got " + saved.getString());
            return;
        }
        CompletableFuture<Void> first = reload(server);
        AtomicReference<CompletableFuture<Void>> second = new AtomicReference<>();
        String[] problems = new String[2];
        boolean[] checked = new boolean[2];
        helper.succeedWhen(() -> {
            helper.assertTrue(first.isDone(), "still reloading");
            if (second.get() == null) {
                StructureTemplate reloaded = server.getStructureManager().get(WRECK).orElse(null);
                problems[0] = reloaded == null ? "the piece didn't load after /reload" : checkEdited(own, reloaded, spots);
                if (problems[0] == null) {
                    problems[0] = placed(level, helper.absolutePos(BlockPos.ZERO).above(12), reloaded, spots);
                }
                checked[0] = true;
                BlockPatches.remove(WRECK, PALETTE, List.of(spots.replaced(), spots.removed(), spots.added()));
                second.set(reload(server));
            }
            helper.assertTrue(second.get().isDone(), "still reloading");
            if (!checked[1]) {
                StructureTemplate reloaded = server.getStructureManager().get(WRECK).orElse(null);
                problems[1] = reloaded == null ? "the piece didn't load after the second /reload" : allAsTheyWere(own, reloaded);
                checked[1] = true;
                leaveFolder();
            }
            helper.assertTrue(problems[0] == null, "after /reload: " + problems[0]);
            helper.assertTrue(problems[1] == null, "after taking the edits back and /reload: " + problems[1]);
        });
    }

    /** Places the edited palette of the piece at {@code at}, as /place template does, checks the three spots, and clears it away. Null if all is right. */
    private static String placed(ServerLevel level, BlockPos at, StructureTemplate piece, Spots spots) {
        long seed = 0;
        while (RandomSource.create(seed).nextInt(palettes(piece).size()) != PALETTE) {
            seed++;
        }
        StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(true).setRandom(RandomSource.create(seed));
        try {
            if (!piece.placeInWorld(level, at, at, settings, RandomSource.create(seed), 2)) {
                return "the piece couldn't be placed";
            }
            if (!level.getBlockState(at.offset(spots.replaced())).is(Blocks.GOLD_BLOCK)) {
                return "the placed piece has " + level.getBlockState(at.offset(spots.replaced())) + " where the edit put gold";
            }
            if (!level.getBlockState(at.offset(spots.removed())).isAir()) {
                return "the placed piece has " + level.getBlockState(at.offset(spots.removed())) + " where the edit took the block out";
            }
            if (!level.getBlockState(at.offset(spots.added())).is(Blocks.BARREL)) {
                return "the placed piece has " + level.getBlockState(at.offset(spots.added())) + " where the edit added a barrel";
            }
            return null;
        } finally {
            for (BlockPos pos : BlockPos.betweenClosed(at, at.offset(piece.getSize()))) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }
}
