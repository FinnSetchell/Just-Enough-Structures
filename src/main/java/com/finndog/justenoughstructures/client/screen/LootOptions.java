package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.StructureFileList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
//? if >=1.21 {
/*import net.minecraft.client.multiplayer.ClientPacketListener;
*///?}

/**
 * Values the editor's fields can take, listed like misode's generator: registry entries and tags,
 * mods' included; loot tables and structure tags from the server, which only it has; and fixed
 * keyword lists.
 */
final class LootOptions {
    /** A value a field can take: its id and a readable name. */
    record Option(String id, String name) {
    }

    /** A list of options built on first use, with a name lookup by id. */
    static final class Source {
        private final Supplier<List<Option>> make;
        /** Gives an option's picture by its id, or null for options with none. */
        private final Function<String, ItemStack> picture;
        private final Map<String, ItemStack> icons = new HashMap<>();
        private List<Option> list;
        private Map<String, String> names;

        private Source(Supplier<List<Option>> make, Function<String, ItemStack> picture) {
            this.make = make;
            this.picture = picture;
        }

        boolean hasIcons() {
            return picture != null;
        }

        /** The item that stands for {@code id}, like a mob's spawn egg, or an empty one. */
        ItemStack icon(String id) {
            return picture == null ? ItemStack.EMPTY : icons.computeIfAbsent(id, picture);
        }

        List<Option> list() {
            if (list == null) {
                list = make.get();
                names = new HashMap<>();
                list.forEach(o -> names.put(o.id(), o.name()));
            }
            return list;
        }

        /** The readable name for {@code id}, or null if it isn't one of these. */
        String name(String id) {
            list();
            String found = names.get(id);
            // "sharpness" means minecraft:sharpness to the game.
            return found != null || id.contains(":") || id.isEmpty() ? found : names.get((id.startsWith("#") ? "#minecraft:" + id.substring(1) : "minecraft:" + id));
        }

        /** Clears the list so it's rebuilt on next use. */
        void forget() {
            list = null;
            names = null;
        }
    }

    private static final List<Source> ALL = new ArrayList<>();

    private static Source source(Supplier<List<Option>> make) {
        return source(make, null);
    }

    private static Source source(Supplier<List<Option>> make, Function<String, ItemStack> picture) {
        Source source = new Source(make, picture);
        ALL.add(source);
        return source;
    }

