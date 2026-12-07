package com.finndog.justenoughstructures.loot;

import com.finndog.justenoughstructures.Folders;
import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Regs;
import com.google.common.hash.HashCode;
import com.google.common.hash.Hashing;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;

/**
 * What a structure's scan was made from, part by part, each with a hash of it: the structure as
 * the game has it, each template pool and processor list it reaches, as they are once datapacks and
 * other mods have changed them, each template's file, and the version of each mod that owns it. A
 * start works these out again for the structures in the saved scan, and generates again only those
 * where one has changed, so a pack update that changes a few mods doesn't build the whole loot index
 * again. Which mods' versions count is decided in {@link #owners} and {@link #codeMods}.
 *
 * <p>Not thread-safe: one is made for each scan or check, on the index's thread.
 */
public final class ScanParts {
    /** A part that isn't there any more, or can't be read, as its hash. */
    static final String GONE = "-";
    /**
     * A part whose own code fails as it's written out, as its hash. It never counts as changed, so a
     * datapack edit to it isn't noticed, but its mod's new version still is, through its mod part.
     */
    static final String UNREADABLE = "?";

    // Structures whose own code is made to fail as they're written out, as BMC4's Aether large aercloud's does. Test hook.
    private static volatile Set<ResourceLocation> failingForTests = Set.of();

    private final MinecraftServer server;
    private final DynamicOps<JsonElement> ops;
    private final Registry<Structure> structures;
    private final Map<String, String> hashes = new HashMap<>();
    // The mods whose code each part written out names (see codeMods), by part.
    private final Map<String, Set<String>> mods = new HashMap<>();
    // Each data file's hash, by its place, where the caller has already read them all; otherwise empty.
    private final Map<String, HashCode> files;

    public ScanParts(MinecraftServer server) {
        this(server, Map.of());
    }

    /**
     * With {@code files}, the hash of each data file by its place (as text), as {@code LootIndexStore} works them
     * out on every start: templates are looked up there instead of being read a second time.
     */
    public ScanParts(MinecraftServer server, Map<String, HashCode> files) {
        this.server = server;
        this.ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        this.structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        this.files = files;
    }

    /**
     * The scan file of a pack: the same as long as the game, JES and the set of mods are. A mod added
     * or taken out can change any structure, through code that reaches into others', so then every
     * structure is generated again. A mod's new version only changes the structures it owns.
     */
    public static String packKey(String format, String game) {
        StringBuilder text = new StringBuilder(format).append('|').append(game).append('|')
                .append(JustEnoughStructures.modVersions().getOrDefault(JustEnoughStructures.MOD_ID, "")).append('|');
        new TreeSet<>(JustEnoughStructures.modVersions().keySet()).forEach(mod -> text.append(mod).append('|'));
        return Hashing.sha256().hashString(text, StandardCharsets.UTF_8).toString();
    }

    /**
     * The mods whose version a structure's scan depends on: the one its id is from, and the one its
     * type is from, whose code places it. The mods whose code its pools and processors name count too
     * ({@link #codeMods}). This is the rule to change if more mods should count.
     */
    static Set<String> owners(ResourceLocation structure, ResourceLocation type) {
        Set<String> mods = new TreeSet<>();
        mods.add(structure.getNamespace());
        if (type != null) {
            mods.add(type.getNamespace());
        }
        return mods;
    }

    /** The parts of a structure's scan, from the pools and processor lists it reaches and the templates it places. */
    public Map<String, String> of(ResourceLocation structure, Set<ResourceLocation> pools, Set<ResourceLocation> processorLists,
                                  Set<ResourceLocation> templates) {
        Map<String, String> parts = new TreeMap<>();
        parts.put("structure", hashOf(structure, "structure"));
        Structure value = Regs.value(structures, structure);
        ResourceLocation type = value == null ? null : BuiltInRegistries.STRUCTURE_TYPE.getKey(value.type());
        Set<String> owners = new TreeSet<>(owners(structure, type));
        owners.addAll(mods.getOrDefault(structureKey(structure), Set.of()));
        for (ResourceLocation pool : pools) {
            parts.put("pool:" + pool, hashOf(structure, "pool:" + pool));
            owners.addAll(mods.getOrDefault("pool:" + pool, Set.of()));
        }
        for (ResourceLocation list : processorLists) {
            parts.put("processors:" + list, hashOf(structure, "processors:" + list));
            owners.addAll(mods.getOrDefault("processors:" + list, Set.of()));
        }
        for (ResourceLocation template : templates) {
            parts.put("template:" + template, hashOf(structure, "template:" + template));
        }
        for (String mod : owners) {
            parts.put("mod:" + mod, hashOf(structure, "mod:" + mod));
        }
        return parts;
    }

    /** The same parts as {@code saved}, as they are now. */
    public Map<String, String> again(ResourceLocation structure, Map<String, String> saved) {
        Map<String, String> now = new TreeMap<>();
        saved.keySet().forEach(part -> now.put(part, hashOf(structure, part)));
        return now;
    }

