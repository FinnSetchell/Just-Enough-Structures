package com.finndog.justenoughstructures.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.world.item.ItemStack;

/**
 * The list under the small button beside Pack tools: the tabs that can show the browser's structure,
 * each a button with the tab's icon and name. The browser adds them as widgets, so they get the
 * keyboard and the narrator, and has this draw them on top.
 */
final class ToolsMenu {
    private static final int ROW = 18;

    final List<Button> entries = new ArrayList<>();

    /** Lines its right edge up with {@code right}, and is as wide as the longest name where there's room. */
    ToolsMenu(Font font, List<PackToolsScreen.Section> sections, int right, int top, Consumer<PackToolsScreen.Section> pick) {
        int widest = 0;
        for (PackToolsScreen.Section section : sections) {
            widest = Math.max(widest, font.width(section.label()));
        }
        int w = Math.min(Entry.TEXT + widest + 6, right - 4);
        for (PackToolsScreen.Section section : sections) {
            entries.add(new Entry(right - w, top + entries.size() * ROW, w, section, b -> pick.accept(section)));
        }
    }

    void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        entries.forEach(entry -> Gui.render(g, entry, mouseX, mouseY, partialTick));
    }

    /** Presses the tab under the mouse. False if the click is outside the list. */
    boolean click(double mouseX, double mouseY, int button) {
        for (Button entry : entries) {
            if (entry.isMouseOver(mouseX, mouseY)) {
                if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                    Gui.click(entry, mouseX, mouseY, button);
                }
                return true;
            }
        }
        return false;
    }

    /** The tab {@code step} on from the one with the keyboard, going round at the ends, or from outside the list its first or last. */
    Button next(GuiEventListener focused, int step) {
        int at = entries.indexOf(focused);
        return entries.get(at < 0 ? step > 0 ? 0 : entries.size() - 1 : Math.floorMod(at + step, entries.size()));
    }

    private static final class Entry extends JesButton {
        /** Where the name starts, after the icon. */
        static final int TEXT = 19;
        private final ItemStack icon;

        Entry(int x, int y, int width, PackToolsScreen.Section section, OnPress onPress) {
            super(x, y, width, ROW, section.label(), onPress);
            this.icon = section.icon();
        }

        @Override
        public void renderString(GuiGraphics g, Font font, int colour) {
            Gui.smallItem(g, icon, getX() + 4, getY() + 3);
            Gui.drawClipped(g, font, getMessage().getString(), getX() + TEXT, getY() + 5, getWidth() - TEXT - 4, colour, true);
        }
    }
}
