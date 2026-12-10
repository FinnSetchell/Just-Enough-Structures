package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.client.VoidClicks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.StructureVoidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * In the structure edit dimension a structure void has no shape while the player has clicks going
 * through voids, so aiming at one finds the block behind it instead. Its small cube is all the game
 * hits or outlines; it never had anything to stand on. The same method from 1.20.1 to 26.4.
 */
@Mixin(StructureVoidBlock.class)
abstract class EditVoidsMixin {
    @Inject(method = "getShape", at = @At("HEAD"), cancellable = true)
    private void justenoughstructures$clickThroughInEditDimension(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context,
            CallbackInfoReturnable<VoxelShape> cir) {
        if (VoidClicks.through(level)) {
            cir.setReturnValue(Shapes.empty());
        }
    }
}
