package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.chain;
import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.settle;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.button;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.close;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.editor;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.file;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.open;
import static com.finndog.justenoughstructures.gametest.scripted.StructureStatusScenario.bothSizes;
import static com.finndog.justenoughstructures.gametest.scripted.StructureStatusScenario.remove;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.StructureFileList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * What the file editor does when something's wrong: an empty box and a misspelt block each told in plain
 * words with the box in red, some files saved and one not, and values of the wrong kind changed from their
 * lists without a crash. Then a shared pool copied with what's typed in it, and what Pack tools makes of it
 * all: the counts, Your edits, and a search that leaves the picked structure out.
 */
final class StructureMistakesScenario {
    private static final String FILES = "screen.justenoughstructures.files.";
    private static final String OUTPOST = "minecraft:pillager_outpost";
    private static final String PLACEMENT = "minecraft:pillager_outposts";
    private static final String FEATURES = "minecraft:pillager_outpost/features";
    private static final String BIOMES = "minecraft:has_structure/pillager_outpost";
    private static final String ROT = "minecraft:outpost_rot";
    private static final String GOLEMS = "minecraft:village/common/iron_golem";
    //? if >=26.3 {
    /*private static final String MISSPELT = "\"gold block\"";
    *///?} else {
    private static final String MISSPELT = "{\"Name\": \"gold block\"}";
    //?}
    //? if >=1.21 {
    /*private static final boolean COPIES = true;
    *///?} else {
    private static final boolean COPIES = false;
    //?}

