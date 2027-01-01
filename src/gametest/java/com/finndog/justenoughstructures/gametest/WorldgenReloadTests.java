package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.leaveOutUnusedPacks;
import static com.finndog.justenoughstructures.gametest.TestSupport.reload;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.WorldgenJson;
import com.finndog.justenoughstructures.client.screen.JsonPaths;
import com.finndog.justenoughstructures.overrides.JesPack;
import com.finndog.justenoughstructures.server.CacheKeys;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
//? if >=1.21 {
/*import com.mojang.serialization.Lifecycle;
import java.util.HashMap;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.RegistrySynchronization;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.packs.repository.KnownPack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
*///?}
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.RegistryLayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;

/**
 * Which of the files that make up a structure the game reads again on a /reload, and which only when a
 * world is opened. Pack tools tells players which one an edit waits for, so this holds on every version.
 */
public final class WorldgenReloadTests {
    private static final TagKey<Biome> OUTPOST_BIOMES = TagKey.create(Registries.BIOME, Ids.parse("has_structure/pillager_outpost"));

    private WorldgenReloadTests() {
    }

    /** One edited file: where it is, what the edit does to it, and the edited value as it's found in the game's own copy. */
    private record Edit<T>(ResourceKey<? extends Registry<T>> registry, Codec<T> codec, String folder, String id, Consumer<JsonObject> change,
                           String field, String before, String after) {
        String read(RegistryAccess access) {
            JsonElement json = WorldgenJson.encode(codec, RegistryOps.create(JsonOps.INSTANCE, access), Regs.value(access.registryOrThrow(registry), Ids.parse(id)));
            JsonElement value = JsonPaths.get(json.getAsJsonObject(), field);
            return String.valueOf(value);
        }
    }

    private static final List<Edit<?>> EDITS = List.of(
            new Edit<>(Registries.TEMPLATE_POOL, StructureTemplatePool.DIRECT_CODEC, "worldgen/template_pool", "pillager_outpost/features",
                    json -> json.getAsJsonArray("elements").get(0).getAsJsonObject().add("weight", new JsonPrimitive(37)), "elements.0.weight", "1", "37"),
            new Edit<>(Registries.PROCESSOR_LIST, StructureProcessorType.DIRECT_CODEC, "worldgen/processor_list", "outpost_rot",
                    json -> json.getAsJsonArray("processors").get(0).getAsJsonObject().add("integrity", new JsonPrimitive(0.5)), "processors.0.integrity", "0.05", "0.5"),
            new Edit<>(Registries.STRUCTURE_SET, StructureSet.DIRECT_CODEC, "worldgen/structure_set", "pillager_outposts",
                    json -> json.getAsJsonObject("placement").add("spacing", new JsonPrimitive(40)), "placement.spacing", "32", "40"),
            new Edit<>(Registries.STRUCTURE, Structure.DIRECT_CODEC, "worldgen/structure", "pillager_outpost",
                    json -> json.add("size", new JsonPrimitive(6)), "size", "7", "6"));

