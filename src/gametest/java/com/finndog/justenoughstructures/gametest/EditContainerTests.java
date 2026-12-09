package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.server.EditContainers;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Right-clicking a loot container in an edit plot shows its loot in JES instead of opening it, so its
 * table isn't rolled away; every other block, and loot containers anywhere else, work as before.
 */
public final class EditContainerTests {
    /** Its watchtower has a chest with a loot table in its template. */
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    private static final ResourceLocation SWITCHED = Ids.parse("minecraft:chests/simple_dungeon");

    private EditContainerTests() {
    }

    /** A spot of the placed structure whose template gives it a loot table, with that table. */
    private record LootSpot(PlacedStructure.Piece piece, BlockPos world, StructureTemplate.StructureBlockInfo info) {
    }

    /**
     * Using a loot chest in the plot sends its template spot and table to the player's game and
     * leaves it shut, with its table; a switch saved since shows as waiting for /reload; and a player
     * whose game can't show it gets nothing sent, and the chest still isn't rolled.
     */
    public static void editLootContainersShowJesLootInstead(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-containers"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        ContainerPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        List<Codecs.EditContainer> sent = new ArrayList<>();
        boolean[] modded = {true};
        JesNetwork.ServerSender senderBefore = JesNetwork.serverSender();
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        JesNetwork.setServerSender((target, channel, buf) -> {
            if (target != player) {
                senderBefore.send(target, channel, buf);
            } else if (channel.equals(JesNetwork.EDIT_CONTAINER)) {
                sent.add(Codecs.readEditContainer(buf));
            }
        });
        JesNetwork.setServerCanSend((target, channel) -> target == player ? modded[0] : canSendBefore.test(target, channel));
        Runnable after = () -> {
            EditSessions.leave(player);
            JesNetwork.setServerSender(senderBefore);
            JesNetwork.setServerCanSend(canSendBefore);
            LootOverrides.setFolder(null);
            ContainerPatches.load();
            ServerConfig.set(before);
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            try {
                LootSpot chest = lootSpot(placed);
                helper.assertTrue(chest != null, OUTPOST + " has no container with a loot table in its templates");
                String table = Nbt.string(chest.info().nbt(), "LootTable");

                use(player, level, chest.world(), ItemStack.EMPTY);
                helper.assertTrue(sent.size() == 1, sent.size() + " containers were sent for one right-click on " + chest.world().toShortString());
                Codecs.EditContainer shown = sent.get(0);
                helper.assertTrue(shown.template().equals(chest.piece().template().id()) && shown.spot().equals(chest.info().pos())
                                && shown.table().equals(table) && !shown.waiting() && shown.patchedFrom() == null,
                        "sent " + shown + ", not " + chest.piece().template().id() + " " + chest.info().pos().toShortString() + " with " + table);
                assertShut(helper, level, player, chest.world());

                ContainerPatches.save(new ContainerPatches.Patch(shown.template(), shown.spot(), shown.block(), table, SWITCHED));
                use(player, level, chest.world(), ItemStack.EMPTY);
                helper.assertTrue(sent.size() == 2, "nothing was sent for the switched container");
                Codecs.EditContainer switched = sent.get(1);
                helper.assertTrue(switched.table().equals(SWITCHED.toString()) && switched.waiting() && table.equals(switched.patchedFrom()),
                        "a switch waiting for /reload was sent as " + switched);

                modded[0] = false;
                use(player, level, chest.world(), ItemStack.EMPTY);
                helper.assertTrue(sent.size() == 2, "a container was sent to a game without JES");
                assertShut(helper, level, player, chest.world());
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                throw e;
            } finally {
                after.run();
            }
        });
    }

    /**
     * Blocks without a loot table in their template, a loot chest used while sneaking with something
     * in hand, and a loot chest outside the edit dimension are all left to the game.
     */
    public static void editOtherBlocksAreLeftToTheGame(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        Runnable after = () -> {
            player.setShiftKeyDown(false);
            EditSessions.leave(player);
            ServerConfig.set(before);
        };
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            try {
                LootSpot chest = lootSpot(placed);
                helper.assertTrue(chest != null, OUTPOST + " has no container with a loot table in its templates");
                helper.assertTrue(EditContainers.used(player, chest.world()), "the loot chest at " + chest.world().toShortString() + " wasn't taken over");
                BlockPos plain = plainSpot(placed, level);
                helper.assertTrue(plain != null, OUTPOST + " has no plain block in its templates");
                helper.assertTrue(!EditContainers.used(player, plain), "the plain block at " + plain.toShortString() + " was taken over");
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE));
                player.setShiftKeyDown(true);
                helper.assertTrue(!EditContainers.used(player, chest.world()), "sneaking with a block in hand didn't leave the chest to the game");
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                helper.assertTrue(EditContainers.used(player, chest.world()), "sneaking with nothing in hand didn't show the chest");
                player.setShiftKeyDown(false);

                EditSessions.leave(player);
                BlockPos outside = helper.absolutePos(new BlockPos(1, 2, 1));
                helper.getLevel().setBlockAndUpdate(outside, Blocks.CHEST.defaultBlockState());
                CompoundTag loot = new CompoundTag();
                loot.putString("LootTable", SWITCHED.toString());
                helper.getLevel().getServer().getCommands().performPrefixedCommand(helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput(),
                        "data merge block " + outside.getX() + " " + outside.getY() + " " + outside.getZ() + " " + loot);
                helper.assertTrue(Players.level(player) == helper.getLevel(), "the player didn't leave the edit dimension");
                helper.assertTrue(!EditContainers.used(player, outside), "a loot chest outside the edit dimension was taken over");
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                throw e;
            } finally {
                after.run();
            }
        });
    }

    /** Right-clicks a block as the game does when a player uses one, through the loaders' hooks. */
    private static void use(ServerPlayer player, ServerLevel level, BlockPos pos, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static void assertShut(GameTestHelper helper, ServerLevel level, ServerPlayer player, BlockPos pos) {
        helper.assertTrue(player.containerMenu == player.inventoryMenu, "the container at " + pos.toShortString() + " was opened");
        BlockEntity blockEntity = level.getBlockEntity(pos);
        helper.assertTrue(blockEntity != null, "the container at " + pos.toShortString() + " has no block entity");
        //? if >=1.21 {
        /*CompoundTag tag = blockEntity.saveWithoutMetadata(level.registryAccess());
        *///?} else {
        CompoundTag tag = blockEntity.saveWithoutMetadata();
        //?}
        helper.assertTrue(Nbt.hasString(tag, "LootTable"), "the container at " + pos.toShortString() + " lost its loot table: it was rolled");
    }

    /** A container spot owned by its piece whose template gives it a loot table, or null. */
    private static LootSpot lootSpot(PlacedStructure placed) {
        for (PlacedStructure.Piece piece : placed.pieces()) {
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                if (info.nbt() == null || !Nbt.hasString(info.nbt(), "LootTable")) {
                    continue;
                }
                BlockPos world = StructureTemplate.calculateRelativePosition(piece.settings(), info.pos()).offset(piece.offset());
                PlacedStructure.Change owner = placed.spotAt(world);
                if (owner != null && owner.piece() == piece) {
                    return new LootSpot(piece, world, info);
                }
            }
        }
        return null;
    }

    /** A solid block without block entity data owned by its piece, or null. */
    private static BlockPos plainSpot(PlacedStructure placed, ServerLevel level) {
        for (PlacedStructure.Piece piece : placed.pieces()) {
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                if (info.nbt() != null || info.state().isAir() || info.state().is(Blocks.JIGSAW)
                        || !BuiltInRegistries.BLOCK.getKey(info.state().getBlock()).getNamespace().equals("minecraft")) {
                    continue;
                }
                BlockPos world = StructureTemplate.calculateRelativePosition(piece.settings(), info.pos()).offset(piece.offset());
                PlacedStructure.Change owner = placed.spotAt(world);
                if (owner != null && owner.piece() == piece && level.getBlockEntity(world) == null) {
                    return world;
                }
            }
        }
        return null;
    }
}
