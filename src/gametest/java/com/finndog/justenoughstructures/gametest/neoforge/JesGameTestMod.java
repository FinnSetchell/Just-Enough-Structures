package com.finndog.justenoughstructures.gametest.neoforge;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
//? if >=1.21.11 {
/*import net.neoforged.bus.api.IEventBus;
*///?}

/**
 * The test mod's entry class on NeoForge. Its tests are found by their annotation: by NeoForge
 * itself before 26.1, and from then by {@link NeoForgeGameTests}.
 */
@Mod("justenoughstructures_gametest")
public final class JesGameTestMod {
    //? if >=1.21.11 {
    /*public JesGameTestMod(IEventBus modBus) {
        NeoForgeGameTests.register(modBus);
        AddItemModifier.register(modBus);
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            NeoForgeAutoshot.install();
        }
    }
    *///?} else {
    public JesGameTestMod(net.neoforged.bus.api.IEventBus modBus) {
        AddItemModifier.register(modBus);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            NeoForgeAutoshot.install();
        }
    }
    //?}
}
