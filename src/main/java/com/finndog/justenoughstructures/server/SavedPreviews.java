package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.CacheFiles;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Memory;
import com.finndog.justenoughstructures.Threads;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/**
 * Saves each structure's first view to disk exactly as players receive it, plus the lighter copy for
 * its list picture, so it's ready at once for everyone and survives a restart. Only the first layout
 * is saved; New layout makes a fresh one each time. Each setup (mods, datapacks, Pack tools changes,
 * world) gets a separate folder, so a view is never shown for a setup it wasn't made with. Only the
 * few most recently used folders are kept.
 */
public final class SavedPreviews {
    /** Goes up whenever what's saved changes shape, so old folders are never read. */
    private static final String FORMAT = "2";
    private static final int KEPT_FOLDERS = 3;
    private static final int MAGIC = 0x4A455331;
    /** What else decides how a structure looks, besides the loot index's sources: its biomes. */
    private static final List<String> SOURCES = List.of("worldgen/biome", "tags/worldgen/biome");

    // Reading and saving run on a separate thread, so a saved view never waits behind a structure being made.
    private static final ExecutorService DISK = Threads.single("Just Enough Structures saved previews");
    private static final ExecutorService FILLER = Threads.single("Just Enough Structures filling saved previews");
    private static final AtomicInteger GENERATION = new AtomicInteger();
    private static volatile Path folder;
    // The generation the filler last started for, so it's only started once for each.
    private static int filled = -1;

    private SavedPreviews() {
    }

    /** /jes reload's: the folder the next {@link #use} picks is emptied first. */
    private static final AtomicBoolean WIPE = new AtomicBoolean();

    /** Stops using saved views until the next {@link #use}, as after a /reload the setup may have changed. */
    public static synchronized void forget() {
        GENERATION.incrementAndGet();
        folder = null;
    }

    /**
     * Picks the folder for the server's setup now, once the loot index knows its fingerprint, which
     * is null if its sources couldn't be read, and again when Pack tools changes what's sent. Server thread.
     */
    public static void use(MinecraftServer server, String fingerprint) {
        forget();
        int generation = GENERATION.get();
        if (fingerprint == null) {
            return;
        }
        ServerConfig.Settings settings = ServerConfig.get();
        // From the structure info files and Pack tools, which changes them without a /reload.
        List<String> secret = StructureInfo.all().entrySet().stream().filter(e -> e.getValue().hideLootLocations())
                .map(e -> e.getKey().toString()).sorted().toList();
        ServerLevel overworld = server.overworld();
        // Structures that read the climate look different in another world, as can the ground.
        String world = overworld.getSeed() + "|" + overworld.getChunkSource().getGenerator().getClass().getName();
        DISK.execute(() -> {
            String key = keyFor(server, fingerprint, settings, secret, world);
            if (key == null) {
                return;
            }
            Path dir = root().resolve(key);
            // Only by the use() after /jes reload's, not one queued before it that's out of date.
            if (generation == GENERATION.get() && WIPE.compareAndSet(true, false)) {
                deleteViews(dir);
            }
            try {
                Files.createDirectories(dir);
                CacheFiles.markUsed(dir);
            } catch (IOException e) {
                JesLog.debug("Couldn't make the saved previews folder {}", dir, e);
                return;
            }
            synchronized (SavedPreviews.class) {
                if (generation != GENERATION.get()) {
                    return;
                }
                folder = dir;
            }
            tidy(dir);
            server.execute(() -> {
                if (LootIndexStore.ready()) {
                    fill(server);
                }
            });
        });
    }

    /**
     * For /jes reload: stops using the saved views, as {@link #forget} does, and has the next {@link #use}
     * delete those of the folder it picks, the game as it's set up then, before using it. That's once the
     * loot index knows its fingerprint, as until then it isn't known which setup's views are wanted. It
     * runs on the saved previews' thread, where every view is saved, after anything it was saving, as
     * nothing is saved there for a folder no longer in use.
     */
    public static void forgetAndWipe() {
        forget();
        WIPE.set(true);
    }

