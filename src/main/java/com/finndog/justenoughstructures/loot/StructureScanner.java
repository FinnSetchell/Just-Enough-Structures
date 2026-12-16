package com.finndog.justenoughstructures.loot;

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
import java.util.ArrayList;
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
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * The slow half of the loot index: generates every structure, and reads its template pools where it has
 * them, into a {@link StructureScan}. One is made for each scan, on the index's thread.
 */
public final class StructureScanner {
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

    private final MinecraftServer server;
    private final Registry<Structure> registry;
    private final PoolScan pieces;
    private final ScanParts partsOf;
    private final Map<ResourceLocation, String> patches;
    private final BooleanSupplier cancelled;
    private final AtomicInteger failed;
    private final BiConsumer<ResourceLocation, CaptureResult> firstViews;
    private final Map<ResourceLocation, StructureScan.Entry> entries = new TreeMap<>();
    private final Set<ResourceLocation> retry = new TreeSet<>();

    private StructureScanner(MinecraftServer server, Map<ResourceLocation, String> patches, BooleanSupplier cancelled, AtomicInteger failed,
                             BiConsumer<ResourceLocation, CaptureResult> firstViews) {
        this.server = server;
        this.registry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        this.pieces = new PoolScan(server);
        this.partsOf = new ScanParts(server);
        this.patches = patches;
        this.cancelled = cancelled;
        this.failed = failed;
        this.firstViews = firstViews;
    }

    /**
     * Generates each structure, and reads its template pools where it has them, for the loot tables it
     * uses and the templates it can place. Null if cancelled. Structures that couldn't be generated are
     * counted in {@code failed}, except those that may work another time, which the scan keeps to try
     * again. {@code progress} counts finished structures, so those with pools only count once they've
     * been generated.
     */
    public static StructureScan scan(MinecraftServer server, List<ResourceLocation> ids, IntConsumer progress, BooleanSupplier cancelled,
                                     AtomicInteger failed) {
        return scan(server, ids, progress, cancelled, failed, (id, firstView) -> {
        }, early -> {
        }, sofar -> {
        });
    }

