package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Folders;
import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootTables;
import com.finndog.justenoughstructures.loot.RemovedItems;
import com.finndog.justenoughstructures.loot.ScanParts;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.server.CacheKeys;
import com.finndog.justenoughstructures.server.OddsFiles;
import com.finndog.justenoughstructures.server.ScanFiles;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import com.google.gson.JsonElement;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;

/**
 * The loot index and loot chances kept on disk: files saved before 1.4.0 are still read and still
 * written the same, and what they're kept under is still worked out the same. Otherwise a tidy-up
 * would have every player's structures scanned and tables rolled again. The keys are set out here by
 * hand as they were made then.
 */
public final class SavedLootTests {
    private static final String SAVED = "data/justenoughstructures_gametest/saved/";

    private SavedLootTests() {
    }

    /**
     * A scan saved by a 1.20.1 game with only vanilla's structures reads back with everything in it, and
     * is written again byte for byte. Ids and hashes are all it holds, so any version can read it.
     */
    public static void aScanSavedBeforeReadsBack(GameTestHelper helper) {
        byte[] file = resource("scan.bin");
        StructureScan scan = scanFrom(file);
        helper.assertTrue(scan != null, "the saved scan wasn't read");
        helper.assertTrue(scan.tables().size() == 30 && scan.templates().size() == 16 && scan.placed().size() == 5 && scan.rolled().size() == 46
                        && scan.parts().size() == 33 && scan.patches().isEmpty() && scan.retry().isEmpty(),
                "the saved scan read back with " + scan.tables().size() + " tables, " + scan.templates().size() + " templates, " + scan.placed().size()
                        + " placed, " + scan.rolled().size() + " rolled, " + scan.parts().size() + " parts");
        helper.assertTrue(scan.tables().get(Ids.parse("igloo")).equals(Set.of(Ids.parse("chests/igloo_chest"))), "the igloo's tables read back as "
                + scan.tables().get(Ids.parse("igloo")));
        helper.assertTrue(scan.placed().get(Ids.parse("end_city")).equals(Set.of(Ids.parse("elytra"), Ids.parse("potion"))), "the End city's items read back as "
                + scan.placed().get(Ids.parse("end_city")));
        helper.assertTrue(scan.parts().get(Ids.parse("igloo")).containsKey("mod:minecraft"), "the igloo's parts read back as " + scan.parts().get(Ids.parse("igloo")));
        helper.assertTrue(scan.rolled().values().stream().allMatch(r -> r.never().isEmpty()),
                "the saved scan, from before rolls kept what they never gave, read back with some of that");
        helper.assertTrue(Arrays.equals(Blobs.inflate(file), written(scan)), "the saved scan is written differently than it was");
        helper.succeed();
    }

