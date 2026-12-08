package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.client.render.EditOutlines;
import com.finndog.justenoughstructures.client.screen.FlyInput;
import com.finndog.justenoughstructures.client.screen.JesScreen;
import com.finndog.justenoughstructures.client.screen.ViewerButton;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
//? if >=26.1 {
/*import com.finndog.justenoughstructures.JustEnoughStructures;
*///?}

public final class JesClient {
    //? if neoforge && >=26.1 {
    /*// 26.1 lists each mod's keys under a category, named by key.category.<id>, which NeoForge has
    // registered along with the keys.
    public static final KeyMapping.Category CATEGORY = new KeyMapping.Category(JustEnoughStructures.id("main"));
    public static final KeyMapping OPEN = new KeyMapping("key.justenoughstructures.open", InputConstants.Type.KEYSYM,
            InputConstants.KEY_K, CATEGORY);
    *///?} else if >=26.1 {
    /*// 26.1 lists each mod's keys under a category it registers, named by key.category.<id>.
    public static final KeyMapping OPEN = new KeyMapping("key.justenoughstructures.open", InputConstants.Type.KEYSYM,
            InputConstants.KEY_K, KeyMapping.Category.register(JustEnoughStructures.id("main")));
    *///?} else {
    public static final KeyMapping OPEN = new KeyMapping("key.justenoughstructures.open", InputConstants.Type.KEYSYM,
            InputConstants.KEY_K, "key.categories.justenoughstructures");
    //?}

    private JesClient() {
    }

    /** Opens the browser for /jes open, on {@code structure} if it's given, over the current screen. */
    public static void openBrowser(Minecraft minecraft, ResourceLocation structure) {
        if (minecraft.player == null) {
            return;
        }
        if (minecraft.screen instanceof JesScreen browser) {
            if (structure != null) {
                browser.select(structure);
            }
            return;
        }
        if (structure != null) {
            JesScreen.startOn(structure);
        }
        minecraft.setScreen(new JesScreen());
    }

    /** Called every client tick by the loader. */
    public static void tick(Minecraft minecraft) {
        // Keeps asking for the loot index while it's being built, even with the browser shut,
        // since the recipe viewer plugins wait on it too.
        ClientRequests.tick();
        // The browser gives the mouse back itself when it stops flying, but not if another mod swaps
        // the screen without closing it. FlyInput, not JesScreen: this runs from start-up, and loading
        // the browser then would make its items before the game's registries are ready.
        FlyInput.backstop(minecraft);
        ViewerButton.tick(minecraft);
        //? if >=26.1 {
        /*EditOutlines.tick(minecraft);
        *///?}
        // Set to Command only, the key does nothing: the browser opens with /jes open alone.
        while (OPEN.consumeClick()) {
            if (minecraft.player != null && minecraft.screen == null && !ClientState.isCommandOnly()) {
                minecraft.setScreen(new JesScreen());
            }
        }
    }
}
