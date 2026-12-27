package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.chain;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.close;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.editor;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.file;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.open;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * Edits that wait for the world to be opened again, waited for: the outpost's features cut down to the
 * logs, plains villages given their own iron golems, which become cats, and a mod's spawners made to
 * hold blazes. Nothing changes until the world is closed and opened, then all of it has, and the
 * villages that share the golems still have theirs.
 */
final class StructureReopenScenario {
    private static final String SAID = "screen.justenoughstructures.files.";
    private static final String FEATURES = "minecraft:pillager_outpost/features";
    private static final String GOLEMS = "minecraft:village/common/iron_golem";
    private static final String CATHEDRAL = "mvs:cathedral";
    private static final int SEEDS = 4;

    private StructureReopenScenario() {
    }

    /** What generated over a few seeds: the templates used, and the mobs in spawners. */
    private record Built(Set<String> templates, Set<String> mobs) {
    }

    private static final class Looks {
        Built outpost;
        Built plains;
        Built desert;
        Built cathedral;
    }

    static Director build(Minecraft mc) {
        boolean modded = has(mc, CATHEDRAL);
        //? if >=1.21 {
        /*boolean copies = true;
        *///?} else {
        boolean copies = false;
        //?}
        Looks[] looks = new Looks[1];
        Director d = new Director(mc);
        // Opened again without edits first, to tell what the game asks of any world with these mods.
        List<String> before = new ArrayList<>();
        List<String> after = new ArrayList<>();
        d.then(until(FoundIn::ready, 6000))
                .then(closeAndOpen(mc, before))
                .then(until(FoundIn::ready, 6000))
                .then(look(mc, looks, modded))
                .then(check(() -> features(looks[0]).size() > 1, () -> "the outpost only had " + features(looks[0]) + " before the edit"))
                .then(check(() -> golem(looks[0].plains), () -> "plains villages had no golem before the edit: " + looks[0].plains))
                .then(open(mc, "pillager_outpost"))
                .then(until(() -> editor(mc).allListed(), 4000))
                .then(file(mc, Kind.POOL, FEATURES, -1, null))
                .then(run(() -> editor(mc).setValue("elements", "[" + editor(mc).value("elements.3") + "]")))
                .then(save(mc))
                .then(shoot("sr01_outpost"))
                .then(close(mc));
        if (copies) {
            d.then(open(mc, "village_plains"))
                    .then(until(() -> editor(mc).allListed(), 4000))
                    .then(file(mc, Kind.POOL, GOLEMS, -1, "sr02_shared"))
                    .then(run(() -> editor(mc).copyNow()))
                    .then(until(() -> !editor(mc).said().isEmpty() && editor(mc).loaded(), 600))
                    .then(check(() -> editor(mc).said().equals(SAID + "copied"), () -> "copying said " + editor(mc).said()))
                    .then(pause(20))
                    .then(shoot("sr03_copied"))
                    .then(check(() -> editor(mc).openId().contains("/-/"), () -> "the copy isn't what's open, but " + editor(mc).openId()))
                    .then(run(() -> editor(mc).setValue("elements", editor(mc).value("elements")
                            .replace(GOLEMS, "minecraft:village/common/animals/cat_jellie"))))
                    .then(save(mc))
                    .then(shoot("sr04_copy_changed"))
                    .then(close(mc));
        }
        if (modded) {
            int[] spawner = new int[1];
            d.then(open(mc, CATHEDRAL))
                    .then(until(() -> editor(mc).allListed(), 4000))
                    .then(shoot("sr05_modded"))
                    .then(file(mc, Kind.PROCESSORS, CATHEDRAL, -1, null))
                    .then(run(() -> {
                        while (!editor(mc).value("processors." + spawner[0]).contains("spawner_randomizing")) {
                            if (++spawner[0] > 50) {
                                throw new IllegalStateException("No rolling spawner in " + CATHEDRAL);
                            }
                        }
                        editor(mc).pickFile(Kind.PROCESSORS, CATHEDRAL, spawner[0]);
                    }))
                    .then(pause(20))
                    .then(shoot("sr06_spawner"))
                    .then(run(() -> editor(mc).setValue("processors." + spawner[0] + ".weighted_entities",
                            "[{\"entity\":\"minecraft:blaze\",\"weight\":1}]")))
                    .then(save(mc))
                    .then(shoot("sr07_spawner_changed"))
                    .then(run(() -> editor(mc).showView("map")))
                    .then(until(() -> editor(mc).loaded(), 1200))
                    .then(pause(20))
                    .then(shoot("sr08_modded_map"))
                    .then(close(mc));
        }
        d.then(closeAndOpen(mc, after))
                .then(check(() -> before.equals(after), () -> "with edits the game asks " + after + " before opening the world, and without " + before))
                .then(look(mc, looks, modded))
                .then(check(() -> features(looks[0]).equals(Set.of("minecraft:pillager_outpost/feature_logs")),
                        () -> "after reopening the outpost has " + features(looks[0])));
        if (copies) {
            d.then(check(() -> !golem(looks[0].plains), () -> "plains villages still have golems: " + looks[0].plains))
                    .then(check(() -> golem(looks[0].desert), () -> "desert villages lost their golem: " + looks[0].desert));
        }
        if (modded) {
            d.then(check(() -> looks[0].cathedral.mobs().contains("minecraft:blaze") && !looks[0].cathedral.mobs().contains("minecraft:skeleton"),
                    () -> "the cathedral's spawners hold " + looks[0].cathedral.mobs()));
        }
        d.then(open(mc, "pillager_outpost")).then(file(mc, Kind.POOL, FEATURES, -1, "sr09_reopened")).then(close(mc));
        return d;
    }