    static final Source ITEMS = source(() -> registry(BuiltInRegistries.ITEM, item -> StructureNames.item(item).getString(), "minecraft:air"));
    /** Item tags as tag entries and item predicates write them, without a "#". */
    static final Source ITEM_TAG_IDS = source(() -> tags(BuiltInRegistries.ITEM, ""));
    static final Source BLOCKS = source(() -> blocks("minecraft:air"), LootOptions::blockIcon);
    /** What a processor can look for or put in a block's place, air too. */
    static final Source BLOCKS_AND_AIR = source(() -> blocks(null), LootOptions::blockIcon);
    //? if >=1.21 {
    /*static final Source ENCHANTMENTS = source(() -> fromServer(Registries.ENCHANTMENT, enchantment -> enchantment.description().getString()));
    static final Source POTIONS = source(() -> registry(BuiltInRegistries.POTION,
            potion -> StructureNames.potion(BuiltInRegistries.POTION.wrapAsHolder(potion)).getString(),
            null));
    *///?} else {
    static final Source ENCHANTMENTS = source(() -> registry(BuiltInRegistries.ENCHANTMENT,
            enchantment -> Component.translatable(enchantment.getDescriptionId()).getString(), null));
    static final Source POTIONS = source(() -> registry(BuiltInRegistries.POTION,
            potion -> Component.translatable(potion.getName("item.minecraft.potion.effect.")).getString(), null));
    //?}
    static final Source EFFECTS = source(() -> registry(BuiltInRegistries.MOB_EFFECT, effect -> effect.getDisplayName().getString(), null));
    static final Source ATTRIBUTES = source(() -> registry(BuiltInRegistries.ATTRIBUTE,
            attribute -> Component.translatable(attribute.getDescriptionId()).getString(), null));
    static final Source BLOCK_ENTITY_TYPES = source(() -> registry(BuiltInRegistries.BLOCK_ENTITY_TYPE, null, null));
    //? if >=1.21 {
    /*static final Source BANNER_PATTERNS = source(() -> fromServer(Registries.BANNER_PATTERN, null));
    *///?} else {
    static final Source BANNER_PATTERNS = source(() -> registry(BuiltInRegistries.BANNER_PATTERN, null, null));
    //?}
    /** Instrument tags, which set_instrument wants with their "#". */
    //? if >=1.21.2 {
    /*static final Source INSTRUMENT_TAGS = source(() -> fromServerTags(Registries.INSTRUMENT));
    *///?} else {
    static final Source INSTRUMENT_TAGS = source(() -> tags(BuiltInRegistries.INSTRUMENT, "#"));
    //?}
    static final Source ENTITY_TYPES = source(() -> registry(BuiltInRegistries.ENTITY_TYPE, type -> type.getDescription().getString(), null),
            LootOptions::entityIcon);
    /** An entity predicate's type: an entity, or with a "#", a tag of them. */
    static final Source ENTITY_TYPES_OR_TAGS = source(() -> {
        List<Option> out = new ArrayList<>(ENTITY_TYPES.list());
        out.addAll(tags(BuiltInRegistries.ENTITY_TYPE, "#"));
        return out;
    });
    static final Source BIOMES = source(LootOptions::biomes);
    static final Source BIOMES_OR_TAGS = either(BIOMES, LootOptions::biomeTags);
    static final Source DIMENSIONS = source(LootOptions::dimensions);
    static final Source LOOT_TABLES = source(() -> server(state -> state.tables(), StructureNames::lootTable));
    static final Source STRUCTURES = source(() -> apart(serverNames(PackToolsState.STRUCTURES, id -> StructureNames.structure(Ids.parse(id))),
            id -> StructureNames.mod(id.getNamespace())));
    /** Structure tags, as an explorer map's destination writes them, without a "#". */
    static final Source STRUCTURE_TAGS = source(() -> serverNames(PackToolsState.STRUCTURE_TAGS, null));
    static final Source PREDICATES = source(() -> serverNames(PackToolsState.PREDICATES, null));
    static final Source ITEM_MODIFIERS = source(() -> serverNames(PackToolsState.ITEM_MODIFIERS, null));
    //? if >=1.21 {
    /*// Since 1.20.5 a set of things is one id, a tag with its "#", or a list of ids. The first two share
    // a box, which lists both.
    static final Source ITEMS_OR_TAGS = either(ITEMS, () -> tags(BuiltInRegistries.ITEM, "#"));
    static final Source ENCHANTMENTS_OR_TAGS = either(ENCHANTMENTS, () -> fromServerTags(Registries.ENCHANTMENT));
    static final Source POTIONS_OR_TAGS = either(POTIONS, () -> tags(BuiltInRegistries.POTION, "#"));
    static final Source STRUCTURES_OR_TAGS = either(STRUCTURES,
            () -> STRUCTURE_TAGS.list().stream().map(o -> new Option("#" + o.id(), o.name())).toList());
    *///?}
    //? if >=26.3 {
    /*// 26.3 made a tag entry's tag and a map's destination sets like those. In these the tags come first.
    static final Source TAGS_OR_ITEMS = either(source(() -> tags(BuiltInRegistries.ITEM, "#")), ITEMS::list);
    static final Source TAGS_OR_STRUCTURES = either(
            source(() -> STRUCTURE_TAGS.list().stream().map(o -> new Option("#" + o.id(), o.name())).toList()), STRUCTURES::list);
    *///?}
    /** The world's clocks, which a time check reads from 26.1. Empty before 26.1. */
    static final Source CLOCKS = source(() -> serverNames(PackToolsState.CLOCKS, null));

