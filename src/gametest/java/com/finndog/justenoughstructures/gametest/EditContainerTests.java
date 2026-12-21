package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplateManagerAccessor;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.EditContainers;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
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
        List<Messages.EditContainer> sent = new ArrayList<>();
        boolean[] modded = {true};
        JesNetwork.ServerSender senderBefore = JesNetwork.serverSender();
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        JesNetwork.setServerSender((target, channel, buf) -> {
            if (target != player) {
                senderBefore.send(target, channel, buf);
            } else if (channel.equals(JesNetwork.EDIT_CONTAINER)) {
                sent.add(Messages.readEditContainer(buf));
            }
        });
        JesNetwork.setServerCanSend((target, channel) -> target == player ? modded[0] : canSendBefore.test(target, channel));
        Runnable after = () -> {
            EditSessions.leave(player);
            JesServer.left(player);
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
                Messages.EditContainer shown = sent.get(0);
                helper.assertTrue(shown.template().equals(chest.piece().template().id()) && shown.spot().equals(chest.info().pos())
                                && shown.table().equals(table) && !shown.waiting() && shown.patchedFrom() == null,
                        "sent " + shown + ", not " + chest.piece().template().id() + " " + chest.info().pos().toShortString() + " with " + table);
                assertShut(helper, level, player, chest.world());

                ContainerPatches.save(new ContainerPatches.Patch(shown.template(), shown.spot(), shown.block(), table, SWITCHED));
                use(player, level, chest.world(), ItemStack.EMPTY);
                helper.assertTrue(sent.size() == 2, "nothing was sent for the switched container");
                Messages.EditContainer switched = sent.get(1);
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

    /** Its treasure room's lava basin has a magma cube spawner in its template. */
    private static final ResourceLocation BASTION = Ids.parse("bastion_remnant");
    /** Placings of the bastion to try for one with its treasure room, which a quarter of them have. */
    private static final int MOST_PLACINGS = 40;

    /**
     * Using a spawner in the plot sends its template spot and what it spawns to the player's game,
     * as the browser describes it, and leaves the spawner as it was; a change made through Pack tools
     * for the spot it sent lands in the spawner switches, and shows what it spawned before.
     */
    public static void editSpawnersShowTheBrowsersPopup(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-edit-spawners"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        SpawnerPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        List<Messages.EditSpawner> sent = new ArrayList<>();
        JesNetwork.ServerSender senderBefore = JesNetwork.serverSender();
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        JesNetwork.setServerSender((target, channel, buf) -> {
            if (target != player) {
                senderBefore.send(target, channel, buf);
            } else if (channel.equals(JesNetwork.EDIT_SPAWNER)) {
                sent.add(Messages.readEditSpawner(buf));
            }
        });
        JesNetwork.setServerCanSend((target, channel) -> target == player || canSendBefore.test(target, channel));
        Runnable after = () -> {
            EditSessions.leave(player);
            JesServer.left(player);
            JesNetwork.setServerSender(senderBefore);
            JesNetwork.setServerCanSend(canSendBefore);
            LootOverrides.setFolder(null);
            SpawnerPatches.load();
            ServerConfig.set(before);
        };
        EditSessions.Result entered = EditSessions.enter(player, BASTION);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + BASTION + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        int[] placings = {1};
        boolean[] done = {false};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            if (done[0]) {
                return;
            }
            PlacedStructure placed = EditSessions.placed(BASTION);
            if (placed == null) {
                // Each placing takes real time, while game test servers can run ticks as fast as they
                // can, so the whole timeout could pass in a few seconds. Each tick spent waiting is held
                // to a twentieth of a second, so the wait is real time on every build.
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            helper.assertTrue(placed != null, BASTION + " isn't placed yet");
            BlockPos world = null;
            StructureTemplate.StructureBlockInfo info = null;
            PlacedStructure.Piece piece = null;
            for (PlacedStructure.Piece each : placed.pieces()) {
                for (StructureTemplate.StructureBlockInfo block : PlacedStructure.blocks(each)) {
                    if (world == null && SpawnerPatches.isSpawner(block)) {
                        world = StructureTemplate.calculateRelativePosition(each.settings(), block.pos()).offset(each.offset());
                        info = block;
                        piece = each;
                    }
                }
            }
            if (world == null || !level.getBlockState(world).is(info.state().getBlock())) {
                if (placings[0] >= MOST_PLACINGS) {
                    failed[0] = BASTION + " had no spawner in " + MOST_PLACINGS + " placings";
                    after.run();
                } else {
                    placings[0]++;
                    EditSessions.reroll(player, null);
                }
                helper.assertTrue(false, BASTION + " isn't placed again yet");
            }
            try {
                use(player, level, world, ItemStack.EMPTY);
                helper.assertTrue(sent.size() == 1, sent.size() + " spawners were sent for one right-click on " + world.toShortString());
                Messages.EditSpawner shown = sent.get(0);
                helper.assertTrue(shown.template().equals(piece.template().id()) && shown.spot().equals(info.pos())
                                && shown.mob().equals(SpawnerPatches.mobOf(info.nbt())) && Nbt.hasCompound(shown.tag(), "SpawnData") && shown.patchedFrom() == null,
                        "sent " + shown + ", not " + piece.template().id() + " " + info.pos().toShortString());
                helper.assertTrue(level.getBlockState(world).is(info.state().getBlock()), "the spawner at " + world.toShortString() + " changed");

                Component changed = PackToolsServer.patchSpawner(player, shown.template(), shown.spot(), "minecraft:husk", null);
                SpawnerPatches.Patch patch = SpawnerPatches.find(shown.template(), shown.spot());
                helper.assertTrue(patch != null && "minecraft:husk".equals(patch.mob()), "changing the sent spawner in Pack tools saved " + patch + ": " + changed.getString());
                use(player, level, world, ItemStack.EMPTY);
                helper.assertTrue(sent.size() == 2 && shown.mob().equals(sent.get(1).patchedFrom()),
                        "the changed spawner was sent as " + (sent.size() == 2 ? sent.get(1) : "nothing"));
                // The switch shows at once, before any /reload, as chests' do.
                Messages.EditSpawner switched = sent.get(1);
                helper.assertTrue("minecraft:husk".equals(switched.mob()) && "minecraft:husk".equals(SpawnerPatches.mobOf(switched.tag()))
                                && switched.others() == 0 && switched.block().equals(shown.block()),
                        "a switch waiting for /reload was sent as " + switched.mob() + " with " + switched.tag());
                done[0] = true;
                after.run();
            } catch (RuntimeException e) {
                failed[0] = String.valueOf(e.getMessage());
                after.run();
                throw e;
            }
        });
    }

    /** The trial chambers' vault room; from 1.21 only. */
    private static final ResourceLocation VAULT_ROOM = Ids.parse("trial_chambers/reward/vault");
    private static final ResourceLocation VAULT_TABLE = Ids.parse("chests/simple_dungeon");

    /**
     * A trial spawner in a plot shows the mobs its template spawns, as the browser does: the template's
     * block data has no block entity id for the browser's description to go by. Before 1.21 there are
     * no trial spawners, so there's nothing to test.
     */
    public static void editTrialSpawnersShowTheirMobs(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate template = server.getStructureManager().get(TRIAL_ZOMBIE).orElse(null);
        if (template == null) {
            helper.succeed();
            return;
        }
        StructureTemplate.StructureBlockInfo spawner = null;
        for (StructureTemplate.StructureBlockInfo info : ((StructureTemplateAccessor) template).justenoughstructures$palettes().get(0).blocks()) {
            if (SpawnerPatches.isSpawner(info)) {
                spawner = info;
            }
        }
        helper.assertTrue(spawner != null, TRIAL_ZOMBIE + " has no spawner");
        CompoundTag tag = EditContainers.spawnerTag(spawner, server.getResourceManager());
        helper.assertTrue(String.valueOf(tag.get(TrialSpawners.TAG)).contains("minecraft:zombie"),
                TRIAL_ZOMBIE + "'s spawner was shown spawning " + tag.get(TrialSpawners.TAG));
        helper.succeed();
    }

    private static final ResourceLocation TRIAL_ZOMBIE = Ids.parse("trial_chambers/spawner/melee/zombie");

    /**
     * A Pack tools switch on a trial chambers vault is saved with the container switches and, after
     * /reload, the template's vault and one placed from it have the new table in their config. Before
     * 1.21 there are no vaults, so there's nothing to test.
     */
    public static void vaultSwitchesApplyAfterReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate before = server.getStructureManager().get(VAULT_ROOM).orElse(null);
        if (before == null) {
            helper.succeed();
            return;
        }
        StructureTemplate.StructureBlockInfo vault = vaultIn(before);
        if (vault == null) {
            helper.fail(VAULT_ROOM + " has no vault");
            return;
        }
        ServerConfig.Settings settings = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        try {
            LootOverrides.setFolder(Files.createTempDirectory("jes-vault-switch"));
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
        ContainerPatches.reloaded();
        ServerPlayer player = TestPlayers.mock(helper);
        String original = ContainerPatches.tableOf(vault);
        Component reply = PackToolsServer.patchContainer(player, VAULT_ROOM, vault.pos(), VAULT_TABLE);
        ContainerPatches.Patch patch = ContainerPatches.find(VAULT_ROOM, vault.pos());
        Runnable after = () -> {
            LootOverrides.setFolder(null);
            ContainerPatches.load();
            ServerConfig.set(settings);
            ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(VAULT_ROOM);
            JesServer.invalidate();
        };
        if (patch == null || !patch.table().equals(VAULT_TABLE) || !original.equals(patch.original())) {
            after.run();
            helper.fail("switching the vault saved " + patch + ": " + reply.getString());
            return;
        }
        CompletableFuture<Void> reload = TestSupport.reload(server);
        String[] failed = {null};
        boolean[] done = {false};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            if (done[0]) {
                return;
            }
            helper.assertTrue(reload.isDone(), "still reloading");
            try {
                StructureTemplate template = server.getStructureManager().get(VAULT_ROOM).orElse(null);
                helper.assertTrue(template != null, VAULT_ROOM + " is gone after /reload");
                StructureTemplate.StructureBlockInfo now = vaultIn(template);
                helper.assertTrue(now != null && ContainerPatches.tableOf(now).equals(VAULT_TABLE.toString()),
                        "after /reload the template's vault has " + (now == null ? "gone" : ContainerPatches.tableOf(now)));
                BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1));
                template.placeInWorld(helper.getLevel(), origin, origin, new StructurePlaceSettings(), helper.getLevel().getRandom(), Block.UPDATE_CLIENTS);
                BlockPos placed = origin.offset(now.pos());
                BlockEntity entity = helper.getLevel().getBlockEntity(placed);
                helper.assertTrue(entity != null, "no vault was placed at " + placed.toShortString());
                //? if >=1.21 {
                /*CompoundTag saved = entity.saveWithFullMetadata(helper.getLevel().registryAccess());
                *///?} else {
                CompoundTag saved = entity.saveWithFullMetadata();
                //?}
                helper.assertTrue(ContainerPatches.tableOf(saved).equals(VAULT_TABLE.toString()), "the vault placed after /reload has " + ContainerPatches.tableOf(saved));
                done[0] = true;
            } catch (RuntimeException e) {
                if (!String.valueOf(e.getMessage()).contains("reloading")) {
                    failed[0] = String.valueOf(e.getMessage());
                }
                throw e;
            } finally {
                if (failed[0] != null || done[0]) {
                    after.run();
                }
            }
        });
    }

    private static StructureTemplate.StructureBlockInfo vaultIn(StructureTemplate template) {
        for (StructureTemplate.Palette palette : ((StructureTemplateAccessor) template).justenoughstructures$palettes()) {
            for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
                if (BuiltInRegistries.BLOCK.getKey(info.state().getBlock()).getPath().equals("vault") && ContainerPatches.hasTable(info)) {
                    return info;
                }
            }
        }
        return null;
    }

    /** Right-clicks a block as the game does when a player uses one, through the loaders' hooks. */
    static void use(ServerPlayer player, ServerLevel level, BlockPos pos, ItemStack stack) {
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
