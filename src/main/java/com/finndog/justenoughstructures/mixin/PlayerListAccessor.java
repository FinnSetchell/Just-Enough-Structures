package com.finndog.justenoughstructures.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Saves one player's file, for a player whose things were just put back after editing a structure. */
@Mixin(PlayerList.class)
public interface PlayerListAccessor {
    @Invoker("save")
    void justenoughstructures$save(ServerPlayer player);
}
