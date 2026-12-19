package com.finndog.justenoughstructures.compat.jei;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.ClientState;
import com.finndog.justenoughstructures.client.ShownIndex;
import com.finndog.justenoughstructures.client.screen.ViewerButton;
import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.compat.foundin.ChestLootTabs;
import com.finndog.justenoughstructures.compat.foundin.FoundInRecipe;
import com.finndog.justenoughstructures.loot.LootIndex;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.runtime.IRecipesGui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
//? if >=1.21.11 {
/*import mezz.jei.api.recipe.types.IRecipeType;
*///?} else {
import mezz.jei.api.recipe.RecipeType;
//?}

/**
 * Adds a "Found in structures" category to JEI, so looking up how to get an item also lists the
 * structures whose loot can give it. The recipes come from the loot index, which the server builds
 * after the world is joined, so they're added when it arrives rather than when JEI starts. Until
 * then each item chest loot can give has a waiting row, if the server has said which. JEI can't
 * remove a recipe once it has one, only hide it, so the rows are replaced only for an index that
 * differs from the one they came from: the server sends its index again after each check that it's
 * still valid.
 *
 * <p>The player's chest loot setting can hide other mods' chest loot tabs, or JES's own, which JEI
 * does at once, so a change shows without a reload.
 */
@JeiPlugin
public final class JesJeiPlugin implements IModPlugin {
    //? if >=1.21.11 {
    /*// From JEI 20 RecipeType is marked for removal in favour of IRecipeType, which the JEI for 1.21.1 and older doesn't have.
    static final IRecipeType<FoundInRecipe> FOUND_IN = IRecipeType.create(JustEnoughStructures.MOD_ID, "found_in", FoundInRecipe.class);
    *///?} else {
    static final RecipeType<FoundInRecipe> FOUND_IN = RecipeType.create(JustEnoughStructures.MOD_ID, "found_in", FoundInRecipe.class);
    //?}

    private static IJeiRuntime runtime;
    private static List<FoundInRecipe> shown = List.of();
    // The index what's shown came from, or none while it's waiting rows.
    private static final ShownIndex INDEX = new ShownIndex();
    private static boolean listening;
    // Other mods' tabs this plugin hid, so only those are shown again, and whether it hid its own.
    private static final Set<String> hiddenOthers = new HashSet<>();
    private static boolean hiddenOwn;

