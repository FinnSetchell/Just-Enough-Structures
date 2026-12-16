package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.tools;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.client.screen.JesScreen;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

/**
 * The search boxes of Pack tools' lists: Loot tables, Chests, Spawners and Structures, each narrowed by
 * a query, the query still there after a visit to another section and a resize, and a query that
 * matches nothing. Opened for a bastion layout that has a spawner and chests with two or more loot
 * tables, so a query can leave some chests out. Nothing is saved.
 */
final class ToolsSearchScenario {
    private static final int TRIES = 40;
    private static final String NOTHING = "zzz_matches_nothing";

    private ToolsSearchScenario() {
    }

    static Director build(Minecraft mc) {
        JesScreen.startOn(Ids.parse("bastion_remnant"));
        Director d = new Director(mc);
        int[] tries = {0};
        CaptureResult[] checked = new CaptureResult[1];
        long[] deadline = {0};
        // The layout's own chests and spawners, one per spot in a template, as Pack tools lists them.
        Map<StructureSnapshot.Source, String> chests = new LinkedHashMap<>();
        Map<StructureSnapshot.Source, String> spawners = new LinkedHashMap<>();
        String[] table = new String[1];
        int[] all = new int[1];
        d.then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(until(() -> {
                    JesScreen browser = browser(mc);
                    if (browser == null) {
                        return false;
                    }
                    if (deadline[0] == 0) {
                        deadline[0] = System.currentTimeMillis() + 300_000;
                    } else if (System.currentTimeMillis() > deadline[0]) {
                        return true;
                    }
                    if (!browser.idle() || browser.result() == null || browser.result() == checked[0]) {
                        return false;
                    }
                    checked[0] = browser.result();
                    if (fits(browser.result()) || tries[0]++ >= TRIES) {
                        return true;
                    }
                    int[] reroll = browser.button("reroll");
                    browser.mouseClicked(reroll[0], reroll[1], 0);
                    browser.mouseReleased(reroll[0], reroll[1], 0);
                    return false;
                }, Integer.MAX_VALUE))
                .then(run(() -> {
                    CaptureResult result = browser(mc).result();
                    if (!fits(result)) {
                        throw new IllegalStateException("No bastion layout in " + (tries[0] + 1) + " had a spawner and chests with two loot tables");
                    }
                    for (StructureSnapshot.Container c : result.snapshot().containers()) {
                        if (c.source() != null && c.lootTable() != null && ResourceLocation.tryParse(c.lootTable()) != null) {
                            chests.putIfAbsent(c.source(), c.lootTable());
                        }
                    }
                    for (StructureSnapshot.Spawner s : result.snapshot().spawners()) {
                        if (s.source() != null) {
                            spawners.putIfAbsent(s.source(), s.mob() + " " + s.source().template());
                        }
                    }
                    table[0] = chests.values().iterator().next();
                    browser(mc).setSpin(false);
                }))
                // Through the menu beside Pack tools, so it opens for this bastion and lists its own chests and spawners.
                .then(moveTo(() -> browser(mc).button("tools_arrow"), 10))
                .then(click())
                .then(until(() -> browser(mc).toolsMenuEntry("loot") != null, 20))
                .then(moveTo(() -> Screens.orZero(browser(mc).toolsMenuEntry("loot")), 6))
                .then(click())
                .then(until(() -> tools(mc) != null && tools(mc).loaded(), 200))
                .then(pause(10))

                // Loot tables, the bastion's own: one table's id leaves that one.
                .then(run(() -> tools(mc).showSection("loot")))
                .then(pause(10))
                .then(run(() -> all[0] = tools(mc).listed()))
                .then(run(() -> tools(mc).typeSearch(table[0])))
                .then(pause(10))
                .then(run(() -> expect(mc, "Loot tables, searched for " + table[0], 1)))
                .then(run(() -> atMost(mc, "Loot tables", all[0], table[0])))
                .then(shoot("ts01_loot"))

                // Chests: every one of the layout's, then only those with that table.
                .then(run(() -> tools(mc).showSection("chests")))
                .then(pause(10))
                .then(run(() -> expect(mc, "Chests, nothing typed", chests.size())))
                .then(shoot("ts02_chests_all"))
                .then(run(() -> tools(mc).typeSearch(table[0])))
                .then(pause(10))
                .then(run(() -> expect(mc, "Chests, searched for " + table[0], count(chests, table[0]))))
                .then(shoot("ts03_chests_table"))
                // Still there after a visit to another section, and after the screen is laid out again.
                .then(run(() -> tools(mc).showSection("spawners")))
                .then(pause(5))
                .then(run(() -> tools(mc).showSection("chests")))
                .then(pause(5))
                .then(run(() -> kept(mc, "Chests, back from Spawners", table[0], count(chests, table[0]))))
                // As when the window changes size.
                .then(run(() -> {
                    //? if >=26.1 {
                    /*mc.resizeGui();
                    *///?} else {
                    mc.resizeDisplay();
                    //?}
                }))
                .then(pause(5))
                .then(run(() -> kept(mc, "Chests, after a resize", table[0], count(chests, table[0]))))
                .then(run(() -> tools(mc).typeSearch(NOTHING)))
                .then(pause(10))
                .then(run(() -> expect(mc, "Chests, searched for nothing there is", 0)))
                .then(shoot("ts04_chests_none"))
                .then(run(() -> tools(mc).typeSearch("")))
                .then(pause(5))
                .then(run(() -> expect(mc, "Chests, the search cleared", chests.size())))

                // Spawners: by mob, then nothing.
                .then(run(() -> tools(mc).showSection("spawners")))
                .then(pause(10))
                .then(run(() -> expect(mc, "Spawners, nothing typed", spawners.size())))
                .then(run(() -> tools(mc).typeSearch("Magma")))
                .then(pause(10))
                .then(run(() -> expect(mc, "Spawners, searched for Magma", count(spawners, "magma"))))
                .then(shoot("ts05_spawners_mob"))
                .then(run(() -> tools(mc).typeSearch(NOTHING)))
                .then(pause(10))
                .then(run(() -> expect(mc, "Spawners, searched for nothing there is", 0)))
                .then(shoot("ts06_spawners_none"))

                // Structures: the bastion's name.
                .then(run(() -> tools(mc).showSection("structures")))
                .then(pause(10))
                .then(run(() -> all[0] = tools(mc).listed()))
                .then(run(() -> tools(mc).typeSearch("bastion")))
                .then(pause(10))
                .then(run(() -> expect(mc, "Structures, searched for bastion", 1)))
                .then(run(() -> atMost(mc, "Structures", all[0], "bastion")))
                .then(shoot("ts07_structures"));
        return d;
    }

