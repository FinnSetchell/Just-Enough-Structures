package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

/**
 * Where a player was before going into the structure edit dimension, which way they faced and their
 * game mode, so leaving takes them back and puts their game mode back. Nothing else of the player's is
 * touched: they keep their inventory, experience, effects and everything other mods keep on them, in
 * and out. Editing is a Pack tools feature, for players who may use creative anyway.
 */
record EditRecord(ResourceLocation structure, ResourceKey<Level> home, double x, double y, double z, float yRot, float xRot,
                  int gameMode) {

    static EditRecord capture(ServerPlayer player, ResourceLocation structure) {
        return new EditRecord(structure, Players.level(player).dimension(), player.getX(), player.getY(), player.getZ(),
                player.getYRot(), player.getXRot(), player.gameMode.getGameModeForPlayer().getId());
    }

    /** Puts back the player's game mode. */
    void restore(ServerPlayer player) {
        player.setGameMode(GameType.byId(gameMode));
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
        return tag;
    }

    static EditRecord load(CompoundTag tag) {
        return new EditRecord(Ids.parse(Nbt.string(tag, "structure")),
                ResourceKey.create(Registries.DIMENSION, Ids.parse(Nbt.string(tag, "home"))),
                Nbt.getDouble(tag, "x"), Nbt.getDouble(tag, "y"), Nbt.getDouble(tag, "z"),
                Nbt.getFloat(tag, "y_rot"), Nbt.getFloat(tag, "x_rot"), Nbt.getInt(tag, "game_mode"));
    }
}
