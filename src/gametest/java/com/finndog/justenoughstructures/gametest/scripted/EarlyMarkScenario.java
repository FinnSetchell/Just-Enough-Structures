package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.compat.foundin.EarlyMark;
import com.finndog.justenoughstructures.compat.foundin.FoundInRow;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
//? if emi {
import com.finndog.justenoughstructures.client.EmiHold;
import com.finndog.justenoughstructures.compat.emi.JesEmiPlugin;
//?}
//? if jei {
import com.finndog.justenoughstructures.compat.jei.JesJeiPlugin;
//?}
//? if rei {
import com.finndog.justenoughstructures.compat.rei.JesReiPlugin;
//?}

/**
 * The "i" on a Found in structures page while the recipe viewer shows an early loot index, in
 * whichever viewer the dev game has (-Pviewer=emi, rei, or JEI by default): a saddle's page has the
 * mark, its tooltip shows when the mouse is on it, and the page loses it once the viewer shows the
 * finished index. In EMI, with its reloads held, the mark stays until EMI loads the finished index,
 * as the page still shows the early one. The server's build waits once the early index is here, so
 * the finished one doesn't follow before the page is looked at. Only meaningful when the server has
 * no saved loot index.
 */
final class EarlyMarkScenario {
    private static final String MODE = "early_mark";
    private static final ResourceLocation IGLOO = ResourceLocation.tryParse("minecraft:igloo");
    /** Whether the build waits once this game has the early index. */
    private static final AtomicBoolean AFTER_EARLY = new AtomicBoolean();

    private EarlyMarkScenario() {
    }

    /**
     * Holds the server's loot index build once this game has the early index, if this scenario is to
     * be played. A vanilla index takes seconds, so this is set before the world is made. Let go after
     * ten minutes in case the scenario never gets there.
     */
    static void holdIfPlayed(String mode) {
        boolean played = mode.equals(MODE)
                || (mode.equals("suite") && Arrays.asList(System.getProperty("jes.autoshot.suite", "").split(",")).contains(MODE));
        if (!played) {
            return;
        }
        AFTER_EARLY.set(true);
        long until = System.nanoTime() + 10 * 60 * 1_000_000_000L;
        // On the index's thread, each time a structure's loot is rolled.
        LootIndexStore.watchProgress(done -> {
            while (AFTER_EARLY.get() && ClientIndex.latestIndex() != null && System.nanoTime() < until) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        });
    }

