package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.overrides.TagEntry;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;

/**
 * Whether an edited biome tag needs more than a /reload. The game reads the tag again on one, but it
 * settles which structures a dimension can have at all as the world opens.
 */
public final class BiomeReach {
    private BiomeReach() {
    }

    /** Whether the tag, as it's saved, lets a structure into a dimension it couldn't be in when the world was opened. */
    public static boolean needsReopening(MinecraftServer server, ResourceLocation tag) {
        boolean used = server.registryAccess().registryOrThrow(Registries.STRUCTURE).stream().anyMatch(structure -> names(structure, tag));
        if (!used) {
            // Only an edited structure names it, like for its own copy, and that's read as a world opens.
            return StructureFiles.statuses(server.getResourceManager(), Kind.STRUCTURE).keySet().stream()
                    .anyMatch(structure -> StructureFiles.editsNamedBy(server.getResourceManager(), Kind.STRUCTURE, structure, Kind.BIOMES).contains(tag));
        }
        Set<ResourceLocation> biomes = new HashSet<>();
        addBiomes(server, tag, biomes, new HashSet<>());
        for (Map.Entry<ResourceKey<StructureSet>, StructureSet> set : server.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).entrySet()) {
            if (set.getValue().structures().stream().noneMatch(member -> names(member.structure().value(), tag))) {
                continue;
            }
            for (ServerLevel level : server.getAllLevels()) {
                if (level != EditPlots.level(server) && !has(level, set.getKey()) && couldHave(level, set.getKey(), biomes)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean names(Structure structure, ResourceLocation tag) {
        return structure.biomes().unwrapKey().map(TagKey::location).filter(tag::equals).isPresent();
    }

    /** Whether the dimension was opened with this structure set. */
    private static boolean has(ServerLevel level, ResourceKey<StructureSet> set) {
        return level.getChunkSource().getGeneratorState().possibleStructureSets().stream().anyMatch(holder -> holder.is(set));
    }

    /** Whether it would be with one of the set's structures in these biomes. A flat world can list the only sets it has. */
    private static boolean couldHave(ServerLevel level, ResourceKey<StructureSet> set, Set<ResourceLocation> biomes) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        if (generator instanceof FlatLevelSource flat && flat.settings().structureOverrides()
                .filter(only -> only.stream().noneMatch(holder -> holder.is(set))).isPresent()) {
            return false;
        }
        return generator.getBiomeSource().possibleBiomes().stream()
                .anyMatch(biome -> biome.unwrapKey().filter(key -> biomes.contains(Ids.of(key))).isPresent());
    }

    /** Adds the biomes in a tag as it's saved, where the game may still have it as it was. */
    private static void addBiomes(MinecraftServer server, ResourceLocation tag, Set<ResourceLocation> out, Set<ResourceLocation> seen) {
        if (!seen.add(tag)) {
            return;
        }
        if (!PackToolsServer.changed(Kind.BIOMES, tag)) {
            Registry<Biome> registry = server.registryAccess().registryOrThrow(Registries.BIOME);
            Regs.tag(registry, TagKey.create(Registries.BIOME, tag)).ifPresent(biomes -> biomes.stream().map(Holder::unwrapKey)
                    .forEach(key -> key.ifPresent(biome -> out.add(Ids.of(biome)))));
            return;
        }
        LootOverrides.View view = StructureFiles.view(server.getResourceManager(), Kind.BIOMES, tag);
        boolean replaces = addEntries(server, view.current(), out, seen);
        if (!replaces) {
            addEntries(server, view.original(), out, seen);
        }
    }

    /** Adds what one file of a tag lists. Returns whether it leaves out the files under it. */
    private static boolean addEntries(MinecraftServer server, String json, Set<ResourceLocation> out, Set<ResourceLocation> seen) {
        JsonObject file;
        try {
            file = json != null && JsonParser.parseString(json) instanceof JsonObject object ? object : new JsonObject();
        } catch (JsonParseException e) {
            return false;
        }
        for (JsonElement value : file.get("values") instanceof JsonArray values ? values : List.<JsonElement>of()) {
            TagEntry entry = TagEntry.read(value);
            if (entry != null && entry.tag()) {
                addBiomes(server, entry.id(), out, seen);
            } else if (entry != null) {
                out.add(entry.id());
            }
        }
        return file.get("replace") instanceof JsonPrimitive replace && replace.getAsBoolean();
    }
}
