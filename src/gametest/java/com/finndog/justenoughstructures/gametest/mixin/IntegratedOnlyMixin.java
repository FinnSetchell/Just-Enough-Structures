package com.finndog.justenoughstructures.gametest.mixin;

import net.minecraft.gametest.framework.GameTestServer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * A run given Integrated Villages with -Pintegrated, or Loot Integrations with -Plootintegrations
 * (1.20.1 Fabric only), runs only that mod's own tests. Integrated Villages' mods and Loot Integrations
 * change vanilla loot, which JES's loot tests check, and Create brings game tests of its own.
 */
@Mixin(GameTestServer.class)
abstract class IntegratedOnlyMixin {
    //? if <1.21 {
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method = "create", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), argsOnly = true)
    private static java.util.Collection<net.minecraft.gametest.framework.GameTestBatch> jesTest$onlyIntegrated(
            java.util.Collection<net.minecraft.gametest.framework.GameTestBatch> batches) {
        String asked = System.getProperty("jes.gametest.only", "");
        String only = !asked.isEmpty() ? asked : com.finndog.justenoughstructures.gametest.TestMods.integrated() ? "jesgametests.integrated"
                : com.finndog.justenoughstructures.gametest.TestMods.lootIntegrations() ? "jesgametests.reallootintegrations" : null;
        if (only == null) {
            return batches;
        }
        java.util.List<net.minecraft.gametest.framework.GameTestBatch> kept = new java.util.ArrayList<>();
        for (net.minecraft.gametest.framework.GameTestBatch batch : batches) {
            java.util.List<net.minecraft.gametest.framework.TestFunction> tests = batch.getTestFunctions().stream()
                    .filter(test -> test.getTestName().startsWith(only)).toList();
            if (!tests.isEmpty()) {
                kept.add(new net.minecraft.gametest.framework.GameTestBatch(batch.getName(), tests, batch::runBeforeBatchFunction,
                        batch::runAfterBatchFunction));
            }
        }
        return kept;
    }
    //?}
}
