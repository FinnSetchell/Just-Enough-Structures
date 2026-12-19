package com.finndog.justenoughstructures.gametest.forge;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
//? if >=1.21.11 {
/*import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
*///?}

/**
 * The test mod's entry class on Forge. Its tests are found by their annotation: by Forge itself
 * before 1.21.11, and from then by {@link ForgeGameTests}.
 */
@Mod("justenoughstructures_gametest")
public final class JesGameTestMod {
    //? if >=1.21.11 {
    /*public JesGameTestMod(FMLJavaModLoadingContext context) {
        ForgeGameTests.register(context.getModBusGroup());
        AddItemModifier.register(context.getModBusGroup());
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ForgeAutoshot.install();
        }
    }
    *///?} else {
    public JesGameTestMod() {
        AddItemModifier.register(net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus());
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ForgeAutoshot.install();
        }
    }
    //?}
}
