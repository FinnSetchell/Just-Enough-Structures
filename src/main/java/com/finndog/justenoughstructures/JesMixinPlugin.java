package com.finndog.justenoughstructures;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Leaves out the mixins into other mods when those mods aren't installed. Mixin skips them anyway,
 * but on Fabric only after a warning in the log about the missing class. Says in the log when one of
 * the edit plot's placing hooks found nothing to hook, as another mod rewrote the method.
 */
public final class JesMixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".C2meRandomMixin") || mixinClassName.endsWith(".TierifyAttributesMixin")
                || mixinClassName.endsWith(".LootIntegrationsCacheMixin") || mixinClassName.endsWith(".FtbQuestsTaskButtonMixin")) {
            return installed(targetClassName);
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        List<String> mixins = new ArrayList<>();
        // The FTB Quests link's, only on the builds that have it, as every mixin the config lists must
        // exist, and only with FTB Quests installed: Mixin warns about a missing target before asking
        // shouldApplyMixin about a mixin handed over here.
        //? if ftbquests {
        if (installed("dev.ftb.mods.ftbquests.client.gui.quests.TaskButton")) {
            mixins.add("FtbQuestsTaskButtonMixin");
        }
        //?}
        // The leave hook Fabric API 1.20.1 lacks; later builds use Fabric API's own leave event.
        //? if fabric && <1.21 {
        mixins.add("fabric.PlayerListMixin");
        //?}
        // Weather in the edit dimension; from 26.1 its dimension type turns weather off itself.
        //? if <26.1 {
        mixins.add("EditWeatherMixin");
        //?}
        return mixins.isEmpty() ? null : mixins;
    }

    /** Whether another mod's class is there, found without loading it. */
    private static boolean installed(String className) {
        return JesMixinPlugin.class.getClassLoader().getResource(className.replace('.', '/') + ".class") != null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (mixinClassName.endsWith(".EditPlacingMixin")) {
            // How many calls each hook should have taken over: onPlace in setBlockState, and the ticker there and in addAndRegisterBlockEntity.
            hooked(targetClass, "justenoughstructures$placeInertly", 1);
            hooked(targetClass, "justenoughstructures$noTicker", 2);
            //? if forge || neoforge {
            /*hooked(targetClass, "justenoughstructures$noOnLoad", 1);
            *///?}
        }
    }

    /** Logs when fewer calls in {@code target} go through the hook than it should have taken over. */
    private static void hooked(ClassNode target, String hook, int expected) {
        int found = 0;
        for (MethodNode method : target.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.name.endsWith(hook)) {
                    found++;
                }
            }
        }
        if (found < expected) {
            LoggerFactory.getLogger("Just Enough Structures").warn("{} of the {} calls the edit plot's {} should take over in {} were found: another mod "
                    + "may have rewritten them, so blocks JES places in edit plots may react as a player's would", found, expected, hook, target.name);
        }
    }
}
