package com.finndog.justenoughstructures.compat.rei;

// The 1.21.11 and 26.1 renames would catch REI's own class names, so they're off in this file.
//~ !identifier
//~ !graphics

import com.finndog.justenoughstructures.client.screen.Gui;
import com.finndog.justenoughstructures.compat.foundin.EarlyMark;
import com.finndog.justenoughstructures.compat.foundin.FoundInRecipe;
import com.finndog.justenoughstructures.compat.foundin.FoundInRow;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import me.shedaniel.math.Point;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.REIRuntime;
import me.shedaniel.rei.api.client.gui.Renderer;
import me.shedaniel.rei.api.client.gui.widgets.Tooltip;
import me.shedaniel.rei.api.client.gui.widgets.Widget;
import me.shedaniel.rei.api.client.gui.widgets.WidgetWithBounds;
import me.shedaniel.rei.api.client.gui.widgets.Widgets;
import me.shedaniel.rei.api.client.registry.display.DisplayCategory;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.util.EntryStacks;
import me.shedaniel.rei.impl.client.REIRuntimeImpl;
//? if <26.1 {
import net.minecraft.client.gui.GuiGraphics;
//?}
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
//? if >=1.21.11 {
/*import net.minecraft.client.input.MouseButtonEvent;
*///?}

/** REI's side of a {@link FoundInRow}. */
final class FoundInReiCategory implements DisplayCategory<FoundInDisplay> {
    private static final int PAD = 4;

    @Override
    public CategoryIdentifier<? extends FoundInDisplay> getCategoryIdentifier() {
        return JesReiPlugin.FOUND_IN;
    }

    @Override
    public Component getTitle() {
        return FoundInRow.title();
    }

    @Override
    public Renderer getIcon() {
        return EntryStacks.of(FoundInRow.MAP);
    }

    @Override
    public int getDisplayWidth(FoundInDisplay display) {
        return FoundInRow.WIDTH + PAD * 2;
    }

    @Override
    public int getDisplayHeight() {
        return FoundInRow.HEIGHT + PAD * 2;
    }

    @Override
    public List<Widget> setupDisplay(FoundInDisplay display, Rectangle bounds) {
        int x = bounds.x + PAD;
        int y = bounds.y + PAD;
        return List.of(
                Widgets.createRecipeBase(bounds),
                new Row(display.recipe(), x, y),
                Widgets.createSlot(new Point(x + FoundInRow.ITEM_X, y + FoundInRow.ITEM_Y)).entries(display.getOutputEntries().get(0)).markOutput());
    }

    /** Where the first row's structure is drawn on screen, or null before REI shows one. Test hook for the scripted scenarios. */
    static volatile int[] firstRow;

    /** The structure's part of the row. REI hands it screen positions, so they're made relative to the row. */
    private static final class Row extends WidgetWithBounds {
        private final FoundInRecipe recipe;
        private final Rectangle bounds;

        Row(FoundInRecipe recipe, int x, int y) {
            this.recipe = recipe;
            this.bounds = new Rectangle(x, y, FoundInRow.STRUCTURE_WIDTH, FoundInRow.HEIGHT);
        }

        @Override
        public Rectangle getBounds() {
            return bounds;
        }

        // REI 26 draws its widgets with its own graphics, a subclass of the game's, and its two
        // default render methods call each other until a widget overrides one of them.
        //? if >=26.1 {
        /*@Override
        public void render(me.shedaniel.rei.api.client.gui.compat.GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        *///?} else {
        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        //?}
            if (!recipe.isWaiting() && (firstRow == null || bounds.y < firstRow[1])) {
                firstRow = new int[]{bounds.x + 30, bounds.y + bounds.height / 2};
            }
            Gui.push(g);
            Gui.translate(g, bounds.x, bounds.y);
            boolean dark = REIRuntime.getInstance().isDarkThemeEnabled();
            FoundInRow.draw(g, recipe, mouseX - bounds.x, mouseY - bounds.y, dark);
            EarlyMark.underRow(g, JesReiPlugin.showsEarly(), false, mouseX - bounds.x, mouseY - bounds.y, PAD, dark);
            Gui.pop(g);
            if (containsMouse(mouseX, mouseY)) {
                Tooltip.create(new Point(mouseX, mouseY), FoundInRow.tooltip(recipe)).queue();
            }
        }

        //? if >=1.21.11 {
        /*@Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            double mouseX = event.x();
            double mouseY = event.y();
            int button = event.button();
        *///?} else {
        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
        //?}
            return button == InputConstants.MOUSE_BUTTON_LEFT && containsMouse(mouseX, mouseY) && open(recipe);
        }

        /**
         * Opens the row's structure in the browser. REI's recipe screen goes back to the last screen
         * that opened that isn't REI's own, which the browser becomes, so Back would go round between
         * the two; closing the browser gives REI back the screen it went back to before. REI's API can
         * only read that screen, so it's set through REI's runtime, the same in REI 12 to 26.
         */
        private static boolean open(FoundInRecipe recipe) {
            Screen back = REIRuntime.getInstance().getPreviousScreen();
            return FoundInRow.open(recipe, () -> REIRuntimeImpl.getInstance().setPreviousScreen(back));
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of();
        }
    }
}