    /**
     * What rolling a table never gave is kept after everything a scan held before, so a version from
     * before reads the rest as it was, and reads back with the scan. Without any, the scan is written
     * as before ({@link #aScanIsWrittenAsBefore}).
     */
    public static void aScanKeepsWhatRollsNeverGave(GameTestHelper helper) {
        ResourceLocation structure = Ids.of("test", "tower");
        ResourceLocation table = Ids.of("test", "chests/tower");
        ResourceLocation other = Ids.of("test", "chests/cellar");
        Map<ResourceLocation, Set<ResourceLocation>> tables = new TreeMap<>(Map.of(structure, Set.of(table, other)));
        Map<ResourceLocation, StructureScan.Rolled> before = new TreeMap<>(Map.of(table, new StructureScan.Rolled("a1b2", Set.of(Ids.parse("nether_star"))),
                other, new StructureScan.Rolled("c3d4", Set.of())));
        Map<ResourceLocation, StructureScan.Rolled> now = new TreeMap<>(Map.of(table,
                new StructureScan.Rolled("a1b2", Set.of(Ids.parse("nether_star")), Set.of(Ids.parse("ender_eye"), Ids.parse("elytra"))),
                other, new StructureScan.Rolled("c3d4", Set.of())));
        Map<ResourceLocation, Map<String, String>> parts = new TreeMap<>(Map.of(structure, new TreeMap<>(Map.of("structure", "e5"))));
        byte[] old = written(StructureScan.of(tables, Map.of(), Map.of(), Set.of(), Map.of(), before, "f6", parts));
        StructureScan scan = StructureScan.of(tables, Map.of(), Map.of(), Set.of(), Map.of(), now, "f6", parts);
        byte[] file = written(scan);
        helper.assertTrue(file.length > old.length && Arrays.equals(Arrays.copyOf(file, old.length), old),
                "the scan isn't written as before with what rolls never gave after it");
        StructureScan read = scanFrom(Blobs.deflate(file));
        helper.assertTrue(read != null && read.rolled().equals(now) && read.tables().equals(tables) && read.parts().equals(parts) && read.rolledUnder().equals("f6"),
                "the scan read back as " + read);
        StructureScan oldRead = scanFrom(Blobs.deflate(old));
        helper.assertTrue(oldRead != null && oldRead.rolled().equals(before), "the scan saved before read back as " + oldRead);
        helper.succeed();
    }

    /** A scan with something in every place it has is written as before 1.4.0, and reads back the same. */
    public static void aScanIsWrittenAsBefore(GameTestHelper helper) {
        ResourceLocation both = Ids.of("test", "both");
        ResourceLocation tower = Ids.of("test", "tower");
        ResourceLocation waiting = Ids.of("test", "waiting");
        ResourceLocation table = Ids.of("test", "chests/tower");
        Map<ResourceLocation, Set<ResourceLocation>> tables = new TreeMap<>(Map.of(both, Set.of(table), waiting, Set.of(table)));
        Map<ResourceLocation, Set<ResourceLocation>> templates = new TreeMap<>(Map.of(both, Set.of(Ids.of("test", "top"))));
        Map<ResourceLocation, String> patches = new TreeMap<>(Map.of(Ids.of("test", "top"), "1, 2, 3 minecraft:chest"));
        Set<ResourceLocation> retry = new TreeSet<>(Set.of(waiting, Ids.of("test", "unseen")));
        Map<ResourceLocation, Set<ResourceLocation>> placed = new TreeMap<>(Map.of(tower, Set.of(Ids.parse("elytra"))));
        Map<ResourceLocation, StructureScan.Rolled> rolled = new TreeMap<>(Map.of(table, new StructureScan.Rolled("a1b2", Set.of(Ids.parse("nether_star")))));
        Map<ResourceLocation, Map<String, String>> parts = new TreeMap<>(Map.of(both, new TreeMap<>(Map.of("structure", "c3", "mod:test", "1.0")),
                tower, new TreeMap<>(Map.of("structure", "d4"))));
        byte[] before = Blobs.toBytes(RegistryAccess.EMPTY, buf -> {
            idMap(buf, tables);
            idMap(buf, templates);
            buf.writeVarInt(patches.size());
            patches.forEach((template, changes) -> {
                buf.writeResourceLocation(template);
                buf.writeUtf(changes);
            });
            buf.writeVarInt(retry.size());
            retry.forEach(buf::writeResourceLocation);
            idMap(buf, placed);
            buf.writeVarInt(rolled.size());
            rolled.forEach((id, r) -> {
                buf.writeResourceLocation(id);
                buf.writeUtf(r.hash());
                buf.writeVarInt(r.items().size());
                r.items().forEach(buf::writeResourceLocation);
            });
            buf.writeUtf("e5");
            buf.writeVarInt(parts.size());
            parts.forEach((id, of) -> {
                buf.writeResourceLocation(id);
                buf.writeVarInt(of.size());
                of.forEach((part, hash) -> {
                    buf.writeUtf(part);
                    buf.writeUtf(hash);
                });
            });
        });
        StructureScan scan = StructureScan.of(tables, templates, patches, retry, placed, rolled, "e5", parts);
        helper.assertTrue(Arrays.equals(before, written(scan)), "the scan is written differently than it was");
        StructureScan read = scanFrom(Blobs.deflate(before));
        helper.assertTrue(read != null && read.tables().equals(tables) && read.templates().equals(templates) && read.patches().equals(patches)
                && read.retry().equals(retry) && read.placed().equals(placed) && read.rolled().equals(rolled) && read.rolledUnder().equals("e5")
                && read.parts().equals(parts), "the scan read back as " + read);
        helper.succeed();
    }

