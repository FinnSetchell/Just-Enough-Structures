package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.expect;
import static com.finndog.justenoughstructures.gametest.TestSupport.key;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.client.screen.NeedsLook;
import com.finndog.justenoughstructures.loot.PoolLinks;
import com.finndog.justenoughstructures.overrides.JesPack;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Outcome;
import com.finndog.justenoughstructures.overrides.OverridePack;
import com.finndog.justenoughstructures.overrides.Standing;
import com.finndog.justenoughstructures.overrides.StructureFileCheck;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.overrides.TagEntry;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.network.Requests;
import com.finndog.justenoughstructures.overrides.FileChecks;
import com.finndog.justenoughstructures.server.PackToolsAccess;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.StructureFileList;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
//? if >=1.21 {
/*import java.util.Optional;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.repository.PackSource;
*///?}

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

    interface InFolder {
        void run(Path dir) throws IOException;
    }

    static void inFreshFolder(InFolder what) {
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
            PackToolsServer.forgetReopen();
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
                helper.assertTrue(StructureFiles.undoSave(kind, idOf(kind)).done(), kind + " couldn't be removed");
                helper.assertTrue(StructureFiles.view(resources, kind, idOf(kind)).status() == LootOverrides.Status.NONE, kind + " is still edited");
            }
        });
        helper.succeed();
    }

    /** Every file the game loaded can be saved as it is, or the editor couldn't change anything else in it. */
    public static void loadedFilesCanBeSaved(GameTestHelper helper) {
        List<String> refused = refusedAsLoaded(helper.getLevel().getServer());
        helper.assertTrue(refused.isEmpty(), refused.size() + " files can't be saved as they are, like " + refused.stream().limit(5).toList());
        helper.succeed();
    }

    /** The files the game loaded that saving would refuse, unchanged, and why. */
    public static List<String> refusedAsLoaded(MinecraftServer server) {
        List<String> out = new ArrayList<>();
        ResourceManager resources = server.getResourceManager();
        for (Kind kind : Kind.values()) {
            String folder = kind.folder() + "/";
            int checked = 0;
            for (ResourceLocation file : resources.listResources(kind.folder(), path -> path.getPath().endsWith(".json")).keySet()) {
                ResourceLocation id = Ids.of(file.getNamespace(), file.getPath().substring(folder.length(), file.getPath().length() - ".json".length()));
                if (!isLoaded(server, kind, id)) {
                    continue;
                }
                checked++;
                Component problem = StructureFileCheck.check(kind, id, StructureFiles.view(resources, kind, id).original());
                if (problem != null) {
                    out.add(kind + " " + id + ": " + problem.getString());
                }
            }
            JustEnoughStructures.LOGGER.info("Checked {} files in {}", checked, kind.folder());
        }
        out.forEach(line -> JustEnoughStructures.LOGGER.info("Can't be saved as it is: {}", line));
        return out;
    }

    /** Files can be left out for a mod that isn't there, and a tag for a biome that isn't. */
    private static boolean isLoaded(MinecraftServer server, Kind kind, ResourceLocation id) {
        RegistryAccess registries = server.registryAccess();
        return switch (kind) {
            case STRUCTURE -> registries.registryOrThrow(Registries.STRUCTURE).containsKey(id);
            case SET -> registries.registryOrThrow(Registries.STRUCTURE_SET).containsKey(id);
            case POOL -> registries.registryOrThrow(Registries.TEMPLATE_POOL).containsKey(id);
            case PROCESSORS -> registries.registryOrThrow(Registries.PROCESSOR_LIST).containsKey(id);
            case BIOMES -> Regs.tag(registries.registryOrThrow(Registries.BIOME), TagKey.create(Registries.BIOME, id)).isPresent();
        };
    }

    //? if >=26.3 {
    /*// A mod's file from before 26.3, which its library turns into the new shape as the game loads it, opens in that shape and saves.
    public static void olderFilesAreRewritten(GameTestHelper helper) {
        inFreshFolder(dir -> {
            String always = "{\"predicate_type\": \"minecraft:always_true\"}";
            ResourceManager list = packs(Kind.PROCESSORS, ROT, "{\"processors\": [{\"processor_type\": \"minecraft:rule\", \"rules\": [{\"input_predicate\": " + always
                    + ", \"location_predicate\": " + always + ", \"output_state\": {\"Name\": \"minecraft:oak_log\", \"Properties\": {\"axis\": \"x\"}}}]}]}");
            String rot = StructureFiles.view(list, Kind.PROCESSORS, ROT).original();
            helper.assertTrue(rot.contains("{\"id\":\"minecraft:oak_log\",\"properties\":{\"axis\":\"x\"}}"), "the block is written as " + rot);
            saves(helper, list, Kind.PROCESSORS, ROT, rot);

            JsonObject outpost = current(helper.getLevel().getServer().getResourceManager(), Kind.STRUCTURE, OUTPOST);
            outpost.add("spawn_overrides", JsonParser.parseString("{\"monster\": {\"bounding_box\": \"full\", \"spawns\": ["
                    + "{\"type\": \"minecraft:pillager\", \"weight\": 1, \"minCount\": 1, \"maxCount\": 3},"
                    + "{\"type\": \"minecraft:witch\", \"weight\": 1, \"minCount\": 2, \"maxCount\": 2}]}}"));
            ResourceManager structure = packs(Kind.STRUCTURE, OUTPOST, outpost.toString());
            String spawns = StructureFiles.view(structure, Kind.STRUCTURE, OUTPOST).original();
            helper.assertTrue(spawns.contains("\"count\":{\"type\":\"minecraft:uniform\",\"min_inclusive\":1,\"max_inclusive\":3}")
                    && spawns.contains("\"count\":2"), "the mobs are counted as " + spawns);
            saves(helper, structure, Kind.STRUCTURE, OUTPOST, spawns);
        });
        helper.succeed();
    }

    *///?}
    /** Edits that would keep a world from opening are refused, and nothing is written. */
    public static void brokenEditsAreRefused(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        inFreshFolder(dir -> {
            refused(helper, resources, Kind.SET, json -> json.getAsJsonObject("placement").add("separation", new JsonPrimitive(99)), "files.spacing_too_small");
            refused(helper, resources, Kind.STRUCTURE, json -> json.addProperty("start_pool", "minecraft:no_such_pool"), "files.missing");
            refused(helper, resources, Kind.STRUCTURE, json -> json.addProperty("biomes", "#minecraft:no_such_tag"), "files.missing");
            refused(helper, resources, Kind.POOL, json -> json.addProperty("fallback", "minecraft:no_such_pool"), "files.missing");
            refused(helper, resources, Kind.PROCESSORS, json -> json.getAsJsonArray("processors").get(0).getAsJsonObject()
                    .addProperty("processor_type", "minecraft:no_such_processor"), "files.invalid");
            refused(helper, resources, Kind.BIOMES, json -> json.getAsJsonArray("values").add("minecraft:no_such_biome"), "files.missing");
            refused(helper, resources, Kind.BIOMES, json -> json.getAsJsonArray("values").add("#" + BIOMES), "files.tag_in_itself");
            // Before 1.21 the game takes a wrong kind of value here as if it was left out.
            //? if >=1.21 {
            /*refused(helper, resources, Kind.BIOMES, json -> json.addProperty("replace", "maybe"), "files.invalid");
            refused(helper, resources, Kind.BIOMES, json -> json.getAsJsonArray("values").add(JsonParser.parseString("{\"id\": \"minecraft:plains\", \"required\": \"maybe\"}")), "files.invalid");
            *///?}
            refused(helper, resources, Kind.PROCESSORS, json -> json.getAsJsonArray("processors").add(becomes("minecraft:goldblock")), "files.block_missing");
            refused(helper, resources, Kind.PROCESSORS, json -> json.getAsJsonArray("processors").add(JsonParser.parseString(
                    "{\"processor_type\": \"minecraft:block_ignore\", \"blocks\": [" + blockState("minecraft:no_such_block") + "]}")), "files.block_missing");
            refused(helper, resources, Kind.POOL, json -> json.getAsJsonArray("elements").add(piece("")), "files.no_piece");
            refused(helper, resources, Kind.POOL, json -> json.getAsJsonArray("elements").add(piece("my_pack:tower_9")), "files.piece_missing");
            expect(helper, StructureFiles.save(resources, Kind.POOL, FEATURES, "{\"elements\": [").message(), "override.invalid_json_at");
            helper.assertTrue(!Files.exists(dir.resolve("data")), "a refused edit was written");
        });
        helper.succeed();
    }

    private static void refused(GameTestHelper helper, ResourceManager resources, Kind kind, Consumer<JsonObject> change, String why) {
        Outcome outcome = StructureFiles.save(resources, kind, idOf(kind), edited(resources, kind, idOf(kind), change));
        helper.assertTrue(!outcome.done() && key(outcome.message()).endsWith(why), kind + " expected " + why + " but got " + outcome.message().getString());
    }

    /** A rule that turns stone into a block, as this version of the game writes one. */
    private static JsonElement becomes(String block) {
        return JsonParser.parseString("{\"processor_type\": \"minecraft:rule\", \"rules\": [{\"input_predicate\": {\"predicate_type\": \"minecraft:block_match\", "
                + "\"block\": \"minecraft:stone\"}, \"location_predicate\": {\"predicate_type\": \"minecraft:always_true\"}, \"output_state\": " + blockState(block) + "}]}");
    }

    private static String blockState(String block) {
        //? if >=26.3 {
        /*return "\"" + block + "\"";
        *///?} else {
        return "{\"Name\": \"" + block + "\"}";
        //?}
    }

    private static JsonElement piece(String location) {
        return JsonParser.parseString("{\"weight\": 1, \"element\": {\"element_type\": \"minecraft:single_pool_element\", \"location\": \"" + location
                + "\", \"processors\": \"minecraft:empty\", \"projection\": \"rigid\"}}");
    }

    /** What's wrong is told in plain words with the place it's at, which comes through to the player, and never at great length. */
    public static void mistakesAreToldPlainly(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        inFreshFolder(dir -> {
            told(helper, resources, Kind.SET, json -> json.getAsJsonObject("placement").remove("spacing"), "files.field_empty", "placement.spacing");
            told(helper, resources, Kind.SET, json -> json.getAsJsonObject("placement").addProperty("spacing", "many"), "files.not_a_number", "placement.spacing");
            told(helper, resources, Kind.SET, json -> json.getAsJsonObject("placement").addProperty("separation", 99), "files.spacing_too_small", "placement.spacing");
            told(helper, resources, Kind.STRUCTURE, json -> json.addProperty("start_pool", ""), "files.field_empty", "start_pool");
            told(helper, resources, Kind.STRUCTURE, json -> json.addProperty("start_pool", "my_pack:no such"), "files.bad_name", "start_pool");
            told(helper, resources, Kind.STRUCTURE, json -> json.addProperty("start_pool", "my_pack:none"), "files.missing", "start_pool");
            told(helper, resources, Kind.POOL, json -> json.getAsJsonArray("elements").get(1).getAsJsonObject().remove("weight"), "files.field_empty", "elements.1.weight");
            int next = current(resources, Kind.PROCESSORS, ROT).getAsJsonArray("processors").size();
            told(helper, resources, Kind.PROCESSORS, json -> json.getAsJsonArray("processors").add(becomes("gold block")), "files.bad_block",
                    "processors." + next + ".rules.0.output_state" + (blockState("x").startsWith("{") ? ".Name" : ""));
            int biome = current(resources, Kind.BIOMES, BIOMES).getAsJsonArray("values").size();
            told(helper, resources, Kind.BIOMES, json -> json.getAsJsonArray("values").add(""), "files.field_empty", "values." + biome);

            Component game = StructureFileCheck.check(Kind.STRUCTURE, OUTPOST, edited(resources, Kind.STRUCTURE, OUTPOST, json -> json.addProperty("step", "x".repeat(5000))));
            helper.assertTrue(game != null && game.getString().length() < 500, "the game's words are " + (game == null ? "gone" : game.getString().length() + " long"));

            // One broken by hand says why it can't be loaded.
            saves(helper, resources, Kind.SET, OUTPOSTS, edited(resources, Kind.SET, OUTPOSTS, json -> json.getAsJsonObject("placement").addProperty("spacing", 40)));
            Files.writeString(dir.resolve("data/minecraft/worldgen/structure_set/pillager_outposts.json"),
                    edited(resources, Kind.SET, OUTPOSTS, json -> json.getAsJsonObject("placement").remove("spacing")));
            LootOverrides.View view = StructureFiles.view(resources, Kind.SET, OUTPOSTS);
            Standing standing = StructureFiles.standing(resources, Kind.SET, OUTPOSTS, view);
            byte[] sent = Blobs.toBytes(helper.getLevel().registryAccess(), buf -> PackToolsCodecs.writeFile(buf,
                    new PackToolsCodecs.FileReply(new PackToolsCodecs.TableReply(view, null), standing)));
            Component why = PackToolsCodecs.readFile(Blobs.fromBytes(helper.getLevel().registryAccess(), sent)).standing().why();
            helper.assertTrue(why != null && key(why).endsWith("files.field_empty"), "a file broken by hand says " + why);
        });
        helper.succeed();
    }

    private static void told(GameTestHelper helper, ResourceManager resources, Kind kind, Consumer<JsonObject> change, String why, String place) {
        Component said = StructureFiles.save(resources, kind, idOf(kind), edited(resources, kind, idOf(kind), change)).message();
        byte[] sent = Blobs.toBytes(helper.getLevel().registryAccess(), buf -> Messages.writeEditReply(buf, new Messages.EditReply(1, said, null)));
        Component got = Messages.readEditReply(Blobs.fromBytes(helper.getLevel().registryAccess(), sent)).message();
        helper.assertTrue(key(got).endsWith(why) && place.equals(FileChecks.place(got)),
                kind + " expected " + why + " at " + place + " but got " + key(got) + " at " + FileChecks.place(got) + ": " + got.getString());
    }

    /**
     * A mod's type of structure or placement can do without what the game's own need, so what it leaves out
     * isn't called empty in place of what's really wrong. What's there and blank or no number still is.
     */
    public static void moddedFilesMayLackFields(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        Function<Consumer<JsonObject>, String> tower = change -> edited(resources, Kind.STRUCTURE, OUTPOST, json -> {
            json.addProperty("type", "my_pack:tower");
            json.remove("max_distance_from_center");
            json.remove("start_height");
            change.accept(json);
        });
        JsonElement missing = JsonParser.parseString(tower.apply(json -> json.addProperty("start_pool", "my_pack:none")));
        toldAt(helper, StructureFileCheck.missing(Kind.STRUCTURE, missing, server, "my_pack:none"), "files.missing", "start_pool");
        // No mod here has the type, which is all that's wrong.
        toldAt(helper, StructureFileCheck.check(Kind.STRUCTURE, OUTPOST, tower.apply(json -> {
        })), "files.invalid", null);
        toldAt(helper, StructureFileCheck.check(Kind.STRUCTURE, OUTPOST, tower.apply(json -> json.addProperty("max_distance_from_center", ""))),
                "files.field_empty", "max_distance_from_center");
        toldAt(helper, StructureFileCheck.check(Kind.STRUCTURE, OUTPOST, tower.apply(json -> json.addProperty("size", "big"))), "files.not_a_number", "size");
        // Something of the mod's own can be there in place of a number.
        toldAt(helper, StructureFileCheck.check(Kind.STRUCTURE, OUTPOST, tower.apply(json -> json.add("size", new JsonObject()))), "files.invalid", null);
        toldAt(helper, StructureFileCheck.check(Kind.SET, OUTPOSTS, edited(resources, Kind.SET, OUTPOSTS, json -> {
            json.getAsJsonObject("placement").addProperty("type", "my_pack:spread");
            json.getAsJsonObject("placement").remove("salt");
        })), "files.invalid", null);
        // The game's own still need them.
        toldAt(helper, StructureFileCheck.check(Kind.STRUCTURE, OUTPOST, edited(resources, Kind.STRUCTURE, OUTPOST, json -> json.remove("max_distance_from_center"))),
                "files.field_empty", "max_distance_from_center");
        helper.succeed();
    }

    private static void toldAt(GameTestHelper helper, Component said, String why, String place) {
        helper.assertTrue(said != null && key(said).endsWith(why) && Objects.equals(place, FileChecks.place(said)),
                "expected " + why + " at " + place + " but got " + (said == null ? "nothing" : key(said) + " at " + FileChecks.place(said) + ": " + said.getString()));
    }

    /** Until every structure's pools have been read, an edited processor list or pool with no known structure isn't taken for one that none uses. */
    public static void unreadStructuresMayUseFiles(GameTestHelper helper) {
        PackToolsState now = PackToolsServer.state(helper.getLevel().getServer());
        helper.assertTrue(now.scanned() == LootIndexStore.scanned(), "Pack tools says the structures are " + (now.scanned() ? "" : "not ") + "read");
        for (Kind kind : Kind.values()) {
            boolean pools = kind == Kind.POOL || kind == Kind.PROCESSORS;
            for (boolean scanned : new boolean[]{false, true}) {
                StructureFileList.Row alone = new StructureFileList.Row(kind, ROT, LootOverrides.Status.ACTIVE, Standing.AFTER_REOPEN, false, List.of());
                StructureFileList.Row used = new StructureFileList.Row(kind, FEATURES, LootOverrides.Status.ACTIVE, Standing.AFTER_REOPEN, false, List.of(OUTPOST));
                PackToolsState sent = new PackToolsState(now.settings(), Set.of(), Map.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Map.of(), Map.of(),
                        List.of(), List.of(), Map.of(), List.of(alone, used), scanned);
                var registries = helper.getLevel().registryAccess();
                PackToolsState read = PackToolsCodecs.readTools(Blobs.fromBytes(registries, Blobs.toBytes(registries, buf -> PackToolsCodecs.writeTools(buf, sent))));
                helper.assertTrue(read.mayBeUsed(read.files().get(0)) == (pools && !scanned) && !read.mayBeUsed(read.files().get(1)),
                        kind + " with the structures " + (scanned ? "" : "not ") + "read: " + read.mayBeUsed(read.files().get(0)) + ", " + read.mayBeUsed(read.files().get(1)));
            }
        }
        helper.succeed();
    }

    /**
     * What the mod's own file names in vain can stay in an edit of it and in a structure's own copy,
     * as the game does without it there already.
     */
    public static void namesMissingBeforeStay(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation pool = Ids.parse("jes_test/vain_pieces");
        String pieces = "{\"fallback\": \"minecraft:empty\", \"elements\": [" + piece("my_pack:tower_9") + "]}";
        inFreshFolder(dir -> {
            // From 1.21 the game doesn't open a world with a block that isn't there, so no mod has one.
            //? if <1.21 {
            ResourceLocation list = Ids.parse("jes_test/vain");
            String rules = "{\"processors\": [" + becomes("minecraft:goldblock") + "]}";
            saves(helper, packs(Kind.PROCESSORS, list, rules), Kind.PROCESSORS, list, rules);
            //?}
            saves(helper, packs(Kind.POOL, pool, pieces), Kind.POOL, pool, pieces);
        });
        inFreshFolder(dir -> expect(helper, StructureFiles.save(server.getResourceManager(), Kind.POOL, pool, pieces).message(), "files.piece_missing"));
        helper.succeed();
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
            StructureFiles.undoSave(Kind.POOL, second);
            helper.assertTrue(used(resources).equals(Set.of("outpost_rot")), "with a pool gone, the world gets " + used(resources));
        });
        helper.succeed();
    }

    /**
     * A structure whose own copy of a file is left out as a world opens, as it names something gone since,
     * is left out with it: it would open, but without its biomes or some of its pieces.
     */
    public static void structuresGoWithTheirCopies(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        Map<Kind, ResourceLocation> copied = new EnumMap<>(Map.of(Kind.BIOMES, BIOMES));
        //? if >=1.21 {
        /*copied.put(Kind.POOL, FEATURES);
        *///?}
        copied.forEach((kind, shared) -> inFreshFolder(dir -> {
            expect(helper, StructureFileList.copy(server, OUTPOST, kind, shared), "files.copied");
            helper.assertTrue(used(resources).contains("pillager_outpost"), kind + ": the outpost's edit isn't used with its copy there");
            ResourceLocation copy = StructureFileList.copyId(OUTPOST, shared);
            Files.writeString(dir.resolve("data").resolve(copy.getNamespace()).resolve(kind.folder()).resolve(copy.getPath() + ".json"), kind == Kind.BIOMES
                    ? "{\"replace\": true, \"values\": [\"jes_test:gone\"]}" : "{\"fallback\": \"jes_test:gone\", \"elements\": []}");
            helper.assertTrue(used(resources).isEmpty(), kind + ": with the copy left out, the world still gets " + used(resources));
        }));
        helper.succeed();
    }

    /** An edit naming a file that a datapack's filter hides is left out as a world opens, as the game doesn't find it either. */
    public static void editsOfHiddenFilesAreLeftOut(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        inFreshFolder(dir -> {
            saves(helper, resources, Kind.SET, OUTPOSTS, StructureFiles.view(resources, Kind.SET, OUTPOSTS).original());
            saves(helper, resources, Kind.PROCESSORS, ROT, StructureFiles.view(resources, Kind.PROCESSORS, ROT).original());
            Path root = hidesTheOutpost();
            helper.assertTrue(used(resources).equals(Set.of("pillager_outposts", "outpost_rot")), "with nothing hidden, the world gets " + used(resources));
            helper.assertTrue(used(resources, pack("jes-filter", root)).equals(Set.of("outpost_rot")),
                    "with the outpost hidden, the world gets " + used(resources, pack("jes-filter", root)));
        });
        helper.succeed();
    }

    /** A datapack whose filter hides the outpost. */
    private static Path hidesTheOutpost() throws IOException {
        Path root = Files.createTempDirectory("jes-filter");
        Files.writeString(root.resolve("pack.mcmeta"), "{\"pack\": {\"pack_format\": 15, \"description\": \"\"}, \"filter\": {\"block\": "
                + "[{\"namespace\": \"minecraft\", \"path\": \"worldgen/structure/pillager_outpost.json\"}]}}");
        Files.createDirectories(root.resolve("data"));
        return root;
    }

    /** What keeps a file from being loaded without a mod that isn't there. Fabric 1.20.1 has none for structures' files. */
    //? if fabric {
    private static final String NEVER = "\"fabric:load_conditions\": [{\"condition\": \"fabric:all_mods_loaded\", \"values\": [\"jes_no_such_mod\"]}]";
    //?} else if neoforge {
    /*private static final String NEVER = "\"neoforge:conditions\": [{\"type\": \"neoforge:mod_loaded\", \"modid\": \"jes_no_such_mod\"}]";
    *///?} else if >=1.21 {
    /*private static final String NEVER = "\"forge:condition\": {\"type\": \"forge:mod_loaded\", \"modid\": \"jes_no_such_mod\"}";
    *///?} else {
    /*private static final String NEVER = "\"forge:conditions\": [{\"type\": \"forge:mod_loaded\", \"modid\": \"jes_no_such_mod\"}]";
    *///?}

    /** An edit naming a file its mod has switched off is left out as a world opens, whether the mod's own or edited too. */
    public static void editsOfSwitchedOffFilesAreLeftOut(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        JsonObject off = current(resources, Kind.STRUCTURE, OUTPOST);
        JsonParser.parseString("{" + NEVER + "}").getAsJsonObject().entrySet().forEach(entry -> off.add(entry.getKey(), entry.getValue()));
        inFreshFolder(dir -> {
            saves(helper, resources, Kind.SET, OUTPOSTS, StructureFiles.view(resources, Kind.SET, OUTPOSTS).original());
            Path root = Files.createTempDirectory("jes-off");
            Path file = root.resolve("data/minecraft/worldgen/structure/pillager_outpost.json");
            Files.createDirectories(file.getParent());
            Files.writeString(file, off.toString());
            //? if fabric && <1.21 {
            Set<String> expected = Set.of("pillager_outposts");
            //?} else {
            /*Set<String> expected = Set.of();
            *///?}
            helper.assertTrue(used(resources, pack("jes-off", root)).equals(expected), "with the outpost off, the world gets " + used(resources, pack("jes-off", root)));
            saves(helper, resources, Kind.STRUCTURE, OUTPOST, off.toString());
            helper.assertTrue(used(resources).contains("pillager_outposts") == expected.contains("pillager_outposts"), "with the outpost edited and off, the world gets " + used(resources));
        });
        helper.succeed();
    }

    private static PackResources pack(String id, Path root) {
        //? if >=1.21 {
        /*return new PathPackResources(new PackLocationInfo(id, Component.empty(), PackSource.BUILT_IN, Optional.empty()), root);
        *///?} else {
        return new PathPackResources(id, root, true);
        //?}
    }

    private static void saves(GameTestHelper helper, ResourceManager resources, Kind kind, ResourceLocation id, String json) {
        String before = StructureFiles.fingerprint(StructureFiles.view(resources, kind, id));
        Outcome saved = StructureFiles.save(resources, kind, id, json);
        helper.assertTrue(saved.done(), id + " was refused: " + saved.message().getString());
        helper.assertTrue(json.equals(StructureFiles.view(resources, kind, id).original())
                || !before.equals(StructureFiles.fingerprint(StructureFiles.view(resources, kind, id))), id + " looks the same once saved");
    }

    /**
     * An edit that's left out as a world opens says so, and why, instead of that it's in use. One saved
     * since waits for the world to be opened again, whatever was left out before.
     */
    public static void leftOutEditsSayWhy(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        ResourceLocation first = Ids.parse("jes_test/first");
        ResourceLocation second = Ids.parse("jes_test/second");
        try {
            inFreshFolder(dir -> {
                saves(helper, resources, Kind.PROCESSORS, ROT, StructureFiles.view(resources, Kind.PROCESSORS, ROT).original());
                saves(helper, resources, Kind.SET, OUTPOSTS, StructureFiles.view(resources, Kind.SET, OUTPOSTS).original());
                saves(helper, resources, Kind.POOL, FEATURES, StructureFiles.view(resources, Kind.POOL, FEATURES).original());
                Path meta = dir.resolve("overrides.json");
                JsonObject kept = JsonParser.parseString(Files.readString(meta)).getAsJsonObject();
                JsonObject entry = kept.getAsJsonObject("worldgen/processor_list|" + ROT);
                entry.add("mods", JsonParser.parseString("[\"a_mod_that_is_gone\"]"));
                entry.add("mod_names", JsonParser.parseString("{\"a_mod_that_is_gone\": \"Some Mod\"}"));
                Files.writeString(meta, kept.toString());
                Files.writeString(dir.resolve("data/minecraft/worldgen/structure_set/pillager_outposts.json"), "{\"structures\": []}");
                stands(helper, resources, Kind.PROCESSORS, ROT, "AFTER_REOPEN");
                openedWith(resources);
                stands(helper, resources, Kind.PROCESSORS, ROT, "left_out(left_out.mod_gone(Some Mod))");
                stands(helper, resources, Kind.SET, OUTPOSTS, "left_out(left_out.broken(");
                stands(helper, resources, Kind.POOL, FEATURES, "IN_USE");
                stands(helper, resources, Kind.STRUCTURE, OUTPOST, "NONE");

                List<StructureFileList.Row> look = NeedsLook.files(PackToolsServer.state(server));
                helper.assertTrue(look.stream().map(StructureFileList.Row::id).toList().equals(List.of(OUTPOSTS, ROT)), "needing a look: " + look);
                helper.assertTrue(look.get(0).users().equals(List.of(OUTPOST)), "the set is used by " + look.get(0).users());

                saves(helper, resources, Kind.PROCESSORS, ROT, StructureFiles.view(resources, Kind.PROCESSORS, ROT).original());
                stands(helper, resources, Kind.PROCESSORS, ROT, "AFTER_REOPEN");
            });
            inFreshFolder(dir -> {
                saves(helper, resources, Kind.POOL, second, "{\"fallback\": \"minecraft:empty\", \"elements\": []}");
                saves(helper, resources, Kind.POOL, first, "{\"fallback\": \"" + second + "\", \"elements\": []}");
                saves(helper, resources, Kind.STRUCTURE, OUTPOST, edited(resources, Kind.STRUCTURE, OUTPOST, json -> json.addProperty("start_pool", first.toString())));
                StructureFiles.undoSave(Kind.POOL, second);
                openedWith(resources);
                stands(helper, resources, Kind.POOL, first, "left_out.nothing(left_out.missing(left_out.what.pool(" + second + ")))");
                stands(helper, resources, Kind.STRUCTURE, OUTPOST, "left_out(left_out.left_too(left_out.what.pool(" + first + ")))");
            });
            inFreshFolder(dir -> {
                expect(helper, StructureFileList.copy(server, OUTPOST, Kind.BIOMES, BIOMES), "files.copied");
                ResourceLocation copy = StructureFileList.copyId(OUTPOST, BIOMES);
                Files.writeString(dir.resolve("data").resolve(copy.getNamespace()).resolve(Kind.BIOMES.folder()).resolve(copy.getPath() + ".json"),
                        "{\"replace\": true, \"values\": [\"jes_test:gone\"]}");
                openedWith(resources);
                stands(helper, resources, Kind.STRUCTURE, OUTPOST, "left_out(left_out.left_too(left_out.what.copy(left_out.what.biomes(" + BIOMES + "))))");
            });
            inFreshFolder(dir -> {
                saves(helper, resources, Kind.SET, OUTPOSTS, StructureFiles.view(resources, Kind.SET, OUTPOSTS).original());
                openedWith(resources, pack("jes-filter", hidesTheOutpost()));
                stands(helper, resources, Kind.SET, OUTPOSTS, "left_out(left_out.hidden(left_out.what.structure(" + OUTPOST + ")))");
            });
            //? if !fabric || >=1.21 {
            /*inFreshFolder(dir -> {
                JsonObject off = current(resources, Kind.STRUCTURE, OUTPOST);
                JsonParser.parseString("{" + NEVER + "}").getAsJsonObject().entrySet().forEach(entry -> off.add(entry.getKey(), entry.getValue()));
                saves(helper, resources, Kind.SET, OUTPOSTS, StructureFiles.view(resources, Kind.SET, OUTPOSTS).original());
                saves(helper, resources, Kind.STRUCTURE, OUTPOST, off.toString());
                openedWith(resources);
                stands(helper, resources, Kind.SET, OUTPOSTS, "left_out(left_out.switched_off(left_out.what.structure(" + OUTPOST + ")))");
                stands(helper, resources, Kind.STRUCTURE, OUTPOST, "left_out.nothing(left_out.conditions())");
            });
            *///?}
        } finally {
            PackToolsServer.forgetReopen();
            StructureFiles.opening(resources);
        }
        helper.succeed();
    }

    /**
     * A saved biome tag waits for a /reload before it's in use, and for the world to be opened again too
     * if it lets a structure into a dimension that was opened without it, as its own copy does.
     */
    public static void biomeEditsWaitForReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        PackToolsServer.forgetReopen();
        try {
            inFreshFolder(dir -> {
                stands(helper, resources, Kind.BIOMES, BIOMES, "NONE");
                saves(helper, resources, Kind.BIOMES, BIOMES, "{\"replace\": true, \"values\": [\"minecraft:desert\"]}");
                stands(helper, resources, Kind.BIOMES, BIOMES, "AFTER_RELOAD");
                PackToolsServer.reloaded();
                stands(helper, resources, Kind.BIOMES, BIOMES, "IN_USE");

                helper.assertTrue(server.getLevel(Level.NETHER) != null, "the test server has no Nether");
                saves(helper, resources, Kind.BIOMES, BIOMES, "{\"replace\": true, \"values\": [\"#minecraft:is_nether\"]}");
                stands(helper, resources, Kind.BIOMES, BIOMES, "AFTER_RELOAD_AND_REOPEN");
                PackToolsServer.reloaded();

                helper.assertTrue(StructureFiles.remove(resources, Kind.BIOMES, BIOMES).done(), "the edit wasn't removed");
                stands(helper, resources, Kind.BIOMES, BIOMES, "AFTER_RELOAD");
                PackToolsServer.reloaded();
                stands(helper, resources, Kind.BIOMES, BIOMES, "NONE");
            });
            inFreshFolder(dir -> {
                expect(helper, StructureFileList.copy(server, OUTPOST, Kind.BIOMES, BIOMES), "files.copied");
                ResourceLocation copy = StructureFileList.copyId(OUTPOST, BIOMES);
                stands(helper, resources, Kind.BIOMES, copy, "AFTER_RELOAD_AND_REOPEN");
                PackToolsServer.reloaded();
                stands(helper, resources, Kind.BIOMES, copy, "AFTER_REOPEN");
                PackToolsServer.forgetReopen();
                stands(helper, resources, Kind.BIOMES, copy, "IN_USE");
            });
        } finally {
            PackToolsServer.reloaded();
            PackToolsServer.forgetReopen();
        }
        helper.succeed();
    }

    /**
     * Pack tools counts what still waits for the world to be opened again once a /reload is done, an edit
     * that was removed too, and has every file it counts in its list.
     */
    public static void filesWaitingAreCounted(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        PackToolsServer.forgetReopen();
        try {
            inFreshFolder(dir -> {
                saves(helper, resources, Kind.SET, OUTPOSTS, StructureFiles.view(resources, Kind.SET, OUTPOSTS).original());
                saves(helper, resources, Kind.POOL, FEATURES, StructureFiles.view(resources, Kind.POOL, FEATURES).original());
                saves(helper, resources, Kind.BIOMES, BIOMES, "{\"replace\": true, \"values\": [\"minecraft:desert\"]}");
                PackToolsServer.reloaded();
                PackToolsState state = PackToolsServer.state(server);
                helper.assertTrue(state.waiting() == 0 && state.waitingToReopen() == 2, state.waiting() + " wait for a /reload and " + state.waitingToReopen() + " for the world");
                helper.assertTrue(StructureFiles.remove(resources, Kind.POOL, FEATURES).done(), "the edit wasn't removed");
                state = PackToolsServer.state(server);
                helper.assertTrue(state.waitingToReopen() == 2, "with an edit removed, " + state.waitingToReopen() + " wait for the world");
                helper.assertTrue(state.files().stream().map(StructureFileList.Row::id).toList().equals(List.of(OUTPOSTS, FEATURES, BIOMES)), "the files are " + state.files());
                Map<ResourceLocation, List<StructureFileList.Row>> listed = NeedsLook.edited(state);
                helper.assertTrue(listed.values().stream().mapToInt(List::size).sum() == 3 && listed.get(OUTPOST).size() >= 2, "Your edits lists " + listed);
                PackToolsServer.forgetReopen();
                helper.assertTrue(PackToolsServer.state(server).waitingToReopen() == 0, "opened again, something still waits");
            });
        } finally {
            PackToolsServer.reloaded();
            PackToolsServer.forgetReopen();
        }
        helper.succeed();
    }

    /** As if a world had just been opened with the edits saved now. */
    private static void openedWith(ResourceManager resources, PackResources... more) {
        PackToolsServer.forgetReopen();
        opened(resources, StructureFiles::opening, more);
    }

    /** Checks how a file's edit stands once it's been sent to a player: a use's name, or the start of why it's left out. */
    private static void stands(GameTestHelper helper, ResourceManager resources, Kind kind, ResourceLocation id, String expected) {
        PackToolsCodecs.FileReply reply = new PackToolsCodecs.FileReply(new PackToolsCodecs.TableReply(StructureFiles.view(resources, kind, id), null),
                StructureFiles.standing(resources, kind, id));
        var registries = helper.getLevel().registryAccess();
        Standing read = PackToolsCodecs.readFile(Blobs.fromBytes(registries, Blobs.toBytes(registries, buf -> PackToolsCodecs.writeFile(buf, reply)))).standing();
        String stands = read.isLeftOut() ? keys(read.why()) : read.use().name();
        helper.assertTrue(read.isLeftOut() ? stands.startsWith(expected) : stands.equals(expected), id + " stands as " + stands + ", not " + expected);
    }

    /** A text's keys and what's in them, as in "left_out(left_out.mod_gone(Some Mod))". */
    private static String keys(Object text) {
        if (!(text instanceof Component component) || !(component.getContents() instanceof TranslatableContents words)) {
            return text instanceof Component component ? component.getString() : String.valueOf(text);
        }
        return words.getKey().substring(words.getKey().indexOf(".files.") + ".files.".length())
                + Arrays.stream(words.getArgs()).map(StructureFileTests::keys).collect(Collectors.joining(", ", "(", ")"));
    }

    /** The edits a world would open with, its other packs being the server's and these above them, by their names alone. */
    private static Set<String> used(ResourceManager resources, PackResources... more) {
        Set<String> out = new HashSet<>();
        opened(resources, world -> {
            for (Kind kind : Kind.values()) {
                world.listResources(kind.folder(), file -> file.getPath().endsWith(".json")).forEach((file, resource) -> {
                    if (JesPack.ID.equals(resource.sourcePackId())) {
                        out.add(file.getPath().substring(kind.folder().length() + 1, file.getPath().length() - ".json".length()));
                    }
                });
            }
        }, more);
        return out;
    }

    /** Hands over the files a world would open with, as {@link #used} has them. */
    private static void opened(ResourceManager resources, Consumer<ResourceManager> what, PackResources... more) {
        List<Pack> packs = new ArrayList<>();
        new OverridePack().loadPacks(packs::add);
        List<PackResources> all = new ArrayList<>(resources.listPacks().filter(pack -> !JesPack.ID.equals(pack.packId())).toList());
        all.addAll(List.of(more));
        try (PackResources edits = packs.get(0).open()) {
            all.add(edits);
            // As the game makes one before it reads anything. The server's own packs stay open.
            what.accept(new MultiPackResourceManager(PackType.SERVER_DATA, all));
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

    /** A copy holds what it's asked to, with a change that isn't saved, and the shared file stays as it was. */
    public static void copiesTakeUnsavedChanges(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        inFreshFolder(dir -> {
            String changed = "{\"replace\": true, \"values\": [\"minecraft:desert\"]}";
            expect(helper, StructureFileList.copy(server, OUTPOST, Kind.BIOMES, BIOMES, changed), "files.copied");
            ResourceLocation copy = StructureFileList.copyId(OUTPOST, BIOMES);
            helper.assertTrue(JsonParser.parseString(changed).equals(current(resources, Kind.BIOMES, copy)), "the copy holds " + current(resources, Kind.BIOMES, copy));
            helper.assertTrue(!StructureFiles.has(Kind.BIOMES, BIOMES), "the shared file was edited too");
            expect(helper, StructureFileList.copy(server, OUTPOST, Kind.POOL, Ids.parse("pillager_outpost/base_plates"), "{\"elements\": 3}"), "files.field_empty");
        });
        helper.succeed();
    }

    /**
     * A structure's own copy can't be removed while the structure names it. Once nothing does, copying again
     * starts from the shared file as it is, rather than from what the old copy had become.
     */
    public static void namedCopiesStay(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        inFreshFolder(dir -> {
            ResourceLocation start = Ids.parse("pillager_outpost/base_plates");
            for (Kind kind : new Kind[]{Kind.BIOMES, Kind.POOL}) {
                ResourceLocation shared = kind == Kind.POOL ? start : BIOMES;
                ResourceLocation copy = StructureFileList.copyId(OUTPOST, shared);
                expect(helper, StructureFileList.copy(server, OUTPOST, kind, shared), "files.copied");
                expect(helper, StructureFiles.remove(resources, kind, copy).message(), "files.still_used");
                helper.assertTrue(StructureFiles.has(kind, copy), kind + ": the copy is gone, though the structure names it");
                saves(helper, resources, kind, copy, edited(resources, kind, copy, json -> json.add(kind == Kind.POOL ? "elements" : "values", new JsonArray())));
                helper.assertTrue(StructureFiles.undoSave(Kind.STRUCTURE, OUTPOST).done(), "the structure's edit couldn't be removed");
                expect(helper, StructureFileList.copy(server, OUTPOST, kind, shared), "files.copied");
                helper.assertTrue(current(resources, kind, copy).equals(current(resources, kind, shared)), kind + ": copying again gave the old copy");
                helper.assertTrue(movedAside(dir, copy).stream().anyMatch(json -> json.getAsJsonArray(kind == Kind.POOL ? "elements" : "values").isEmpty()),
                        kind + ": the old copy's changes are gone, with " + movedAside(dir, copy) + " in the removed folder");
                helper.assertTrue(StructureFiles.undoSave(Kind.STRUCTURE, OUTPOST).done() && StructureFiles.remove(resources, kind, copy).done(),
                        kind + ": a copy nothing names couldn't be removed");
            }
        });
        helper.succeed();
    }

    /** What's been moved aside of a file, by its name alone. */
    private static List<JsonObject> movedAside(Path dir, ResourceLocation id) throws IOException {
        List<JsonObject> out = new ArrayList<>();
        Path removed = dir.resolve("removed");
        if (Files.isDirectory(removed)) {
            try (Stream<Path> files = Files.walk(removed)) {
                for (Path file : files.filter(path -> path.toString().replace('\\', '/').endsWith(id.getPath() + ".json")).toList()) {
                    out.add(JsonParser.parseString(Files.readString(file)).getAsJsonObject());
                }
            }
        }
        return out;
    }

    /** Pools and processor lists made in the editor are listed as soon as they're saved, however many files lead to them. */
    public static void newFilesAreListed(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        ResourceLocation start = Ids.parse("pillager_outpost/base_plates");
        ResourceLocation near = Ids.parse("jes_test:near");
        ResourceLocation far = Ids.parse("jes_test:far");
        ResourceLocation rot = Ids.parse("jes_test:rot");
        inFreshFolder(dir -> {
            saves(helper, resources, Kind.PROCESSORS, rot, "{\"processors\": []}");
            saves(helper, resources, Kind.POOL, far, "{\"fallback\": \"minecraft:empty\", \"elements\": [{\"weight\": 1, \"element\": {\"element_type\": \"minecraft:single_pool_element\", "
                    + "\"location\": \"minecraft:pillager_outpost/base_plate\", \"processors\": \"jes_test:rot\", \"projection\": \"rigid\"}}]}");
            saves(helper, resources, Kind.POOL, near, "{\"fallback\": \"jes_test:far\", \"elements\": []}");
            helper.assertTrue(StructureFileList.of(server, OUTPOST).rows().stream().noneMatch(row -> row.id().getNamespace().equals("jes_test")),
                    "files nothing of the outpost's names are listed as its own");
            saves(helper, resources, Kind.POOL, start, edited(resources, Kind.POOL, start, json -> json.addProperty("fallback", near.toString())));
            Set<String> listed = new HashSet<>();
            StructureFileList.of(server, OUTPOST).rows().forEach(row -> listed.add(row.kind() + " " + row.id()));
            helper.assertTrue(listed.containsAll(Set.of("POOL " + near, "POOL " + far, "PROCESSORS " + rot)), "the outpost's files are " + listed);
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

    /**
     * A tag is shown as every pack together make it: one that replaces starts it again, one the game can't
     * read is left out whole, and on Forge and NeoForge one can take out what others put in.
     */
    public static void tagsAreJoined(GameTestHelper helper) {
        ResourceLocation tag = Ids.parse("jes_test:biomes");
        String joined = joined(tag, "{\"values\": [\"minecraft:desert\"]}",
                "{\"replace\": true, \"values\": [\"plains\", {\"id\": \"minecraft:taiga\", \"required\": false}]}",
                "{\"values\": [\"minecraft:river\", 5]}",
                "{\"values\": [\"minecraft:plains\", \"minecraft:beach\"], \"remove\": [\"minecraft:taiga\"]}");
        JsonArray values = JsonParser.parseString(joined).getAsJsonObject().getAsJsonArray("values");
        List<String> named = new ArrayList<>();
        values.forEach(value -> named.add(TagEntry.read(value).name()));
        //? if fabric {
        List<String> expected = List.of("minecraft:plains", "minecraft:taiga", "minecraft:beach");
        //?} else {
        /*List<String> expected = List.of("minecraft:plains", "minecraft:beach");
        *///?}
        helper.assertTrue(named.equals(expected), "the tag has " + named + ", not " + expected);
        helper.assertTrue(joined(tag, "{\"values\": 5}") == null, "a tag nothing can read was shown as one");
        helper.succeed();
    }

    /** A tag as the packs with these files in, the first at the bottom, together make it. */
    private static String joined(ResourceLocation tag, String... files) {
        return StructureFiles.view(packs(Kind.BIOMES, tag, files), Kind.BIOMES, tag).original();
    }

    /** Packs that each have one of these as the same file, the first at the bottom. */
    private static ResourceManager packs(Kind kind, ResourceLocation id, String... files) {
        List<PackResources> packs = new ArrayList<>();
        try {
            for (String file : files) {
                Path root = Files.createTempDirectory("jes-pack");
                Path to = root.resolve("data").resolve(id.getNamespace()).resolve(kind.folder()).resolve(id.getPath() + ".json");
                Files.createDirectories(to.getParent());
                Files.writeString(to, file);
                packs.add(pack("jes-pack" + packs.size(), root));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new MultiPackResourceManager(PackType.SERVER_DATA, packs);
    }

    /** Both ways of writing a tag's entry are read, and what isn't one gives nothing. */
    public static void tagEntriesAreRead(GameTestHelper helper) {
        Map<String, TagEntry> expected = Map.of("\"plains\"", new TagEntry(Ids.parse("plains"), false, true),
                "\"#minecraft:is_forest\"", new TagEntry(Ids.parse("is_forest"), true, true),
                "{\"id\": \"mod:biome\", \"required\": false}", new TagEntry(Ids.parse("mod:biome"), false, false),
                "{\"id\": \"#mod:tag\"}", new TagEntry(Ids.parse("mod:tag"), true, true));
        expected.forEach((json, entry) -> {
            TagEntry read = TagEntry.read(JsonParser.parseString(json));
            helper.assertTrue(entry.equals(read), json + " was read as " + read);
        });
        for (String json : List.of("5", "{}", "[]", "\"Not An Id\"", "{\"id\": 5}")) {
            helper.assertTrue(TagEntry.read(JsonParser.parseString(json)) == null, json + " was read as an entry");
        }
        helper.succeed();
    }

    /**
     * An edit is kept with the mods it can't do without: those a file's conditions name are, and one only
     * named by an entry of a tag that may be missing isn't.
     */
    public static void editsKeepTheModsTheyNeed(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        inFreshFolder(dir -> {
            saves(helper, resources, Kind.POOL, FEATURES, edited(resources, Kind.POOL, FEATURES, json -> json.add("fabric:load_conditions",
                    JsonParser.parseString("[{\"condition\": \"fabric:all_mods_loaded\", \"values\": [\"justenoughstructures\"]}]"))));
            saves(helper, resources, Kind.BIOMES, BIOMES, edited(resources, Kind.BIOMES, BIOMES, json -> json.getAsJsonArray("values")
                    .add(JsonParser.parseString("{\"id\": \"justenoughstructures:no_such_biome\", \"required\": false}"))));
            JsonObject meta = JsonParser.parseString(Files.readString(dir.resolve("overrides.json"))).getAsJsonObject();
            String pool = String.valueOf(meta.get("worldgen/template_pool|" + FEATURES));
            String tag = String.valueOf(meta.get("tags/worldgen/biome|" + BIOMES));
            helper.assertTrue(pool.contains("\"justenoughstructures\""), "a mod the pool's conditions name wasn't kept with it: " + pool);
            helper.assertTrue(!tag.contains("\"justenoughstructures\""), "a mod the tag can do without was kept with it: " + tag);
        });
        helper.succeed();
    }

    //? if neoforge {
    /*private static final String EVERY_BIOME = "neoforge:any";
    *///?} else {
    private static final String EVERY_BIOME = "forge:any";
    //?}

    //? if !fabric {
    /*// The sets of biomes only Forge and NeoForge have can be used, like the one of every biome.
    public static void loaderBiomeSetsAreRead(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        inFreshFolder(dir -> saves(helper, resources, Kind.STRUCTURE, OUTPOST, edited(resources, Kind.STRUCTURE, OUTPOST, json -> {
            JsonObject set = new JsonObject();
            set.addProperty("type", EVERY_BIOME);
            json.add("biomes", set);
        })));
        helper.succeed();
    }

    *///?}
    /** A save made from an older version of a file than the one that's there is refused, and nobody without Pack tools gets or changes a file. */
    public static void savesDontUndoNewerOnes(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        ServerPlayer player = TestPlayers.mock(helper);
        PackToolsAccess.PermissionCheck permissions = PackToolsAccess.permissions();
        try {
            inFreshFolder(dir -> {
                String opened = StructureFiles.fingerprint(StructureFiles.view(resources, Kind.POOL, FEATURES));
                String mine = edited(resources, Kind.POOL, FEATURES, json -> json.getAsJsonArray("elements").remove(0));
                PackToolsAccess.setPermissions((asked, node) -> false);
                PackToolsAccess.forget();
                helper.assertTrue(!key(PackToolsServer.saveFile(player, Kind.POOL, FEATURES, mine, opened)).contains("files.saved")
                        && !StructureFiles.has(Kind.POOL, FEATURES), "someone who can't use Pack tools saved a file");
                helper.assertTrue(PackToolsServer.filesFor(player, OUTPOST).files() == null, "someone who can't use Pack tools got a list of files");
                PackToolsAccess.setPermissions((asked, node) -> true);
                PackToolsAccess.forget();
                expect(helper, PackToolsServer.saveFile(player, Kind.POOL, FEATURES, mine, opened), "files.saved");
                expect(helper, PackToolsServer.saveFile(player, Kind.POOL, FEATURES, mine, opened), "files.changed_since");
                String biomes = StructureFiles.fingerprint(StructureFiles.view(resources, Kind.BIOMES, BIOMES));
                expect(helper, PackToolsServer.saveFile(player, Kind.BIOMES, BIOMES, StructureFiles.view(resources, Kind.BIOMES, BIOMES).original(), biomes), "files.saved_biomes");
            });
        } finally {
            PackToolsAccess.setPermissions(permissions);
            PackToolsAccess.forget();
        }
        helper.succeed();
    }

    /** Deleting or keeping an edit does nothing once someone has saved the file again, as the player hasn't seen that one. */
    public static void actionsLeaveNewerSaves(GameTestHelper helper) {
        ResourceManager resources = helper.getLevel().getServer().getResourceManager();
        ServerPlayer player = TestPlayers.mock(helper);
        PackToolsAccess.PermissionCheck permissions = PackToolsAccess.permissions();
        try {
            PackToolsAccess.setPermissions((asked, node) -> true);
            PackToolsAccess.forget();
            inFreshFolder(dir -> {
                saves(helper, resources, Kind.POOL, FEATURES, edited(resources, Kind.POOL, FEATURES, json -> json.getAsJsonArray("elements").remove(0)));
                String seen = StructureFiles.fingerprint(StructureFiles.view(resources, Kind.POOL, FEATURES));
                String newer = edited(resources, Kind.POOL, FEATURES, json -> json.getAsJsonArray("elements").remove(1));
                saves(helper, resources, Kind.POOL, FEATURES, newer);
                for (int action : new int[]{JesNetwork.ACTION_REMOVE, JesNetwork.ACTION_KEEP}) {
                    expect(helper, PackToolsServer.fileAction(player, new Requests.FileAction(1, Kind.POOL, FEATURES, seen, action)), "files.changed_meanwhile");
                    helper.assertTrue(JsonParser.parseString(newer).equals(current(resources, Kind.POOL, FEATURES)), "a save the player hadn't seen was changed");
                }
                String now = StructureFiles.fingerprint(StructureFiles.view(resources, Kind.POOL, FEATURES));
                expect(helper, PackToolsServer.fileAction(player, new Requests.FileAction(1, Kind.POOL, FEATURES, now, JesNetwork.ACTION_REMOVE)), "files.removed");
                helper.assertTrue(!StructureFiles.has(Kind.POOL, FEATURES), "the edit is still there");
            });
        } finally {
            PackToolsAccess.setPermissions(permissions);
            PackToolsAccess.forget();
        }
        helper.succeed();
    }

    /** The list of files reads back as it was sent. */
    public static void listsAreSentWhole(GameTestHelper helper) {
        StructureFileList.Files files = StructureFileList.of(helper.getLevel().getServer(), OUTPOST)
                .with(Map.of("pools", List.of(FEATURES, ROT)), List.of(new PoolLinks.Link(FEATURES, ROT, true)));
        byte[] sent = Blobs.toBytes(helper.getLevel().registryAccess(), buf -> PackToolsCodecs.writeFiles(buf, new PackToolsCodecs.FilesReply(files, null)));
        StructureFileList.Files read = PackToolsCodecs.readFiles(Blobs.fromBytes(helper.getLevel().registryAccess(), sent)).files();
        helper.assertTrue(files.equals(read), "sent " + files + " and got " + read);
        helper.succeed();
    }
}
