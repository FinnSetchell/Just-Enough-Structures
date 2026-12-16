package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.Container;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Right-clicking a loot container in an edit plot shows its loot in JES instead of opening it. Opened,
 * the game would roll its table into it and take the table away. Only spots whose template gives the
 * container a loot table are taken over; every other block works as the game and other mods make it.
 */
public final class EditContainers {
    private EditContainers() {
    }

    /**
     * A player's right-click on a block, on the server. Returns true when it was a loot container in
     * an edit plot: its loot was sent to the player's game to show, and the block mustn't be used.
     */
    public static boolean used(ServerPlayer player, BlockPos pos) {
        ServerLevel level = Players.level(player);
        if (!level.dimension().equals(EditPlots.LEVEL)) {
            return false;
        }
        // As the game does: sneaking with something in hand uses the item, not the block.
        if (player.isSecondaryUseActive() && !(player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty())) {
            return false;
        }
        Messages.EditContainer container = at(level, pos);
        if (container == null) {
            // A spawner shows the browser's popup in a game that has JES; in one without, it's used as ever.
            Messages.EditSpawner spawner = spawnerAt(level, pos);
            if (spawner == null || !JesNetwork.canSend(player, JesNetwork.EDIT_SPAWNER)) {
                return false;
            }
            FriendlyByteBuf buf = Blobs.buffer(level.registryAccess());
            Messages.writeEditSpawner(buf, spawner);
            JesNetwork.send(player, JesNetwork.EDIT_SPAWNER, buf);
            return true;
        }
        if (JesNetwork.canSend(player, JesNetwork.EDIT_CONTAINER)) {
            FriendlyByteBuf buf = Blobs.buffer(level.registryAccess());
            Messages.writeEditContainer(buf, container);
            JesNetwork.send(player, JesNetwork.EDIT_CONTAINER, buf);
        } else {
            // Their game can't show it, so they're told why it stays shut. The fallback says the same as en_us.json.
            player.connection.send(new ClientboundSetActionBarTextPacket(Component.translatableWithFallback(
                    "commands.justenoughstructures.edit.container_no_mod", "Install Just Enough Structures to see this container's loot")));
        }
        return true;
    }

    /**
     * The loot container at {@code pos} in an edit plot, or null if the spot's template gives it no
     * loot table, or the block there isn't the template's any more or has no loot, as one a player put
     * there. The table shown is the one it gets from the next /reload, so a switch saved since shows at once.
     */
    public static Messages.EditContainer at(ServerLevel level, BlockPos pos) {
        PlacedStructure placed = EditSessions.placedAt(pos);
        PlacedStructure.Change spot = placed == null ? null : placed.spotAt(pos);
        if (spot == null) {
            return null;
        }
        PlacedStructure.Piece piece = spot.piece();
        ResourceLocation template = piece.template().id();
        StructureTemplate.StructureBlockInfo info = templateBlock(level.getServer(), piece, spot.local());
        if (info == null || !ContainerPatches.hasTable(info)
                || !level.getBlockState(pos).is(info.state().getBlock())
                || !ContainerPatches.hasTable(new StructureTemplate.StructureBlockInfo(spot.local(), info.state(), placed.data(level, pos)))) {
            return null;
        }
        String loaded = ContainerPatches.tableOf(info);
        ContainerPatches.Patch patch = ContainerPatches.find(template, spot.local());
        String table = patch != null ? patch.table().toString() : ContainerPatches.ownTable(template, spot.local(), loaded);
        // Suspicious sand and gravel hold a single item; a vault's roll is shown as a chest's.
        int size = level.getBlockEntity(pos) instanceof Container c ? c.getContainerSize() : Nbt.hasString(info.nbt(), "LootTable") ? 1 : 27;
        return new Messages.EditContainer(pos.immutable(), template, spot.local(), BuiltInRegistries.BLOCK.getKey(info.state().getBlock()),
                table, patch != null ? patch.original() : null, !table.equals(loaded), size);
    }

    /**
     * The spawner or trial spawner at {@code pos} in an edit plot, as the browser describes the
     * template's, or null if the spot's template has none there or the block there isn't the
     * template's any more. A switch saved since the last /reload shows at once, as it will be after it.
     */
    public static Messages.EditSpawner spawnerAt(ServerLevel level, BlockPos pos) {
        PlacedStructure placed = EditSessions.placedAt(pos);
        PlacedStructure.Change spot = placed == null ? null : placed.spotAt(pos);
        if (spot == null) {
            return null;
        }
        PlacedStructure.Piece piece = spot.piece();
        StructureTemplate.StructureBlockInfo info = templateBlock(level.getServer(), piece, spot.local());
        if (info == null || !SpawnerPatches.isSpawner(info) || !level.getBlockState(pos).is(info.state().getBlock())) {
            return null;
        }
        ResourceLocation template = piece.template().id();
        ResourceManager resources = level.getServer().getResourceManager();
        SpawnerPatches.Patch patch = SpawnerPatches.find(template, spot.local());
        // As the next /reload applies it: to a spawner that's still the block the patch was made for.
        if (patch != null && SpawnerPatches.blockOf(info).equals(patch.block())) {
            info = SpawnerPatches.withPatch(new StructureTemplate.StructureBlockInfo(info.pos(), info.state(), info.nbt() == null ? null : info.nbt().copy()),
                    patch, resources);
        }
        CompoundTag tag = spawnerTag(info, resources);
        return new Messages.EditSpawner(pos.immutable(), template, spot.local(), SpawnerPatches.blockOf(info), tag,
                SpawnerPatches.mobOf(info, resources), SpawnerPatches.othersOf(info, resources), patch != null ? patch.original() : null);
    }

    /**
     * A template spawner's data as the browser's popup reads it. A template's block data has no block
     * entity id, which the browser's, saved from the world, has, so a trial spawner's is added here for
     * its mobs to be described. Public for the game tests.
     */
    public static CompoundTag spawnerTag(StructureTemplate.StructureBlockInfo info, ResourceManager resources) {
        CompoundTag tag = info.nbt() == null ? new CompoundTag() : info.nbt().copy();
        if (SpawnerPatches.blockOf(info).toString().equals(TrialSpawners.ID)) {
            tag.putString("id", TrialSpawners.ID);
        }
        TrialSpawners.describe(tag, resources);
        return tag;
    }

    /** The block at a spot of a piece's template as it's loaded now, so after a /reload with the switches saved before it. */
    private static StructureTemplate.StructureBlockInfo templateBlock(MinecraftServer server, PlacedStructure.Piece piece, BlockPos local) {
        StructureTemplate template = server.getStructureManager().get(piece.template().id()).orElse(piece.template().template());
        List<StructureTemplate.Palette> palettes = ((StructureTemplateAccessor) template).justenoughstructures$palettes();
        List<StructureTemplate.StructureBlockInfo> blocks = piece.palette() < palettes.size() ? palettes.get(piece.palette()).blocks() : PlacedStructure.blocks(piece);
        for (StructureTemplate.StructureBlockInfo info : blocks) {
            if (info.pos().equals(local)) {
                return info;
            }
        }
        return null;
    }
}
