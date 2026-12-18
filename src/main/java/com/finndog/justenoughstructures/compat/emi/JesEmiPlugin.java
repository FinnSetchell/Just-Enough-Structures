package com.finndog.justenoughstructures.compat.emi;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.EmiHold;
import com.finndog.justenoughstructures.client.ShownIndex;
import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.client.screen.ViewerButton;
import com.finndog.justenoughstructures.compat.foundin.ChestLootPages;
import com.finndog.justenoughstructures.compat.foundin.ChestLootTabs;
import com.finndog.justenoughstructures.compat.foundin.FoundInRecipe;
import com.finndog.justenoughstructures.compat.foundin.FoundInRow;
import com.finndog.justenoughstructures.loot.LootIndex;
import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.runtime.EmiReloadManager;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Adds a "Found in structures" category to EMI, so looking up how to get an item also lists the
 * structures whose loot can give it. The recipes come from the loot index, which the server sends
 * after the world is joined. EMI only reads recipes while it loads, which starts as the world is
 * joined, so its load waits briefly for an index on its way. An index that arrives later, or
 * changes, makes EMI reload: an early one too, which holds most of the loot long before the build
 * is done, and then the finished one, if it holds more. A load without an index has a waiting row
 * for each item chest loot can give, if the server has said which, so the page is there with the
 * server's progress until the index comes.
 *
 * <p>With EMI Loot, each loot table also gets a row for each structure that uses it, made for the
 * stack EMI Loot's chest loot page stands for, so clicking the table's name there lists them.
 *
 * <p>The player's chest loot setting can hide other mods' chest loot tabs, or leave out JES's rows,
 * in which case EMI isn't reloaded for an index either. Changing it reloads EMI.
 *
 * <p>While {@link EmiHold} is on, neither makes EMI reload: the tab says it's held, and EMI takes the
 * newest loot when it reloads by itself, or once the hold is switched off.
 */
// The annotation is how EMI finds it on Forge and NeoForge; Fabric uses the entrypoint in fabric.mod.json.
@EmiEntrypoint
public final class JesEmiPlugin implements EmiPlugin {
    static final EmiRecipeCategory FOUND_IN = new EmiRecipeCategory(JustEnoughStructures.id("found_in"), EmiStack.of(FoundInRow.MAP)) {
        @Override
        public Component getName() {
            // Asked each time the tab is drawn, so it says so as soon as a reload is held.
            return EmiHold.behind() ? Component.translatable("viewer.justenoughstructures.found_in.held", FoundInRow.title()) : FoundInRow.title();
        }
    };

    /**
     * How long EMI's load waits for an index that's on its way, and for the first one once the server
     * has said it's making it. Reading every pool's pieces takes 20 seconds or more in a big modpack,
     * 37 with the dev runs' 714 structures, and reloading EMI there takes longer still, so waiting
     * beats loading twice, even past the 10 seconds after which EMI says on screen that loading is
     * taking a while. The longer wait only follows the server's word, so one that never answers is
     * waited for 30 seconds at most.
     */
    private static final long INDEX_WAIT_MS = 30_000;
    private static final long FIRST_INDEX_WAIT_MS = 180_000;

    // The index EMI last loaded with, and the one it was last asked to reload for, until that load
    // starts. Asking again before then would make EMI restart the load.
    private static final ShownIndex INDEX = new ShownIndex();
    // Whether EMI is loading now, which it does on a separate thread.
    private static volatile boolean loading;
    private static boolean listening;
    private static volatile int loads;
    private static volatile int waitingRows;
    private static volatile int tableRows;
    private static boolean settingWatched;
    // Whether the player has been told, in this world, that EMI reloads are held.
    private static boolean toldHeld;

