package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** The grid beside a structure in its edit plot: every piece it can use, once for each palette. */
public final class EditGridTests {
    /** Many templates, several with more than one copy in a layout. */
    private static final ResourceLocation VILLAGE = Ids.parse("village_plains");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private EditGridTests() {
    }

    /**
     * Each template the village placed, and each one the loot index says its pools can place, has one
     * grid cell for each of its palettes, unturned and placed as its template has it. The cells don't
     * touch each other and are all east of the village.
     */
    public static void editGridShowsEveryPiece(GameTestHelper helper) {
        inVillage(helper, (level, placed) -> {
            List<PlacedStructure.Piece> grid = placed.grid();
            check(!grid.isEmpty(), VILLAGE + " was placed with no grid");
            List<PlacedStructure.Piece> assembled = placed.pieces().subList(0, placed.pieces().size() - grid.size());
            Set<String> cells = new HashSet<>();
            for (PlacedStructure.Piece cell : grid) {
                check(cells.add(key(cell)), "the grid has " + key(cell) + " twice");
                check(cell.template().rotation() == Rotation.NONE && cell.template().mirror() == Mirror.NONE, "the grid's " + key(cell) + " is turned or flipped");
            }
            for (PlacedStructure.Piece piece : assembled) {
                check(cells.contains(key(piece)), "the village has " + key(piece) + " but the grid hasn't");
            }
            Set<ResourceLocation> indexed = LootIndexStore.templates(VILLAGE);
            for (ResourceLocation id : indexed) {
                Optional<StructureTemplate> template = level.getServer().getStructureManager().get(id);
                if (template.isEmpty() || template.get().getSize().getX() <= 0) {
                    continue;
                }
                int palettes = ((StructureTemplateAccessor) template.get()).justenoughstructures$palettes().size();
                for (int palette = 0; palette < palettes; palette++) {
                    check(cells.contains(id + "#" + palette), "the loot index has " + id + " palette " + palette + " but the grid hasn't");
                }
            }
            int east = assembled.stream().mapToInt(piece -> piece.box().maxX()).max().orElseThrow();
            for (int i = 0; i < grid.size(); i++) {
                BoundingBox box = grid.get(i).box();
                check(box.minX() > east, "the grid's " + key(grid.get(i)) + " isn't east of the village");
                for (int j = i + 1; j < grid.size(); j++) {
                    check(!box.intersects(grid.get(j).box()), "the grid's " + key(grid.get(i)) + " and " + key(grid.get(j)) + " overlap");
                }
                for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(grid.get(i))) {
                    BlockPos at = grid.get(i).offset().offset(info.pos());
                    check(level.getBlockState(at).equals(info.state()), "at " + at.toShortString() + " the grid's " + key(grid.get(i)) + " shows "
                            + level.getBlockState(at) + ", not its template's " + info.state());
                }
            }
            check(placed.leftOut() == 0, placed.leftOut() + " of the village's grid cells were left out");
            return true;
        });
    }

    /** A block changed in a grid cell shows at once in the village's copies of that template. */
    public static void editGridEditsReachAssembledCopies(GameTestHelper helper) {
        BlockPos[] target = {null};
        inVillage(helper, (level, placed) -> {
            if (target[0] == null) {
                Map<String, PlacedStructure.Piece> cells = new HashMap<>();
                placed.grid().forEach(cell -> cells.put(key(cell), cell));
                List<PlacedStructure.Piece> assembled = placed.pieces().subList(0, placed.pieces().size() - placed.grid().size());
                for (PlacedStructure.Piece piece : assembled) {
                    PlacedStructure.Piece cell = cells.get(key(piece));
                    if (cell == null) {
                        continue;
                    }
                    for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                        BlockState state = info.state();
                        if (state.isAir() || !state.getProperties().isEmpty() || state.hasBlockEntity() || state.is(Blocks.GOLD_BLOCK)) {
                            continue;
                        }
                        BlockPos world = StructureTemplate.calculateRelativePosition(piece.settings(), info.pos()).offset(piece.offset());
                        PlacedStructure.Change owner = placed.spotAt(world);
                        BlockPos inCell = cell.offset().offset(info.pos());
                        PlacedStructure.Change cellOwner = placed.spotAt(inCell);
                        if (owner == null || owner.piece() != piece || cellOwner == null || cellOwner.piece() != cell) {
                            continue;
                        }
                        level.setBlock(inCell, Blocks.GOLD_BLOCK.defaultBlockState(), FLAGS);
                        target[0] = world;
                        break;
                    }
                    if (target[0] != null) {
                        break;
                    }
                }
                check(target[0] != null, "no piece of " + VILLAGE + " has a plain block that both it and its grid cell own");
                return false;
            }
            return level.getBlockState(target[0]).is(Blocks.GOLD_BLOCK);
        });
    }

    private interface Check {
        /** Checks the placed village, throwing on a failure; false to look again next tick. */
        boolean done(ServerLevel level, PlacedStructure placed);
    }

    /** Opens the village in an edit plot and runs {@code check} each tick once it's placed, until it's done. */
    private static void inVillage(GameTestHelper helper, Check check) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        Runnable after = () -> {
            EditSessions.leave(player);
            ServerConfig.set(before);
        };
        EditSessions.Result entered = EditSessions.enter(player, VILLAGE);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + VILLAGE + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(VILLAGE);
            if (placed == null) {
                // Each placing takes real time, while game test servers can run ticks as fast as they can,
                // so each tick spent waiting is held to a twentieth of a second.
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            helper.assertTrue(placed != null, VILLAGE + " isn't placed yet");
            try {
                helper.assertTrue(check.done(level, placed), "waiting on the grid in " + VILLAGE);
            } catch (RuntimeException e) {
                if (!(e instanceof GameTestAssertException)) {
                    failed[0] = String.valueOf(e.getMessage());
                    after.run();
                    helper.fail(failed[0]);
                }
                throw e;
            }
            after.run();
        });
    }

    private static String key(PlacedStructure.Piece piece) {
        return piece.template().id() + "#" + piece.palette();
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
