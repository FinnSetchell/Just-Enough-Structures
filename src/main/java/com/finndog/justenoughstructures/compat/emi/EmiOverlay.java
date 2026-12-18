package com.finndog.justenoughstructures.compat.emi;

import dev.emi.emi.registry.EmiRecipes;
import dev.emi.emi.screen.EmiScreenManager;

/** Whether EMI shows its overlay, for the button beside it. */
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
}
