package com.finndog.justenoughstructures.mixin.fabric;

import com.finndog.justenoughstructures.server.JesServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player leaving, on Fabric 1.20.1, as the game starts removing them and before it saves them: where
 * Forge and NeoForge fire their logout event, and Fabric API from 1.21 its own leave event. Fabric API
 * 1.20.1 only has the connection's disconnect event, which can come after the save. Applied only on
 * Fabric 1.20.1 (see JesMixinPlugin).
 */
@Mixin(PlayerList.class)
abstract class PlayerListMixin {
    @Inject(method = "remove", at = @At("HEAD"))
    private void justenoughstructures$left(ServerPlayer player, CallbackInfo ci) {
        JesServer.left(player);
    }
}
