package com.finndog.justenoughstructures.gametest.mixin;

import com.finndog.justenoughstructures.gametest.RemovedLinks;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets {@link RemovedLinks} act as Create's link does when its block entity is removed. */
@Mixin(BlockEntity.class)
abstract class RemovedLinksMixin {
    @Inject(method = "setRemoved", at = @At("TAIL"))
    private void jesTest$removed(CallbackInfo ci) {
        RemovedLinks.removed((BlockEntity) (Object) this);
    }
}
