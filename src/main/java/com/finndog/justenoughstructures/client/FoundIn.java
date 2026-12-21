package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootOdds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/**
 * The loot index inverted: for each item, the structures and loot tables it can come from, and the
 * structures that place it themselves.
 */
public final class FoundIn {
    // Structures that place an item and no loot of theirs rolls it are here too, with no tables.
    private static Map<ResourceLocation, Map<ResourceLocation, Set<ResourceLocation>>> byItem = Map.of();
    private static Map<ResourceLocation, Set<ResourceLocation>> placedByItem = Map.of();
    private static LootIndex index;
    private static Map<ResourceLocation, Set<ResourceLocation>> byTable = Map.of();
    /** Below this a chance reads 0.0% to one decimal place. */
    private static final double READS_AS_NOTHING = 0.0005;
    private static int changes;

    private FoundIn() {
    }

    static void rebuild(LootIndex built) {
        Map<ResourceLocation, Map<ResourceLocation, Set<ResourceLocation>>> out = new HashMap<>();
        for (Map.Entry<ResourceLocation, Set<ResourceLocation>> structure : built.tablesByStructure().entrySet()) {
            for (ResourceLocation table : structure.getValue()) {
                for (ResourceLocation item : built.itemsByTable().getOrDefault(table, Set.of())) {
                    out.computeIfAbsent(item, i -> new TreeMap<>())
                            .computeIfAbsent(structure.getKey(), s -> new TreeSet<>())
                            .add(table);
                }
            }
        }
        Map<ResourceLocation, Set<ResourceLocation>> placed = new HashMap<>();
        built.placedByStructure().forEach((structure, items) -> items.forEach(item -> {
            out.computeIfAbsent(item, i -> new TreeMap<>()).computeIfAbsent(structure, s -> new TreeSet<>());
            placed.computeIfAbsent(item, i -> new TreeSet<>()).add(structure);
        }));
        byItem = out;
        placedByItem = placed;
        byTable = structuresByTable(built);
        index = built;
        changes++;
    }

    /** For each loot table in an index, the structures that use it. */
    public static Map<ResourceLocation, Set<ResourceLocation>> structuresByTable(LootIndex built) {
        Map<ResourceLocation, Set<ResourceLocation>> tables = new HashMap<>();
        built.tablesByStructure().forEach((structure, used) -> used.forEach(table ->
                tables.computeIfAbsent(table, t -> new TreeSet<>()).add(structure)));
        return tables;
    }

    static void clear() {
        byItem = Map.of();
        placedByItem = Map.of();
        byTable = Map.of();
        index = null;
        changes++;
    }

    /**
     * Change counter, bumped when an index arrives (a finished one replacing an early one included) or
     * is cleared. Lists built from it rebuild when it changes.
     */
    public static int changes() {
        return changes;
    }

    public static boolean ready() {
        return index != null;
    }

    /** Every loot table any structure uses, or none until the index is here. */
    public static Set<ResourceLocation> allTables() {
        return index == null ? Set.of() : index.itemsByTable().keySet();
    }

    /** The loot tables the structure uses, or null until the index is here. */
    public static Set<ResourceLocation> tablesIn(ResourceLocation structure) {
        return index == null ? null : index.tablesByStructure().getOrDefault(structure, Set.of());
    }

    /** The structures that use a loot table, or none until the index is here. */
    public static Set<ResourceLocation> structuresUsing(ResourceLocation table) {
        return byTable.getOrDefault(table, Set.of());
    }

    /**
     * Structure id to the loot tables in it that can give this item. Empty if none do. A structure
     * that places the item and has no loot that gives it is there with no tables.
     */
    public static Map<ResourceLocation, Set<ResourceLocation>> structuresFor(Item item) {
        return byItem.getOrDefault(BuiltInRegistries.ITEM.getKey(item), Map.of());
    }

    /** Whether the structure places this item itself, in an item frame, on an armour stand or in a container without a loot table. */
    public static boolean places(ResourceLocation structure, Item item) {
        return placedByItem.getOrDefault(BuiltInRegistries.ITEM.getKey(item), Set.of()).contains(structure);
    }

    /** What shows in place of a chance for an item a structure places and none of its loot gives. */
    public static String placedText() {
        return Component.translatable("screen.justenoughstructures.placed").getString();
    }

    /** What {@link #chance} gives once the odds of all the tables are in and none of them could be rolled. */
    public static final double UNKNOWN = -2;

    /**
     * The best chance, per container, of any of these loot tables giving the item, or -1 until the
     * odds of at least one are known. A table none of whose rolls worked tells nothing, so with only
     * those it's {@link #UNKNOWN}. Asks the server for any odds it doesn't have yet.
     */
    public static double chance(Item item, Set<ResourceLocation> tables) {
        return chance(item, tables, table -> ClientRequests.odds(table).getNow(null));
    }

