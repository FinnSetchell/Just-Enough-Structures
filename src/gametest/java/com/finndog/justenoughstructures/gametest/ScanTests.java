package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.loot.KnownLoot;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.loot.StructureScanner;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * The loot index's scan of the structures, which goes through them twice: first what is found
 * without generating anything, handed over early so players have most of the loot at once, then
 * every structure generated.
 */
public final class ScanTests {
    private ScanTests() {
    }

    /**
     * The scan handed over early comes before anything is generated: it holds what template pools
     * show and what's known of vanilla's structures without pools, never anything the finished scan
     * doesn't, and the finished scan is what each structure gives when it's scanned on its own.
     */
    public static void earlyScanIsPartOfTheFinishedOne(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        // Two built from template pools, and two that aren't.
        ResourceLocation outpost = Ids.parse("pillager_outpost");
        ResourceLocation village = Ids.parse("village_plains");
        ResourceLocation pyramid = Ids.parse("desert_pyramid");
        ResourceLocation shipwreck = Ids.parse("shipwreck");
        List<ResourceLocation> ids = List.of(outpost, pyramid, village, shipwreck);

        StructureScan[] early = new StructureScan[1];
        List<Integer> progress = new ArrayList<>();
        List<Integer> doneWhenEarly = new ArrayList<>();
        List<ResourceLocation> generated = new ArrayList<>();
        List<Integer> generatedWhenEarly = new ArrayList<>();
        StructureScan finished = StructureScanner.scan(server, ids, progress::add, () -> false, new AtomicInteger(), (id, firstView) -> generated.add(id), scan -> {
            early[0] = scan;
            doneWhenEarly.add(progress.size());
            generatedWhenEarly.add(generated.size());
        }, sofar -> {
        });
        helper.assertTrue(finished != null, "the scan was cancelled");
        // Every one of them is generated after the early scan, once each for its first view: those without pools first.
        helper.assertTrue(generated.equals(List.of(pyramid, shipwreck, outpost, village)), "the structures were generated in the order " + generated);
        helper.assertTrue(early[0] != null && doneWhenEarly.size() == 1, "the scan was handed over early " + doneWhenEarly.size() + " times");
        helper.assertTrue(generatedWhenEarly.get(0) == 0 && doneWhenEarly.get(0) == 0,
                generatedWhenEarly.get(0) + " structures were generated, and " + doneWhenEarly.get(0) + " counted as done, when the scan was handed over early");
        helper.assertTrue(progress.equals(List.of(1, 2, 3, 4)), "progress went " + progress);

        for (ResourceLocation id : ids) {
            Set<ResourceLocation> soon = early[0].tables().getOrDefault(id, Set.of());
            Set<ResourceLocation> last = finished.tables().getOrDefault(id, Set.of());
            helper.assertTrue(!last.isEmpty(), id + " has no loot in the finished scan");
            helper.assertTrue(last.containsAll(soon), id + " had loot early that the finished scan doesn't: " + soon + " against " + last);
            helper.assertTrue(finished.templates().getOrDefault(id, Set.of()).containsAll(early[0].templates().getOrDefault(id, Set.of())),
                    id + " had templates early that the finished scan doesn't");
        }
        for (ResourceLocation id : List.of(pyramid, shipwreck)) {
            helper.assertTrue(early[0].tables().get(id) != null && early[0].tables().get(id).equals(finished.tables().get(id)),
                    id + "'s known loot isn't what generating it finds: " + early[0].tables().get(id) + " then " + finished.tables().get(id));
        }
        for (ResourceLocation id : List.of(outpost, village)) {
            helper.assertTrue(!early[0].tables().getOrDefault(id, Set.of()).isEmpty(), id + "'s pools showed no loot early");
            helper.assertTrue(!early[0].templates().getOrDefault(id, Set.of()).isEmpty(), id + "'s pools showed no templates early");
        }
        // All four are still to generate, so a copy of the early scan kept from a build cut short has them to try again.
        helper.assertTrue(early[0].retry().containsAll(ids), "the early scan lists " + early[0].retry() + " to try again, not all four still to generate");
        // The early scan is a copy: the finished one's later changes didn't reach into it.
        helper.assertTrue(early[0].entries() != finished.entries(), "the early scan shares its maps with the finished one");

        // Going through them in two passes gives each structure what scanning it on its own does.
        for (ResourceLocation id : ids) {
            StructureScan alone = StructureScanner.scan(server, List.of(id), done -> {
            }, () -> false, new AtomicInteger());
            helper.assertTrue(alone.tables().get(id).equals(finished.tables().get(id)),
                    id + " on its own has " + alone.tables().get(id) + ", in the scan of all four " + finished.tables().get(id));
            helper.assertTrue(alone.templates().getOrDefault(id, Set.of()).equals(finished.templates().getOrDefault(id, Set.of())),
                    id + " on its own places " + alone.templates().get(id) + ", in the scan of all four " + finished.templates().get(id));
        }
        helper.succeed();
    }

