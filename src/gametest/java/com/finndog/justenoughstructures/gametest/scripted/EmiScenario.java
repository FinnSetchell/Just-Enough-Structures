package com.finndog.justenoughstructures.gametest.scripted;

//? if emi {
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.compat.emi.JesEmiPlugin;
import com.finndog.justenoughstructures.gametest.LateTick;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.server.LootIndexStore;
import net.minecraft.server.MinecraftServer;
//?}
import net.minecraft.client.Minecraft;

/** How often EMI reloads as the loot index arrives. Needs EMI (-Pviewer=emi in the dev game). */
final class EmiScenario {
    private EmiScenario() {
    }

    /**
     * With a loot index saved from an earlier game, EMI loads once: the index arrives in time for the
     * load EMI starts on joining. The first game with a set of mods has no saved index, so EMI loads
     * again there, for the early index and the finished one.
     */
    static Director once(Minecraft mc) {
        //? if emi {
        if (!JustEnoughStructures.modVersions().containsKey("emi")) {
            throw new UnsupportedOperationException("needs EMI");
        }
        Director d = new Director(mc);
        d.then(until(JesEmiPlugin::ready, 20 * 60 * 30))
                // Give a second load time to start, if one is coming.
                .then(pause(200))
                .then(until(JesEmiPlugin::ready, 20 * 60 * 5))
                .then(run(() -> {
                    JustEnoughStructures.LOGGER.info("EMI loaded {} times", JesEmiPlugin.loads());
                    if (JesEmiPlugin.loads() != 1) {
                        throw new IllegalStateException("EMI loaded " + JesEmiPlugin.loads() + " times");
                    }
                }));
        return d;
        //?} else {
        /*throw new UnsupportedOperationException("needs EMI");
        *///?}
    }

    /**
     * As {@link #once}, with JES's client tick held back until EMI's first load has finished
     * (LateTick), as on a client kept busy by another mod: EMI still loads once, as the index is
     * asked for when the server is joined. Needs a loot index saved from an earlier game.
     */
    static Director late(Minecraft mc) {
        //? if emi {
        if (!JustEnoughStructures.modVersions().containsKey("emi")) {
            throw new UnsupportedOperationException("needs EMI");
        }
        Director d = new Director(mc);
        d.then(until(JesEmiPlugin::ready, 20 * 60 * 30))
                // Give a second load time to start, if one is coming.
                .then(pause(200))
                .then(until(JesEmiPlugin::ready, 20 * 60 * 5))
                .then(run(() -> {
                    JustEnoughStructures.LOGGER.info("EMI loaded {} times with JES's client tick held back", JesEmiPlugin.loads());
                    if (!LateTick.heldUntilLoaded()) {
                        throw new IllegalStateException("JES's client tick was never held back until EMI had loaded, so this shows nothing");
                    }
                    if (JesEmiPlugin.loads() != 1) {
                        throw new IllegalStateException("EMI loaded " + JesEmiPlugin.loads() + " times");
                    }
                }));
        return d;
        //?} else {
        /*throw new UnsupportedOperationException("needs EMI");
        *///?}
    }