    /** The same, with each table's odds from {@code known}, which gives null for those still to come. */
    public static double chance(Item item, Set<ResourceLocation> tables, Function<ResourceLocation, LootOdds> known) {
        double best = -1;
        boolean waiting = false;
        boolean unrolled = false;
        for (ResourceLocation table : tables) {
            LootOdds odds = known.apply(table);
            if (odds == null) {
                waiting = true;
                continue;
            }
            if (odds.rolls() == 0) {
                unrolled = true;
                continue;
            }
            best = Math.max(best, 0);
            for (LootOdds.Row r : odds.rows()) {
                if (r.example().is(item)) {
                    best = Math.max(best, (double) r.hits() / odds.rolls());
                }
            }
        }
        return best < 0 && unrolled && !waiting ? UNKNOWN : best;
    }

    /**
     * Whether every one of these tables is known to give the item too rarely to show
     * ({@link LootOdds#LEAST_SHOWN}). Not while any of their odds are still to come, or if one couldn't
     * be rolled enough to say.
     */
    public static boolean tooRare(Item item, Set<ResourceLocation> tables, Function<ResourceLocation, LootOdds> known) {
        for (ResourceLocation table : tables) {
            LootOdds odds = known.apply(table);
            if (odds == null || odds.rolls() < LootOdds.ENOUGH_ROLLS) {
                return false;
            }
        }
        return !tables.isEmpty() && chance(item, tables, known) <= LootOdds.LEAST_SHOWN;
    }

    /**
     * The row for the item of whichever of these tables gives it most often, with its chance per
     * container, or null until one of their odds is known and gives it.
     */
    public static Best best(Item item, Set<ResourceLocation> tables) {
        Best best = null;
        for (ResourceLocation table : tables) {
            LootOdds odds = ClientRequests.odds(table).getNow(null);
            if (odds == null || odds.rolls() == 0) {
                continue;
            }
            for (LootOdds.Row r : odds.rows()) {
                float chance = (float) r.hits() / odds.rolls();
                if (r.example().is(item) && (best == null || chance > best.chance())) {
                    best = new Best(r, chance);
                }
            }
        }
        return best;
    }

    /** A table's row for an item, and its chance in each container. */
    public record Best(LootOdds.Row row, float chance) {
    }

    /** The world's registries the client was sent, or none before it's in one. */
    public static RegistryAccess registries() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection == null ? null : connection.registryAccess();
    }

    /**
     * A chance from {@link #chance} as a short percentage, with a decimal place for rare things. The
     * item is listed, so it can come: a chance that would read 0.0%, or rolls that never gave it,
     * read {@code <0.1%}.
     */
    public static String percent(double chance) {
        if (chance == UNKNOWN) {
            return Component.translatable("screen.justenoughstructures.unknown_chance").getString();
        }
        if (chance < 0) {
            return "...";
        }
        return chance >= 0.1 ? Math.round(chance * 100) + "%" : tenthPercent(chance);
    }

    /**
     * A chance of something that can come to a tenth of a percent, or {@code <0.1%} where that would
     * read 0.0%, which reads as never.
     */
    public static String tenthPercent(double chance) {
        return chance < READS_AS_NOTHING ? Component.translatable("screen.justenoughstructures.rare_chance").getString()
                : String.format(Locale.ROOT, "%.1f%%", chance * 100);
    }

    /**
     * A chance of something that can happen, to the nearest whole percent, or as {@link #percent}
     * gives it where that would read 0%.
     */
    public static String wholePercent(double chance) {
        return chance < 0.005 ? percent(chance) : String.format(Locale.ROOT, "%.0f%%", chance * 100);
    }

    /** True if any loot in the structure can give an item whose name or id contains {@code text}, or the structure places one. */
    public static boolean structureHasItem(ResourceLocation structure, String text) {
        if (index == null) {
            return false;
        }
        for (ResourceLocation table : index.tablesByStructure().getOrDefault(structure, Set.of())) {
            for (ResourceLocation item : index.itemsByTable().getOrDefault(table, Set.of())) {
                if (item.getPath().contains(text) || name(item).contains(text)) {
                    return true;
                }
            }
        }
        for (ResourceLocation item : index.placedByStructure().getOrDefault(structure, Set.of())) {
            if (item.getPath().contains(text) || name(item).contains(text)) {
                return true;
            }
        }
        return false;
    }

    /** Loot items and placed items whose name or id contains {@code text}, most widespread first. */
    public static List<Item> itemsMatching(String text, int limit) {
        List<ResourceLocation> matches = new ArrayList<>();
        for (ResourceLocation item : byItem.keySet()) {
            if (item.getPath().contains(text) || name(item).contains(text)) {
                matches.add(item);
            }
        }
        matches.sort(Comparator.comparingInt((ResourceLocation id) -> -byItem.get(id).size()).thenComparing(FoundIn::name));
        return matches.stream().limit(limit).map(id -> Regs.value(BuiltInRegistries.ITEM, id)).toList();
    }

    private static String name(ResourceLocation item) {
        return StructureNames.searchName(item);
    }
}
