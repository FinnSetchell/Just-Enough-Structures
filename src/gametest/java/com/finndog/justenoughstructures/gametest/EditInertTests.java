package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.EditDataTests.check;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.capture.EditLayout;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.gametest.mixin.EntityManagerAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplatePaletteAccessor;
import com.finndog.justenoughstructures.server.EditCopies;
import com.finndog.justenoughstructures.server.EditMobs;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A structure JES places in an edit plot is as inert as one world generation places: nothing in it
 * reacts to being placed, starts working, or ticks until a player does something, so a plot starts
 * with no changes nobody made. Each test lays out a small template of its own in the outpost's plot,
 * well above the outpost, and places it as a structure is placed there.
 */
public final class EditInertTests {
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    private static final ResourceLocation TEMPLATE = Ids.parse("justenoughstructures_gametest:inert");

    private EditInertTests() {
    }

    /**
     * Blocks whose placing code would change them stay as the template has them: two rails side by side
     * that would turn to join, redstone dust that would work out it has no power, and a carved pumpkin on
     * two snow blocks that would become a snow golem.
     */
    public static void editPlacingDoesNotReact(GameTestHelper helper) {
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState rail = Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, RailShape.EAST_WEST);
        BlockState dust = Blocks.REDSTONE_WIRE.defaultBlockState().setValue(BlockStateProperties.POWER, 15);
        List<StructureTemplate.StructureBlockInfo> blocks = new ArrayList<>();
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 3; z++) {
                blocks.add(block(x, 0, z, x == 6 && z == 1 ? Blocks.SNOW_BLOCK.defaultBlockState() : stone, null));
            }
        }
        blocks.add(block(0, 1, 0, rail, null));
        blocks.add(block(0, 1, 1, rail, null));
        blocks.add(block(3, 1, 1, dust, null));
        blocks.add(block(6, 1, 1, Blocks.SNOW_BLOCK.defaultBlockState(), null));
        blocks.add(block(6, 2, 1, Blocks.CARVED_PUMPKIN.defaultBlockState(), null));
        StructureTemplate template = template(new Vec3i(7, 3, 3), blocks, List.of());
        PlacedStructure[] made = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    made[0] = placeAbove(plot, template);
                    return true;
                },
                plot -> {
                    checkUnchanged(plot, made[0], "the rails, dust and pumpkin");
                    return true;
                }), () -> { });
    }

    /**
     * A loot chest JES places gives a mod that swaps loot chests for its own, as Lootr does, nothing to
     * react to: its block entity isn't started, and it doesn't read its loot table while it's in the world.
     */
    public static void editLootChestsStayAsPlaced(GameTestHelper helper) {
        CompoundTag loot = new CompoundTag();
        loot.putString("LootTable", "minecraft:chests/simple_dungeon");
        List<StructureTemplate.StructureBlockInfo> blocks = List.of(block(0, 0, 0, Blocks.STONE.defaultBlockState(), null),
                block(0, 1, 0, Blocks.CHEST.defaultBlockState(), loot));
        StructureTemplate template = template(new Vec3i(1, 2, 1), blocks, List.of());
        PlacedStructure[] made = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    SwappedLoot.watch(true);
                    made[0] = placeAbove(plot, template);
                    return true;
                },
                plot -> {
                    List<BlockPos> swapped = SwappedLoot.swap(plot);
                    check(swapped.isEmpty(), "a mod that swaps loot chests swapped containers JES placed, at " + swapped);
                    checkUnchanged(plot, made[0], "the loot chest");
                    return true;
                }), () -> SwappedLoot.watch(false));
    }

    /**
     * A block a template has data for keeps it as placed: the block entity JES makes for it isn't removed
     * again as the data goes in, which a mod hears as the block going. Create's redstone link, told so,
     * has the blocks around the one it hangs on look at it again, and drops off where that one isn't
     * placed yet, as a block later in the template isn't. A comparator standing on stone stands in for it.
     */
    public static void editBlockDataRemovesNothing(GameTestHelper helper) {
        CompoundTag data = new CompoundTag();
        data.putInt("OutputSignal", 0);
        // The comparator first, before the stone it stands on, as a template can keep a block before the one it hangs on.
        List<StructureTemplate.StructureBlockInfo> blocks = List.of(block(0, 1, 0, Blocks.COMPARATOR.defaultBlockState(), data),
                block(0, 0, 0, Blocks.STONE.defaultBlockState(), null));
        StructureTemplate template = template(new Vec3i(1, 2, 1), blocks, List.of());
        PlacedStructure[] made = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    RemovedLinks.watch(true);
                    made[0] = placeAbove(plot, template);
                    return true;
                },
                plot -> {
                    checkUnchanged(plot, made[0], "a comparator placed before the stone it stands on");
                    return true;
                }), () -> RemovedLinks.watch(false));
    }

    /**
     * An entity a template brings, other than a mob, doesn't tick in the plot: an item frame hung in
     * front of a spot its template leaves empty (a structure void) is still there after the game would
     * have dropped it, and so it would be had another mod's code in its tick changed it.
     */
    public static void editTemplateEntitiesStayAsPlaced(GameTestHelper helper) {
        List<StructureTemplate.StructureBlockInfo> blocks = List.of(block(0, 0, 0, Blocks.STONE.defaultBlockState(), null),
                block(0, 0, 1, Blocks.STONE.defaultBlockState(), null));
        PlacedStructure[] made = {null};
        long[] placedAt = {0};
        EditDataTests.play(helper, List.of(
                plot -> {
                    // Hung at local (0, 1, 0) facing north, on the spot behind it at (0, 1, 1), which the template leaves empty.
                    PlacedStructure laid = layAbove(plot, template(new Vec3i(1, 2, 2), blocks, List.of()));
                    BlockPos where = laid.pieces().get(0).offset().offset(0, 1, 0);
                    ItemFrame frame = new ItemFrame(plot.level(), where, Direction.NORTH);
                    CompoundTag nbt = save(frame);
                    Vec3 local = frame.position().subtract(Vec3.atLowerCornerOf(laid.pieces().get(0).offset()));
                    StructureTemplate withFrame = template(new Vec3i(1, 2, 2), blocks,
                            List.of(new StructureTemplate.StructureEntityInfo(local, new BlockPos(0, 1, 0), nbt)));
                    made[0] = placeAbove(plot, withFrame);
                    check(frames(plot, made[0]) == 1, frames(plot, made[0]) + " item frames were placed, not 1");
                    placedAt[0] = plot.level().getGameTime();
                    return true;
                },
                plot -> {
                    // A hanging entity looks at what it hangs on every 100 ticks.
                    if (plot.level().getGameTime() - placedAt[0] < 120) {
                        return false;
                    }
                    check(frames(plot, made[0]) == 1, "the item frame JES placed in front of a structure void ticked and dropped");
                    return true;
                }), () -> { });
    }

    /**
     * A mob a template brings counts as placed where the level can't show it yet. A plot places its
     * structure once its chunks tick their entities, or when it stops waiting for them, as a big
     * structure's can take longer. The game hides the entities of a chunk that isn't ready from every
     * search, so a mob placed there turns up in the level a moment later, and isn't a mob someone added.
     * How long a chunk takes can't be counted on here, so the test hides one and shows it again as the
     * game does.
     */
    public static void editMobsPlacedUnseenCountAsPlaced(GameTestHelper helper) {
        CompoundTag villager = new CompoundTag();
        villager.putString("id", "minecraft:villager");
        StructureTemplate template = template(new Vec3i(1, 2, 1), List.of(block(0, 0, 0, Blocks.STONE.defaultBlockState(), null)),
                List.of(new StructureTemplate.StructureEntityInfo(new Vec3(0.5, 1, 0.5), new BlockPos(0, 1, 0), villager)));
        EditDataTests.play(helper, List.of(
                plot -> {
                    ServerLevel level = plot.level();
                    PlacedStructure laid = layAbove(plot, template);
                    BlockPos at = laid.pieces().get(0).offset();
                    AABB around = new AABB(at).inflate(4);
                    if (!level.isPositionEntityTicking(at)) {
                        return false;
                    }
                    PersistentEntitySectionManager<Entity> entities = ((EntityManagerAccessor) level).jesTest$entityManager();
                    ChunkPos chunk = new ChunkPos(at.getX() >> 4, at.getZ() >> 4);
                    int hidden;
                    int unseen;
                    entities.updateChunkStatus(chunk, Visibility.HIDDEN);
                    try {
                        place(plot, laid);
                        hidden = level.getEntitiesOfClass(Mob.class, around).size();
                        unseen = laid.mobChanges(level).size();
                    } finally {
                        entities.updateChunkStatus(chunk, Visibility.TICKING);
                    }
                    check(hidden == 0, "the level showed the villager as it was placed, so this doesn't test one it can't show yet");
                    check(unseen == 0, unseen + " mob changes while the level couldn't show the villager placed");
                    check(level.getEntitiesOfClass(Mob.class, around).size() == 1, "the villager placed didn't turn up once its chunk showed its entities");
                    List<PlacedStructure.MobChange> mobs = laid.mobChanges(level);
                    check(mobs.isEmpty(), mobs.size() + " mob changes once the villager placed turned up: "
                            + mobs.stream().map(mob -> (mob.added() ? "added " : "gone ") + mob.type()).toList());
                    level.getEntitiesOfClass(Mob.class, around).forEach(Entity::discard);
                    check(laid.mobChanges(level).size() == 1, "taking the villager out isn't one mob change: " + laid.mobChanges(level));
                    return true;
                }), () -> { });
    }

    /**
     * Cave air the last structure in a plot left behind doesn't count as a change where a template has
     * air. Clearing a plot leaves every block that's air of any kind; once a section of a chunk holds
     * only air, the game keeps no air written there and reads plain air back, until a solid block goes in.
     */
    public static void editLeftoverCaveAirIsNoChange(GameTestHelper helper) {
        // Air first, so it goes into a section holding only air, as one piece's air can before another piece's blocks.
        List<StructureTemplate.StructureBlockInfo> blocks = List.of(block(0, 0, 0, Blocks.AIR.defaultBlockState(), null),
                block(3, 0, 0, Blocks.STONE.defaultBlockState(), null));
        StructureTemplate template = template(new Vec3i(4, 1, 1), blocks, List.of());
        PlacedStructure[] made = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    PlacedStructure laid = layAbove(plot, template);
                    BlockPos air = laid.pieces().get(0).offset();
                    BlockPos solid = air.east();
                    ServerLevel level = plot.level();
                    // As a structure placed before, then the plot cleared: its stone goes, its cave air stays.
                    EditCopies.quietly(() -> {
                        level.setBlock(solid, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                        level.setBlock(air, Blocks.CAVE_AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        level.setBlock(solid, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    });
                    made[0] = place(plot, laid);
                    check(level.getBlockState(air).is(Blocks.CAVE_AIR), "the cave air left behind reads as " + level.getBlockState(air)
                            + ", so this doesn't test what a reused plot does");
                    return true;
                },
                plot -> {
                    checkUnchanged(plot, made[0], "a template's air over cave air left behind");
                    return true;
                }), () -> { });
    }

    /** A structure reaching below the edit dimension's floor is lifted, so every block of it is placed and none counts as changed. */
    public static void editStructuresStayAboveTheFloor(GameTestHelper helper) {
        List<StructureTemplate.StructureBlockInfo> blocks = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, 1, 2, 1)) {
            blocks.add(block(pos.getX(), pos.getY(), pos.getZ(), Blocks.STONE.defaultBlockState(), null));
        }
        StructureTemplate template = template(new Vec3i(2, 3, 2), blocks, List.of());
        PlacedStructure[] made = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    int floor = Levels.minY(plot.level());
                    made[0] = place(plot, lay(plot, template, floor - 8));
                    BlockPos lowest = made[0].pieces().get(0).offset();
                    check(lowest.getY() >= floor, "the piece is placed from y " + lowest.getY() + ", below the floor at " + floor);
                    for (StructureTemplate.StructureBlockInfo info : blocks) {
                        BlockPos at = lowest.offset(info.pos());
                        check(plot.level().getBlockState(at).is(Blocks.STONE), "the template's stone at " + info.pos().toShortString() + " isn't placed: "
                                + plot.level().getBlockState(at));
                    }
                    return true;
                },
                plot -> {
                    checkUnchanged(plot, made[0], "a structure reaching below the floor");
                    return true;
                }), () -> { });
    }

    private static StructureTemplate.StructureBlockInfo block(int x, int y, int z, BlockState state, CompoundTag nbt) {
        return new StructureTemplate.StructureBlockInfo(new BlockPos(x, y, z), state, nbt);
    }

    /** A template of one palette, with these blocks in this order and these entities. */
    private static StructureTemplate template(Vec3i size, List<StructureTemplate.StructureBlockInfo> blocks, List<StructureTemplate.StructureEntityInfo> entities) {
        StructureTemplate template = StructureTemplateAccessor.justenoughstructures$create();
        StructureTemplateAccessor parts = (StructureTemplateAccessor) template;
        parts.justenoughstructures$size(size);
        parts.justenoughstructures$palettes().add(StructureTemplatePaletteAccessor.justenoughstructures$create(new ArrayList<>(blocks)));
        parts.justenoughstructures$entities().addAll(entities);
        return template;
    }

    /** The template laid out alone in the outpost's plot, with the outpost's preview, at the start of a chunk section well above it. */
    private static PlacedStructure layAbove(EditDataTests.Plot plot, StructureTemplate template) {
        StructureSnapshot snapshot = plot.placed().layout().snapshot();
        return lay(plot, template, ((snapshot.origin().getY() + snapshot.size().getY()) >> 4 << 4) + 48);
    }

    /** The template laid out alone in the outpost's plot at height {@code y} as laid out, at the start of a chunk. */
    private static PlacedStructure lay(EditDataTests.Plot plot, StructureTemplate template, int y) {
        EditLayout outpost = plot.placed().layout();
        BlockPos origin = outpost.snapshot().origin();
        BlockPos at = new BlockPos(origin.getX() >> 4 << 4, y, origin.getZ() >> 4 << 4);
        EditLayout.Template piece = new EditLayout.Template(TEMPLATE, template, at, Rotation.NONE, Mirror.NONE, BlockPos.ZERO);
        return PlacedStructure.in(EditSessions.plot(OUTPOST), new EditLayout(outpost.snapshot(), List.of(piece), List.of()), Map.of(), plot.level());
    }

    private static PlacedStructure placeAbove(EditDataTests.Plot plot, StructureTemplate template) {
        return place(plot, layAbove(plot, template));
    }

    /** Places a laid out structure as an edit plot places one. */
    private static PlacedStructure place(EditDataTests.Plot plot, PlacedStructure laid) {
        EditMobs.placing(() -> laid.place(plot.level()));
        laid.mobsSettled(plot.level(), false);
        return laid;
    }

    private static void checkUnchanged(EditDataTests.Plot plot, PlacedStructure made, String what) {
        List<PlacedStructure.Change> changed = made.changes(plot.level(), false).inPieces();
        check(changed.isEmpty(), changed.size() + " spots changed by themselves in " + what + ": " + EditCleanTests.named(plot.level(), changed));
    }

    private static int frames(EditDataTests.Plot plot, PlacedStructure made) {
        return plot.level().getEntitiesOfClass(ItemFrame.class, AABB.of(made.pieces().get(0).box()).inflate(2)).size();
    }

    /** An entity's data as a template keeps it. */
    private static CompoundTag save(ItemFrame frame) {
        //? if >=1.21.11 {
        /*net.minecraft.world.level.storage.TagValueOutput output = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                net.minecraft.util.ProblemReporter.DISCARDING, frame.level().registryAccess());
        frame.saveWithoutId(output);
        CompoundTag tag = output.buildResult();
        *///?} else {
        CompoundTag tag = frame.saveWithoutId(new CompoundTag());
        //?}
        tag.putString("id", "minecraft:item_frame");
        tag.remove("UUID");
        return tag;
    }
}
