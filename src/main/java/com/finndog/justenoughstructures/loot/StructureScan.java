package com.finndog.justenoughstructures.loot;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;

/**
 * The slow half of the loot index, from generating every structure ({@link StructureScanner}): for each
 * one the loot tables it uses, the templates it can place and what it places itself. Which items a table
 * can give is read from the tables themselves each time instead, which is quick, so editing a loot table
 * never means generating structures again. A structure where nothing was found has no entry.
 *
 * <p>{@code patches} records, per template, the container patches and spawner kind changes in effect
 * when the scan was made (a trial spawner changes what drops). When they change, only the structures
 * that place those templates are generated again.
 *
 * <p>{@code retry} lists structures that failed for a temporary reason, like the server running short
 * on memory. They're generated again the next time the scan is brought up to date.
 *
 * <p>{@code rolled} holds, per loot table, the items rolling it gave that reading it doesn't show,
 * like those a loot modifier adds. Rolling takes the server's own time, so it's kept here rather than
 * done after every start, under a hash of the table so it's done again once the table changes.
 * {@code rolledUnder} is what else the rolls depended on (loot modifier files, mod versions): when it
 * changes, every table is rolled again.
 */
public record StructureScan(Map<ResourceLocation, Entry> entries,
                            Map<ResourceLocation, String> patches,
                            Set<ResourceLocation> retry,
                            Map<ResourceLocation, Rolled> rolled,
                            String rolledUnder) {

    /**
     * What a structure's scan found: the loot tables it uses, the templates it can place, and the items it
     * places itself, without a loot table. {@code parts} is what that was made from, each part with a hash
     * (see {@link ScanParts}): where one has changed by the next start, the structure is generated again.
     * Empty until the structure has been generated.
     */
    public record Entry(Set<ResourceLocation> tables, Set<ResourceLocation> templates, Set<ResourceLocation> placed, Map<String, String> parts) {
        private static final Entry NONE = new Entry(Set.of(), Set.of(), Set.of(), Map.of());

        boolean isEmpty() {
            return tables.isEmpty() && templates.isEmpty() && placed.isEmpty() && parts.isEmpty();
        }
    }

    /**
     * What rolling a loot table gave that reading it doesn't show, what the index lists it gives that
     * rolling it gives at most 0.1% of the time or never ({@code never}, see {@link LootIndex#tooRare}),
     * and the hash of the table it was rolled as. Scans saved before {@code never} was kept read with none.
     */
    public record Rolled(String hash, Set<ResourceLocation> items, Set<ResourceLocation> never) {
        public Rolled(String hash, Set<ResourceLocation> items) {
            this(hash, items, Set.of());
        }
    }

    /** A scan from each thing its entries hold by structure, as a saved one is laid out. */
    public static StructureScan of(Map<ResourceLocation, Set<ResourceLocation>> tables, Map<ResourceLocation, Set<ResourceLocation>> templates,
                                   Map<ResourceLocation, String> patches, Set<ResourceLocation> retry, Map<ResourceLocation, Set<ResourceLocation>> placed,
                                   Map<ResourceLocation, Rolled> rolled, String rolledUnder, Map<ResourceLocation, Map<String, String>> parts) {
        Set<ResourceLocation> structures = new TreeSet<>(tables.keySet());
        structures.addAll(templates.keySet());
        structures.addAll(placed.keySet());
        structures.addAll(parts.keySet());
        Map<ResourceLocation, Entry> entries = new TreeMap<>();
        for (ResourceLocation id : structures) {
            entries.put(id, new Entry(tables.getOrDefault(id, Set.of()), templates.getOrDefault(id, Set.of()), placed.getOrDefault(id, Set.of()),
                    parts.getOrDefault(id, Map.of())));
        }
        return new StructureScan(entries, patches, retry, rolled, rolledUnder);
    }

    /** For each of {@code templates}, the structures whose pieces can be it, each in id order; none for a piece no structure uses. */
    public Map<ResourceLocation, List<ResourceLocation>> structuresUsing(Collection<ResourceLocation> templates) {
        Map<ResourceLocation, List<ResourceLocation>> out = new TreeMap<>();
        templates.forEach(template -> out.put(template, new ArrayList<>()));
        entries.forEach((structure, entry) -> entry.templates().forEach(template -> {
            List<ResourceLocation> users = out.get(template);
            if (users != null) {
                users.add(structure);
            }
        }));
        out.values().forEach(users -> users.sort(null));
        return out;
    }

    /** A structure's entry, or an empty one. */
    public Entry entry(ResourceLocation structure) {
        return entries.getOrDefault(structure, Entry.NONE);
    }

    /** The loot tables each structure uses, of those that use any. */
    public Map<ResourceLocation, Set<ResourceLocation>> tables() {
        return each(Entry::tables, Set::isEmpty);
    }

    /** The templates each structure can place, of those that place any. */
    public Map<ResourceLocation, Set<ResourceLocation>> templates() {
        return each(Entry::templates, Set::isEmpty);
    }

    /** The items each structure places itself, of those that place any. */
    public Map<ResourceLocation, Set<ResourceLocation>> placed() {
        return each(Entry::placed, Set::isEmpty);
    }

    /** What each generated structure's entry was made from. */
    public Map<ResourceLocation, Map<String, String>> parts() {
        return each(Entry::parts, Map::isEmpty);
    }

    private <T> Map<ResourceLocation, T> each(Function<Entry, T> of, Predicate<T> none) {
        Map<ResourceLocation, T> out = new TreeMap<>();
        entries.forEach((structure, entry) -> {
            T value = of.apply(entry);
            if (!none.test(value)) {
                out.put(structure, value);
            }
        });
        return out;
    }

    /** The scan without these structures. */
    public StructureScan without(Set<ResourceLocation> gone) {
        Map<ResourceLocation, Entry> left = new TreeMap<>(entries);
        left.keySet().removeAll(gone);
        Set<ResourceLocation> again = new TreeSet<>(retry);
        again.removeAll(gone);
        return new StructureScan(left, patches, again, rolled, rolledUnder);
    }

    /** The scan with its rolls made under {@code key}, and none of the rolls it had if that's not what they were made under. */
    public StructureScan rolledUnder(String key) {
        return new StructureScan(entries, patches, retry, key.equals(rolledUnder) ? rolled : Map.of(), key);
    }

    /** Every loot table the structures use. */
    public Set<ResourceLocation> usedTables() {
        Set<ResourceLocation> out = new TreeSet<>();
        entries.values().forEach(entry -> out.addAll(entry.tables()));
        return out;
    }

    /** The scan with these rolls kept too, and without the rolls of tables no structure uses any more. */
    public StructureScan withRolled(Map<ResourceLocation, Rolled> more) {
        Set<ResourceLocation> used = usedTables();
        Map<ResourceLocation, Rolled> kept = new TreeMap<>();
        rolled.forEach((table, r) -> {
            if (used.contains(table)) {
                kept.put(table, r);
            }
        });
        more.forEach((table, r) -> {
            if (used.contains(table)) {
                kept.put(table, r);
            }
        });
        return new StructureScan(entries, patches, retry, kept, rolledUnder);
    }

    /**
     * The tables the structures use that the scan has kept no rolls of as they are now, each with its
     * hash for keeping the rolls under: its one in {@code hashes} ({@link LootTables#hashes}).
     */
    public Map<ResourceLocation, String> unrolled(Map<ResourceLocation, String> hashes) {
        Map<ResourceLocation, String> out = new TreeMap<>();
        for (ResourceLocation table : usedTables()) {
            String hash = hashes.get(table);
            Rolled kept = rolled.get(table);
            if (kept == null || !LootTables.sameTable(kept.hash(), hash)) {
                out.put(table, hash);
            }
        }
        return out;
    }

    /** The templates whose changes differ between the scan and {@code now}. */
    public Set<ResourceLocation> changedTemplates(Map<ResourceLocation, String> now) {
        Set<ResourceLocation> changed = new TreeSet<>();
        for (ResourceLocation template : patches.keySet()) {
            if (!Objects.equals(patches.get(template), now.get(template))) {
                changed.add(template);
            }
        }
        for (ResourceLocation template : now.keySet()) {
            if (!Objects.equals(patches.get(template), now.get(template))) {
                changed.add(template);
            }
        }
        return changed;
    }

    /** The structures that can place any of these templates. */
    public Set<ResourceLocation> placing(Set<ResourceLocation> changed) {
        Set<ResourceLocation> out = new TreeSet<>();
        entries.forEach((structure, entry) -> {
            if (entry.templates().stream().anyMatch(changed::contains)) {
                out.add(structure);
            }
        });
        return out;
    }
}
