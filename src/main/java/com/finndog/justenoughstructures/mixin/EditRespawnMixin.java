package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditPlots;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if <1.21.11 {
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
//?}

/**
 * Beds and respawn anchors in the structure edit dimension leave a player's respawn point where it is:
 * a plot is cleared once they leave, so they'd respawn at the world's spawn instead of at home. A
 * respawn point that's forced, as /spawnpoint sets one, is still set there.
 */
@Mixin(ServerPlayer.class)
abstract class EditRespawnMixin {
    //? if >=1.21.11 {
    /*@Inject(method = "setRespawnPosition", at = @At("HEAD"), cancellable = true)
    private void justenoughstructures$keepRespawnPoint(ServerPlayer.RespawnConfig respawn, boolean tell, CallbackInfo ci) {
        if (respawn != null && !respawn.forced() && respawn.respawnData().dimension().equals(EditPlots.LEVEL)) {
            ci.cancel();
        }
    }
    *///?} else {
    @Inject(method = "setRespawnPosition", at = @At("HEAD"), cancellable = true)
    private void justenoughstructures$keepRespawnPoint(ResourceKey<Level> dimension, BlockPos pos, float angle, boolean forced, boolean tell, CallbackInfo ci) {
        if (pos != null && !forced && dimension.equals(EditPlots.LEVEL)) {
            ci.cancel();
        }
    }
    //?}
}
