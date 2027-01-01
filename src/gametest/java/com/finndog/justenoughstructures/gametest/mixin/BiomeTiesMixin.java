package com.finndog.justenoughstructures.gametest.mixin;

import com.finndog.justenoughstructures.gametest.BiomeTies;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Asks a multi-noise source's biome where Biolith hooks in, failing as Biolith does if it isn't tied. */
@Mixin(MultiNoiseBiomeSource.class)
abstract class BiomeTiesMixin {
    // Every getNoiseBiome: from 26.3 only the one taking a climate point is left, which the others call.
    @Inject(method = "getNoiseBiome", at = @At("HEAD"))
    private void jesTest$untied(CallbackInfoReturnable<Holder<Biome>> cir) {
        BiomeTies.check((BiomeSource) (Object) this);
    }
}