    /**
     * What the first loot index knows of vanilla's structures without pools is what generating them
     * for the index finds, on this build: their loot tables, and the items they place themselves.
     */
    public static void knownLootIsWhatGeneratingFinds(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Registry<Structure> registry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        List<ResourceLocation> ids = new ArrayList<>();
        for (ResourceLocation id : new TreeSet<>(KnownLoot.listed())) {
            if (KnownLoot.of(registry, id) != null) {
                ids.add(id);
            }
        }
        helper.assertTrue(ids.size() >= 15, "only " + ids.size() + " of the known vanilla structures are here as vanilla's: " + ids);
        StructureScan scan = StructureScanner.scan(server, ids, done -> {
        }, () -> false, new AtomicInteger());
        helper.assertTrue(scan != null, "the scan was cancelled");
        List<String> wrong = new ArrayList<>();
        for (ResourceLocation id : ids) {
            KnownLoot.Known known = KnownLoot.of(registry, id);
            Set<ResourceLocation> tables = scan.tables().getOrDefault(id, Set.of());
            Set<ResourceLocation> placed = scan.placed().getOrDefault(id, Set.of());
            if (!tables.equals(known.tables()) || !placed.equals(known.placed())) {
                wrong.add(id + " gives tables " + new TreeSet<>(tables) + " and places " + new TreeSet<>(placed));
            }
        }
        helper.assertTrue(wrong.isEmpty(), "what's known isn't what generating finds: " + String.join("; ", wrong));
        helper.succeed();
    }

    /**
     * A structure without pools can place a part only now and then, like the igloo's basement, which
     * holds the igloo's one chest and comes with about one igloo in two. The index still finds the
     * chest, so Found in lists the igloo for what the chest gives. Built twice, the index comes out
     * the same.
     */
    public static void partsPlacedNowAndThenAreIndexed(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation igloo = Ids.parse("igloo");
        ResourceLocation chest = Ids.parse("chests/igloo_chest");
        LootIndex index = LootIndex.build(server, List.of(igloo), done -> {
        }, () -> false);
        helper.assertTrue(index != null, "the index was cancelled");
        Set<ResourceLocation> tables = index.tablesByStructure().getOrDefault(igloo, Set.of());
        helper.assertTrue(tables.contains(chest), "the igloo's basement chest isn't in the loot index, which has " + tables + " for the igloo");
        helper.assertTrue(index.itemsByTable().getOrDefault(chest, Set.of()).contains(Ids.parse("golden_apple")),
                "the igloo chest's golden apple isn't in the loot index");
        LootIndex again = LootIndex.build(server, List.of(igloo), done -> {
        }, () -> false);
        helper.assertTrue(again != null && again.tablesByStructure().equals(index.tablesByStructure()),
                "the igloo's loot came out different the second time: " + index.tablesByStructure() + " then " + (again == null ? null : again.tablesByStructure()));
        helper.succeed();
    }

    /**
     * The scan knows which structure each piece belongs to, for Pack tools to list a piece's changes
     * under it. The igloo has no pools: its code places its pieces, and its basement, with the chest,
     * now and then. All three are the igloo's, though its chest is put there by code.
     */
    public static void piecesPlacedByCodeBelongToTheirStructure(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation igloo = Ids.parse("igloo");
        StructureScan scan = StructureScanner.scan(server, List.of(igloo), done -> {
        }, () -> false, new AtomicInteger(), (id, firstView) -> {
        }, early -> {
        }, sofar -> {
        });
        helper.assertTrue(scan != null, "the scan was cancelled");
        List<ResourceLocation> pieces = List.of(Ids.parse("igloo/top"), Ids.parse("igloo/middle"), Ids.parse("igloo/bottom"));
        Map<ResourceLocation, List<ResourceLocation>> using = scan.structuresUsing(pieces);
        helper.assertTrue(pieces.stream().allMatch(piece -> using.get(piece).equals(List.of(igloo))), "the structures using the igloo's pieces came out as " + using);
        helper.succeed();
    }

    /** The trial chambers' spawner rooms, each picked through one of the structure's pool aliases. */
    private static final List<String> SPAWNER_ROOMS = List.of("breeze/breeze", "melee/husk", "melee/spider", "melee/zombie",
            "ranged/poison_skeleton", "ranged/skeleton", "ranged/stray", "slow_ranged/poison_skeleton", "slow_ranged/skeleton",
            "slow_ranged/stray", "small_melee/baby_zombie", "small_melee/cave_spider", "small_melee/silverfish", "small_melee/slime");