    /**
     * After a /reload the pool, processor list, structure set and structure are still what they were, and
     * the biome tag is the edited one. Read as a world being opened reads them, all four are the edited ones.
     */
    public static void onlyTagsChangeOnReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Path dir;
        try {
            dir = Files.createTempDirectory("jes-worldgen");
            for (Edit<?> edit : EDITS) {
                JsonObject json = original(server, edit.folder() + "/" + edit.id());
                edit.change().accept(json);
                write(dir, edit.folder() + "/" + edit.id(), json);
            }
            JsonObject tag = original(server, "tags/worldgen/biome/has_structure/pillager_outpost");
            tag.getAsJsonArray("values").add("minecraft:the_void");
            write(dir, "tags/worldgen/biome/has_structure/pillager_outpost", tag);
            // Not something Pack tools edits, but the folder is a datapack, so it can be put in by hand.
            JsonObject plains = original(server, "worldgen/biome/plains");
            plains.addProperty("temperature", 0.375);
            write(dir, "worldgen/biome/plains", plains);
        } catch (IOException e) {
            throw new AssertionError("couldn't write the edited files", e);
        }
        Map<String, String> before = readAll(server.registryAccess());
        boolean voidBefore = voidHasOutposts(server);
        leaveOutUnusedPacks(server);
        JesPack.setFolder(dir);
        int[] stage = {0};
        String[] failed = {null};
        CompletableFuture<?>[] reloading = {reload(server)};
        helper.succeedWhen(() -> {
            helper.assertTrue(reloading[0].isDone(), "still reloading");
            if (stage[0] == 0) {
                try {
                    failed[0] = check(server, before, voidBefore);
                } catch (RuntimeException e) {
                    JustEnoughStructures.LOGGER.error("The reload test broke", e);
                    failed[0] = e.toString();
                }
                // Put back what the other tests expect, whatever was found.
                JesPack.setFolder(null);
                reloading[0] = reload(server);
                stage[0] = 1;
            }
            helper.assertTrue(reloading[0].isDone(), "still putting the files back");
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            helper.assertTrue(voidHasOutposts(server) == voidBefore, "the biome tag wasn't put back");
            helper.assertTrue(SavedLootTests.firstViews(server).equals(CacheKeys.fingerprint(server)), "with the files back as they were, previews are kept under another key");
        });
    }

    /** What's wrong, or null if everything is as it should be after the reload. */
    private static String check(MinecraftServer server, Map<String, String> before, boolean voidBefore) {
        Map<String, String> after = readAll(server.registryAccess());
        RegistryAccess.Frozen opened = asOpened(server);
        Map<String, String> reopened = readAll(opened);
        boolean voidAfter = voidHasOutposts(server);
        StringBuilder wrong = new StringBuilder();
        for (Edit<?> edit : EDITS) {
            String file = edit.folder();
            JustEnoughStructures.LOGGER.info("Reload test: {} was {}, after /reload {}, read as a world opening {}", file, before.get(file), after.get(file), reopened.get(file));
            if (!edit.before().equals(before.get(file)) || !edit.before().equals(after.get(file)) || !edit.after().equals(reopened.get(file))) {
                wrong.append(file).append(": ").append(before.get(file)).append(", ").append(after.get(file)).append(", ").append(reopened.get(file)).append("; ");
            }
        }
        JustEnoughStructures.LOGGER.info("Reload test: the biome tag had the void: {}, after /reload {}", voidBefore, voidAfter);
        if (voidBefore || !voidAfter) {
            wrong.append("biome tag: ").append(voidBefore).append(", ").append(voidAfter);
        }
        //? if >=1.21 {
        /*wrong.append(experimental(server, opened));
        *///?}
        // What's drawn now is still the old structure, so it can't be kept as what the edited files give.
        if (SavedLootTests.firstViews(server).equals(CacheKeys.fingerprint(server))) {
            wrong.append("; previews made now are kept as those of the edited files");
        }
        return wrong.length() == 0 ? null : "before, after /reload, as opened: " + wrong;
    }

    //? if >=1.21 {
    /*// The edits don't count as experimental, or the game warns of them each time the world is opened. Nor is their
    // pack offered as one a joining player may have already, as theirs holds other edits.
    private static String experimental(MinecraftServer server, RegistryAccess.Frozen opened) {
        StringBuilder wrong = new StringBuilder();
        for (Edit<?> edit : EDITS) {
            Lifecycle lifecycle = lifecycle(opened, edit);
            if (lifecycle != Lifecycle.stable()) {
                wrong.append("; the edited ").append(edit.folder()).append(" counts as ").append(lifecycle);
            }
        }
        if (server.getResourceManager().listPacks().anyMatch(pack -> JesPack.ID.equals(pack.packId()) && pack.location().knownPackInfo().isPresent())) {
            wrong.append("; the edits' pack is offered to joining players");
        }
        // What a player with JES is sent, whose game knows every pack it says it does.
        PackRepository theirs = ServerPacksSource.createVanillaTrustedRepository();
        theirs.reload();
        Set<KnownPack> known = theirs.getAvailablePacks().stream().flatMap(pack -> pack.location().knownPackInfo().stream()).collect(Collectors.toSet());
        Map<String, String> sent = new HashMap<>();
        RegistrySynchronization.packRegistries(RegistryOps.create(NbtOps.INSTANCE, withRest(server, opened)), opened, known, (registry, entries) -> {
            if (registry.equals(Registries.BIOME)) {
                entries.forEach(entry -> sent.put(entry.id().toString(), entry.data().map(Object::toString).orElse("left out")));
            }
        });
        if (!sent.get("minecraft:plains").contains("temperature:0.375f") || !sent.get("minecraft:desert").equals("left out")) {
            wrong.append("; a joining player is sent the edited plains as ").append(sent.get("minecraft:plains")).append(" and the desert as ").append(sent.get("minecraft:desert"));
        }
        return wrong.toString();
    }

    private static <T> Lifecycle lifecycle(RegistryAccess access, Edit<T> edit) {
        return access.registryOrThrow(edit.registry()).registrationInfo(ResourceKey.create(edit.registry(), Ids.parse(edit.id()))).orElseThrow().lifecycle();
    }
    *///?}

    private static Map<String, String> readAll(RegistryAccess access) {
        Map<String, String> out = new LinkedHashMap<>();
        EDITS.forEach(edit -> out.put(edit.folder(), edit.read(access)));
        return out;
    }

    private static boolean voidHasOutposts(MinecraftServer server) {
        Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
        return Regs.tag(biomes, OUTPOST_BIOMES).orElseThrow().stream()
                .anyMatch(biome -> biome.unwrapKey().map(key -> Ids.of(key).equals(Ids.parse("the_void"))).orElse(false));
    }

    /** The world's data read afresh with the datapacks as they are now, by what the game reads it with when a world opens. */
    private static RegistryAccess.Frozen asOpened(MinecraftServer server) {
        //? if >=26.3 {
        /*RegistryAccess.Frozen fixed = server.registries().getAccessForLoading(RegistryLayer.WORLD);
        return RegistryDataLoader.load(server.getResourceManager(), lookups(fixed), RegistryDataLoader.WORLD_REGISTRIES, Runnable::run).join();
        *///?} else if >=26.1 {
        /*RegistryAccess.Frozen fixed = server.registries().getAccessForLoading(RegistryLayer.WORLDGEN);
        return RegistryDataLoader.load(server.getResourceManager(), lookups(fixed), RegistryDataLoader.WORLDGEN_REGISTRIES, Runnable::run).join();
        *///?} else if >=1.21.2 {
        /*RegistryAccess.Frozen fixed = server.registries().getAccessForLoading(RegistryLayer.WORLDGEN);
        return RegistryDataLoader.load(server.getResourceManager(), lookups(fixed), RegistryDataLoader.WORLDGEN_REGISTRIES);
        *///?} else {
        RegistryAccess.Frozen fixed = server.registries().getAccessForLoading(RegistryLayer.WORLDGEN);
        return RegistryDataLoader.load(server.getResourceManager(), fixed, RegistryDataLoader.WORLDGEN_REGISTRIES);
        //?}
    }

    /** A world's data along with the blocks and the like it names, as the game sends it to a joining player. */
    private static RegistryAccess withRest(MinecraftServer server, RegistryAccess.Frozen opened) {
        //? if >=26.3 {
        /*return server.registries().replaceFrom(RegistryLayer.WORLD, opened).compositeAccess();
        *///?} else {
        return server.registries().replaceFrom(RegistryLayer.WORLDGEN, opened).compositeAccess();
        //?}
    }

    //? if >=1.21.2 {
    /*private static List<net.minecraft.core.HolderLookup.RegistryLookup<?>> lookups(RegistryAccess access) {
        List<net.minecraft.core.HolderLookup.RegistryLookup<?>> out = new java.util.ArrayList<>();
        access.registries().forEach(entry -> out.add(entry.value()));
        return out;
    }
    *///?}

    private static JsonObject original(MinecraftServer server, String path) throws IOException {
        ResourceLocation file = Ids.parse("minecraft:" + path + ".json");
        try (InputStream in = server.getResourceManager().getResourceOrThrow(file).open()) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void write(Path dir, String path, JsonObject json) throws IOException {
        Path file = dir.resolve("data/minecraft").resolve(path + ".json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, json.toString());
    }
}
