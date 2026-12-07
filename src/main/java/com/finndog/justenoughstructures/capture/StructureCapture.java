package com.finndog.justenoughstructures.capture;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.shorts.ShortList;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.ticks.ProtoChunkTicks;
//? if >=26.1 {
/*import net.minecraft.world.level.chunk.PalettedContainerFactory;
*///?}

/**
 * Generates a structure with its own code and records what it placed.
 *
 * <p>The structure's {@link Structure#generate} picks the layout, then {@link StructureStart#placeInChunk}
 * places every chunk it covers into a {@link CaptureRegion} made of chunks that belong to no world.
 * This is the same path {@code /place structure} and normal world generation take, so processors,
 * data markers, custom structure types and loot all behave as they would in a real world, and the
 * real world is never touched.
 */
public final class StructureCapture {
    private static final ChunkPos START_CHUNK = new ChunkPos(0, 0);
    private static final int MAX_CHUNKS_ACROSS = StructureSnapshot.MAX_SIZE / 16;
    /**
     * One capture at a time. Previews, the list's pictures and the loot index run on different
     * threads, and structure code leans on caches that aren't safe to share. Fair, so a preview is
     * next once the capture in progress stops for it.
     */
    private static final ReentrantLock LOCK = new ReentrantLock(true);
    /** Threads making a capture someone is waiting to see. Background captures stop for these. */
    private static final Set<Thread> FOREGROUND = ConcurrentHashMap.newKeySet();
    /** Whether the capture on this thread runs in the background, with nobody waiting to see it yet. */
    private static final ThreadLocal<Boolean> BACKGROUND = ThreadLocal.withInitial(() -> false);
    /** The check that returns true once the capture on this thread is no longer wanted. */
    private static final ThreadLocal<BooleanSupplier> UNWANTED = new ThreadLocal<>();
    /** Templates that couldn't be loaded during the capture on this thread. */
    private static final ThreadLocal<Set<ResourceLocation>> NOT_LOADED = new ThreadLocal<>();
    /** Climates made for worlds that have none, by dimension, and the server they belong to. */
    private static final Map<ResourceKey<Level>, RandomState> CLIMATES = new HashMap<>();
    private static WeakReference<MinecraftServer> climatesFor = new WeakReference<>(null);
    /**
     * Limits for trying other places when a structure finds nowhere to start: seeds and spots per
     * terrain, biomes at most, places in all, and a time cap. Counted in places, not time, so a preview
     * comes out the same on slow and fast machines. The time cap is only a safety net, and hitting it
     * is a temporary failure.
     */
    private static final int OTHER_SPOTS = 24;
    private static final int MOST_BIOMES = 64;
    /** How many spots where a structure's biome meets another to try, how many rings out to look for them, and how many chunks apart. */
    private static final int EDGE_SPOTS = 24;
    private static final int EDGE_RINGS = 48;
    private static final int EDGE_STEP = 2;
    private static final int OTHER_PLACES = 192;
    private static final long OTHER_PLACES_NANOS = 30_000_000_000L;
    /**
     * Time limit for one call into structure code: finding its start, or placing one chunk of it.
     * Some pieces walk up to find the Nether's roof, or down to find ground, with no limit, and the
     * sandbox has neither. Such a call would otherwise hold the capture lock forever, and every other
     * capture waits on that lock.
     */
    private static final long STEP_NANOS = TimeUnit.MINUTES.toNanos(2);
    /** How many sandbox calls from structure code go by between clock checks. */
    private static final int LOOKS_BETWEEN = 1024;
    /** The time limit for structure code running on this thread, if any. */
    private static final ThreadLocal<Watch> WATCH = new ThreadLocal<>();
    /** The sandbox's structures while this thread is placing a capture, for {@code ServerLevelMixin}. */
    private static final ThreadLocal<StructureManager> SANDBOX_STRUCTURES = new ThreadLocal<>();
    /** Stands in for the real world's random while this thread is placing a capture. */
    private static final ThreadLocal<RandomSource> SANDBOX_RANDOM = new ThreadLocal<>();
    /** Set while capturing for the edit dimension: where the layout of the attempt that worked goes. */
    private static final ThreadLocal<EditLayout[]> FOR_EDIT = new ThreadLocal<>();

    private StructureCapture() {
    }

    /**
     * Where to try starting a structure: terrain, biome, chunk, seed, climate, dimension and the
     * biomes the structure sees around it. A null biome, climate or dimension means the terrain's
     * usual one; null biomes around it mean the place's one biome everywhere.
     */
    private record Place(SandboxTerrain terrain, Holder<Biome> biome, ChunkPos chunk, long seed, RandomState climate, ServerLevel dimension,
                         BiomeSource around) {
        Place(SandboxTerrain terrain, long seed, ServerLevel dimension) {
            this(terrain, null, START_CHUNK, seed, null, dimension, null);
        }

        Place(SandboxTerrain terrain, Holder<Biome> biome, ChunkPos chunk, long seed, ServerLevel dimension) {
            this(terrain, biome, chunk, seed, null, dimension, null);
        }

        Place withClimate(RandomState climate) {
            return new Place(terrain, biome, chunk, seed, climate, dimension, around);
        }

        /** The biomes the structure sees while it lays itself out, given the place's own one. */
        BiomeSource biomeSource(Holder<Biome> biome) {
            return around != null ? around : new FixedBiomeSource(biome);
        }

        ServerLevel level(MinecraftServer server) {
            return dimension != null ? dimension : levelFor(server, terrain);
        }
    }

    /** The seed a structure is shown with before anyone rerolls it, so the first preview is always the same. */
    public static long defaultSeed(ResourceLocation structureId) {
        return structureId.toString().hashCode() * 0x9E3779B97F4A7C15L;
    }

    public static CaptureResult capture(MinecraftServer server, ResourceLocation structureId, long seed) {
        return capture(server, structureId, seed, () -> false);
    }

    /** A capture for the edit dimension: the preview's own result, and on success the layout it came from. */
    public record ForEdit(CaptureResult result, EditLayout layout) {
    }

    /**
     * Captures a structure as {@link #capture(MinecraftServer, ResourceLocation, long, BooleanSupplier)}
     * does, the same layout the preview shows for the seed, and keeps where each template went, for
     * placing it in the edit dimension.
     */
    public static ForEdit captureForEdit(MinecraftServer server, ResourceLocation structureId, long seed, BooleanSupplier unwanted) {
        EditLayout[] layout = new EditLayout[1];
        FOR_EDIT.set(layout);
        try {
            CaptureResult result = capture(server, structureId, seed, unwanted);
            return new ForEdit(result, result != null && result.succeeded() ? layout[0] : null);
        } finally {
            FOR_EDIT.remove();
        }
    }