    /** A layout with a spawner in a template and template chests with at least two loot tables. */
    private static boolean fits(CaptureResult result) {
        if (result == null || !result.succeeded()) {
            return false;
        }
        StructureSnapshot snapshot = result.snapshot();
        Map<String, Boolean> tables = new HashMap<>();
        for (StructureSnapshot.Container c : snapshot.containers()) {
            if (c.source() != null && c.lootTable() != null) {
                tables.put(c.lootTable(), true);
            }
        }
        return tables.size() >= 2 && snapshot.spawners().stream().anyMatch(s -> s.source() != null);
    }

    private static int count(Map<StructureSnapshot.Source, String> spots, String text) {
        return (int) spots.values().stream().filter(v -> v.toLowerCase(Locale.ROOT).contains(text.toLowerCase(Locale.ROOT))).count();
    }

    private static void expect(Minecraft mc, String what, int rows) {
        int listed = tools(mc).listed();
        if (listed != rows) {
            throw new IllegalStateException(what + ": the list showed " + listed + " rows, not " + rows);
        }
    }

    /** That a query left fewer rows than there were, with some there to leave out. */
    private static void atMost(Minecraft mc, String what, int before, String query) {
        int listed = tools(mc).listed();
        if (before > 1 && listed >= before) {
            throw new IllegalStateException(what + ": searching for " + query + " left " + listed + " of " + before + " rows");
        }
    }

    private static void kept(Minecraft mc, String what, String query, int rows) {
        if (!query.equals(tools(mc).searchText())) {
            throw new IllegalStateException(what + ": the search box holds " + tools(mc).searchText() + ", not " + query);
        }
        expect(mc, what, rows);
    }
}
