package com.finndog.justenoughstructures.gametest.mixin;

import com.finndog.justenoughstructures.gametest.BiomeTies;
import net.minecraft.world.level.dimension.LevelStem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ties a stem's biome source to its dimension when the stem is made, where Biolith does. */
@Mixin(LevelStem.class)
abstract class TiedBiomeSourcesMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void jesTest$tie(CallbackInfo ci) {
        BiomeTies.tie(((LevelStem) (Object) this).generator().getBiomeSource());
    }
}
