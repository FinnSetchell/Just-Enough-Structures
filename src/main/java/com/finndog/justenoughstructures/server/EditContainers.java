package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
        Codecs.EditContainer container = at(level, pos);
        if (container == null) {
            return false;
        }
        if (JesNetwork.canSend(player, JesNetwork.EDIT_CONTAINER)) {
            FriendlyByteBuf buf = Blobs.buffer(level.registryAccess());
            Codecs.writeEditContainer(buf, container);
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
     * loot table or the block there isn't the template's any more. The table shown is the one it gets
     * from the next /reload, so a switch saved since shows at once.
     */
    public static Codecs.EditContainer at(ServerLevel level, BlockPos pos) {
        PlacedStructure placed = EditSessions.placedAt(pos);
        PlacedStructure.Change spot = placed == null ? null : placed.spotAt(pos);
        if (spot == null) {
            return null;
        }
        PlacedStructure.Piece piece = spot.piece();
        ResourceLocation template = piece.template().id();
        StructureTemplate.StructureBlockInfo info = templateBlock(level.getServer(), piece, spot.local());
        if (info == null || info.nbt() == null || !Nbt.hasString(info.nbt(), "LootTable")
                || !level.getBlockState(pos).is(info.state().getBlock())) {
            return null;
        }
        String loaded = Nbt.string(info.nbt(), "LootTable");
        ContainerPatches.Patch patch = ContainerPatches.find(template, spot.local());
        String table = patch != null ? patch.table().toString() : ContainerPatches.ownTable(template, spot.local(), loaded);
        // Suspicious sand and gravel hold a single item.
        int size = level.getBlockEntity(pos) instanceof Container c ? c.getContainerSize() : 1;
        return new Codecs.EditContainer(pos.immutable(), template, spot.local(), BuiltInRegistries.BLOCK.getKey(info.state().getBlock()),
                table, patch != null ? patch.original() : null, !table.equals(loaded), size);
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
