package com.finndog.justenoughstructures.loot;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Memory;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.Threads;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.LoadedPieces;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.google.common.hash.Hashing;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
//? if >=1.21 {
/*import com.mojang.serialization.JsonOps;
import net.minecraft.resources.RegistryOps;
*///?} else {
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.level.storage.loot.LootDataType;
//?}
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;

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

    /** How often a build hands on the scan so far while it generates structures with pools, to be kept in case it's cut short. */
    private static final long SO_FAR_EVERY_NANOS = 60_000_000_000L;
    private static volatile long soFarEveryNanos = SO_FAR_EVERY_NANOS;
    /** Most layouts generated for a structure without pools to read. Different seeds pick different pieces. */
    private static final int MOST_LAYOUTS = 16;
    /**
     * A structure without pools is done once the layouts since it last found a new loot table have
     * placed this many pieces between them. An igloo is one piece or a few, and its basement chest
     * comes with about one igloo in two, so it gets many quick layouts. A mineshaft rolls for its rare
     * parts many times in each layout, so it gets as few as two, which take far longer.
     */
    private static final int QUIET_PIECES = 16;
    /** The same in blocks, for a big structure placed in a few pieces. */
    private static final long QUIET_BLOCKS = 50_000;
    /**
     * The first this many layouts use consecutive seeds, starting at the first layout's, so the index
     * finds at least what those seeds find.
     */
    private static final int NEXT_SEEDS = 4;
    /**
     * How far apart the seeds of the layouts after those are. A structure's random starts from its
     * seed, and seeds next to each other draw nearly the same first number, which can be the one that
     * picks a part.
     */
    private static final long LAYOUT_STEP = 0x6A09E667F3BCC909L;
    /**
     * The threads that read structure pieces for the first index. Few, and at the lowest priority, as
     * the game is loading the world and its recipe viewers meanwhile.
     */
    private static final ExecutorService READERS = Threads.fixed("Just Enough Structures loot index reader",
            Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 2)), Thread.MIN_PRIORITY);

    /** The game's functions that turn a plain book into an enchanted one. */
    private static final List<String> ENCHANTING = List.of("enchant_randomly", "enchant_with_levels", "set_enchantments");

    /**
     * Captures every structure and reads every loot table they use. {@code progress} gets the number
     * of structures done so far; {@code cancelled} is checked between structures.
     */
    public static LootIndex build(MinecraftServer server, IntConsumer progress, BooleanSupplier cancelled) {
        return build(server, new ArrayList<>(server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet()), progress, cancelled);
    }

    public static LootIndex build(MinecraftServer server, List<ResourceLocation> ids, IntConsumer progress, BooleanSupplier cancelled) {
        StructureScan scan = scan(server, ids, progress, cancelled, new AtomicInteger());
        return scan == null ? null : of(server, scan);
    }

    /**
     * The slow half: generates each structure, and reads its template pools where it has them, for
     * the loot tables it uses and the templates it can place. Null if cancelled. Structures that
     * couldn't be generated are counted in {@code failed}, except those that may work another time,
     * which the scan keeps to try again.
     */
    public static StructureScan scan(MinecraftServer server, List<ResourceLocation> ids, IntConsumer progress, BooleanSupplier cancelled,
                                     AtomicInteger failed) {
        return scan(server, ids, progress, cancelled, failed, (id, firstView) -> {
        });
    }

    /** The same, handing each structure's first view, made with its first seed, to {@code firstViews} as it goes. */
    public static StructureScan scan(MinecraftServer server, List<ResourceLocation> ids, IntConsumer progress, BooleanSupplier cancelled,
                                     AtomicInteger failed, BiConsumer<ResourceLocation, CaptureResult> firstViews) {
        return scan(server, ids, progress, cancelled, failed, firstViews, early -> {
        });
    }

    /** The same, also handing {@code early} the partial scan once the quick part is done (see the next). */
    public static StructureScan scan(MinecraftServer server, List<ResourceLocation> ids, IntConsumer progress, BooleanSupplier cancelled,
                                     AtomicInteger failed, BiConsumer<ResourceLocation, CaptureResult> firstViews, Consumer<StructureScan> early) {
        return scan(server, ids, progress, cancelled, failed, firstViews, early, sofar -> {
        });
    }

    /**
     * The same, also handing {@code early} the partial scan once the quick part is done: every
     * structure's pools read, before anything is generated. That is most of the loot, long before the
     * structures without pools are generated, and those with pools for what their code adds as it
     * places them. {@code sofar} gets the scan so far about once a minute after that, while structures
     * are generated. Both list the structures still to generate as ones to try again, so a copy kept
     * on disk is gone on with by {@link #update} if the build is cut short. {@code progress} counts
     * finished structures, so those with pools only count once they've been generated.
     */
    public static StructureScan scan(MinecraftServer server, List<ResourceLocation> ids, IntConsumer progress, BooleanSupplier cancelled,
                                     AtomicInteger failed, BiConsumer<ResourceLocation, CaptureResult> firstViews, Consumer<StructureScan> early,
                                     Consumer<StructureScan> sofar) {
        // Current block, container and spawner patches, which templates load with.
        Map<ResourceLocation, String> patches = templatePatches();
        // Reading other mods' pieces and loot tables can make vanilla complain on this thread.
        return JesLog.quietly(() -> scanQuietly(server, ids, progress, cancelled, failed, patches, firstViews, early, sofar));
    }

    /**
     * Each patched template's changes that affect loot, as a string that changes whenever they do:
     * changed blocks (which can add or take away containers), container tables, and spawners switched
     * to or from trial spawners (which drop loot when beaten).
     */
    private static Map<ResourceLocation, String> templatePatches() {
        Map<ResourceLocation, String> out = new TreeMap<>(ContainerPatches.byTemplate());
        BlockPatches.byTemplate().forEach((template, blocks) -> out.merge(template, blocks, (containers, changed) -> changed + "\n" + containers));
        SpawnerPatches.switchesByTemplate().forEach((template, switches) -> out.merge(template, switches, (containers, spawners) -> containers + "\n" + spawners));
        return out;
    }

    /**
     * Generates again only the structures that place a template whose changes differ from when
     * {@code base} was made, and those it's keeping to try again, and keeps the rest. Null if cancelled.
     */
    public static StructureScan update(MinecraftServer server, StructureScan base, BooleanSupplier cancelled) {
        return update(server, base, cancelled, done -> {
        });
    }

    /** The same, with {@code progress} counting the structures generated again so far, of {@link #toGenerateAgain(StructureScan, Set)}. */
    public static StructureScan update(MinecraftServer server, StructureScan base, BooleanSupplier cancelled, IntConsumer progress) {
        return update(server, base, Set.of(), cancelled, progress);
    }

    /**
     * The same, also generating again {@code stale}: structures whose scan was made from something
     * that has changed since (see {@link ScanParts}), and structures the scan doesn't have yet.
     */
    public static StructureScan update(MinecraftServer server, StructureScan base, Set<ResourceLocation> stale, BooleanSupplier cancelled,
                                       IntConsumer progress) {
        Map<ResourceLocation, String> now = templatePatches();
        Set<ResourceLocation> changed = base.changedTemplates(now);
        if (changed.isEmpty() && base.retry().isEmpty() && stale.isEmpty()) {
            return base;
        }
        Set<ResourceLocation> affected = generateAgain(base, changed);
        affected.addAll(stale);
        StructureScan part = scan(server, new ArrayList<>(affected), progress, cancelled, new AtomicInteger());
        if (part == null) {
            return null;
        }
        Map<ResourceLocation, Set<ResourceLocation>> tables = new TreeMap<>(base.tables());
        Map<ResourceLocation, Set<ResourceLocation>> templates = new TreeMap<>(base.templates());
        Map<ResourceLocation, Set<ResourceLocation>> placed = new TreeMap<>(base.placed());
        Map<ResourceLocation, Map<String, String>> parts = new TreeMap<>(base.parts());
        for (ResourceLocation structure : affected) {
            tables.remove(structure);
            templates.remove(structure);
            placed.remove(structure);
            parts.remove(structure);
        }
        tables.putAll(part.tables());
        templates.putAll(part.templates());
        placed.putAll(part.placed());
        parts.putAll(part.parts());
        JesLog.debug("Generated {} of {} structures again for what was changed in {}, {} tried again and {} made from something that has changed",
                affected.size(), base.templates().size(), changed, base.retry(), stale.size());
        return new StructureScan(tables, templates, now, part.retry(), placed, base.rolled(), base.rolledUnder(), parts);
    }

    /**
     * Sets how often a build hands on the scan so far, for tests, and returns the old setting. A
     * negative value restores the default.
     */
    public static long keepSoFarEvery(long nanos) {
        long was = soFarEveryNanos;
        soFarEveryNanos = nanos < 0 ? SO_FAR_EVERY_NANOS : nanos;
        return was;
    }

    /** How many structures {@link #update} generates again for {@code base} and {@code stale}. */
    public static int toGenerateAgain(StructureScan base, Set<ResourceLocation> stale) {
        Set<ResourceLocation> affected = generateAgain(base, base.changedTemplates(templatePatches()));
        affected.addAll(stale);
        return affected.size();
    }

    private static Set<ResourceLocation> generateAgain(StructureScan base, Set<ResourceLocation> changedTemplates) {
        Set<ResourceLocation> affected = new TreeSet<>(base.placing(changedTemplates));
        affected.addAll(base.retry());
        return affected;
    }

    /**
     * The index from a scan, with the items each table can give read from the loot tables as they are
     * now, and the items each structure places. What the scan kept from rolling a table is added
     * while the table is still as it was rolled.
     */
    public static LootIndex of(MinecraftServer server, StructureScan scan) {
        return of(server, scan, scan.rolled().isEmpty() ? Map.of() : hashes(server, scan));
    }

    /** As {@link #of(MinecraftServer, StructureScan)}, with each used table's hash already worked out ({@link #hashes}). */
    public static LootIndex of(MinecraftServer server, StructureScan scan, Map<ResourceLocation, String> hashes) {
        return JesLog.quietly(() -> {
            Map<ResourceLocation, Set<ResourceLocation>> items = new TreeMap<>();
            Map<ResourceLocation, Map<ResourceLocation, Set<String>>> kinds = new TreeMap<>();
            for (Set<ResourceLocation> structureTables : scan.tables().values()) {
                for (ResourceLocation table : structureTables) {
                    if (!items.containsKey(table)) {
                        items.put(table, itemsIn(server, table, new HashSet<>()));
                        Map<ResourceLocation, Set<String>> given = kindsIn(server, table);
                        if (!given.isEmpty()) {
                            kinds.put(table, given);
                        }
                    }
                }
            }
            scan.rolled().forEach((table, rolled) -> {
                Set<ResourceLocation> read = items.get(table);
                if (read != null && rolled.hash().equals(hashes.get(table))) {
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
                        given.addAll(itemsIn(server, named, new HashSet<>()));
                    }
                }
            });
            addIntegrations(server, items, kinds);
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
        for (Map.Entry<ResourceLocation, Set<ResourceLocation>> entry : items.entrySet()) {
            ResourceLocation table = entry.getKey();
            for (ResourceLocation source : integrations.sourcesOf(table)) {
                for (ResourceLocation item : given.computeIfAbsent(source, s -> itemsIn(server, s, new HashSet<>()))) {
                    if (!integrations.leftOut().contains(item)) {
                        entry.getValue().add(item);
                    }
                }
                givenKinds.computeIfAbsent(source, s -> kindsIn(server, s)).forEach((item, named) -> {
                    if (!integrations.leftOut().contains(item)) {
                        kinds.computeIfAbsent(table, t -> new TreeMap<>()).merge(item, new TreeSet<>(named), (a, b) -> {
                            Set<String> both = new TreeSet<>(a);
                            both.addAll(b);
                            return both;
                        });
                    }
                });
            }
        }
    }

    /**
     * The tables the scan's structures use that it has kept no rolls of as they are now, each with
     * its hash for keeping the rolls under.
     */
    public static Map<ResourceLocation, String> unrolled(MinecraftServer server, StructureScan scan) {
        return unrolled(scan, hashes(server, scan));
    }

    /** As {@link #unrolled(MinecraftServer, StructureScan)}, with each used table's hash already worked out ({@link #hashes}). */
    public static Map<ResourceLocation, String> unrolled(StructureScan scan, Map<ResourceLocation, String> hashes) {
        Map<ResourceLocation, String> out = new TreeMap<>();
        for (ResourceLocation table : scan.usedTables()) {
            String hash = hashes.get(table);
            StructureScan.Rolled kept = scan.rolled().get(table);
            if (kept == null || !kept.hash().equals(hash)) {
                out.put(table, hash);
            }
        }
        return out;
    }

    /**
     * Each table the scan's structures use, with its hash as it's loaded now ({@link #tableHash}).
     * Writing a table out is the slow part of a hash, so a check of the saved index does it once per
     * table here and hands the result to {@link #of} and {@link #unrolled}.
     */
    public static Map<ResourceLocation, String> hashes(MinecraftServer server, StructureScan scan) {
        return JesLog.quietly(() -> {
            Map<ResourceLocation, String> out = new TreeMap<>();
            // Shared, so a table nested in many is written out once.
            Map<ResourceLocation, String> done = new HashMap<>();
            for (ResourceLocation table : scan.usedTables()) {
                out.put(table, tableHash(server, table, done, new HashSet<>()));
            }
            return out;
        });
    }

    /**
     * The index with these items, which rolls found, added to what each of its tables can give, and to
     * what each table Loot Integrations rolls one of them into can give (see {@link #of}).
     */
    public LootIndex withItems(Map<ResourceLocation, Set<ResourceLocation>> more, LootIntegrations.Listing integrations) {
        Map<ResourceLocation, Set<ResourceLocation>> items = new TreeMap<>();
        itemsByTable.forEach((table, given) -> items.put(table, new TreeSet<>(given)));
        more.forEach((table, extra) -> {
            Set<ResourceLocation> given = items.get(table);
            if (given != null) {
                given.addAll(extra);
            }
        });
        if (!integrations.map().isEmpty()) {
            items.forEach((table, given) -> {
                for (ResourceLocation source : integrations.sourcesOf(table)) {
                    for (ResourceLocation item : more.getOrDefault(source, Set.of())) {
                        if (!integrations.leftOut().contains(item)) {
                            given.add(item);
                        }
                    }
                }
            });
        }
        items.values().forEach(RemovedItems::dropFrom);
        return new LootIndex(tablesByStructure, items, placedByStructure, kindsByTable);
    }

    /** The scan so far, with the structures still to generate ({@code left}) among those to try again. */
    private static StructureScan soFar(Map<ResourceLocation, Set<ResourceLocation>> tables, Map<ResourceLocation, Set<ResourceLocation>> templates,
                                       Map<ResourceLocation, String> patches, Set<ResourceLocation> retry, Set<ResourceLocation> left,
                                       Map<ResourceLocation, Set<ResourceLocation>> placed, Map<ResourceLocation, Map<String, String>> parts) {
        Set<ResourceLocation> again = new TreeSet<>(retry);
        again.addAll(left);
        Map<ResourceLocation, Map<String, String>> done = new TreeMap<>(parts);
        again.forEach(done::remove);
        return new StructureScan(new TreeMap<>(tables), new TreeMap<>(templates), patches, again, new TreeMap<>(placed), Map.of(), "", done);
    }

    private static StructureScan scanQuietly(MinecraftServer server, List<ResourceLocation> ids, IntConsumer progress, BooleanSupplier cancelled,
                                             AtomicInteger failed, Map<ResourceLocation, String> patches,
                                             BiConsumer<ResourceLocation, CaptureResult> firstViews, Consumer<StructureScan> early,
                                             Consumer<StructureScan> sofar) {
        Map<ResourceLocation, Set<ResourceLocation>> tables = new TreeMap<>();
        Map<ResourceLocation, Set<ResourceLocation>> templates = new TreeMap<>();
        Map<ResourceLocation, Set<ResourceLocation>> placed = new TreeMap<>();
        Set<ResourceLocation> retry = new TreeSet<>();
        Registry<Structure> registry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        PoolScan scan = new PoolScan(server);
        ScanParts partsOf = new ScanParts(server);
        Map<ResourceLocation, Map<String, String>> parts = new TreeMap<>();
        int done = 0;
        // First what's found without generating anything: every structure's pools are read, and what
        // vanilla's structures without pools name in their code is known. That is most of the loot,
        // and it goes out at once as the early index.
        Map<ResourceLocation, PoolScan.Reach> pooled = new LinkedHashMap<>();
        Map<ResourceLocation, PoolScan.Reach> toGenerate = new LinkedHashMap<>();
        // The pieces are read first, on several threads, as the first index has to reach players as EMI first loads.
        scan.readPieces(READERS, cancelled);
        for (ResourceLocation id : ids) {
            if (cancelled.getAsBoolean()) {
                return null;
            }
            PoolScan.Reach reach = LoadedPieces.during(server, () -> pools(registry, scan, id));
            if (reach != null) {
                pooled.put(id, reach);
                keep(id, new Found(new TreeSet<>(reach.tables()), new TreeSet<>(reach.templates()), new TreeSet<>(reach.items()), true, false),
                        tables, templates, placed);
            } else {
                KnownLoot.Known known = KnownLoot.of(registry, id);
                if (known != null) {
                    keep(id, new Found(new TreeSet<>(known.tables()), new TreeSet<>(), new TreeSet<>(known.placed()), true, false),
                            tables, templates, placed);
                }
            }
        }
        // Then every structure is generated: those without pools, which is all there is to do for
        // those, then those with pools, once each, for loot their code sets as it's placed.
        for (ResourceLocation id : ids) {
            if (!pooled.containsKey(id)) {
                toGenerate.put(id, null);
            }
        }
        toGenerate.putAll(pooled);
        early.accept(soFar(tables, templates, patches, retry, toGenerate.keySet(), placed, parts));
        Set<ResourceLocation> left = new LinkedHashSet<>(toGenerate.keySet());
        long saved = System.nanoTime();
        for (Map.Entry<ResourceLocation, PoolScan.Reach> entry : toGenerate.entrySet()) {
            ResourceLocation id = entry.getKey();
            Found found = LoadedPieces.during(server, () -> generate(server, id, entry.getValue(), cancelled, firstViews));
            if (found == null) {
                return null;
            }
            keep(id, found, tables, templates, placed);
            if (found.tryAgain()) {
                retry.add(id);
            } else if (!found.generated()) {
                failed.incrementAndGet();
            }
            if (!found.tryAgain()) {
                parts.put(id, partsOf(partsOf, id, entry.getValue(), found));
            }
            left.remove(id);
            progress.accept(++done);
            if (!left.isEmpty() && System.nanoTime() - saved >= soFarEveryNanos) {
                sofar.accept(soFar(tables, templates, patches, retry, left, placed, parts));
                saved = System.nanoTime();
            }
        }
        // Those that failed for a temporary reason get one more try. Any that fail that way again
        // are kept to try another time.
        for (ResourceLocation id : List.copyOf(retry)) {
            Found again = scanOne(server, registry, scan, id, cancelled, firstViews);
            if (again == null) {
                return null;
            }
            if (!again.tryAgain()) {
                retry.remove(id);
                keep(id, again, tables, templates, placed);
                parts.put(id, partsOf(partsOf, id, pooled.get(id), again));
                if (!again.generated()) {
                    failed.incrementAndGet();
                }
            }
        }
        return new StructureScan(tables, templates, patches, retry, placed, Map.of(), "", parts);
    }

    /** What a structure's entry was made from: the pools and processor lists it reaches, if any, and the templates it places. */
    private static Map<String, String> partsOf(ScanParts partsOf, ResourceLocation id, PoolScan.Reach reach, Found found) {
        return partsOf.of(id, reach == null ? Set.of() : reach.pools(), reach == null ? Set.of() : reach.processorLists(), found.templates());
    }

    /**
     * What generating a structure found: the loot tables it uses, the templates it places and the
     * items it places itself, whether it generated at all, and whether it's worth trying again, as it
     * failed for a reason that may pass.
     */
    private record Found(Set<ResourceLocation> tables, Set<ResourceLocation> templates, Set<ResourceLocation> items, boolean generated,
                         boolean tryAgain) {
    }

    private static void keep(ResourceLocation id, Found found, Map<ResourceLocation, Set<ResourceLocation>> tables,
                             Map<ResourceLocation, Set<ResourceLocation>> templates, Map<ResourceLocation, Set<ResourceLocation>> placed) {
        tables.remove(id);
        templates.remove(id);
        placed.remove(id);
        if (!found.tables().isEmpty()) {
            tables.put(id, found.tables());
        }
        if (!found.templates().isEmpty()) {
            templates.put(id, found.templates());
        }
        if (!found.items().isEmpty()) {
            placed.put(id, found.items());
        }
    }

    /** Reads a structure's pools and generates it. Null if cancelled. */
    private static Found scanOne(MinecraftServer server, Registry<Structure> registry, PoolScan scan, ResourceLocation id, BooleanSupplier cancelled,
                                 BiConsumer<ResourceLocation, CaptureResult> firstViews) {
        // One stretch of work, so the pieces read for its pools are still loaded when it's generated from them.
        return LoadedPieces.during(server, () -> readAndGenerate(server, registry, scan, id, cancelled, firstViews));
    }

    private static Found readAndGenerate(MinecraftServer server, Registry<Structure> registry, PoolScan scan, ResourceLocation id, BooleanSupplier cancelled,
                                         BiConsumer<ResourceLocation, CaptureResult> firstViews) {
        if (cancelled.getAsBoolean()) {
            return null;
        }
        return generate(server, id, pools(registry, scan, id), cancelled, firstViews);
    }

    /**
     * What a structure's template pools can place, or null if it isn't built from pools, or they
     * couldn't be read. Jigsaw structures' pieces can all be read without generating anything,
     * which finds rare pieces too.
     */
    private static PoolScan.Reach pools(Registry<Structure> registry, PoolScan scan, ResourceLocation id) {
        Structure structure = Regs.value(registry, id);
        try {
            return structure == null ? null : scan.scan(structure);
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            JesLog.debug("Reading {}'s pools failed", id, e);
            return null;
        }
    }

    /**
     * Generates a structure for the loot only generating shows. For one without pools
     * ({@code fromPools} null) that is all of it. For one with pools it is what its code sets as it
     * places, on top of what the pools hold. Null if cancelled.
     */
    private static Found generate(MinecraftServer server, ResourceLocation id, PoolScan.Reach fromPools, BooleanSupplier cancelled,
                                  BiConsumer<ResourceLocation, CaptureResult> firstViews) {
        if (cancelled.getAsBoolean()) {
            return null;
        }
        Set<ResourceLocation> found = new TreeSet<>();
        Set<ResourceLocation> placed = new TreeSet<>();
        Set<ResourceLocation> items = new TreeSet<>();
        // One generation still runs for a structure with pools, for loot that code sets as it places.
        if (fromPools != null) {
            found.addAll(fromPools.tables());
            placed.addAll(fromPools.templates());
            items.addAll(fromPools.items());
        }
        // Otherwise keep generating new layouts until enough of them in a row turn up nothing new.
        int layouts = fromPools != null ? 1 : MOST_LAYOUTS;
        boolean generated = false;
        boolean tryAgain = false;
        int quietPieces = 0;
        long quietBlocks = 0;
        for (int i = 0; i < layouts; i++) {
            if (cancelled.getAsBoolean() || !Memory.waitUntilFree(cancelled, () -> JesLog.warnOnce("loot-index-memory",
                    "The loot index is waiting for the server to have more memory free before it generates more structures"))) {
                return null;
            }
            try {
                CaptureResult result = StructureCapture.captureInBackground(server, id, layoutSeed(id, i), cancelled);
                if (result == null) {
                    return null;
                }
                if (!result.succeeded()) {
                    // A structure that already has layouts keeps them instead of being tried again.
                    tryAgain = !generated && result.temporary();
                    break;
                }
                generated = true;
                if (i == 0) {
                    firstViews.accept(id, result);
                }
                int before = found.size() + items.size();
                for (StructureSnapshot.Container c : result.snapshot().containers()) {
                    ResourceLocation table = c.lootTable() == null ? null : ResourceLocation.tryParse(c.lootTable());
                    if (table != null) {
                        found.add(table);
                    }
                    // The template a container came from, for structures placed without pools.
                    if (c.source() != null) {
                        placed.add(c.source().template());
                    }
                }
                // What trial spawners drop when they're beaten, like trial keys.
                for (CompoundTag tag : result.snapshot().blockEntities()) {
                    for (String drop : TrialSpawners.loot(tag)) {
                        ResourceLocation table = ResourceLocation.tryParse(drop);
                        if (table != null) {
                            found.add(table);
                        }
                    }
                    PlacedItems.fromBlockEntity(tag, items);
                }
                // What item frames and armour stands hold, including what structure code put there.
                for (CompoundTag tag : result.snapshot().entities()) {
                    PlacedItems.fromEntity(tag, items);
                }
                // A new placed item counts as something new, as a new loot table does.
                if (i == 0 || found.size() + items.size() > before) {
                    quietPieces = 0;
                    quietBlocks = 0;
                } else {
                    quietPieces += result.snapshot().pieceCount();
                    quietBlocks += result.snapshot().blockCount();
                    if (quietPieces >= QUIET_PIECES || quietBlocks >= QUIET_BLOCKS) {
                        break;
                    }
                }
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                // A broken structure from some mod is left out instead of ending the whole index.
                JesLog.warnOnce("loot-index-structure", "Couldn't find all the loot in {}, so some of it isn't listed. Any more structures like it go to the debug log: {}",
                        id, e.toString());
                JesLog.debug("Indexing {} failed", id, e);
                break;
            }
        }
        return new Found(found, placed, items, generated, tryAgain);
    }

    /** The seed of a structure's layout for the loot index. The first is the one it's shown with. */
    public static long layoutSeed(ResourceLocation id, int layout) {
        long first = StructureCapture.defaultSeed(id);
        return layout < NEXT_SEEDS ? first + layout : first + layout * LAYOUT_STEP;
    }

    /**
     * Every item the server's chest loot tables can give: the tables of the chest type, and any in a
     * chests folder. More than structures place, as it doesn't need the index. Recipe viewers show a
     * waiting row on these items while the index is built. Empty if the tables can't be listed.
     */
    public static Set<ResourceLocation> chestItems(MinecraftServer server) {
        try {
            return JesLog.quietly(() -> {
                Set<ResourceLocation> out = new TreeSet<>();
                for (ResourceLocation id : tableIds(server)) {
                    if (id.getPath().startsWith("chests/") || LootRolls.table(server, id).getParamSet() == LootContextParamSets.CHEST) {
                        out.addAll(itemsIn(server, id, new HashSet<>()));
                    }
                }
                RemovedItems.dropFrom(out);
                return out;
            });
        } catch (RuntimeException | LinkageError e) {
            JesLog.warnOnce("loot-chest-items", "Couldn't list the items chest loot can give, so recipe viewers won't show them: {}", e.toString());
            JesLog.debug("Couldn't list the items chest loot can give", e);
            return Set.of();
        }
    }

    /** Every loot table the server has loaded. */
    public static List<ResourceLocation> tableIds(MinecraftServer server) {
        //? if >=26.1 {
        /*return server.reloadableRegistries().lookup().lookupOrThrow(Registries.LOOT_TABLE).listElementIds().map(Ids::of).toList();
        *///?} else if >=1.21 {
        /*return List.copyOf(server.reloadableRegistries().getKeys(Registries.LOOT_TABLE));
        *///?} else {
        return List.copyOf(server.getLootData().getKeys(LootDataType.TABLE));
        //?}
    }

    /**
     * Every item a table can ever give, found by reading the table instead of rolling it. What loot
     * modifiers add only shows when it's rolled.
     */
    public static Set<ResourceLocation> itemsIn(MinecraftServer server, ResourceLocation tableId, Set<ResourceLocation> seen) {
        Set<ResourceLocation> out = new TreeSet<>();
        if (!seen.add(tableId)) {
            return out;
        }
        try {
            JsonElement json = json(server, tableId);
            if (json != null) {
                walk(server, json, out, seen);
            }
        } catch (RuntimeException e) {
            JesLog.warnOnce("loot-table-unreadable", "Couldn't read the loot table {}, so its items aren't listed. Any more tables like it go to the debug log: {}",
                    tableId, e.toString());
            JesLog.debug("Couldn't read loot table {}", tableId, e);
        }
        return out;
    }

    /**
     * The potions and named enchanted books a table can give ({@link ItemKinds}), by item, read from the
     * table and the tables it rolls in turn: each potion a set_potion, or its data, gives a potion,
     * splash or lingering potion or tipped arrow, and each enchantment a book is given by name. Read for
     * the recipe viewers, which list each potion and book on its own, so a looked-up one finds its
     * structures. A book with any random enchantment names none, and is left as a plain book: a lookup
     * of one enchantment would list every such structure, each at about 1% (Finn, 20 November 2026).
     * What loot modifiers add only shows when a table is rolled, and isn't here.
     */
    public static Map<ResourceLocation, Set<String>> kindsIn(MinecraftServer server, ResourceLocation tableId) {
        Map<ResourceLocation, Set<String>> out = new TreeMap<>();
        try {
            Set<ResourceLocation> seen = new HashSet<>();
            seen.add(tableId);
            JsonElement json = json(server, tableId);
            if (json instanceof JsonObject table) {
                kinds(server, LootFormat.forEditing(table), List.of(), out, seen);
            }
        } catch (RuntimeException e) {
            JesLog.debug("Couldn't read which potions and books loot table {} gives", tableId, e);
        }
        return out;
    }

    /** Whether an alternatives, group or sequence entry's functions run on what its children give, as from 26.3. */
    //? if >=26.3 {
    /*private static final boolean GROUPS_RUN_FUNCTIONS = true;
    *///?} else {
    private static final boolean GROUPS_RUN_FUNCTIONS = false;
    //?}

    /** A table's kinds, with {@code outer} the functions of what rolled it, which run after its own. */
    private static void kinds(MinecraftServer server, JsonObject table, List<JsonObject> outer, Map<ResourceLocation, Set<String>> out,
                              Set<ResourceLocation> seen) {
        List<JsonObject> tableFunctions = withFunctions(outer, table);
        for (JsonElement pool : list(table.get("pools"))) {
            if (pool instanceof JsonObject p) {
                List<JsonObject> functions = withFunctions(tableFunctions, p);
                for (JsonElement entry : list(p.get("entries"))) {
                    entryKinds(server, entry, functions, out, seen);
                }
            }
        }
    }

    private static void entryKinds(MinecraftServer server, JsonElement json, List<JsonObject> outer, Map<ResourceLocation, Set<String>> out,
                                   Set<ResourceLocation> seen) {
        if (!(json instanceof JsonObject entry)) {
            return;
        }
        ResourceLocation type = idAt(entry, "type");
        String kind = type == null ? "" : type.getPath();
        List<JsonObject> functions = withFunctions(outer, entry);
        switch (kind) {
            case "item" -> {
                ResourceLocation name = idAt(entry, "name");
                if (name != null) {
                    itemKinds(server, name, functions, out);
                }
            }
            case "loot_table" -> {
                // A table within a table is its id, under value from 1.20.5 and name before, or the table itself.
                if (entry.get("value") instanceof JsonObject inline) {
                    kinds(server, inline, functions, out, seen);
                    return;
                }
                ResourceLocation name = entry.has("value") ? idAt(entry, "value") : idAt(entry, "name");
                if (name != null && seen.add(name) && json(server, name) instanceof JsonObject nested) {
                    kinds(server, LootFormat.forEditing(nested), functions, out, seen);
                }
            }
            // From 26.3 their own functions run on what their children give; before, they have none.
            case "alternatives", "group", "sequence" -> list(entry.get("children"))
                    .forEach(child -> entryKinds(server, child, GROUPS_RUN_FUNCTIONS ? functions : outer, out, seen));
            default -> {
            }
        }
    }

    /** The potions or named books an item entry gives, through the functions that run on it. */
    private static void itemKinds(MinecraftServer server, ResourceLocation name, List<JsonObject> functions, Map<ResourceLocation, Set<String>> out) {
        Item item = Regs.value(BuiltInRegistries.ITEM, name);
        boolean potion = ItemKinds.carriesPotion(item);
        boolean book = item == Items.BOOK || item == Items.ENCHANTED_BOOK;
        if (!potion && !book) {
            return;
        }
        Set<String> kinds = new TreeSet<>();
        for (JsonObject function : functions) {
            ResourceLocation kind = idAt(function, "function");
            if (kind == null || !kind.getNamespace().equals("minecraft")) {
                continue;
            }
            switch (kind.getPath()) {
                case "set_potion" -> {
                    ResourceLocation id = idAt(function, "id");
                    if (potion && id != null) {
                        kinds.add(ItemKinds.POTION + id);
                    }
                }
                //? if >=1.21 {
                /*case "set_components" -> {
                    // A potion given as data: its contents are the potion's id, or have it under potion.
                    if (potion && function.get("components") instanceof JsonObject components) {
                        JsonElement contents = components.get("minecraft:potion_contents");
                        ResourceLocation id = contents == null ? null : contents.isJsonPrimitive() ? ResourceLocation.tryParse(contents.getAsString())
                                : contents instanceof JsonObject object ? idAt(object, "potion") : null;
                        if (id != null) {
                            kinds.add(ItemKinds.POTION + id);
                        }
                    }
                }
                *///?} else {
                case "set_nbt" -> {
                    // A potion given as NBT: its Potion tag.
                    if (potion && function.has("tag") && function.get("tag").isJsonPrimitive()) {
                        try {
                            CompoundTag tag = TagParser.parseTag(function.get("tag").getAsString());
                            ResourceLocation id = tag.contains("Potion") ? ResourceLocation.tryParse(tag.getString("Potion")) : null;
                            if (id != null) {
                                kinds.add(ItemKinds.POTION + id);
                            }
                        } catch (CommandSyntaxException e) {
                            JesLog.debug("Couldn't read the NBT a loot table gives a potion", e);
                        }
                    }
                }
                //?}
                case "enchant_randomly", "set_enchantments" -> {
                    if (book) {
                        named(function).forEach(id -> kinds.add(ItemKinds.ENCHANTMENT + id));
                    }
                }
                default -> {
                }
            }
        }
        if (!kinds.isEmpty()) {
            // A book given an enchantment comes out an enchanted book.
            out.computeIfAbsent(book ? BuiltInRegistries.ITEM.getKey(Items.ENCHANTED_BOOK) : name, id -> new TreeSet<>()).addAll(kinds);
        }
    }

    /** The most enchantments a random one is picked from for its book to count as named, like trial chambers' Breach or Density. */
    private static final int MOST_NAMED = 8;

    /**
     * The enchantments set_enchantments or enchant_randomly names: set_enchantments' own, and the ones
     * enchant_randomly picks from when it lists a few by id. None when it picks from a tag or from
     * every enchantment.
     */
    private static Set<ResourceLocation> named(JsonObject function) {
        Set<ResourceLocation> out = new TreeSet<>();
        if (function.get("enchantments") instanceof JsonObject given) {
            // set_enchantments: each enchantment with its level.
            given.keySet().forEach(id -> {
                ResourceLocation parsed = ResourceLocation.tryParse(id);
                if (parsed != null) {
                    out.add(parsed);
                }
            });
            return out;
        }
        // enchant_randomly: its options from 1.21, a list of enchantments before.
        JsonElement options = function.has("options") ? function.get("options") : function.get("enchantments");
        List<JsonElement> listed = list(options);
        if (listed.isEmpty() || listed.size() > MOST_NAMED) {
            return out;
        }
        for (JsonElement option : listed) {
            String id = option.isJsonPrimitive() ? option.getAsString() : "#";
            ResourceLocation parsed = id.startsWith("#") ? null : ResourceLocation.tryParse(id);
            if (parsed == null) {
                return Set.of();
            }
            out.add(parsed);
        }
        return out;
    }

    /** The holder's own functions followed by {@code outer}, as its own run first. */
    private static List<JsonObject> withFunctions(List<JsonObject> outer, JsonObject holder) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement function : list(holder.get("functions"))) {
            if (function instanceof JsonObject f) {
                out.add(f);
            }
        }
        out.addAll(outer);
        return out;
    }

    /** One element as a list of it, a list as itself, nothing as none. */
    private static List<JsonElement> list(JsonElement json) {
        if (json == null) {
            return List.of();
        }
        List<JsonElement> out = new ArrayList<>();
        if (json instanceof JsonArray array) {
            array.forEach(out::add);
        } else {
            out.add(json);
        }
        return out;
    }

    /**
     * A hash of the loaded table, which its rolls are kept under, so they're made again once it
     * changes. The same for every table that can't be read.
     *
     * <p>The game writes some of a table's maps out in an order that changes from one start to the
     * next, like set_enchantments' enchantments (keyed by object identity on 1.20.1, and copied with
     * Map.copyOf, whose order is salted at each start, on 1.21), so the hash is of the table with
     * every object's keys in order ({@link #hashOf}). Known limit: copy_state keeps its block
     * properties in a set, written out as an array in the set's order, which can also change between
     * starts. It needs a block state, so chest loot, which the index rolls, doesn't use it.
     *
     * <p>A table names the tables it nests and the item tags it gives without what's in them, so what
     * they hold now goes into the hash as well: each nested table's own hash and each tag's items. A
     * table that pulls in neither hashes as the table alone.
     */
    public static String tableHash(MinecraftServer server, ResourceLocation tableId) {
        return tableHash(server, tableId, new HashMap<>(), new HashSet<>());
    }

    /** {@link #tableHash}, with the hashes worked out so far in {@code done}, and the tables being hashed, which a loop leads back to, in {@code open}. */
    private static String tableHash(MinecraftServer server, ResourceLocation tableId, Map<ResourceLocation, String> done, Set<ResourceLocation> open) {
        String known = done.get(tableId);
        if (known != null) {
            return known;
        }
        String hash;
        try {
            JsonElement json = json(server, tableId);
            if (json == null) {
                hash = "";
            } else {
                open.add(tableId);
                StringBuilder pulledIn = new StringBuilder();
                pulledIn(server, json, pulledIn, done, open);
                open.remove(tableId);
                hash = pulledIn.isEmpty() ? hashOf(json) : Hashing.murmur3_128().hashString(hashOf(json) + pulledIn, StandardCharsets.UTF_8).toString();
            }
        } catch (RuntimeException e) {
            hash = "";
        }
        done.put(tableId, hash);
        return hash;
    }

    /** Adds what each table nested in {@code json}, and each item tag it gives, holds now to {@code out}, in the table's order. */
    private static void pulledIn(MinecraftServer server, JsonElement json, StringBuilder out, Map<ResourceLocation, String> done, Set<ResourceLocation> open) {
        if (json instanceof JsonArray array) {
            array.forEach(e -> pulledIn(server, e, out, done, open));
            return;
        }
        if (!(json instanceof JsonObject object)) {
            return;
        }
        String type = typeOf(object);
        ResourceLocation name = named(object, type);
        if (name != null && isNestedTable(type)) {
            // A table within itself is named alone, as the game won't roll it.
            out.append("|table ").append(name).append('=').append(open.contains(name) ? "" : tableHash(server, name, done, open));
        } else if (name != null && isTag(type)) {
            out.append("|tag ").append(name).append('=');
            new TreeSet<>(tagItems(name)).forEach(item -> out.append(item).append(','));
        }
        for (Map.Entry<String, JsonElement> e : object.entrySet()) {
            pulledIn(server, e.getValue(), out, done, open);
        }
    }

    private static String typeOf(JsonObject object) {
        return object.has("type") && object.get("type").isJsonPrimitive() ? object.get("type").getAsString() : "";
    }

    private static boolean isNestedTable(String type) {
        return type.equals("minecraft:loot_table") || type.equals("loot_table");
    }

    private static boolean isTag(String type) {
        return type.equals("minecraft:tag") || type.equals("tag");
    }

    /**
     * What an entry names, in any build's shape: an item entry's item, a nested table's id, or a tag
     * entry's tag. From 1.20.5 a nested table is under value, as its id or the table itself, and from
     * 26.3 a tag entry's tag is under items, with a "#". Null for none, or for a table given whole.
     */
    private static ResourceLocation named(JsonObject object, String type) {
        ResourceLocation name = idAt(object, "name");
        if (name == null && isNestedTable(type)) {
            name = idAt(object, "value");
        }
        if (name == null && isTag(type) && object.has("items")) {
            JsonElement items = object.get("items");
            for (JsonElement item : items instanceof JsonArray list ? list : List.of(items)) {
                String id = item.isJsonPrimitive() ? item.getAsString() : "";
                if (id.startsWith("#")) {
                    return ResourceLocation.tryParse(id.substring(1));
                }
            }
        }
        return name;
    }

    /** The items in an item tag as it's loaded now. */
    private static List<ResourceLocation> tagItems(ResourceLocation tag) {
        List<ResourceLocation> out = new ArrayList<>();
        for (Holder<Item> item : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, tag))) {
            item.unwrapKey().ifPresent(key -> out.add(Ids.of(key)));
        }
        return out;
    }

    /**
     * A hash of a loot table written out as JSON, the same whatever order its objects' keys are in.
     * Arrays keep their order, which means something in a loot table: alternatives and sequences
     * pick in order, and functions run in order.
     */
    public static String hashOf(JsonElement json) {
        return Hashing.murmur3_128().hashString(keysInOrder(json).toString(), StandardCharsets.UTF_8).toString();
    }

    /** {@code json} with every object's keys in order, at every depth. */
    private static JsonElement keysInOrder(JsonElement json) {
        if (json instanceof JsonObject object) {
            TreeMap<String, JsonElement> keys = new TreeMap<>();
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                keys.put(entry.getKey(), entry.getValue());
            }
            JsonObject out = new JsonObject();
            keys.forEach((key, value) -> out.add(key, keysInOrder(value)));
            return out;
        }
        if (json instanceof JsonArray array) {
            JsonArray out = new JsonArray();
            array.forEach(element -> out.add(keysInOrder(element)));
            return out;
        }
        return json;
    }

    /** The loaded table written out as JSON, or null if there's no such table. */
    static JsonElement json(MinecraftServer server, ResourceLocation tableId) {
        LootTable table = LootRolls.table(server, tableId);
        if (table == LootTable.EMPTY) {
            return null;
        }
        //? if >=1.21 {
        /*return LootTable.DIRECT_CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, server.registryAccess()), table).getOrThrow();
        *///?} else {
        return LootDataType.TABLE.parser().toJsonTree(table);
        //?}
    }

    private static void walk(MinecraftServer server, JsonElement json, Set<ResourceLocation> out, Set<ResourceLocation> seen) {
        if (json instanceof JsonArray array) {
            array.forEach(e -> walk(server, e, out, seen));
            return;
        }
        if (!(json instanceof JsonObject object)) {
            return;
        }
        String type = typeOf(object);
        // A table given whole within a table is walked below.
        ResourceLocation name = named(object, type);
        // From 26.3 a tag entry's items without a "#" are items, and there can be a list of those.
        if (idAt(object, "name") == null && isTag(type) && object.has("items")) {
            JsonElement items = object.get("items");
            for (JsonElement item : items instanceof JsonArray list ? list : List.of(items)) {
                String id = item.isJsonPrimitive() ? item.getAsString() : "";
                ResourceLocation parsed = id.startsWith("#") ? null : ResourceLocation.tryParse(id);
                if (parsed != null) {
                    out.add(parsed);
                }
            }
        }
        if (name != null) {
            switch (type) {
                case "minecraft:item", "item" -> {
                    // From 26.3 an entry's functions are its modifier.
                    JsonElement functions = object.has("functions") ? object.get("functions") : object.get("modifier");
                    String text = functions == null ? "" : functions.toString();
                    // Whether every item the entry gives is turned into the other one listed here.
                    boolean turned = false;
                    if (name.equals(Ids.parse("book")) && text.contains("enchant")) {
                        out.add(Ids.parse("enchanted_book"));
                        turned = alwaysRuns(functions, ENCHANTING);
                    }
                    //? if <26.3 {
                    // An exploration map turns a plain map into a filled one. From 26.3 it draws on the entry's own item.
                    if (name.equals(Ids.parse("map")) && text.contains("exploration_map")) {
                        out.add(Ids.parse("filled_map"));
                        turned = alwaysRuns(functions, List.of("exploration_map"));
                    }
                    //?}
                    if (!turned) {
                        out.add(name);
                    }
                }
                case "minecraft:tag", "tag" -> out.addAll(tagItems(name));
                case "minecraft:loot_table", "loot_table" -> out.addAll(itemsIn(server, name, seen));
                default -> {
                }
            }
        }
        for (Map.Entry<String, JsonElement> e : object.entrySet()) {
            walk(server, e.getValue(), out, seen);
        }
    }

    /**
     * Whether one of an entry's functions is one of the game's own of these kinds and has no
     * condition, so every item the entry gives goes through it.
     */
    private static boolean alwaysRuns(JsonElement functions, List<String> kinds) {
        if (functions == null) {
            return false;
        }
        for (JsonElement function : functions instanceof JsonArray list ? list : List.of(functions)) {
            if (!(function instanceof JsonObject f)) {
                continue;
            }
            // From 26.3 a function's kind is its type, and it has one condition rather than a list.
            JsonElement conditions = f.has("conditions") ? f.get("conditions") : f.get("condition");
            ResourceLocation kind = idAt(f, f.has("function") ? "function" : "type");
            if ((conditions == null || conditions instanceof JsonArray none && none.isEmpty())
                    && kind != null && kind.getNamespace().equals("minecraft") && kinds.contains(kind.getPath())) {
                return true;
            }
        }
        return false;
    }

    private static ResourceLocation idAt(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? ResourceLocation.tryParse(object.get(key).getAsString()) : null;
    }
}