    // The fixed words some settings take, named by the editor's lang file.
    static final Source ENTITY_TARGETS = words("target", LootTypes.ENTITY_TARGETS.toArray(String[]::new));
    static final Source COPY_SOURCES = words("target", LootTypes.COPY_SOURCES.toArray(String[]::new));
    static final Source NBT_SOURCES = words("target", LootTypes.NBT_SOURCES.toArray(String[]::new));
    static final Source COPY_OPS = words("copy_op", "replace", "append", "merge");
    //? if >=1.21 {
    /*static final Source OPERATIONS = words("operation", "add_value", "add_multiplied_base", "add_multiplied_total");
    static final Source SLOTS = words("slot", "any", "mainhand", "offhand", "hand", "head", "chest", "legs", "feet", "armor", "body");
    static final Source NAME_TARGETS = words("name_target", "custom_name", "item_name");
    static final Source LIST_MODES = words("list_mode", "append", "insert", "replace_all", "replace_section");
    static final Source CONTAINERS = words("container", "minecraft:container", "minecraft:bundle_contents", "minecraft:charged_projectiles");
    *///?} else {
    static final Source OPERATIONS = words("operation", "addition", "multiply_base", "multiply_total");
    static final Source SLOTS = words("slot", "mainhand", "offhand", "head", "chest", "legs", "feet");
    //?}
    static final Source FORMULAS = words("formula", "minecraft:ore_drops", "minecraft:uniform_bonus_count", "minecraft:binomial_with_bonus_count");
    static final Source DYNAMIC = words("dynamic", "minecraft:contents", "minecraft:sherds");
    static final Source DYE_COLORS = source(() -> {
        List<Option> out = new ArrayList<>();
        for (DyeColor colour : DyeColor.values()) {
            out.add(new Option(colour.getName(), Component.translatable("color.minecraft." + colour.getName()).getString()));
        }
        return out;
    });
    //? if >=1.21 {
    /*static final Source MAP_DECORATIONS = source(() -> registry(BuiltInRegistries.MAP_DECORATION_TYPE, null, null));
    *///?} else {
    static final Source MAP_DECORATIONS = source(() -> {
        List<Option> out = new ArrayList<>();
        for (MapDecoration.Type type : MapDecoration.Type.values()) {
            String id = type.name().toLowerCase(Locale.ROOT);
            out.add(new Option(id, StructureNames.pretty(id)));
        }
        return out;
    });
    //?}

    // What the files that make up a structure can name. Their kinds come from the game's registries, so mods' are listed too.
    static final Source SETS = files(StructureFileList.SETS);
    static final Source POOLS = files(StructureFileList.POOLS);
    static final Source PROCESSOR_LISTS = files(StructureFileList.PROCESSORS);
    static final Source FEATURES = files(StructureFileList.FEATURES);
    static final Source PIECES = files(StructureFileList.PIECES);
    static final Source STRUCTURE_TYPES = source(() -> kinds(BuiltInRegistries.STRUCTURE_TYPE, "structure_type"));
    static final Source PLACEMENT_TYPES = source(() -> kinds(BuiltInRegistries.STRUCTURE_PLACEMENT, "placement_type"));
    static final Source ELEMENT_TYPES = source(() -> kinds(BuiltInRegistries.STRUCTURE_POOL_ELEMENT, "piece_type"));
    static final Source PROCESSOR_TYPES = source(() -> kinds(BuiltInRegistries.STRUCTURE_PROCESSOR, "processor_type"));
    //? if >=26.4 {
    /*static final Source RULE_TESTS = source(() -> kinds(BuiltInRegistries.RULE_TEST_TYPE, "rule_test"));
    *///?} else {
    static final Source RULE_TESTS = source(() -> kinds(BuiltInRegistries.RULE_TEST, "rule_test"));
    //?}
    static final Source BLOCK_TAG_IDS = source(() -> tags(BuiltInRegistries.BLOCK, ""));
    static final Source BLOCK_TAGS = source(() -> tags(BuiltInRegistries.BLOCK, "#"));
    static final Source STEPS = words("step", "raw_generation", "lakes", "local_modifications", "underground_structures", "surface_structures",
            "strongholds", "underground_ores", "underground_decoration", "fluid_springs", "vegetal_decoration", "top_layer_modification");
    //? if >=1.21 {
    /*static final Source TERRAIN = words("terrain", "none", "bury", "beard_thin", "beard_box", "encapsulate");
    *///?} else {
    static final Source TERRAIN = words("terrain", "none", "bury", "beard_thin", "beard_box");
    //?}
    static final Source HEIGHTMAPS = words("heightmap", "WORLD_SURFACE_WG", "WORLD_SURFACE", "OCEAN_FLOOR_WG", "OCEAN_FLOOR", "MOTION_BLOCKING",
            "MOTION_BLOCKING_NO_LEAVES");
    static final Source PROJECTIONS = words("projection", "rigid", "terrain_matching");
    static final Source SPREADS = words("spread", "linear", "triangular");
    static final Source REDUCTIONS = words("reduction", "default", "legacy_type_1", "legacy_type_2", "legacy_type_3");
    static final Source SPAWN_BOXES = words("spawn_box", "piece", "full");
    static final Source SPAWN_GROUPS = words("spawn_group", "monster", "creature", "ambient", "axolotls", "underground_water_creature", "water_creature",
            "water_ambient", "misc");

