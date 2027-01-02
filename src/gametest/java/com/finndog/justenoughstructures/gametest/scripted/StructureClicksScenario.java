package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.chain;
import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.dragBy;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.settle;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.type;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Director.wheel;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.button;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.close;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.editor;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.file;
import static com.finndog.justenoughstructures.gametest.scripted.StructureEditorScenario.open;

import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.overrides.JesPack;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;

/**
 * The file editor used by mouse and keyboard alone: the list and its search, each sort of field in the form,
 * undo and redo, the JSON view, the map, every button in the bar, and the questions before changes are lost.
 */
final class StructureClicksScenario {
    private static final String FILES = "screen.justenoughstructures.files.";
    private static final String EDITOR = "screen.justenoughstructures.editor.";
    private static final String OUTPOST = "minecraft:pillager_outpost";
    private static final String PLACEMENT = "minecraft:pillager_outposts";
    private static final String FEATURES = "minecraft:pillager_outpost/features";
    private static final String BIOMES = "minecraft:has_structure/pillager_outpost";
    private static final String WEIGHT = "elements.0.weight";
    private static final String SPACING = "placement.spacing";

    private StructureClicksScenario() {
    }

    /** Typing and choosing: the list, the form and the JSON view. */
    static Director fields(Minecraft mc) {
        String[] was = new String[1];
        return scene(mc, d -> {
            pool(mc, d, was);
            fields(mc, d, was);
            json(mc, d);
        });
    }

    /** Getting around: the map, the bar, leaving, a long list and an older server. Apart, as a slow game runs out of time for both. */
    static Director around(Minecraft mc) {
        return scene(mc, d -> {
            map(mc, d);
            bar(mc, d);
            leaving(mc, d);
            longList(mc, d);
            olderServer(mc, d);
        });
    }

    private static Director scene(Minecraft mc, Consumer<Director> parts) {
        int[] scale = new int[1];
        Director d = new Director(mc);
        d.then(until(FoundIn::ready, 6000))
                .then(run(() -> {
                    scale[0] = mc.options.guiScale().get();
                    ThumbnailScenario.setScale(mc, 2);
                }))
                .then(open(mc, "pillager_outpost"))
                .then(until(() -> editor(mc).allListed(), 4000));
        parts.accept(d);
        d.then(run(() -> {
            mc.setScreen(null);
            ThumbnailScenario.setScale(mc, scale[0]);
        }));
        return d;
    }

