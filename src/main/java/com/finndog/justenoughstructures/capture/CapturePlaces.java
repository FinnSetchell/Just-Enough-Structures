package com.finndog.justenoughstructures.capture;

import com.finndog.justenoughstructures.Regs;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Where to try a structure that finds nowhere to start on its usual ground: other biomes, other
 * seeds at other spots, a mod's own dimension, and spots where its biome meets another. Also the
 * terrains, worlds, biomes and climates a capture uses for a place.
 */
final class CapturePlaces {
    private static final ChunkPos START_CHUNK = new ChunkPos(0, 0);
    /** Seeds and spots to try per terrain, and biomes at most. */
    private static final int OTHER_SPOTS = 24;
    private static final int MOST_BIOMES = 64;
    /** How many spots where a structure's biome meets another to try, how many rings out to look for them, and how many chunks apart. */
    private static final int EDGE_SPOTS = 24;
    private static final int EDGE_RINGS = 48;
    private static final int EDGE_STEP = 2;
    /** Chunks apart, and how far out, on the grid of chunks tried for structures that only start in some. */
    private static final int GRID_STEP = 8;
    private static final int GRID_SIZE = 64;
    /** Climates made for worlds that have none, by dimension, and the server they belong to. */
    private static final Map<ResourceKey<Level>, RandomState> CLIMATES = new HashMap<>();
    private static WeakReference<MinecraftServer> climatesFor = new WeakReference<>(null);

    private CapturePlaces() {
    }

    /**
     * Where to try starting a structure: terrain, biome, chunk, seed, climate, dimension and the
     * biomes the structure sees around it. A null biome, climate or dimension means the terrain's
     * usual one; null biomes around it mean the place's one biome everywhere.
     */
    record Place(SandboxTerrain terrain, Holder<Biome> biome, ChunkPos chunk, long seed, RandomState climate, ServerLevel dimension,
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

    /**
     * Where else to try a structure, most likely first: its other biomes on its likeliest ground, high
     * ground in its land biomes, mountains first, other seeds at other spots, a cave under its
     * likeliest ground, a hill for land or under a high roof for the Nether, and then the same on the
     * rest of its terrains.
     */
    static List<Place> otherPlaces(Structure structure, List<SandboxTerrain> terrains, long seed, Registry<Biome> biomes,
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
        if (first.kind() == SandboxTerrain.NETHER) {
            // After the low cave, so a structure that builds there now still does.
            out.add(new Place(SandboxTerrain.NETHER_CAVERN, null, START_CHUNK, seed, dimension));
            addSpots(out, SandboxTerrain.NETHER_CAVERN, seed, dimension);
        }
        if (first.kind() == SandboxTerrain.LAND) {
            // After the rest of its land, so a structure that builds there now still does.
            out.add(new Place(SandboxTerrain.HILL, null, START_CHUNK, seed, dimension));
            addSpots(out, SandboxTerrain.HILL, seed, dimension);
        }
        for (SandboxTerrain terrain : terrains.subList(1, terrains.size())) {
            addBiomes(out, structure, terrain, seed, biomes, dimension);
        }
        for (SandboxTerrain terrain : terrains.subList(1, terrains.size())) {
            addSpots(out, terrain, seed, dimension);
        }
        return out;
    }

    /**
     * Chunks on a grid every 8 chunks, 64 across, for structures that only start in some chunks and
     * pick their own spots, like Mine Cells' prison, which wants chunk x and z each 8 more than a
     * multiple of 16. Chunk 0, 0 has been tried already.
     */
    static List<Place> gridPlaces(SandboxTerrain terrain, long seed, ServerLevel dimension) {
        List<Place> out = new ArrayList<>();
        for (int x = 0; x < GRID_SIZE; x += GRID_STEP) {
            for (int z = 0; z < GRID_SIZE; z += GRID_STEP) {
                if (x != 0 || z != 0) {
                    out.add(new Place(terrain, null, new ChunkPos(x, z), seed, dimension));
                }
            }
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
    static List<Place> edgePlaces(MinecraftServer server, Structure structure, SandboxTerrain terrain, long seed, ServerLevel dimension) {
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
        BiomeSource layout = MultiNoiseBiomeSource.createFromPreset(Regs.holderOrThrow(
                server.registryAccess().registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST), preset));
        // A world's biome source reaches it through its dimension's stem, where mods that change biome
        // layouts set the source up (Biolith ties it to its dimension type there, and fails without).
        // So this one gets a stem too, as if the dimension were generated from noise.
        ResourceKey<NoiseGeneratorSettings> settings = level.dimension() == Level.NETHER ? NoiseGeneratorSettings.NETHER : NoiseGeneratorSettings.OVERWORLD;
        new LevelStem(level.dimensionTypeRegistration(), new NoiseBasedChunkGenerator(layout,
                Regs.holderOrThrow(server.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS), settings)));
        return layout;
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
    static ServerLevel ownDimension(MinecraftServer server, Structure structure) {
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
    static RandomState climate(MinecraftServer server, ServerLevel level) {
        if (level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator) {
            return level.getChunkSource().randomState();
        }
        // Only reached while holding the capture lock, so these need no other synchronisation.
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

    static ServerLevel levelFor(MinecraftServer server, SandboxTerrain terrain) {
        ServerLevel level = switch (terrain.kind()) {
            case NETHER -> server.getLevel(Level.NETHER);
            case END -> server.getLevel(Level.END);
            default -> null;
        };
        return level != null ? level : server.overworld();
    }

    static Holder<Biome> biomeFor(Structure structure, SandboxTerrain terrain, Registry<Biome> biomes) {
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
}