    //? if fabric && <1.21 {
    /**
     * Nothing in the saved scan counts as changed: every part of every structure, and every loot table,
     * has the hash saved with it. Only on the build that saved it: on Forge
     * the same loot tables have other hashes.
     */
    public static void aScanSavedBeforeIsUpToDate(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureScan scan = scanFrom(resource("scan.bin"));
        ScanParts partsOf = new ScanParts(server);
        scan.parts().forEach((structure, saved) -> {
            Set<String> changed = ScanParts.changed(saved, partsOf.again(structure, saved));
            helper.assertTrue(changed.isEmpty(), structure + " would be scanned again, for " + changed);
        });
        scan.rolled().forEach((table, rolled) -> helper.assertTrue(rolled.hash().equals(LootTables.tableHash(server, table)),
                table + " would be rolled again"));
        helper.succeed();
    }
    //?}

    /**
     * A table's chances kept on disk read back, and are written again byte for byte: a chest given
     * every kind of potion in turn. C2ME on Fabric keeps an item's data in another order, so with it the
     * bytes have only to be the same ones; they're read by name.
     */
    public static void oddsSavedBeforeReadBack(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().getServer().registryAccess();
        //? if >=1.21.11 {
        /*byte[] file = resource("odds_26_3.bin");
        *///?} else if >=1.21 {
        /*byte[] file = resource("odds_1_21_1.bin");
        *///?} else {
        byte[] file = resource("odds_1_20_1.bin");
        //?}
        ResourceLocation igloo = Ids.parse("chests/igloo_chest");
        Map<ResourceLocation, OddsFiles.Kept> read = inFolder(dir -> {
            Files.write(dir.resolve("saved.odds"), file);
            return OddsFiles.read(registries, dir.resolve("saved.odds"));
        });
        helper.assertTrue(read.keySet().equals(Set.of(igloo)), "the file's chances read back are of " + read.keySet());
        helper.assertTrue(read.get(igloo).forPlayers() && !read.get(igloo).hash().isEmpty(), "the chances weren't kept for players, or under no hash");
        LootOdds odds = read.get(igloo).odds();
        helper.assertTrue(odds.tableId().equals(igloo) && odds.rows().size() == 2 && odds.rows().get(0).kinds().size() > 10,
                "the saved chances read back as " + odds);
        byte[] again = inFolder(dir -> {
            OddsFiles.write(registries, dir.resolve("saved.odds"), read);
            return Files.readAllBytes(dir.resolve("saved.odds"));
        });
        byte[] before = Blobs.inflate(file);
        byte[] now = Blobs.inflate(again);
        if (TestMods.c2me()) {
            Arrays.sort(before);
            Arrays.sort(now);
        }
        helper.assertTrue(Arrays.equals(before, now), "the saved chances are written differently than they were");
        helper.succeed();
    }