    /**
     * Trial chambers pick their spawner rooms through pool aliases, a different set for each one. The
     * scan follows every alias to all the pools it can stand for, so it knows all fourteen rooms, not
     * only those the layout it generated picked, and the loot their trial spawners drop is in the index.
     */
    public static void piecesBehindPoolAliasesAreScanned(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation chambers = Ids.parse("trial_chambers");
        StructureScan scan = StructureScanner.scan(server, List.of(chambers), done -> {
        }, () -> false, new AtomicInteger());
        helper.assertTrue(scan != null, "the scan was cancelled");
        Set<ResourceLocation> templates = scan.templates().getOrDefault(chambers, Set.of());
        List<String> missing = new ArrayList<>();
        for (String room : SPAWNER_ROOMS) {
            if (!templates.contains(Ids.parse("trial_chambers/spawner/" + room))) {
                missing.add(room);
            }
        }
        helper.assertTrue(missing.isEmpty(), "the scan of the trial chambers misses " + missing.size() + " of their " + SPAWNER_ROOMS.size()
                + " spawner rooms: " + missing);
        Set<ResourceLocation> tables = scan.tables().getOrDefault(chambers, Set.of());
        Set<String> dropped = new TreeSet<>();
        for (String room : SPAWNER_ROOMS) {
            StructureTemplate template = server.getStructureManager().get(Ids.parse("trial_chambers/spawner/" + room)).orElseThrow();
            for (StructureTemplate.StructureBlockInfo info : ((StructureTemplateAccessor) template).justenoughstructures$palettes().get(0).blocks()) {
                if (info.nbt() != null && TrialSpawners.is(info.state())) {
                    dropped.addAll(TrialSpawners.lootOf(info.nbt(), server.getResourceManager()));
                }
            }
        }
        helper.assertTrue(!dropped.isEmpty(), "the spawner rooms' trial spawners drop nothing");
        List<String> lost = dropped.stream().filter(table -> !tables.contains(ResourceLocation.tryParse(table))).toList();
        helper.assertTrue(lost.isEmpty(), "loot the spawner rooms drop isn't in the trial chambers' scan: " + lost);
        helper.succeed();
    }