    /** A pool from the list, its weight typed, undone and redone, its pieces, and the pool it falls back on picked from what's suggested. */
    private static void pool(Minecraft mc, Director d, String[] was) {
        d.then(press(mc, () -> named(mc, "Features")))
                .then(until(() -> editor(mc).loaded(), 400))
                .then(expect(() -> editor(mc).openId().equals(FEATURES), () -> "the list opened " + editor(mc).openId()))
                .then(run(() -> was[0] = editor(mc).value(WEIGHT)))
                .then(typeIn(mc, WEIGHT, "9"))
                .then(expect(() -> editor(mc).value(WEIGHT).equals("9") && editor(mc).unsaved(), () -> "typing 9 left the weight at " + editor(mc).value(WEIGHT)))
                .then(press(mc, () -> EditReview.widget(mc.screen, "undoButton")))
                .then(expect(() -> editor(mc).value(WEIGHT).equals(was[0]), () -> "undo left the weight at " + editor(mc).value(WEIGHT)))
                .then(press(mc, () -> EditReview.widget(mc.screen, "redoButton")))
                .then(expect(() -> editor(mc).value(WEIGHT).equals("9"), () -> "redo left the weight at " + editor(mc).value(WEIGHT)))
                // What's typed is dropped with Escape.
                .then(press(mc, () -> editor(mc).fieldAt(WEIGHT)))
                .then(type("4", 2))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(pause(5))
                .then(expect(() -> editor(mc) != null && editor(mc).value(WEIGHT).equals("9"), () -> "Escape didn't drop what was typed"))
                // A piece from its name in the form, another from the list, and back to all of them.
                .then(press(mc, () -> mapped(mc, "Tent")))
                .then(expect(() -> onlyPiece(mc) >= 0, () -> "a piece's name didn't open it"))
                .then(press(mc, () -> named(mc, "Feature Logs")))
                .then(expect(() -> editor(mc).fieldAt("elements." + onlyPiece(mc) + ".element.location") != null && editor(mc).value("elements." + onlyPiece(mc)).contains("feature_logs"),
                        () -> "the list opened piece " + onlyPiece(mc)))
                .then(shoot("sk01_piece"))
                .then(press(mc, () -> labelled(mc, FILES + "all_pieces")))
                .then(expect(() -> editor(mc).fieldAt("fallback") != null, () -> "the pool didn't come back"))
                .then(run(() -> was[0] = String.valueOf(editor(mc).value("elements").length())))
                .then(press(mc, () -> beside(mc, WEIGHT)))
                .then(expect(() -> editor(mc).value("elements").length() < Integer.parseInt(was[0]), () -> "the piece wasn't taken out"))
                .then(press(mc, () -> labelled(mc, EDITOR + "add")))
                .then(expect(() -> onlyPiece(mc) >= 0, () -> "a new piece wasn't opened"))
                .then(press(mc, () -> labelled(mc, FILES + "all_pieces")))
                .then(press(mc, () -> editor(mc).fieldAt("fallback")))
                .then(type("pillager_outpost/base", 2))
                .then(settle(10, 400))
                .then(shoot("sk02_suggestions"))
                .then(pressKey(InputConstants.KEY_DOWN))
                .then(pressKey(InputConstants.KEY_UP))
                .then(pressKey(InputConstants.KEY_RETURN))
                .then(pause(5))
                .then(expect(() -> editor(mc).value("fallback").contains("minecraft:pillager_outpost/base_plates"), () -> "picking what's suggested gave " + editor(mc).value("fallback")))
                .then(press(mc, () -> labelled(mc, EDITOR + "open_table")))
                .then(until(() -> editor(mc).loaded(), 400))
                .then(expect(() -> editor(mc).openId().endsWith("base_plates"), () -> "the link opened " + editor(mc).openId()))
                .then(run(() -> editor(mc).discard()));
    }