    /**
     * What the scan, its rolls, the kept chances and the saved first views are kept under is what it
     * was before 1.4.0, but for the scan's format in the scan and first views, 11 since loot too rare to
     * show is left out of slow tables too, and the kept chances' format, 5 since those get more rolls,
     * and so is the hash of each template pool, processor list, structure and template.
     */
    public static void savedLootIsKeptUnderTheSameKeys(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        //? if >=1.21.11 {
        /*String game = SharedConstants.getCurrentVersion().name();
        *///?} else {
        String game = SharedConstants.getCurrentVersion().getName();
        //?}
        Map<String, String> mods = new TreeMap<>(JustEnoughStructures.modVersions());

        StringBuilder pack = new StringBuilder("11|" + game + "|" + mods.get("justenoughstructures") + "|");
        mods.keySet().forEach(mod -> pack.append(mod).append('|'));
        same(helper, "the scan", Hashing.sha256().hashString(pack, StandardCharsets.UTF_8).toString(), CacheKeys.scan());

        Hasher rolls = Hashing.sha256().newHasher();
        mods.forEach((id, version) -> text(rolls, id + "@" + version + "|"));
        files(server, rolls, "loot_modifiers");
        same(helper, "the scan's rolls", rolls.hash().toString(), CacheKeys.rolls(server));

        Hasher odds = Hashing.sha256().newHasher();
        text(odds, "5|" + game + "|");
        mods.forEach((id, version) -> text(odds, id + "@" + version + "|"));
        files(server, odds, "loot_modifiers", "loot");
        text(odds, RemovedItems.fingerprint());
        same(helper, "the kept chances", odds.hash().toString(), CacheKeys.odds(server));

        same(helper, "the first views", firstViews(server), CacheKeys.fingerprint(server));

        Registry<Structure> structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Registry<StructureTemplatePool> pools = server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        Registry<StructureProcessorList> lists = server.registryAccess().registryOrThrow(Registries.PROCESSOR_LIST);
        DynamicOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        Map<String, String> before = new TreeMap<>();
        for (ResourceLocation id : pools.keySet()) {
            before.put("pool:" + id, hash(StructureTemplatePool.DIRECT_CODEC.encodeStart(ops, Regs.value(pools, id)).result().orElse(null)));
        }
        for (ResourceLocation id : lists.keySet()) {
            before.put("processors:" + id, hash(StructureProcessorType.DIRECT_CODEC.encodeStart(ops, Regs.value(lists, id)).result().orElse(null)));
        }
        ResourceLocation template = Ids.parse("igloo/top");
        server.getResourceManager().listResources(Folders.STRUCTURES + "/igloo", path -> path.getPath().endsWith("/top.nbt"))
                .forEach((place, file) -> before.put("template:" + template, Hashing.murmur3_128().hashBytes(bytes(file)).toString()));
        before.put("template:test:gone", "-");
        ScanParts partsOf = new ScanParts(server);
        for (ResourceLocation id : structures.keySet()) {
            before.put("structure", hash(Structure.DIRECT_CODEC.encodeStart(ops, Regs.value(structures, id)).result().orElse(null)));
            Map<String, String> now = new TreeMap<>(partsOf.of(id, pools.keySet(), lists.keySet(), Set.of(template, Ids.of("test", "gone"))));
            now.keySet().removeIf(part -> part.startsWith("mod:"));
            Set<String> changed = new TreeSet<>(ScanParts.changed(before, now));
            changed.addAll(ScanParts.changed(now, before));
            helper.assertTrue(changed.isEmpty(), "the parts of " + id + " that hash differently than they did: " + changed);
        }

        // Written to the log too, so two commits' runs can be compared.
        Hasher tables = Hashing.sha256().newHasher();
        new TreeSet<>(LootTables.tableIds(server)).stream().filter(id -> id.getPath().startsWith("chests/"))
                .forEach(id -> text(tables, id + "=" + LootTables.tableHash(server, id) + "|"));
        JustEnoughStructures.LOGGER.info("In the test of what saved loot is kept under: scan {}, rolls {}, chances {}, first views {}, chest tables {}",
                CacheKeys.scan(), CacheKeys.rolls(server), CacheKeys.odds(server), CacheKeys.fingerprint(server), tables.hash());
        helper.succeed();
    }

