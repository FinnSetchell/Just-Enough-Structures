package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditCopies;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** As {@link EditLootMixin}, for suspicious sand and gravel, which roll their one item themselves as they're brushed. */
@Mixin(BrushableBlockEntity.class)
abstract class EditBrushMixin {
    @Inject(method = "unpackLootTable", at = @At("RETURN"))
    private void justenoughstructures$noteRolled(CallbackInfo ci) {
        EditCopies.rolled((BlockEntity) (Object) this);
    }
}
