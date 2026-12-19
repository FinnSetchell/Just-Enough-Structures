package com.finndog.justenoughstructures.mixin;

import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
//? if <1.21.11 {
import com.finndog.justenoughstructures.server.EditPlots;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.injection.At;
//?}

/**
 * No rain or storms in the structure edit dimension before 26.1. There every dimension with sky light
 * follows the overworld's weather, which darkens its sky, and no dimension type setting stops that
 * short of taking its sky light away. From 26.1 the edit dimension's type turns weather off itself,
 * the game's own way (no dimension with a ceiling has weather), so this is applied only before 26.1
 * (see JesMixinPlugin).
 */
@Mixin(ServerLevel.class)
abstract class EditWeatherMixin {
    //? if <1.21.11 {
    /** The weather only moves on in dimensions with sky light: the edit dimension counts as having none here. */
    @ModifyExpressionValue(method = "advanceWeatherCycle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/dimension/DimensionType;hasSkyLight()Z"))
    private boolean justenoughstructures$noWeatherInEditDimension(boolean skyLight) {
        return skyLight && !((ServerLevel) (Object) this).dimension().equals(EditPlots.LEVEL);
    }
    //?}
}
