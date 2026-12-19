package com.finndog.justenoughstructures.gametest.mixin;

//? if forge && >=1.21.11 && <26.1 {
/*import com.finndog.justenoughstructures.gametest.forge.ForgeGameTests;
import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/^*
 * Tells {@link ForgeGameTests} as each registry loaded with the world's data has been read, before
 * it's frozen, the last moment the tests can still be added to theirs. Only for registries loaded
 * from data: a client gets the tests along with the rest of the registries the server sends it. Only
 * on Forge for 1.21.11, which has no registry load tasks yet.
 ^/
@Mixin(targets = "net.minecraft.resources.RegistryDataLoader$Loader")
public abstract class ForgeRegistryLoaderMixin<T> {
    @Shadow
    @Final
    private WritableRegistry<T> registry;

    @Inject(method = "loadFromResources", at = @At("RETURN"))
    private void justenoughstructures_gametest$addTests(ResourceManager resources, RegistryOps.RegistryInfoLookup lookup, CallbackInfo ci) {
        ForgeGameTests.beforeFreeze(registry);
    }
}
*///?}
