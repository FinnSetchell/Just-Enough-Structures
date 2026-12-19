package com.finndog.justenoughstructures.compat.emi;

import dev.emi.emi.registry.EmiRecipes;
import dev.emi.emi.screen.EmiScreenManager;
import dev.emi.emi.screen.RecipeScreen;
import net.minecraft.client.gui.screens.Screen;

/** Whether EMI shows its overlay, and where its recipe view is, for the button beside it. */
public final class EmiOverlay {
    private EmiOverlay() {
    }

    /**
     * EMI's API can't say, so this asks what EMI's own two buttons follow: hidden while the player has
     * turned EMI off with its key, and while it loads. Also hidden while EMI still bakes its recipes after
     * a load, as it writes that on the button's row, from x 48.
     */
    public static boolean shown() {
        return !EmiScreenManager.isDisabled() && EmiRecipes.activeWorker == null;
    }

    /**
     * Where EMI's own recipe view starts on the left, as EMI keeps its lists off it (its workstation
     * column included), or -1 on any other screen. EMI shows its overlay and its two buttons there too,
     * in the same row as on a container (RecipeScreen.init calls EmiScreenManager.addWidgets).
     */
    public static int recipeScreenLeft(Screen screen) {
        return screen instanceof RecipeScreen recipes ? recipes.getBounds().x() : -1;
    }
}
