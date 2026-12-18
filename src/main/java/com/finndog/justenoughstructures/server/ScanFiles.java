package com.finndog.justenoughstructures.server;

import static com.finndog.justenoughstructures.network.Codecs.readIdMap;
import static com.finndog.justenoughstructures.network.Codecs.writeIdMap;

import com.finndog.justenoughstructures.CacheFiles;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.network.Blobs;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** The loot index's scans on disk, each under its key ({@link CacheKeys#scan}), and what builds cut short kept. */
public final class ScanFiles {
    private static final int KEPT_FILES = 4;
    /** What a build cut short kept, beside the finished scans' ".bin" files. */
    private static final String KEPT_SUFFIX = ".partial";

    private ScanFiles() {
    }

    /** Where the scans are kept, and the loot chances ({@link OddsFiles}). */
    static Path folder() {
        return JustEnoughStructures.cacheDir().resolve("loot-index");
    }

    /** Returns the scan saved under this fingerprint, or null if there's none or it can't be read. */
    public static StructureScan read(Path dir, String key) {
        return readFile(dir.resolve(key + ".bin"));
    }

    /**
     * What a build cut short under this fingerprint kept (see {@link #keep}), or null. Kept apart from the
     * finished scan, under {@link #KEPT_SUFFIX}, so that only a start that finds no finished one goes on
     * with it, and versions from before don't read it.
     */
    static StructureScan readKept(Path dir, String key) {
        return readFile(dir.resolve(key + KEPT_SUFFIX));
    }

    /** Keeps what a build has done so far under this fingerprint, until the finished scan is saved. */
    public static void keep(Path dir, String key, StructureScan sofar) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve(key + KEPT_SUFFIX);
            SafeFiles.write(file, Blobs.deflate(Blobs.toBytes(RegistryAccess.EMPTY, buf -> writeScan(buf, sofar))));
            CacheFiles.keepNewest(dir, p -> p.toString().endsWith(KEPT_SUFFIX), 2, file);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't keep the loot index build so far in {}", dir, e);
        }
    }

    private static StructureScan readFile(Path file) {
        if (!Files.exists(file)) {
            return null;
        }
        try {
            StructureScan saved = readScan(Blobs.fromBytes(RegistryAccess.EMPTY, Blobs.inflate(Files.readAllBytes(file))));
            CacheFiles.markUsed(file);
            return saved;
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't read the saved loot index {}, building it again", file, e);
            return null;
        }
    }

    /**
     * Saves the scan under this fingerprint, keeping the few most recently used others. What a build cut
     * short kept under it is no longer needed.
     */
    public static void write(Path dir, String key, StructureScan saved) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve(key + ".bin");
            SafeFiles.write(file, Blobs.deflate(Blobs.toBytes(RegistryAccess.EMPTY, buf -> writeScan(buf, saved))));
            CacheFiles.keepNewest(dir, p -> p.toString().endsWith(".bin"), KEPT_FILES, file);
            Files.deleteIfExists(dir.resolve(key + KEPT_SUFFIX));
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't save the loot index to {}", dir, e);
        }
    }

    /** Deletes the scan saved under this fingerprint and what a build cut short kept, each on its own. */
    public static void forget(Path dir, String key) {
        for (Path file : List.of(dir.resolve(key + ".bin"), dir.resolve(key + KEPT_SUFFIX))) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException | RuntimeException e) {
                JustEnoughStructures.LOGGER.warn("Couldn't delete the saved loot index {}, so a start before the new one is saved reads it: {}",
                        file, e.toString());
            }
        }
    }

    /**
     * What a file holds. CacheKeys' format number goes up when this changes, except for what's added
     * at the end, which a version from before leaves unread.
     */
    private static void writeScan(FriendlyByteBuf buf, StructureScan scan) {
        writeIdMap(buf, scan.tables());
        writeIdMap(buf, scan.templates());
        buf.writeVarInt(scan.patches().size());
        scan.patches().forEach((template, patches) -> {
            buf.writeResourceLocation(template);
            buf.writeUtf(patches);
        });
        buf.writeVarInt(scan.retry().size());
        scan.retry().forEach(buf::writeResourceLocation);
        writeIdMap(buf, scan.placed());
        buf.writeVarInt(scan.rolled().size());
        scan.rolled().forEach((table, rolled) -> {
            buf.writeResourceLocation(table);
            buf.writeUtf(rolled.hash());
            buf.writeVarInt(rolled.items().size());
            rolled.items().forEach(buf::writeResourceLocation);
        });
        buf.writeUtf(scan.rolledUnder());
        buf.writeVarInt(scan.parts().size());
        scan.parts().forEach((structure, parts) -> {
            buf.writeResourceLocation(structure);
            buf.writeVarInt(parts.size());
            parts.forEach((part, hash) -> {
                buf.writeUtf(part);
                buf.writeUtf(hash);
            });
        });
        // Added in 1.4.0, at the end, and only when there's something in it, so a scan without any is
        // written as before.
        Map<ResourceLocation, Set<ResourceLocation>> never = new TreeMap<>();
        scan.rolled().forEach((table, rolled) -> {
            if (!rolled.never().isEmpty()) {
                never.put(table, rolled.never());
            }
        });
        if (!never.isEmpty()) {
            writeIdMap(buf, never);
        }
    }

    private static StructureScan readScan(FriendlyByteBuf buf) {
        Map<ResourceLocation, Set<ResourceLocation>> tables = readIdMap(buf);
        Map<ResourceLocation, Set<ResourceLocation>> templates = readIdMap(buf);
        int count = buf.readVarInt();
        Map<ResourceLocation, String> patches = new TreeMap<>();
        for (int i = 0; i < count; i++) {
            patches.put(buf.readResourceLocation(), buf.readUtf());
        }
        int retrying = buf.readVarInt();
        Set<ResourceLocation> retry = new TreeSet<>();
        for (int i = 0; i < retrying; i++) {
            retry.add(buf.readResourceLocation());
        }
        Map<ResourceLocation, Set<ResourceLocation>> placed = readIdMap(buf);
        int rolledCount = buf.readVarInt();
        Map<ResourceLocation, StructureScan.Rolled> rolled = new TreeMap<>();
        for (int i = 0; i < rolledCount; i++) {
            ResourceLocation table = buf.readResourceLocation();
            String hash = buf.readUtf();
            int size = buf.readVarInt();
            Set<ResourceLocation> items = new TreeSet<>();
            for (int v = 0; v < size; v++) {
                items.add(buf.readResourceLocation());
            }
            rolled.put(table, new StructureScan.Rolled(hash, items));
        }
        String rolledUnder = buf.readUtf();
        int structures = buf.readVarInt();
        Map<ResourceLocation, Map<String, String>> parts = new TreeMap<>();
        for (int i = 0; i < structures; i++) {
            ResourceLocation structure = buf.readResourceLocation();
            int partCount = buf.readVarInt();
            Map<String, String> of = new TreeMap<>();
            for (int p = 0; p < partCount; p++) {
                of.put(buf.readUtf(), buf.readUtf());
            }
            parts.put(structure, of);
        }
        // What rolling each table gives at most 0.1% of the time or never, which scans saved before 1.4.0 don't have.
        if (buf.isReadable()) {
            readIdMap(buf).forEach((table, never) -> {
                StructureScan.Rolled r = rolled.get(table);
                if (r != null) {
                    rolled.put(table, new StructureScan.Rolled(r.hash(), r.items(), never));
                }
            });
        }
        return StructureScan.of(tables, templates, patches, retry, placed, rolled, rolledUnder, parts);
    }
}