    /** When the server stops: forgets the folder, and that it was to be emptied. */
    public static void stop() {
        forget();
        WIPE.set(false);
    }

    private static void deleteViews(Path dir) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        List<Path> files;
        try (var listed = Files.list(dir)) {
            files = listed.toList();
        } catch (IOException | RuntimeException e) {
            JustEnoughStructures.LOGGER.warn("Couldn't list the saved first views in {} to delete them: {}", dir, e.toString());
            return;
        }
        for (Path file : files) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException | RuntimeException e) {
                JustEnoughStructures.LOGGER.warn("Couldn't delete the saved first view {}: {}", file, e.toString());
            }
        }
    }

    /** The folder saved views are currently read from and saved to, or null while it's being computed. */
    public static Path current() {
        return folder;
    }

    /**
     * Reads a structure's saved first view, or with {@code picture} the version for its list picture,
     * on the saved previews' thread, and hands it, or null if there isn't one, to {@code then} there.
     */
    public static void load(Path dir, ResourceLocation id, boolean picture, Consumer<byte[]> then) {
        DISK.execute(() -> then.accept(read(dir, id, picture)));
    }

    /** Saves a structure's first view, or the version for its list picture, as players are sent it. */
    public static void save(Path dir, ResourceLocation id, boolean picture, byte[] payload) {
        DISK.execute(() -> write(dir, id, picture, payload));
    }

    /** Saves a capture the loot index made, if it used the default seed, so the first view is ready before anyone asks. */
    public static void offer(MinecraftServer server, ResourceLocation id, long seed, CaptureResult result) {
        offer(folder, server, id, seed, result);
    }

    /** The same, into a given folder. */
    public static void offer(Path dir, MinecraftServer server, ResourceLocation id, long seed, CaptureResult result) {
        int generation = GENERATION.get();
        if (dir == null || seed != StructureCapture.defaultSeed(id) || !result.succeeded() || ServerConfig.hides(id) || saved(dir, id)) {
            return;
        }
        try {
            saveBoth(dir, server, id, seed, result, generation);
        } catch (RuntimeException e) {
            JesLog.debug("Couldn't save the first view of {}", id, e);
        }
    }

    /**
     * On a dedicated server, once the loot index is ready: makes and saves every first view that
     * isn't saved yet, one structure at a time and stepping aside for any preview a player is
     * waiting on. A singleplayer game saves them as they're looked at instead. Server thread.
     */
    public static void fill(MinecraftServer server) {
        Path dir = folder;
        int generation = GENERATION.get();
        if (!server.isDedicatedServer() || dir == null || filled == generation) {
            return;
        }
        filled = generation;
        List<ResourceLocation> ids = server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet().stream()
                .filter(id -> !ServerConfig.hides(id))
                .sorted(Comparator.comparing(ResourceLocation::toString))
                .toList();
        BooleanSupplier cancelled = () -> generation != GENERATION.get() || !server.isRunning();
        FILLER.execute(() -> {
            long started = System.nanoTime();
            int made = 0;
            for (ResourceLocation id : ids) {
                if (cancelled.getAsBoolean() || !Memory.waitUntilFree(cancelled)) {
                    return;
                }
                if (saved(dir, id)) {
                    continue;
                }
                long seed = StructureCapture.defaultSeed(id);
                try {
                    CaptureResult result = StructureCapture.captureInBackground(server, id, seed, cancelled);
                    // Not into a folder that's no longer in use, as what's sent may have changed meanwhile.
                    if (result == null || cancelled.getAsBoolean()) {
                        return;
                    }
                    if (result.succeeded()) {
                        saveBoth(dir, server, id, seed, result, generation);
                        made++;
                    }
                } catch (RuntimeException | LinkageError | StackOverflowError e) {
                    JesLog.debug("Couldn't make {} to save its first view", id, e);
                }
            }
            if (made > 0) {
                JesLog.debug("Saved the first views of {} structures in {} s", made, (System.nanoTime() - started) / 1_000_000_000L);
            }
        });
    }

    /** A structure's capture as players are sent it for its preview. */
    static byte[] payloadOf(MinecraftServer server, ResourceLocation id, long seed, CaptureResult result) {
        CaptureResult sent = JesServer.forPlayers(id, result);
        return Codecs.packCapture(server.registryAccess(), id, seed, sent);
    }

    /** A structure's capture as players are sent it for its list picture: see {@link StructureSnapshot#forPicture()}. */
    static byte[] pictureOf(MinecraftServer server, ResourceLocation id, long seed, CaptureResult result) {
        CaptureResult picture = CaptureResult.success(result.snapshot().forPicture(), result.attempts(), result.millis());
        return Codecs.packCapture(server.registryAccess(), id, seed, picture);
    }

    /**
     * Saves both on the saved previews' thread, unless the folder in use has changed since {@code
     * generation}, as /jes reload may be deleting it there, and what's sent may have changed.
     */
    private static void saveBoth(Path dir, MinecraftServer server, ResourceLocation id, long seed, CaptureResult result, int generation) {
        byte[] view = payloadOf(server, id, seed, result);
        byte[] picture = pictureOf(server, id, seed, result);
        DISK.execute(() -> {
            if (generation == GENERATION.get()) {
                write(dir, id, false, view);
                write(dir, id, true, picture);
            }
        });
    }

    /** Whether both of a structure's saved versions are there. */
    private static boolean saved(Path dir, ResourceLocation id) {
        return Files.exists(file(dir, id, false)) && Files.exists(file(dir, id, true));
    }

    /**
     * A name for everything a first view is made from: the loot index's fingerprint, the biomes, the
     * world, Pack tools' block, container and spawner changes, and what changes what's sent: the server
     * settings and which structures keep their loot secret. Null if any of it couldn't be read.
     */
    private static String keyFor(MinecraftServer server, String fingerprint, ServerConfig.Settings settings, List<String> secret, String world) {
        try {
            Hasher hasher = Hashing.sha256().newHasher();
            hasher.putString(FORMAT + "|" + JesNetwork.PROTOCOL + "|" + fingerprint + "|" + world + "|"
                    + settings.showLootLocations() + "|" + PackToolsServer.containerChangesInUse() + "|" + String.join(",", secret) + "|", StandardCharsets.UTF_8);
            for (String changes : List.of("blocks.json", "containers.json", "spawners.json")) {
                Path file = LootOverrides.folder().resolve(changes);
                hasher.putString(changes, StandardCharsets.UTF_8);
                if (Files.exists(file)) {
                    hasher.putBytes(Files.readAllBytes(file));
                }
            }
            LootIndexStore.hashFiles(hasher, server.getResourceManager(), SOURCES, null);
            return hasher.hash().toString().substring(0, 24);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't work out where to save first views, so they won't be", e);
            return null;
        }
    }

    private static Path root() {
        return JustEnoughStructures.cacheDir().resolve("previews");
    }

    private static Path file(Path dir, ResourceLocation id, boolean picture) {
        return dir.resolve(Hashing.sha256().hashString(id.toString(), StandardCharsets.UTF_8).toString().substring(0, 24)
                + (picture ? ".picture.bin" : ".bin"));
    }

    private static byte[] read(Path dir, ResourceLocation id, boolean picture) {
        Path file = file(dir, id, picture);
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return CacheFiles.read(file, MAGIC, id);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't read the saved first view of {}", id, e);
            return null;
        }
    }

    private static void write(Path dir, ResourceLocation id, boolean picture, byte[] payload) {
        try {
            Files.createDirectories(dir);
            CacheFiles.write(file(dir, id, picture), MAGIC, id, payload);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't save the first view of {}", id, e);
        }
    }

    /** Deletes all but the few most recently used folders. */
    private static void tidy(Path keep) {
        try {
            CacheFiles.keepNewest(root(), Files::isDirectory, KEPT_FOLDERS, keep);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't tidy the saved previews", e);
        }
    }
}
