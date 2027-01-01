package com.finndog.justenoughstructures.capture;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.CapturePlaces.Place;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.shorts.ShortList;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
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
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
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
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.ticks.ProtoChunkTicks;
//? if >=1.21.11 {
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
    private static final int MAX_CHUNKS_ACROSS = StructureSnapshot.MAX_SIZE / 16;
    /**
     * One capture at a time. Previews, the list's pictures and the loot index run on different
     * threads, and structure code leans on caches that aren't safe to share. Fair, so a preview is
     * next once the capture in progress stops for it.
     */
    private static final ReentrantLock LOCK = new ReentrantLock(true);
    /** Threads making a capture someone is waiting to see. Background captures stop for these. */
    private static final Set<Thread> FOREGROUND = ConcurrentHashMap.newKeySet();
    /**
     * Limits for trying other places when a structure finds nowhere to start: places in all, and
     * a time cap. Counted in places, not time, so a preview comes out the same on slow and fast
     * machines. The time cap is only a safety net, and hitting it is a temporary failure.
     */
    private static final int OTHER_PLACES = 224;
    private static final long OTHER_PLACES_NANOS = 30_000_000_000L;
    /**
     * Time limit for one call into structure code: finding its start, or placing one chunk of it.
     * Some pieces walk up to find the Nether's roof, or down to find ground, with no limit, and the
     * sandbox has neither. Such a call would otherwise hold the capture lock forever, and every other
     * capture waits on that lock.
     */
    private static final long STEP_NANOS = TimeUnit.MINUTES.toNanos(2);
    /** The sandbox while this thread is placing a capture. */
    private static final ThreadLocal<Sandbox> SANDBOX = new ThreadLocal<>();

    /**
     * The sandbox's structures, for {@code ServerLevelMixin}, and the random that stands in for the
     * real world's. Structures is null where a test sets only the random.
     */
    private record Sandbox(StructureManager structures, RandomSource random) {
    }

    private StructureCapture() {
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
        CaptureResult result = capture(server, structureId, seed, unwanted, false, layout);
        return new ForEdit(result, result != null && result.succeeded() ? layout[0] : null);
    }

    /**
     * Captures a structure. {@code unwanted} is checked as it's placed; once it returns true (the
     * player who asked moved on or left, or the world closed) the capture stops and returns null,
     * releasing the world.
     */
    public static CaptureResult capture(MinecraftServer server, ResourceLocation structureId, long seed, BooleanSupplier unwanted) {
        return capture(server, structureId, seed, unwanted, false, null);
    }

    /** A capture in the background or not, and keeping the edit dimension's layout in {@code forEdit} if given. */
    private static CaptureResult capture(MinecraftServer server, ResourceLocation structureId, long seed, BooleanSupplier unwanted,
                                         boolean background, EditLayout[] forEdit) {
        boolean foreground = !background;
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
            CaptureContext context = CaptureContext.beginCapture(background, unwanted, forEdit, STEP_NANOS);
            LoadedPieces.begin();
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
                    context.notLoaded.forEach(server.getStructureManager()::remove);
                }
                try {
                    // Evict pieces this capture loaded, if there are too many (see LoadedPieces).
                    LoadedPieces.end(server);
                } finally {
                    CaptureContext.end();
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
        while (true) {
            try {
                return capture(server, structureId, seed, unwanted, true, null);
            } catch (GaveWay e) {
                // The lock is fair, so this queues up behind the preview.
            }
        }
    }

    /** Records a template that failed to load, if a capture on this thread asked for it. */
    public static void couldntLoad(ResourceLocation id) {
        CaptureContext context = CaptureContext.current();
        if (context != null && context.notLoaded != null) {
            context.notLoaded.add(id);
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
        //? if >=1.21.11 {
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
        SANDBOX.set(new Sandbox(null, random));
        try {
            return action.get();
        } finally {
            SANDBOX.remove();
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
        CaptureContext context = CaptureContext.current();
        if (context == null) {
            return;
        }
        // Start the time limit for the next call into structure code.
        context.startStep();
        if (context.unwanted != null && context.unwanted.getAsBoolean()) {
            throw new Unwanted();
        }
        if (!context.background) {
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
        CaptureContext context = CaptureContext.current();
        if (context == null) {
            return;
        }
        context.read();
        if (context.overTime()) {
            throw new TookTooLong();
        }
    }

    /** Marks structure code as returned. What reads the sandbox after this is JES code and isn't timed. */
    private static void rest() {
        CaptureContext context = CaptureContext.current();
        if (context != null) {
            context.rest();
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
        List<SandboxTerrain> terrains = CapturePlaces.terrainsFor(structure);

        Round usual = round(server, structureId, holder.get(), terrains, seed, null, attempts, started);
        if (usual.result() != null) {
            return usual.result();
        }
        // Some only work in their mod's dimension, like Twilight Forest's troll cave on 1.20.1, which
        // asks the dimension it's in for its sea level and crashes anywhere else. A structure that
        // finds nowhere to start is tried there too, as that dimension can have a different height.
        Component crash = usual.crash();
        ServerLevel dimension = null;
        ServerLevel own = CapturePlaces.ownDimension(server, structure);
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
        CaptureResult found = tryPlaces(server, structureId, holder.get(), CapturePlaces.otherPlaces(structure, terrains, seed, biomes, dimension), attempts, started);
        if (found != null) {
            return found;
        }
        attempts.add(Component.translatable("screen.justenoughstructures.attempt.other_places"));
        // Some only start in chunks on a grid of their own, like Mine Cells' prison, and none of the
        // spots above may be on it. A start refused there costs almost nothing.
        found = tryPlaces(server, structureId, holder.get(), CapturePlaces.gridPlaces(terrains.get(0), seed, dimension), attempts, started);
        if (found != null) {
            return found;
        }
        attempts.add(Component.translatable("screen.justenoughstructures.attempt.grid"));
        // Some only start where their biome meets another, like Integrated Villages' pirate village,
        // which wants land in sight of its sea. The sandbox has one biome all over, so spots like that
        // are looked for in the dimension's own biome layout, and the structure sees that layout.
        List<Place> edges = CapturePlaces.edgePlaces(server, structure, terrains.get(0), seed, dimension);
        if (!edges.isEmpty()) {
            found = tryPlaces(server, structureId, holder.get(), edges, attempts, started);
            if (found != null) {
                return found;
            }
            attempts.add(Component.translatable("screen.justenoughstructures.attempt.biome_edges"));
        }
        return CaptureResult.failure(nowhere(CaptureContext.current()), attempts, elapsed(started));
    }

    /**
     * Why a structure found nowhere to generate: the files its pieces are built from are missing, its
     * code refused every place without looking at any (as one that is turned off, or needs a mod that
     * isn't there, does), or it found no ground it liked.
     */
    private static Component nowhere(CaptureContext context) {
        if (!context.missing.isEmpty()) {
            return Component.translatable("screen.justenoughstructures.error.missing_template",
                    String.join(", ", context.missing.stream().map(ResourceLocation::toString).toList()));
        }
        if (context.refusedUnseen()) {
            return Component.translatable("screen.justenoughstructures.error.never_starts");
        }
        return Component.translatable("screen.justenoughstructures.error.nowhere_to_generate");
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
            Tried one = tryOne(server, structureId, structure, other, true, attempts);
            if (one.snapshot() != null) {
                return CaptureResult.success(one.snapshot(), attempts, elapsed(started));
            }
            if (one.failure() != null) {
                return CaptureResult.failure(one.failure(), attempts, elapsed(started));
            }
            if (one.started()) {
                placedNothing++;
            }
        }
        return null;
    }

    /** The outcome of trying every terrain: a result to return, if any, and the last crash, if any. */
    private record Round(CaptureResult result, Component crash) {
    }

    /** Tries the structure on each of its terrains in turn, in its usual dimension for each or the one given. */
    private static Round round(MinecraftServer server, ResourceLocation structureId, Holder<Structure> holder, List<SandboxTerrain> terrains,
                               long seed, ServerLevel dimension, List<Component> attempts, long started) {
        Component crash = null;
        for (SandboxTerrain terrain : terrains) {
            Tried one = tryOne(server, structureId, holder, new Place(terrain, seed, dimension), false, attempts);
            if (one.snapshot() != null) {
                return new Round(CaptureResult.success(one.snapshot(), attempts, elapsed(started)), null);
            }
            if (one.failure() != null && !one.crashed()) {
                return new Round(CaptureResult.failure(one.failure(), attempts, elapsed(started)), null);
            }
            if (one.crashed()) {
                crash = one.failure();
            }
        }
        return new Round(null, crash);
    }

    /**
     * How trying one place went: whether the structure found somewhere to start, what it built, and
     * why it failed, if it did. A crash is a failure in the structure's own code; any other failure
     * is a refusal, like a structure too wide or one whose code never returned.
     */
    private record Tried(boolean started, StructureSnapshot snapshot, Component failure, boolean crashed) {
    }

    /**
     * Tries the structure at one place, noting how it went in {@code attempts}. Somewhere else than
     * its usual ground, the place gets its dimension's climate and is only built on once the
     * structure finds somewhere to start there.
     */
    private static Tried tryOne(MinecraftServer server, ResourceLocation structureId, Holder<Structure> structure, Place place,
                                boolean elsewhere, List<Component> attempts) {
        SandboxTerrain terrain = place.terrain();
        try {
            if (elsewhere) {
                place = place.withClimate(CapturePlaces.climate(server, place.level(server)));
                if (!startsOn(server, structureId, structure, place)) {
                    return new Tried(false, null, null, false);
                }
                attempts.add(Component.translatable("screen.justenoughstructures.attempt.other_place", terrain.name()));
            }
            return new Tried(true, attempt(server, structureId, structure, place, attempts), null, false);
        } catch (Stopped e) {
            throw e;
        } catch (Refused e) {
            if (e instanceof TookTooLong) {
                // Logged once per structure, with where its code was, so a bug report has the cause.
                JesLog.warnOnce("capture-slow:" + structureId, "Capturing {} on {} terrain was stopped, as its own code didn't return", structureId, terrain, e);
            }
            attempts.add(Component.translatable("screen.justenoughstructures.attempt.failed", terrain.name(), e.reason));
            return new Tried(true, null, e.reason, false);
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            // Logged once per structure and kind of failure, so a bug report has the cause.
            JesLog.warnOnce("capture-crash:" + structureId + "|" + e.getClass().getName(),
                    elsewhere ? "Capturing {} on {} terrain somewhere else failed" : "Capturing {} on {} terrain failed", structureId, terrain, e);
            attempts.add(Component.translatable("screen.justenoughstructures.attempt.crashed", terrain.name(), String.valueOf(e)));
            return new Tried(true, null, Component.translatable("screen.justenoughstructures.error.crashed", String.valueOf(e)), true);
        }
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
                    : CapturePlaces.biomeFor(structure.value(), place.terrain(), level.registryAccess().registryOrThrow(Registries.BIOME));
            BiomeSource biomeSource = place.biomeSource(biome);
            SandboxChunkGenerator generator = new SandboxChunkGenerator(biomeSource, place.terrain(), level);
            guard.generating(generator);
            return start(server, structure, level, generator, biomeSource, place).isValid();
        } finally {
            RealWorldGuard.end(guard);
        }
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

    /**
     * Lays the structure out at the place's chunk, as the place command does, building nothing yet.
     * Notes whether it started, and how often its code read the terrain or a biome while it looked.
     */
    private static StructureStart start(MinecraftServer server, Holder<Structure> holder, ServerLevel level, SandboxChunkGenerator generator,
                                        BiomeSource biomeSource, Place place) {
        CaptureContext context = CaptureContext.current();
        context.finding(true);
        try {
            StructureStart start = generate(server, holder, level, generator, biomeSource, place, biome -> {
                context.read();
                return true;
            });
            context.started |= start.isValid();
            return start;
        } finally {
            context.finding(false);
        }
    }

    private static StructureStart generate(MinecraftServer server, Holder<Structure> holder, ServerLevel level, SandboxChunkGenerator generator,
                                           BiomeSource biomeSource, Place place, Predicate<Holder<Biome>> anyBiome) {
        Structure structure = holder.value();
        RandomState randomState = place.climate() != null ? place.climate() : level.getChunkSource().randomState();
        long seed = place.seed();
        ChunkPos chunk = place.chunk();
        //? if >=26.3 {
        /*// From 26.3 a structure reads the climate through a sampler of its own, made as the place command makes it.
        return structure.generate(holder, level.dimension(), server.registryAccess(), generator, biomeSource,
                randomState.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED),
                randomState, server.getStructureManager(), seed, chunk, 0, level, anyBiome);
        *///?} else if >=1.21.11 {
        /*return structure.generate(holder, level.dimension(), server.registryAccess(), generator, biomeSource,
                randomState, server.getStructureManager(), seed, chunk, 0, level, anyBiome);
        *///?} else {
        return structure.generate(server.registryAccess(), generator, biomeSource,
                randomState, server.getStructureManager(), seed, chunk, 0, level, anyBiome);
        //?}
    }

    private static StructureSnapshot captureGuarded(MinecraftServer server, ResourceLocation structureId, Holder<Structure> holder, Place place,
                                                    List<Component> attempts, ServerLevel level, RealWorldGuard.Sandbox guard) {
        Structure structure = holder.value();
        SandboxTerrain terrain = place.terrain();
        long seed = place.seed();
        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        Holder<Biome> biome = place.biome() != null ? place.biome() : CapturePlaces.biomeFor(structure, terrain, biomes);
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
        SANDBOX.set(new Sandbox(structureManager, new XoroshiroRandomSource(seed)));
        TemplatePlacements.begin();
        EditLayout[] forEdit = CaptureContext.current().forEdit;
        if (forEdit != null) {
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
            SANDBOX.remove();
            TemplatePlacements.end();
            recorded = SpawnerPools.end();
        }
        List<TemplatePlacements.Placed> placed = TemplatePlacements.recorded();

        ContainerSources.Found sources = ContainerSources.find(start, level.getStructureManager(), region.filledBy(), level.getServer().getResourceManager());
        Map<Long, ListTag> spawnerPools = SpawnerPools.resolve(recorded.pools(), level.getServer().getResourceManager());
        StructureSnapshot snapshot = snapshot(structureId, seed, terrain, region, chunks, start.getPieces().size(), sources, spawnerPools,
                recorded.touched(), templates(start, level.getStructureManager()));
        if (snapshot == null) {
            attempts.add(Component.translatable("screen.justenoughstructures.attempt.placed_nothing", terrain.name()));
            for (StructurePiece piece : start.getPieces()) {
                PieceTemplates.missing(piece, level.getStructureManager(), CaptureContext.current().missing::add);
            }
            return null;
        }
        attempts.add(Component.translatable("screen.justenoughstructures.attempt.blocks", terrain.name(), snapshot.blockCount()));
        if (forEdit != null) {
            forEdit[0] = EditLayout.of(snapshot, start, level.getStructureManager(), placed);
        }
        return snapshot;
    }

    /** Returns what {@code ServerLevel.structureManager()} should return on this thread, or null to leave it alone. */
    public static StructureManager sandboxStructures() {
        Sandbox sandbox = SANDBOX.get();
        return sandbox != null ? sandbox.structures() : null;
    }

    /** Returns the random {@code LegacyRandomSourceMixin} uses in place of a real world's random, or null outside a capture. */
    public static RandomSource sandboxRandom() {
        Sandbox sandbox = SANDBOX.get();
        return sandbox != null ? sandbox.random() : null;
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
        SANDBOX.set(new Sandbox(level.structureManager().forWorldGenRegion(region), new XoroshiroRandomSource(0)));
        CaptureContext.beginSandbox(stepNanos);
        try {
            guard.generating(generator);
            guard.placing(region);
            return action.apply(region);
        } finally {
            CaptureContext.end();
            SANDBOX.remove();
            RealWorldGuard.end(guard);
        }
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
            //? if >=1.21.11 {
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
        //? if >=1.21.11 {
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

    /**
     * The templates a structure's pieces place, those its code places too, as the scan only sees the
     * pools of a structure with pools. A piece that can't be read is left out.
     */
    private static Set<ResourceLocation> templates(StructureStart start, StructureTemplateManager manager) {
        Set<ResourceLocation> out = new HashSet<>();
        for (StructurePiece piece : start.getPieces()) {
            try {
                PieceTemplates.each(piece, manager, (id, template) -> out.add(id));
            } catch (RuntimeException e) {
                JesLog.debug("Couldn't read the templates of a piece", e);
            }
        }
        return out;
    }

    private static StructureSnapshot snapshot(ResourceLocation structureId, long seed, SandboxTerrain terrain,
                                              CaptureRegion region, List<ChunkAccess> chunks, int pieces, ContainerSources.Found sources,
                                              Map<Long, ListTag> spawnerPools, LongSet touched, Set<ResourceLocation> templates) {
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

        return new StructureSnapshot(structureId, seed, terrain, origin, size, palette, positions, states, blockEntities, entities, pieces, templates);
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
