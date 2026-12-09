package com.finndog.justenoughstructures.gametest.mixin;

//? if forge {
/*import com.finndog.justenoughstructures.JustEnoughStructures;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraftforge.client.loading.ClientModLoader;
import net.minecraftforge.fml.ModLoadingWarning;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/^*
 * Forge stops at a list of the warnings mods loaded with until someone carries on, which a hidden
 * window never does, and carrying on goes to the title screen, dropping a world or server the game
 * was started with. In an autoshot run this answers Forge's own "show load warnings" setting with no,
 * so Forge logs the warnings and goes on as it would for a player who turned them off. A warning about
 * JES crashes the run instead, so it fails rather than going by unseen, as on NeoForge.
 ^/
@Mixin(value = ClientModLoader.class, remap = false)
public abstract class ForgeLoadWarningsMixin {
    /^* JES's mod id, or its test mod's. ^/
    private static final Pattern JES = Pattern.compile("\\b" + JustEnoughStructures.MOD_ID + "(_gametest)?\\b");

    @ModifyExpressionValue(method = "completeModLoading", at = @At(value = "INVOKE",
            target = "Lnet/minecraftforge/common/ForgeConfig$Client;showLoadWarnings()Z"))
    private static boolean justenoughstructures_gametest$logWarnings(boolean show, @Local List<ModLoadingWarning> warnings) {
        if (!show || System.getProperty("jes.autoshot") == null) {
            return show;
        }
        List<String> aboutJes = new ArrayList<>();
        for (ModLoadingWarning warning : warnings) {
            String text = warning.formatToString();
            if (JES.matcher(text).find()) {
                aboutJes.add(text);
            }
        }
        if (!aboutJes.isEmpty()) {
            throw new IllegalStateException("Forge warned about JES while loading: " + String.join("; ", aboutJes));
        }
        return false;
    }
}
*///?}
