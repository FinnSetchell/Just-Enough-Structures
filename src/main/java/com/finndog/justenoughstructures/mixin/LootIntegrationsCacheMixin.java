package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.loot.LootIntegrations;
import com.finndog.justenoughstructures.loot.LootRolls;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes each of Loot Integrations' modifiers roll its source afresh in JES's rolls, in place of the
 * stacks it kept from its last few, and puts it back as it was after (LootIntegrations.beforeApply).
 * The method is its own, so its name is the same on every loader. Without the mod this does nothing.
 */
@Pseudo
@Mixin(targets = "com.lootintegrations.loot.GlobalLootModifierIntegration", remap = false)
public abstract class LootIntegrationsCacheMixin {
    @Inject(method = "doApply", at = @At("HEAD"), remap = false, require = 0)
    private void justenoughstructures$freshInJesRolls(CallbackInfo ci) {
        if (LootRolls.rolling()) {
            LootIntegrations.beforeApply(this);
        }
    }
}