    static Director build(Minecraft mc) {
        Map<String, String> mods = JustEnoughStructures.modVersions();
        Consumer<ItemStack> show = null;
        BooleanSupplier showsEarly = null;
        BooleanSupplier showsFinished = null;
        String name = null;
        boolean emi = false;
        //? if jei {
        if (mods.containsKey("jei")) {
            show = stack -> JesJeiPlugin.showFoundIn(stack);
            showsEarly = JesJeiPlugin::ready;
            showsFinished = JesJeiPlugin::showsLatestIndex;
            name = "jei";
        }
        //?}
        //? if rei {
        if (mods.containsKey("roughlyenoughitems")) {
            show = JesReiPlugin::showFoundIn;
            showsEarly = JesReiPlugin::ready;
            showsFinished = JesReiPlugin::showsLatestIndex;
            name = "rei";
        }
        //?}
        //? if emi {
        if (mods.containsKey("emi")) {
            show = JesEmiPlugin::showFoundIn;
            showsEarly = () -> JesEmiPlugin.ready() && ClientIndex.latestIndex() != null && ClientIndex.latestIndex().equals(JesEmiPlugin.shown());
            showsFinished = JesEmiPlugin::showsLatestIndex;
            name = "emi";
            emi = true;
        }
        //?}
        if (show == null) {
            letGo();
            throw new UnsupportedOperationException("needs EMI, JEI or REI");
        }
        if (!AFTER_EARLY.get()) {
            throw new UnsupportedOperationException("the loot index build isn't held, so the finished index could come before the early page is looked at");
        }
        Consumer<ItemStack> page = show;
        BooleanSupplier viewerHasEarly = showsEarly;
        BooleanSupplier viewerHasFinished = showsFinished;
        String viewer = name;
        boolean held = emi;
        long[] since = new long[1];
        LootIndex[] early = new LootIndex[1];
        Director d = new Director(mc);
        // The early index, and the viewer showing it.
        d.then(until(ClientIndex::indexFilling, 20 * 60 * 10))
                .then(run(() -> {
                    expect(ClientIndex.indexFilling() && ClientIndex.indexEarly(), "The loot index never arrived early: this game's server had one saved, or built it in one go");
                    early[0] = ClientIndex.latestIndex();
                }))
                .then(until(viewerHasEarly, 20 * 60 * 5))
                .then(run(() -> expect(viewerHasEarly.getAsBoolean(), "The viewer never showed the early loot index")))
                .then(pressKey(InputConstants.KEY_E))
                .then(pause(10))
                .then(run(() -> since[0] = System.nanoTime()))
                .then(showUntil(page, () -> EarlyMark.drawnSince(since[0]), 20 * 30))
                .then(pause(20))
                .then(shoot("m01_" + viewer + "_early_mark"))
                .then(run(() -> {
                    expect(FoundInRow.rowDrawnSince(since[0]), "No structure's row was drawn on a saddle's page");
                    expect(EarlyMark.drawnSince(since[0]), "The page has no early results mark while the viewer shows an early loot index");
                    JustEnoughStructures.LOGGER.info("The early results mark is at {}", Arrays.toString(EarlyMark.where()));
                    since[0] = System.nanoTime();
                }))
                .then(moveTo(EarlyMark::where, 10))
                .then(pause(20))
                .then(shoot("m02_" + viewer + "_early_tooltip"))
                .then(run(() -> {
                    expect(EarlyMark.tooltipSince(since[0]), "The early results mark's tooltip didn't show with the mouse on it");
                    expect("viewer.justenoughstructures.early".equals(EarlyMark.tooltipKey()),
                            "The early results mark's tooltip says " + EarlyMark.tooltipKey() + ", not that the full list is still building");
                    expect(ClientIndex.indexFilling(), "The finished index came before the early page could be looked at");
                }));

        //? if emi {
        // EMI with its reloads held: the finished index comes, but EMI still shows the early one, so the mark stays.
        if (held) {
            boolean[] holdBefore = new boolean[1];
            ServerConfig.Settings[] rulesBefore = new ServerConfig.Settings[1];
            d.then(run(() -> {
                        holdBefore[0] = EmiHold.on();
                        EmiHold.set(true);
                        mc.setScreen(null);
                        // The igloo hidden, without telling anyone, so the finished index always differs from
                        // the early one EMI shows: in vanilla the early one often has all the loot already.
                        rulesBefore[0] = ServerConfig.get();
                        Set<ResourceLocation> hidden = new HashSet<>(rulesBefore[0].hiddenStructures());
                        hidden.add(IGLOO);
                        ServerConfig.set(new ServerConfig.Settings(hidden, rulesBefore[0].hiddenMods(), rulesBefore[0].locatePermission(),
                                rulesBefore[0].teleportPermission(), rulesBefore[0].showLootLocations(), rulesBefore[0].packTools(),
                                rulesBefore[0].containerChanges()));
                        letGo();
                    }))
                    .then(until(() -> ClientIndex.indexReady() && !ClientIndex.indexFilling(), 20 * 60 * 10))
                    .then(pause(200))
                    .then(pressKey(InputConstants.KEY_E))
                    .then(pause(10))
                    .then(run(() -> since[0] = System.nanoTime()))
                    .then(showUntil(page, () -> FoundInRow.rowDrawnSince(since[0]), 20 * 30))
                    .then(pause(40))
                    .then(shoot("m03_emi_held"))
                    .then(run(() -> {
                        expect(ClientIndex.indexReady() && !ClientIndex.indexFilling(), "The finished loot index never came");
                        ServerConfig.set(rulesBefore[0]);
                        expect(!ClientIndex.latestIndex().equals(early[0]), "The finished index, without the igloo, holds the same as the early one");
                        expect(EarlyMark.drawnSince(since[0]), "The early results mark went while EMI, its reloads held, still showed the early index");
                        since[0] = System.nanoTime();
                    }));
            // With the finished index held from EMI, the mark's tooltip says the full list is ready.
            d.then(moveTo(EarlyMark::where, 10))
                    .then(pause(20))
                    .then(shoot("m03b_emi_held_tooltip"))
                    .then(run(() -> {
                        expect(EmiHold.behind(), "EMI wasn't behind with the finished index held");
                        expect(EarlyMark.tooltipSince(since[0]), "The early results mark's tooltip didn't show with the mouse on it while held");
                        expect("viewer.justenoughstructures.early.held".equals(EarlyMark.tooltipKey()),
                                "With the finished index held from EMI the mark's tooltip says " + EarlyMark.tooltipKey() + ", not that the full list is ready");
                        JustEnoughStructures.LOGGER.info("Early results mark: held tooltip shown");
                        EmiHold.set(holdBefore[0]);
                        mc.setScreen(null);
                    }));
        }
        //?}

        // The finished index, once the viewer shows it: no mark.
        d.then(run(() -> {
                    letGo();
                    mc.setScreen(null);
                }))
                .then(until(() -> ClientIndex.indexReady() && !ClientIndex.indexFilling(), 20 * 60 * 10))
                .then(pause(100))
                .then(until(viewerHasFinished, 20 * 60 * 5))
                .then(pressKey(InputConstants.KEY_E))
                .then(pause(10))
                .then(run(() -> since[0] = System.nanoTime()))
                .then(showUntil(page, () -> FoundInRow.rowDrawnSince(since[0]), 20 * 30))
                .then(pause(40))
                .then(shoot("m04_" + viewer + "_finished"))
                .then(run(() -> {
                    expect(ClientIndex.indexReady() && !ClientIndex.indexFilling(), "The finished loot index never came");
                    expect(viewerHasFinished.getAsBoolean(), "The viewer never showed the finished loot index");
                    expect(FoundInRow.rowDrawnSince(since[0]), "No structure's row was drawn on a saddle's page");
                    expect(!EarlyMark.drawnSince(since[0]), "The early results mark was still there with the finished loot index shown");
                    JustEnoughStructures.LOGGER.info("Early results mark: shown on the early index, gone with the finished one, in {}", viewer);
                    mc.setScreen(null);
                }));
        return d;
    }

    /** Opens a saddle's page, and again every two seconds until {@code drawn}, as the viewer may not be ready at first. */
    private static Director.Action showUntil(Consumer<ItemStack> show, BooleanSupplier drawn, int frames) {
        return (d, frame) -> {
            if (frame % 40 == 0) {
                show.accept(new ItemStack(Items.SADDLE));
            }
            return drawn.getAsBoolean() || frame >= frames;
        };
    }

    private static void expect(boolean fine, String otherwise) {
        if (!fine) {
            // So the index still gets built for whatever comes next.
            letGo();
            throw new IllegalStateException(otherwise);
        }
    }

    private static void letGo() {
        AFTER_EARLY.set(false);
    }
}
