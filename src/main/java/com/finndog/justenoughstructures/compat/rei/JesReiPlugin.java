package com.finndog.justenoughstructures.compat.rei;

// The 1.21.11 rename would catch REI's own class names, so it's off in this file.
//~ !identifier

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.ShownIndex;
import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.client.screen.ViewerButton;
import com.finndog.justenoughstructures.compat.foundin.ChestLootTabs;
import com.finndog.justenoughstructures.compat.foundin.FoundInRecipe;
import com.finndog.justenoughstructures.loot.LootIndex;
import dev.architectury.event.EventResult;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.REIRuntime;
import me.shedaniel.rei.api.client.gui.screen.DisplayScreen;
import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.category.CategoryRegistry;
import me.shedaniel.rei.api.client.registry.display.DisplayCategory;
import me.shedaniel.rei.api.client.registry.display.DisplayRegistry;
import me.shedaniel.rei.api.client.registry.display.DynamicDisplayGenerator;
import me.shedaniel.rei.api.client.registry.screen.ExclusionZones;
import me.shedaniel.rei.api.client.registry.screen.ScreenRegistry;
import me.shedaniel.rei.api.client.view.ViewSearchBuilder;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.entry.EntryStack;
import me.shedaniel.rei.api.common.util.EntryStacks;
import me.shedaniel.rei.impl.client.REIRuntimeImpl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Adds a "Found in structures" category to REI, so looking up how to get an item also lists the
 * structures whose loot can give it. The rows are made when REI asks for them, from the last loot
 * index received, so they appear as soon as the server sends it, without REI reloading. They're made
 * again only for an index that differs from the one they came from, as the server sends its index
 * again after each check that it's still valid. Before the first index, an item chest loot can give
 * has a waiting row, if the server has said which.
 *
 * <p>The player's chest loot setting can hide other mods' chest loot tabs, or JES's own. REI asks
 * each time it shows recipes, so a change shows without a reload.
 */
// Not final: on Forge and NeoForge, REI finds a subclass by an annotation only its Forge build has.
public class JesReiPlugin implements REIClientPlugin {
    static final CategoryIdentifier<FoundInDisplay> FOUND_IN = CategoryIdentifier.of(JustEnoughStructures.id("found_in"));

    private static volatile List<FoundInDisplay> all = List.of();
    private static volatile Map<Item, List<FoundInDisplay>> byItem = Map.of();
    // The index the rows came from, or none before the first.
    private static final ShownIndex INDEX = new ShownIndex();
    private static boolean listening;

    @Override
    public void registerCategories(CategoryRegistry registry) {
        registry.add(new FoundInReiCategory());
        registry.registerVisibilityPredicate(category -> hidden(category) ? EventResult.interruptFalse() : EventResult.pass());
        Minecraft.getInstance().execute(JesReiPlugin::listen);
    }

    /**
     * Call before opening the browser from REI's recipe screen, and run what it returns once the browser
     * has closed. The recipe screen goes back to the last screen that opened that isn't REI's own, which
     * the browser becomes, so Back would go round between the two: this gives REI back the screen it went
     * back to before. REI's API can only read that screen, so it's set through REI's runtime, the same in
     * REI 12 to 26.
     */
    public static Runnable keepWhereBackGoes() {
        Screen back = REIRuntime.getInstance().getPreviousScreen();
        return () -> REIRuntimeImpl.getInstance().setPreviousScreen(back);
    }

    /** Whether the player's chest loot setting hides this tab. */
    private static boolean hidden(DisplayCategory<?> category) {
        CategoryIdentifier<?> id = category.getCategoryIdentifier();
        return id.equals(FOUND_IN) ? !ChestLootTabs.showsOwn() : ChestLootTabs.hides(id.getNamespace() + ":" + id.getPath());
    }

    /** Keeps REI's lists off the button beside them, on container screens and on REI's recipe screens. */
    @Override
    public void registerExclusionZones(ExclusionZones zones) {
        zones.register(Screen.class, (Screen screen) -> {
            Collection<Rectangle> areas = new ArrayList<>();
            for (int[] a : ViewerButton.area(screen)) {
                areas.add(new Rectangle(a[0], a[1], a[2], a[3]));
            }
            return areas;
        });
    }

    /** Whether REI shows its overlay, which the player can hide with its key. */
    public static boolean overlayShown() {
        return REIRuntime.getInstance().isOverlayVisible();
    }

    /**
     * Where REI's own recipe screen starts on the left, which REI keeps its lists and search field clear
     * of, or -1 on any other screen.
     */
    public static int recipeScreenLeft(Screen screen) {
        if (!(screen instanceof DisplayScreen)) {
            return -1;
        }
        Rectangle bounds = ScreenRegistry.getInstance().getScreenBounds(screen);
        return bounds.isEmpty() ? -1 : bounds.x;
    }

