package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.SafeFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * Several threads can save the same file at once, as a saved first view is saved by the preview, the
 * loot index and the fill of saved views. Each write goes through a file of its own, so none fails
 * and the file ends up as one of the writes, whole.
 */
public final class SafeFilesTests {
    private static final int THREADS = 4;
    private static final int WRITES = 20;
    private static final int SIZE = 256 * 1024;

    private SafeFilesTests() {
    }

    public static void writesAtOnceToOneFileStayWhole(GameTestHelper helper) {
        List<String> wrong = new ArrayList<>();
        Path dir = null;
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            dir = Files.createTempDirectory("jes-safe-files");
            Path file = dir.resolve("view.bin");
            List<Future<?>> writers = new ArrayList<>();
            for (int t = 0; t < THREADS; t++) {
                byte fill = (byte) ('a' + t);
                writers.add(pool.submit(() -> {
                    byte[] bytes = new byte[SIZE];
                    Arrays.fill(bytes, fill);
                    for (int i = 0; i < WRITES; i++) {
                        SafeFiles.write(file, bytes);
                    }
                    return null;
                }));
            }
            for (Future<?> writer : writers) {
                try {
                    writer.get(60, TimeUnit.SECONDS);
                } catch (Exception e) {
                    wrong.add("a write failed: " + (e.getCause() != null ? e.getCause() : e));
                }
            }
            byte[] saved = Files.readAllBytes(file);
            boolean whole = saved.length == SIZE;
            for (byte b : saved) {
                whole &= b == saved[0];
            }
            if (!whole) {
                wrong.add("the file is " + saved.length + " bytes of mixed writes, not one write of " + SIZE);
            }
            try (Stream<Path> left = Files.list(dir)) {
                List<Path> others = left.filter(p -> !p.equals(file)).toList();
                if (!others.isEmpty()) {
                    wrong.add("files were left beside it: " + others);
                }
            }
        } catch (IOException e) {
            wrong.add("the test's own files: " + e);
        } finally {
            pool.shutdownNow();
            deleteAll(dir);
        }
        helper.assertTrue(wrong.isEmpty(), wrong.size() + " problems with writes at once: "
                + String.join("; ", wrong.subList(0, Math.min(5, wrong.size()))));
        helper.succeed();
    }

    private static void deleteAll(Path dir) {
        if (dir == null) {
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.toList()) {
                Files.deleteIfExists(p);
            }
            Files.deleteIfExists(dir);
        } catch (IOException ignored) {
            // A temp folder the system clears.
        }
    }
}