    /**
     * A first game with nothing saved, where the loot index comes early and the finished one
     * follows: EMI loads with the early index as soon as it's here, and once more for the finished
     * one. Only meaningful when the server has no saved loot index and the finished index holds more
     * than the early one.
     */
    static Director early(Minecraft mc) {
        //? if emi {
        if (!JustEnoughStructures.modVersions().containsKey("emi")) {
            throw new UnsupportedOperationException("needs EMI");
        }
        int[] loadsWithEarly = new int[1];
        LootIndex[] early = new LootIndex[1];
        Director d = new Director(mc);
        // EMI requests the index on joining. With nothing saved, an early index arrives first,
        // followed by progress updates.
        d.then(until(ClientRequests::indexFilling, 20 * 60 * 10))
                .then(run(() -> {
                    if (!ClientRequests.indexFilling()) {
                        throw new IllegalStateException("The loot index never arrived early: this game's server had one saved, or built it in one go");
                    }
                    early[0] = ClientRequests.latestIndex();
                    JustEnoughStructures.LOGGER.info("The early loot index is here at {}%, and EMI has loaded {} times",
                            Math.round(ClientRequests.indexProgress() * 100), JesEmiPlugin.loads());
                }))
                // EMI loads with it while the rest is still being built.
                .then(until(() -> JesEmiPlugin.ready() && early[0].equals(JesEmiPlugin.shown()) || !ClientRequests.indexFilling(), 20 * 60 * 2))
                .then(run(() -> {
                    if (!early[0].equals(JesEmiPlugin.shown()) || !JesEmiPlugin.ready()) {
                        throw new IllegalStateException("EMI didn't load with the early loot index while the rest was being built");
                    }
                    loadsWithEarly[0] = JesEmiPlugin.loads();
                    JustEnoughStructures.LOGGER.info("EMI loaded with the early loot index, {} loads so far", loadsWithEarly[0]);
                }))
                .then(until(() -> ClientRequests.indexReady() && !ClientRequests.indexFilling(), 20 * 60 * 15))
                .then(run(() -> {
                    LootIndex finished = ClientRequests.latestIndex();
                    if (ClientRequests.indexFilling() || finished == null || finished == early[0]) {
                        throw new IllegalStateException("The finished loot index never came");
                    }
                    if (finished.equals(early[0])) {
                        throw new IllegalStateException("The finished loot index holds no more than the early one, so this game can't show EMI loading for it");
                    }
                }))
                // Give EMI time to start loading for the finished index.
                .then(pause(200))
                .then(until(JesEmiPlugin::ready, 20 * 60 * 5))
                .then(run(() -> {
                    JustEnoughStructures.LOGGER.info("EMI loaded {} times, {} of them by the time it had the early loot index", JesEmiPlugin.loads(), loadsWithEarly[0]);
                    if (!JesEmiPlugin.showsLatestIndex()) {
                        throw new IllegalStateException("EMI never loaded with the finished loot index");
                    }
                    if (JesEmiPlugin.loads() != loadsWithEarly[0] + 1) {
                        throw new IllegalStateException("EMI loaded " + (JesEmiPlugin.loads() - loadsWithEarly[0]) + " times for the finished loot index, not once");
                    }
                }));
        return d;
        //?} else {
        /*throw new UnsupportedOperationException("needs EMI");
        *///?}
    }

    /**
     * A first game with nothing saved, in the dev game with its mods (-Pdev_mods, which EMI needs
     * there), where reading every pool's pieces for the first loot index takes a while, as in a
     * modpack: EMI's first load waits for that index and takes it, and EMI loads at most once more,
     * for the finished one. Only meaningful when the server has no saved loot index. The waits count
     * frames, so they allow for the dev game building at a few frames a second.
     */
    static Director first(Minecraft mc) {
        //? if emi {
        if (!JustEnoughStructures.modVersions().containsKey("emi")) {
            throw new UnsupportedOperationException("needs EMI");
        }
        Director d = new Director(mc);
        // The first index is here and EMI has loaded since: with the fix that's its first load.
        d.then(until(() -> ClientRequests.firstIndex() != null && JesEmiPlugin.ready(), 20 * 60 * 120))
                .then(pause(100))
                .then(until(JesEmiPlugin::ready, 20 * 60 * 5))
                .then(run(() -> {
                    JustEnoughStructures.LOGGER.info("EMI had loaded {} times once the first loot index was here, an {} one",
                            JesEmiPlugin.loads(), ClientRequests.firstIndexEarly() ? "early" : "finished");
                    if (ClientRequests.firstIndex() == null) {
                        throw new IllegalStateException("The first loot index never came");
                    }
                    if (!ClientRequests.firstIndexEarly()) {
                        throw new IllegalStateException("The first loot index wasn't an early one: this game's server had one saved");
                    }
                    if (JesEmiPlugin.loads() != 1) {
                        throw new IllegalStateException("EMI loaded " + JesEmiPlugin.loads() + " times by the time it had the first loot index: its first load didn't take it");
                    }
                }))
                // Then the finished one, which EMI loads for once at most.
                .then(until(() -> ClientRequests.indexReady() && !ClientRequests.indexFilling() && JesEmiPlugin.showsLatestIndex(), 20 * 60 * 240))
                .then(pause(200))
                .then(until(JesEmiPlugin::ready, 20 * 60 * 5))
                .then(run(() -> {
                    int loads = JesEmiPlugin.loads();
                    JustEnoughStructures.LOGGER.info("EMI loaded {} times for a world with nothing saved", loads);
                    if (!JesEmiPlugin.showsLatestIndex()) {
                        throw new IllegalStateException("EMI never loaded with the finished loot index");
                    }
                    if (loads > 2) {
                        throw new IllegalStateException("EMI loaded " + loads + " times, more than once for the finished loot index");
                    }
                }));
        return d;
        //?} else {
        /*throw new UnsupportedOperationException("needs EMI");
        *///?}
    }