    private static Source files(String key) {
        return source(() -> {
            List<Option> out = new ArrayList<>();
            // By the whole path, as many pools and pieces share the last part of theirs.
            PackToolsRequests.fileNames(key).forEach(id -> out.add(new Option(id.toString(), id.toString())));
            return out;
        });
    }

    private LootOptions() {
    }

    /** Clears every cached list, so tags and server lists are rebuilt after a /reload. */
    static void forget() {
        ALL.forEach(Source::forget);
    }

    /** A block's state properties, like "facing" or "waterlogged", for {@code block}. */
    static Source properties(String block) {
        return new Source(() -> {
            List<Option> out = new ArrayList<>();
            Block found = block(block);
            if (found != null) {
                for (Property<?> property : found.getStateDefinition().getProperties()) {
                    out.add(new Option(property.getName(), property.getName()));
                }
            }
            return out;
        }, null);
    }

    /** The values one of a block's state properties can have. */
    static Source values(String block, String property) {
        return new Source(() -> {
            List<Option> out = new ArrayList<>();
            Block found = block(block);
            Property<?> p = found == null ? null : found.getStateDefinition().getProperty(property);
            if (p != null) {
                for (Object value : p.getPossibleValues()) {
                    String name = valueName(p, value);
                    out.add(new Option(name, name));
                }
            }
            return out;
        }, null);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String valueName(Property property, Object value) {
        return property.getName((Comparable) value);
    }

    private static Block block(String id) {
        ResourceLocation parsed = ResourceLocation.tryParse(id.trim());
        return parsed != null && BuiltInRegistries.BLOCK.containsKey(parsed) ? Regs.value(BuiltInRegistries.BLOCK, parsed) : null;
    }

    private static Source words(String kind, String... ids) {
        return source(() -> {
            List<Option> out = new ArrayList<>();
            for (String id : ids) {
                String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
                out.add(new Option(id, Component.translatableWithFallback("screen.justenoughstructures.editor." + kind + "." + path.toLowerCase(Locale.ROOT),
                        StructureNames.pretty(path)).getString()));
            }
            return out;
        });
    }

    //? if >=1.21 {
    /*// A registry the server sends over with the world, like enchantments since 1.21.
    private static <T> List<Option> fromServer(ResourceKey<Registry<T>> key, Function<T, String> name) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection == null ? new ArrayList<>()
                : connection.registryAccess().registry(key).map(registry -> registry(registry, name, null)).orElseGet(ArrayList::new);
    }

    // Tags of a registry the server sends, each with its "#".
    private static <T> List<Option> fromServerTags(ResourceKey<Registry<T>> key) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection == null ? new ArrayList<>()
                : connection.registryAccess().registry(key).map(registry -> tags(registry, "#")).orElseGet(ArrayList::new);
    }

    *///?}
    private static List<Option> biomeTags() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level == null ? new ArrayList<>() : named(tags(minecraft.level.registryAccess().registryOrThrow(Registries.BIOME), "#"),
                tag -> "#" + tag.name());
    }

    /** One list's options, then another's after them. */
    private static Source either(Source first, Supplier<List<Option>> then) {
        return source(() -> {
            List<Option> out = new ArrayList<>(first.list());
            out.addAll(then.get());
            return out;
        });
    }

    private static <T> List<Option> registry(Registry<T> registry, Function<T, String> name, String leaveOut) {
        List<Option> out = new ArrayList<>();
        for (ResourceLocation id : registry.keySet()) {
            if (id.toString().equals(leaveOut)) {
                continue;
            }
            String shown = null;
            if (name != null) {
                try {
                    shown = name.apply(Regs.value(registry, id));
                } catch (RuntimeException e) {
                    // Some mod entries throw when asked for a name; use the id.
                }
            }
            out.add(new Option(id.toString(), shown == null || shown.isEmpty() ? pretty(id) : shown));
        }
        return sorted(out);
    }

