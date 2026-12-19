package com.finndog.justenoughstructures.compat.explorerscompass;

// Explorer's Compass names things differently per loader and version; see stonecutter.gradle.kts.
//~ compass_names

import com.chaosthedude.explorerscompass.ExplorersCompass;
import com.chaosthedude.explorerscompass.items.ExplorersCompassItem;
import com.chaosthedude.explorerscompass.util.ItemUtils;
import com.chaosthedude.explorerscompass.util.StructureUtils;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.server.CompassSearch;
import com.finndog.justenoughstructures.server.Locating;
import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.Structure;
// Stonecutter reads && and || left to right, so these stay apart.
//? if neoforge && <1.21.11 {
/*import java.util.List;
*///?}
//? if forge && >=1.21 {
/*import java.util.List;
*///?}

/**
 * Starts the held Explorer's Compass searching, through the compass's search, as if the structure had
 * been selected in its screen. The screen won't offer what the compass can't do, but the search
 * doesn't check again, so this checks first.
 */
public final class ExplorersCompassSearch implements CompassSearch {
    private ExplorersCompassSearch() {
    }

    /**
     * Only called with Explorer's Compass installed, so its classes are never loaded otherwise. A build
     * missing a method this calls gets no link, as the failed call would crash the server.
     */
    public static void install() {
        if (!supported()) {
            JustEnoughStructures.LOGGER.warn("This Explorer's Compass is older than the one the browser works with, so it won't set the compass searching. Updating it brings that back");
            return;
        }
        Locating.setCompassSearch(new ExplorersCompassSearch());
    }

    /**
     * Whether the installed compass has what this calls. Older builds have no durability or XP cost to
     * check.
     */
    private static boolean supported() {
        //? if !forge || <1.21 {
        return has(ExplorersCompassItem.class, "isBroken") && has(StructureUtils.class, "getXpLevelsForStructure");
        //?} else {
        /*return true;
        *///?}
    }

    private static boolean has(Class<?> type, String method) {
        try {
            for (Method m : type.getMethods()) {
                if (m.getName().equals(method)) {
                    return true;
                }
            }
        } catch (LinkageError | RuntimeException e) {
            // A class that can't be inspected counts as missing.
        }
        return false;
    }

    @Override
    public Component search(ServerPlayer player, ResourceLocation structure) {
        ExplorersCompassItem compass = ExplorersCompass.EXPLORERS_COMPASS_ITEM;
        ItemStack stack = ItemUtils.getHeldItem(player, compass);
        if (stack.isEmpty()) {
            return Component.translatable("screen.justenoughstructures.compass_not_held");
        }
        // Its Forge build for 1.21 never breaks, and its searches cost nothing, so it has no checks for either.
        //? if !forge || <1.21 {
        if (compass.isBroken(stack)) {
            return Component.translatable("screen.justenoughstructures.compass_broken");
        }
        //?}
        ServerLevel level = Players.level(player);
        // Its config restrictions, like its blacklist, only filter its screen, so check them here.
        if (!StructureUtils.getAllowedStructureIDs(level).contains(structure)) {
            return Component.translatable("screen.justenoughstructures.compass_not_allowed");
        }
        // It would still charge for a search that can't start in this dimension, and lose its current target.
        Optional<Holder.Reference<Structure>> holder = Regs.holder(level.registryAccess().registryOrThrow(Registries.STRUCTURE),
                ResourceKey.create(Registries.STRUCTURE, structure));
        if (holder.isEmpty() || level.getChunkSource().getGeneratorState().getPlacementsForStructure(holder.get()).isEmpty()) {
            return Component.translatable("screen.justenoughstructures.locate_wrong_dimension");
        }
        //? if !forge || <1.21 {
        int levels = StructureUtils.getXpLevelsForStructure(level, structure);
        if (!player.getAbilities().instabuild && player.experienceLevel < levels) {
            return Component.translatable("screen.justenoughstructures.compass_needs_levels", levels);
        }
        //?}
        //? if neoforge && <1.21.11 {
        /*// Its NeoForge build searches for a group of structures, here a group of one, as its screen does.
        compass.searchForStructure(level, player, structure, List.of(structure), player.blockPosition(), stack, false);
        *///?} else if forge && >=1.21 {
        /*// Its Forge build for 1.21 does too, but without saying whether it's a group.
        compass.searchForStructure(level, player, structure, List.of(structure), player.blockPosition(), stack);
        *///?} else {
        compass.searchForStructure(level, player, player.blockPosition(), structure, false, stack);
        //?}
        return Component.translatable("screen.justenoughstructures.compass_now_searching");
    }
}
