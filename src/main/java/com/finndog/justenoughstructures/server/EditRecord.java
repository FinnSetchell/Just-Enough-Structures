package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
//? if >=1.21 {
/*import net.minecraft.nbt.NbtOps;
*///?}

/**
 * What a player had before going into the structure edit dimension: where they were, which way they
 * faced, their game mode, and everything in their inventory and ender chest, so leaving puts all of it
 * back. Items are kept as the game saves them, slot by slot.
 */
record EditRecord(ResourceLocation structure, ResourceKey<Level> home, double x, double y, double z, float yRot, float xRot,
                  int gameMode, int selected, ListTag inventory, ListTag enderChest) {

    static EditRecord capture(ServerPlayer player, ResourceLocation structure) {
        return new EditRecord(structure, Players.level(player).dimension(), player.getX(), player.getY(), player.getZ(),
                player.getYRot(), player.getXRot(), player.gameMode.getGameModeForPlayer().getId(), selected(player),
                slots(player, player.getInventory()), slots(player, player.getEnderChestInventory()));
    }

    /** Puts back the player's game mode, inventory and ender chest, replacing whatever they hold now. */
    void restore(ServerPlayer player) {
        fill(player, player.getInventory(), inventory);
        fill(player, player.getEnderChestInventory(), enderChest);
        setSelected(player, selected);
        player.setGameMode(GameType.byId(gameMode));
    }

    /** Empties the inventory and ender chest, for the edit dimension. */
    static void empty(ServerPlayer player) {
        player.getInventory().clearContent();
        player.getEnderChestInventory().clearContent();
    }

    private static ListTag slots(ServerPlayer player, Container container) {
        ListTag list = new ListTag();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty()) {
                CompoundTag entry = new CompoundTag();
                entry.putInt("Slot", slot);
                entry.put("Item", save(player, stack));
                list.add(entry);
            }
        }
        return list;
    }

    private static void fill(ServerPlayer player, Container container, ListTag list) {
        container.clearContent();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = Nbt.compound(list, i);
            int slot = Nbt.getInt(entry, "Slot");
            CompoundTag item = Nbt.compound(entry, "Item");
            ItemStack stack = load(player, item);
            if (stack.isEmpty() || slot < 0 || slot >= container.getContainerSize()) {
                // An item whose mod is gone, say. It stays in the log, so it can be given back by hand.
                JustEnoughStructures.LOGGER.warn("Couldn't give {} back the item they had in slot {} before editing a structure: {}",
                        player.getScoreboardName(), slot, item);
            } else {
                container.setItem(slot, stack);
            }
        }
    }

    private static Tag save(ServerPlayer player, ItemStack stack) {
        //? if >=1.21 {
        /*return ItemStack.CODEC.encodeStart(Players.level(player).registryAccess().createSerializationContext(NbtOps.INSTANCE), stack)
                .getOrThrow();
        *///?} else {
        return stack.save(new CompoundTag());
        //?}
    }

    private static ItemStack load(ServerPlayer player, CompoundTag item) {
        //? if >=1.21 {
        /*return ItemStack.CODEC.parse(Players.level(player).registryAccess().createSerializationContext(NbtOps.INSTANCE), item)
                .result().orElse(ItemStack.EMPTY);
        *///?} else {
        return ItemStack.of(item);
        //?}
    }

    private static int selected(ServerPlayer player) {
        //? if >=1.21.5 {
        /*return player.getInventory().getSelectedSlot();
        *///?} else {
        return player.getInventory().selected;
        //?}
    }

    private static void setSelected(ServerPlayer player, int slot) {
        //? if >=1.21.5 {
        /*player.getInventory().setSelectedSlot(slot);
        *///?} else {
        player.getInventory().selected = slot;
        //?}
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("structure", structure.toString());
        tag.putString("home", Ids.of(home).toString());
        tag.putDouble("x", x);
        tag.putDouble("y", y);
        tag.putDouble("z", z);
        tag.putFloat("y_rot", yRot);
        tag.putFloat("x_rot", xRot);
        tag.putInt("game_mode", gameMode);
        tag.putInt("selected", selected);
        tag.put("inventory", inventory);
        tag.put("ender_chest", enderChest);
        return tag;
    }

    static EditRecord load(CompoundTag tag) {
        return new EditRecord(Ids.parse(Nbt.string(tag, "structure")),
                ResourceKey.create(Registries.DIMENSION, Ids.parse(Nbt.string(tag, "home"))),
                Nbt.getDouble(tag, "x"), Nbt.getDouble(tag, "y"), Nbt.getDouble(tag, "z"),
                Nbt.getFloat(tag, "y_rot"), Nbt.getFloat(tag, "x_rot"), Nbt.getInt(tag, "game_mode"), Nbt.getInt(tag, "selected"),
                Nbt.list(tag, "inventory", Tag.TAG_COMPOUND), Nbt.list(tag, "ender_chest", Tag.TAG_COMPOUND));
    }
}