    @Override
    public void register(EmiRegistry registry) {
        loads++;
        loading = true;
        INDEX.coming(null);
        // This load reads the newest index and setting, so nothing held is left behind.
        EmiHold.loading();
        // Keeps EMI's lists off the button beside its own two, or above them where their row has no room.
        registry.addGenericExclusionArea((screen, add) -> {
            for (int[] a : ViewerButton.area(screen)) {
                add.accept(new Bounds(a[0], a[1], a[2], a[3]));
            }
        });
        try {
            registry.addCategory(FOUND_IN);
            // EMI drops these once every plugin has added its recipes, so other mods' tabs go
            // whichever order the plugins load in. A tab left with no recipes isn't shown.
            if (ChestLootTabs.hidesOthers()) {
                registry.removeRecipes(JesEmiPlugin::otherChestLoot);
            }
            if (!ChestLootTabs.showsOwn()) {
                INDEX.showing(null, false);
                waitingRows = 0;
                tableRows = 0;
                return;
            }
            LootIndex index = ClientIndex.awaitIndex(INDEX_WAIT_MS, FIRST_INDEX_WAIT_MS);
            // Read after the index, so it's this index's or a later one's.
            INDEX.showing(index, ClientIndex.indexEarly());
            // Waiting rows only come with a load: reloading EMI for them would take longer than many
            // indexes take to arrive.
            List<FoundInRecipe> recipes = index != null ? FoundInRecipe.fromIndex(index, StructureNames::structure)
                    : FoundInRecipe.waitingFor(ClientIndex.chestItems());
            waitingRows = index != null ? 0 : recipes.size();
            for (FoundInRecipe recipe : recipes) {
                registry.addRecipe(new FoundInEmiRecipe(recipe));
            }
            tableRows = addTableRows(registry, index);
        } finally {
            loading = false;
            // After the load ends, so an index that arrived during it is checked once, afterwards.
            Minecraft.getInstance().execute(JesEmiPlugin::listen);
        }
    }

