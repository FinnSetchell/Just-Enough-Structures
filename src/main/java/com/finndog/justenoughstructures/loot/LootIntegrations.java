package com.finndog.justenoughstructures.loot;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * What Loot Integrations adds to loot tables as they're rolled, read from its own map instead of rolled
 * (read in its jars, 4.7 for 1.20.1 Fabric and Forge and for 1.21.1 NeoForge, 21 November 2026). For
 * each table it adds to, the map names the tables it rolls into it and how many of their stacks it
 * picks: into a structure's chest from a category such as lootintegrations:chests/village, and into a
 * category from vanilla chest tables, each rolled through it in turn. It picks with a random of its own
 * that no seed reaches, so rolls give a different few each time, and only listing what its tables can
 * give names the same items every time. It leaves out the items in its lootintegrations:ignored tag
 * and, while its skipMapItems is on (the default), exploration maps.
 *
 * <p>From 4.9 each of its modifiers keeps the stacks it last rolled from its source table, and within
 * 5 ticks of that roll, after two rolls, hands the same stacks out again in place of a new roll
 * (GlobalLootModifierIntegration.doApply: lastLootCreation, lootCounter and extraItems, the same in
 * its 4.9 jars for every loader and version, read with javap on 18 December 2026; 4.7 has none of
 * them). A real chest is seldom filled within 5 ticks of another, but JES rolls a table thousands of
 * times in a few ticks, which left the chances of what it adds to the two or three rolls made first.
 * So in each JES roll every modifier of its that runs rolls its source afresh, with a random of JES's
 * own in place of its shared one, and after the roll all of that is put back as it was (see
 * beforeApply), so a real chest filled next gets just what it would have without JES's roll.
 */
public final class LootIntegrations {
    private static final String MANAGER = "com.lootintegrations.loot.LootModifierManager";
    private static final String MOD = "com.lootintegrations.LootintegrationsMod";
    private static final ResourceLocation IGNORED = Ids.of("lootintegrations", "ignored");
    /** Where each class of its modifiers keeps its last roll, and where its random is; found once. */
    private static final ClassValue<Cache> CACHES = new ClassValue<>() {
        @Override
        protected Cache computeValue(Class<?> modifier) {
            return findCache(modifier);
        }
    };
    /** What the JES roll going on in this thread changed, to be put back as it ends. */
    private static final ThreadLocal<Saved> SAVED = new ThreadLocal<>();
    /** The random its modifiers pick with in JES's rolls, so those never move its own on. */
    private static final Random OWN_RANDOM = new Random();

    /** A modifier's last roll, the time of it and the rolls since, and its shared random. */
    private record Cache(VarHandle lastLootCreation, VarHandle lootCounter, VarHandle extraItems, VarHandle random) {
        static final Cache NONE = new Cache(null, null, null, null);

        /** What puts the modifier's fields back as they are now. */
        Runnable save(Object modifier) {
            Object last = lastLootCreation.get(modifier);
            Object counter = lootCounter.get(modifier);
            Object items = extraItems.get(modifier);
            return () -> {
                lastLootCreation.set(modifier, last);
                lootCounter.set(modifier, counter);
                extraItems.set(modifier, items);
            };
        }
    }

    /** What a JES roll changed: its random, and each modifier that ran in it, with what puts it back. */
    private record Saved(Cache cache, Object random, Map<Object, Runnable> modifiers) {
    }

    /** A table it rolls into another, and how many of its stacks it picks. */
    public record Source(ResourceLocation table, int picks) {
    }

    /**
     * Its map: each table it adds to, with what it rolls into it. {@code leftOut} is the items it never
     * adds.
     */
    public record Listing(Map<ResourceLocation, List<Source>> map, Set<ResourceLocation> leftOut) {
        public static final Listing NONE = new Listing(Map.of(), Set.of());

        /**
         * Every table it rolls into {@code table}, and into those in turn, each once: it doesn't add to a
         * table again while adding to it. Sources it picks none from add nothing.
         */
        public Set<ResourceLocation> sourcesOf(ResourceLocation table) {
            Set<ResourceLocation> out = new TreeSet<>();
            Deque<ResourceLocation> next = new ArrayDeque<>(List.of(table));
            while (!next.isEmpty()) {
                for (Source source : map.getOrDefault(next.pop(), List.of())) {
                    if (source.picks() > 0 && !source.table().equals(table) && out.add(source.table())) {
                        next.push(source.table());
                    }
                }
            }
            return out;
        }

        /**
         * Adds to {@code into} what each table it rolls into {@code table} gives, which
         * {@code given} says, leaving out what it never adds.
         */
        public void addFrom(ResourceLocation table, Function<ResourceLocation, Set<ResourceLocation>> given, Set<ResourceLocation> into) {
            for (ResourceLocation source : sourcesOf(table)) {
                for (ResourceLocation item : given.apply(source)) {
                    if (!leftOut.contains(item)) {
                        into.add(item);
                    }
                }
            }
        }