    /** Makes these structures' own code fail as they're written out, or none if empty. Test hook. */
    public static void failWritingOut(Set<ResourceLocation> structures) {
        failingForTests = Set.copyOf(structures);
    }

    /** The parts that differ, for the debug log. */
    public static Set<String> changed(Map<String, String> saved, Map<String, String> now) {
        Set<String> out = new TreeSet<>();
        saved.forEach((part, hash) -> {
            if (!Objects.equals(hash, now.get(part))) {
                out.add(part);
            }
        });
        return out;
    }

    private String hashOf(ResourceLocation structure, String part) {
        if (part.equals("structure")) {
            Structure value = Regs.value(structures, structure);
            return value == null ? GONE : encoded(structureKey(structure), part + " of " + structure, () -> {
                if (failingForTests.contains(structure)) {
                    throw new NullPointerException("made to fail for a test, as a structure's own code can");
                }
                return Structure.DIRECT_CODEC.encodeStart(ops, value).result().orElse(null);
            });
        }
        if (part.startsWith("mod:")) {
            return JustEnoughStructures.modVersions().getOrDefault(part.substring(4), GONE);
        }
        return hashes.computeIfAbsent(part, this::shared);
    }

    /** A part several structures can share: a pool, a processor list or a template. */
    private String shared(String part) {
        int colon = part.indexOf(':');
        ResourceLocation id = ResourceLocation.tryParse(part.substring(colon + 1));
        if (id == null) {
            return GONE;
        }
        switch (part.substring(0, colon)) {
            case "pool" -> {
                StructureTemplatePool pool = Regs.value(server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL), id);
                return pool == null ? GONE : encoded(part, part, () -> StructureTemplatePool.DIRECT_CODEC.encodeStart(ops, pool).result().orElse(null));
            }
            case "processors" -> {
                StructureProcessorList list = Regs.value(server.registryAccess().registryOrThrow(Registries.PROCESSOR_LIST), id);
                return list == null ? GONE : encoded(part, part, () -> StructureProcessorType.DIRECT_CODEC.encodeStart(ops, list).result().orElse(null));
            }
            case "template" -> {
                // The file the game loads the template from: the one on top of every mod's and datapack's.
                ResourceLocation place = Ids.of(id.getNamespace(), Folders.STRUCTURES + "/" + id.getPath() + ".nbt");
                HashCode known = files.get(place.toString());
                if (known != null) {
                    return known.toString();
                }
                Optional<Resource> file = server.getResourceManager().getResource(place);
                if (file.isEmpty()) {
                    return GONE;
                }
                try (InputStream in = file.get().open()) {
                    return Hashing.murmur3_128().hashBytes(in.readAllBytes()).toString();
                } catch (IOException | RuntimeException e) {
                    return GONE;
                }
            }
            default -> {
                return GONE;
            }
        }
    }

    private static String structureKey(ResourceLocation structure) {
        return "structure:" + structure;
    }

    /**
     * The hash of what a part's codec writes out, noting the mods whose code it names under {@code key}.
     * Another mod's code can fail while writing it out, as BMC4's Aether large aercloud's does, and then
     * the part is unreadable instead of the whole index failing.
     */
    private String encoded(String key, String what, Supplier<JsonElement> write) {
        try {
            JsonElement json = write.get();
            Set<String> named = new TreeSet<>();
            codeMods(json, named);
            mods.put(key, named);
            return json(json);
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            JesLog.debug("Couldn't write out {} to tell when it changes, so only its mod's version counts for it", what, e);
            return UNREADABLE;
        }
    }

    /**
     * Adds the mods whose code a part written out names: the namespaces of its types, such as a pool
     * element's, a processor's or a rule's predicate's ({@code element_type}, {@code processor_type},
     * {@code predicate_type}, {@code type}). A new version of a library whose pool elements or
     * processors a structure uses can change what it places, as much as its own mod's can. Only loaded
     * mods count; a datapack's namespace has no version.
     */
    static void codeMods(JsonElement json, Set<String> out) {
        if (json == null) {
            return;
        }
        if (json.isJsonArray()) {
            json.getAsJsonArray().forEach(element -> codeMods(element, out));
        } else if (json.isJsonObject()) {
            JsonObject object = json.getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                JsonElement value = entry.getValue();
                if (entry.getKey().endsWith("type") && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                    ResourceLocation type = ResourceLocation.tryParse(value.getAsString());
                    if (type != null && JustEnoughStructures.modVersions().containsKey(type.getNamespace())) {
                        out.add(type.getNamespace());
                    }
                } else {
                    codeMods(value, out);
                }
            }
        }
    }

    private static String json(JsonElement json) {
        return json == null ? GONE : Hashing.murmur3_128().hashString(json.toString(), StandardCharsets.UTF_8).toString();
    }
}
