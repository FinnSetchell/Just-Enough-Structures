package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.expect;
import static com.finndog.justenoughstructures.gametest.TestSupport.key;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.loot.PoolLinks;
import com.finndog.justenoughstructures.overrides.JesPack;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Outcome;
import com.finndog.justenoughstructures.overrides.OverridePack;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.StructureFileList;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;

/** A structure's files edited in Pack tools: saved, refused when the game couldn't load them, and copied for one structure. */
public final class StructureFileTests {
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    private static final ResourceLocation OUTPOSTS = Ids.parse("pillager_outposts");
    private static final ResourceLocation FEATURES = Ids.parse("pillager_outpost/features");
    private static final ResourceLocation ROT = Ids.parse("outpost_rot");
    private static final ResourceLocation BIOMES = Ids.parse("has_structure/pillager_outpost");

    private StructureFileTests() {
    }

    private static ResourceLocation idOf(Kind kind) {
        return switch (kind) {
            case STRUCTURE -> OUTPOST;
            case SET -> OUTPOSTS;
            case POOL -> FEATURES;
            case PROCESSORS -> ROT;
            case BIOMES -> BIOMES;
        };
    }

    private interface InFolder {
        void run(Path dir) throws IOException;
    }

    private static void inFreshFolder(InFolder what) {
        try {
            Path dir = Files.createTempDirectory("jes-files");
            JesPack.setFolder(dir);
            what.run(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            JesPack.setFolder(null);
            // What was saved here isn't in use, so nothing waits for it.
            PackToolsServer.reloaded();
        }
    }

    private static JsonObject current(ResourceManager resources, Kind kind, ResourceLocation id) {
        return JsonParser.parseString(StructureFiles.view(resources, kind, id).current()).getAsJsonObject();
    }

    private static String edited(ResourceManager resources, Kind kind, ResourceLocation id, Consumer<JsonObject> change) {
        JsonObject json = current(resources, kind, id);
        change.accept(json);
        return json.toString();
    }

    /** Every kind of file saves as it is, reads back as edited, and goes back when removed, without touching the others. */
    public static void everyKindSaves(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        inFreshFolder(dir -> {
            for (Kind kind : Kind.values()) {
                ResourceLocation id = idOf(kind);
                LootOverrides.View before = StructureFiles.view(resources, kind, id);
                helper.assertTrue(before.status() == LootOverrides.Status.NONE && before.original() != null, kind + " read as " + before.status());
                Outcome saved = StructureFiles.save(resources, kind, id, before.original());
                helper.assertTrue(saved.done(), kind + " as the game has it was refused: " + saved.message().getString());
                helper.assertTrue(Files.exists(dir.resolve("data/minecraft").resolve(kind.folder()).resolve(id.getPath() + ".json")), kind + " wasn't written");
                helper.assertTrue(StructureFiles.view(resources, kind, id).status() == LootOverrides.Status.ACTIVE, kind + " isn't active once saved");
                helper.assertTrue(PackToolsServer.waitsForReopening(kind, id) != kind.reloads(), kind + " waits for the wrong thing");
                helper.assertTrue(StructureFiles.statuses(resources, kind).keySet().equals(Set.of(id)), kind + " lists " + StructureFiles.statuses(resources, kind));
            }
            for (Kind kind : Kind.values()) {
                helper.assertTrue(StructureFiles.remove(kind, idOf(kind)).done(), kind + " couldn't be removed");
                helper.assertTrue(StructureFiles.view(resources, kind, idOf(kind)).status() == LootOverrides.Status.NONE, kind + " is still edited");
            }
        });
        helper.succeed();
    }

    /** Edits that would keep a world from opening are refused, and nothing is written. */
    public static void brokenEditsAreRefused(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        inFreshFolder(dir -> {
            refused(helper, resources, Kind.SET, json -> json.getAsJsonObject("placement").add("separation", new JsonPrimitive(99)), "files.invalid");
            refused(helper, resources, Kind.STRUCTURE, json -> json.addProperty("start_pool", "minecraft:no_such_pool"), "files.missing");
            refused(helper, resources, Kind.STRUCTURE, json -> json.addProperty("biomes", "#minecraft:no_such_tag"), "files.missing");
            refused(helper, resources, Kind.POOL, json -> json.addProperty("fallback", "minecraft:no_such_pool"), "files.missing");
            refused(helper, resources, Kind.PROCESSORS, json -> json.getAsJsonArray("processors").get(0).getAsJsonObject()
                    .addProperty("processor_type", "minecraft:no_such_processor"), "files.invalid");
            refused(helper, resources, Kind.BIOMES, json -> json.getAsJsonArray("values").add("minecraft:no_such_biome"), "files.missing");
            refused(helper, resources, Kind.BIOMES, json -> json.getAsJsonArray("values").add("#" + BIOMES), "files.tag_in_itself");
            expect(helper, StructureFiles.save(resources, Kind.POOL, FEATURES, "{\"elements\": [").message(), "override.invalid_json_at");
            helper.assertTrue(!Files.exists(dir.resolve("data")), "a refused edit was written");
        });
        helper.succeed();
    }

    private static void refused(GameTestHelper helper, ResourceManager resources, Kind kind, Consumer<JsonObject> change, String why) {
        Outcome outcome = StructureFiles.save(resources, kind, idOf(kind), edited(resources, kind, idOf(kind), change));
        helper.assertTrue(!outcome.done() && key(outcome.message()).endsWith(why), kind + " expected " + why + " but got " + outcome.message().getString());
    }

    /**
     * As a world opens, an edited file broken by hand since, or made with a mod that's gone, is left out
     * of the pack, and one that's fine is in it.
     */
    public static void brokenFilesAreLeftOut(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        inFreshFolder(dir -> {
            for (Kind kind : new Kind[]{Kind.SET, Kind.POOL, Kind.PROCESSORS}) {
                helper.assertTrue(StructureFiles.save(resources, kind, idOf(kind), StructureFiles.view(resources, kind, idOf(kind)).original()).done(), kind + " didn't save");
            }
            Path set = dir.resolve("data/minecraft/worldgen/structure_set/pillager_outposts.json");
            Files.writeString(set, "{\"structures\": []}");
            Path meta = dir.resolve("overrides.json");
            JsonObject kept = JsonParser.parseString(Files.readString(meta)).getAsJsonObject();
            JsonArray mods = new JsonArray();
            mods.add("a_mod_that_is_gone");
            kept.getAsJsonObject("worldgen/processor_list|" + ROT).add("mods", mods);
            Files.writeString(meta, kept.toString());

            Set<ResourceLocation> offered = new HashSet<>();
            List<Pack> packs = new ArrayList<>();
            new OverridePack().loadPacks(packs::add);
            helper.assertTrue(packs.size() == 1, "JES offers " + packs.size() + " packs");
            try (PackResources open = packs.get(0).open()) {
                open.listResources(PackType.SERVER_DATA, "minecraft", "worldgen", (location, supplier) -> offered.add(location));
            }
            helper.assertTrue(offered.equals(Set.of(Ids.parse("worldgen/template_pool/pillager_outpost/features.json"))), "the pack offers " + offered);
        });
        helper.succeed();
    }

    /**
     * An edit naming a file nothing has is left out as a world opens, as is one naming that, and other edits
     * stay. A file another edit names can't be removed, so that's only from the packs changing.
     */
    public static void editsWithoutWhatTheyNameAreLeftOut(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        ResourceLocation first = Ids.parse("jes_test/first");
        ResourceLocation second = Ids.parse("jes_test/second");
        inFreshFolder(dir -> {
            saves(helper, resources, Kind.POOL, second, "{\"fallback\": \"minecraft:empty\", \"elements\": []}");
            saves(helper, resources, Kind.POOL, first, "{\"fallback\": \"" + second + "\", \"elements\": []}");
            saves(helper, resources, Kind.STRUCTURE, OUTPOST, edited(resources, Kind.STRUCTURE, OUTPOST, json -> json.addProperty("start_pool", first.toString())));
            saves(helper, resources, Kind.PROCESSORS, ROT, StructureFiles.view(resources, Kind.PROCESSORS, ROT).original());
            helper.assertTrue(used(resources).equals(Set.of("jes_test/first", "jes_test/second", "pillager_outpost", "outpost_rot")), "with all there, the world gets " + used(resources));
            expect(helper, StructureFiles.remove(resources, Kind.POOL, second).message(), "files.still_used");
            helper.assertTrue(StructureFiles.has(Kind.POOL, second), "a file another edit names was removed");
            StructureFiles.remove(Kind.POOL, second);
            helper.assertTrue(used(resources).equals(Set.of("outpost_rot")), "with a pool gone, the world gets " + used(resources));
        });
        helper.succeed();
    }

    private static void saves(GameTestHelper helper, ResourceManager resources, Kind kind, ResourceLocation id, String json) {
        String before = StructureFiles.fingerprint(StructureFiles.view(resources, kind, id));
        Outcome saved = StructureFiles.save(resources, kind, id, json);
        helper.assertTrue(saved.done(), id + " was refused: " + saved.message().getString());
        helper.assertTrue(json.equals(StructureFiles.view(resources, kind, id).original())
                || !before.equals(StructureFiles.fingerprint(StructureFiles.view(resources, kind, id))), id + " looks the same once saved");
    }

    /** The edits a world would open with, its other packs being the server's, by their names alone. */
    private static Set<String> used(ResourceManager resources) {
        List<Pack> packs = new ArrayList<>();
        new OverridePack().loadPacks(packs::add);
        List<PackResources> all = new ArrayList<>(resources.listPacks().filter(pack -> !JesPack.ID.equals(pack.packId())).toList());
        try (PackResources edits = packs.get(0).open()) {
            all.add(edits);
            // As the game makes one before it reads anything. The server's own packs stay open.
            ResourceManager world = new MultiPackResourceManager(PackType.SERVER_DATA, all);
            Set<String> out = new HashSet<>();
            for (Kind kind : Kind.values()) {
                world.listResources(kind.folder(), file -> file.getPath().endsWith(".json")).forEach((file, resource) -> {
                    if (JesPack.ID.equals(resource.sourcePackId())) {
                        out.add(file.getPath().substring(kind.folder().length() + 1, file.getPath().length() - ".json".length()));
                    }
                });
            }
            return out;
        }
    }

    /** A structure given its own copy of a file uses that one, and the shared file isn't edited. */
    public static void copiesAreForOneStructure(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        inFreshFolder(dir -> {
            ResourceLocation start = Ids.parse("pillager_outpost/base_plates");
            for (Kind kind : new Kind[]{Kind.BIOMES, Kind.POOL}) {
                ResourceLocation id = kind == Kind.POOL ? start : BIOMES;
                ResourceLocation copy = StructureFileList.copyId(OUTPOST, id);
                expect(helper, StructureFileList.copy(server, OUTPOST, kind, id), "files.copied");
                helper.assertTrue(StructureFiles.has(kind, copy) && !StructureFiles.has(kind, id), kind + ": the shared file was edited, or there's no copy");
                String named = current(resources, Kind.STRUCTURE, OUTPOST).get(kind == Kind.POOL ? "start_pool" : "biomes").getAsString();
                helper.assertTrue(named.equals((kind == Kind.POOL ? "" : "#") + copy), "the structure names " + named);
            }
            //? if >=1.21 {
            /*expect(helper, StructureFileList.copy(server, OUTPOST, Kind.POOL, FEATURES), "files.copied");
            // The first pool has one too, for pieces that lead back to it.
            JsonArray aliases = current(resources, Kind.STRUCTURE, OUTPOST).getAsJsonArray("pool_aliases");
            helper.assertTrue(aliases.size() == 2, "the aliases are " + aliases);
            JsonObject alias = aliases.get(1).getAsJsonObject();
            helper.assertTrue(alias.get("alias").getAsString().equals(FEATURES.toString())
                    && alias.get("target").getAsString().equals(StructureFileList.copyId(OUTPOST, FEATURES).toString()), "the alias is " + alias);
            *///?} else {
            expect(helper, StructureFileList.copy(server, OUTPOST, Kind.POOL, FEATURES), "files.cant_copy");
            //?}
        });
        helper.succeed();
    }

    /** The outpost's list has its own file, its set, its biomes and its first pool, whether or not the loot index is built. */
    public static void listsTheOutpostsFiles(GameTestHelper helper) {
        StructureFileList.Files files = StructureFileList.of(helper.getLevel().getServer(), OUTPOST);
        Set<String> listed = new HashSet<>();
        files.rows().forEach(row -> listed.add(row.kind() + " " + row.id()));
        Set<String> expected = Set.of("STRUCTURE " + OUTPOST, "SET " + OUTPOSTS, "BIOMES " + BIOMES, "POOL minecraft:pillager_outpost/base_plates");
        helper.assertTrue(listed.containsAll(expected), "the outpost's files are " + listed);
        helper.succeed();
    }

    /** What the map draws: the outpost's first pool leads to its towers and feature plates, and those to the features. */
    public static void linksTheOutpostsPools(GameTestHelper helper) {
        ResourceLocation plates = Ids.parse("pillager_outpost/base_plates");
        ResourceLocation towers = Ids.parse("pillager_outpost/towers");
        ResourceLocation featurePlates = Ids.parse("pillager_outpost/feature_plates");
        List<PoolLinks.Link> links = PoolLinks.of(helper.getLevel().getServer(), List.of(plates, towers, featurePlates));
        for (PoolLinks.Link link : List.of(new PoolLinks.Link(plates, towers, false), new PoolLinks.Link(plates, featurePlates, false),
                new PoolLinks.Link(featurePlates, FEATURES, false), new PoolLinks.Link(towers, Ids.parse("outpost_rot"), true))) {
            helper.assertTrue(links.contains(link), link + " isn't among " + links);
        }
        helper.succeed();
    }
}
