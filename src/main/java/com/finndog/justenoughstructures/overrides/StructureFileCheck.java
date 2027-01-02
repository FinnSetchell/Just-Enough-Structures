package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.StructureFileList;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagFile;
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
    /** The most of the game's own words that are told. Some hold the whole file, more than fits in a message to the player. */
    private static final int MOST_WORDS = 300;
    /** The game's words for a setting that isn't there. */
    private static final Pattern NO_KEY = Pattern.compile("^No key \"?([\\w:]+)\"? in .*", Pattern.DOTALL);
    private static final String BIOME_FOLDER = "worldgen/biome";
    /** Whether a world with a structure whose tag of biomes nothing has doesn't open. Before, the structure just isn't found. */
    //? if >=1.21.11 {
    /*private static final boolean TAGS_NEEDED = true;
    *///?} else {
    private static final boolean TAGS_NEEDED = false;
    //?}

    private StructureFileCheck() {
    }

    /** What's wrong with an edit, or null if the game can load it. With a world open, everything it names has to be there too. */
    public static Component check(Kind kind, ResourceLocation id, String json) {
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
            return cantLoad(kind, parsed, server, "not an object");
        }
        if (kind == Kind.BIOMES) {
            return biomes(id, parsed.getAsJsonObject(), server);
        }
        Names names = new Names(server == null ? null : server.registryAccess());
        try {
            Optional<String> problem = problem(codec(kind), names.ops(), parsed);
            if (problem.isPresent()) {
                return cantLoad(kind, parsed, server, problem.get());
            }
        } catch (RuntimeException | LinkageError e) {
            if (server != null) {
                return cantLoad(kind, parsed, server, e instanceof RuntimeException thrown ? DatapackOverrides.message(thrown) : e.toString());
            }
            // Some mods' codecs look inside what they name, which isn't loaded yet. It loaded when it was saved.
            JesLog.debug("Couldn't check the {} {} before the world loads", kind.folder(), id, e);
        }
        if (names.missing.isEmpty()) {
            return null;
        }
        // The game does without what the mod's own file names in vain, like a tag for another mod's biomes.
        names.missing.removeAll(missingBefore(kind, id, server));
        return names.missing.isEmpty() ? null : missing(kind, parsed, server, names.missing.iterator().next());
    }

    /** What's wrong without the words around it, for a sentence that has those too. */
    public static Object reason(Component problem) {
        return Outcome.says(problem, "files.invalid") && problem.getContents() instanceof TranslatableContents words && words.getArgs().length == 1
                ? words.getArgs()[0] : problem;
    }

    /**
     * What's wrong with an edit about to be saved that the game would load all the same, or null. What the
     * mods' own file gets wrong can stay. Not for an edit that's saved already, as the game uses that one.
     */
    static Component wrong(ResourceManager resources, Kind kind, ResourceLocation id, String json) {
        MinecraftServer server = JesServer.running();
        List<FileChecks.Found> wrong = server == null ? List.of() : FileChecks.of(server, kind, json).stream().filter(FileChecks.Found::silent).toList();
        if (wrong.isEmpty()) {
            return null;
        }
        List<FileChecks.Found> before = FileChecks.of(server, kind, originalOf(resources, kind, id));
        return wrong.stream().filter(found -> before.stream().noneMatch(found::same)).findFirst().map(found -> found.said("")).orElse(null);
    }

    /** The file as the mods have it. For a structure's own copy that's the one it was copied from. */
    private static String originalOf(ResourceManager resources, Kind kind, ResourceLocation id) {
        String original = StructureFiles.original(resources, kind, id);
        int own = id.getPath().indexOf(StructureFileList.OWN_COPY);
        return original != null || own < 0 ? original
                : StructureFiles.original(resources, kind, Ids.of(id.getNamespace(), id.getPath().substring(own + StructureFileList.OWN_COPY.length())));
    }

    /** What the file as the mods have it names that isn't there. */
    private static Set<String> missingBefore(Kind kind, ResourceLocation id, MinecraftServer server) {
        String original = originalOf(server.getResourceManager(), kind, id);
        Names names = new Names(server.registryAccess());
        try {
            if (original != null) {
                problem(codec(kind), names.ops(), JsonParser.parseString(original));
            }
        } catch (RuntimeException | LinkageError e) {
            JesLog.debug("Couldn't read what the {} {} names", kind.folder(), id, e);
        }
        return names.missing;
    }

    /**
     * The files an edit needs, by where they are in a datapack: those of everything it names that's kept
     * in one. Without them the game doesn't open the world.
     */
    static Set<ResourceLocation> needs(Kind kind, String json) {
        return files(kind, json, TAGS_NEEDED);
    }

    /** Every file an edit names, by where they are in a datapack, those a world opens without too. */
    static Set<ResourceLocation> names(Kind kind, String json) {
        Set<ResourceLocation> out = files(kind, json, true);
        if (kind == Kind.STRUCTURE && !out.isEmpty()) {
            PoolAliases.direct(JsonParser.parseString(json).getAsJsonObject()).values().forEach(pool -> out.add(file(Kind.POOL.folder(), pool)));
        }
        return out;
    }

    private static Set<ResourceLocation> files(Kind kind, String json, boolean tags) {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            return Set.of();
        }
        Names names = new Names(null, tags);
        if (kind == Kind.BIOMES) {
            if (parsed instanceof JsonObject tag && tag.get("values") instanceof JsonArray values) {
                for (JsonElement value : values) {
                    TagEntry entry = TagEntry.read(value);
                    if (entry != null && entry.required()) {
                        names.needed.add(file(entry.tag() ? Kind.BIOMES.folder() : BIOME_FOLDER, entry.id()));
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

    /** Whether the game can read a file's shape, whatever it names. */
    static boolean reads(Kind kind, JsonElement json) {
        try {
            return problem(codec(kind), new Names(null).ops(), json).isEmpty();
        } catch (RuntimeException | LinkageError e) {
            JesLog.debug("Couldn't read a file in {}", kind.folder(), e);
            return false;
        }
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
            return cantLoad(Kind.BIOMES, tag, server, "No key values in the tag");
        }
        for (JsonElement value : values) {
            TagEntry entry = TagEntry.read(value);
            if (entry == null) {
                return cantLoad(Kind.BIOMES, tag, server, value.toString());
            }
            if (entry.tag() && entry.id().equals(id)) {
                return FileChecks.placed("tag_in_itself", entry.name(), FileChecks.find(tag, entry.name(), ""), "");
            }
            if (server != null && entry.required()) {
                Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
                boolean there = entry.tag() ? Regs.tag(biomes, TagKey.create(Registries.BIOME, entry.id())).isPresent() || StructureFiles.has(Kind.BIOMES, entry.id())
                        : biomes.containsKey(entry.id());
                if (!there) {
                    return missing(Kind.BIOMES, tag, server, entry.name());
                }
            }
        }
        // The rest of it, like whether it replaces the files under it: the game drops a tag with a file it can't read.
        return problem(TagFile.CODEC, JsonOps.INSTANCE, tag).map(why -> cantLoad(Kind.BIOMES, tag, server, why)).orElse(null);
    }

    /** What keeps the game from loading a file: in plain words where they can be told, or else in the game's, {@code why}. */
    private static Component cantLoad(Kind kind, JsonElement file, MinecraftServer server, String why) {
        String game = why.length() > MOST_WORDS ? why.substring(0, MOST_WORDS) + "..." : why;
        Matcher noKey = NO_KEY.matcher(why);
        return plain(kind, file, server, game)
                .orElseGet(() -> noKey.matches() ? Component.translatable("screen.justenoughstructures.files.field_missing", noKey.group(1))
                        : Component.translatable("screen.justenoughstructures.files.invalid", game));
    }

    /**
     * A name of something that isn't there, or what's wrong with the names first: the game takes an empty one for a name too.
     * Open to the game tests, which have no mod's type of structure to save.
     */
    public static Component missing(Kind kind, JsonElement file, MinecraftServer server, String what) {
        return plain(kind, file, server, "").orElseGet(() -> FileChecks.placed("missing", what, FileChecks.find(file, what, ""), ""));
    }

    private static Optional<Component> plain(Kind kind, JsonElement file, MinecraftServer server, String game) {
        return FileChecks.of(server, kind, file).stream().filter(found -> !found.silent()).findFirst().map(found -> found.said(game));
    }

    /**
     * Stands in for the registries while a file is read: every id it names is taken as there, as one
     * saved since the world opened isn't in the game's own yet, and those that are in neither are noted.
     */
    private static final class Names {
        private final RegistryAccess loaded;
        private final boolean tags;
        final Set<String> missing = new LinkedHashSet<>();
        /** The files of what's named, whether or not they're there. */
        final Set<ResourceLocation> needed = new LinkedHashSet<>();

        Names(RegistryAccess loaded) {
            this(loaded, TAGS_NEEDED);
        }

        /** {@code tags} counts the biome tags among what's needed. */
        Names(RegistryAccess loaded, boolean tags) {
            this.loaded = loaded;
            this.tags = tags;
        }

        DynamicOps<JsonElement> ops() {
            //? if >=26.4 {
            /*return RegistryOps.create(JsonOps.INSTANCE, new HolderGetter.Provider() {
                @Override
                public <T> Optional<? extends HolderGetter<T>> lookup(ResourceKey<? extends Registry<? extends T>> registry) {
                    return Optional.of(new Getter<T>(registry));
                }
            });
            *///?} else if >=26.3 && neoforge {
            /*return RegistryOps.create(JsonOps.INSTANCE, new RegistryOps.RegistryInfoLookup() {
                @Override
                public <T> Optional<HolderGetter<T>> lookup(ResourceKey<? extends Registry<? extends T>> registry) {
                    return Optional.of(new Getter<T>(registry));
                }

                // Where NeoForge looks for all there is, for a set of every biome.
                @Override
                public <T> Optional<HolderLookup<T>> fullLookup(ResourceKey<? extends Registry<? extends T>> registry) {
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
                    // As its owner too, which is where Forge and NeoForge look for all there is, for a set of every biome.
                    return Optional.of(new RegistryOps.RegistryInfo<>(getter, getter, Lifecycle.stable()));
                }
            });
            //?}
        }

        /** A registry with everything in it, as far as a file being read can tell. Listing it gives what the game has. */
        private final class Getter<T> implements HolderLookup.RegistryLookup<T> {
            private final ResourceKey<? extends Registry<? extends T>> registry;
            private final Kind kind;
            /** The folder what's named is kept in, or null if it isn't kept in a datapack or a world opens without it. */
            private final String folder;
            /** The game's own, or null before a world has loaded, or for a registry that isn't kept with the world's. */
            private final HolderLookup.RegistryLookup<T> game;

            Getter(ResourceKey<? extends Registry<? extends T>> registry) {
                this.registry = registry;
                this.kind = kindOf(registry);
                this.folder = kind != null ? kind.folder() : registry.equals(Registries.PLACED_FEATURE) ? "worldgen/placed_feature"
                        : registry.equals(Registries.BIOME) ? BIOME_FOLDER : null;
                this.game = loaded == null ? null : loaded.<T>lookup(registry).orElse(null);
            }

            @Override
            public ResourceKey<? extends Registry<? extends T>> key() {
                return registry;
            }

            @Override
            public Lifecycle registryLifecycle() {
                return Lifecycle.stable();
            }

            @Override
            public Stream<Holder.Reference<T>> listElements() {
                return game == null ? Stream.empty() : game.listElements();
            }

            @Override
            public Stream<HolderSet.Named<T>> listTags() {
                return game == null ? Stream.empty() : game.listTags();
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
                return Optional.of(there.orElseGet(() -> Holder.Reference.createStandAlone(this, key)));
            }

            @Override
            public Optional<HolderSet.Named<T>> get(TagKey<T> tag) {
                if (tags && isBiomes(tag)) {
                    needed.add(file(Kind.BIOMES.folder(), tag.location()));
                }
                Optional<HolderSet.Named<T>> there = game == null || isBiomes(tag) && StructureFiles.goneOnceReopened(Kind.BIOMES, tag.location())
                        ? Optional.empty() : game.get(tag);
                if (there.isEmpty() && game != null && !(isBiomes(tag) && StructureFiles.has(Kind.BIOMES, tag.location()))) {
                    missing.add("#" + tag.location());
                }
                return Optional.of(there.orElseGet(() -> HolderSet.emptyNamed(this, tag)));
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
