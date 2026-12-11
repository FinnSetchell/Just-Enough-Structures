package com.finndog.justenoughstructures.client.screen;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A popup drawn like a chest: a chest's or a loot table's, or a spawner's, mob's or block's. */
interface PopupBox {
    /** Draws it, and returns the item under the mouse, or empty. */
    ItemStack render(GuiGraphics g, Font font, int mouseX, int mouseY);

    boolean contains(double mouseX, double mouseY, Font font);

    /** Where the buttons go, one row along the bottom. */
    int buttonRowY(Font font);

    /** Scrolls its list, when the mouse is over it. */
    boolean scroll(double mouseX, double mouseY, double delta);

    /** Returns the grabbed scroll bar if the press is on it, or null. */
    HeldBar grabBar(double mouseX, double mouseY);

    /** What the narrator reads for its link or tab at a point, or null. */
    NarrationSupplier narrationAt(double mouseX, double mouseY);

    /** The tooltip for the part under the mouse, set while drawing, or null. */
    List<Component> tip();

    /** Lines to add under the tooltip of the item under the mouse. */
    default List<Component> tipExtra() {
        return List.of();
    }
}
