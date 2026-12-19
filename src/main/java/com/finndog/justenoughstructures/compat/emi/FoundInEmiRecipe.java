package com.finndog.justenoughstructures.compat.emi;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.EmiHold;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.compat.foundin.EarlyMark;
import com.finndog.justenoughstructures.compat.foundin.FoundInRecipe;
import com.finndog.justenoughstructures.compat.foundin.FoundInRow;
import com.mojang.blaze3d.platform.InputConstants;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.api.widget.Widget;
import dev.emi.emi.api.widget.WidgetHolder;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** EMI's side of a {@link FoundInRow}. */
final class FoundInEmiRecipe implements EmiRecipe {
    private final FoundInRecipe recipe;
    /** What the row gives: each potion or named book its structure gives of the item, or the item alone. */
    private final List<EmiStack> outputs;
    private final ResourceLocation id;

    FoundInEmiRecipe(FoundInRecipe recipe) {
        this.recipe = recipe;
        this.outputs = emiStacks(recipe.stacks(FoundIn.registries()));
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(recipe.item().getItem());
        // EMI's convention for recipes that aren't in the game's recipe list: a path starting with a slash.
        String structure = recipe.isWaiting() ? "/waiting" : "/found_in/" + recipe.structure().getNamespace() + "/" + recipe.structure().getPath();
        this.id = JustEnoughStructures.id(structure + "/" + itemId.getNamespace() + "/" + itemId.getPath());
    }

    /** A table row, whose output is the stack another mod's page shows for the table, so that page's link lists it. */
    FoundInEmiRecipe(FoundInRecipe recipe, EmiStack table) {
        this.recipe = recipe;
        this.outputs = List.of(table);
        ResourceLocation tableId = recipe.tables().iterator().next();
        this.id = JustEnoughStructures.id("/found_in_table/" + recipe.structure().getNamespace() + "/" + recipe.structure().getPath()
                + "/" + tableId.getNamespace() + "/" + tableId.getPath());
    }

    /**
     * EMI's stacks for rows that share a list of stacks ({@link FoundInRecipe#stacks}), made once. A
     * list goes when {@link FoundInRecipe} lets go of it, once there are new rows for another world.
     */
    private static final Map<List<ItemStack>, List<EmiStack>> EMI_STACKS = Collections.synchronizedMap(new WeakHashMap<>());

    private static List<EmiStack> emiStacks(List<ItemStack> stacks) {
        return stacks.size() == 1 ? List.of(EmiStack.of(stacks.get(0))) : EMI_STACKS.computeIfAbsent(stacks, s -> s.stream().map(EmiStack::of).toList());
    }

    /** The row's structure, or null for a waiting row. */
    ResourceLocation structure() {
        return recipe.structure();
    }

    @Override
    public EmiRecipeCategory getCategory() {
        return JesEmiPlugin.FOUND_IN;
    }

    @Override
    public ResourceLocation getId() {
        return id;
    }

    @Override
    public List<EmiIngredient> getInputs() {
        return List.of();
    }

    @Override
    public List<EmiStack> getOutputs() {
        return outputs;
    }

    @Override
    public int getDisplayWidth() {
        return FoundInRow.WIDTH;
    }

    @Override
    public int getDisplayHeight() {
        return FoundInRow.HEIGHT;
    }

    @Override
    public boolean supportsRecipeTree() {
        return false;
    }

    @Override
    public void addWidgets(WidgetHolder widgets) {
        widgets.add(new Row(recipe));
        // A table row's stack draws nothing, so it gets no slot.
        if (!recipe.isTable()) {
            // Several stacks make a list, which EMI shows each in turn.
            widgets.addSlot(EmiIngredient.of(outputs), FoundInRow.ITEM_X - 1, FoundInRow.ITEM_Y - 1).recipeContext(this);
        }
    }

    /** Where the first row's structure is drawn on screen, or null before EMI shows one. Test hook for the scripted scenarios. */
    static volatile int[] firstRow;

    /** The structure's part of the row, which EMI hands mouse positions from the recipe's corner. */
    private static final class Row extends Widget {
        // How far EMI's frame around a recipe reaches past it.
        private static final int FRAME = 4;
        private final FoundInRecipe recipe;

        Row(FoundInRecipe recipe) {
            this.recipe = recipe;
        }

        @Override
        public Bounds getBounds() {
            return new Bounds(0, 0, FoundInRow.STRUCTURE_WIDTH, FoundInRow.HEIGHT);
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            // EMI draws the recipe moved into place, so where it is on screen comes from the pose.
            org.joml.Vector4f corner = g.pose().last().pose().transform(new org.joml.Vector4f(0, 0, 0, 1));
            if (!recipe.isWaiting() && (firstRow == null || corner.y() < firstRow[1] - FoundInRow.HEIGHT / 2)) {
                firstRow = new int[]{(int) corner.x() + 30, (int) corner.y() + FoundInRow.HEIGHT / 2};
            }
            FoundInRow.draw(g, recipe, mouseX, mouseY, false);
            // Only EMI's reloads can be held, so only here can the finished index wait while the early one shows.
            EarlyMark.underRow(g, JesEmiPlugin.showsEarly(), EmiHold.behind() && !ClientIndex.indexFilling(), mouseX, mouseY, FRAME, false);
        }

        @Override
        public List<ClientTooltipComponent> getTooltip(int mouseX, int mouseY) {
            return FoundInRow.tooltip(recipe).stream().map(line -> ClientTooltipComponent.create(line.getVisualOrderText())).toList();
        }

        @Override
        public boolean mouseClicked(int mouseX, int mouseY, int button) {
            return button == InputConstants.MOUSE_BUTTON_LEFT && FoundInRow.open(recipe);
        }
    }
}