    /**
     * The same, handing each structure's first view, made with its first seed, to {@code firstViews} as
     * it goes, and handing {@code early} the partial scan once the quick part is done: every structure's
     * pools read, before anything is generated. That is most of the loot, long before the structures
     * without pools are generated, and those with pools for what their code adds as it places them.
     * {@code sofar} gets the scan so far about once a minute after that, while structures are generated.
     * Both list the structures still to generate as ones to try again, so a copy kept on disk is gone on
     * with by {@link #update} if the build is cut short.
     */
    public static StructureScan scan(MinecraftServer server, List<ResourceLocation> ids, IntConsumer progress, BooleanSupplier cancelled,
                                     AtomicInteger failed, BiConsumer<ResourceLocation, CaptureResult> firstViews, Consumer<StructureScan> early,
                                     Consumer<StructureScan> sofar) {
        // Current block, container and spawner patches, which templates load with.
        Map<ResourceLocation, String> patches = templatePatches();
        // Reading other mods' pieces and loot tables can make vanilla complain on this thread.
        return JesLog.quietly(() -> new StructureScanner(server, patches, cancelled, failed, firstViews).scan(ids, progress, early, sofar));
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
        Map<ResourceLocation, StructureScan.Entry> entries = new TreeMap<>(base.entries());
        entries.keySet().removeAll(affected);
        entries.putAll(part.entries());
        JesLog.debug("Generated {} of {} structures again for what was changed in {}, {} tried again and {} made from something that has changed",
                affected.size(), base.templates().size(), changed, base.retry(), stale.size());
        return new StructureScan(entries, now, part.retry(), base.rolled(), base.rolledUnder());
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

    private StructureScan scan(List<ResourceLocation> ids, IntConsumer progress, Consumer<StructureScan> early, Consumer<StructureScan> sofar) {
        int done = 0;
        // First what's found without generating anything: every structure's pools are read, and what
        // vanilla's structures without pools name in their code is known. That is most of the loot,
        // and it goes out at once as the early index.
        Map<ResourceLocation, PoolScan.Reach> pooled = new LinkedHashMap<>();
        Map<ResourceLocation, PoolScan.Reach> toGenerate = new LinkedHashMap<>();
        // The pieces are read first, on several threads, as the first index has to reach players as EMI first loads.
        pieces.readPieces(READERS, cancelled);
        for (ResourceLocation id : ids) {
            if (cancelled.getAsBoolean()) {
                return null;
            }
            PoolScan.Reach reach = LoadedPieces.during(server, () -> pools(id));
            if (reach != null) {
                pooled.put(id, reach);
                keep(id, new StructureScan.Entry(new TreeSet<>(reach.tables()), new TreeSet<>(reach.templates()), new TreeSet<>(reach.items()), Map.of()));
            } else {
                KnownLoot.Known known = KnownLoot.of(registry, id);
                if (known != null) {
                    keep(id, new StructureScan.Entry(new TreeSet<>(known.tables()), Set.of(), new TreeSet<>(known.placed()), Map.of()));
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
        early.accept(soFar(toGenerate.keySet()));
        Set<ResourceLocation> left = new LinkedHashSet<>(toGenerate.keySet());
        long saved = System.nanoTime();
        for (Map.Entry<ResourceLocation, PoolScan.Reach> entry : toGenerate.entrySet()) {
            ResourceLocation id = entry.getKey();
            Found found = LoadedPieces.during(server, () -> generate(id, entry.getValue()));
            if (found == null) {
                return null;
            }
            if (found.tryAgain()) {
                // Without its parts, as it's generated again anyway.
                keep(id, found.entry(Map.of()));
                retry.add(id);
            } else {
                finish(id, entry.getValue(), found);
            }
            left.remove(id);
            progress.accept(++done);
            if (!left.isEmpty() && System.nanoTime() - saved >= soFarEveryNanos) {
                sofar.accept(soFar(left));
                saved = System.nanoTime();
            }
        }
        // Those that failed for a temporary reason get one more try. Any that fail that way again
        // are kept to try another time.
        for (ResourceLocation id : List.copyOf(retry)) {
            // One stretch of work, so the pieces read for its pools are still loaded when it's generated from them.
            Found again = LoadedPieces.during(server, () -> cancelled.getAsBoolean() ? null : generate(id, pools(id)));
            if (again == null) {
                return null;
            }
            if (!again.tryAgain()) {
                retry.remove(id);
                finish(id, pooled.get(id), again);
            }
        }
        return new StructureScan(entries, patches, retry, Map.of(), "");
    }

    /** The scan so far, with the structures still to generate ({@code left}) among those to try again. */
    private StructureScan soFar(Set<ResourceLocation> left) {
        Set<ResourceLocation> again = new TreeSet<>(retry);
        again.addAll(left);
        return new StructureScan(new TreeMap<>(entries), patches, again, Map.of(), "");
    }

    /**
     * Keeps what generating a structure found, with what it was made from: the pools and processor lists
     * it reaches, if any, and the templates it places.
     */
    private void finish(ResourceLocation id, PoolScan.Reach reach, Found found) {
        keep(id, found.entry(partsOf.of(id, reach == null ? Set.of() : reach.pools(), reach == null ? Set.of() : reach.processorLists(), found.templates())));
        if (!found.generated()) {
            failed.incrementAndGet();
        }
    }

    private void keep(ResourceLocation id, StructureScan.Entry entry) {
        if (entry.isEmpty()) {
            entries.remove(id);
        } else {
            entries.put(id, entry);
        }
    }

    /**
     * What generating a structure found: the loot tables it uses, the templates it places and the
     * items it places itself, whether it generated at all, and whether it's worth trying again, as it
     * failed for a reason that may pass.
     */
    private record Found(Set<ResourceLocation> tables, Set<ResourceLocation> templates, Set<ResourceLocation> items, boolean generated,
                         boolean tryAgain) {
        StructureScan.Entry entry(Map<String, String> parts) {
            return new StructureScan.Entry(tables, templates, items, parts);
        }
    }

    /**
     * What a structure's template pools can place, or null if it isn't built from pools, or they
     * couldn't be read. Jigsaw structures' pieces can all be read without generating anything,
     * which finds rare pieces too.
     */
    private PoolScan.Reach pools(ResourceLocation id) {
        Structure structure = Regs.value(registry, id);
        try {
            return structure == null ? null : pieces.scan(structure);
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
    private Found generate(ResourceLocation id, PoolScan.Reach fromPools) {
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
                // Every piece's template, those code places too, for what Pack tools lists under the structure.
                placed.addAll(result.snapshot().templates());
                int before = found.size() + items.size();
                for (StructureSnapshot.Container c : result.snapshot().containers()) {
                    ResourceLocation table = c.lootTable() == null ? null : ResourceLocation.tryParse(c.lootTable());
                    if (table != null) {
                        found.add(table);
                    }
                    // The template a container came from, which may have been placed outside the pieces.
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
}
