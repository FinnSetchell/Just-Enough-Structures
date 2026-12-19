package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.server.JesServer;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.function.Function;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.loot.LootDataType;
import net.minecraft.world.level.storage.loot.LootTable;
//? if >=1.21 {
/*import com.mojang.serialization.JsonOps;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.HolderSet;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
*///?}

/**
 * Checks a loot table as the game would load it from a datapack, and narrows a failure down to the
 * pool, entry or child entry at fault, so Pack tools can point at it.
 */
public final class LootTableCheck {
    private LootTableCheck() {
    }

    /** What's wrong with a draft, or null if the game can load it as a loot table. */
    public static Component check(ResourceLocation id, String json) {
        return check(id, json, JesServer.running() == null);
    }

    /**
     * The same. Set {@code beforeWorld} while a world is still loading. From 1.21, reading a table needs
     * registries, and before a world loads only the vanilla ones exist. So the table is then read with
     * lenient vanilla registries: anything else it names, like a mod's enchantment or a datapack's
     * trim, is assumed to exist, as it will once the world has loaded.
     */
    public static Component check(ResourceLocation id, String json, boolean beforeWorld) {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            return JsonFiles.problem(e);
        }
        String problem = problem(id, parsed, beforeWorld);
        return problem == null ? null : located(id, parsed, beforeWorld, problem);
    }

    /** Why the game can't load this as a loot table, or null if it can. */
    private static String problem(ResourceLocation id, JsonElement json, boolean beforeWorld) {
        try {
            return fromJson(id, json, beforeWorld) == null ? "" : null;
        } catch (RuntimeException e) {
            return DatapackOverrides.message(e);
        }
    }

    /**
     * Narrows a load error to the smallest part that still fails on its own: a pool, then an entry,
     * then a child entry. Returns that part's error.
     */
    private static Component located(ResourceLocation id, JsonElement json, boolean beforeWorld, String whole) {
        // If it fails even with no pools, the fault is in the table's other fields, and there's no part to name.
        if (json instanceof JsonObject table && table.get("pools") instanceof JsonArray pools
                && problem(id, with(table, "pools", new JsonArray()), beforeWorld) == null) {
            for (int p = 0; p < pools.size(); p++) {
                String inPool = problem(id, with(table, "pools", only(pools.get(p))), beforeWorld);
                if (inPool == null) {
                    continue;
                }
                // If the pool fails even with no entries, the fault is in its other fields.
                if (pools.get(p) instanceof JsonObject pool && pool.get("entries") instanceof JsonArray entries
                        && problem(id, with(table, "pools", only(with(pool, "entries", new JsonArray()))), beforeWorld) == null) {
                    for (int e = 0; e < entries.size(); e++) {
                        Function<JsonElement, String> alone = entry -> problem(id, with(table, "pools", only(with(pool, "entries", only(entry)))), beforeWorld);
                        String inEntry = alone.apply(entries.get(e));
                        if (inEntry != null) {
                            StringBuilder child = new StringBuilder();
                            String reason = deepest(entries.get(e), alone, child, inEntry);
                            return Component.translatable("screen.justenoughstructures.override.invalid_entry" + (child.length() == 0 ? "" : "_inside"),
                                    e + 1, p + 1, reason, child.toString());
                        }
                    }
                }
                return Component.translatable("screen.justenoughstructures.override.invalid_pool", p + 1, inPool);
            }
        }
        return Component.translatable("screen.justenoughstructures.override.invalid_table", whole);
    }

    /**
     * Follows an entry's error down into its children while a single child still reproduces it.
     * {@code alone} returns the table's error with a given entry in place. Appends the path to
     * {@code child} and returns the deepest error.
     */
    private static String deepest(JsonElement entry, Function<JsonElement, String> alone, StringBuilder child, String reason) {
        if (!(entry instanceof JsonObject holder) || !(holder.get("children") instanceof JsonArray children)
                || alone.apply(with(holder, "children", new JsonArray())) != null) {
            return reason;
        }
        for (int c = 0; c < children.size(); c++) {
            Function<JsonElement, String> inside = one -> alone.apply(with(holder, "children", only(one)));
            String inChild = inside.apply(children.get(c));
            if (inChild != null) {
                child.append(child.length() == 0 ? "" : ".").append("children.").append(c);
                return deepest(children.get(c), inside, child, inChild);
            }
        }
        return reason;
    }

    /** A copy of an object with one of its values swapped. What's in it is shared, not copied. */
    private static JsonObject with(JsonObject object, String key, JsonElement value) {
        JsonObject copy = new JsonObject();
        object.entrySet().forEach(e -> copy.add(e.getKey(), e.getKey().equals(key) ? value : e.getValue()));
        return copy;
    }

    private static JsonArray only(JsonElement element) {
        JsonArray array = new JsonArray();
        array.add(element);
        return array;
    }

    /**
     * The part of a table a problem from {@link #check} is about: a pool, counted from 0, an entry in
     * it or -1 for the pool itself, and for an entry inside another the path down to it from that
     * entry, like "children.1". The problem's text is what the player reads; this is for highlighting
     * the part in the editor.
     */
    public record Fault(int pool, int entry, String child) {
        /** The part a problem names, or null if it names none. */
        public static Fault of(Component problem) {
            if (problem == null || !(problem.getContents() instanceof TranslatableContents said)) {
                return null;
            }
            String key = said.getKey();
            Object[] args = said.getArgs();
            try {
                if (key.endsWith("override.invalid_pool") && args.length >= 1) {
                    return new Fault(number(args[0]) - 1, -1, "");
                }
                if ((key.endsWith("override.invalid_entry") || key.endsWith("override.invalid_entry_inside")) && args.length >= 2) {
                    return new Fault(number(args[1]) - 1, number(args[0]) - 1, args.length >= 4 ? said(args[3]) : "");
                }
            } catch (NumberFormatException e) {
                // Not a JES problem message after all.
            }
            return null;
        }

        // An arg is the number as given, or a text component once the message has been sent to a player.
        private static int number(Object arg) {
            return Integer.parseInt(said(arg).trim());
        }

        private static String said(Object arg) {
            return arg instanceof Component component ? component.getString() : String.valueOf(arg);
        }
    }

    /** A draft as a loot table, or null if it isn't one. For rolling it before it's saved. */
    public static LootTable parse(String json) {
        try {
            return fromJson(JustEnoughStructures.id("draft"), JsonParser.parseString(json), JesServer.running() == null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    //? if >=1.21.11 {
    /*private static HolderLookup.Provider lenient;

    // Vanilla registries that accept any missing entry or tag. See check(id, json, beforeWorld).
    private static synchronized HolderLookup.Provider lenientRegistries() {
        if (lenient == null) {
            HolderLookup.Provider vanilla = VanillaRegistries.createLookup();
            lenient = HolderLookup.Provider.create(vanilla.listRegistryKeys().<HolderLookup.RegistryLookup<?>>map(key -> lenient(vanilla.lookup(key).orElseThrow())));
        }
        return lenient;
    }
    *///?} else if >=1.21 {
    /*private static HolderLookup.Provider lenient;

    // Vanilla registries that accept any missing entry or tag. See check(id, json, beforeWorld).
    private static synchronized HolderLookup.Provider lenientRegistries() {
        if (lenient == null) {
            HolderLookup.Provider vanilla = VanillaRegistries.createLookup();
            lenient = HolderLookup.Provider.create(vanilla.listRegistries().<HolderLookup.RegistryLookup<?>>map(key -> lenient(vanilla.lookup(key).orElseThrow())));
        }
        return lenient;
    }
    *///?}

    //? if >=1.21 {
    /*private static <T> HolderLookup.RegistryLookup<T> lenient(HolderLookup.RegistryLookup<T> registry) {
        return new Lenient<>(registry, new HolderOwner<>() {
        });
    }

    // Registry view that returns a stand-alone holder for a missing entry, and an empty set for a missing tag.
    private record Lenient<T>(HolderLookup.RegistryLookup<T> parent, HolderOwner<T> owner) implements HolderLookup.RegistryLookup.Delegate<T> {
        @Override
        public Optional<Holder.Reference<T>> get(ResourceKey<T> key) {
            return Optional.of(parent.get(key).orElseGet(() -> Holder.Reference.createStandAlone(owner, key)));
        }

        @Override
        public Optional<HolderSet.Named<T>> get(TagKey<T> tag) {
            return Optional.of(parent.get(tag).orElseGet(() -> HolderSet.emptyNamed(owner, tag)));
        }
    }
    *///?}

    //? if >=26.3 {
    /*// From 26.3 a table refers to other tables, predicates and item modifiers as registry entries, not
    // plain ids, so reading a table needs those registries too: the server's once a world has loaded.
    // A missing one is assumed to exist, since it may be a table saved here that the next reload loads.
    private static HolderLookup.Provider withLoot(HolderLookup.Provider registries, MinecraftServer server) {
        HolderLookup.Provider loaded = server == null ? null : server.reloadableRegistries().lookup();
        java.util.List<HolderLookup.RegistryLookup<?>> all = new java.util.ArrayList<>();
        registries.listRegistries().filter(registry -> !LOOT_REGISTRIES.contains(registry.key())).forEach(all::add);
        all.add(loot(loaded, net.minecraft.core.registries.Registries.LOOT_TABLE));
        all.add(loot(loaded, net.minecraft.core.registries.Registries.ITEM_MODIFIER));
        all.add(loot(loaded, net.minecraft.core.registries.Registries.PREDICATE));
        return HolderLookup.Provider.create(all.stream());
    }

    private static final java.util.Set<ResourceKey<?>> LOOT_REGISTRIES = java.util.Set.of(net.minecraft.core.registries.Registries.LOOT_TABLE,
            net.minecraft.core.registries.Registries.ITEM_MODIFIER, net.minecraft.core.registries.Registries.PREDICATE);

    private static <T> HolderLookup.RegistryLookup<T> loot(HolderLookup.Provider loaded, ResourceKey<net.minecraft.core.Registry<T>> key) {
        HolderLookup.RegistryLookup<T> there = loaded == null ? null : loaded.<T>lookup(key).orElse(null);
        return lenient(there != null ? there : new Empty<T>(key));
    }

    // An empty registry, standing in for the server's before a world has loaded.
    private record Empty<T>(ResourceKey<? extends net.minecraft.core.Registry<? extends T>> key) implements HolderLookup.RegistryLookup<T> {
        @Override
        public com.mojang.serialization.Lifecycle registryLifecycle() {
            return com.mojang.serialization.Lifecycle.stable();
        }

        @Override
        public Optional<Holder.Reference<T>> get(ResourceKey<T> id) {
            return Optional.empty();
        }

        @Override
        public Optional<HolderSet.Named<T>> get(TagKey<T> tag) {
            return Optional.empty();
        }

        @Override
        public Stream<Holder.Reference<T>> listElements() {
            return Stream.empty();
        }

        @Override
        public Stream<HolderSet.Named<T>> listTags() {
            return Stream.empty();
        }
    }
    *///?} else if >=1.21 {
    /*private static HolderLookup.Provider withLoot(HolderLookup.Provider registries, MinecraftServer server) {
        return registries;
    }
    *///?}

    /** Reads a loot table the way the game reads one from a datapack. */
    private static LootTable fromJson(ResourceLocation id, JsonElement json, boolean beforeWorld) {
        //? if >=1.21 {
        /*// Use the server's registries, or the lenient vanilla ones before a world loads.
        MinecraftServer server = JesServer.running();
        HolderLookup.Provider registries = beforeWorld || server == null ? lenientRegistries() : server.registryAccess();
        HolderLookup.Provider all = withLoot(registries, beforeWorld ? null : server);
        return named(LootTable.DIRECT_CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, all), json).getOrThrow(JsonParseException::new), id);
        *///?} else if forge {
        /*// Forge names each pool as a table is read, which only works inside its own loading.
        return net.minecraftforge.common.ForgeHooks.loadLootTable(LootDataType.TABLE.parser(), id, json, true);
        *///?} else {
        return LootDataType.TABLE.parser().fromJson(json, LootTable.class);
        //?}
    }

    //? if neoforge {
    /*// NeoForge looks a table's id up as it rolls it, for its loot modifiers, and from 26.3 fails without one.
    private static LootTable named(LootTable table, ResourceLocation id) {
        table.setLootTableId(id);
        return table;
    }
    *///?} else if >=1.21 {
    /*private static LootTable named(LootTable table, ResourceLocation id) {
        return table;
    }
    *///?}
}
