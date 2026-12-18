package com.finndog.justenoughstructures.gametest.scripted;

import com.mojang.blaze3d.platform.InputConstants;
import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Director.wheel;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.editor;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.tools;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.screen.JesScreen;
import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

/**
 * Saving from Pack tools: notes for players on the igloo, its loot kept a secret, then the igloo
 * hidden from the browser, each seen as players would, and the server's settings checked for each hide,
 * the whole of Minecraft too by its header. Everything is put back at the end.
 */
final class PackToolsEditsScenario {
    private static final ResourceLocation IGLOO = Ids.parse("igloo");

    private PackToolsEditsScenario() {
    }

    static Director build(Minecraft mc) {
        JesScreen.startOn(Ids.parse("igloo"));
        Director d = new Director(mc);
        d.then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(until(() -> browser(mc).idle(), 600))
                .then(run(() -> browser(mc).setSpin(false)))
                .then(moveTo(() -> browser(mc).button("tools"), 10))
                .then(click())
                .then(until(() -> tools(mc) != null && tools(mc).loaded(), 200))
                .then(run(() -> tools(mc).pickFor("structures", "minecraft:igloo")))
                .then(pause(10))
                .then(run(() -> tools(mc).typeNotes("Bring a pickaxe: the basement is under the carpet.")))
                .then(pause(10))
                .then(shoot("e01_notes_typed"))
                .then(moveTo(() -> at(mc, "Save notes"), 10))
                .then(click())
                .then(pause(30))
                .then(moveTo(() -> at(mc, "Keep where its loot is a secret"), 10))
                .then(click())
                .then(pause(30))
                .then(shoot("e02_saved"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> browser(mc) != null && browser(mc).idle(), 600))
                .then(run(() -> browser(mc).showInfoTab()))
                .then(pause(30))
                .then(shoot("e03_players_see_notes"))
                .then(moveTo(() -> browser(mc).button("tools"), 10))
                .then(click())
                .then(until(() -> tools(mc) != null && tools(mc).loaded(), 200))
                .then(run(() -> tools(mc).pickFor("structures", "minecraft:igloo")))
                .then(pause(10))
                .then(moveTo(() -> at(mc, "Shown in the browser"), 10))
                .then(click())
                .then(until(() -> ServerConfig.get().hides(IGLOO), 100))
                .then(run(() -> expect(ServerConfig.get().hiddenStructures().contains(IGLOO), "the igloo's hide didn't reach the server's settings")))
                .then(pause(30))
                .then(shoot("e04_hidden"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> browser(mc) != null && browser(mc).idle(), 600))
                .then(pause(30))
                .then(shoot("e05_browser_without_igloo"))
                // Put it all back.
                .then(moveTo(() -> browser(mc).button("tools"), 10))
                .then(click())
                .then(until(() -> tools(mc) != null && tools(mc).loaded(), 200))
                .then(run(() -> tools(mc).pickFor("structures", "minecraft:igloo")))
                .then(pause(10))
                .then(moveTo(() -> at(mc, "Shown in the browser"), 10))
                .then(click())
                .then(until(() -> !ServerConfig.get().hides(IGLOO), 100))
                .then(run(() -> expect(!ServerConfig.get().hides(IGLOO), "showing the igloo again didn't reach the server's settings")))
                // The whole of Minecraft hidden by its header's toggle, then shown again. Picking the igloo scrolled the
                // list to it, and with enough structures above it the header is out of sight: back to the top first.
                .then(moveTo(() -> listBar(mc), 10))
                .then(wheel(100))
                .then(until(() -> tools(mc).buttonAt(StructureNames.mod("minecraft")) != null, 40))
                .then(run(() -> expect(tools(mc).buttonAt(StructureNames.mod("minecraft")) != null, "Minecraft's header isn't in sight at the top of the list")))
                .then(moveTo(() -> at(mc, StructureNames.mod("minecraft")), 10))
                .then(click())
                .then(until(() -> ServerConfig.get().hiddenMods().contains("minecraft"), 100))
                .then(run(() -> expect(ServerConfig.get().hiddenMods().contains("minecraft"), "hiding Minecraft by its header didn't reach the server's settings")))
                .then(pause(20))
                .then(shoot("e05b_mod_hidden"))
                .then(moveTo(() -> at(mc, StructureNames.mod("minecraft")), 10))
                .then(click())
                .then(until(() -> !ServerConfig.get().hiddenMods().contains("minecraft"), 100))
                .then(run(() -> expect(!ServerConfig.get().hiddenMods().contains("minecraft"), "showing Minecraft again didn't reach the server's settings")))
                .then(pause(30))
                .then(moveTo(() -> at(mc, "Keep where its loot is a secret"), 10))
                .then(click())
                .then(pause(30))
                .then(run(() -> tools(mc).typeNotes("")))
                .then(pause(5))
                .then(moveTo(() -> at(mc, "Save notes"), 10))
                .then(click())
                .then(pause(30))
                .then(shoot("e06_put_back"))
                // A new loot table started as a copy of the igloo chest's, which is left as it is.
                .then(run(() -> tools(mc).pickFor("loot", "minecraft:chests/igloo_chest")))
                .then(pause(20))
                .then(shoot("e07_loot_table_picked"))
                .then(moveTo(() -> at(mc, "Copy as new"), 10))
                .then(click())
                .then(until(() -> editor(mc) != null && editor(mc).loaded(), 100))
                .then(pause(40))
                .then(run(() -> checkCopy(mc)))
                .then(shoot("e08_copy_as_new"));
        return d;
    }

    /** Checks the editor opened a copy of the igloo chest's table, under a new id and without its random_sequence. */
    private static void checkCopy(Minecraft mc) {
        String id = String.valueOf(Reflect.get(editor(mc), "tableId"));
        if (!id.equals("justenoughstructures:chests/igloo_chest_copy")) {
            throw new IllegalStateException("The copy was offered the id " + id);
        }
        JsonObject copy = JsonParser.parseString(editor(mc).draftText()).getAsJsonObject();
        if (copy.has("random_sequence") || !copy.toString().contains("minecraft:golden_apple")) {
            throw new IllegalStateException("The copy doesn't start as the igloo chest's table without its sequence: " + copy);
        }
    }

    private static void expect(boolean ok, String problem) {
        if (!ok) {
            throw new IllegalStateException(problem);
        }
    }

    /** A point on the structure list's scroll bar, the first one drawn, where the wheel scrolls the list. */
    private static int[] listBar(Minecraft mc) {
        int[] bar = tools(mc).scrollBar(0, 0.5f);
        return bar != null ? bar : new int[]{0, 0};
    }

    private static int[] at(Minecraft mc, String label) {
        int[] at = tools(mc) == null ? null : tools(mc).buttonAt(label);
        return at == null ? new int[]{0, 0} : at;
    }
}