    /**
     * A pool alias of a type from another mod is followed too, to every pool it names or names a tag of.
     * Lithostitched gives the trial chambers aliases of its own that name tags of pools, and the scan
     * of a pack with it knew 4 of their 14 spawner rooms. Read from the aliases as Lithostitched 1.8.0
     * writes them, whose own list of the pools they can stand for is empty.
     */
    public static void aliasesOfOtherModsAreFollowed(GameTestHelper helper) {
        JsonObject structure = JsonParser.parseString("""
                {"type": "minecraft:jigsaw", "pool_aliases": [
                  {"type": "lithostitched:internal/random_entries", "aliases": ["minecraft:trial_chambers/spawner/contents/ranged"],
                   "pools": ["#justenoughstructures_gametest:alias_targets"]},
                  {"type": "lithostitched:internal/random_entries", "aliases": ["minecraft:trial_chambers/spawner/contents/melee"],
                   "pools": ["minecraft:bastion/starts"], "weight": 2, "note": "Not a pool!"}]}
                """).getAsJsonObject();
        Set<ResourceLocation> found = new TreeSet<>();
        try {
            Class<?> scans = Class.forName("com.finndog.justenoughstructures.loot.PoolScan");
            Constructor<?> make = scans.getDeclaredConstructor(MinecraftServer.class);
            make.setAccessible(true);
            Object scan = make.newInstance(helper.getLevel().getServer());
            Method aliases = Arrays.stream(scans.getDeclaredMethods()).filter(m -> m.getName().equals("aliasTargets")).findFirst().orElseThrow();
            aliases.setAccessible(true);
            Consumer<ResourceLocation> out = found::add;
            aliases.invoke(scan, structure, out);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        Set<ResourceLocation> expected = new TreeSet<>(List.of(Ids.parse("village/plains/houses"), Ids.parse("village/desert/houses"), Ids.parse("bastion/starts")));
        helper.assertTrue(found.equals(expected), "the aliases were followed to " + found + ", not " + expected);
        helper.succeed();
    }

    /**
     * A structure that couldn't be generated for a reason that may pass, here an interrupted wait for its
     * turn, gets one more try in the same scan. If that fails too it's kept to try again on another start,
     * with nothing saved of what it was made from, and it doesn't count as failed.
     */
    public static void aStructureThatFailsForNowIsTriedAgain(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation igloo = Ids.parse("igloo");
        AtomicInteger failed = new AtomicInteger();

        StructureScan passed = interrupted(server, igloo, failed, Thread::interrupted, () -> false);
        helper.assertTrue(passed != null, "the scan whose second try works was cancelled");
        helper.assertTrue(passed.retry().isEmpty() && passed.parts().containsKey(igloo), "the second try worked, yet the igloo is still to try again: " + passed.retry());
        helper.assertTrue(passed.tables().getOrDefault(igloo, Set.of()).contains(Ids.parse("chests/igloo_chest")),
                "the second try found " + passed.tables().get(igloo) + " in the igloo");

        StructureScan still = interrupted(server, igloo, failed, () -> {
        }, () -> false);
        helper.assertTrue(still != null, "the scan whose second try fails was cancelled");
        helper.assertTrue(still.retry().equals(Set.of(igloo)) && !still.parts().containsKey(igloo),
                "both tries failed for now, and the scan keeps " + still.retry() + " to try again and the parts of " + still.parts().keySet());
        helper.assertTrue(failed.get() == 0, failed.get() + " structures count as failed, though they may work another time");

        boolean[] stop = {false};
        helper.assertTrue(interrupted(server, igloo, failed, () -> stop[0] = true, () -> stop[0]) == null, "a scan cancelled before its second tries went on");
        helper.succeed();
    }

    /** Scans one structure with this thread interrupted from just before it's generated, and runs {@code afterFirst} after the first try. */
    private static StructureScan interrupted(MinecraftServer server, ResourceLocation id, AtomicInteger failed, Runnable afterFirst, BooleanSupplier cancelled) {
        try {
            return StructureScanner.scan(server, List.of(id), done -> afterFirst.run(), cancelled, failed, (structure, firstView) -> {
            }, early -> Thread.currentThread().interrupt(), sofar -> {
            });
        } finally {
            // The server thread may be what runs this, so it isn't left interrupted.
            Thread.interrupted();
        }
    }

    /**
     * A structure that isn't in the game counts as failed, and one whose scan breaks off keeps the rest of
     * the scan going: the one after them is listed as ever.
     */
    public static void aBrokenStructureDoesntEndTheScan(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation gone = Ids.parse("justenoughstructures_gametest:gone");
        ResourceLocation igloo = Ids.parse("igloo");
        ResourceLocation pyramid = Ids.parse("desert_pyramid");
        AtomicInteger failed = new AtomicInteger();
        List<ResourceLocation> viewed = new ArrayList<>();
        StructureScan scan = StructureScanner.scan(server, List.of(gone, igloo, pyramid), done -> {
        }, () -> false, failed, (id, firstView) -> {
            viewed.add(id);
            if (id.equals(igloo)) {
                throw new IllegalStateException("broken for the test");
            }
        }, early -> {
        }, sofar -> {
        });
        helper.assertTrue(scan != null, "the scan was cancelled");
        helper.assertTrue(viewed.equals(List.of(igloo, pyramid)), "the structures generated were " + viewed);
        helper.assertTrue(failed.get() == 1, failed.get() + " structures count as failed, not only the one that's gone");
        helper.assertTrue(!scan.tables().containsKey(gone) && scan.tables().containsKey(pyramid), "the scan has loot for " + scan.tables().keySet());
        helper.succeed();
    }

    /**
     * The first layout the index generates of a structure is the one it's shown with, and the next
     * three use the seeds after it, so the index finds at least what those seeds find. The ones after
     * those start the structure's random differently. The game starts it from the layout's seed, and
     * neighbouring seeds draw nearly the same first number, which picks the way the igloo faces and
     * could just as well pick whether a part is placed.
     */
    public static void layoutsStartTheirRandomsApart(GameTestHelper helper) {
        for (String name : List.of("igloo", "shipwreck", "ocean_ruin_cold", "desert_pyramid")) {
            ResourceLocation id = Ids.parse(name);
            for (int i = 0; i < 4; i++) {
                helper.assertTrue(StructureScanner.layoutSeed(id, i) == StructureCapture.defaultSeed(id) + i, name + "'s layout " + i + " has a seed of its own");
            }
            Set<Integer> turns = new TreeSet<>();
            for (int i = 4; i < 12; i++) {
                // The random a structure is laid out with, made as the game makes it, at the chunk captures start in.
                WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));
                random.setLargeFeatureSeed(StructureScanner.layoutSeed(id, i), 0, 0);
                turns.add(random.nextInt(4));
            }
            helper.assertTrue(turns.size() > 1, name + "'s layouts after the first four all draw the same first number, so they all face one way: " + turns);
        }
        helper.succeed();
    }
}
