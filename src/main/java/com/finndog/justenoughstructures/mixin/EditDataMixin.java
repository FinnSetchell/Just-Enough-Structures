package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditCopies;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Notes each block in the structure edit dimension whose data changed while its block stayed the same,
 * as a sign's text or a chest's items. From 1.20.1 to 26.4 a block entity's setChanged calls
 * blockEntityChanged so its chunk is saved, whatever changed it: a player, /data or another mod.
 * Elsewhere it costs one dimension check.
 */
@Mixin(Level.class)
abstract class EditDataMixin {
    @Inject(method = "blockEntityChanged", at = @At("HEAD"))
    private void justenoughstructures$noteEditData(BlockPos pos, CallbackInfo ci) {
        EditCopies.dataChanged((Level) (Object) this, pos);
    }
}
