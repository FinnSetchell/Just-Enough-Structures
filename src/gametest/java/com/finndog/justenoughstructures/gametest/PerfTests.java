package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.LoadedPieces;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplateManagerAccessor;
import com.finndog.justenoughstructures.network.CaptureCodecs;
import com.finndog.justenoughstructures.server.CacheKeys;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.finndog.justenoughstructures.server.ScanFiles;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * A diagnostic, run only with -Pperf, since with many structure mods installed it takes minutes.
 * Captures every structure, vanilla and modded, builds the loot index, writes times and sizes to
 * perf.csv in the game test folder and the index to perf-index.txt, then logs the memory the index
 * build allocated, the heap after a collection and the pieces still loaded. On Fabric,
 * -Pperf=index_first builds the index first, as in a newly opened world with no saved pieces loaded.
 * Its one check: no capture may draw from a real world's random.
 */
public final class PerfTests {
    private PerfTests() {
    }

    /** -Pperf=scan_keys times the loot index's starts instead ({@link #scanKeys}). */
    private static final String SCAN_KEYS = "scan_keys";

    /**
     * With -Pperf=scan_keys only: how long the loot index takes to be ready, in one server, three ways:
     * built from nothing ("cold"), started with the saved scan after one template file changed, which
     * one structure places ("one file"), and started with nothing changed ("unchanged"). Three rounds,
     * each way first, second and third once, so none always goes first. Each time is from the start
     * until the index is ready, saving afterwards not counted. Logs each run, then each way's median
     * and range, and the saved scan's size.
     */
    public static void scanKeys(GameTestHelper helper) {
        if (!SCAN_KEYS.equals(System.getProperty("jes.perf.order"))) {
            helper.succeed();
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        Path folder = JustEnoughStructures.cacheDir().resolve("loot-index");
        List<String> order = new ArrayList<>();
        for (String round : List.of("cold one unchanged", "one unchanged cold", "unchanged cold one")) {
            order.addAll(List.of(round.split(" ")));
        }
        Map<String, List<Long>> times = new java.util.TreeMap<>();
        int[] at = {-1};
        long[] started = {0};
        boolean[] running = {false};
        java.util.concurrent.CompletableFuture<?>[] saving = {null};
        IndexStoreTests.Pace pace = new IndexStoreTests.Pace(server);
        // First a build from nothing, not timed, so every way after it starts with the scan saved, and the game warmed up.
        LootIndexStore.stop();
        IndexStoreTests.forgetSaved(folder, CacheKeys.scan());
        LootIndexStore.refresh(server);
        running[0] = true;
        helper.succeedWhen(() -> {
            if (running[0]) {
                if (!LootIndexStore.ready()) {
                    pace.keep();
                }
                helper.assertTrue(LootIndexStore.ready(), "the loot index isn't ready yet");
                long millis = (System.nanoTime() - started[0]) / 1_000_000L;
                running[0] = false;
                if (at[0] >= 0) {
                    String way = order.get(at[0]);
                    times.computeIfAbsent(way, w -> new ArrayList<>()).add(millis);
                    Set<ResourceLocation> stale = LootIndexStore.lastStale();
                    JustEnoughStructures.LOGGER.info("Perf: scan keys run {} of {}, {}: ready in {} ms, {} structures generated again", at[0] + 1, order.size(), way, millis,
                            way.equals("cold") ? "all" : stale == null ? "?" : stale.size());
                }
                saving[0] = LootIndexStore.workSoFarDone();
            }
            if (!saving[0].isDone()) {
                pace.keep();
            }
            helper.assertTrue(saving[0].isDone(), "the loot index is still saving");
            at[0]++;
            if (at[0] == order.size()) {
                long size = Files.exists(folder.resolve(CacheKeys.scan() + ".bin")) ? folder.resolve(CacheKeys.scan() + ".bin").toFile().length() : -1;
                times.forEach((way, list) -> {
                    List<Long> sorted = list.stream().sorted().toList();
                    JustEnoughStructures.LOGGER.info("Perf: scan keys {}: median {} ms, range {} to {} ms, runs {}", way, sorted.get(sorted.size() / 2), sorted.get(0),
                            sorted.get(sorted.size() - 1), list);
                });
                JustEnoughStructures.LOGGER.info("Perf: scan keys: {} structures, saved scan {} bytes", server.registryAccess().registryOrThrow(Registries.STRUCTURE).size(), size);
                return;
            }
            String way = order.get(at[0]);
            LootIndexStore.stop();
            if (way.equals("cold")) {
                IndexStoreTests.forgetSaved(folder, CacheKeys.scan());
            } else if (way.equals("one")) {
                StructureScan kept = ScanFiles.read(folder, CacheKeys.scan());
                helper.assertTrue(kept != null, "no scan is saved before a run of one file changed");
                Map<String, Set<ResourceLocation>> named = new java.util.TreeMap<>();
                kept.parts().forEach((id, parts) -> parts.keySet().forEach(part -> named.computeIfAbsent(part, x -> new java.util.TreeSet<>()).add(id)));
                String template = named.entrySet().stream().filter(e -> e.getKey().startsWith("template:") && e.getValue().size() == 1)
                        .map(Map.Entry::getKey).findFirst().orElse(null);
                helper.assertTrue(template != null, "no template is placed by one structure alone");
                Map<ResourceLocation, Map<String, String>> parts = new java.util.TreeMap<>();
                kept.parts().forEach((id, saved) -> {
                    Map<String, String> changed = new java.util.TreeMap<>(saved);
                    changed.replaceAll((part, hash) -> part.equals(template) ? "changed since" : hash);
                    parts.put(id, changed);
                });
                ScanFiles.write(folder, CacheKeys.scan(), IndexStoreTests.withParts(kept, parts));
            }
            started[0] = System.nanoTime();
            LootIndexStore.refresh(server);
            running[0] = true;
            helper.assertTrue(false, "run " + (at[0] + 1) + " of " + order.size() + " has only just begun");
        });
    }

    private record Row(ResourceLocation id, boolean ok, int blocks, int containers, long millis, int bytes, String error) {
    }

    public static void captureEveryStructure(GameTestHelper helper) {
        if (!Boolean.getBoolean("jes.perf") || SCAN_KEYS.equals(System.getProperty("jes.perf.order"))) {
            helper.succeed();
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        List<ResourceLocation> ids = server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet().stream()
                .sorted(Comparator.comparing(ResourceLocation::toString)).toList();
        boolean indexFirst = "index_first".equals(System.getProperty("jes.perf.order"));
        // -Pperf_room, Fabric only: how many blocks of saved pieces are left loaded, to see what each amount costs.
        String room = System.getProperty("jes.perf.room", "");
        if (!room.isEmpty()) {
            LoadedPieces.leaveLoaded("all".equals(room) ? Long.MAX_VALUE : Long.parseLong(room));
        }
        LootIndex index = null;
        long indexMillis = 0;
        long indexBytes = 0;
        if (indexFirst) {
            long indexStarted = System.nanoTime();
            long before = allocated();
            index = LootIndex.build(server, done -> { }, () -> false);
            indexBytes = allocated() - before;
            indexMillis = (System.nanoTime() - indexStarted) / 1_000_000;
        }
        List<Row> rows = new ArrayList<>();
        long started = System.nanoTime();
        for (ResourceLocation id : ids) {
            long t = System.nanoTime();
            CaptureResult result;
            try {
                result = StructureCapture.capture(server, id, StructureCapture.defaultSeed(id));
            } catch (RuntimeException | LinkageError e) {
                rows.add(new Row(id, false, 0, 0, (System.nanoTime() - t) / 1_000_000, 0, "threw " + e));
                continue;
            }
            long millis = (System.nanoTime() - t) / 1_000_000;
            if (!result.succeeded()) {
                rows.add(new Row(id, false, 0, 0, millis, 0, result.error()));
                continue;
            }
            long seed = StructureCapture.defaultSeed(id);
            int bytes = CaptureCodecs.packCapture(server.registryAccess(), id, seed, result).length;
            rows.add(new Row(id, true, result.snapshot().blockCount(), result.snapshot().containers().size(), millis, bytes, ""));
        }
        long captureMillis = (System.nanoTime() - started) / 1_000_000;

        if (!indexFirst) {
            long indexStarted = System.nanoTime();
            long before = allocated();
            index = LootIndex.build(server, done -> { }, () -> false);
            indexBytes = allocated() - before;
            indexMillis = (System.nanoTime() - indexStarted) / 1_000_000;
        }

        StringBuilder csv = new StringBuilder("structure,ok,blocks,containers,millis,bytes,error\n");
        for (Row r : rows) {
            csv.append(r.id()).append(',').append(r.ok()).append(',').append(r.blocks()).append(',').append(r.containers()).append(',')
                    .append(r.millis()).append(',').append(r.bytes()).append(',').append('"').append(r.error().replace("\"", "'")).append("\"\n");
        }
        Path out = Path.of("perf.csv").toAbsolutePath();
        try {
            Files.writeString(out, csv);
            Files.writeString(Path.of("perf-index.txt"), written(index));
        } catch (IOException e) {
            helper.fail("couldn't write " + out + ": " + e);
            return;
        }

        long failed = rows.stream().filter(r -> !r.ok()).count();
        JustEnoughStructures.LOGGER.info("Perf: captured {} structures in {} ms ({} failed), loot index in {} ms ({} tables) built {} the captures; details in {}",
                rows.size(), captureMillis, failed, indexMillis, index == null ? 0 : index.itemsByTable().size(), indexFirst ? "before" : "after", out);
        rows.stream().sorted(Comparator.comparingLong(Row::millis).reversed()).limit(10).forEach(r ->
                JesLog.debug("Perf: slow   {} ms  {} ({} blocks, {} KB)", r.millis(), r.id(), r.blocks(), r.bytes() / 1024));
        rows.stream().sorted(Comparator.comparingInt(Row::bytes).reversed()).limit(10).forEach(r ->
                JesLog.debug("Perf: big    {} KB  {} ({} blocks, {} ms)", r.bytes() / 1024, r.id(), r.blocks(), r.millis()));
        rows.stream().filter(r -> !r.ok()).forEach(r -> JesLog.debug("Perf: failed {}: {}", r.id(), r.error()));
        JustEnoughStructures.LOGGER.info("Perf: the loot index went through {} MB of memory on its thread", indexBytes >> 20);
        long blocks = 0;
        int pieces = 0;
        for (Optional<StructureTemplate> piece : ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().values()) {
            if (piece.isPresent()) {
                pieces++;
                for (StructureTemplate.Palette set : ((StructureTemplateAccessor) piece.get()).justenoughstructures$palettes()) {
                    blocks += set.blocks().size();
                }
            }
        }
        System.gc();
        JustEnoughStructures.LOGGER.info("Perf: {} MB of heap in use after a collection, {} blocks in {} loaded pieces, room for {}",
                ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() >> 20, blocks, pieces, room.isEmpty() ? "usual" : room);
        LoadedPieces.leaveLoaded(-1);
        // With every installed structure placed, this is where one drawing from the real world's random shows up.
        helper.assertTrue(RealRandoms.places() == 0, RealRandoms.places() + " places drew from a real world's random during captures, see the log");
        helper.succeed();
    }

    /** Bytes this thread has allocated so far, or 0 where the JVM doesn't track it. */
    private static long allocated() {
        return ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean threads
                ? threads.getThreadAllocatedBytes(Thread.currentThread().getId()) : 0;
    }

    /** The loot index as lines in a fixed order: each structure with its tables, then each table with its items. */
    private static String written(LootIndex index) {
        StringBuilder text = new StringBuilder();
        if (index != null) {
            for (Map<ResourceLocation, Set<ResourceLocation>> part : List.of(index.tablesByStructure(), index.itemsByTable())) {
                part.entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().toString())).forEach(e -> text.append(e.getKey()).append(':')
                        .append(e.getValue().stream().map(ResourceLocation::toString).sorted().collect(Collectors.joining(" ", " ", "\n"))));
                text.append('\n');
            }
        }
        return text.toString();
    }
}
