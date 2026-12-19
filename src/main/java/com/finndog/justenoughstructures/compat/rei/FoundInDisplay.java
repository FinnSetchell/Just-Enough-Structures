package com.finndog.justenoughstructures.compat.rei;

// The 1.21.11 rename would catch REI's own class names, so it's off in this file.
//~ !identifier

import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.compat.foundin.FoundInRecipe;
import java.util.List;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.display.Display;
import me.shedaniel.rei.api.common.entry.EntryIngredient;
import me.shedaniel.rei.api.common.util.EntryIngredients;
//? if >=1.21.11 {
/*import java.util.Optional;
import me.shedaniel.rei.api.common.display.DisplaySerializer;
import net.minecraft.resources.Identifier;
*///?}

/** One structure an item can be found in, as REI keeps it. */
final class FoundInDisplay implements Display {
    private final FoundInRecipe recipe;
    private final List<EntryIngredient> outputs;

    FoundInDisplay(FoundInRecipe recipe) {
        this.recipe = recipe;
        // Each potion or named book the structure gives of the item, which REI shows each in turn.
        this.outputs = List.of(EntryIngredients.ofItemStacks(recipe.stacks(FoundIn.registries())));
    }

    FoundInRecipe recipe() {
        return recipe;
    }

    @Override
    public List<EntryIngredient> getInputEntries() {
        return List.of();
    }

    @Override
    public List<EntryIngredient> getOutputEntries() {
        return outputs;
    }

    @Override
    public CategoryIdentifier<?> getCategoryIdentifier() {
        return JesReiPlugin.FOUND_IN;
    }

    //? if >=1.21.11 {
    /*// REI saves the displays it has shown, to restore them later. These are rebuilt from the loot
    // index each time, so there's nothing to save, which REI expresses as no serializer.
    @Override
    public Optional<Identifier> getDisplayLocation() {
        return Optional.empty();
    }

    @Override
    public DisplaySerializer<? extends Display> getSerializer() {
        return null;
    }
    *///?}
}
