package com.finndog.justenoughstructures.gametest.mixin;

import com.finndog.justenoughstructures.gametest.SwappedLoot;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets {@link SwappedLoot} note containers as Lootr on NeoForge does: one that reads its data while it's
 * already in a level. Every block entity's data goes through load on 1.20.1 and loadWithComponents from
 * 1.21; one being read from disk or made by BlockEntity.loadStatic isn't in a level yet.
 */
@Mixin(BlockEntity.class)
abstract class SwappedLootLoadMixin {
    //? if >=1.21 {
    /*@Inject(method = "loadWithComponents", at = @At("TAIL"))
    *///?} else {
    @Inject(method = "load", at = @At("TAIL"))
    //?}
    private void jesTest$noteLoad(CallbackInfo ci) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (self.getLevel() != null) {
            SwappedLoot.noted(self, self.getLevel());
        }
    }
}
