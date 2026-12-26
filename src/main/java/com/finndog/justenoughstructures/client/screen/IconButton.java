package com.finndog.justenoughstructures.client.screen;

import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * A small square button showing an item, with its label as a tooltip. A toggle that's on is drawn
 * pressed in, the way JEI shows its own toggles.
 */
final class IconButton extends JesButton {
    private interface Icon {
        void draw(GuiGraphics g, int x, int y, boolean active);
    }

    private final Icon icon;
    private final Supplier<Boolean> on;

    IconButton(int x, int y, Supplier<ItemStack> icon, Supplier<Boolean> on, Component label, OnPress onPress) {
        this(x, y, (g, ix, iy, active) -> g.renderItem(icon.get(), ix, iy), on, label, onPress);
    }

    /** One of the browser's own 16x16 icons, white with its shadow, or grey like a label while the button can't be used. */
    IconButton(int x, int y, ResourceLocation icon, Component label, OnPress onPress) {
        this(x, y, icon, null, label, onPress);
    }

    /** The same as a toggle, drawn pressed in while {@code on} says so. */
    IconButton(int x, int y, ResourceLocation icon, Supplier<Boolean> on, Component label, OnPress onPress) {
        this(x, y, (g, ix, iy, active) -> Gui.icon(g, icon, ix, iy, Icons.LARGE, Icons.LARGE, active ? 0xFFFFFFFF : 0xFFA0A0A0, true), on, label, onPress);
    }

    /** A plain 16x16 texture as it is, for items that would animate, like a recovery compass with nowhere to point. */
    static IconButton itemTexture(int x, int y, ResourceLocation texture, Component label, OnPress onPress) {
        return new IconButton(x, y, (g, ix, iy, active) -> Gui.blit(g, texture, ix, iy, 0, 0, 16, 16, 16, 16), null, label, onPress);
    }

    private IconButton(int x, int y, Icon icon, Supplier<Boolean> on, Component label, OnPress onPress) {
        super(x, y, 20, 20, Component.empty(), onPress);
        this.icon = icon;
        this.on = on;
        setTooltip(Tooltip.create(label));
    }

    void setLabel(Component label) {
        setTooltip(Tooltip.create(label));
    }

    @Override
    // On 1.21.11 a vanilla button draws through renderButton (see JesButton).
    //? if >=1.21.11 && <26.1 {
    /*protected void renderButton(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    *///?} else {
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    //?}
        if (on != null && on.get()) {
            Gui.pressedButton(g, getX(), getY(), width, height, isHoveredOrFocused());
            Gui.push(g);
            Gui.translate(g, 0.5f, 0.5f);
            icon.draw(g, getX() + 2, getY() + 2, active);
            Gui.pop(g);
            return;
        }
        //? if >=1.21.11 && <26.1 {
        /*super.renderButton(g, mouseX, mouseY, partialTick);
        *///?} else {
        super.renderWidget(g, mouseX, mouseY, partialTick);
        //?}
        icon.draw(g, getX() + 2, getY() + 2, active);
    }
}
