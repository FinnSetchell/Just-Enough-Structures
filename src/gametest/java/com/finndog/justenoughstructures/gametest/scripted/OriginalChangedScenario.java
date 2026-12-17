package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.chain;
import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.editor;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.ready;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.tools;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Outcome;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * An edited loot table whose mod has changed the table since, made in one run: the edit is saved,
 * then the copy of the original it was made from is changed, so the mod's table no longer matches
 * it. Then every choice for it is taken once, from the editor's status bar, Pack tools' Overview and
 * its Loot section: See changes, Merge, Keep and Use mod's version. The edit is taken out at the end.
 */
final class OriginalChangedScenario {
    private static final ResourceLocation TABLE = Ids.parse("minecraft:chests/jungle_temple");

    private OriginalChangedScenario() {
    }

    static Director build(Minecraft mc) {
        Director d = new Director(mc);
        int[] scale = new int[1];
        d.then(onServer(mc, s -> edit(s, true)))
                .then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 100))
                .then(until(() -> ready(mc), 3600))
                .then(moveTo(() -> browser(mc).button("tools"), 15))
                .then(click())
                .then(until(() -> tools(mc) != null && tools(mc).loaded(), 400))
                .then(run(() -> tools(mc).pickFor("overview", "")))
                .then(pause(30))
                // The Overview lists it as needing a look, with every choice.
                .then(shoot("oc01_overview"))
                .then(run(() -> tools(mc).typeSearch("jungle")))
                .then(pause(10))
                .then(shoot("oc01d_edits_search"))
                .then(run(() -> tools(mc).typeSearch("")))
                .then(pause(5))
                // A closed tab under the mouse, lit like a vanilla button.
                .then(moveTo(() -> tools(mc).buttonAt(Component.translatable("screen.justenoughstructures.tools.section.chests").getString()), 20))
                .then(pause(10))
                .then(shoot("oc01a_tab_hovered"))
                // At the largest GUI scale, where the reason is cut short beside the table's choices.
                .then(run(() -> scale[0] = Review.guiScale(mc, 4)))
                .then(pause(10))
                .then(shoot("oc01b_overview_big_gui"))
                .then(run(() -> Review.guiScale(mc, scale[0])))
                .then(pause(10))
                // At GUI scale 4 on a 1920 by 1080 window, the menu's names show in full beside their counts.
                .then(run(() -> Review.layoutAs(mc, 480, 270)))
                .then(pause(3))
                .then(EditReview.check(() -> Stream.of("overview", "loot", "chests", "spawners", "structures")
                        .map(key -> Component.translatable("screen.justenoughstructures.tools.section." + key).getString()).noneMatch(Review.clippedText()::contains),
                        () -> "at 480 by 270 the menu cuts short " + Review.clippedText()))
                .then(run(() -> Review.layoutBack(mc)))
                .then(pause(3))
                // A search on Loot tables: the edited table first, then the others that match.
                .then(run(() -> tools(mc).showSection("loot")))
                .then(pause(10))
                .then(run(() -> tools(mc).typeSearch("jungle")))
                .then(pause(10))
                .then(run(() -> {
                    // Edited, with the edited table under its mod, before Not edited.
                    java.util.List<String> headings = tools(mc).headings();
                    String edited = Component.translatable("screen.justenoughstructures.tools.filter.edited").getString();
                    String notEdited = Component.translatable("screen.justenoughstructures.tools.not_edited").getString();
                    if (headings.indexOf(edited) != 0 || headings.indexOf(notEdited) < 2) {
                        throw new IllegalStateException("Loot tables, searched for jungle: headings " + headings);
                    }
                }))
                .then(shoot("oc01c_loot_search_sections"))
                .then(run(() -> tools(mc).typeSearch("")))
                .then(run(() -> tools(mc).showSection("overview")))
                .then(pause(10))
                .then(hover(mc, "use_mods", false))
                .then(pause(40))
                .then(shoot("oc02_overview_use_mods_hint"))
                // See changes, from the Overview.
                .then(hover(mc, "see_changes", false))
                .then(click())
                .then(until(() -> isDiff(mc), 200))
                .then(pause(30))
                .then(shoot("oc03_changes_from_overview"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> tools(mc) != null, 100))
                .then(pause(20))
                // Merge, from the Overview: the editor opens with the mod's changes merged in.
                .then(hover(mc, "merge", false))
                .then(click())
                .then(until(() -> editor(mc) != null && editor(mc).loaded(), 400))
                .then(pause(50))
                .then(shoot("oc04_merged_from_overview"))
                .then(leaveEditor(mc))
                // Keep, from the Overview.
                .then(hover(mc, "keep", false))
                .then(click())
                .then(pause(60))
                .then(shoot("oc05_kept_from_overview"))
                // Flagged again, then the editor's own choices.
                .then(onServer(mc, s -> edit(s, false)))
                .then(refresh(mc))
                .then(run(() -> tools(mc).pickFor("loot", TABLE.toString())))
                .then(pause(40))
                .then(shoot("oc06_loot_detail"))
                .then(hover(mc, "keep", false))
                .then(pause(40))
                .then(shoot("oc07_loot_detail_keep_hint"))
                .then(moveTo(() -> tools(mc).buttonAt(Component.translatable("screen.justenoughstructures.tools.edit").getString()), 20))
                .then(click())
                .then(until(() -> editor(mc) != null && editor(mc).loaded(), 400))
                .then(pause(50))
                .then(shoot("oc08_editor_choices"))
                .then(hover(mc, "use_mods", true))
                .then(pause(40))
                .then(shoot("oc09_editor_use_mods_hint"))
                .then(hover(mc, "see_changes", true))
                .then(click())
                .then(until(() -> isDiff(mc), 200))
                .then(pause(30))
                .then(shoot("oc10_changes_from_editor"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> editor(mc) != null, 100))
                .then(pause(20))
                .then(hover(mc, "merge", true))
                .then(click())
                .then(pause(40))
                .then(shoot("oc11_merged_in_editor"))
                .then(leaveEditor(mc))
                // Keep, from the editor.
                .then(openEditor(mc))
                .then(hover(mc, "keep", true))
                .then(click())
                .then(pause(60))
                .then(shoot("oc12_kept_in_editor"))
                .then(leaveEditor(mc))
                // Use mod's version, from the editor.
                .then(onServer(mc, s -> edit(s, false)))
                .then(openEditor(mc))
                .then(hover(mc, "use_mods", true))
                .then(click())
                .then(pause(60))
                .then(shoot("oc13_used_mods_in_editor"))
                .then(leaveEditor(mc))
                // Use mod's version, from the Loot section.
                .then(onServer(mc, s -> edit(s, true)))
                .then(refresh(mc))
                .then(run(() -> tools(mc).pickFor("loot", TABLE.toString())))
                .then(pause(40))
                .then(hover(mc, "use_mods", false))
                .then(click())
                .then(pause(60))
                .then(shoot("oc14_used_mods_in_loot"))
                .then(run(() -> {
                    if (LootOverrides.statuses(mc.getSingleplayerServer().getResourceManager()).containsKey(TABLE)) {
                        throw new IllegalStateException("Use mod's version left the edit of " + TABLE);
                    }
                }))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> tools(mc) == null, 100));
        return d;
    }

    /** Saves the edit if {@code save}, then makes its copy of the original differ from the mod's table. */
    private static void edit(MinecraftServer server, boolean save) {
        String original = LootOverrides.original(server.getResourceManager(), TABLE);
        if (save) {
            JsonObject mine = JsonParser.parseString(original).getAsJsonObject();
            weigh(mine, 0, 25);
            Outcome saved = LootOverrides.save(server.getResourceManager(), TABLE, mine.toString());
            if (!saved.done()) {
                throw new IllegalStateException("Couldn't save the edit: " + saved.message().getString());
            }
        }
        JsonObject old = JsonParser.parseString(original).getAsJsonObject();
        weigh(old, 1, 7);
        Path root = LootOverrides.folder();
        try {
            Path copy = root.resolve("originals").resolve(TABLE.getNamespace()).resolve(TABLE.getPath() + ".json");
            Files.createDirectories(copy.getParent());
            Files.writeString(copy, new GsonBuilder().setPrettyPrinting().create().toJson(old), StandardCharsets.UTF_8);
            Path metaFile = root.resolve("overrides.json");
            JsonObject meta = JsonParser.parseString(Files.readString(metaFile)).getAsJsonObject();
            meta.getAsJsonObject(TABLE.toString()).addProperty("base", "changed by the mod");
            Files.writeString(metaFile, new GsonBuilder().setPrettyPrinting().create().toJson(meta), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Sets the weight of the first pool's entry at {@code index}. */
    private static void weigh(JsonObject table, int index, int weight) {
        JsonArray entries = table.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries");
        entries.get(index).getAsJsonObject().addProperty("weight", weight);
    }

    private static Director.Action onServer(Minecraft mc, java.util.function.Consumer<MinecraftServer> work) {
        AtomicBoolean done = new AtomicBoolean();
        return chain(
                run(() -> {
                    done.set(false);
                    MinecraftServer server = mc.getSingleplayerServer();
                    server.execute(() -> {
                        work.accept(server);
                        done.set(true);
                    });
                }),
                until(done::get, 200));
    }

    /** Asks the server for Pack tools' state again, as a change made there would. */
    private static Director.Action refresh(Minecraft mc) {
        return chain(run(() -> Reflect.call(tools(mc), "refresh")), pause(40));
    }

    private static Director.Action openEditor(Minecraft mc) {
        return chain(
                run(() -> tools(mc).pickFor("loot", TABLE.toString())),
                pause(20),
                moveTo(() -> tools(mc).buttonAt(Component.translatable("screen.justenoughstructures.tools.edit").getString()), 20),
                click(),
                until(() -> editor(mc) != null && editor(mc).loaded(), 400),
                pause(50));
    }

    /** Leaves the editor without saving, back to Pack tools. */
    private static Director.Action leaveEditor(Minecraft mc) {
        return chain(
                run(() -> {
                    editor(mc).discard();
                    editor(mc).onClose();
                }),
                until(() -> tools(mc) != null, 100),
                pause(30));
    }

    /** Moves over a choice's button, in the editor or in Pack tools. */
    private static Director.Action hover(Minecraft mc, String key, boolean inEditor) {
        String label = Component.translatable("screen.justenoughstructures.editor." + key).getString();
        return moveTo(() -> {
            int[] at = inEditor ? editor(mc).buttonAt(label) : tools(mc).buttonAt(label);
            if (at == null) {
                throw new IllegalStateException("No " + label + " on " + mc.screen);
            }
            return at;
        }, 20);
    }

    private static boolean isDiff(Minecraft mc) {
        return mc.screen != null && mc.screen.getClass().getSimpleName().equals("DiffScreen");
    }
}