    private StructureMistakesScenario() {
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
                .then(file(mc, Kind.SET, PLACEMENT, -1, null))
                .then(run(() -> editor(mc).setValue("placement.spacing", "\"\"")))
                .then(refused(mc, "field_empty", "placement.spacing"))
                .then(bothSizes(mc, "sm01_empty_box"))
                .then(run(() -> editor(mc).undoNow()))
                .then(check(() -> editor(mc).marked().isEmpty() && !editor(mc).unsaved(), () -> "undone, " + editor(mc).marked() + " is still in red"))
                .then(file(mc, Kind.PROCESSORS, ROT, -1, null))
                .then(run(() -> editor(mc).setValue("processors.1", "{\"processor_type\": \"minecraft:rule\", \"rules\": [{\"input_predicate\": "
                        + "{\"predicate_type\": \"minecraft:block_match\", \"block\": \"minecraft:stone\"}, \"location_predicate\": "
                        + "{\"predicate_type\": \"minecraft:always_true\"}, \"output_state\": " + MISSPELT + "}]}")))
                .then(refused(mc, "bad_block", "processors.1.rules.0.output_state"))
                .then(check(() -> editor(mc).fieldAt("processors.1.rules.0.output_state") != null, () -> "the processor with the misspelt block wasn't opened"))
                .then(bothSizes(mc, "sm02_misspelt_block"))
                .then(run(() -> editor(mc).undoNow()))
                // The biomes save first, and the placement then can't.
                .then(file(mc, Kind.BIOMES, BIOMES, -1, null))
                .then(run(() -> editor(mc).setValue("values", "[\"minecraft:desert\", \"minecraft:plains\"]")))
                .then(file(mc, Kind.SET, PLACEMENT, -1, null))
                .then(run(() -> editor(mc).setValue("placement.separation", "99")))
                .then(refused(mc, "saved_some", "placement.spacing"))
                .then(bothSizes(mc, "sm03_half_saved"))
                .then(run(() -> editor(mc).undoNow()))
                .then(check(() -> !editor(mc).unsaved(), () -> "the biomes that were saved still count as unsaved"))
                // Values of the wrong kind, changed from the lists beside them.
                .then(file(mc, Kind.STRUCTURE, OUTPOST, -1, null))
                .then(run(() -> editor(mc).setValue("start_height", "{\"absolute\": \"high\"}")))
                .then(settle(10, 400))
                .then(shoot("sm04_wrong_kind"))
                .then(choose(mc, "start_height", "below_top"))
                .then(check(() -> editor(mc).value("start_height").equals("{\"below_top\":0}"), () -> "the height became " + editor(mc).value("start_height")))
                .then(run(() -> editor(mc).undoNow()))
                .then(run(() -> editor(mc).undoNow()))
                .then(file(mc, Kind.POOL, FEATURES, 0, null))
                .then(run(() -> editor(mc).setValue("elements.0.element", "\"odd\"")))
                .then(settle(10, 400))
                .then(choose(mc, "elements.0.element.element_type", "minecraft:single_pool_element"))
                .then(check(() -> editor(mc).value("elements.0.element").contains("single_pool_element"), () -> "the piece became " + editor(mc).value("elements.0.element")))
                .then(run(() -> editor(mc).discard()))
                .then(close(mc));
        if (COPIES) {
            String[] before = new String[1];
            d.then(open(mc, "village_plains"))
                    .then(until(() -> editor(mc).allListed(), 4000))
                    .then(file(mc, Kind.POOL, GOLEMS, -1, null))
                    .then(run(() -> {
                        before[0] = editor(mc).value("elements.0.weight");
                        editor(mc).setValue("elements.0.weight", "7");
                    }))
                    .then(settle(10, 400))
                    .then(shoot("sm05_shared_changed"))
                    .then(moveTo(() -> EditReview.labelled(mc.screen, Component.translatable(FILES + "copy").getString()), 12))
                    .then(click())
                    .then(until(() -> editor(mc).said().equals(FILES + "copied") && editor(mc).loaded(), 600))
                    .then(check(() -> editor(mc).openId().contains("/-/") && editor(mc).value("elements.0.weight").equals("7"),
                            () -> "the copy is " + editor(mc).openId() + " with a weight of " + editor(mc).value("elements.0.weight") + ", and the bar says " + editor(mc).said()))
                    .then(settle(20, 400))
                    .then(bothSizes(mc, "sm06_copied"))
                    .then(file(mc, Kind.POOL, GOLEMS, -1, null))
                    .then(check(() -> editor(mc).value("elements.0.weight").equals(before[0]) && !editor(mc).unsaved(),
                            () -> "the shared pool was left with a weight of " + editor(mc).value("elements.0.weight")))
                    .then(close(mc));
        }
        d.then(open(mc, "pillager_outpost"))
                .then(file(mc, Kind.PROCESSORS, ROT, -1, null))
                .then(run(() -> {
                    editor(mc).setValue("processors.0.integrity", "0.5");
                    editor(mc).saveNow();
                }))
                .then(until(() -> !editor(mc).unsaved() && !editor(mc).said().isEmpty(), 400))
                .then(close(mc))
                .then(pressBrowserKey())
                .then(until(() -> Screens.browser(mc) != null && Screens.browser(mc).idle(), 600))
                .then(moveTo(() -> Screens.browser(mc).button("tools"), 10))
                .then(click())
                .then(until(() -> Screens.tools(mc) != null && Screens.tools(mc).loaded(), 1200))
                .then(settle(30, 400))
                .then(until(() -> tools(mc).scanned(), 3000))
                .then(check(() -> tools(mc).scanned(), () -> "the structures were never all read"))
                // As before they were: it isn't known that the outpost uses its edited processor list, so that can't be deleted here.
                .then(run(() -> {
                    forgetUsers(mc);
                    Screens.tools(mc).pickFor("overview", "files:" + ROT);
                }))
                .then(settle(20, 400))
                .then(check(() -> tools(mc).files().stream().anyMatch(tools(mc)::mayBeUsed), () -> "the list was asked for again too soon"))
                .then(check(() -> Screens.tools(mc).buttonAt(Component.translatable(FILES + "delete_edit").getString()) == null,
                        () -> "an edit that may be used can be deleted from Pack tools"))
                .then(bothSizes(mc, "sm09_still_reading"))
                // With Pack tools left open, it asks again and lists it under the outpost.
                .then(run(() -> Reflect.set(mc.screen, "sinceAsked", 0)))
                .then(until(() -> tools(mc).scanned(), 400))
                .then(check(() -> tools(mc).scanned() && tools(mc).files().stream().filter(file -> file.id().toString().equals(ROT))
                        .allMatch(file -> file.users().contains(Ids.parse(OUTPOST))), () -> "the processor list isn't listed under the outpost"))
                .then(run(() -> Screens.tools(mc).pickFor("overview", "files:" + OUTPOST)))
                .then(settle(20, 400))
                .then(bothSizes(mc, "sm07_your_edits"))
                .then(run(() -> Screens.tools(mc).pickFor("structures", OUTPOST)))
                .then(settle(20, 400))
                .then(check(() -> Screens.tools(mc).buttonAt(editFiles()) != null, () -> "the picked structure has no Edit files button"))
                .then(run(() -> Screens.tools(mc).typeSearch("village")))
                .then(settle(20, 400))
                .then(check(() -> Screens.tools(mc).buttonAt(editFiles()) == null, () -> "a structure the search leaves out is still shown beside it"))
                .then(bothSizes(mc, "sm08_search_leaves_out"))
                .then(run(() -> Screens.tools(mc).typeSearch("outpost")))
                .then(settle(20, 400))
                .then(check(() -> Screens.tools(mc).buttonAt(editFiles()) != null, () -> "the picked structure didn't come back with the search"))
                .then(run(() -> mc.setScreen(null)));
        if (COPIES) {
            // The structure names its copy, so that goes first.
            d.then(open(mc, "village_plains"))
                    .then(remove(mc, Kind.STRUCTURE, "minecraft:village_plains"))
                    .then(remove(mc, Kind.POOL, "minecraft:jes/minecraft/village_plains/-/village/common/iron_golem"))
                    .then(close(mc));
        }
        d.then(open(mc, "pillager_outpost"))
                .then(remove(mc, Kind.PROCESSORS, ROT))
                .then(remove(mc, Kind.BIOMES, BIOMES))
                .then(close(mc))
                .then(run(() -> ThumbnailScenario.setScale(mc, scale[0])));
        return d;
    }

