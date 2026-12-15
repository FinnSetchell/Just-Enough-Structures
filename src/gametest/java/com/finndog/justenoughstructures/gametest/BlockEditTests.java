package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.copy;
import static com.finndog.justenoughstructures.gametest.TestSupport.key;
import static com.finndog.justenoughstructures.gametest.TestSupport.reload;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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
            // As after a /reload, so edits other tests took back or replaced are forgotten.
            BlockPatches.reloaded();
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
            Component saved = BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, spots.edits()).message();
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
                      {"template": "%1$s", "pos": [1, 1, 1], "original": "void", "block": {"Name": "minecraft:gold_block"}},
                      {"template": "%1$s", "palette": -2, "pos": [1, 1, 1], "original": "void", "block": {"Name": "minecraft:gold_block"}},
                      {"template": "Not A Template!", "palette": %2$d, "pos": [1, 1, 1], "original": "void", "block": {"Name": "minecraft:gold_block"}},
                      7
                    ]}
                    """.formatted(WRECK, PALETTE, spots.replaced().getX(), spots.replaced().getY(), spots.replaced().getZ(), far.getX(), far.getY(), far.getZ()));
            JsonArray written = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("patches");
            BlockPatches.load();
            StructureTemplate stale = copy(wreck);
            BlockPatches.apply(WRECK, stale);
            BlockPatches.apply(WRECK, stale);
            helper.assertTrue(allAsTheyWere(own, stale) == null, "an edit that no longer fits changed the piece: " + allAsTheyWere(own, stale));
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(WRECK, PALETTE, spots.replaced())), "the edit that no longer fits wasn't logged");
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(WRECK, PALETTE, far)), "the edit with a missing block wasn't logged");
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(WRECK, 99, BlockPos.ZERO)), "the edit for a missing palette wasn't logged");
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(written.get(4))), "the edit naming no palette wasn't logged");
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(written.get(5))), "the edit naming a negative palette wasn't logged");
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(written.get(6))), "the edit naming no real template wasn't logged");

            // Without the file, nothing changes.
            Files.delete(file);
            BlockPatches.load();
            StructureTemplate untouched = copy(wreck);
            BlockPatches.apply(WRECK, untouched);
            helper.assertTrue(allAsTheyWere(own, untouched) == null, "the piece changed with no file of edits");

            // Taking the edits back keeps them in the file's list of removed ones.
            BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, spots.edits());
            Component back = BlockPatches.remove(WRECK, PALETTE, List.of(spots.replaced(), spots.removed(), spots.added())).message();
            helper.assertTrue(key(back).endsWith("block.removed"), "taking the edits back got " + back.getString());
            json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            helper.assertTrue(json.getAsJsonArray("patches").isEmpty() && json.getAsJsonArray("removed").size() == 3,
                    "the edits taken back weren't kept aside: " + json);
            helper.assertTrue(key(BlockPatches.remove(WRECK, PALETTE, List.of(spots.replaced())).message()).endsWith("block.none"), "taking an edit back twice didn't say so");
            helper.assertTrue(key(BlockPatches.remove(WRECK, -1, List.of(spots.replaced())).message()).endsWith("block.no_piece"), "taking back edits for no palette wasn't refused");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /** Of two edits to one spot in one save, the last is kept, and it applies. */
    public static void blockEditsToOneSpotKeepTheLast(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate wreck = server.getStructureManager().get(WRECK).orElse(null);
        helper.assertTrue(wreck != null && palettes(wreck).size() > PALETTE, "the shipwreck piece didn't load with its palettes");
        Spots spots = spots(wreck);
        Path dir = freshFolder();
        try {
            Path file = dir.resolve("blocks.json");
            BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, List.of(new BlockPatches.Edit(spots.replaced(), Blocks.GOLD_BLOCK.defaultBlockState(), null),
                    new BlockPatches.Edit(spots.replaced(), Blocks.DIAMOND_BLOCK.defaultBlockState(), null)));
            JsonArray patches = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("patches");
            helper.assertTrue(patches.size() == 1 && "minecraft:diamond_block".equals(patches.get(0).getAsJsonObject().getAsJsonObject("block").get("Name").getAsString()),
                    "two edits to one spot weren't saved as the last one: " + patches);
            StructureTemplate twice = copy(wreck);
            BlockPatches.apply(WRECK, twice);
            StructureTemplate.StructureBlockInfo last = at(palettes(twice).get(PALETTE), spots.replaced());
            helper.assertTrue(last != null && last.state().is(Blocks.DIAMOND_BLOCK), "after two edits to one spot the piece has " + last + ", not diamond");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * An edit saved over one that no longer fits the piece is made against the block the piece has
     * now, not the stale one's, so it applies.
     */
    public static void blockEditOverAStaleOneApplies(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate wreck = server.getStructureManager().get(WRECK).orElse(null);
        helper.assertTrue(wreck != null && palettes(wreck).size() > PALETTE, "the shipwreck piece didn't load with its palettes");
        Spots spots = spots(wreck);
        BlockState removedState = at(palettes(wreck).get(PALETTE), spots.removed()).state();
        Path dir = freshFolder();
        try {
            Path file = dir.resolve("blocks.json");
            // Saved against emerald, which the piece doesn't have there, as if its mod had changed it since.
            Files.writeString(file, """
                    {"patches": [
                      {"template": "%s", "palette": %d, "pos": [%d, %d, %d], "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}}
                    ]}
                    """.formatted(WRECK, PALETTE, spots.removed().getX(), spots.removed().getY(), spots.removed().getZ()));
            BlockPatches.load();
            BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, List.of(new BlockPatches.Edit(spots.removed(), Blocks.DIAMOND_BLOCK.defaultBlockState(), null)));
            BlockPatches.Patch over = BlockPatches.find(WRECK, PALETTE, spots.removed());
            helper.assertTrue(over != null && Objects.equals(over.original(), removedState),
                    "an edit saved over one that no longer fits was made against " + (over == null ? "nothing" : over.original()) + ", not " + removedState);
            StructureTemplate fixed = copy(wreck);
            BlockPatches.apply(WRECK, fixed);
            StructureTemplate.StructureBlockInfo now = at(palettes(fixed).get(PALETTE), spots.removed());
            helper.assertTrue(now != null && now.state().is(Blocks.DIAMOND_BLOCK), "the edit saved over one that no longer fits left " + now + ", not diamond");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * Block entity data is saved with the game's data version. Data saved by an older game is brought
     * up to date as it's read: a sign from before signs had two sides gets its text on the front. Old
     * data for a block that has no block entity can't be, so it's skipped and logged once.
     */
    public static void oldBlockEntityDataIsBroughtUpToDate(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate wreck = server.getStructureManager().get(WRECK).orElse(null);
        helper.assertTrue(wreck != null && palettes(wreck).size() > PALETTE, "the shipwreck piece didn't load with its palettes");
        Spots spots = spots(wreck);
        StructureTemplate own = copy(wreck);
        Path dir = freshFolder();
        try {
            Path file = dir.resolve("blocks.json");
            // A 1.19.2 sign: its four lines of text as JSON strings, with no sides yet.
            CompoundTag sign = new CompoundTag();
            sign.putString("Text1", "{\"text\":\"hello\"}");
            for (int line = 2; line <= 4; line++) {
                sign.putString("Text" + line, "\"\"");
            }
            CompoundTag odd = new CompoundTag();
            odd.putString("Colour", "red");
            BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, List.of(new BlockPatches.Edit(spots.added(), Blocks.OAK_SIGN.defaultBlockState(), sign),
                    new BlockPatches.Edit(spots.removed(), Blocks.STONE.defaultBlockState(), odd)));
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            JsonArray patches = json.getAsJsonArray("patches");
            for (int i = 0; i < patches.size(); i++) {
                JsonObject entry = patches.get(i).getAsJsonObject();
                helper.assertTrue(entry.has("data_version") && entry.get("data_version").getAsInt() > 3120, "block entity data was saved without the game's data version: " + entry);
                entry.addProperty("data_version", 3120);
            }
            Files.writeString(file, json.toString());
            BlockPatches.load();
            StructureTemplate edited = copy(wreck);
            BlockPatches.apply(WRECK, edited);
            StructureTemplate.StructureBlockInfo placed = at(palettes(edited).get(PALETTE), spots.added());
            helper.assertTrue(placed != null && placed.state().is(Blocks.OAK_SIGN) && placed.nbt() != null, "the old sign wasn't added: " + placed);
            // The game's own fix puts the text on the front and leaves the old lines beside it, unused.
            helper.assertTrue(placed.nbt().contains("front_text") && placed.nbt().get("front_text").toString().contains("hello"),
                    "the old sign's data wasn't brought up to date: " + placed.nbt());
            helper.assertTrue(!placed.nbt().contains("id"), "bringing the sign up to date left a block entity id it didn't have: " + placed.nbt());
            helper.assertTrue(Objects.equals(at(palettes(edited).get(PALETTE), spots.removed()), at(palettes(own).get(PALETTE), spots.removed())),
                    "old data for a block with no block entity was used");
            helper.assertTrue(JesLog.reportedToGameLog(BlockPatches.skippedKey(WRECK, PALETTE, spots.removed())), "old data that can't be brought up to date wasn't logged");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /** Empty spots inside the piece in the edited palette, last first, leaving out the ones other tests use. */
    private static List<BlockPos> emptySpots(StructureTemplate template, Spots spots) {
        StructureTemplate.Palette palette = palettes(template).get(PALETTE);
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(template.getSize().getX() - 1, template.getSize().getY() - 1, template.getSize().getZ() - 1))) {
            if (at(palette, pos) == null && !pos.equals(spots.added()) && !pos.equals(spots.added().above())) {
                out.add(0, pos.immutable());
            }
        }
        return out;
    }

    private static CompoundTag snbt(String text) {
        try {
            //? if >=1.21.5 {
            /*return net.minecraft.nbt.TagParser.parseCompoundFully(text);
            *///?} else {
            return net.minecraft.nbt.TagParser.parseTag(text);
            //?}
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new AssertionError("the test's data isn't SNBT: " + text, e);
        }
    }

    private static JsonObject entry(BlockPos pos, Object original, String originalNbt, String block, String nbt) {
        JsonObject entry = new JsonObject();
        entry.addProperty("template", WRECK.toString());
        entry.addProperty("palette", PALETTE);
        JsonArray at = new JsonArray();
        at.add(pos.getX());
        at.add(pos.getY());
        at.add(pos.getZ());
        entry.add("pos", at);
        if (original instanceof String name) {
            JsonObject state = new JsonObject();
            state.addProperty("Name", name);
            entry.add("original", state);
        } else {
            entry.addProperty("original", "void");
        }
        if (originalNbt != null) {
            entry.addProperty("original_nbt", originalNbt);
        }
        JsonObject state = new JsonObject();
        state.addProperty("Name", block);
        entry.add("block", state);
        entry.addProperty("nbt", nbt);
        return entry;
    }

    private static void write(Path file, JsonObject entry) throws IOException {
        JsonArray patches = new JsonArray();
        patches.add(entry);
        JsonObject json = new JsonObject();
        json.add("patches", patches);
        Files.writeString(file, json.toString());
        BlockPatches.load();
    }

    /**
     * A change saved against a block whose data the piece's mod has changed since, under the same block.
     * First the mod's piece is made with {@code modsNow} at an empty spot, then a change made when the
     * mod had {@code modsBefore} there is applied over it. Null if the outcome is right, else what's wrong.
     * {@code applies} says whether the change should apply: only where the data is still the same.
     */
    private static String changeOverModsData(GameTestHelper helper, int spotIndex, String block, String modsBefore, String modsNow, String mine, boolean applies) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate wreck = server.getStructureManager().get(WRECK).orElse(null);
        helper.assertTrue(wreck != null && palettes(wreck).size() > PALETTE, "the shipwreck piece didn't load with its palettes");
        BlockPos spot = emptySpots(wreck, spots(wreck)).get(spotIndex);
        Path dir = freshFolder();
        try {
            Path file = dir.resolve("blocks.json");
            write(file, entry(spot, null, null, block, modsNow));
            StructureTemplate mods = copy(wreck);
            BlockPatches.apply(WRECK, mods);
            StructureTemplate.StructureBlockInfo own = at(palettes(mods).get(PALETTE), spot);
            if (own == null || own.nbt() == null || !own.nbt().equals(snbt(modsNow))) {
                return "the mod's piece wasn't made: " + own;
            }
            write(file, entry(spot, block, modsBefore, block, mine));
            BlockPatches.apply(WRECK, mods);
            StructureTemplate.StructureBlockInfo now = at(palettes(mods).get(PALETTE), spot);
            CompoundTag expected = snbt(applies ? mine : modsNow);
            if (now == null || !Objects.equals(now.nbt(), expected)) {
                return "the piece has " + (now == null ? "nothing" : now.nbt()) + ", not " + expected;
            }
            if (!applies && !JesLog.reportedToGameLog(BlockPatches.skippedKey(WRECK, PALETTE, spot))) {
                return "the skipped change wasn't logged";
            }
            return null;
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
    }

    /** A sign whose text the mod changed since a change was saved keeps the mod's text, and the skip is logged. */
    public static void blockEditOverAChangedSignIsSkipped(GameTestHelper helper) {
        String problem = changeOverModsData(helper, 0, "minecraft:oak_sign", "{front_text:{messages:['\"old\"','\"\"','\"\"','\"\"']}}",
                "{front_text:{messages:['\"new\"','\"\"','\"\"','\"\"']}}", "{front_text:{messages:['\"mine\"','\"\"','\"\"','\"\"']}}", false);
        helper.assertTrue(problem == null, String.valueOf(problem));
        helper.succeed();
    }

    /** A chest whose loot table the mod changed since a change was saved keeps the mod's loot table, and the skip is logged. */
    public static void blockEditOverChangedLootIsSkipped(GameTestHelper helper) {
        String problem = changeOverModsData(helper, 1, "minecraft:chest", "{LootTable:\"minecraft:chests/simple_dungeon\"}",
                "{LootTable:\"minecraft:chests/desert_pyramid\"}", "{LootTable:\"" + LOOT + "\"}", false);
        helper.assertTrue(problem == null, String.valueOf(problem));
        helper.succeed();
    }

    /** A chest whose data the mod hasn't changed takes the change, though the piece's chest has a loot seed the saved data hasn't. */
    public static void blockEditOverUnchangedDataApplies(GameTestHelper helper) {
        String problem = changeOverModsData(helper, 2, "minecraft:chest", "{LootTable:\"minecraft:chests/simple_dungeon\"}",
                "{LootTable:\"minecraft:chests/simple_dungeon\",LootTableSeed:5L}", "{LootTable:\"" + LOOT + "\"}", true);
        helper.assertTrue(problem == null, String.valueOf(problem));
        helper.succeed();
    }

    /**
     * A change saved again over one skipped because the mod changed the block's data is made against
     * the data the piece has now, so it applies.
     */
    public static void blockEditOverOneWithChangedDataApplies(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate wreck = server.getStructureManager().get(WRECK).orElse(null);
        helper.assertTrue(wreck != null && palettes(wreck).size() > PALETTE, "the shipwreck piece didn't load with its palettes");
        StructureTemplate.StructureBlockInfo own = null;
        for (StructureTemplate.StructureBlockInfo info : palettes(wreck).get(PALETTE).blocks()) {
            if (own == null && info.state().hasBlockEntity() && info.nbt() != null) {
                own = info;
            }
        }
        helper.assertTrue(own != null, "the shipwreck piece has no block with data in palette " + PALETTE);
        BlockPos spot = own.pos();
        Path dir = freshFolder();
        try {
            Path file = dir.resolve("blocks.json");
            CompoundTag mine = snbt("{LootTable:\"" + LOOT + "\"}");
            BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, List.of(new BlockPatches.Edit(spot, own.state(), mine)));
            // As if the change was made when the mod's block held other data.
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            json.getAsJsonArray("patches").get(0).getAsJsonObject().addProperty("original_nbt", "{LootTable:\"minecraft:chests/simple_dungeon\"}");
            Files.writeString(file, json.toString());
            BlockPatches.load();
            StructureTemplate skipped = copy(wreck);
            BlockPatches.apply(WRECK, skipped);
            helper.assertTrue(Objects.equals(at(palettes(skipped).get(PALETTE), spot), own), "a change over data the mod changed applied: " + at(palettes(skipped).get(PALETTE), spot));

            CompoundTag again = snbt("{LootTable:\"minecraft:chests/desert_pyramid\"}");
            BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, List.of(new BlockPatches.Edit(spot, own.state(), again)));
            BlockPatches.Patch over = BlockPatches.find(WRECK, PALETTE, spot);
            helper.assertTrue(over != null && Objects.equals(over.originalNbt(), own.nbt()),
                    "a change saved over one with changed data was made against " + (over == null ? "nothing" : over.originalNbt()) + ", not " + own.nbt());
            StructureTemplate fixed = copy(wreck);
            BlockPatches.apply(WRECK, fixed);
            StructureTemplate.StructureBlockInfo now = at(palettes(fixed).get(PALETTE), spot);
            helper.assertTrue(now != null && Objects.equals(now.nbt(), again), "the change saved again left " + now + ", not " + again);
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /** A mob saved by an older game is brought up to date as it's read: a cat from 1.18.2, whose coat was a number, gets its coat's name. */
    public static void oldMobDataIsBroughtUpToDate(GameTestHelper helper) {
        Path dir = freshFolder();
        try {
            Files.writeString(dir.resolve("mobs.json"), """
                    {"patches": [
                      {"template": "%s", "pos": [1, 2, 3], "type": "minecraft:cat", "at": [1.5, 2.0, 3.5], "nbt": "{CatType:1}", "data_version": 2975}
                    ]}
                    """.formatted(WRECK));
            MobPatches.load();
            List<MobPatches.Patch> cats = MobPatches.all();
            helper.assertTrue(cats.size() == 1 && "minecraft:black".equals(Nbt.string(cats.get(0).nbt(), "variant")), "the old cat was read as " + cats);
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
            MobPatches.load();
        }
        helper.succeed();
    }

    /**
     * After /reload the game's own copy of the piece has the edits, so placing it puts them in the
     * world, and its other palettes are as they were. With "Use changed containers and spawners"
     * turned off, saving is refused and after /reload the piece is its own, though the edits are
     * kept. After taking them back and another /reload, the piece is its own again.
     */
    public static void blockEditsApplyOnReload(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        StructureTemplate wreck = server.getStructureManager().get(WRECK).orElse(null);
        helper.assertTrue(wreck != null && palettes(wreck).size() > PALETTE, "the shipwreck piece didn't load with its palettes");
        Spots spots = spots(wreck);
        StructureTemplate own = copy(wreck);
        ServerConfig.Settings before = ServerConfig.get();
        Path configRoot = JustEnoughStructures.configDir().getParent();
        ServerConfig.Settings off = new ServerConfig.Settings(before.hiddenStructures(), before.hiddenMods(), before.locatePermission(),
                before.teleportPermission(), before.showLootLocations(), before.packTools(), false);
        freshFolder();
        Component saved = BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, spots.edits()).message();
        if (!key(saved).endsWith("block.saved")) {
            leaveFolder();
            helper.fail("saving the edits got " + saved.getString());
            return;
        }
        List<CompletableFuture<Void>> reloads = new ArrayList<>(List.of(reload(server)));
        String[] problems = new String[3];
        helper.succeedWhen(() -> {
            helper.assertTrue(reloads.get(reloads.size() - 1).isDone(), "still reloading");
            if (reloads.size() == 1) {
                StructureTemplate reloaded = server.getStructureManager().get(WRECK).orElse(null);
                problems[0] = reloaded == null ? "the piece didn't load after /reload" : checkEdited(own, reloaded, spots);
                if (problems[0] == null) {
                    problems[0] = placed(level, helper.absolutePos(BlockPos.ZERO).above(12), reloaded, spots);
                }
                if (problems[0] == null) {
                    // Two more edits to the gold spot before the next /reload are still made against the piece's own block.
                    BlockState ownState = at(palettes(own).get(PALETTE), spots.replaced()).state();
                    BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, List.of(new BlockPatches.Edit(spots.replaced(), Blocks.IRON_BLOCK.defaultBlockState(), null)));
                    BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, List.of(new BlockPatches.Edit(spots.replaced(), Blocks.DIAMOND_BLOCK.defaultBlockState(), null)));
                    BlockPatches.Patch again = BlockPatches.find(WRECK, PALETTE, spots.replaced());
                    if (again == null || !Objects.equals(again.original(), ownState)) {
                        problems[0] = "edits saved again before /reload were made against " + (again == null ? "nothing" : again.original()) + ", not " + ownState;
                    }
                }
                // Turned off in server.json5, as /reload reads it again: in a folder of the test's own, until that /reload has read it.
                try {
                    JustEnoughStructures.setConfigDir(Files.createTempDirectory("jes-blocks-off"));
                    ServerConfig.save(ServerConfig.file(), off);
                } catch (IOException e) {
                    JustEnoughStructures.setConfigDir(configRoot);
                    throw new AssertionError("couldn't write the test's settings", e);
                }
                ServerConfig.set(off);
                Component refused = BlockPatches.save(server.getStructureManager(), WRECK, PALETTE, spots.edits()).message();
                if (!key(refused).endsWith("block.turned_off")) {
                    problems[1] = "saving with changes turned off got " + refused.getString();
                }
                reloads.add(reload(server));
                helper.assertTrue(false, "still reloading");
            }
            if (reloads.size() == 2) {
                // Templates load when first asked for after a /reload, so this one loads with changes still off.
                StructureTemplate reloaded = server.getStructureManager().get(WRECK).orElse(null);
                // Back on at once, so other tests never run with it off.
                JustEnoughStructures.setConfigDir(configRoot);
                ServerConfig.set(before);
                if (problems[1] == null) {
                    problems[1] = reloaded == null ? "the piece didn't load after the second /reload" : allAsTheyWere(own, reloaded);
                }
                if (problems[1] == null && BlockPatches.all().size() != 3) {
                    problems[1] = "the edits weren't kept while turned off: " + BlockPatches.all();
                }
                BlockPatches.remove(WRECK, PALETTE, List.of(spots.replaced(), spots.removed(), spots.added()));
                reloads.add(reload(server));
                helper.assertTrue(false, "still reloading");
            }
            if (problems[2] == null && reloads.size() == 3) {
                StructureTemplate reloaded = server.getStructureManager().get(WRECK).orElse(null);
                problems[2] = reloaded == null ? "the piece didn't load after the third /reload" : allAsTheyWere(own, reloaded);
                if (problems[2] == null) {
                    problems[2] = "";
                }
                leaveFolder();
            }
            helper.assertTrue(problems[0] == null, "after /reload: " + problems[0]);
            helper.assertTrue(problems[1] == null, "with changes turned off: " + problems[1]);
            helper.assertTrue(problems[2].isEmpty(), "after taking the edits back and /reload: " + problems[2]);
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