    @Override
    public ResourceLocation getPluginUid() {
        return JustEnoughStructures.id("jei");
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new FoundInCategory(registration.getJeiHelpers().getGuiHelper()));
    }

    /**
     * Keeps JEI's lists off the button beside them, on container screens and on JEI's recipe screen. JEI
     * asks global handlers on every screen, for the one open.
     */
    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGlobalGuiHandler(new IGlobalGuiHandler() {
            @Override
            public Collection<Rect2i> getGuiExtraAreas() {
                return ViewerButton.area(Minecraft.getInstance().screen).stream().map(a -> new Rect2i(a[0], a[1], a[2], a[3])).toList();
            }
        });
    }

    /** Whether JEI shows its ingredient list, which the player can hide with its key. */
    public static boolean listShown() {
        return runtime != null && runtime.getIngredientListOverlay().isListDisplayed();
    }

    /**
     * Where JEI's own recipe screen starts on the left, which JEI keeps its bookmarks and their buttons
     * left of (its catalysts included), or -1 on any other screen.
     */
    public static int recipeScreenLeft(Screen screen) {
        if (runtime == null || !(screen instanceof IRecipesGui)) {
            return -1;
        }
        //? if >=1.21 {
        /*return runtime.getScreenHelper().getGuiProperties(screen).map(p -> p.guiLeft()).orElse(-1);
        *///?} else {
        return runtime.getScreenHelper().getGuiProperties(screen).map(p -> p.getGuiLeft()).orElse(-1);
        //?}
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
        shown = List.of();
        INDEX.showing(null, false);
        hiddenOthers.clear();
        hiddenOwn = false;
        if (!listening) {
            listening = true;
            ClientIndex.onEachIndex(JesJeiPlugin::show);
            // A build that fails sends nothing more, so JEI takes the latest early index then.
            ClientIndex.onIndexStopped(() -> {
                LootIndex latest = ClientIndex.latestIndex();
                if (latest != null) {
                    show(latest);
                }
            });
            ClientIndex.onChestItems(JesJeiPlugin::showWaiting);
            ClientIndex.wantIndex();
            ChestLootTabs.onChange(JesJeiPlugin::showChosenTabs);
        }
        showChosenTabs();
        // Set to Command only, the tab is hidden and the index waits until the browser asks for it.
        if (!ClientRequests.serverSupported() || ClientState.isCommandOnly()) {
            return;
        }
        // Asks the server for the index if nobody has yet; it arrives through the listener. The
        // structure list is what saved thumbnails are checked against, so the rows can have pictures.
        ClientIndex.index();
        ClientRequests.catalog();
        if (ClientIndex.indexReady()) {
            show(ClientIndex.index().join());
        } else {
            showWaiting();
        }
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
        shown = List.of();
        INDEX.showing(null, false);
        hiddenOthers.clear();
        hiddenOwn = false;
    }

    /** Hides or shows the chest loot tabs as the player's setting says. JEI hides a whole tab at once. */
    private static void showChosenTabs() {
        if (runtime == null) {
            return;
        }
        IRecipeManager recipes = runtime.getRecipeManager();
        try {
            for (String id : ChestLootTabs.OTHER_TABS) {
                boolean hide = ChestLootTabs.hides(id);
                ResourceLocation key = ResourceLocation.tryParse(id);
                if (key == null || hide == hiddenOthers.contains(id)) {
                    continue;
                }
                // Only a tab that's there: one of a mod that isn't installed is left alone.
                recipes.getRecipeType(key).ifPresent(type -> {
                    if (hide) {
                        recipes.hideRecipeCategory(type);
                        hiddenOthers.add(id);
                    } else {
                        recipes.unhideRecipeCategory(type);
                        hiddenOthers.remove(id);
                    }
                });
            }
            boolean hideOwn = !ChestLootTabs.showsOwn();
            if (hideOwn != hiddenOwn) {
                if (hideOwn) {
                    recipes.hideRecipeCategory(FOUND_IN);
                } else {
                    recipes.unhideRecipeCategory(FOUND_IN);
                }
                hiddenOwn = hideOwn;
            }
        } catch (RuntimeException | LinkageError e) {
            JesLog.warnOnce("jei-chest-loot-tabs", "Couldn't hide or show chest loot tabs in JEI as the setting says", e);
        }
    }

    /** Whether JEI shows an early loot index, so its pages say more is coming. */
    static boolean showsEarly() {
        return INDEX.showsEarly();
    }

    /** Whether JEI shows rows from a loot index. Test hook for the scripted scenarios. */
    public static boolean ready() {
        return runtime != null && INDEX.shown() != null;
    }

    /**
     * How many structures' rows JEI has, leaving out waiting rows: those it shows, or with
     * {@code hidden} also those it hides. JEI can't remove a recipe once it has one, so rows this
     * plugin replaces stay there, hidden. 0 without JEI running. Test hook for the scripted scenarios.
     */
    public static long structureRows(boolean hidden) {
        if (runtime == null) {
            return 0;
        }
        var lookup = runtime.getRecipeManager().createRecipeLookup(FOUND_IN);
        return (hidden ? lookup.includeHidden() : lookup).get().filter(row -> !row.isWaiting()).count();
    }

    /** Whether JEI shows the Found in structures tab; false without JEI running. Test hook for the scripted scenarios. */
    public static boolean foundInShown() {
        return runtime != null && runtime.getRecipeManager().createRecipeCategoryLookup().get()
                .anyMatch(category -> category.getRecipeType().getUid().equals(FOUND_IN.getUid()));
    }

    /**
     * Shows an index's rows, unless they're the ones shown: JEI would keep the old ones, hidden, beside
     * them. While the rest is built the server sends what it has so far now and then; JEI has the first
     * of those and then waits for the finished one, as each set of rows it replaces stays hidden in it.
     */
    private static void show(LootIndex index) {
        INDEX.arrived(index, ClientIndex.indexEarly());
        if (INDEX.waitsForFinished(ClientIndex.indexEarly(), ClientIndex.indexFailed())) {
            return;
        }
        if (runtime != null && INDEX.isNew(index)) {
            replace(FoundInRecipe.fromIndex(index, StructureNames::structure));
            INDEX.showing(index, ClientIndex.indexEarly());
        }
    }

    /** Waiting rows for the items chest loot can give, while there's no index. They go when it comes. */
    private static void showWaiting() {
        if (runtime != null && INDEX.shown() == null && ClientIndex.latestIndex() == null) {
            replace(FoundInRecipe.waitingFor(ClientIndex.chestItems()));
        }
    }

    private static void replace(List<FoundInRecipe> rows) {
        IRecipeManager recipes = runtime.getRecipeManager();
        if (!shown.isEmpty()) {
            recipes.hideRecipes(FOUND_IN, shown);
        }
        shown = rows;
        recipes.addRecipes(FOUND_IN, shown);
    }

    /** Whether JEI shows the newest loot index the client has, finished. Test hook for the scripted scenarios. */
    public static boolean showsLatestIndex() {
        LootIndex latest = ClientIndex.latestIndex();
        return latest != null && !ClientIndex.indexFilling() && latest.equals(INDEX.shown());
    }

    /** How many Found in structures rows JEI finds for a looked-up stack, by its own matching; -1 without JEI running. Test hook for the scripted scenarios. */
    public static long foundInFor(ItemStack stack) {
        if (runtime == null) {
            return -1;
        }
        var focus = runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, stack);
        return runtime.getRecipeManager().createRecipeLookup(FOUND_IN).limitFocus(List.of(focus)).get().filter(row -> !row.isWaiting()).count();
    }

    /** Opens JEI on every way to get an item; false without JEI running. Test hook for the scripted scenarios. */
    public static boolean showRecipesFor(ItemStack stack) {
        if (runtime == null) {
            return false;
        }
        runtime.getRecipesGui().show(runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, stack));
        return true;
    }

    /** Opens JEI on just the structures an item is found in; false without JEI running. Test hook for the scripted scenarios. */
    public static boolean showFoundIn(ItemStack stack) {
        if (runtime == null) {
            return false;
        }
        List<FoundInRecipe> matching = shown.stream().filter(r -> r.gives(stack)).toList();
        runtime.getRecipesGui().showRecipes(runtime.getRecipeManager().getRecipeCategory(FOUND_IN), matching,
                List.of(runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, stack)));
        return true;
    }
}