    /** The Found in rows REI is given for a looked-up stack, or for the tab opened on its own. */
    private static final DynamicDisplayGenerator<FoundInDisplay> ROWS = new DynamicDisplayGenerator<>() {
        @Override
        public Optional<List<FoundInDisplay>> getRecipeFor(EntryStack<?> entry) {
            if (ChestLootTabs.showsOwn() && entry.getValue() instanceof ItemStack stack) {
                // The rows that give that potion or named book, as EMI and JEI match them.
                List<FoundInDisplay> found = byItem.getOrDefault(stack.getItem(), List.of()).stream().filter(d -> d.recipe().gives(stack)).toList();
                if (!found.isEmpty()) {
                    return Optional.of(found);
                }
                if (waitingFor(stack)) {
                    return Optional.of(List.of(new FoundInDisplay(FoundInRecipe.waiting(new ItemStack(stack.getItem())))));
                }
            }
            return Optional.empty();
        }

        @Override
        public Optional<List<FoundInDisplay>> generate(ViewSearchBuilder builder) {
            return ChestLootTabs.showsOwn() && builder.getCategories().contains(FOUND_IN) ? Optional.of(all) : Optional.empty();
        }
    };

    @Override
    public void registerDisplays(DisplayRegistry registry) {
        registry.registerDisplayGenerator(FOUND_IN, ROWS);
    }

    /** Client thread only: listens for every index, including one that has already arrived. */
    private static void listen() {
        if (listening) {
            return;
        }
        listening = true;
        ClientIndex.onEachIndex(JesReiPlugin::arrived);
        // On leaving a world its rows go, so the next world's early index isn't taken for a later one of the same.
        ClientRequests.onReset(JesReiPlugin::forget);
        // A build that fails sends nothing more, so REI takes the latest early index then.
        ClientIndex.onIndexStopped(() -> {
            LootIndex latest = ClientIndex.latestIndex();
            if (latest != null) {
                arrived(latest);
            }
        });
        ClientIndex.wantIndex();
        if (ClientIndex.indexReady()) {
            arrived(ClientIndex.index().join());
        }
    }

    /** Whether an item gets a waiting row: there's been no index yet, and chest loot can give it. Safe from any thread. */
    private static boolean waitingFor(ItemStack stack) {
        return all.isEmpty() && ClientIndex.latestIndex() == null
                && ClientIndex.chestItems().contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /** Whether REI shows an early loot index, so its pages say more is coming. */
    static boolean showsEarly() {
        return INDEX.showsEarly();
    }

    /** Whether REI has the structures to show. Test hook for the scripted scenarios. */
    public static boolean ready() {
        return !all.isEmpty();
    }

    /** Whether REI shows the Found in structures tab. Test hook for the scripted scenarios. */
    public static boolean foundInShown() {
        CategoryRegistry registry = CategoryRegistry.getInstance();
        return registry.tryGet(FOUND_IN).map(config -> registry.isCategoryVisible(config.getCategory())).orElse(false);
    }

    /** Where the first row's structure is on screen, or null before REI has shown one. Test hook for the scripted scenarios. */
    public static int[] firstRow() {
        return FoundInReiCategory.firstRow;
    }

    /** Whether REI shows the newest loot index the client has, finished. Test hook for the scripted scenarios. */
    public static boolean showsLatestIndex() {
        LootIndex latest = ClientIndex.latestIndex();
        return latest != null && !ClientIndex.indexFilling() && latest.equals(INDEX.shown());
    }

    /** How many Found in structures rows REI is given for a looked-up stack, from what REI asks. Test hook for the scripted scenarios. */
    public static long foundInFor(ItemStack stack) {
        return ROWS.getRecipeFor(EntryStacks.of(stack)).orElse(List.of()).stream().filter(d -> !d.recipe().isWaiting()).count();
    }

    /** Opens REI on how to get an item, at the structures it's found in. Test hook for the scripted scenarios. */
    public static void showFoundIn(ItemStack stack) {
        ViewSearchBuilder.builder().addRecipesFor(EntryStacks.of(stack)).setPreferredOpenedCategory(FOUND_IN).open();
    }

    /** Forgets the index and rows of the world left. */
    private static void forget() {
        INDEX.showing(null, false);
        INDEX.coming(null);
        all = List.of();
        byItem = Map.of();
    }

    private static void arrived(LootIndex index) {
        INDEX.arrived(index, ClientIndex.indexEarly());
        if (!INDEX.isNew(index)) {
            return;
        }
        // While the rest is built the server sends what it has so far now and then. REI has the first of
        // those and then waits for the finished one, rather than rebuilding every row each time.
        if (INDEX.waitsForFinished(ClientIndex.indexEarly(), ClientIndex.indexFailed())) {
            return;
        }
        List<FoundInDisplay> displays = FoundInRecipe.fromIndex(index, StructureNames::structure).stream().map(FoundInDisplay::new).toList();
        Map<Item, List<FoundInDisplay>> grouped = new HashMap<>();
        for (FoundInDisplay display : displays) {
            grouped.computeIfAbsent(display.recipe().item().getItem(), item -> new ArrayList<>()).add(display);
        }
        grouped.replaceAll((item, list) -> List.copyOf(list));
        byItem = grouped;
        all = displays;
        INDEX.showing(index, ClientIndex.indexEarly());
    }
}
