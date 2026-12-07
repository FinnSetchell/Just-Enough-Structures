package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.server.EditMobs;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;

/**
 * Editing a structure places it in the plot as its templates are: every spot a template fills holds
 * the template's own block, turned as the piece is, jigsaw blocks included, every other spot in a
 * template's box is a structure void, the preview's ground is under it, and the player is brought
 * beside it.
 */
public final class EditPlaceTests {
    /** Built from jigsaw pieces, with jigsaw blocks in its templates. */
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    /** Built from template pieces that move themselves to the ground as they're placed. */
    private static final ResourceLocation IGLOO = Ids.parse("igloo");

    private EditPlaceTests() {
    }

    public static void editPlotsHoldTheOutpostsTemplates(GameTestHelper helper) {
        // Its templates save air wherever they're empty, so it has no voids to show.
        placesItsTemplates(helper, OUTPOST, true, false);
    }

    public static void editPlotsHoldTheIglooOnItsGround(GameTestHelper helper) {
        placesItsTemplates(helper, IGLOO, false, true);
    }

    private static void placesItsTemplates(GameTestHelper helper, ResourceLocation structure, boolean jigsaws, boolean voids) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        Players.teleport(player, helper.getLevel(), start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 0.0F, 0.0F);
        EditSessions.Result entered = EditSessions.enter(player, structure);
        if (!entered.done()) {
            ServerConfig.set(before);
            helper.fail("editing " + structure + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        // A failed check is kept, so the test ends with it rather than waiting for a placement that has gone.
        String[] failed = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, failed[0]);
            PlacedStructure placed = EditSessions.placed(structure);
            helper.assertTrue(placed != null, structure + " isn't placed yet");
            try {
                check(helper, level, player, structure, placed, jigsaws, voids);
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                throw e;
            } finally {
                EditSessions.leave(player);
                ServerConfig.set(before);
            }
        });
    }

    /**
     * A mob the structure brings as it's placed stays, frozen: no AI, can't be hurt, silent. One added
     * any other way, as a spawner adds its mobs, is turned away (on Fabric, removed on the next tick).
     */
    public static void editMobsAreFrozenAndOthersTurnedAway(GameTestHelper helper) {
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        BlockPos at = EditPlots.middle(60);
        // Held as a plot's chunks are, and filled once they tick, as plots are.
        level.setChunkForced(at.getX() >> 4, at.getZ() >> 4, true);
        whenTicking(helper, level, at, () -> {
            Zombie placed = new Zombie(level);
            placed.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            Zombie spawned = new Zombie(level);
            spawned.setPos(at.getX() + 2.5, at.getY(), at.getZ() + 0.5);
            // Frozen already, as one placed earlier is when its chunk loads again.
            Zombie reloaded = new Zombie(level);
            reloaded.setPos(at.getX() + 4.5, at.getY(), at.getZ() + 0.5);
            EditMobs.freeze(reloaded);
            EditMobs.placing(() -> level.addFreshEntity(placed));
            level.addFreshEntity(spawned);
            level.addFreshEntity(reloaded);
            helper.runAfterDelay(3, () -> {
                try {
                    helper.assertTrue(!placed.isRemoved() && level.getEntity(placed.getUUID()) == placed, "a mob placed with the structure was turned away");
                    helper.assertTrue(placed.isNoAi() && placed.isInvulnerable() && placed.isSilent(), "a mob placed with the structure isn't frozen");
                    helper.assertTrue(level.getEntity(spawned.getUUID()) == null, "a mob added to the edit dimension outside a placement is still there");
                    helper.assertTrue(!reloaded.isRemoved() && level.getEntity(reloaded.getUUID()) == reloaded, "a frozen mob coming back with its chunk was turned away");
                } finally {
                    placed.discard();
                    spawned.discard();
                    reloaded.discard();
                    level.setChunkForced(at.getX() >> 4, at.getZ() >> 4, false);
                }
                helper.succeed();
            });
        });
    }

    private static void whenTicking(GameTestHelper helper, ServerLevel level, BlockPos at, Runnable then) {
        if (level.isPositionEntityTicking(at)) {
            then.run();
        } else {
            helper.runAfterDelay(1, () -> whenTicking(helper, level, at, then));
        }
    }

    private static void check(GameTestHelper helper, ServerLevel level, ServerPlayer player, ResourceLocation structure, PlacedStructure placed,
                              boolean jigsaws, boolean hasVoids) {
        helper.assertTrue(!placed.pieces().isEmpty(), structure + " was placed with no template pieces");
        // The template that fills each spot last owns it, as in real generation.
        Map<Long, BlockState> owned = new HashMap<>();
        for (PlacedStructure.Piece piece : placed.pieces()) {
            StructurePlaceSettings settings = piece.settings();
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                BlockPos world = StructureTemplate.calculateRelativePosition(settings, info.pos()).offset(piece.offset());
                owned.put(world.asLong(), info.state().mirror(settings.getMirror()).rotate(settings.getRotation()));
            }
        }
        int jigsawBlocks = 0;
        for (Map.Entry<Long, BlockState> spot : owned.entrySet()) {
            BlockPos pos = BlockPos.of(spot.getKey());
            BlockState here = level.getBlockState(pos);
            helper.assertTrue(here.equals(spot.getValue()), "at " + pos.toShortString() + " " + structure + " shows " + here + ", not its template's " + spot.getValue());
            if (here.is(Blocks.JIGSAW)) {
                jigsawBlocks++;
            }
        }
        helper.assertTrue(!jigsaws || jigsawBlocks > 0, structure + "'s jigsaw blocks weren't kept");
        int voids = 0;
        for (PlacedStructure.Piece piece : placed.pieces()) {
            BoundingBox box = piece.box();
            for (BlockPos pos : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
                if (owned.containsKey(pos.asLong()) || placed.inCodeBuilt(pos)) {
                    continue;
                }
                helper.assertTrue(level.getBlockState(pos).is(Blocks.STRUCTURE_VOID), "the empty spot " + pos.toShortString() + " in a piece of " + structure
                        + " isn't a structure void but " + level.getBlockState(pos));
                voids++;
            }
        }
        helper.assertTrue(!hasVoids || voids > 0, structure + " has no structure voids in its pieces");
        BoundingBox area = placed.area();
        BlockState ground = level.getBlockState(new BlockPos(area.minX(), 62, area.minZ()));
        helper.assertTrue(!ground.isAir(), structure + " has no ground under it at its edge, at y 62");
        for (Mob mob : level.getEntitiesOfClass(Mob.class, AABB.of(area))) {
            helper.assertTrue(mob.isNoAi() && mob.isInvulnerable() && mob.isSilent(), structure + "'s " + mob + " isn't frozen");
        }
        BlockPos arrival = placed.arrival();
        helper.assertTrue(Players.level(player) == level && player.blockPosition().distManhattan(arrival) <= 2,
                "the player wasn't brought beside " + structure + ": they're at " + player.blockPosition().toShortString() + ", not " + arrival.toShortString());
    }
}
