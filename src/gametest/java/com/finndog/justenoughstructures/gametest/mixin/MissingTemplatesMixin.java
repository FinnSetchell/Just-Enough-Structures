package com.finndog.justenoughstructures.gametest.mixin;

import com.finndog.justenoughstructures.gametest.MissingTemplates;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Answers for {@link MissingTemplates}' templates as for missing files, keeping nothing in the manager's cache. */
@Mixin(StructureTemplateManager.class)
abstract class MissingTemplatesMixin {
    @Inject(method = "get", at = @At("HEAD"), cancellable = true)
    private void jesTest$missing(ResourceLocation id, CallbackInfoReturnable<Optional<StructureTemplate>> cir) {
        if (MissingTemplates.missing(id)) {
            cir.setReturnValue(Optional.empty());
        }
    }

    //? if >=26.4 {
    /*// From 26.4 the manager hands out one shared empty template for a missing file.
    @Inject(method = "getOrEmpty", at = @At("HEAD"), cancellable = true)
    private void jesTest$missingMade(ResourceLocation id, CallbackInfoReturnable<StructureTemplate> cir) {
        if (MissingTemplates.missing(id)) {
            cir.setReturnValue(StructureTemplate.EMPTY);
        }
    }
    *///?} else {
    @Inject(method = "getOrCreate", at = @At("HEAD"), cancellable = true)
    private void jesTest$missingMade(ResourceLocation id, CallbackInfoReturnable<StructureTemplate> cir) {
        if (MissingTemplates.missing(id)) {
            cir.setReturnValue(new StructureTemplate());
        }
    }
    //?}
}