    private static Director.Action save(Minecraft mc) {
        return chain(run(() -> editor(mc).saveNow()),
                until(() -> !editor(mc).unsaved() && editor(mc).said().equals(SAID + "saved"), 400),
                check(() -> editor(mc).said().equals(SAID + "saved") && !editor(mc).unsaved(), () -> "saving said " + editor(mc).said()),
                pause(20));
    }

    /** Generates the structures on the server's own thread, as the game reads them now. */
    private static Director.Action look(Minecraft mc, Looks[] looks, boolean modded) {
        return chain(run(() -> {
            looks[0] = null;
            MinecraftServer server = mc.getSingleplayerServer();
            server.execute(() -> {
                Looks found = new Looks();
                found.outpost = build(server, "minecraft:pillager_outpost");
                found.plains = build(server, "minecraft:village_plains");
                found.desert = build(server, "minecraft:village_desert");
                found.cathedral = modded ? build(server, CATHEDRAL) : null;
                JustEnoughStructures.LOGGER.info("Generated: outpost {}, plains golem {}, desert golem {}, cathedral mobs {}", features(found),
                        golem(found.plains), golem(found.desert), modded ? found.cathedral.mobs() : "none");
                looks[0] = found;
            });
        }), until(() -> looks[0] != null, 4000), check(() -> looks[0] != null, () -> "the structures never generated"));
    }

    private static Built build(MinecraftServer server, String structure) {
        ResourceLocation id = Ids.parse(structure);
        Built out = new Built(new TreeSet<>(), new TreeSet<>());
        for (int seed = 0; seed < SEEDS; seed++) {
            StructureSnapshot made = StructureCapture.capture(server, id, StructureCapture.defaultSeed(id) + seed).snapshot();
            if (made != null) {
                made.templates().forEach(template -> out.templates().add(template.toString()));
                made.spawners().forEach(spawner -> out.mobs().add(spawner.mob()));
            }
        }
        return out;
    }

    private static Set<String> features(Looks looks) {
        Set<String> out = new TreeSet<>(looks.outpost.templates());
        out.removeIf(template -> !template.contains("/feature_") || template.contains("feature_plate"));
        return out;
    }

    private static boolean golem(Built village) {
        return village.templates().contains(GOLEMS);
    }

    private static boolean has(Minecraft mc, String structure) {
        return mc.getSingleplayerServer().registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(Ids.parse(structure));
    }

    /** Saves and quits to the title, as the button in the pause menu does. */
    private static void leave(Minecraft mc) {
        //? if >=1.21.11 {
        /*mc.disconnectFromWorld(Component.translatable("menu.savingLevel"));
        *///?} else if >=1.21 {
        /*mc.level.disconnect();
        mc.disconnect(new TitleScreen());
        *///?} else {
        mc.level.disconnect();
        mc.clearLevel(new TitleScreen());
        //?}
        mc.setScreen(new TitleScreen());
    }

    /** Closes the world and opens it again, going on without a backup if the game offers one. {@code asked} gets what it said. */
    private static Director.Action closeAndOpen(Minecraft mc, List<String> asked) {
        BackupConfirmScreen[] answered = new BackupConfirmScreen[1];
        return chain(run(() -> leave(mc)),
                until(() -> mc.level == null && mc.getSingleplayerServer() == null, 1200),
                pause(40),
                run(() -> reopen(mc)),
                until(() -> {
                    if (mc.screen instanceof BackupConfirmScreen screen && screen != answered[0]) {
                        answered[0] = screen;
                        asked.add(screen.getTitle().getString());
                        JustEnoughStructures.LOGGER.info("Before opening the world the game asks: {}", screen.getTitle().getString());
                        withoutBackup(screen);
                    }
                    return mc.player != null && mc.level != null && mc.getSingleplayerServer() != null;
                }, 2400),
                check(() -> mc.level != null, () -> "the world didn't open again, and shows " + mc.screen),
                pause(100));
    }

    private static void withoutBackup(BackupConfirmScreen screen) {
        try {
            Field listener = Reflect.only(BackupConfirmScreen.class, BackupConfirmScreen.Listener.class);
            listener.setAccessible(true);
            ((BackupConfirmScreen.Listener) listener.get(screen)).proceed(false, false);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void reopen(Minecraft mc) {
        //? if >=1.21 {
        /*mc.createWorldOpenFlows().openWorld("jes-autoshot", () -> mc.setScreen(new TitleScreen()));
        *///?} else {
        mc.createWorldOpenFlows().loadLevel(new TitleScreen(), "jes-autoshot");
        //?}
    }
}
