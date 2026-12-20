package com.finndog.justenoughstructures.gametest.mixin;

import com.finndog.justenoughstructures.gametest.StartRules;
import java.util.Optional;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Refuses a structure's start where {@link StartRules} says another mod's rule would. */
@Mixin(Structure.class)
abstract class StartRulesMixin {
    @Inject(method = "findValidGenerationPoint", at = @At("HEAD"), cancellable = true)
    private void jesTest$startRule(Structure.GenerationContext context, CallbackInfoReturnable<Optional<Structure.GenerationStub>> cir) {
        if (StartRules.refuses((Structure) (Object) this, context)) {
            cir.setReturnValue(Optional.empty());
        }
    }
}
