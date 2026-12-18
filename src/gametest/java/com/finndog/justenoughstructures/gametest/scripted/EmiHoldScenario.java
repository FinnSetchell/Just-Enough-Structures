package com.finndog.justenoughstructures.gametest.scripted;

//? if emi {
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.ClientState.ChestLoot;
import com.finndog.justenoughstructures.client.EmiHold;
import com.finndog.justenoughstructures.compat.emi.JesEmiPlugin;
import com.finndog.justenoughstructures.compat.foundin.ChestLootTabs;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
//?}
import net.minecraft.client.Minecraft;

/**
 * Hold EMI reloads (card 486): while the Pack tools switch is on, nothing JES does reloads EMI, and
 * switching it off reloads EMI once if anything was held. Four cases, one after another in one game:
 * the chest loot setting changed while held; a loot index that comes in two parts, an early one then
 * the finished one, as from a server that starts with nothing saved after a pack change; several held
 * changes in a row, after which EMI shows the newest; and a /reload while held, which reloads EMI by
 * itself and leaves the hold on. Each waits a while after a held change, as a reload would start
 * within a second. Needs EMI and a world of its own. Puts the hold, the setting and the hidden
 * structures back as they were, also when it fails.
 */
final class EmiHoldScenario {
    //? if emi {
    private static final ResourceLocation IGLOO = ResourceLocation.tryParse("minecraft:igloo");
    private static final ResourceLocation OUTPOST = ResourceLocation.tryParse("minecraft:pillager_outpost");
    // Frames to wait after a held change, long enough for a reload JES asked for to have started.
    private static final int QUIET = 200;
    // What came since the two-part case started: an early index, and a finished one after it.
    private static volatile boolean counting;
    private static volatile boolean sawEarly;
    private static volatile boolean sawFinished;
    private static boolean listening;
    //?}

    private EmiHoldScenario() {
    }

    static Director build(Minecraft mc) {
        //? if emi {
        if (!JustEnoughStructures.modVersions().containsKey("emi")) {
            throw new UnsupportedOperationException("needs EMI");
        }
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            throw new UnsupportedOperationException("needs a world of its own");
        }
        if (!listening) {
            listening = true;
            ClientIndex.onEachIndex(index -> {
                if (!counting) {
                    return;
                }
                if (ClientIndex.indexEarly()) {
                    sawEarly = true;
                } else if (sawEarly) {
                    sawFinished = true;
                }
            });
        }
        Before before = new Before();
        int[] loads = new int[1];
        boolean[] wasBehind = new boolean[1];
        Director d = new Director(mc);
        // EMI loaded with the finished index and settled, with the hold off and JES's rows shown.
        d.then(run(() -> {
                    before.hold = EmiHold.on();
                    before.chestLoot = ChestLootTabs.chosen();
                    before.hidden = ServerConfig.get().hiddenStructures();
                    EmiHold.set(false);
                    ChestLootTabs.choose(ChestLoot.BOTH);
                }))
                // A game with nothing saved builds its first index for a while: EMI takes the finished one.
                .then(until(JesEmiPlugin::showsLatestIndex, 20 * 60 * 20))
                .then(settled())
                .then(run(() -> expect(JesEmiPlugin.showsLatestIndex(), "EMI didn't show the newest loot index to start with", before)));

        // 1. The chest loot setting changed while held: no reload, then one when let go.
        d.then(run(() -> {
                    EmiHold.set(true);
                    loads[0] = JesEmiPlugin.loads();
                    ChestLootTabs.choose(ChestLoot.JUST_ENOUGH_STRUCTURES);
                    expect(EmiHold.behind(), "the chest loot setting changed while held wasn't held from EMI", before);
                }))
                .then(pause(QUIET))
                .then(run(() -> {
                    expectLoads(loads[0], "for the chest loot setting while held", before);
                    EmiHold.set(false);
                }))
                .then(until(() -> JesEmiPlugin.loads() > loads[0], 20 * 60))
                .then(settled())
                .then(run(() -> {
                    expectLoads(loads[0] + 1, "once the hold on the chest loot setting was let go", before);
                    expect(!EmiHold.behind(), "EMI was still behind after the hold was let go", before);
                    JustEnoughStructures.LOGGER.info("EMI hold: the chest loot setting was held, and let go with one reload");
                }));

