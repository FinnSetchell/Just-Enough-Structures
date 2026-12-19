package com.finndog.justenoughstructures.gametest.mixin;

import com.finndog.justenoughstructures.gametest.SwappedLoot;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets {@link SwappedLoot} note containers as Lootr does: at the head of the chunk starting a block entity's ticker. */
@Mixin(LevelChunk.class)
abstract class SwappedLootTickerMixin {
    @Inject(method = "updateBlockEntityTicker", at = @At("HEAD"))
    private void jesTest$noteTicker(BlockEntity blockEntity, CallbackInfo ci) {
        SwappedLoot.noted(blockEntity, ((LevelChunk) (Object) this).getLevel());
    }
}