    /** Adds the rows for EMI Loot's chest loot pages, if it's installed, and says how many. */
    private static int addTableRows(EmiRegistry registry, LootIndex index) {
        int added = 0;
        try {
            for (ChestLootPages.Page page : ChestLootPages.pages(index, StructureNames::structure)) {
                if (page.stack() instanceof EmiStack stack) {
                    for (FoundInRecipe row : page.rows()) {
                        registry.addRecipe(new FoundInEmiRecipe(row, stack));
                        added++;
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            JesLog.warnOnce("emi-loot-pages", "Couldn't add the structures to EMI Loot's chest loot pages", e);
        }
        return added;
    }

    /** Whether a recipe is in another mod's chest loot tab. */
    private static boolean otherChestLoot(EmiRecipe recipe) {
        try {
            EmiRecipeCategory category = recipe.getCategory();
            return category != null && category.getId() != null && ChestLootTabs.hides(category.getId().toString());
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Runs on the client thread after each load: subscribes to every later index, and catches up with one that arrived since. */
    private static void listen() {
        if (!settingWatched) {
            settingWatched = true;
            ChestLootTabs.onChange(JesEmiPlugin::settingChanged);
        }
        if (!listening) {
            listening = true;
            EmiHold.onRelease(JesEmiPlugin::released);
            ClientRequests.onReset(() -> toldHeld = false);
            ClientIndex.onEachIndex(JesEmiPlugin::arrived);
            // A server whose build fails sends nothing after an early index, so EMI loads that one now.
            ClientIndex.onIndexStopped(JesEmiPlugin::listen);
            ClientIndex.wantIndex();
        }
        LootIndex latest = ClientIndex.latestIndex();
        if (latest != null) {
            arrived(latest);
        }
        tellHeld();
    }

    /** Once in each world, after EMI first loads there: says EMI reloads are held, so older loot in EMI isn't a surprise. */
    private static void tellHeld() {
        Minecraft minecraft = Minecraft.getInstance();
        if (toldHeld || !EmiHold.held() || minecraft.player == null) {
            return;
        }
        toldHeld = true;
        minecraft.player.displayClientMessage(Component.translatable("chat.justenoughstructures.emi_held"), false);
    }

    /** The hold is switched off: EMI reloads once if it was kept from it, for the newest loot and setting. Client thread. */
    private static void released() {
        if (Minecraft.getInstance().level == null || loads == 0) {
            return;
        }
        LootIndex latest = ChestLootTabs.showsOwn() ? ClientIndex.latestIndex() : null;
        INDEX.coming(latest);
        JesLog.debug("EMI is loaded again, as its reloads are no longer held");
        try {
            EmiReloadManager.reload();
        } catch (LinkageError | RuntimeException e) {
            JesLog.warnOnce("emi-reload-released", "Couldn't reload EMI once its reloads were no longer held; it takes the newest loot when the world is joined again", e);
        }
    }

    /** EMI only reads recipes while it loads, so it loads again. Out of a world, the next join loads it anyway. */
    private static void settingChanged() {
        if (Minecraft.getInstance().level == null || loads == 0) {
            return;
        }
        if (EmiHold.held()) {
            EmiHold.heldOne();
            return;
        }
        JesLog.debug("EMI is loaded again, for the chest loot setting");
        try {
            EmiReloadManager.reload();
        } catch (LinkageError | RuntimeException e) {
            JesLog.warnOnce("emi-reload-setting", "Couldn't reload EMI for the chest loot setting; it applies when the world is joined again", e);
        }
    }

    private static void arrived(LootIndex index) {
        INDEX.arrived(index, ClientIndex.indexEarly());
        // With JES's rows left out, an index changes nothing.
        if (!ChestLootTabs.showsOwn()) {
            return;
        }
        // An index that arrives while EMI loads is left for the check after the load. The server resends
        // its index each time it has checked it, and one equal to what EMI has, or is about to load,
        // isn't worth a reload. An early one is: it's most of the loot, and the finished one can be
        // minutes away. The finished one then reloads EMI only if it holds something the early one didn't.
        if (loading || !INDEX.isNew(index)) {
            return;
        }
        // While the rest is built the server sends what it has so far now and then. EMI has the first
        // of those, or is about to load with it, and then waits for the finished one. Not once the build
        // has failed: then the latest one is all there is.
        if (INDEX.waitsForFinished(ClientIndex.indexEarly(), ClientIndex.indexFailed())) {
            return;
        }
        if (EmiHold.held()) {
            JesLog.debug("A loot index with {} structures is held from EMI", index.tablesByStructure().size());
            EmiHold.heldOne();
            return;
        }
        reload(index);
    }

    /** Whether EMI shows an early loot index, so its pages say more is coming. */
    static boolean showsEarly() {
        return INDEX.showsEarly();
    }

    /** The loot index EMI last loaded with, or null. Test hook for the scripted scenarios. */
    public static LootIndex shown() {
        return INDEX.shown();
    }

    /** Whether EMI has loaded with the structures in it. Test hook for the scripted scenarios. */
    public static boolean ready() {
        return INDEX.shown() != null && EmiReloadManager.isLoaded();
    }

    /** How many waiting rows EMI last loaded with. Test hook for the scripted scenarios. */
    public static int waitingRows() {
        return waitingRows;
    }

    /** How many rows for EMI Loot's chest loot pages EMI last loaded with. Test hook for the scripted scenarios. */
    public static int tableRows() {
        return tableRows;
    }

    /** How many times EMI has loaded since the game started. Test hook for the scripted scenarios. */
    public static int loads() {
        return loads;
    }

    /** Where the first row's structure is on screen, or null before EMI has shown one. Test hook for the scripted scenarios. */
    public static int[] firstRow() {
        return FoundInEmiRecipe.firstRow;
    }

    /** Forgets where the first row was, so the next page shown sets it again. Test hook for the scripted scenarios. */
    public static void forgetFirstRow() {
        FoundInEmiRecipe.firstRow = null;
    }

    /** The structures of the Found in structures rows among these recipes, in order. Test hook for the scripted scenarios. */
    public static List<ResourceLocation> structuresIn(List<EmiRecipe> recipes) {
        return recipes.stream().filter(r -> r instanceof FoundInEmiRecipe).map(r -> ((FoundInEmiRecipe) r).structure()).toList();
    }

    /** The tabs EMI has for how to get an item, by id. Test hook for the scripted scenarios. */
    public static Set<String> tabsFor(ItemStack stack) {
        Set<String> ids = new TreeSet<>();
        for (EmiRecipe recipe : EmiApi.getRecipeManager().getRecipesByOutput(EmiStack.of(stack))) {
            if (recipe.getCategory() != null) {
                ids.add(recipe.getCategory().getId().toString());
            }
        }
        return ids;
    }

    /** Whether EMI shows the newest loot index the client has, finished. Test hook for the scripted scenarios. */
    public static boolean showsLatestIndex() {
        LootIndex latest = ClientIndex.latestIndex();
        return latest != null && !ClientIndex.indexFilling() && latest.equals(INDEX.shown()) && EmiReloadManager.isLoaded();
    }

    /** How many Found in structures rows EMI finds for a looked-up stack, by its own matching. Test hook for the scripted scenarios. */
    public static long foundInFor(ItemStack stack) {
        return EmiApi.getRecipeManager().getRecipesByOutput(EmiStack.of(stack)).stream()
                .filter(r -> r instanceof FoundInEmiRecipe row && row.structure() != null).count();
    }

    /** Opens EMI on how to get an item. Test hook for the scripted scenarios. */
    public static void showFoundIn(ItemStack stack) {
        EmiApi.displayRecipes(EmiStack.of(stack));
    }

    // EMI's API can't add recipes once it's loaded, so this calls EMI's internal reload. If a later
    // EMI changes that, the page stays empty.
    private static void reload(LootIndex index) {
        INDEX.coming(index);
        JesLog.debug("EMI is loaded again, for a loot index with {} structures", index.tablesByStructure().size());
        try {
            EmiReloadManager.reload();
        } catch (LinkageError | RuntimeException e) {
            JesLog.warnOnce("emi-reload", "Couldn't reload EMI to add the structures items are found in", e);
        }
    }
}