        /** Whether everything it does to {@code table} is to add stacks, which listing shows; not to only drop some. */
        public boolean onlyAdds(ResourceLocation table) {
            List<Source> sources = map.get(table);
            return sources != null && !sources.isEmpty() && sources.stream().allMatch(s -> s.picks() > 0);
        }
    }

    private LootIntegrations() {
    }

    /**
     * Reads its map as it is now. Nothing without the mod, or if the map can't be read, in which case
     * what it adds is only found by rolling the tables it adds to. Its map is filled again on /reload,
     * on the server thread, so it's read after that.
     */
    public static Listing read() {
        Class<?> manager;
        try {
            manager = Class.forName(MANAGER, false, LootIntegrations.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return Listing.NONE;
        }
        try {
            Map<?, ?> options = (Map<?, ?>) manager.getField("lootOptionsMap").get(null);
            Map<ResourceLocation, List<Source>> map = new TreeMap<>();
            for (Map.Entry<?, ?> entry : List.copyOf(options.entrySet())) {
                if (!(entry.getKey() instanceof ResourceLocation target) || !(entry.getValue() instanceof List<?> modifiers)) {
                    continue;
                }
                List<Source> sources = new ArrayList<>();
                for (Object modifier : List.copyOf(modifiers)) {
                    Object table = modifier.getClass().getField("lootTableId").get(modifier);
                    Object picks = ((Map<?, ?>) modifier.getClass().getField("integratedTables").get(modifier)).get(target);
                    if (table instanceof ResourceLocation id) {
                        sources.add(new Source(id, picks instanceof Integer n ? n : 0));
                    }
                }
                map.put(target, sources);
            }
            Set<ResourceLocation> leftOut = new TreeSet<>();
            for (Holder<Item> item : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, IGNORED))) {
                item.unwrapKey().ifPresent(key -> leftOut.add(Ids.of(key)));
            }
            if (skipsMaps()) {
                leftOut.add(Ids.parse("filled_map"));
            }
            return new Listing(map, leftOut);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            JesLog.warnOnce("loot-integrations", "Couldn't read what Loot Integrations adds to loot tables, so JES finds it by rolling them, which can miss rare items", e);
            return Listing.NONE;
        }
    }

    /** Its skipMapItems setting: whether exploration maps are left out of what it adds. On, its default, unless it says otherwise. */
    private static boolean skipsMaps() {
        try {
            Object config = Class.forName(MOD, false, LootIntegrations.class.getClassLoader()).getField("config").get(null);
            Object common = config.getClass().getMethod("getCommonConfig").invoke(config);
            return common.getClass().getField("skipMapItems").getBoolean(common);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return true;
        }
    }

    /**
     * Called as one of its modifiers starts adding to a table in a JES roll (LootIntegrationsCacheMixin).
     * The first time in the roll it saves what the modifier keeps and swaps its random for JES's own;
     * then it sets the modifier's count of rolls to 0, so it rolls its source again. If its fields
     * aren't there, as in 4.7, which keeps nothing between rolls, this does nothing.
     */
    public static void beforeApply(Object modifier) {
        Cache cache = CACHES.get(modifier.getClass());
        if (cache == Cache.NONE) {
            return;
        }
        Saved saved = SAVED.get();
        if (saved == null) {
            saved = new Saved(cache, cache.random().get(), new IdentityHashMap<>());
            SAVED.set(saved);
            cache.random().set(OWN_RANDOM);
        }
        saved.modifiers().computeIfAbsent(modifier, cache::save);
        cache.lootCounter().set(modifier, 0);
    }

    /** Called as a JES roll ends: puts back everything beforeApply changed in it. */
    public static void afterRoll() {
        Saved saved = SAVED.get();
        if (saved == null) {
            return;
        }
        SAVED.remove();
        saved.modifiers().values().forEach(Runnable::run);
        saved.cache().random().set(saved.random());
    }

    private static Cache findCache(Class<?> modifier) {
        try {
            MethodHandles.Lookup fields = MethodHandles.privateLookupIn(modifier, MethodHandles.lookup());
            Class<?> mod = Class.forName(MOD, false, modifier.getClassLoader());
            return new Cache(fields.findVarHandle(modifier, "lastLootCreation", long.class), fields.findVarHandle(modifier, "lootCounter", int.class),
                    fields.findVarHandle(modifier, "extraItems", List.class),
                    MethodHandles.privateLookupIn(mod, MethodHandles.lookup()).findStaticVarHandle(mod, "rand", Random.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (Arrays.stream(modifier.getDeclaredFields()).noneMatch(field -> field.getName().equals("lootCounter"))) {
                JesLog.debug("Loot Integrations keeps nothing between rolls here, so JES rolls it as it is");
            } else {
                JesLog.warnOnce("loot-integrations-cache", "Couldn't make Loot Integrations roll afresh in JES's rolls, so the chances of what it adds can be off", e);
            }
            return Cache.NONE;
        }
    }
}
