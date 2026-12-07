package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import net.minecraft.core.BlockPos;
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
 * faced, their game mode, everything in their inventory and ender chest, their experience and their
 * respawn point, so leaving puts all of it back. Items are kept as the game saves them, slot by slot.
 * Not kept: health, hunger, effects, and what other mods keep on the player (accessory slots,
 * backpacks), which stay with them as they are.
 */
record EditRecord(ResourceLocation structure, ResourceKey<Level> home, double x, double y, double z, float yRot, float xRot,
                  int gameMode, int selected, ListTag inventory, ListTag enderChest,
                  int xpLevel, float xpProgress, int xpTotal, CompoundTag respawn) {

    static EditRecord capture(ServerPlayer player, ResourceLocation structure) {
        return new EditRecord(structure, Players.level(player).dimension(), player.getX(), player.getY(), player.getZ(),
                player.getYRot(), player.getXRot(), player.gameMode.getGameModeForPlayer().getId(), selected(player),
                slots(player, player.getInventory()), slots(player, player.getEnderChestInventory()),
                player.experienceLevel, player.experienceProgress, player.totalExperience, respawn(player));
    }

    /**
     * Puts back the player's game mode, inventory, ender chest, experience and respawn point, replacing
     * what they have now: experience lost by dying inside comes back, and a bed slept in inside doesn't
     * keep their own respawn point from coming back.
     */
    void restore(ServerPlayer player) {
        fill(player, player.getInventory(), inventory);
        fill(player, player.getEnderChestInventory(), enderChest);
        setSelected(player, selected);
        player.setGameMode(GameType.byId(gameMode));
        player.experienceProgress = xpProgress;
        player.totalExperience = xpTotal;
        // Also has the new experience sent to the player.
        player.setExperienceLevels(xpLevel);
        setRespawn(player, respawn);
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

    /** The player's respawn point as the game saves it, or an empty tag when they have none of their own. */
    private static CompoundTag respawn(ServerPlayer player) {
        //? if >=26.1 {
        /*ServerPlayer.RespawnConfig config = player.getRespawnConfig();
        return config == null ? new CompoundTag()
                : (CompoundTag) ServerPlayer.RespawnConfig.CODEC.encodeStart(NbtOps.INSTANCE, config).getOrThrow();
        *///?} else {
        CompoundTag tag = new CompoundTag();
        BlockPos pos = player.getRespawnPosition();
        if (pos != null) {
            tag.putString("dimension", Ids.of(player.getRespawnDimension()).toString());
            tag.putIntArray("pos", new int[] {pos.getX(), pos.getY(), pos.getZ()});
            tag.putFloat("angle", player.getRespawnAngle());
            tag.putBoolean("forced", player.isRespawnForced());
        }
        return tag;
        //?}
    }

    private static void setRespawn(ServerPlayer player, CompoundTag tag) {
        //? if >=26.1 {
        /*ServerPlayer.RespawnConfig config = tag.isEmpty() ? null : ServerPlayer.RespawnConfig.CODEC.parse(NbtOps.INSTANCE, tag)
                .resultOrPartial(error -> JustEnoughStructures.LOGGER.warn("Couldn't give {} back their respawn point {}: {}",
                        player.getScoreboardName(), tag, error))
                .orElse(null);
        player.setRespawnPosition(config, false);
        *///?} else {
        int[] pos = Nbt.intArray(tag, "pos");
        if (pos.length == 3) {
            player.setRespawnPosition(ResourceKey.create(Registries.DIMENSION, Ids.parse(Nbt.string(tag, "dimension"))),
                    new BlockPos(pos[0], pos[1], pos[2]), Nbt.getFloat(tag, "angle"), Nbt.getByte(tag, "forced") != 0, false);
        } else {
            player.setRespawnPosition(Level.OVERWORLD, null, 0.0F, false, false);
        }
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
        tag.putInt("xp_level", xpLevel);
        tag.putFloat("xp_progress", xpProgress);
        tag.putInt("xp_total", xpTotal);
        tag.put("respawn", respawn);
        return tag;
    }

    static EditRecord load(CompoundTag tag) {
        return new EditRecord(Ids.parse(Nbt.string(tag, "structure")),
                ResourceKey.create(Registries.DIMENSION, Ids.parse(Nbt.string(tag, "home"))),
                Nbt.getDouble(tag, "x"), Nbt.getDouble(tag, "y"), Nbt.getDouble(tag, "z"),
                Nbt.getFloat(tag, "y_rot"), Nbt.getFloat(tag, "x_rot"), Nbt.getInt(tag, "game_mode"), Nbt.getInt(tag, "selected"),
                Nbt.list(tag, "inventory", Tag.TAG_COMPOUND), Nbt.list(tag, "ender_chest", Tag.TAG_COMPOUND),
                Nbt.getInt(tag, "xp_level"), Nbt.getFloat(tag, "xp_progress"), Nbt.getInt(tag, "xp_total"), Nbt.compound(tag, "respawn"));
    }
}
