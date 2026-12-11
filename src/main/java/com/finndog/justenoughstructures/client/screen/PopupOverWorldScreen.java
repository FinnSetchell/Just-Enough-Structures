package com.finndog.justenoughstructures.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * A popup on its own over the world, as the browser shows one: what's right-clicked in an edit plot.
 * A click outside it closes it.
 */
abstract class PopupOverWorldScreen<P extends PopupBox> extends BackdropScreen {
    protected final P popup;
    private HeldBar heldBar;

    protected PopupOverWorldScreen(Component title, P popup) {
        super(title);
        this.popup = popup;
    }

    /** Moves the buttons to the popup's bottom row. */
    abstract void layoutButtons();

    /** Does what the popup's link or tab under the mouse does. Returns whether there was one. */
    abstract boolean act(double mouseX, double mouseY);

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        backdrop(g);
        ItemStack hovered = popup.render(g, font, mouseX, mouseY);
        layoutButtons();
        super.render(g, mouseX, mouseY, partialTick);
        if (!hovered.isEmpty()) {
            List<Component> lines = new ArrayList<>(getTooltipFromItem(minecraft, hovered));
            lines.addAll(popup.tipExtra());
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        } else if (popup.tip() != null) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            popup.tip().forEach(line -> lines.addAll(font.split(line, 220)));
            g.renderTooltip(font, lines, mouseX, mouseY);
        } else {
            clippedTooltip(g, mouseX, mouseY);
        }
    }

    @Override
    NarrationSupplier narrationAt(double mouseX, double mouseY) {
        return popup.narrationAt(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        heldBar = button == InputConstants.MOUSE_BUTTON_LEFT ? popup.grabBar(mouseX, mouseY) : null;
        if (heldBar != null) {
            return true;
        }
        if (act(mouseX, mouseY)) {
            return true;
        }
        if (!popup.contains(mouseX, mouseY, font)) {
            onClose();
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (heldBar != null) {
            heldBar.dragTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (heldBar != null) {
            heldBar.letGo();
            heldBar = null;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return popup.scroll(mouseX, mouseY, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
