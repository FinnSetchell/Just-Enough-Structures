package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditPlots;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mobs in the structure edit dimension never despawn. Otherwise Peaceful takes out a structure's
 * monsters and the ones a player adds, and a mob with no player within 128 blocks goes too, as one
 * in a plot does while everyone edits elsewhere, and a save would keep each of them as taken out.
 * From 1.20.1 to 26.4, Mob is the only class that overrides Entity.checkDespawn, which the level
 * calls for each entity it ticks.
 */
@Mixin(Mob.class)
abstract class EditDespawnMixin {
    @Inject(method = "checkDespawn", at = @At("HEAD"), cancellable = true)
    private void justenoughstructures$noDespawnInEditDimension(CallbackInfo ci) {
        if (((Mob) (Object) this).level().dimension().equals(EditPlots.LEVEL)) {
            ci.cancel();
        }
    }
}
