package com.finndog.justenoughstructures.gametest.mixin;

import com.finndog.justenoughstructures.gametest.RefusedTeleports;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
//? if >=1.21.2 {
/*import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
*///?} else {
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

/** Lets {@link RefusedTeleports} refuse the game's own teleport between dimensions. */
@Mixin(ServerPlayer.class)
abstract class RefusedTeleportsMixin {
    //? if >=1.21.2 {
    /*@Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FFZ)Z", at = @At("HEAD"), cancellable = true)
    private void jesTest$refuse(ServerLevel level, double x, double y, double z, java.util.Set<?> relative, float yRot, float xRot,
                                boolean setCamera, CallbackInfoReturnable<Boolean> cir) {
        if (RefusedTeleports.refuses((ServerPlayer) (Object) this, level)) {
            cir.setReturnValue(false);
        }
    }
    *///?} else {
    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V", at = @At("HEAD"), cancellable = true)
    private void jesTest$refuse(ServerLevel level, double x, double y, double z, float yRot, float xRot, CallbackInfo ci) {
        if (RefusedTeleports.refuses((ServerPlayer) (Object) this, level)) {
            ci.cancel();
        }
    }
    //?}
}
