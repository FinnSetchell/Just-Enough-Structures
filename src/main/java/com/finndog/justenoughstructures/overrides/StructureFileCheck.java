package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.server.JesServer;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;

/**
 * Checks a structure's file as the game would load it. It matters more than for loot: one structure,
 * set, pool or processor list the game can't load, or one that names something that isn't there, keeps
 * every world from opening.
 */
public final class StructureFileCheck {
    private StructureFileCheck() {
    }

    /** What's wrong with an edit, or null if the game can load it. With a world open, everything it names has to be there too. */
    static Component check(Kind kind, ResourceLocation id, String json) {
        return check(kind, id, json, JesServer.running());
    }

    /**
     * The same for a file about to be loaded with a world, when there are no registries yet to look
     * things up in, so only its shape and the types it names are checked.
     */
    static Component checkBeforeWorld(Kind kind, ResourceLocation id, String json) {
        return check(kind, id, json, null);
    }

    private static Component check(Kind kind, ResourceLocation id, String json, MinecraftServer server) {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            return JsonFiles.problem(e);
        }
        // A processor list can be written as just the list.
        if (!(parsed instanceof JsonObject || parsed instanceof JsonArray && kind == Kind.PROCESSORS)) {
            return cantLoad("not an object");
        }
        if (kind == Kind.BIOMES) {
            return biomes(id, parsed.getAsJsonObject(), server);
        }
        Names names = new Names(server == null ? null : server.registryAccess());
        try {
            Optional<String> problem = problem(codec(kind), names.ops(), parsed);
            if (problem.isPresent()) {
                return cantLoad(problem.get());
            }
        } catch (RuntimeException | LinkageError e) {
            if (server != null) {
                return cantLoad(e instanceof RuntimeException thrown ? DatapackOverrides.message(thrown) : e.toString());
            }
            // Some mods' codecs look inside what they name, which isn't loaded yet. It loaded when it was saved.
            JesLog.debug("Couldn't check the {} {} before the world loads", kind.folder(), id, e);
        }
        return names.missing.isEmpty() ? null : missing(names.missing.iterator().next());
    }

    /**
     * The files an edit needs, by where they are in a datapack: those of everything it names that's kept
     * in one. Without them the game doesn't open the world.
     */
    static Set<ResourceLocation> needs(Kind kind, String json) {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            return Set.of();
        }
        Names names = new Names(null);
        if (kind == Kind.BIOMES) {
            if (parsed instanceof JsonObject tag && tag.get("values") instanceof JsonArray values) {
                for (JsonElement value : values) {
                    boolean required = value.isJsonPrimitive() || value instanceof JsonObject object && !(object.get("required") instanceof JsonElement set
                            && set.isJsonPrimitive() && !set.getAsBoolean());
                    String entry = required ? StructureFiles.tagEntry(value) : "";
                    boolean ofTag = entry.startsWith("#");
                    ResourceLocation biome = ResourceLocation.tryParse(ofTag ? entry.substring(1) : entry);
                    if (required && biome != null) {
                        names.needed.add(file(ofTag ? Kind.BIOMES.folder() : "worldgen/biome", biome));
                    }
                }
            }
            return names.needed;
        }
        try {
            problem(codec(kind), names.ops(), parsed);
        } catch (RuntimeException | LinkageError e) {
            // Some mods' codecs look inside what they name, which isn't loaded: what was read up to there counts.
            JesLog.debug("Couldn't read all that a file in {} names", kind.folder(), e);
        }
        return names.needed;
    }

    static ResourceLocation file(String folder, ResourceLocation id) {
        return Ids.of(id.getNamespace(), folder + "/" + id.getPath() + ".json");
    }

    private static Codec<?> codec(Kind kind) {
        return switch (kind) {
            case STRUCTURE -> Structure.DIRECT_CODEC;
            case SET -> StructureSet.DIRECT_CODEC;
            case POOL -> StructureTemplatePool.DIRECT_CODEC;
            case PROCESSORS -> StructureProcessorType.DIRECT_CODEC;
            case BIOMES -> throw new IllegalArgumentException("a tag has no codec of its own");
        };
    }

    private static <T> Optional<String> problem(Codec<T> codec, DynamicOps<JsonElement> ops, JsonElement json) {
        DataResult<T> result = codec.parse(ops, json);
        return result.error().map(error -> error.message());
    }

    /** A tag naming a biome that isn't there, unless it says it's not required, is left out whole by the game. */
    private static Component biomes(ResourceLocation id, JsonObject tag, MinecraftServer server) {
        if (!(tag.get("values") instanceof JsonArray values)) {
            return cantLoad("no \"values\" list");
        }
        for (JsonElement value : values) {
            boolean named = value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                    || value instanceof JsonObject object && object.get("id") instanceof JsonElement inside && inside.isJsonPrimitive();
            String entry = named ? StructureFiles.tagEntry(value) : null;
            boolean ofTag = entry != null && entry.startsWith("#");
            ResourceLocation biome = entry == null ? null : ResourceLocation.tryParse(ofTag ? entry.substring(1) : entry);
            if (biome == null) {
                return cantLoad(value.toString());
            }
            if (ofTag && biome.equals(id)) {
                return Component.translatable("screen.justenoughstructures.files.tag_in_itself", entry);
            }
            boolean required = !(value instanceof JsonObject object && object.get("required") instanceof JsonElement set
                    && set.isJsonPrimitive() && !set.getAsBoolean());
            if (server != null && required) {
                Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
                boolean there = ofTag ? Regs.tag(biomes, TagKey.create(Registries.BIOME, biome)).isPresent() || StructureFiles.has(Kind.BIOMES, biome)
                        : biomes.containsKey(biome);
                if (!there) {
                    return missing(entry);
                }
            }
        }
        return null;
    }

    private static Component cantLoad(String why) {
        return Component.translatable("screen.justenoughstructures.files.invalid", why);
    }

    private static Component missing(String what) {
        return Component.translatable("screen.justenoughstructures.files.missing", what);
    }

    /**
     * Stands in for the registries while a file is read: every id it names is taken as there, as one
     * saved since the world opened isn't in the game's own yet, and those that are in neither are noted.
     */
    private static final class Names {
        private final RegistryAccess loaded;
        final Set<String> missing = new LinkedHashSet<>();
        /** The files of what's named, whether or not they're there. */
        final Set<ResourceLocation> needed = new LinkedHashSet<>();

        Names(RegistryAccess loaded) {
            this.loaded = loaded;
        }

        DynamicOps<JsonElement> ops() {
            //? if >=26.4 {
            /*return RegistryOps.create(JsonOps.INSTANCE, new HolderGetter.Provider() {
                @Override
                public <T> Optional<? extends HolderGetter<T>> lookup(ResourceKey<? extends Registry<? extends T>> registry) {
                    return Optional.of(new Getter<T>(registry));
                }
            });
            *///?} else if >=26.3 {
            /*return RegistryOps.create(JsonOps.INSTANCE, new RegistryOps.RegistryInfoLookup() {
                @Override
                public <T> Optional<HolderGetter<T>> lookup(ResourceKey<? extends Registry<? extends T>> registry) {
                    return Optional.of(new Getter<T>(registry));
                }
            });
            *///?} else {
            return RegistryOps.create(JsonOps.INSTANCE, new RegistryOps.RegistryInfoLookup() {
                @Override
                public <T> Optional<RegistryOps.RegistryInfo<T>> lookup(ResourceKey<? extends Registry<? extends T>> registry) {
                    Getter<T> getter = new Getter<>(registry);
                    return Optional.of(new RegistryOps.RegistryInfo<>(getter.owner, getter, com.mojang.serialization.Lifecycle.stable()));
                }
            });
            //?}
        }

        private final class Getter<T> implements HolderGetter<T> {
            private final HolderOwner<T> owner = new HolderOwner<>() {
            };
            private final Kind kind;
            /** The folder what's named is kept in, or null if it isn't kept in a datapack or a world opens without it. */
            private final String folder;
            /** The game's own, or null before a world has loaded, or for a registry that isn't kept with the world's. */
            private final HolderLookup.RegistryLookup<T> game;

            Getter(ResourceKey<? extends Registry<? extends T>> registry) {
                this.kind = kindOf(registry);
                this.folder = kind != null ? kind.folder() : registry.equals(Registries.PLACED_FEATURE) ? "worldgen/placed_feature"
                        : registry.equals(Registries.BIOME) ? "worldgen/biome" : null;
                this.game = loaded == null ? null : loaded.<T>lookup(registry).orElse(null);
            }

            @Override
            public Optional<Holder.Reference<T>> get(ResourceKey<T> key) {
                if (folder != null) {
                    needed.add(file(folder, Ids.of(key)));
                }
                Optional<Holder.Reference<T>> there = game == null || kind != null && StructureFiles.goneOnceReopened(kind, Ids.of(key))
                        ? Optional.empty() : game.get(key);
                if (there.isEmpty() && game != null && (kind == null || !StructureFiles.has(kind, Ids.of(key)))) {
                    missing.add(Ids.of(key).toString());
                }
                return Optional.of(there.orElseGet(() -> Holder.Reference.createStandAlone(owner, key)));
            }

            @Override
            public Optional<HolderSet.Named<T>> get(TagKey<T> tag) {
                if (isBiomes(tag)) {
                    needed.add(file(Kind.BIOMES.folder(), tag.location()));
                }
                Optional<HolderSet.Named<T>> there = game == null || isBiomes(tag) && StructureFiles.goneOnceReopened(Kind.BIOMES, tag.location())
                        ? Optional.empty() : game.get(tag);
                if (there.isEmpty() && game != null && !(isBiomes(tag) && StructureFiles.has(Kind.BIOMES, tag.location()))) {
                    missing.add("#" + tag.location());
                }
                return Optional.of(there.orElseGet(() -> HolderSet.emptyNamed(owner, tag)));
            }
        }

        private static boolean isBiomes(TagKey<?> tag) {
            return tag.registry().equals(Registries.BIOME);
        }

        private static Kind kindOf(ResourceKey<?> registry) {
            return registry.equals(Registries.STRUCTURE) ? Kind.STRUCTURE
                    : registry.equals(Registries.STRUCTURE_SET) ? Kind.SET
                    : registry.equals(Registries.TEMPLATE_POOL) ? Kind.POOL
                    : registry.equals(Registries.PROCESSOR_LIST) ? Kind.PROCESSORS : null;
        }
    }
}
