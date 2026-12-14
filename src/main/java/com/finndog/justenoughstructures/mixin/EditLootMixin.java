package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.server.EditCopies;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells live copy when the game rolled a container's loot in the structure edit dimension, which isn't a player's change. */
@Mixin(LootTable.class)
abstract class EditLootMixin {
    @Inject(method = "fill", at = @At("RETURN"))
    private void justenoughstructures$noteRolled(Container container, LootParams params, long seed, CallbackInfo ci) {
        if (container instanceof BlockEntity blockEntity) {
            EditCopies.rolled(blockEntity);
        }
    }
}
