package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditMobs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Freezes or turns away what is added to the structure edit dimension, see {@link EditMobs}. From
 * 1.20.1 to 26.4 and on every loader, a structure's mobs, a spawner's, a spawn egg's and /summon's all
 * go through addEntity, as the call adding them runs. Mobs read back with their chunk don't, and were
 * frozen when they were first added. Not the loaders' own events: Fabric's comes only once the mob's
 * chunk is visible, and only newer versions of Fabric API have one that can refuse an entity.
 */
@Mixin(ServerLevel.class)
abstract class EditMobsMixin {
    @Inject(method = "addEntity", at = @At("HEAD"), cancellable = true)
    private void justenoughstructures$freezeOrTurnAway(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!EditMobs.joining(entity, (ServerLevel) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    // A mob JES places is known as the level takes it, which it does whether or not its chunk shows entities yet.
    @Inject(method = "addEntity", at = @At("RETURN"))
    private void justenoughstructures$noteJoined(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            EditMobs.joined(entity, (ServerLevel) (Object) this);
        }
    }
}