        // 2. A loot index in two parts while held, as from a server that starts with nothing saved: the
        // build is dropped and made again from nothing, so an early index comes, then the finished one.
        // A structure hidden first, so the finished index differs from what EMI shows.
        d.then(run(() -> {
                    EmiHold.set(true);
                    loads[0] = JesEmiPlugin.loads();
                    hide(server, IGLOO, true);
                }))
                .then(until(EmiHold::behind, 20 * 60))
                .then(run(() -> {
                    expect(EmiHold.behind(), "the igloo hidden while held never came as a new index", before);
                    sawEarly = false;
                    sawFinished = false;
                    counting = true;
                    server.execute(() -> {
                        LootIndexStore.stop();
                        LootIndexStore.rebuild(server);
                        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                            JesServer.onRequestIndex(player);
                        }
                    });
                }))
                .then(until(() -> sawFinished && ClientIndex.indexReady() && !ClientIndex.indexFilling(), 20 * 60 * 10))
                .then(pause(QUIET))
                .then(run(() -> {
                    counting = false;
                    expect(sawEarly, "no early loot index came after the build was made again from nothing", before);
                    expect(sawFinished, "the finished loot index never came after the early one", before);
                    expectLoads(loads[0], "for an early and a finished loot index while held", before);
                    expect(EmiHold.held() && EmiHold.behind(), "the held index wasn't still held after the two parts came", before);
                    JustEnoughStructures.LOGGER.info("EMI hold: an early and a finished loot index came while held, with no reload");
                }));

        // 3. More held changes on top: the outpost hidden, and the setting changed. Let go, EMI reloads
        // once, with the newest index.
        d.then(run(() -> hide(server, OUTPOST, true)))
                .then(until(() -> ServerConfig.hides(OUTPOST) && !ClientIndex.latestIndex().tablesByStructure().containsKey(OUTPOST), 20 * 60))
                .then(run(() -> ChestLootTabs.choose(ChestLoot.BOTH)))
                .then(pause(QUIET))
                .then(run(() -> {
                    expectLoads(loads[0], "for several held changes", before);
                    EmiHold.set(false);
                }))
                .then(until(() -> JesEmiPlugin.loads() > loads[0], 20 * 60))
                .then(settled())
                .then(run(() -> {
                    expectLoads(loads[0] + 1, "once several held changes were let go", before);
                    expect(JesEmiPlugin.showsLatestIndex(), "EMI didn't show the newest loot index once the hold was let go", before);
                    JustEnoughStructures.LOGGER.info("EMI hold: several held changes were let go with one reload, and EMI shows the newest index");
                }));

        // 4. A held change, then /reload: EMI reloads by itself, the hold stays on, and nothing after that reloads it.
        d.then(run(() -> {
                    EmiHold.set(true);
                    hide(server, IGLOO, false);
                }))
                .then(until(EmiHold::behind, 20 * 60))
                .then(run(() -> {
                    expect(EmiHold.behind(), "the igloo shown again while held never came as a new index", before);
                    loads[0] = JesEmiPlugin.loads();
                    server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload"));
                }))
                .then(until(() -> JesEmiPlugin.loads() > loads[0], 20 * 60 * 2))
                .then(settled())
                .then(run(() -> {
                    expect(JesEmiPlugin.loads() > loads[0], "EMI didn't reload by itself after /reload", before);
                    expect(EmiHold.held(), "the hold wasn't on after /reload", before);
                    loads[0] = JesEmiPlugin.loads();
                }))
                .then(pause(QUIET * 2))
                .then(run(() -> {
                    expectLoads(loads[0], "after EMI's own reload for /reload, with the hold on", before);
                    wasBehind[0] = EmiHold.behind();
                    JustEnoughStructures.LOGGER.info("EMI hold: /reload reloaded EMI by itself and the hold stayed on; EMI is {}", wasBehind[0] ? "behind" : "up to date");
                    EmiHold.set(false);
                }))
                .then(pause(QUIET))
                .then(settled())
                .then(run(() -> {
                    expectLoads(loads[0] + (wasBehind[0] ? 1 : 0), "once the hold was let go after /reload", before);
                    expect(JesEmiPlugin.showsLatestIndex(), "EMI didn't show the newest loot index at the end", before);
                    putBack(server, before);
                    JustEnoughStructures.LOGGER.info("EMI hold: every case passed");
                }));
        return d;
        //?} else {
        /*throw new UnsupportedOperationException("needs EMI");
        *///?}
    }

    //? if emi {
    /** EMI has loaded, and nothing has started it again for a moment. */
    private static Director.Action settled() {
        return Director.chain(until(JesEmiPlugin::ready, 20 * 60 * 5), pause(100), until(JesEmiPlugin::ready, 20 * 60 * 5));
    }

    /** Hides a structure or shows it again, as Pack tools' Structures tab saves it. */
    private static void hide(MinecraftServer server, ResourceLocation id, boolean hidden) {
        server.execute(() -> {
            Set<ResourceLocation> structures = new HashSet<>(ServerConfig.get().hiddenStructures());
            if (hidden) {
                structures.add(id);
            } else {
                structures.remove(id);
            }
            PackToolsServer.saveHidden(server, structures, ServerConfig.get().hiddenMods());
        });
    }

    private static void expectLoads(int wanted, String when, Before before) {
        int now = JesEmiPlugin.loads();
        JustEnoughStructures.LOGGER.info("EMI hold: EMI has loaded {} times, {} wanted {}", now, wanted, when);
        expect(now == wanted, "EMI loaded " + now + " times, not " + wanted + ", " + when, before);
    }

    /** Throws with {@code otherwise}, after putting things back, unless {@code fine}. */
    private static void expect(boolean fine, String otherwise, Before before) {
        if (!fine) {
            counting = false;
            MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
            if (server != null) {
                putBack(server, before);
            }
            throw new IllegalStateException(otherwise);
        }
    }

    /** The hold, the chest loot setting and the hidden structures as they were before. */
    private static void putBack(MinecraftServer server, Before before) {
        if (before.hidden != null) {
            Set<ResourceLocation> hidden = before.hidden;
            server.execute(() -> PackToolsServer.saveHidden(server, hidden, ServerConfig.get().hiddenMods()));
        }
        if (before.chestLoot != null) {
            ChestLootTabs.choose(before.chestLoot);
        }
        EmiHold.set(before.hold);
    }

    private static final class Before {
        boolean hold;
        ChestLoot chestLoot;
        Set<ResourceLocation> hidden;
    }
    //?}
}
