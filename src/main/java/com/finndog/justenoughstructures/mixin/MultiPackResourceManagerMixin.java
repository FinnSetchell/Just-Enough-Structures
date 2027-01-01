package com.finndog.justenoughstructures.mixin;

import com.finndog.justenoughstructures.overrides.OverridePack;
import java.util.List;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Checks the edited structure files against the rest of a world's datapacks before anything is read from them. */
@Mixin(MultiPackResourceManager.class)
public abstract class MultiPackResourceManagerMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void justenoughstructures$checkStructureFiles(PackType type, List<PackResources> packs, CallbackInfo ci) {
        if (type == PackType.SERVER_DATA) {
            OverridePack.stacked((ResourceManager) (Object) this, packs);
        }
    }
}
