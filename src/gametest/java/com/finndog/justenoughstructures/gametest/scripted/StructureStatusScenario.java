package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.chain;
import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.settle;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.close;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.editor;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.file;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.open;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.overrides.JesPack;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * What the file editor says of an edit as the game gets to it: a biome edit waits for a /reload, run with
 * the button beside it, and for the world to be opened again once it's new to a dimension. Opened again, an
 * edit whose mod is gone says so in the bar, the list, the map and Pack tools, where a click leads to it.
 */
final class StructureStatusScenario {
    private static final String FILES = "screen.justenoughstructures.files.";
    private static final String BIOMES = "minecraft:has_structure/pillager_outpost";
    private static final String ROT = "minecraft:outpost_rot";
    private static final String LONELY = "minecraft:outpost_lonely";
    private static final int SMALL = 4;

    private StructureStatusScenario() {
    }

    static Director build(Minecraft mc) {
        int[] scale = new int[1];
        Director d = new Director(mc);
        d.then(until(FoundIn::ready, 6000))
                .then(run(() -> {
                    scale[0] = mc.options.guiScale().get();
                    ThumbnailScenario.setScale(mc, 2);
                }))
                .then(open(mc, "pillager_outpost"))
                .then(file(mc, Kind.BIOMES, BIOMES, -1, null))
                .then(run(() -> editor(mc).setValue("values", "[\"minecraft:desert\", \"minecraft:plains\"]")))
                .then(save(mc, "saved_biomes", "AFTER_RELOAD"))
                .then(bothSizes(mc, "st01_waits_reload"))
                .then(moveTo(() -> EditReview.labelled(mc.screen, Component.translatable("screen.justenoughstructures.tools.reload").getString()), 12))
                .then(click())
                .then(until(() -> editor(mc).stands().equals("IN_USE"), 2400))
                .then(check(() -> editor(mc).stands().equals("IN_USE") && editor(mc).said().isEmpty(),
                        () -> "after the reload the biomes stand as " + editor(mc).stands() + ", and the bar says " + editor(mc).said()))
                .then(settle(20, 400))
                .then(shoot("st02_reloaded"))
                // New to the Nether, which was opened without outposts.
                .then(run(() -> editor(mc).setValue("values", "[\"minecraft:plains\", \"minecraft:nether_wastes\"]")))
                .then(save(mc, "saved_biomes_reopen", "AFTER_RELOAD_AND_REOPEN"))
                .then(bothSizes(mc, "st03_waits_both"))
                .then(file(mc, Kind.PROCESSORS, ROT, -1, null))
                .then(run(() -> editor(mc).setValue("processors.0.integrity", "0.5")))
                .then(save(mc, "saved", "AFTER_REOPEN"))
                .then(run(StructureStatusScenario::loseTheMod))
                .then(run(() -> editor(mc).showView("map")))
                .then(until(() -> editor(mc).loaded(), 1200))
                .then(settle(20, 400))
                .then(shoot("st04_map_waiting"))
                .then(close(mc))
                .then(StructureReopenScenario.closeAndOpen(mc, new ArrayList<>()))
                .then(until(FoundIn::ready, 6000))
                .then(open(mc, "pillager_outpost"))
                .then(file(mc, Kind.BIOMES, BIOMES, -1, null))
                .then(check(() -> editor(mc).stands().equals("IN_USE"), () -> "opened again, the biomes stand as " + editor(mc).stands()))
                .then(file(mc, Kind.PROCESSORS, ROT, -1, null))
                .then(check(() -> editor(mc).stands().equals("LEFT_OUT"), () -> "with its mod gone, the processors stand as " + editor(mc).stands()))
                .then(bothSizes(mc, "st05_left_out"))
                .then(run(() -> editor(mc).showView("map")))
                .then(until(() -> editor(mc).loaded(), 1200))
                .then(settle(20, 400))
                .then(shoot("st06_map_left_out"))
                // Which structures use a file is known once their pools have been read.
                .then(until(() -> editor(mc).allListed(), 4000))
                .then(check(() -> editor(mc).allListed(), () -> "the outpost's pools were never read"))
                .then(close(mc))
                .then(pressBrowserKey())
                .then(until(() -> Screens.browser(mc) != null && Screens.browser(mc).idle(), 600))
                .then(moveTo(() -> Screens.browser(mc).button("tools"), 10))
                .then(click())
                .then(until(() -> Screens.tools(mc) != null && Screens.tools(mc).loaded(), 1200))
                .then(run(() -> Screens.tools(mc).pickFor("overview", "file:pool:" + LONELY)))
                .then(settle(20, 400))
                .then(bothSizes(mc, "st08_used_by_nothing"))
                .then(moveTo(() -> EditReview.labelled(mc.screen, Component.translatable(FILES + "delete_edit").getString()), 12))
                .then(click())
                .then(until(() -> !StructureFiles.has(Kind.POOL, Ids.parse(LONELY)), 400))
                .then(check(() -> !StructureFiles.has(Kind.POOL, Ids.parse(LONELY)), () -> "the edit no structure uses wasn't deleted"))
                .then(run(() -> Screens.tools(mc).pickFor("overview", "file:processors:" + ROT)))
                .then(settle(20, 400))
                .then(bothSizes(mc, "st07_needs_a_look"))
                .then(moveTo(() -> EditReview.labelled(mc.screen, openLabel()), 12))
                .then(click())
                .then(until(() -> editor(mc) != null && editor(mc).loaded(), 1200))
                .then(check(() -> editor(mc) != null && editor(mc).openId().equals(ROT), () -> "Edit files opened " + (editor(mc) == null ? mc.screen : editor(mc).openId())))
                // Left as it was found, for the checks after this one.
                .then(remove(mc, Kind.PROCESSORS, ROT))
                .then(remove(mc, Kind.BIOMES, BIOMES))
                .then(run(() -> {
                    editor(mc).discard();
                    mc.setScreen(null);
                    ThumbnailScenario.setScale(mc, scale[0]);
                }));
        return d;
    }