    /** What the first views are kept under in a world opened with the files as they are now. */
    static String firstViews(MinecraftServer server) {
        //? if >=1.21.11 {
        /*String game = SharedConstants.getCurrentVersion().name();
        *///?} else {
        String game = SharedConstants.getCurrentVersion().getName();
        //?}
        Hasher fingerprint = Hashing.sha256().newHasher();
        text(fingerprint, "11|" + game + "|");
        new TreeMap<>(JustEnoughStructures.modVersions()).forEach((id, version) -> text(fingerprint, id + "@" + version + "|"));
        files(server, fingerprint, Folders.STRUCTURES, "worldgen/structure", "worldgen/template_pool", "worldgen/processor_list", "loot_modifiers");
        try {
            LootOverrides.hashPatches(fingerprint);
        } catch (IOException e) {
            throw new AssertionError("couldn't read the template changes", e);
        }
        return fingerprint.hash().toString();
    }

    /**
     * A saved file that can't be read counts as none, and a folder that can't be written to stops nothing.
     * Here a file is where the folder would be. A saved scan that can't be deleted, as a folder with
     * something in it can't, doesn't keep the one a build cut short left from being deleted.
     */
    public static void savedLootThatCantBeReadOrWrittenIsLeftOut(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().getServer().registryAccess();
        StructureScan scan = scanFrom(resource("scan.bin"));
        String wrong = inFolder(dir -> {
            byte[] text = "not a saved file".getBytes(StandardCharsets.UTF_8);
            Path file = Files.write(dir.resolve("file.odds"), text);
            if (!OddsFiles.read(registries, file).isEmpty()) {
                return "chances were read from a file that has none";
            }
            Files.write(dir.resolve("file.bin"), text);
            if (ScanFiles.read(dir, "file") != null) {
                return "a scan was read from a file that has none";
            }
            ScanFiles.write(file, "saved", scan);
            ScanFiles.keep(file, "saved", scan);
            OddsFiles.write(registries, file.resolve("saved.odds"), Map.of());
            if (!Arrays.equals(text, Files.readAllBytes(file))) {
                return "the file in the folder's place was written over";
            }
            ScanFiles.keep(dir, "saved", scan);
            Path kept;
            try (var files = Files.list(dir)) {
                kept = files.filter(f -> f.getFileName().toString().startsWith("saved")).findFirst().orElse(null);
            }
            if (kept == null) {
                return "what a build cut short had wasn't kept";
            }
            Path inTheWay = Files.createDirectory(dir.resolve("saved.bin"));
            Path inside = Files.createFile(inTheWay.resolve("inside"));
            ScanFiles.forget(dir, "saved");
            boolean left = Files.exists(kept);
            Files.delete(inside);
            return left ? "what a build cut short had wasn't deleted" : null;
        });
        helper.assertTrue(wrong == null, String.valueOf(wrong));
        helper.succeed();
    }

