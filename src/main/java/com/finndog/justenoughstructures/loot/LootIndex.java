package com.finndog.justenoughstructures.loot;

import com.finndog.justenoughstructures.JesLog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * Which loot tables each structure uses and which items each table can give, and the items each
 * structure places itself without a loot table, like the elytra in an End city ship's item frame.
 * Built from each structure's template pools where it has them, plus generating it to catch loot set
 * by code, so it only knows about loot that structures actually place. An item counts as placed when
 * any piece the pools can reach, or any layout generated for the index, places it. What a table can
 * give is read from the table, plus what rolling it shows that reading can't, like what loot
 * modifiers add.
 */
public record LootIndex(Map<ResourceLocation, Set<ResourceLocation>> tablesByStructure,
                        Map<ResourceLocation, Set<ResourceLocation>> itemsByTable,
                        Map<ResourceLocation, Set<ResourceLocation>> placedByStructure,
                        Map<ResourceLocation, Map<ResourceLocation, Set<String>>> kindsByTable) {

    public LootIndex(Map<ResourceLocation, Set<ResourceLocation>> tablesByStructure, Map<ResourceLocation, Set<ResourceLocation>> itemsByTable) {
        this(tablesByStructure, itemsByTable, Map.of());
    }

    public LootIndex(Map<ResourceLocation, Set<ResourceLocation>> tablesByStructure, Map<ResourceLocation, Set<ResourceLocation>> itemsByTable,
                     Map<ResourceLocation, Set<ResourceLocation>> placedByStructure) {
        this(tablesByStructure, itemsByTable, placedByStructure, Map.of());
    }

    /**
     * Captures every structure and reads every loot table they use. {@code progress} gets the number
     * of structures done so far; {@code cancelled} is checked between structures.
     */
    public static LootIndex build(MinecraftServer server, IntConsumer progress, BooleanSupplier cancelled) {
        return build(server, new ArrayList<>(server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet()), progress, cancelled);
    }

    public static LootIndex build(MinecraftServer server, List<ResourceLocation> ids, IntConsumer progress, BooleanSupplier cancelled) {
        StructureScan scan = StructureScanner.scan(server, ids, progress, cancelled, new AtomicInteger());
        return scan == null ? null : of(server, scan);
    }

    /**
     * The index from a scan, with the items each table can give read from the loot tables as they are
     * now, and the items each structure places. What the scan kept from rolling a table is added
     * while the table is still as it was rolled.
     */
    public static LootIndex of(MinecraftServer server, StructureScan scan) {
        return of(server, scan, scan.rolled().isEmpty() ? Map.of() : LootTables.hashes(server, scan.usedTables()));
    }

    /** As {@link #of(MinecraftServer, StructureScan)}, with each used table's hash already worked out ({@link LootTables#hashes}). */
    public static LootIndex of(MinecraftServer server, StructureScan scan, Map<ResourceLocation, String> hashes) {
        return JesLog.quietly(() -> {
            Map<ResourceLocation, Set<ResourceLocation>> items = new TreeMap<>();
            Map<ResourceLocation, Map<ResourceLocation, Set<String>>> kinds = new TreeMap<>();
            for (ResourceLocation table : scan.usedTables()) {
                items.put(table, LootTables.itemsIn(server, table, new HashSet<>()));
                Map<ResourceLocation, Set<String>> given = LootTables.kindsIn(server, table);
                if (!given.isEmpty()) {
                    kinds.put(table, given);
                }
            }
            scan.rolled().forEach((table, rolled) -> {
                Set<ResourceLocation> read = items.get(table);
                if (read != null && LootTables.sameTable(rolled.hash(), hashes.get(table))) {
                    read.addAll(rolled.items());
                }
            });
            // What loot modifiers name for a table is listed as it's read, before any rolls: most of
            // what they add. The rolls show the rest.
            LootModifiers.Listing modifiers = LootModifiers.read(server);
            items.forEach((table, given) -> {
                for (LootModifiers.Modifier m : modifiers.on(table)) {
                    if (m.json() == null || !LootModifiers.listedBeforeRolls(m.json())) {
                        continue;
                    }
                    given.addAll(m.items());
                    for (ResourceLocation named : m.namedTables()) {
                        given.addAll(LootTables.itemsIn(server, named, new HashSet<>()));
                    }
                }
            });
            addIntegrations(server, items, kinds);
            // What the table's rolls as it is now give at most 0.1% of the time, or never, is left out
            // (tooRare), as Found in doesn't list loot that rare.
            scan.rolled().forEach((table, rolled) -> {
                Set<ResourceLocation> given = items.get(table);
                if (given != null && !rolled.never().isEmpty() && LootTables.sameTable(rolled.hash(), hashes.get(table))) {
                    given.removeAll(rolled.never());
                    Map<ResourceLocation, Set<String>> named = kinds.get(table);
                    if (named != null) {
                        Map<ResourceLocation, Set<String>> kept = new TreeMap<>(named);
                        kept.keySet().removeAll(rolled.never());
                        kinds.put(table, kept);
                    }
                }
            });
            // Items another mod takes out of every chest are in none, whatever a table names, its rolls
            // found before, or a structure places (RemovedItems).
            items.values().forEach(RemovedItems::dropFrom);
            kinds.values().forEach(given -> given.keySet().removeIf(RemovedItems::removed));
            kinds.values().removeIf(Map::isEmpty);
            Map<ResourceLocation, Set<ResourceLocation>> placed = new TreeMap<>();
            scan.placed().forEach((structure, given) -> {
                Set<ResourceLocation> kept = new TreeSet<>(given);
                RemovedItems.dropFrom(kept);
                if (!kept.isEmpty()) {
                    placed.put(structure, kept);
                }
            });
            return new LootIndex(scan.tables(), items, placed, kinds);
        });
    }

    /**
     * Adds to each table what Loot Integrations adds to it as it's rolled, read from its map: what the
     * tables it rolls into the table can give, as the index has them, or read from them, and their
     * potions and named books (see {@link LootIntegrations}). Its picks are random each roll with a
     * random of its own, so rolling shows a different few of them in each build. What the tables are
     * read to give is used rather than worked out: its rolls are made in the real chest's place, where
     * a table's checks of the place can pass, unlike in JES's rolls.
     */
    private static void addIntegrations(MinecraftServer server, Map<ResourceLocation, Set<ResourceLocation>> items,
                                        Map<ResourceLocation, Map<ResourceLocation, Set<String>>> kinds) {
        LootIntegrations.Listing integrations = LootIntegrations.read();
        if (integrations.map().isEmpty()) {
            return;
        }
        // What each table gives before anything is added, so a table added to and rolled into another
        // doesn't pass on what it was given itself, which its own sources pass on already.
        Map<ResourceLocation, Set<ResourceLocation>> given = new HashMap<>();
        items.forEach((table, set) -> given.put(table, new TreeSet<>(set)));
        Map<ResourceLocation, Map<ResourceLocation, Set<String>>> givenKinds = new HashMap<>();
        kinds.forEach((table, map) -> givenKinds.put(table, new TreeMap<>(map)));
        items.forEach((table, into) -> {
            integrations.addFrom(table, source -> given.computeIfAbsent(source, s -> LootTables.itemsIn(server, s, new HashSet<>())), into);
            for (ResourceLocation source : integrations.sourcesOf(table)) {
                givenKinds.computeIfAbsent(source, s -> LootTables.kindsIn(server, s)).forEach((item, named) -> {
                    if (!integrations.leftOut().contains(item)) {
                        kinds.computeIfAbsent(table, t -> new TreeMap<>()).merge(item, new TreeSet<>(named), (a, b) -> {
                            Set<String> both = new TreeSet<>(a);
                            both.addAll(b);
                            return both;
                        });
                    }
                });
            }
        });
    }

    /**
     * The chance per container at or under which Found in leaves a structure out for an item: most
     * players don't need to know of loot that rare. 0.1% itself is left out, as is loot rolls never gave.
     */
    public static final double FOUND_IN_LEAST = 0.001;

    /**
     * What the index lists a table gives ({@code listed}) that its odds give at most {@link #FOUND_IN_LEAST}
     * of the time, never included. None if fewer of its rolls worked ({@link LootOdds#rolls}) than a
     * player's odds have ({@link LootOdds#FULL_ROLLS}), as a table slow to roll gets: an item near 1% can
     * miss all of a few hundred rolls, so everything stays listed, as in no roll of it working at all.
     * {@code odds} are the ones the table's loot list shows, so the two agree.
     */
    public static Set<ResourceLocation> tooRare(Set<ResourceLocation> listed, LootOdds odds) {
        if (odds.rolls() < LootOdds.FULL_ROLLS) {
            return Set.of();
        }
        Set<ResourceLocation> out = new TreeSet<>(listed);
        for (LootOdds.Row row : odds.rows()) {
            if ((double) row.hits() / odds.rolls() > FOUND_IN_LEAST) {
                out.remove(BuiltInRegistries.ITEM.getKey(row.example().getItem()));
            }
        }
        return out;
    }

    /**
     * The index with these items, which rolls found, added to what each of its tables can give, and to
     * what each table Loot Integrations rolls one of them into can give, and with {@code never}, which
     * rolls give at most 0.1% of the time or never ({@link #tooRare}), taken out (see {@link #of}).
     */
    public LootIndex withItems(Map<ResourceLocation, Set<ResourceLocation>> more, Map<ResourceLocation, Set<ResourceLocation>> never,
                               LootIntegrations.Listing integrations) {
        Map<ResourceLocation, Set<ResourceLocation>> items = new TreeMap<>();
        itemsByTable.forEach((table, given) -> items.put(table, new TreeSet<>(given)));
        more.forEach((table, extra) -> {
            Set<ResourceLocation> given = items.get(table);
            if (given != null) {
                given.addAll(extra);
            }
        });
        items.forEach((table, given) -> integrations.addFrom(table, source -> more.getOrDefault(source, Set.of()), given));
        Map<ResourceLocation, Map<ResourceLocation, Set<String>>> kinds = new TreeMap<>(kindsByTable);
        never.forEach((table, left) -> {
            Set<ResourceLocation> given = items.get(table);
            if (given != null) {
                given.removeAll(left);
            }
            Map<ResourceLocation, Set<String>> named = kinds.get(table);
            if (named != null) {
                Map<ResourceLocation, Set<String>> kept = new TreeMap<>(named);
                kept.keySet().removeAll(left);
                if (kept.isEmpty()) {
                    kinds.remove(table);
                } else {
                    kinds.put(table, kept);
                }
            }
        });
        items.values().forEach(RemovedItems::dropFrom);
        return new LootIndex(tablesByStructure, items, placedByStructure, kinds);
    }
}