    private static String openLabel() {
        return Component.translatable("screen.justenoughstructures.files.open").getString();
    }

    private static Director.Action save(Minecraft mc, String said, String stands) {
        return chain(run(() -> editor(mc).saveNow()),
                until(() -> !editor(mc).unsaved() && editor(mc).stands().equals(stands), 400),
                check(() -> editor(mc).said().equals(FILES + said) && editor(mc).stands().equals(stands),
                        () -> "saving said " + editor(mc).said() + ", and the file stands as " + editor(mc).stands()),
                settle(20, 400));
    }

    static Director.Action remove(Minecraft mc, Kind kind, String id) {
        return chain(file(mc, kind, id, -1, null), run(() -> editor(mc).removeNow()),
                until(() -> editor(mc).said().endsWith("removed"), 400),
                check(() -> editor(mc).said().endsWith("removed"), () -> "removing the edit said " + editor(mc).said()));
    }

    /** A picture at GUI scale 2, and one as in a small window. */
    static Director.Action bothSizes(Minecraft mc, String name) {
        return chain(shoot(name), run(() -> ThumbnailScenario.setScale(mc, SMALL)), settle(20, 400), shoot(name + "_small"),
                run(() -> ThumbnailScenario.setScale(mc, 2)), settle(10, 400));
    }

    /** As if the processors, and a pool no structure uses, had been edited with a mod that's been taken out since. */
    private static void loseTheMod() {
        Path meta = JesPack.folder().resolve("overrides.json");
        try {
            JsonObject kept = JsonParser.parseString(Files.readString(meta)).getAsJsonObject();
            JsonObject entry = kept.getAsJsonObject("worldgen/processor_list|" + ROT);
            entry.add("mods", JsonParser.parseString("[\"some_mod\"]"));
            entry.add("mod_names", JsonParser.parseString("{\"some_mod\": \"Some Mod\"}"));
            JsonObject lonely = entry.deepCopy();
            lonely.addProperty("base", "none");
            kept.add("worldgen/template_pool|" + LONELY, lonely);
            Path pool = JesPack.folder().resolve("data/minecraft/worldgen/template_pool/outpost_lonely.json");
            Files.createDirectories(pool.getParent());
            Files.writeString(pool, "{\"fallback\": \"minecraft:empty\", \"elements\": []}");
            Files.writeString(meta, kept.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