    /**
     * Captures a structure. {@code unwanted} is checked as it's placed; once it returns true (the
     * player who asked moved on or left, or the world closed) the capture stops and returns null,
     * releasing the world.
     */
    public static CaptureResult capture(MinecraftServer server, ResourceLocation structureId, long seed, BooleanSupplier unwanted) {
        boolean foreground = !BACKGROUND.get();
        if (foreground) {
            FOREGROUND.add(Thread.currentThread());
        }
        try {
            try {
                // This only waits for one other capture, so the timeout is a safety net, not a limit.
                if (!LOCK.tryLock(3, TimeUnit.MINUTES)) {
                    return CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.still_generating"), List.of(), 0);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.interrupted"), List.of(), 0);
            }
            NOT_LOADED.set(new HashSet<>());
            LoadedPieces.begin();
            UNWANTED.set(unwanted);
            WATCH.set(new Watch(STEP_NANOS));
            JesLog.ranOutOfMemory();
            boolean outOfMemory = false;
            try {
                if (unwanted.getAsBoolean()) {
                    return null;
                }
                // Other mods' pieces make vanilla log thousands of warnings as they load. They aren't
                // JES's problem, so they go to the debug log.
                CaptureResult result = JesLog.quietly(() -> captureLocked(server, structureId, seed));
                outOfMemory = JesLog.ranOutOfMemory();
                return outOfMemory && !result.succeeded()
                        ? CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.out_of_memory"), result.attempts(), result.millis())
                        : result;
            } catch (Unwanted e) {
                return null;
            } catch (OutOfMemoryError e) {
                outOfMemory = true;
                throw e;
            } finally {
                // A template the game ran out of memory loading is treated as missing and cached that
                // way, for the real world too. So it's removed from the cache, to load again when
                // there's memory.
                if (outOfMemory) {
                    NOT_LOADED.get().forEach(server.getStructureManager()::remove);
                }
                NOT_LOADED.remove();
                try {
                    // Evict pieces this capture loaded, if there are too many (see LoadedPieces).
                    LoadedPieces.end(server);
                } finally {
                    UNWANTED.remove();
                    WATCH.remove();
                    LOCK.unlock();
                }
            }
        } finally {
            if (foreground) {
                FOREGROUND.remove(Thread.currentThread());
            }
        }
    }

    /**
     * Captures a structure in the background, like a list picture or one for the loot index. It stops
     * for a preview someone is waiting on, which can take minutes for the biggest structures, and
     * starts again once that's done.
     */
    public static CaptureResult captureInBackground(MinecraftServer server, ResourceLocation structureId, long seed) {
        return captureInBackground(server, structureId, seed, () -> false);
    }

    /** The same, but stops once {@code unwanted} returns true, like {@link #capture(MinecraftServer, ResourceLocation, long, BooleanSupplier)}. */
    public static CaptureResult captureInBackground(MinecraftServer server, ResourceLocation structureId, long seed, BooleanSupplier unwanted) {
        BACKGROUND.set(true);
        try {
            while (true) {
                try {
                    return capture(server, structureId, seed, unwanted);
                } catch (GaveWay e) {
                    // The lock is fair, so this queues up behind the preview.
                }
            }
        } finally {
            BACKGROUND.remove();
        }
    }

    /** Records a template that failed to load, if a capture on this thread asked for it. */
    public static void couldntLoad(ResourceLocation id) {
        Set<ResourceLocation> notLoaded = NOT_LOADED.get();
        if (notLoaded != null) {
            notLoaded.add(id);
        }
    }

    /**
     * Checks, once the server is up, that the chunk guard works with the installed mods, in the first
     * world that has a chunk loaded. A mod that replaces chunk lookups can leave the guard out, which
     * would let preview code load real chunks, so that's logged. Returns false if no world has a chunk
     * loaded yet (a server without spawn chunks starts with nobody on it); then nothing is checked, and
     * it's tried again after /reload or when someone opens the browser.
     */
    public static boolean checkChunkGuard(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            if (checkChunkGuard(level)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The same for one world. Returns false, checking nothing, if {@code level} is null (the overworld
     * can be, during a datapack reload while the server starts) or has no chunk loaded.
     */
    public static boolean checkChunkGuard(ServerLevel level) {
        CompletableFuture<Boolean> guarded = chunkGuardHolds(level);
        if (guarded == null) {
            return false;
        }
        guarded.thenAccept(held -> {
            if (!held) {
                JustEnoughStructures.LOGGER.warn("A mod here changes how the game looks chunks up, so structure code building a preview could load real chunks");
            }
        });
        return true;
    }

    /**
     * Checks that the chunk guard answers first. On a separate thread, as captures run, inside a
     * sandbox around a chunk {@code level} has loaded, the chunk source must return the sandbox's chunk,
     * not the real one. It must be a loaded chunk, because a hook ahead of the guard may answer only
     * for loaded chunks and pass the rest on (C2ME's does from 1.21). Only an existing chunk is asked
     * for, so nothing loads. Returns null if there's no world or no loaded chunk. Server thread only.
     */
    public static CompletableFuture<Boolean> chunkGuardHolds(ServerLevel level) {
        if (level == null) {
            return null;
        }
        LevelChunk real = loadedChunk(level);
        if (real == null) {
            return null;
        }
        ChunkPos pos = real.getPos();
        CompletableFuture<Boolean> guarded = new CompletableFuture<>();
        Thread check = new Thread(() -> {
            try {
                guarded.complete(inSandbox(level, pos, () -> {
                    ChunkAccess own = RealWorldGuard.current().chunk(level, Levels.chunkX(pos), Levels.chunkZ(pos));
                    return own != null && level.getChunkSource().getChunk(Levels.chunkX(pos), Levels.chunkZ(pos), ChunkStatus.FULL, false) == own;
                }));
            } catch (RuntimeException | LinkageError e) {
                JesLog.debug("Couldn't check the chunk guard", e);
                guarded.completeExceptionally(e);
            }
        }, "Just Enough Structures chunk guard check");
        check.setDaemon(true);
        check.start();
        return guarded;
    }

    /**
     * Returns a chunk {@code level} already has loaded, never loading one: one a player is in, a forced
     * one, or before 26.1 the overworld's spawn chunk. Null if none is loaded. Server thread only.
     */
    private static LevelChunk loadedChunk(ServerLevel level) {
        LongArrayList chunks = new LongArrayList();
        for (ServerPlayer player : level.players()) {
            chunks.add(Levels.pack(player.chunkPosition()));
        }
        //? if >=26.1 {
        /*chunks.addAll(level.getForceLoadedChunks());
        *///?} else {
        chunks.addAll(level.getForcedChunks());
        // From 1.21.9 there are no spawn chunks.
        if (level.dimension() == Level.OVERWORLD) {
            BlockPos spawn = level.getSharedSpawnPos();
            chunks.add(Levels.pack(SectionPos.blockToSectionCoord(spawn.getX()), SectionPos.blockToSectionCoord(spawn.getZ())));
        }
        //?}
        for (int i = 0; i < chunks.size(); i++) {
            long chunk = chunks.getLong(i);
            LevelChunk loaded = level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
            if (loaded != null) {
                return loaded;
            }
        }
        return null;
    }

    /** Runs {@code action} as though this thread were placing a capture with {@code random} as the sandbox random. For tests. */
    public static <T> T withSandboxRandom(RandomSource random, Supplier<T> action) {
        SANDBOX_RANDOM.set(random);
        try {
            return action.get();
        } finally {
            SANDBOX_RANDOM.remove();
        }
    }

    /** Whether a capture is being made right now. For tests. */
    public static boolean busy() {
        return LOCK.isLocked();
    }

    /**
     * A point where a capture can stop: when it's no longer wanted, or when it runs in the background
     * and someone is waiting on a foreground capture.
     */
    private static void checkpoint() {
        // Start the time limit for the next call into structure code.
        Watch watch = WATCH.get();
        if (watch != null) {
            watch.since = System.nanoTime();
            watch.resting = false;
        }
        BooleanSupplier unwanted = UNWANTED.get();
        if (unwanted != null && unwanted.getAsBoolean()) {
            throw new Unwanted();
        }
        if (!BACKGROUND.get()) {
            return;
        }
        for (Thread thread : FOREGROUND) {
            if (LOCK.hasQueuedThread(thread)) {
                throw new GaveWay();
            }
        }
    }

    /**
     * Called wherever structure code calls into the sandbox: for a chunk, a block of the real level or
     * the ground height. Code that never returns does one of those over and over. Once the current call
     * has used up its time, this throws, and keeps throwing if the code catches it and carries on.
     */
    static void tick() {
        Watch watch = WATCH.get();
        if (watch == null || --watch.looks > 0) {
            return;
        }
        watch.looks = LOOKS_BETWEEN;
        if (!watch.resting && System.nanoTime() - watch.since > watch.step) {
            throw new TookTooLong();
        }
    }

    /** Marks structure code as returned. What reads the sandbox after this is JES code and isn't timed. */
    private static void rest() {
        Watch watch = WATCH.get();
        if (watch != null) {
            watch.resting = true;
        }
    }

    /** The time limit per call into structure code, and when the current call started. */
    private static final class Watch {
        private final long step;
        private long since = System.nanoTime();
        private boolean resting;
        private int looks = LOOKS_BETWEEN;

        Watch(long step) {
            this.step = step;
        }
    }

    /** Thrown to stop a capture part way. The handlers that catch structure failures let it through. */
    private abstract static class Stopped extends RuntimeException {
        Stopped() {
            super(null, null, false, false);
        }
    }

    /** Thrown when a background capture stops for a foreground one. */
    private static final class GaveWay extends Stopped {
    }

    /** Thrown when a capture is no longer wanted. */
    private static final class Unwanted extends Stopped {
    }

    private static CaptureResult captureLocked(MinecraftServer server, ResourceLocation structureId, long seed) {
        long started = System.nanoTime();
        List<Component> attempts = new ArrayList<>();
        Registry<Structure> registry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Optional<Holder.Reference<Structure>> holder = Regs.holder(registry, ResourceKey.create(Registries.STRUCTURE, structureId));
        if (holder.isEmpty()) {
            return CaptureResult.failure(Component.translatable("screen.justenoughstructures.error.unknown_structure", structureId.toString()), attempts, elapsed(started));
        }
        Structure structure = holder.get().value();
        List<SandboxTerrain> terrains = terrainsFor(structure);

        Round usual = round(server, structureId, holder.get(), terrains, seed, null, attempts, started);
        if (usual.result() != null) {
            return usual.result();
        }
        // Some only work in their mod's dimension, like Twilight Forest's troll cave on 1.20.1, which
        // asks the dimension it's in for its sea level and crashes anywhere else. A structure that
        // finds nowhere to start is tried there too, as that dimension can have a different height.
        Component crash = usual.crash();
        ServerLevel dimension = null;
        ServerLevel own = ownDimension(server, structure);
        if (own != null) {
            attempts.add(Component.translatable("screen.justenoughstructures.attempt.own_dimension", Ids.of(own.dimension()).toString()));
            Round there = round(server, structureId, holder.get(), terrains, seed, own, attempts, started);
            if (there.result() != null) {
                return there.result();
            }
            if (there.crash() == null) {
                dimension = own;
                crash = null;
            } else if (crash != null) {
                crash = there.crash();
            }
        }
        if (crash != null) {
            return CaptureResult.failure(crash, attempts, elapsed(started));
        }

        // Some structures only start on some seeds, like the End City with BetterEnd, which rejects
        // most of them. Others check the biome, the ground height or the climate where they'd go. So
        // other biomes, high ground, and other seeds at other spots are tried. This is quick, as a start
        // that fails does so before anything is built.
        Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
        CaptureResult found = tryPlaces(server, structureId, holder.get(), otherPlaces(structure, terrains, seed, biomes, dimension), attempts, started);
        if (found != null) {
            return found;
        }
        attempts.add(Component.translatable("screen.justenoughstructures.attempt.other_places"));
        // Some only start where their biome meets another, like Integrated Villages' pirate village,
        // which wants land in sight of its sea. The sandbox has one biome all over, so spots like that
        // are looked for in the dimension's own biome layout, and the structure sees that layout.
        List<Place> edges = edgePlaces(server, structure, terrains.get(0), seed, dimension);
        if (!edges.isEmpty()) {
            found = tryPlaces(server, structureId, holder.get(), edges, attempts, started);
            if (found != null) {
                return found;
            }
            attempts.add(Component.translatable("screen.justenoughstructures.attempt.biome_edges"));
        }
        return CaptureResult.failure(Component.translatable("screen.justenoughstructures.error.nowhere_to_generate"), attempts, elapsed(started));
    }

    /** Tries places in turn, within limits. Returns how the first that started went, or null if none started or built anything. */
    private static CaptureResult tryPlaces(MinecraftServer server, ResourceLocation structureId, Holder<Structure> structure, List<Place> places,
                                           List<Component> attempts, long started) {
        long deadline = System.nanoTime() + OTHER_PLACES_NANOS;
        int tried = 0;
        int placedNothing = 0;
        for (Place other : places) {
            if (tried++ >= OTHER_PLACES || placedNothing >= 3) {
                break;
            }
            if (System.nanoTime() > deadline) {
                attempts.add(Component.translatable("screen.justenoughstructures.attempt.out_of_time"));
                return CaptureResult.temporaryFailure(Component.translatable("screen.justenoughstructures.error.nowhere_to_generate"),
                        attempts, elapsed(started));
            }
            try {
                Place place = other.withClimate(climate(server, other.level(server)));
                if (!startsOn(server, structureId, structure, place)) {
                    continue;
                }
                attempts.add(Component.translatable("screen.justenoughstructures.attempt.other_place", other.terrain().name()));
                StructureSnapshot snapshot = attempt(server, structureId, structure, place, attempts);
                if (snapshot != null) {
                    return CaptureResult.success(snapshot, attempts, elapsed(started));
                }
                placedNothing++;
            } catch (Stopped e) {
                throw e;
            } catch (Refused e) {
                noteSlow(structureId, other.terrain(), e);
                attempts.add(Component.translatable("screen.justenoughstructures.attempt.failed", other.terrain().name(), e.reason));
                return CaptureResult.failure(e.reason, attempts, elapsed(started));
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                // Logged once per structure and kind of failure, so a bug report has the cause.
                JesLog.warnOnce("capture-crash:" + structureId + "|" + e.getClass().getName(), "Capturing {} on {} terrain somewhere else failed",
                        structureId, other.terrain(), e);
                attempts.add(Component.translatable("screen.justenoughstructures.attempt.crashed", other.terrain().name(), String.valueOf(e)));
                return CaptureResult.failure(Component.translatable("screen.justenoughstructures.error.crashed", String.valueOf(e)),
                        attempts, elapsed(started));
            }
        }
        return null;
    }

    /** Logs once per structure that hit the time limit, with where its code was, so a bug report has the cause. */
    private static void noteSlow(ResourceLocation structureId, SandboxTerrain terrain, Refused refused) {
        if (refused instanceof TookTooLong) {
            JesLog.warnOnce("capture-slow:" + structureId, "Capturing {} on {} terrain was stopped, as its own code didn't return", structureId, terrain, refused);
        }
    }

    /** The outcome of trying every terrain: a result to return, if any, and the last crash, if any. */
    private record Round(CaptureResult result, Component crash) {
    }

    /** Tries the structure on each of its terrains in turn, in its usual dimension for each or the one given. */
    private static Round round(MinecraftServer server, ResourceLocation structureId, Holder<Structure> holder, List<SandboxTerrain> terrains,
                               long seed, ServerLevel dimension, List<Component> attempts, long started) {
        Component crash = null;
        for (SandboxTerrain terrain : terrains) {
            try {
                StructureSnapshot snapshot = attempt(server, structureId, holder, new Place(terrain, seed, dimension), attempts);
                if (snapshot != null) {
                    return new Round(CaptureResult.success(snapshot, attempts, elapsed(started)), null);
                }
            } catch (Stopped e) {
                throw e;
            } catch (Refused e) {
                noteSlow(structureId, terrain, e);
                attempts.add(Component.translatable("screen.justenoughstructures.attempt.failed", terrain.name(), e.reason));
                return new Round(CaptureResult.failure(e.reason, attempts, elapsed(started)), null);
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                // Logged once per structure and kind of failure, so a bug report has the cause.
                JesLog.warnOnce("capture-crash:" + structureId + "|" + e.getClass().getName(), "Capturing {} on {} terrain failed", structureId, terrain, e);
                attempts.add(Component.translatable("screen.justenoughstructures.attempt.crashed", terrain.name(), String.valueOf(e)));
                crash = Component.translatable("screen.justenoughstructures.error.crashed", String.valueOf(e));
            }
        }
        return new Round(null, crash);
    }

    /**
     * Where else to try a structure, most likely first: its other biomes on its likeliest ground, high
     * ground in its land biomes, mountains first, other seeds at other spots, a cave under its
     * likeliest ground, and then the same on the rest of its terrains.
     */
    private static List<Place> otherPlaces(Structure structure, List<SandboxTerrain> terrains, long seed, Registry<Biome> biomes,
                                           ServerLevel dimension) {
        List<Place> out = new ArrayList<>();
        SandboxTerrain first = terrains.get(0);
        addBiomes(out, structure, first, seed, biomes, dimension);
        if (terrains.contains(SandboxTerrain.LAND)) {
            for (Holder<Biome> biome : fitting(structure, SandboxTerrain.HIGH_LAND, true)) {
                out.add(new Place(SandboxTerrain.HIGH_LAND, biome, START_CHUNK, seed, dimension));
            }
        }
        addSpots(out, first, seed, dimension);
        SandboxTerrain cave = first.kind() == SandboxTerrain.NETHER ? SandboxTerrain.NETHER_CAVE
                : first.kind() == SandboxTerrain.LAND ? SandboxTerrain.CAVE : null;
        if (cave != null) {
            out.add(new Place(cave, null, START_CHUNK, seed, dimension));
            addSpots(out, cave, seed, dimension);
        }
        for (SandboxTerrain terrain : terrains.subList(1, terrains.size())) {
            addBiomes(out, structure, terrain, seed, biomes, dimension);
        }
        for (SandboxTerrain terrain : terrains.subList(1, terrains.size())) {
            addSpots(out, terrain, seed, dimension);
        }
        return out;
    }

    private static void addBiomes(List<Place> out, Structure structure, SandboxTerrain terrain, long seed, Registry<Biome> biomes,
                                  ServerLevel dimension) {
        Holder<Biome> usual = biomeFor(structure, terrain, biomes);
        for (Holder<Biome> biome : fitting(structure, terrain, false)) {
            if (!biome.equals(usual)) {
                out.add(new Place(terrain, biome, START_CHUNK, seed, dimension));
            }
        }
    }

    /** Other seeds, each at a different spot, chosen the same way every time for the same seed. */
    private static void addSpots(List<Place> out, SandboxTerrain terrain, long seed, ServerLevel dimension) {
        Random random = new Random(seed * 31 + terrain.ordinal());
        for (int i = 1; i <= OTHER_SPOTS; i++) {
            ChunkPos chunk = new ChunkPos(random.nextInt(2001) - 1000, random.nextInt(2001) - 1000);
            out.add(new Place(terrain, null, chunk, seed + i * 0x9E3779B97F4A7C15L, dimension));
        }
    }

    /**
     * Spots where the structure's own biome is within 16 blocks of another, in the biome layout of the
     * dimension it would be in, nearest a spot picked from the seed first. None if that dimension's
     * layout is unknown, as in a superflat Nether or a mod's flat dimension.
     */
    private static List<Place> edgePlaces(MinecraftServer server, Structure structure, SandboxTerrain terrain, long seed, ServerLevel dimension) {
        ServerLevel level = dimension != null ? dimension : levelFor(server, terrain);
        BiomeSource layout = usualLayout(server, level);
        if (layout == null) {
            return List.of();
        }
        RandomState climate = climate(server, level);
        BiomeAt biomeAt = biomeAt(layout, climate);
        HolderSet<Biome> own = structure.biomes();
        int y = QuartPos.fromBlock(terrain.surface() == Integer.MIN_VALUE ? terrain.seaLevel() : Math.max(terrain.surface(), terrain.seaLevel()));
        Random random = new Random(seed * 31 + terrain.ordinal());
        int originX = random.nextInt(2001) - 1000;
        int originZ = random.nextInt(2001) - 1000;
        List<Place> out = new ArrayList<>();
        // Square rings outwards, every EDGE_STEP chunks.
        for (int ring = 0; ring <= EDGE_RINGS && out.size() < EDGE_SPOTS; ring++) {
            for (int dx = -ring; dx <= ring && out.size() < EDGE_SPOTS; dx++) {
                int step = Math.abs(dx) == ring ? 1 : 2 * ring;
                for (int dz = -ring; dz <= ring && out.size() < EDGE_SPOTS; dz += step) {
                    ChunkPos chunk = new ChunkPos(originX + dx * EDGE_STEP, originZ + dz * EDGE_STEP);
                    int x = QuartPos.fromBlock(chunk.getMinBlockX());
                    int z = QuartPos.fromBlock(chunk.getMinBlockZ());
                    Holder<Biome> here = biomeAt.get(x, y, z);
                    if (own.contains(here) && anotherNear(biomeAt, own, x, y, z)) {
                        out.add(new Place(terrain, here, chunk, seed, climate, dimension, layout));
                    }
                }
            }
        }
        return out;
    }

    /** Whether a biome that isn't the structure's is within 16 blocks, looking every 8. */
    private static boolean anotherNear(BiomeAt biomeAt, HolderSet<Biome> own, int x, int y, int z) {
        for (int dx = -4; dx <= 4; dx += 2) {
            for (int dz = -4; dz <= 4; dz += 2) {
                if (!own.contains(biomeAt.get(x + dx, y, z + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The biome layout a dimension usually has: its own where it's generated from noise, and the
     * usual Overworld or Nether one where it's superflat, as game test worlds are. Null otherwise.
     */
    private static BiomeSource usualLayout(MinecraftServer server, ServerLevel level) {
        if (level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator) {
            return generator.getBiomeSource();
        }
        ResourceKey<MultiNoiseBiomeSourceParameterList> preset = level.dimension() == Level.OVERWORLD ? MultiNoiseBiomeSourceParameterLists.OVERWORLD
                : level.dimension() == Level.NETHER ? MultiNoiseBiomeSourceParameterLists.NETHER : null;
        if (preset == null) {
            return null;
        }
        return MultiNoiseBiomeSource.createFromPreset(Regs.holderOrThrow(
                server.registryAccess().registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST), preset));
    }

    /** The biome at a spot in quarter-chunk units. */
    private interface BiomeAt {
        Holder<Biome> get(int x, int y, int z);
    }

    private static BiomeAt biomeAt(BiomeSource layout, RandomState climate) {
        //? if >=26.3 {
        /*return layout.createUncachedResolver(climate)::getNoiseBiome;
        *///?} else {
        Climate.Sampler sampler = climate.sampler();
        return (x, y, z) -> layout.getNoiseBiome(x, y, z, sampler);
        //?}
    }

    /**
     * Returns the dimension most of a structure's biomes are in, if a mod adds it. Null for the
     * Overworld, the Nether and the End, where structures are tried anyway.
     */
    private static ServerLevel ownDimension(MinecraftServer server, Structure structure) {
        ServerLevel best = null;
        long most = 0;
        for (ServerLevel level : server.getAllLevels()) {
            Set<Holder<Biome>> possible = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
            long count = structure.biomes().stream().filter(possible::contains).count();
            if (count > most) {
                best = level;
                most = count;
            }
        }
        if (best == null || best.dimension() == Level.OVERWORLD || best.dimension() == Level.NETHER || best.dimension() == Level.END) {
            return null;
        }
        return best;
    }

    /** The structure's biomes that suit a terrain, each once, mountains first if asked. */
    private static List<Holder<Biome>> fitting(Structure structure, SandboxTerrain terrain, boolean mountainsFirst) {
        List<Holder<Biome>> out = new ArrayList<>();
        for (Holder<Biome> biome : structure.biomes()) {
            if (fits(biome, terrain) && !out.contains(biome)) {
                out.add(biome);
            }
        }
        if (mountainsFirst) {
            out.sort(Comparator.comparing(biome -> !biome.is(BiomeTags.IS_MOUNTAIN)));
        }
        return out.size() > MOST_BIOMES ? out.subList(0, MOST_BIOMES) : out;
    }

    private static boolean fits(Holder<Biome> biome, SandboxTerrain terrain) {
        return switch (terrain.kind()) {
            case NETHER -> biome.is(BiomeTags.IS_NETHER);
            case END -> biome.is(BiomeTags.IS_END);
            case OCEAN -> biome.is(BiomeTags.IS_OCEAN);
            default -> !biome.is(BiomeTags.IS_NETHER) && !biome.is(BiomeTags.IS_END) && !biome.is(BiomeTags.IS_OCEAN);
        };
    }

    /**
     * Returns the climate for structures that check it, like Supplementaries' galleon, which only
     * generates where the sea is deep. A superflat world has no real climate, so the dimension's usual
     * one is used instead. Some mods make climates slow to create, so each is cached until the world
     * closes.
     */
    private static RandomState climate(MinecraftServer server, ServerLevel level) {
        if (level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator) {
            return level.getChunkSource().randomState();
        }
        // Only reached while holding LOCK, so these need no other synchronisation.
        if (climatesFor.get() != server) {
            CLIMATES.clear();
            climatesFor = new WeakReference<>(server);
        }
        long seed = level.getSeed();
        return CLIMATES.computeIfAbsent(level.dimension(), dimension -> {
            ResourceKey<NoiseGeneratorSettings> key = dimension == Level.NETHER ? NoiseGeneratorSettings.NETHER
                    : dimension == Level.END ? NoiseGeneratorSettings.END : NoiseGeneratorSettings.OVERWORLD;
            NoiseGeneratorSettings settings = Regs.value(server.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS), key);
            //? if >=26.3 {
            /*return RandomState.create(Regs.getter(server.registryAccess().registryOrThrow(Registries.NOISE)), seed, settings);
            *///?} else {
            return RandomState.create(settings, Regs.getter(server.registryAccess().registryOrThrow(Registries.NOISE)), seed);
            //?}
        });
    }

    /** Tries one place. Returns what was placed, or null if the structure found nowhere to start or placed nothing. */
    private static StructureSnapshot attempt(MinecraftServer server, ResourceLocation structureId, Holder<Structure> structure,
                                             Place place, List<Component> attempts) {
        checkpoint();
        return captureOn(server, structureId, structure, place, attempts);
    }

    /** Whether the structure finds somewhere to start at a place, building nothing. */
    private static boolean startsOn(MinecraftServer server, ResourceLocation structureId, Holder<Structure> structure, Place place) {
        checkpoint();
        ServerLevel level = place.level(server);
        RealWorldGuard.Sandbox guard = RealWorldGuard.begin(level, structureId + " on " + place.terrain().name().toLowerCase(Locale.ROOT) + " terrain");
        try {
            Holder<Biome> biome = place.biome() != null ? place.biome()
                    : biomeFor(structure.value(), place.terrain(), level.registryAccess().registryOrThrow(Registries.BIOME));
            BiomeSource biomeSource = place.biomeSource(biome);
            SandboxChunkGenerator generator = new SandboxChunkGenerator(biomeSource, place.terrain(), level);
            guard.generating(generator);
            return start(server, structure, level, generator, biomeSource, place).isValid();
        } finally {
            RealWorldGuard.end(guard);
        }
    }

    /**
     * Terrains to try, most likely first, judged by where the structure is allowed to spawn. The
     * other sea depths and the lava sea come after the usual ground. A structure with only some of
     * its biomes in the Nether or the End, like a Nether fossil that Biomes O' Plenty also allows in
     * one of its Overworld biomes, gets that terrain too, after the rest.
     */
    static List<SandboxTerrain> terrainsFor(Structure structure) {
        int nether = 0;
        int end = 0;
        int ocean = 0;
        int total = 0;
        for (Holder<Biome> biome : structure.biomes()) {
            total++;
            if (biome.is(BiomeTags.IS_NETHER)) {
                nether++;
            } else if (biome.is(BiomeTags.IS_END)) {
                end++;
            } else if (biome.is(BiomeTags.IS_OCEAN)) {
                ocean++;
            }
        }
        List<SandboxTerrain> order;
        if (total > 0 && nether * 2 > total) {
            order = List.of(SandboxTerrain.NETHER, SandboxTerrain.LAVA_SEA, SandboxTerrain.VOID, SandboxTerrain.LAND);
        } else if (total > 0 && end * 2 > total) {
            order = List.of(SandboxTerrain.END, SandboxTerrain.VOID, SandboxTerrain.LAND);
        } else if (total > 0 && ocean * 2 > total) {
            order = List.of(SandboxTerrain.OCEAN, SandboxTerrain.DEEP_OCEAN, SandboxTerrain.SHALLOW_OCEAN, SandboxTerrain.LAND, SandboxTerrain.VOID);
        } else {
            order = List.of(SandboxTerrain.LAND, SandboxTerrain.OCEAN, SandboxTerrain.SHALLOW_OCEAN, SandboxTerrain.DEEP_OCEAN, SandboxTerrain.VOID);
        }
        List<SandboxTerrain> out = new ArrayList<>(order);
        if (nether > 0 && !out.contains(SandboxTerrain.NETHER)) {
            out.add(SandboxTerrain.NETHER);
        }
        if (end > 0 && !out.contains(SandboxTerrain.END)) {
            out.add(SandboxTerrain.END);
        }
        return out;
    }

    private static StructureSnapshot captureOn(MinecraftServer server, ResourceLocation structureId, Holder<Structure> structure,
                                               Place place, List<Component> attempts) {
        ServerLevel level = place.level(server);
        // Structure code that reaches past the sandbox to the real world gets the sandbox anyway,
        // from laying the structure out to the last block placed.
        RealWorldGuard.Sandbox guard = RealWorldGuard.begin(level, structureId + " on " + place.terrain().name().toLowerCase(Locale.ROOT) + " terrain");
        try {
            return captureGuarded(server, structureId, structure, place, attempts, level, guard);
        } finally {
            RealWorldGuard.end(guard);
        }
    }

    /** Lays the structure out at the place's chunk, as the place command does, building nothing yet. */
    private static StructureStart start(MinecraftServer server, Holder<Structure> holder, ServerLevel level, SandboxChunkGenerator generator,
                                        BiomeSource biomeSource, Place place) {
        Structure structure = holder.value();
        RandomState randomState = place.climate() != null ? place.climate() : level.getChunkSource().randomState();
        long seed = place.seed();
        ChunkPos chunk = place.chunk();
        //? if >=26.3 {
        /*// From 26.3 a structure reads the climate through a sampler of its own, made as the place command makes it.
        return structure.generate(holder, level.dimension(), server.registryAccess(), generator, biomeSource,
                randomState.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED),
                randomState, server.getStructureManager(), seed, chunk, 0, level, b -> true);
        *///?} else if >=26.1 {
        /*return structure.generate(holder, level.dimension(), server.registryAccess(), generator, biomeSource,
                randomState, server.getStructureManager(), seed, chunk, 0, level, b -> true);
        *///?} else {
        return structure.generate(server.registryAccess(), generator, biomeSource,
                randomState, server.getStructureManager(), seed, chunk, 0, level, b -> true);
        //?}
    }

    private static StructureSnapshot captureGuarded(MinecraftServer server, ResourceLocation structureId, Holder<Structure> holder, Place place,
                                                    List<Component> attempts, ServerLevel level, RealWorldGuard.Sandbox guard) {
        Structure structure = holder.value();
        SandboxTerrain terrain = place.terrain();
        long seed = place.seed();
        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        Holder<Biome> biome = place.biome() != null ? place.biome() : biomeFor(structure, terrain, biomes);
        BiomeSource biomeSource = place.biomeSource(biome);
        SandboxChunkGenerator generator = new SandboxChunkGenerator(biomeSource, terrain, level);
        guard.generating(generator);

        StructureStart start = start(server, holder, level, generator, biomeSource, place);
        // Structure code has returned; building the sandbox isn't timed.
        rest();
        if (!start.isValid()) {
            attempts.add(Component.translatable("screen.justenoughstructures.attempt.no_start", terrain.name()));
            return null;
        }

        BoundingBox box = start.getBoundingBox();
        int minChunkX = SectionPos.blockToSectionCoord(box.minX());
        int maxChunkX = SectionPos.blockToSectionCoord(box.maxX());
        int minChunkZ = SectionPos.blockToSectionCoord(box.minZ());
        int maxChunkZ = SectionPos.blockToSectionCoord(box.maxZ());
        int across = Math.max(maxChunkX - minChunkX, maxChunkZ - minChunkZ) + 1;
        if (across > MAX_CHUNKS_ACROSS) {
            throw new TooLargeException(Component.translatable("screen.justenoughstructures.error.too_wide", across, MAX_CHUNKS_ACROSS));
        }

        // One spare chunk on every side so pieces can look at their neighbours, and an odd width so
        // the region has a true centre chunk.
        int side = across + 2;
        if (side % 2 == 0) {
            side++;
        }
        int firstX = (minChunkX + maxChunkX) / 2 - side / 2;
        int firstZ = (minChunkZ + maxChunkZ) / 2 - side / 2;
        List<ChunkAccess> chunks = new ArrayList<>(side * side);
        for (int dz = 0; dz < side; dz++) {
            for (int dx = 0; dx < side; dx++) {
                chunks.add(sandboxChunk(new ChunkPos(firstX + dx, firstZ + dz), level, generator, biomes, biome));
            }
        }

        CaptureRegion region = new CaptureRegion(level, chunks, side);
        region.setCurrentlyGenerating(() -> "Just Enough Structures preview of " + structureId);
        guard.placing(region);
        StructureManager structureManager = level.structureManager().forWorldGenRegion(region);
        SANDBOX_STRUCTURES.set(structureManager);
        SANDBOX_RANDOM.set(new XoroshiroRandomSource(seed));
        TemplatePlacements.begin();
        if (FOR_EDIT.get() != null) {
            TemplatePlacements.record();
        }
        SpawnerPools.begin();
        SpawnerPools.Recorded recorded = SpawnerPools.Recorded.NONE;
        try {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                    ChunkPos pos = new ChunkPos(cx, cz);
                    // Seeded the way ChunkGenerator.applyBiomeDecoration seeds structure placement.
                    WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(RandomSupport.generateUniqueSeed()));
                    long decorationSeed = random.setDecorationSeed(seed, pos.getMinBlockX(), pos.getMinBlockZ());
                    random.setFeatureSeed(decorationSeed, 0, structure.step().ordinal());
                    BoundingBox writable = new BoundingBox(pos.getMinBlockX(), Levels.minY(level), pos.getMinBlockZ(),
                            pos.getMaxBlockX(), Levels.maxY(level), pos.getMaxBlockZ());
                    checkpoint();
                    region.placing(pos);
                    start.placeInChunk(region, structureManager, generator, random, writable, pos);
                }
            }
            region.placing(null);
            checkpoint();
            postProcess(region, chunks);
            rest();
        } finally {
            SANDBOX_STRUCTURES.remove();
            SANDBOX_RANDOM.remove();
            TemplatePlacements.end();
            recorded = SpawnerPools.end();
        }
        List<TemplatePlacements.Placed> placed = TemplatePlacements.recorded();

        ContainerSources.Found sources = ContainerSources.find(start, level.getStructureManager(), region.filledBy(), level.getServer().getResourceManager());
        Map<Long, ListTag> spawnerPools = SpawnerPools.resolve(recorded.pools(), level.getServer().getResourceManager());
        StructureSnapshot snapshot = snapshot(structureId, seed, terrain, region, chunks, start.getPieces().size(), sources, spawnerPools,
                recorded.touched());
        if (snapshot == null) {
            attempts.add(Component.translatable("screen.justenoughstructures.attempt.placed_nothing", terrain.name()));
            return null;
        }
        attempts.add(Component.translatable("screen.justenoughstructures.attempt.blocks", terrain.name(), snapshot.blockCount()));
        EditLayout[] forEdit = FOR_EDIT.get();
        if (forEdit != null) {
            forEdit[0] = EditLayout.of(snapshot, start, level.getStructureManager(), placed);
        }
        return snapshot;
    }

    /** Returns what {@code ServerLevel.structureManager()} should return on this thread, or null to leave it alone. */
    public static StructureManager sandboxStructures() {
        return SANDBOX_STRUCTURES.get();
    }

    /** Returns the random {@code LegacyRandomSourceMixin} uses in place of a real world's random, or null outside a capture. */
    public static RandomSource sandboxRandom() {
        return SANDBOX_RANDOM.get();
    }

    /**
     * Runs {@code action} on this thread as though a structure were being placed into a sandbox of
     * plain land three chunks across around {@code centre}, with the real world guarded the way it
     * is during a capture. For tests.
     */
    public static <T> T inSandbox(ServerLevel level, ChunkPos centre, Supplier<T> action) {
        return inSandbox(level, centre, STEP_NANOS, sandbox -> action.get());
    }

    /**
     * The same, passing {@code action} the sandbox as structure code gets it, and stopping it like
     * structure code once it has run for {@code stepNanos}. For tests.
     */
    public static <T> T inSandbox(ServerLevel level, ChunkPos centre, long stepNanos, Function<WorldGenLevel, T> action) {
        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        Holder<Biome> biome = Regs.holderOrThrow(biomes, Biomes.PLAINS);
        SandboxChunkGenerator generator = new SandboxChunkGenerator(new FixedBiomeSource(biome), SandboxTerrain.LAND, level);
        List<ChunkAccess> chunks = new ArrayList<>();
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                chunks.add(sandboxChunk(new ChunkPos(Levels.chunkX(centre) + dx, Levels.chunkZ(centre) + dz), level, generator, biomes, biome));
            }
        }
        CaptureRegion region = new CaptureRegion(level, chunks, 1);
        RealWorldGuard.Sandbox guard = RealWorldGuard.begin(level, "a test sandbox");
        SANDBOX_STRUCTURES.set(level.structureManager().forWorldGenRegion(region));
        SANDBOX_RANDOM.set(new XoroshiroRandomSource(0));
        WATCH.set(new Watch(stepNanos));
        try {
            guard.generating(generator);
            guard.placing(region);
            return action.apply(region);
        } finally {
            WATCH.remove();
            SANDBOX_STRUCTURES.remove();
            SANDBOX_RANDOM.remove();
            RealWorldGuard.end(guard);
        }
    }

    private static ServerLevel levelFor(MinecraftServer server, SandboxTerrain terrain) {
        ServerLevel level = switch (terrain.kind()) {
            case NETHER -> server.getLevel(Level.NETHER);
            case END -> server.getLevel(Level.END);
            default -> null;
        };
        return level != null ? level : server.overworld();
    }

    private static Holder<Biome> biomeFor(Structure structure, SandboxTerrain terrain, Registry<Biome> biomes) {
        Holder<Biome> any = null;
        for (Holder<Biome> biome : structure.biomes()) {
            if (any == null) {
                any = biome;
            }
            if (fits(biome, terrain)) {
                return biome;
            }
        }
        if (any != null) {
            return any;
        }
        return Regs.holderOrThrow(biomes, switch (terrain.kind()) {
            case NETHER -> Biomes.NETHER_WASTES;
            case END -> Biomes.THE_END;
            case OCEAN -> Biomes.OCEAN;
            default -> Biomes.PLAINS;
        });
    }

    private static ProtoChunk sandboxChunk(ChunkPos pos, ServerLevel level, SandboxChunkGenerator generator,
                                           Registry<Biome> biomes, Holder<Biome> biome) {
        SandboxTerrain terrain = generator.terrain();
        LevelChunkSection[] sections = new LevelChunkSection[level.getSectionsCount()];
        for (int i = 0; i < sections.length; i++) {
            int minY = SectionPos.sectionToBlockCoord(level.getSectionYFromSectionIndex(i));
            BlockState bottom = terrain.stateAt(minY);
            boolean uniform = true;
            for (int y = 1; y < 16 && uniform; y++) {
                uniform = terrain.stateAt(minY + y) == bottom;
            }
            //? if >=26.1 {
            /*PalettedContainerFactory containers = level.palettedContainerFactory();
            LevelChunkSection section = new LevelChunkSection(
                    new PalettedContainer<>(uniform ? bottom : Blocks.AIR.defaultBlockState(), containers.blockStatesStrategy()),
                    new PalettedContainer<>(biome, containers.biomeStrategy()));
            *///?} else {
            LevelChunkSection section = new LevelChunkSection(
                    new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, uniform ? bottom : Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES),
                    new PalettedContainer<>(biomes.asHolderIdMap(), biome, PalettedContainer.Strategy.SECTION_BIOMES));
            //?}
            if (!uniform) {
                for (int y = 0; y < 16; y++) {
                    BlockState state = terrain.stateAt(minY + y);
                    if (state.isAir()) {
                        continue;
                    }
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) {
                            section.setBlockState(x, y, z, state, false);
                        }
                    }
                }
            }
            sections[i] = section;
        }
        //? if >=26.1 {
        /*ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, sections, new ProtoChunkTicks<>(), new ProtoChunkTicks<>(), level,
                level.palettedContainerFactory(), null);
        *///?} else {
        ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, sections, new ProtoChunkTicks<>(), new ProtoChunkTicks<>(), level, biomes, null);
        //?}
        // FEATURES is the step structures are placed in. Anything later wants a light engine.
        //? if >=1.21 {
        /*chunk.setPersistedStatus(ChunkStatus.FEATURES);
        *///?} else {
        chunk.setStatus(ChunkStatus.FEATURES);
        //?}
        Heightmap.primeHeightmaps(chunk, EnumSet.allOf(Heightmap.Types.class));
        return chunk;
    }

    /** The shape updates a chunk gets when it's promoted to a full chunk, e.g. fences joining up. */
    private static void postProcess(CaptureRegion region, List<ChunkAccess> chunks) {
        for (ChunkAccess chunk : chunks) {
            ShortList[] lists = chunk.getPostProcessing();
            for (int i = 0; i < lists.length; i++) {
                if (lists[i] == null || lists[i].isEmpty()) {
                    continue;
                }
                short[] packed = lists[i].toShortArray();
                lists[i].clear();
                int sectionY = chunk.getSectionYFromSectionIndex(i);
                for (short s : packed) {
                    BlockPos pos = ProtoChunk.unpackOffsetCoordinates(s, sectionY, chunk.getPos());
                    BlockState state = region.getBlockState(pos);
                    if (state.getBlock() instanceof LiquidBlock) {
                        continue;
                    }
                    BlockState updated = Block.updateFromNeighbourShapes(state, region, pos);
                    if (updated != state) {
                        region.setBlock(pos, updated, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    }
                }
            }
        }
    }

    /**
     * Blocks that aren't the flat terrain the chunks started with. Some structure code writes
     * straight into chunk sections instead of through the region, like the legs, pillars and arches
     * YUNG's and Repurposed Structures' processors add, so those never show up in written(). A
     * section whose palette holds nothing the terrain doesn't is skipped without looking inside.
     */
    private static LongArrayList changedFromTerrain(SandboxTerrain terrain, List<ChunkAccess> chunks) {
        LongArrayList changed = new LongArrayList();
        for (ChunkAccess chunk : chunks) {
            LevelChunkSection[] sections = chunk.getSections();
            for (int i = 0; i < sections.length; i++) {
                int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
                Set<BlockState> baseline = new HashSet<>();
                for (int y = 0; y < 16; y++) {
                    baseline.add(terrain.stateAt(minY + y));
                }
                if (!sections[i].getStates().maybeHas(state -> !state.isAir() && !baseline.contains(state))) {
                    continue;
                }
                int baseX = chunk.getPos().getMinBlockX();
                int baseZ = chunk.getPos().getMinBlockZ();
                for (int y = 0; y < 16; y++) {
                    BlockState ground = terrain.stateAt(minY + y);
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            BlockState state = sections[i].getBlockState(x, y, z);
                            if (!state.isAir() && state != ground) {
                                changed.add(BlockPos.asLong(baseX + x, minY + y, baseZ + z));
                            }
                        }
                    }
                }
            }
        }
        return changed;
    }

    private static StructureSnapshot snapshot(ResourceLocation structureId, long seed, SandboxTerrain terrain,
                                              CaptureRegion region, List<ChunkAccess> chunks, int pieces, ContainerSources.Found sources,
                                              Map<Long, ListTag> spawnerPools, LongSet touched) {
        LongArrayList solid = new LongArrayList();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        LongOpenHashSet placed = new LongOpenHashSet(region.written());
        placed.addAll(changedFromTerrain(terrain, chunks));
        for (long packed : placed) {
            BlockPos pos = BlockPos.of(packed);
            if (region.getBlockState(pos).isAir()) {
                continue;
            }
            solid.add(packed);
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        if (solid.isEmpty()) {
            return null;
        }
        Vec3i size = new Vec3i(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        if (size.getX() > StructureSnapshot.MAX_SIZE || size.getY() > StructureSnapshot.MAX_SIZE || size.getZ() > StructureSnapshot.MAX_SIZE) {
            throw new TooLargeException(Component.translatable("screen.justenoughstructures.error.too_big", size.getX(), size.getY(), size.getZ()));
        }
        BlockPos origin = new BlockPos(minX, minY, minZ);

        // Stable order (y, then z, then x) so the same seed always gives the same snapshot.
        solid.sort((a, b) -> {
            int c = Integer.compare(BlockPos.getY(a), BlockPos.getY(b));
            if (c == 0) c = Integer.compare(BlockPos.getZ(a), BlockPos.getZ(b));
            if (c == 0) c = Integer.compare(BlockPos.getX(a), BlockPos.getX(b));
            return c;
        });

        List<BlockState> palette = new ArrayList<>();
        Object2IntOpenHashMap<BlockState> paletteIndex = new Object2IntOpenHashMap<>();
        int[] positions = new int[solid.size()];
        int[] states = new int[solid.size()];
        List<CompoundTag> blockEntities = new ArrayList<>();
        for (int i = 0; i < solid.size(); i++) {
            BlockPos pos = BlockPos.of(solid.getLong(i));
            BlockState state = region.getBlockState(pos);
            int index = paletteIndex.getOrDefault(state, -1);
            if (index < 0) {
                index = palette.size();
                palette.add(state);
                paletteIndex.put(state, index);
            }
            positions[i] = StructureSnapshot.pack(pos.getX() - minX, pos.getY() - minY, pos.getZ() - minZ);
            states[i] = index;
            if (state.hasBlockEntity()) {
                BlockEntity blockEntity = region.getBlockEntity(pos);
                if (blockEntity != null) {
                    //? if >=1.21 {
                    /*CompoundTag tag = blockEntity.saveWithFullMetadata(region.registryAccess());
                    *///?} else {
                    CompoundTag tag = blockEntity.saveWithFullMetadata();
                    //?}
                    tag.putInt("x", pos.getX() - minX);
                    tag.putInt("y", pos.getY() - minY);
                    tag.putInt("z", pos.getZ() - minZ);
                    CompoundTag source = sources.containers().get(pos.asLong());
                    if (source != null && ContainerSources.matches(source, tag)) {
                        tag.put(ContainerSources.TAG, source.copy());
                    }
                    ListTag pool = spawnerPools.get(pos.asLong());
                    if (pool != null && SpawnerPools.matches(pool, tag)) {
                        tag.put(SpawnerPools.TAG, pool.copy());
                    }
                    TrialSpawners.describe(tag, region.getLevel().getServer().getResourceManager());
                    // A spawner a processor changed gets its mob from the processor, not the template.
                    CompoundTag spawner = sources.spawners().get(pos.asLong());
                    if (spawner != null && !touched.contains(pos.asLong()) && ContainerSources.spawnerMatches(spawner, state, tag)) {
                        tag.put(ContainerSources.SPAWNER_TAG, spawner.copy());
                    }
                    blockEntities.add(tag);
                }
            }
        }

        List<CompoundTag> entities = new ArrayList<>();
        for (ChunkAccess chunk : chunks) {
            for (CompoundTag entity : ((ProtoChunk) chunk).getEntities()) {
                CompoundTag copy = entity.copy();
                ListTag pos = Nbt.list(copy, "Pos", Tag.TAG_DOUBLE);
                if (pos.size() == 3) {
                    ListTag local = new ListTag();
                    local.add(DoubleTag.valueOf(Nbt.getDouble(pos, 0) - minX));
                    local.add(DoubleTag.valueOf(Nbt.getDouble(pos, 1) - minY));
                    local.add(DoubleTag.valueOf(Nbt.getDouble(pos, 2) - minZ));
                    copy.put("Pos", local);
                }
                entities.add(copy);
            }
        }

        return new StructureSnapshot(structureId, seed, terrain, origin, size, palette, positions, states, blockEntities, entities, pieces);
    }

    private static long elapsed(long started) {
        return (System.nanoTime() - started) / 1_000_000L;
    }

    /** Thrown when a capture is refused because of what the structure is or does, with the reason to show. */
    private abstract static class Refused extends RuntimeException {
        final Component reason;

        Refused(Component reason) {
            this.reason = reason;
        }
    }

    private static final class TooLargeException extends Refused {
        TooLargeException(Component reason) {
            super(reason);
        }
    }

    /** Thrown when a call into structure code runs past its time limit. */
    private static final class TookTooLong extends Refused {
        TookTooLong() {
            super(Component.translatable("screen.justenoughstructures.error.never_finished"));
        }
    }
}
