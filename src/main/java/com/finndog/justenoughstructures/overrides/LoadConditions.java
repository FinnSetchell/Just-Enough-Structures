package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JesLog;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
//? if fabric && >=1.21 {
/*import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditions;
*///?}
//? if fabric && >=1.21 && <1.21.2 {
/*import net.fabricmc.loader.api.FabricLoader;
*///?}
//? if neoforge {
/*import com.mojang.serialization.JsonOps;
import net.neoforged.neoforge.common.conditions.ICondition;
*///?}
//? if forge && >=1.21 {
/*import com.mojang.serialization.JsonOps;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryOps;
import net.minecraftforge.common.ForgeHooks;
*///?}
//? if forge && <1.21 {
/*import net.minecraftforge.common.crafting.conditions.ICondition;
*///?}

/**
 * Whether the game loads a structure's file, going by the conditions the loaders let a file have, like a
 * mod's setting being on. One whose conditions aren't met is passed over, as if it weren't there.
 */
final class LoadConditions {
    /** Where the loaders keep a file's conditions. */
    static final List<String> KEYS = List.of("fabric:load_conditions", "neoforge:conditions", "forge:conditions", "forge:condition");
    /** Conditions on what a world has, which isn't known before its files are read. */
    private static final Set<String> NEED_WORLD = Set.of("registry_contains", "tags_populated", "features_enabled", "registered", "tag_empty", "feature_flags_enabled");

    //? if fabric && >=1.21 && <1.21.2 {
    /*// Fabric API came to go by them for these files during 1.21.1. Before, it loads them whatever they say.
    private static final boolean USED = FabricLoader.getInstance().getModContainer("fabric-resource-conditions-api-v1")
            .flatMap(mod -> mod.findPath("net/fabricmc/fabric/mixin/resource/conditions/RegistryLoaderMixin.class")).isPresent();
    *///?} else if fabric && <1.21 {
    private static final boolean USED = false;
    //?} else {
    /*private static final boolean USED = true;
    *///?}

    private LoadConditions() {
    }

    /** False only if the file's conditions are known not to be met. Those of a tag aren't looked at, by the game either. */
    static boolean met(ResourceLocation file, String text) {
        if (!USED || file.getPath().startsWith("tags/")) {
            return true;
        }
        try {
            return !(JsonParser.parseString(text) instanceof JsonObject json)
                    || KEYS.stream().anyMatch(key -> json.has(key) && needsWorld(json.get(key))) || test(json);
        } catch (RuntimeException | LinkageError e) {
            JesLog.debug("Couldn't tell whether the conditions of {} are met, so they count as met", file, e);
            return true;
        }
    }

    private static boolean test(JsonObject json) {
        //? if fabric && >=1.21 {
        /*JsonElement conditions = json.get(ResourceConditions.CONDITIONS_KEY);
        return conditions == null || ResourceCondition.CONDITION_CODEC.parse(JsonOps.INSTANCE, conditions).getOrThrow().test(null);
        *///?} else if neoforge {
        /*return ICondition.conditionsMatched(JsonOps.INSTANCE, json);
        *///?} else if forge && >=1.21 {
        /*return ForgeHooks.readAndTestCondition(RegistryOps.create(JsonOps.INSTANCE, RegistryAccess.EMPTY), json);
        *///?} else if forge {
        /*return ICondition.shouldRegisterEntry(json);
        *///?} else {
        return true;
        //?}
    }

    private static boolean needsWorld(JsonElement conditions) {
        if (conditions instanceof JsonArray array) {
            return array.asList().stream().anyMatch(LoadConditions::needsWorld);
        }
        if (conditions instanceof JsonObject object) {
            return object.entrySet().stream().anyMatch(entry -> needsWorld(entry.getValue()));
        }
        String word = conditions.isJsonPrimitive() ? conditions.getAsString() : "";
        return NEED_WORLD.contains(word.substring(word.indexOf(':') + 1));
    }
}