    /**
     * If the server stops building after the early loot index, as when its build fails, EMI still
     * loads with the early index, at once, and then stays as it is. Here the build is stopped as soon
     * as the early index arrives. Only meaningful when the server has no saved loot index.
     */
    static Director quiet(Minecraft mc) {
        //? if emi {
        if (!JustEnoughStructures.modVersions().containsKey("emi")) {
            throw new UnsupportedOperationException("needs EMI");
        }
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            throw new UnsupportedOperationException("needs a world of its own");
        }
        LootIndex[] early = new LootIndex[1];
        int[] loadsWithEarly = new int[1];
        Director d = new Director(mc);
        d.then(until(ClientRequests::indexFilling, 20 * 60 * 10))
                .then(run(() -> {
                    if (!ClientRequests.indexFilling()) {
                        throw new IllegalStateException("The loot index never arrived early: this game's server had one saved, or built it in one go");
                    }
                    early[0] = ClientRequests.latestIndex();
                    // As when the build fails: the server says nothing more, and the finished index never comes.
                    server.execute(LootIndexStore::stop);
                    JustEnoughStructures.LOGGER.info("The early loot index is here and the server's build is stopped, with EMI loaded {} times", JesEmiPlugin.loads());
                }))
                .then(until(() -> JesEmiPlugin.ready() && early[0].equals(JesEmiPlugin.shown()), 20 * 60 * 2))
                .then(run(() -> {
                    if (!JesEmiPlugin.ready() || !early[0].equals(JesEmiPlugin.shown())) {
                        throw new IllegalStateException("EMI didn't load with the early loot index once the server had stopped building");
                    }
                    loadsWithEarly[0] = JesEmiPlugin.loads();
                }))
                // Give another load time to start, if one is coming.
                .then(pause(20 * 30))
                .then(run(() -> {
                    if (JesEmiPlugin.loads() != loadsWithEarly[0]) {
                        throw new IllegalStateException("EMI loaded " + (JesEmiPlugin.loads() - loadsWithEarly[0]) + " more times after the early loot index, with the build stopped");
                    }
                }));
        return d;
        //?} else {
        /*throw new UnsupportedOperationException("needs EMI");
        *///?}
    }

    /**
     * An unchanged loot index arriving again doesn't reload EMI. The server resends its index after
     * each check that it's still valid, which here it's told to do though nothing has changed.
     */
    static Director same(Minecraft mc) {
        //? if emi {
        if (!JustEnoughStructures.modVersions().containsKey("emi")) {
            throw new UnsupportedOperationException("needs EMI");
        }
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            throw new UnsupportedOperationException("needs a world of its own");
        }
        int[] loads = new int[1];
        LootIndex[] before = new LootIndex[1];
        Director d = new Director(mc);
        d.then(until(JesEmiPlugin::ready, 20 * 60 * 30))
                .then(pause(200))
                .then(until(JesEmiPlugin::ready, 20 * 60 * 5))
                .then(run(() -> {
                    loads[0] = JesEmiPlugin.loads();
                    before[0] = ClientRequests.latestIndex();
                    if (before[0] == null) {
                        throw new IllegalStateException("EMI has the structures, but there's no loot index here");
                    }
                    server.execute(() -> LootIndexStore.refresh(server));
                }))
                .then(until(() -> ClientRequests.latestIndex() != before[0], 20 * 60 * 5))
                .then(run(() -> {
                    LootIndex again = ClientRequests.latestIndex();
                    if (again == before[0] || again == null) {
                        throw new IllegalStateException("The server didn't send its loot index again");
                    }
                    if (!again.equals(before[0])) {
                        throw new IllegalStateException("The loot index came back different, with nothing changed");
                    }
                }))
                // Give EMI time to start loading again, if it's going to.
                .then(pause(200))
                .then(until(JesEmiPlugin::ready, 20 * 60 * 5))
                .then(run(() -> {
                    JustEnoughStructures.LOGGER.info("EMI had loaded {} times, and {} after the same loot index arrived again", loads[0], JesEmiPlugin.loads());
                    if (JesEmiPlugin.loads() != loads[0]) {
                        throw new IllegalStateException("EMI loaded again for a loot index that hadn't changed");
                    }
                }));
        return d;
        //?} else {
        /*throw new UnsupportedOperationException("needs EMI");
        *///?}
    }
}