    private static PackToolsState tools(Minecraft mc) {
        return (PackToolsState) Reflect.get(mc.screen, "state");
    }

    /** Gives Pack tools what the server sends before it has read any structure's pools, and keeps it from asking again for now. */
    private static void forgetUsers(Minecraft mc) {
        PackToolsState now = tools(mc);
        List<StructureFileList.Row> files = now.files().stream().map(file -> file.kind() != Kind.PROCESSORS ? file
                : new StructureFileList.Row(file.kind(), file.id(), file.status(), file.standing(), file.copyable(), List.of())).toList();
        Reflect.set(mc.screen, "state", new PackToolsState(now.settings(), now.pending(), now.overrides(), now.patches(), now.spawners(), now.blocks(), now.mobs(),
                now.misfits(), now.pieceStructures(), now.structures(), now.hidden(), now.tables(), now.names(), files, false));
        ((Map<?, ?>) Reflect.get(mc.screen, "sections")).values().forEach(section -> Reflect.invoke(section, "stateChanged"));
        Reflect.set(mc.screen, "sinceAsked", -100000);
    }

    private static String editFiles() {
        return Component.translatable(FILES + "open").getString();
    }

    /** Saves with the button, which is refused with these words and the field at this place in red. */
    private static Director.Action refused(Minecraft mc, String said, String place) {
        return chain(moveTo(() -> button(mc, "screen.justenoughstructures.editor.save"), 12), click(),
                until(() -> editor(mc).said().equals(FILES + said), 400), settle(10, 400),
                check(() -> editor(mc).said().equals(FILES + said) && editor(mc).marked().startsWith(place) && editor(mc).outlined() && editor(mc).unsaved(),
                        () -> "saving said " + editor(mc).said() + " with " + editor(mc).marked() + (editor(mc).outlined() ? " in red" : " not in red")));
    }

    private static Director.Action choose(Minecraft mc, String path, String option) {
        return chain(moveTo(() -> editor(mc).fieldAt(path), 12), click(), pause(5), moveTo(() -> editor(mc).optionAt(option), 12), click(), settle(10, 400));
    }
}
