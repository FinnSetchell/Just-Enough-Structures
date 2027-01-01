package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Levels;
import java.util.function.Supplier;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Stand-ins for other mods' rules on where a structure may start, put on a vanilla structure for one
 * capture on this thread only, through {@code StartRulesMixin}. Each copies what the mod's code checks,
 * as read in its jar, and refuses the start where the mod would.
 */
public final class StartRules {
    /** Where a structure may start. */
    public interface Rule {
        boolean allows(Structure.GenerationContext context);
    }

    private record On(Structure structure, Rule rule) {
    }

    private static final ThreadLocal<On> ON = new ThreadLocal<>();
    /** The height of the template the ceiling rule hangs, and the lowest its bottom may go, as the hanging spire's min_y_allowed. */
    private static final int HANGING_HEIGHT = 24;
    private static final int LOWEST_HANGING = 40;

    private StartRules() {
    }

    /** Runs {@code action} with {@code structure} starting only where {@code rule} allows, on this thread. */
    public static <T> T with(Structure structure, Rule rule, Supplier<T> action) {
        ON.set(new On(structure, rule));
        try {
            return action.get();
        } finally {
            ON.remove();
        }
    }

    /** Whether the rule on this thread refuses {@code structure} a start here. */
    public static boolean refuses(Structure structure, Structure.GenerationContext context) {
        On on = ON.get();
        return on != null && on.structure() == structure && !on.rule().allows(context);
    }

    /**
     * Hangs from a roof, as Better Nether's ghast hive does through BCLib's TemplateStructure with
     * "ceil" placement (bclib 3.0.18): down the column from four below the generator's top, the first
     * plain air under a solid block, at least the template's height above sea level, with air for most
     * of the template's height under it. Moog's Nether Structures' hanging spire (MSL 4.1.1,
     * GeneralUtils.getCeilingTop) also wants all of it above its min_y_allowed of 40.
     */
    public static boolean underHighRoof(Structure.GenerationContext context) {
        ChunkGenerator generator = context.chunkGenerator();
        NoiseColumn column = generator.getBaseColumn(context.chunkPos().getMinBlockX(), context.chunkPos().getMinBlockZ(),
                context.heightAccessor(), context.randomState());
        int lowest = generator.getSeaLevel() + HANGING_HEIGHT;
        int top = generator.getMinY() + generator.getGenDepth() - 4;
        int y = top - 1;
        BlockState state = column.getBlock(y + 1);
        for (; y < top && y >= lowest; y--) {
            BlockState above = state;
            state = column.getBlock(y);
            if (isAir(state) && !isAir(above)) {
                break;
            }
        }
        if (y >= top || y < lowest || y - HANGING_HEIGHT + 1 < LOWEST_HANGING) {
            return false;
        }
        int air = 0;
        for (int i = y; i > y - HANGING_HEIGHT; i--) {
            air += isAir(column.getBlock(i)) ? 1 : 0;
        }
        return air >= HANGING_HEIGHT * 0.6;
    }

    /** From 26.4 a column answers null for a solid block (NoiseColumn.SOLID). */
    private static boolean isAir(BlockState state) {
        return state != null && state.is(Blocks.AIR);
    }

    /**
     * Starts only in chunks on a grid, as Mine Cells' promenade wall does (minecells 2.0.0,
     * GridBasedStructure.canSpawn for promenade_wall_x): chunk x 32 more than a multiple of 64 and chunk
     * z a multiple of 16. Its prison's grid (both 8 more than a multiple of 16) isn't used here, as two
     * of the random spots a capture of the test's structure tries are on it.
     */
    public static boolean onMineCellsGrid(Structure.GenerationContext context) {
        return Math.abs(Math.floorMod(Levels.chunkX(context.chunkPos()), 64)) == 32 && Math.floorMod(Levels.chunkZ(context.chunkPos()), 16) == 0;
    }

    /**
     * Starts only with the top block of the ground between y 65 and 85 at two corners of its chunk, as
     * Kobolds' den does (kobolds 4.0.3, AbstractKoboldStructure.findGenerationPoint and heightCheck).
     */
    public static boolean onKoboldHills(Structure.GenerationContext context) {
        return koboldHeight(context, context.chunkPos().getMinBlockX(), context.chunkPos().getMinBlockZ())
                && koboldHeight(context, context.chunkPos().getMaxBlockX(), context.chunkPos().getMaxBlockZ());
    }

    private static boolean koboldHeight(Structure.GenerationContext context, int x, int z) {
        int y = context.chunkGenerator().getFirstOccupiedHeight(x, z, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, context.heightAccessor(), context.randomState());
        return y > 64 && y < 86;
    }

    /** Reads the ground under the chunk and refuses, as a structure that finds no ground it likes. */
    public static boolean noGroundLiked(Structure.GenerationContext context) {
        context.chunkGenerator().getBaseColumn(context.chunkPos().getMinBlockX(), context.chunkPos().getMinBlockZ(),
                context.heightAccessor(), context.randomState());
        return false;
    }

    /**
     * Never starts, without looking at anything, as a structure its mod has turned off: YUNG's Better
     * Dungeons' small Nether dungeon returns no start first thing when its setting is off.
     */
    public static boolean never(Structure.GenerationContext context) {
        return false;
    }
}
