package com.finndog.justenoughstructures.capture;

import com.finndog.justenoughstructures.Levels;
import java.util.List;
import java.util.concurrent.CompletableFuture;
//? if >=1.21 {
/*import com.mojang.serialization.MapCodec;
*///?} else {
import com.mojang.serialization.Codec;
import java.util.concurrent.Executor;
//?}
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
//? if <1.21.2 {
import net.minecraft.world.level.levelgen.GenerationStep;
//?}
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
//? if >=26.3 {
/*import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
*///?}

/**
 * Answers the terrain questions structures ask while they pick a spot (surface height, sea level,
 * what's in a column) from a flat {@link SandboxTerrain}. It never generates chunks itself.
 */
final class SandboxChunkGenerator extends ChunkGenerator {
    private final SandboxTerrain terrain;
    private final int minY;
    private final BlockState[] column;

    SandboxChunkGenerator(BiomeSource biomeSource, SandboxTerrain terrain, LevelHeightAccessor height) {
        super(biomeSource);
        this.terrain = terrain;
        this.minY = Levels.minY(height);
        this.column = new BlockState[height.getHeight()];
        for (int i = 0; i < column.length; i++) {
            column[i] = terrain.stateAt(minY + i);
        }
    }

    SandboxTerrain terrain() {
        return terrain;
    }

    // Never saved or sent anywhere.
    //? if >=1.21 {
    /*@Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return MapCodec.unit(this);
    }
    *///?} else {
    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return Codec.unit(this);
    }
    //?}

    // From 26.3 carving, the surface and the noise are one step, buildTerrain below.
    //? if >=1.21.2 && <26.3 {
    /*@Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState randomState, BiomeManager biomeManager,
                             StructureManager structureManager, ChunkAccess chunk) {
    }
    *///?} else if <1.21.2 {
    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState randomState, BiomeManager biomeManager,
                             StructureManager structureManager, ChunkAccess chunk, GenerationStep.Carving step) {
    }
    //?}

    //? if <26.3 {
    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structureManager, RandomState randomState, ChunkAccess chunk) {
    }
    //?}

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
    }

    @Override
    public int getGenDepth() {
        return column.length;
    }

    //? if >=26.4 {
    /*@Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender, RandomState randomState, StructureManager structureManager,
                                                       WorldGenRegion carverBiomeRegion, Set<Holder<Biome>> possibleBiomes) {
        return CompletableFuture.completedFuture(chunk);
    }
    *///?} else if >=26.3 {
    /*@Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender, RandomState randomState, StructureManager structureManager,
                                                       BiomeManager biomeManager, WorldGenRegion carverBiomeRegion, Set<Holder<Biome>> possibleBiomes) {
        return CompletableFuture.completedFuture(chunk);
    }
    *///?} else if >=1.21 {
    /*@Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState randomState, StructureManager structureManager, ChunkAccess chunk) {
        return CompletableFuture.completedFuture(chunk);
    }
    *///?} else {
    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState randomState,
                                                        StructureManager structureManager, ChunkAccess chunk) {
        return CompletableFuture.completedFuture(chunk);
    }
    //?}

    @Override
    public int getSeaLevel() {
        return terrain.seaLevel();
    }

    @Override
    public int getMinY() {
        return minY;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState randomState) {
        // Check the time limit. A structure searching for suitable ground calls this repeatedly and may never find any.
        StructureCapture.tick();
        for (int i = column.length - 1; i >= 0; i--) {
            if (type.isOpaque().test(column[i])) {
                return minY + i + 1;
            }
        }
        return Levels.minY(level);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState randomState) {
        StructureCapture.tick();
        //? if >=26.4 {
        /*// From 26.4 a column holds only which blocks are solid, and its fluids, as the flat world's does.
        NoiseColumn out = new NoiseColumn(minY, column.length);
        for (int i = 0; i < column.length; i++) {
            if (column[i].getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) {
                out.setFluid(minY + i, column[i]);
            } else if (!column[i].isAir()) {
                out.setSolid(minY + i);
            }
        }
        return out;
        *///?} else {
        return new NoiseColumn(minY, column.clone());
        //?}
    }

    //? if >=26.4 {
    /*@Override
    public void addDebugScreenInfo(java.util.function.BiConsumer<String, String> addFact, RandomState randomState, BlockPos pos, SamplerContext samplerContext) {
    }
    *///?} else if >=26.3 {
    /*@Override
    public void addDebugScreenInfo(List<String> lines, RandomState randomState, BlockPos pos, SamplerContext samplerContext) {
    }
    *///?} else {
    @Override
    public void addDebugScreenInfo(List<String> lines, RandomState randomState, BlockPos pos) {
    }
    //?}
}
