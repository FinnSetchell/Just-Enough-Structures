package com.finndog.justenoughstructures.client.screen;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * One thing of a row in a review screen, as the tour goes through the row: drawn like the browser's
 * block popup, with the two sides in the first and third slots and what each is beside them, why
 * one side can't be had, if so, and along the bottom the room the screen fills with its buttons.
 */
final class ReviewPopup extends SidePopup {
    private static final int TEXT_X = 62;
    private final ReviewScreen.Side before;
    private final ReviewScreen.Side after;
    private final String between;
    private final Component first;
    private final Component second;
    private final Component reason;

    ReviewPopup(Component title, int index, int count, ReviewScreen.Side before, ReviewScreen.Side after, String between, Component first,
                Component second, Component reason) {
        super(title, index, count);
        this.before = before;
        this.after = after;
        this.between = between;
        this.first = first;
        this.second = second;
        this.reason = reason;
    }

    private int infoHeight(Font font) {
        return 5 + (reason == null ? 0 : Gui.fineLine(font) + 2) + 20 + 6;
    }

    @Override
    int height(Font font) {
        return 17 + 18 + 7 + infoHeight(font);
    }

    @Override
    public ItemStack render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        hoveredTip = null;
        // The chest's frame, as the browser's block popup: its title bar, a row of slots, then its bottom edge.
        Gui.blit(g, TEXTURE, x, y, 0, 0, WIDTH, 17);
        Gui.blit(g, TEXTURE, x, y + 17, 0, 17, WIDTH, 18);
        Gui.blit(g, TEXTURE, x, y + 35, 0, 215, WIDTH, 7);
        renderTitle(g, font);
        int sy = y + 18;
        side(g, before, x + 8, sy, mouseX, mouseY);
        // What joins the two, where the second slot is, then the third slot, then the words over the rest.
        Gui.tone(g, x + 25, sy - 1, x + 43, sy + 17, Gui.Tone.PANEL);
        g.drawString(font, between, x + 34 - font.width(between) / 2, sy + 4, Gui.label(), false);
        side(g, after, x + 44, sy, mouseX, mouseY);
        Gui.tone(g, x + TEXT_X - 1, sy - 1, x + WIDTH - 7, sy + 17, Gui.Tone.PANEL);
        Gui.drawClipped(g, font, first.getString(), x + TEXT_X, sy, WIDTH - 7 - TEXT_X, Gui.label(), false);
        Gui.drawClipped(g, font, second.getString(), x + TEXT_X, sy + 9, WIDTH - 7 - TEXT_X, Gui.labelSoft(), false);

        int infoTop = y + 17 + 18 + 7;
        Gui.panel(g, x, infoTop, WIDTH, infoHeight(font));
        if (reason != null) {
            Gui.fineClipped(g, font, reason.getString(), x + 7, infoTop + 5, WIDTH - 14, Gui.ink(0xFF8A4A00, 0xFFFFB060));
        }
        return ItemStack.EMPTY;
    }

    /** One side in its slot; under the mouse it's lit as a slot is, and its own tooltip shows. */
    private void side(GuiGraphics g, ReviewScreen.Side side, int sx, int sy, int mouseX, int mouseY) {
        side.draw(g, sx, sy);
        if (mouseX >= sx - 1 && mouseX < sx + 17 && mouseY >= sy - 1 && mouseY < sy + 17) {
            g.fill(sx, sy, sx + 16, sy + 16, 0x80FFFFFF);
            hoveredTip = List.copyOf(side.tip());
        }
    }
}
