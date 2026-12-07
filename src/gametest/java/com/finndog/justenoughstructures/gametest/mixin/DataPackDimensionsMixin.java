package com.finndog.justenoughstructures.gametest.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.WorldLoader;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The test server makes its world from the flat preset alone, leaving out the dimensions data packs
 * add, which a dedicated server and a new singleplayer world both take. This gives it the data pack
 * dimensions the same way, so JES's structure edit dimension is there to test. The call sits in a
 * lambda inside create, hence the method wildcard; it's the only call to bake in the class.
 */
@Mixin(GameTestServer.class)
abstract class DataPackDimensionsMixin {
    @WrapOperation(method = "*", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/WorldDimensions;bake(Lnet/minecraft/core/Registry;)Lnet/minecraft/world/level/levelgen/WorldDimensions$Complete;"))
    private static WorldDimensions.Complete jesTest$withDataPackDimensions(WorldDimensions dimensions, Registry<LevelStem> none,
            Operation<WorldDimensions.Complete> original, @Local(argsOnly = true) WorldLoader.DataLoadContext context) {
        return original.call(dimensions, context.datapackDimensions().registryOrThrow(Registries.LEVEL_STEM));
    }
}
