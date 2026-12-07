package com.finndog.justenoughstructures.compat.emi;

import dev.emi.emi.screen.EmiScreenManager;

/** Whether EMI shows its overlay, for the button beside it. */
public final class EmiOverlay {
    private EmiOverlay() {
    }

    /**
     * EMI's API can't say, so this asks what EMI's own two buttons follow: hidden while the player has
     * turned EMI off with its key, and while it loads.
     */
    public static boolean shown() {
        return !EmiScreenManager.isDisabled();
    }
}