    /**
     * Each table's kept chances stand alone: those that can't be saved are left out, and so are those with
     * an item that's gone from the game, and the rest read back.
     */
    public static void keptChancesThatCantBeReadAreLeftOutAlone(GameTestHelper helper) {
        RegistryAccess registries = helper.getLevel().getServer().registryAccess();
        ResourceLocation igloo = Ids.parse("chests/igloo_chest");
        ResourceLocation earlier = Ids.parse("chests/earlier");
        ResourceLocation unsaved = Ids.parse("chests/unsaved");
        //? if >=1.21.11 {
        /*byte[] file = resource("odds_26_3.bin");
        *///?} else if >=1.21 {
        /*byte[] file = resource("odds_1_21_1.bin");
        *///?} else {
        byte[] file = resource("odds_1_20_1.bin");
        //?}
        List<Set<ResourceLocation>> read = inFolder(dir -> {
            Path saved = Files.write(dir.resolve("saved.odds"), file);
            OddsFiles.Kept chances = OddsFiles.read(registries, saved).get(igloo);
            OddsFiles.write(registries, saved, Map.of(igloo, chances, earlier, chances, unsaved, new OddsFiles.Kept("a1", null, true)));
            Set<ResourceLocation> whole = OddsFiles.read(registries, saved).keySet();
            // The potion of the table saved first becomes an item no game has, with a name as long.
            String bytes = new String(Blobs.inflate(Files.readAllBytes(saved)), StandardCharsets.ISO_8859_1);
            // Its odds name the igloo's table too, as they're a copy, so the igloo's own come after the last mention.
            int end = bytes.lastIndexOf(igloo.toString());
            bytes = bytes.substring(0, end).replace("minecraft:potion", "minecraft:notion") + bytes.substring(end);
            Files.write(saved, Blobs.deflate(bytes.getBytes(StandardCharsets.ISO_8859_1)));
            return List.of(whole, OddsFiles.read(registries, saved).keySet());
        });
        helper.assertTrue(read.get(0).equals(Set.of(igloo, earlier)), "with one that can't be saved, the chances kept are of " + read.get(0));
        helper.assertTrue(read.get(1).equals(Set.of(igloo)), "with an item gone from one, the chances kept are of " + read.get(1));
        helper.succeed();
    }

    private static void same(GameTestHelper helper, String what, String before, String now) {
        helper.assertTrue(before.equals(now), what + " would be kept under " + now + ", not " + before + " as before");
    }

    private static String hash(JsonElement json) {
        return json == null ? "-" : Hashing.murmur3_128().hashString(json.toString(), StandardCharsets.UTF_8).toString();
    }

    private static void text(Hasher hasher, String text) {
        hasher.putString(text, StandardCharsets.UTF_8);
    }

    /** Every file in these folders of the server's data, by name and bytes. */
    private static void files(MinecraftServer server, Hasher hasher, String... folders) {
        for (String folder : folders) {
            new TreeMap<>(server.getResourceManager().listResources(folder, path -> true)).forEach((place, file) -> {
                text(hasher, place.toString());
                hasher.putBytes(bytes(file));
            });
        }
    }

    private static byte[] bytes(Resource file) {
        try (InputStream in = file.open()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new AssertionError("couldn't read a data file", e);
        }
    }

    private static void idMap(FriendlyByteBuf buf, Map<ResourceLocation, Set<ResourceLocation>> map) {
        buf.writeVarInt(map.size());
        map.forEach((id, values) -> {
            buf.writeResourceLocation(id);
            buf.writeVarInt(values.size());
            values.forEach(buf::writeResourceLocation);
        });
    }

    /** A saved file's scan, read from disk as a start reads it. */
    private static StructureScan scanFrom(byte[] file) {
        return inFolder(dir -> {
            Files.write(dir.resolve("saved.bin"), file);
            return ScanFiles.read(dir, "saved");
        });
    }

    /** What the scan is saved as, unpacked. */
    private static byte[] written(StructureScan scan) {
        return inFolder(dir -> {
            ScanFiles.write(dir, "saved", scan);
            return Blobs.inflate(Files.readAllBytes(dir.resolve("saved.bin")));
        });
    }

    private interface InFolder<T> {
        T run(Path dir) throws IOException;
    }

    private static <T> T inFolder(InFolder<T> work) {
        try {
            Path dir = Files.createTempDirectory("jes-saved-loot");
            try {
                return work.run(dir);
            } finally {
                for (Path file : files(dir)) {
                    Files.delete(file);
                }
                Files.delete(dir);
            }
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary folder", e);
        }
    }

    private static List<Path> files(Path dir) throws IOException {
        try (var files = Files.list(dir)) {
            return files.toList();
        }
    }

    private static byte[] resource(String name) {
        try (InputStream in = SavedLootTests.class.getClassLoader().getResourceAsStream(SAVED + name)) {
            if (in == null) {
                throw new AssertionError("the test mod has no " + name);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new AssertionError("couldn't read " + name, e);
        }
    }
}
