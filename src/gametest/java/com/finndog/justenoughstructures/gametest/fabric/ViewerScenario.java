package com.finndog.justenoughstructures.gametest.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;

import com.finndog.justenoughstructures.client.screen.JesScreen;
import com.finndog.justenoughstructures.client.screen.ViewerButton;
//? if emi {
import com.finndog.justenoughstructures.compat.emi.JesEmiPlugin;
//?}
import com.finndog.justenoughstructures.compat.rei.JesReiPlugin;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.fabricmc.loader.api.FabricLoader;
import com.finndog.justenoughstructures.gametest.scripted.Director;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The "Found in structures" page in EMI or REI, whichever the dev runtime has (-Pviewer=emi or rei):
 * a saddle's page, a row's tooltip, clicking it through to the browser, opening the browser with the chest
 * button there, and going back to the inventory from each.
 */
final class ViewerScenario {
    private ViewerScenario() {
    }

    static Director build(Minecraft mc) {
        //? if emi {
        boolean emi = FabricLoader.getInstance().isModLoaded("emi");
        BooleanSupplier ready = emi ? JesEmiPlugin::ready : JesReiPlugin::ready;
        Consumer<ItemStack> show = emi ? JesEmiPlugin::showFoundIn : JesReiPlugin::showFoundIn;
        Supplier<int[]> firstRow = emi ? JesEmiPlugin::firstRow : JesReiPlugin::firstRow;
        //?} else {
        /*// No EMI for this version, so it's REI's page.
        boolean emi = false;
        BooleanSupplier ready = JesReiPlugin::ready;
        Consumer<ItemStack> show = JesReiPlugin::showFoundIn;
        Supplier<int[]> firstRow = JesReiPlugin::firstRow;
        *///?}
        String name = emi ? "emi" : "rei";
        Director d = new Director(mc);
        d.then(pause(40))
                .then(pressKey(InputConstants.KEY_E))
                .then(until(() -> mc.screen != null, 40))
                .then(until(ready, 12000))
                .then(pause(40))
                .then(shoot("v01_" + name + "_inventory"))
                .then(run(() -> show.accept(new ItemStack(Items.SADDLE))))
                .then(pause(60))
                .then(shoot("v02_" + name + "_found_in_saddle"))
                .then(moveTo(firstRow, 6))
                .then(pause(10))
                .then(shoot("v03_" + name + "_row"))
                .then(click())
                .then(pause(40))
                .then(shoot("v04_" + name + "_after_click"))
                .then(run(() -> {
                    if (mc.screen instanceof JesScreen) {
                        mc.screen.onClose();
                    }
                }))
                .then(pause(20))
                .then(shoot("v05_" + name + "_back"))
                // The chest button on the viewer's own page, and back out of both: once the browser has been
                // opened from the page, by a row or by the button, Esc there mustn't open it again.
                .then(moveTo(() -> ViewerButton.area(mc.screen).stream().findFirst().map(a -> new int[]{a[0] + 10, a[1] + 13}).orElse(new int[]{0, 0}), 6))
                .then(click())
                .then(until(() -> mc.screen instanceof JesScreen, 100))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> !(mc.screen instanceof JesScreen), 100))
                .then(pause(10))
                .then(shoot("v06_" + name + "_back_from_button"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(pause(10))
                .then(shoot("v07_" + name + "_closed"))
                .then(run(() -> {
                    if (!(mc.screen instanceof AbstractContainerScreen<?>)) {
                        throw new IllegalStateException("Esc on the recipe page went to " + mc.screen + ", not back to the inventory");
                    }
                }));
        return d;
    }
}