    /** The other sorts of field: a tick box, a list to choose from, a number put back, a zone taken away and added, a biome added. */
    private static void fields(Minecraft mc, Director d, String[] was) {
        d.then(file(mc, Kind.STRUCTURE, OUTPOST, -1, null))
                .then(run(() -> was[0] = editor(mc).value("use_expansion_hack")))
                .then(press(mc, () -> tickBox(mc)))
                .then(expect(() -> !editor(mc).value("use_expansion_hack").equals(was[0]), () -> "the tick box left it at " + was[0]))
                .then(press(mc, () -> editor(mc).fieldAt("terrain_adaptation")))
                .then(pause(5))
                .then(press(mc, () -> editor(mc).optionAt("bury")))
                .then(expect(() -> editor(mc).value("terrain_adaptation").equals("\"bury\""), () -> "choosing bury gave " + editor(mc).value("terrain_adaptation")))
                // Escape closes an open list without choosing.
                .then(press(mc, () -> editor(mc).fieldAt("step")))
                .then(pause(5))
                .then(expect(() -> editor(mc).optionAt("lakes") != null, () -> "the steps to choose from didn't open"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(pause(5))
                .then(expect(() -> editor(mc) != null && editor(mc).optionAt("lakes") == null, () -> "Escape left the list open"))
                .then(press(mc, () -> EditReview.widget(mc.screen, "revertButton")))
                .then(expect(() -> !editor(mc).unsaved() && editor(mc).said().equals(FILES + "reverted"), () -> "reverting said " + editor(mc).said()))
                .then(file(mc, Kind.SET, PLACEMENT, -1, null))
                .then(run(() -> was[0] = editor(mc).value(SPACING)))
                .then(typeIn(mc, SPACING, "50"))
                .then(press(mc, () -> labelled(mc, FILES + "put_back")))
                .then(expect(() -> editor(mc).value(SPACING).equals(was[0]), () -> "Put back left " + editor(mc).value(SPACING)))
                .then(run(() -> was[0] = editor(mc).value("placement.exclusion_zone")))
                .then(press(mc, () -> labelled(mc, EDITOR + "remove")))
                .then(expect(() -> editor(mc).value("placement.exclusion_zone").equals("null"), () -> "the zone is still " + editor(mc).value("placement.exclusion_zone")))
                .then(press(mc, () -> labelled(mc, EDITOR + "add")))
                .then(expect(() -> editor(mc).value("placement.exclusion_zone").contains("other_set"), () -> "no zone was added"))
                .then(run(() -> editor(mc).discard()))
                .then(file(mc, Kind.BIOMES, BIOMES, -1, null))
                .then(run(() -> was[0] = editor(mc).value("values")))
                .then(press(mc, () -> labelled(mc, EDITOR + "add")))
                .then(settle(10, 400))
                .then(type("minecraft:swamp", 2))
                .then(pause(5))
                .then(pressKey(InputConstants.KEY_RETURN))
                .then(pause(5))
                .then(expect(() -> editor(mc).value("values").endsWith("\"minecraft:swamp\"]"), () -> "the biomes are " + editor(mc).value("values")))
                .then(shoot("sk03_biome_added"))
                .then(press(mc, () -> beside(mc, "values.0")))
                .then(expect(() -> !editor(mc).value("values").startsWith(was[0].substring(0, was[0].length() - 1)), () -> "the first biome wasn't taken out"))
                .then(run(() -> editor(mc).discard()));
    }

    /** JSON that doesn't read keeps the form away, and is only dropped once asked. */
    private static void json(Minecraft mc, Director d) {
        d.then(file(mc, Kind.PROCESSORS, "minecraft:outpost_rot", -1, null))
                .then(press(mc, () -> button(mc, EDITOR + "json")))
                .then(press(mc, () -> new int[]{mc.screen.width / 2 + 40, mc.screen.height / 2}))
                .then(type("}x", 2))
                .then(pause(5))
                .then(expect(() -> editor(mc).unsaved(), () -> "typing in the JSON changed nothing"))
                .then(press(mc, () -> button(mc, EDITOR + "form")))
                .then(expect(() -> editor(mc).said().equals(EDITOR + "fix_json") && editor(mc).unsaved(), () -> "with broken JSON, Form said " + editor(mc).said()))
                .then(shoot("sk04_broken_json"))
                .then(press(mc, () -> EditReview.widget(mc.screen, "revertButton")))
                .then(until(() -> mc.screen instanceof ConfirmScreen, 40))
                .then(settle(25, 400))
                .then(press(mc, () -> button(mc, "gui.no")))
                .then(expect(() -> editor(mc) != null && editor(mc).unsaved(), () -> "No dropped the JSON"))
                .then(press(mc, () -> EditReview.widget(mc.screen, "revertButton")))
                .then(until(() -> mc.screen instanceof ConfirmScreen, 40))
                .then(settle(25, 400))
                .then(press(mc, () -> button(mc, "gui.yes")))
                .then(expect(() -> editor(mc) != null && !editor(mc).unsaved() && editor(mc).said().equals(FILES + "reverted"), () -> "Yes left the JSON unsaved"));
    }

    /** A village's map, too big for a small window, moved by dragging and with the wheel, and a file opened from it. */
    private static void map(Minecraft mc, Director d) {
        int[][] at = new int[1][];
        d.then(close(mc))
                .then(open(mc, "village_plains"))
                .then(until(() -> editor(mc).allListed(), 4000))
                .then(run(() -> ThumbnailScenario.setScale(mc, 4)))
                .then(press(mc, () -> button(mc, FILES + "map")))
                .then(until(() -> editor(mc).loaded(), 1200))
                .then(settle(20, 400))
                .then(run(() -> at[0] = pan(mc)))
                .then(moveTo(() -> betweenFiles(mc), 10))
                // Away from its left edge, where it opens.
                .then(dragBy(-60, -40, 15))
                .then(pause(5))
                .then(expect(() -> moved(at[0], pan(mc)), () -> "dragging didn't move the map"))
                .then(moveTo(() -> betweenFiles(mc), 10))
                .then(dragBy(40, 30, 15))
                .then(expect(() -> String.valueOf(Reflect.get(mc.screen, "mode")).equals("MAP"), () -> "dragging opened a file"))
                .then(run(() -> at[0] = pan(mc)))
                .then(wheel(1))
                .then(pause(5))
                .then(wheel(2))
                .then(pause(5))
                .then(expect(() -> moved(at[0], pan(mc)), () -> "the wheel didn't move the map"))
                .then(shoot("sk05_map_moved"))
                .then(run(() -> ThumbnailScenario.setScale(mc, 2)))
                .then(press(mc, () -> button(mc, EDITOR + "form")))
                .then(press(mc, () -> button(mc, FILES + "map")))
                .then(until(() -> editor(mc).loaded(), 1200))
                .then(press(mc, () -> mapped(mc, "Town Centers")))
                .then(until(() -> editor(mc).loaded(), 400))
                .then(expect(() -> editor(mc).openId().endsWith("town_centers") && editor(mc).fieldAt("fallback") != null, () -> "the map opened " + editor(mc).openId()))
                .then(close(mc))
                .then(open(mc, "pillager_outpost"));
    }

    /** What the bar offers once the mod's file has changed: see the changes, merge, keep, or use the mod's. */
    private static void bar(Minecraft mc, Director d) {
        d.then(file(mc, Kind.POOL, FEATURES, -1, null))
                .then(typeIn(mc, WEIGHT, "9"))
                .then(press(mc, () -> button(mc, EDITOR + "save")))
                .then(until(() -> !editor(mc).unsaved() && !editor(mc).said().isEmpty(), 400))
                .then(expect(() -> editor(mc).said().equals(FILES + "saved"), () -> "saving said " + editor(mc).said()))
                .then(changedByTheMod(mc))
                .then(shoot("sk06_mod_changed"))
                .then(press(mc, () -> labelled(mc, EDITOR + "see_changes")))
                .then(expect(() -> mc.screen != null && mc.screen.getClass().getSimpleName().equals("DiffScreen"), () -> "See changes opened " + mc.screen))
                .then(press(mc, () -> button(mc, EDITOR + "back")))
                .then(expect(() -> editor(mc) != null, () -> "Back went to " + mc.screen))
                .then(press(mc, () -> labelled(mc, EDITOR + "merge")))
                .then(expect(() -> editor(mc).said().equals(EDITOR + "merged") && editor(mc).value(WEIGHT).equals("9"), () -> "merging said " + editor(mc).said()))
                .then(run(() -> editor(mc).discard()))
                .then(changedByTheMod(mc))
                .then(press(mc, () -> labelled(mc, EDITOR + "keep")))
                .then(until(() -> !editor(mc).said().isEmpty(), 400))
                .then(expect(() -> editor(mc).said().endsWith("override.kept") && editor(mc).value(WEIGHT).equals("9"), () -> "keeping it said " + editor(mc).said()))
                .then(changedByTheMod(mc))
                .then(press(mc, () -> labelled(mc, EDITOR + "use_mods")))
                .then(until(() -> !editor(mc).said().isEmpty() && !editor(mc).value(WEIGHT).equals("9"), 400))
                .then(expect(() -> editor(mc).said().equals(FILES + "removed") && !editor(mc).value(WEIGHT).equals("9"), () -> "using the mod's said " + editor(mc).said()))
                // A server that takes too long to answer.
                .then(run(() -> {
                    Reflect.set(mc.screen, "acting", true);
                    Reflect.set(mc.screen, "busyFor", 600);
                }))
                .then(until(() -> editor(mc).said().equals(FILES + "slow_reply"), 60))
                .then(expect(() -> editor(mc).said().equals(FILES + "slow_reply") && !(Boolean) Reflect.get(mc.screen, "acting"), () -> "with no answer, the bar says " + editor(mc).said()))
                .then(shoot("sk07_slow_reply"));
    }

    /** Leaving with something unsaved asks first, from Back and from Escape. */
    private static void leaving(Minecraft mc, Director d) {
        d.then(typeIn(mc, WEIGHT, "8"))
                .then(press(mc, () -> button(mc, EDITOR + "back")))
                .then(until(() -> mc.screen instanceof ConfirmScreen, 40))
                .then(settle(25, 400))
                .then(press(mc, () -> button(mc, "gui.no")))
                .then(expect(() -> editor(mc) != null && editor(mc).value(WEIGHT).equals("8"), () -> "No didn't go back to the editor"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> mc.screen instanceof ConfirmScreen, 40))
                .then(settle(25, 400))
                .then(press(mc, () -> button(mc, "gui.yes")))
                .then(until(() -> mc.screen == null, 60))
                .then(check(() -> mc.screen == null, () -> "Yes left " + mc.screen + " open"));
    }

    /** A village's long list: the wheel, its scroll bar, and the search. */
    private static void longList(Minecraft mc, Director d) {
        double[] at = new double[1];
        d.then(open(mc, "village_plains"))
                .then(until(() -> editor(mc).allListed(), 4000))
                .then(settle(20, 400))
                .then(run(() -> ThumbnailScenario.setScale(mc, 4)))
                .then(settle(20, 400))
                .then(moveTo(() -> new int[]{40, mc.screen.height / 2}, 10))
                .then(wheel(-3))
                .then(settle(10, 400))
                .then(expect(() -> listScroll(mc) > 0, () -> "the wheel didn't move the list"))
                .then(run(() -> at[0] = listScroll(mc)))
                .then(moveTo(() -> listBar(mc), 10))
                .then(dragBy(0, 40, 15))
                .then(pause(5))
                .then(expect(() -> listScroll(mc) > at[0], () -> "the scroll bar didn't move the list"))
                .then(shoot("sk08_list_scrolled"))
                .then(press(mc, () -> EditReview.widget(mc.screen, "search")))
                .then(type("streets", 2))
                .then(settle(10, 400))
                .then(expect(() -> listScroll(mc) == 0 && named(mc, "Streets") != null, () -> "the search didn't find the streets"))
                .then(shoot("sk09_list_searched"))
                .then(press(mc, () -> named(mc, "Streets")))
                .then(until(() -> editor(mc).loaded(), 400))
                .then(expect(() -> editor(mc).openId().endsWith("streets"), () -> "the search opened " + editor(mc).openId()))
                // The form scrolls too, and takes the box being typed in with it.
                .then(moveTo(() -> new int[]{mc.screen.width * 2 / 3, mc.screen.height / 2}, 10))
                .then(wheel(-3))
                .then(settle(10, 400))
                .then(expect(() -> editor(mc).fieldAt("fallback") == null || editor(mc).fieldAt("fallback")[1] < 60, () -> "the wheel didn't move the form"))
                .then(run(() -> ThumbnailScenario.setScale(mc, 2)))
                .then(settle(10, 400))
                .then(close(mc));
    }

    /** On a server whose JES has no editor, Edit files in Pack tools is greyed out and does nothing. */
    private static void olderServer(Minecraft mc, Director d) {
        String label = Component.translatable(FILES + "open").getString();
        int[] had = new int[1];
        d.then(pressBrowserKey())
                .then(until(() -> Screens.browser(mc) != null && Screens.browser(mc).idle(), 600))
                .then(moveTo(() -> Screens.browser(mc).button("tools"), 10))
                .then(click())
                .then(until(() -> Screens.tools(mc) != null && Screens.tools(mc).loaded(), 1200))
                .then(run(() -> Screens.tools(mc).pickFor("structures", OUTPOST)))
                .then(settle(20, 400))
                .then(check(() -> Screens.tools(mc).buttonAt(label) != null, () -> "Edit files can't be pressed"))
                .then(run(() -> had[0] = features(0)))
                .then(settle(10, 400))
                .then(check(() -> Screens.tools(mc).buttonAt(label) == null, () -> "Edit files can be pressed on an older server"))
                .then(moveTo(() -> EditReview.spots(mc.screen).stream().filter(spot -> label.equals(spot.label())).findFirst().orElseThrow().centre(), 10))
                .then(settle(10, 400))
                .then(shoot("sk10_older_server"))
                .then(click())
                .then(settle(10, 400))
                .then(check(() -> Screens.tools(mc) != null, () -> "the greyed button opened " + mc.screen))
                .then(run(() -> features(had[0])));
    }

    /** What the server said it can do, as if an older one had said {@code now}. Returns what it was. */
    private static int features(int now) {
        try {
            Field field = PackToolsRequests.class.getDeclaredField("features");
            field.setAccessible(true);
            int before = field.getInt(null);
            field.setInt(null, now);
            return before;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Opens the editor again on the saved pool, as if the mod had changed its file since the edit. */
    private static Director.Action changedByTheMod(Minecraft mc) {
        return chain(close(mc), run(() -> {
            Path meta = JesPack.folder().resolve("overrides.json");
            try {
                JsonObject kept = JsonParser.parseString(Files.readString(meta)).getAsJsonObject();
                kept.getAsJsonObject("worldgen/template_pool|" + FEATURES).addProperty("base", "0");
                Files.writeString(meta, kept.toString());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }), open(mc, "pillager_outpost"), file(mc, Kind.POOL, FEATURES, -1, null));
    }

    private static Director.Action press(Minecraft mc, Supplier<int[]> target) {
        return chain(settle(5, 400), moveTo(target, 10), click(), pause(5));
    }

    private static Director.Action expect(BooleanSupplier ok, Supplier<String> problem) {
        return chain(settle(5, 400), check(ok, problem));
    }

    /** Clicks a field, types over what it holds, and presses Enter. */
    private static Director.Action typeIn(Minecraft mc, String path, String text) {
        return chain(press(mc, () -> editor(mc).fieldAt(path)), type(text, 2), pressKey(InputConstants.KEY_RETURN));
    }

    private static int[] labelled(Minecraft mc, String key) {
        return EditReview.labelled(mc.screen, Component.translatable(key).getString());
    }

    /** A row of the list on the left, by the name it's read out with. */
    private static int[] named(Minecraft mc, String name) {
        return spot(mc, name, false);
    }

    /** A file on the map or a link in the form, by the name it's read out with. */
    private static int[] mapped(Minecraft mc, String name) {
        return spot(mc, name, true);
    }

    private static int[] spot(Minecraft mc, String name, boolean clicks) {
        return EditReview.spots(mc.screen).stream().filter(spot -> spot.acts() && spot.clicks() == clicks).map(EditReview.Spot::centre)
                .filter(at -> String.valueOf(Review.narration(mc.screen, at)).contains(name)).findFirst()
                .orElseThrow(() -> new IllegalStateException("No " + name + " on " + mc.screen));
    }

    /** The button that takes a row out of a list, at the end of the row with this field. */
    private static int[] beside(Minecraft mc, String path) {
        int[] field = editor(mc).fieldAt(path);
        return EditReview.spots(mc.screen).stream().filter(spot -> spot.acts() && spot.clicks() && Math.abs(spot.centre()[1] - field[1]) <= 6)
                .max(Comparator.comparingInt(EditReview.Spot::x)).orElseThrow().centre();
    }

    /** The structure's only tick box, which is under the jigsaw it starts from. */
    private static int[] tickBox(Minecraft mc) {
        int[] above = editor(mc).fieldAt("start_jigsaw_name");
        return EditReview.spots(mc.screen).stream().filter(spot -> spot.acts() && spot.y() > above[1] && spot.x() > mc.screen.width / 4)
                .min(Comparator.comparingInt(EditReview.Spot::y)).orElseThrow().centre();
    }

    /** The piece that's open by itself, or -1 when all of them are shown. */
    private static int onlyPiece(Minecraft mc) {
        if (editor(mc).fieldAt("fallback") != null) {
            return -1;
        }
        for (int i = 0; i < 20; i++) {
            if (editor(mc).fieldAt("elements." + i + ".weight") != null) {
                return i;
            }
        }
        return -1;
    }

    private static int[] pan(Minecraft mc) {
        Object map = Reflect.get(mc.screen, "map");
        return new int[]{Reflect.getInt(map, "panX"), Reflect.getInt(map, "panY")};
    }

    /** Near the middle of the map but on no file, as pressing one opens it. */
    private static int[] betweenFiles(Minecraft mc) {
        int y = mc.screen.height / 2;
        for (int x = mc.screen.width * 2 / 3; x > mc.screen.width / 3; x--) {
            int at = x;
            if (EditReview.spots(mc.screen).stream().noneMatch(spot -> at >= spot.x() - 3 && at <= spot.x() + spot.w() + 3 && y >= spot.y() && y <= spot.y() + spot.h())) {
                return new int[]{x, y};
            }
        }
        throw new IllegalStateException("No room between the files on the map");
    }

    private static boolean moved(int[] from, int[] to) {
        return from[0] != to[0] || from[1] != to[1];
    }

    private static double listScroll(Minecraft mc) {
        return (Double) Reflect.invoke(Reflect.get(Reflect.get(mc.screen, "pane"), "scroll"), "offset");
    }

    private static int[] listBar(Minecraft mc) {
        return (int[]) Reflect.invoke(Reflect.get(Reflect.get(mc.screen, "pane"), "scroll"), "barPoint", 0.3f);
    }
}