    /** The game's own kinds of something, in plain words where the lang file has them, and mods' by their ids. */
    private static <T> List<Option> kinds(Registry<T> registry, String key) {
        return sorted(named(registry(registry, null, null), option -> option.id().startsWith("minecraft:")
                ? Component.translatableWithFallback("screen.justenoughstructures.editor." + key + "." + option.id().substring("minecraft:".length()), option.name()).getString()
                : option.name()));
    }

    private static List<Option> named(List<Option> options, Function<Option, String> name) {
        return options.stream().map(option -> new Option(option.id(), name.apply(option))).collect(Collectors.toCollection(ArrayList::new));
    }

    private static List<Option> blocks(String leaveOut) {
        return apart(registry(BuiltInRegistries.BLOCK, block -> block.getName().getString(), leaveOut), id -> StructureNames.pretty(id.getPath()));
    }

    /** Adds something from the id to names that more than one option has, like a torch's on a wall and one on the ground. */
    private static List<Option> apart(List<Option> options, Function<ResourceLocation, String> more) {
        Map<String, Integer> times = new HashMap<>();
        options.forEach(option -> times.merge(option.name(), 1, Integer::sum));
        return named(options, option -> {
            String extra = times.get(option.name()) > 1 ? more.apply(Ids.parse(option.id())) : option.name();
            return extra.equals(option.name()) ? option.name() : option.name() + " (" + extra + ")";
        });
    }

    private static ItemStack blockIcon(String id) {
        Block block = block(id);
        return block == null ? ItemStack.EMPTY : new ItemStack(block);
    }

    private static ItemStack entityIcon(String id) {
        ResourceLocation parsed = ResourceLocation.tryParse(id);
        return parsed != null && BuiltInRegistries.ENTITY_TYPE.containsKey(parsed) ? InfoPanel.entityIcon(Regs.value(BuiltInRegistries.ENTITY_TYPE, parsed)) : ItemStack.EMPTY;
    }

    /** A registry's tags, each written with {@code prefix} before it: "#", or nothing where the setting is always a tag. */
    private static <T> List<Option> tags(Registry<T> registry, String prefix) {
        List<Option> out = new ArrayList<>();
        Regs.tagIds(registry).forEach(tag -> out.add(new Option(prefix + tag.location(), pretty(tag.location()))));
        return sorted(out);
    }

    private static List<Option> biomes() {
        Minecraft minecraft = Minecraft.getInstance();
        List<Option> out = new ArrayList<>();
        if (minecraft.level != null) {
            for (ResourceLocation id : minecraft.level.registryAccess().registryOrThrow(Registries.BIOME).keySet()) {
                out.add(new Option(id.toString(), Component.translatableWithFallback("biome." + id.getNamespace() + "." + id.getPath(), pretty(id)).getString()));
            }
        }
        return sorted(out);
    }

    private static List<Option> dimensions() {
        Minecraft minecraft = Minecraft.getInstance();
        List<Option> out = new ArrayList<>();
        if (minecraft.getConnection() != null) {
            for (ResourceKey<Level> level : minecraft.getConnection().levels()) {
                out.add(new Option(Ids.of(level).toString(), pretty(Ids.of(level))));
            }
        }
        return sorted(out);
    }

    /** Options from the last Pack tools state the server sent. Requests it if there's none yet. */
    private static List<Option> server(Function<PackToolsState, List<ResourceLocation>> ids, Function<String, String> name) {
        PackToolsState state = PackToolsRequests.lastTools();
        if (state == null) {
            PackToolsRequests.tools();
            return List.of();
        }
        List<Option> out = new ArrayList<>();
        for (ResourceLocation id : ids.apply(state)) {
            out.add(new Option(id.toString(), name == null ? pretty(id) : name.apply(id.toString())));
        }
        return sorted(out);
    }

    private static List<Option> serverNames(String key, Function<String, String> name) {
        return server(state -> state.names().getOrDefault(key, List.of()), name);
    }

    private static String pretty(ResourceLocation id) {
        String name = StructureNames.pretty(id.getPath().substring(id.getPath().lastIndexOf('/') + 1));
        return id.getNamespace().equals("minecraft") ? name : name + " (" + StructureNames.mod(id.getNamespace()) + ")";
    }

    private static List<Option> sorted(List<Option> options) {
        options.sort(Comparator.comparing((Option o) -> !o.id().startsWith("minecraft:") && !o.id().startsWith("#minecraft:"))
                .thenComparing(o -> o.name().toLowerCase(Locale.ROOT)));
        return options;
    }
}
