package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.chain;
import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.settle;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.client.screen.StructureEditorScreen;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;

/**
 * The editor for the files that make up a structure, on the Pillager Outpost: each kind of file as a form,
 * the JSON and the map, a pool's weight changed, undone, changed again and saved, what changed against the
 * mod's file, and the edit removed. Then a village, whose map is a big one and whose files are shared.
 */
final class StructureEditorScenario {
    private static final String FILES = "screen.justenoughstructures.files.";
    private static final String FEATURES = "minecraft:pillager_outpost/features";
    private static final String WEIGHT = "elements.0.weight";

    private StructureEditorScenario() {
    }

    static Director build(Minecraft mc) {
        String[] before = new String[1];
        Director d = new Director(mc);
        d.then(until(FoundIn::ready, 6000))
                .then(open(mc, "pillager_outpost"))
                .then(shoot("se01_structure"))
                .then(file(mc, Kind.BIOMES, "minecraft:has_structure/pillager_outpost", -1, "se02_biomes"))
                .then(file(mc, Kind.SET, "minecraft:pillager_outposts", -1, "se03_placement"))
                .then(file(mc, Kind.POOL, FEATURES, -1, "se04_pool"))
                .then(file(mc, Kind.POOL, FEATURES, 1, "se05_piece"))
                .then(file(mc, Kind.PROCESSORS, "minecraft:outpost_rot", 0, "se06_processor"))
                .then(file(mc, Kind.PROCESSORS, "minecraft:zombie_plains", 0, "se07_rules"))
                // A weight changed, undone and changed again, then saved.
                .then(file(mc, Kind.POOL, FEATURES, -1, null))
                .then(run(() -> {
                    before[0] = editor(mc).value(WEIGHT);
                    editor(mc).setValue(WEIGHT, "9");
                }))
                .then(check(() -> editor(mc).unsaved(), () -> "a changed weight didn't count as unsaved"))
                .then(run(() -> editor(mc).undoNow()))
                .then(check(() -> editor(mc).value(WEIGHT).equals(before[0]), () -> "undo left the weight at " + editor(mc).value(WEIGHT)))
                .then(run(() -> editor(mc).setValue(WEIGHT, "9")))
                .then(settle(10, 400))
                .then(shoot("se08_changed"))
                .then(run(() -> editor(mc).changesNow()))
                .then(settle(20, 400))
                .then(shoot("se09_changes"))
                .then(run(() -> mc.screen.onClose()))
                .then(until(() -> mc.screen instanceof StructureEditorScreen, 60))
                .then(moveTo(() -> button(mc, "screen.justenoughstructures.editor.save"), 12))
                .then(click())
                .then(until(() -> !editor(mc).unsaved() && !editor(mc).said().isEmpty(), 400))
                .then(check(() -> editor(mc).said().equals(FILES + "saved"), () -> "saving said " + editor(mc).said()))
                .then(settle(20, 400))
                .then(shoot("se10_saved"))
                // What the game can't load is refused, and stays unsaved.
                .then(run(() -> {
                    editor(mc).setValue("fallback", "\"minecraft:no_such_pool\"");
                    editor(mc).saveNow();
                }))
                .then(until(() -> editor(mc).said().equals(FILES + "missing"), 400))
                .then(check(() -> editor(mc).said().equals(FILES + "missing") && editor(mc).unsaved(), () -> "saving a pool that names a missing one said " + editor(mc).said()))
                .then(shoot("se11_refused"))
                .then(run(() -> editor(mc).undoNow()))
                .then(check(() -> !editor(mc).unsaved(), () -> "undoing back to what's saved still counts as unsaved"))
                .then(moveTo(() -> button(mc, "screen.justenoughstructures.editor.json"), 12))
                .then(click())
                .then(settle(20, 400))
                .then(shoot("se12_json"))
                // In a new world with many mods, the pools are read a while after the player joins.
                .then(until(() -> editor(mc).allListed(), 4000))
                .then(check(() -> editor(mc).allListed(), () -> "the outpost's pools were never read"))
                .then(moveTo(() -> button(mc, FILES + "map"), 12))
                .then(click())
                .then(until(() -> editor(mc).loaded(), 600))
                .then(settle(20, 400))
                .then(shoot("se13_map"))
                .then(file(mc, Kind.POOL, FEATURES, -1, null))
                .then(run(() -> editor(mc).removeNow()))
                .then(until(() -> editor(mc).said().equals(FILES + "removed") && editor(mc).value(WEIGHT).equals(before[0]), 400))
                .then(check(() -> editor(mc).value(WEIGHT).equals(before[0]), () -> "removing the edit left the weight at " + editor(mc).value(WEIGHT)))
                .then(close(mc))
                .then(open(mc, "village_plains"))
                .then(until(() -> editor(mc).allListed(), 4000))
                .then(file(mc, Kind.POOL, "minecraft:village/plains/houses", -1, "se14_village_pool"))
                .then(run(() -> editor(mc).showView("map")))
                .then(until(() -> editor(mc).loaded(), 1200))
                .then(settle(20, 400))
                .then(shoot("se15_village_map"))
                .then(close(mc));
        return d;
    }

    /** Opens the editor by itself. The list is asked for first, as by the browser, since only who has is told of a /reload. */
    static Director.Action open(Minecraft mc, String structure) {
        return chain(run(() -> {
                    ClientRequests.catalog();
                    mc.setScreen(new StructureEditorScreen(null, Ids.parse(structure)));
                }),
                until(() -> editor(mc) != null && editor(mc).loaded(), 1200),
                check(() -> editor(mc).loaded(), () -> "the files of " + structure + " never came"),
                settle(20, 400));
    }

    static Director.Action file(Minecraft mc, Kind kind, String id, int part, String shot) {
        return chain(run(() -> editor(mc).pickFile(kind, id, part)),
                until(() -> editor(mc).loaded(), 400),
                check(() -> editor(mc).loaded(), () -> id + " never came"),
                settle(15, 400),
                shot == null ? pause(1) : shoot(shot));
    }

    static Director.Action close(Minecraft mc) {
        return chain(run(() -> {
            editor(mc).discard();
            editor(mc).onClose();
        }), until(() -> mc.screen == null, 100));
    }

    static StructureEditorScreen editor(Minecraft mc) {
        return mc.screen instanceof StructureEditorScreen editor ? editor : null;
    }

    static int[] button(Minecraft mc, String key) {
        String label = Component.translatable(key).getString();
        for (GuiEventListener child : mc.screen.children()) {
            if (child instanceof AbstractWidget w && w.getMessage().getString().equals(label)) {
                return new int[]{w.getX() + w.getWidth() / 2, w.getY() + w.getHeight() / 2};
            }
        }
        throw new IllegalStateException("No " + label + " button on " + mc.screen);
    }
}
