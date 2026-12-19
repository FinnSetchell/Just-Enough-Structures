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
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.client.screen.JesScreen;
import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.registries.Registries;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The search boxes of Pack tools' lists: Loot tables, Chests, Spawners and Structures, each narrowed by
 * a query, the query still there after a visit to another section and a resize, and a query that
 * matches nothing. Opened for a bastion layout that has a spawner and chests with two or more loot
 * tables, so a query can leave some chests out. One chest and one spawner are changed for the
 * search to find among the changed ones too, and put back at the end, and first in case an
 * earlier run stopped before that.
 */
final class ToolsSearchScenario {
    private static final int TRIES = 40;
    private static final String NOTHING = "zzz_matches_nothing";
    private static final ResourceLocation IGLOO_TABLE = ResourceLocation.tryParse("minecraft:chests/igloo_chest");
    private static final int WAIT = 400;
    /** In the bastion's name and not in its pieces' ids, so only the structure's name finds a changed one by it. */
    private static final String REMNANT = "Remnant";
    private static final String BASTION_HEADING = StructureNames.structure(Ids.parse("bastion_remnant")) + " · " + StructureNames.mod("minecraft");
    /** A spawner change to a piece no structure uses. */
    private static final SpawnerPatches.Patch ORPHAN = new SpawnerPatches.Patch(Ids.of("justenoughstructures_gametest", "no_structure/room"),
            new BlockPos(1, 2, 3), SpawnerPatches.SPAWNER, "minecraft:magma_cube", 0, "minecraft:husk");
    private static final String NOT_EDITED = Component.translatable("screen.justenoughstructures.tools.not_edited").getString();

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
        StructureSnapshot.Source[] changedChest = new StructureSnapshot.Source[1];
        StructureSnapshot.Source[] changedSpawner = new StructureSnapshot.Source[1];
        List<CompletableFuture<?>> asked = new ArrayList<>();
        // The spots this check changes, so changes the pack already had are told apart from them.
        Set<String> ours = new HashSet<>(Set.of(spot(ORPHAN.template(), ORPHAN.pos())));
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
                    changedChest[0] = chests.keySet().iterator().next();
                    table[0] = chests.get(changedChest[0]);
                    changedSpawner[0] = spawners.keySet().iterator().next();
                    ours.add(spot(changedChest[0].template(), changedChest[0].pos()));
                    ours.add(spot(changedSpawner[0].template(), changedSpawner[0].pos()));
                    browser(mc).setSpin(false);
                    // Put back first, in case an earlier run stopped with them changed.
                    asked.add(PackToolsRequests.containerAction(changedChest[0].template(), changedChest[0].pos(), null));
                    asked.add(PackToolsRequests.undoSpawner(changedSpawner[0].template(), changedSpawner[0].pos()));
                }))
                .then(until(() -> asked.stream().allMatch(CompletableFuture::isDone), WAIT))
                .then(run(() -> {
                    asked.clear();
                    // A change to a piece no structure uses, as one made before its mod was taken out.
                    asked.add(onServer(mc, () -> SpawnerPatches.save(ORPHAN)));
                    asked.add(PackToolsRequests.containerAction(changedChest[0].template(), changedChest[0].pos(), IGLOO_TABLE));
                    asked.add(PackToolsRequests.spawnerAction(changedSpawner[0].template(), changedSpawner[0].pos(), "minecraft:zombie",
                            changedSpawner[0].block()));
                }))
                .then(until(() -> asked.stream().allMatch(CompletableFuture::isDone), WAIT))
                .then(run(() -> answered(asked, "changing a chest and a spawner")))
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
                .then(run(() -> expect(mc, ours, "Loot tables, searched for " + table[0], 1)))
                .then(run(() -> atMost(mc, "Loot tables", all[0], table[0])))
                // Under its mod, and under Not edited, as nothing in this world edits it.
                .then(run(() -> headed(mc, "Loot tables, searched for " + table[0], mod(table[0]))))
                .then(run(() -> headed(mc, "Loot tables, searched for " + table[0], NOT_EDITED)))
                .then(shoot("ts01_loot"))
                // The headings go with the rows, and with no search there are no sections.
                .then(run(() -> tools(mc).typeSearch(NOTHING)))
                .then(pause(10))
                .then(run(() -> noHeadings(mc, "Loot tables, searched for nothing there is")))
                .then(run(() -> tools(mc).typeSearch("")))
                .then(pause(10))
                .then(run(() -> headed(mc, "Loot tables, the search cleared", mod(table[0]))))
                .then(run(() -> {
                    if (tools(mc).headings().contains(NOT_EDITED)) {
                        throw new IllegalStateException("Loot tables, the search cleared: still split into sections " + tools(mc).headings());
                    }
                }))

                // Chests: every one of the layout's, then only those with that table.
                .then(run(() -> tools(mc).showSection("chests")))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Chests, nothing typed", chests.size() + 1)))
                .then(shoot("ts02_chests_all"))
                .then(run(() -> tools(mc).typeSearch(table[0])))
                // The first search asks the server for what's in every structure's pieces.
                .then(until(() -> tools(mc).notEdited() >= 0, WAIT))
                .then(pause(10))
                // The changed one is found by its table from before as well, in the bastion's list and among the changed.
                .then(run(() -> expect(mc, ours, "Chests, searched for " + table[0], count(chests, table[0]) + 1)))
                .then(shoot("ts03_chests_table"))
                // Still there after a visit to another section, and after the screen is laid out again.
                .then(run(() -> tools(mc).showSection("spawners")))
                .then(pause(5))
                .then(run(() -> tools(mc).showSection("chests")))
                .then(pause(5))
                .then(run(() -> kept(mc, ours, "Chests, back from Spawners", table[0], count(chests, table[0]) + 1)))
                // As when the window changes size.
                .then(run(() -> {
                    //? if >=1.21.11 {
                    /*mc.resizeGui();
                    *///?} else {
                    mc.resizeDisplay();
                    //?}
                }))
                .then(pause(5))
                .then(run(() -> kept(mc, ours, "Chests, after a resize", table[0], count(chests, table[0]) + 1)))
                .then(run(() -> tools(mc).typeSearch(IGLOO_TABLE.getPath())))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Chests, searched for the table it was changed to", 2)))
                // While searching, under the structure that uses its piece rather than the mod.
                .then(run(() -> headed(mc, "Chests, searched for the table it was changed to", BASTION_HEADING)))
                .then(shoot("ts03b_chests_changed"))
                // The structure's name finds the changed one too, though its piece's id doesn't hold it.
                .then(run(() -> tools(mc).typeSearch(REMNANT)))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Chests, searched for " + REMNANT, chests.size() + 1)))
                .then(run(() -> headed(mc, "Chests, searched for " + REMNANT, BASTION_HEADING)))
                // And under Not edited, the bastion's chests in its other pieces, under the bastion.
                .then(run(() -> atLeast(mc, "Chests, searched for " + REMNANT, 1)))
                .then(run(() -> headed(mc, "Chests, searched for " + REMNANT, NOT_EDITED)))
                .then(shoot("ts03c_chests_structure"))
                .then(run(() -> tools(mc).typeSearch(NOTHING)))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Chests, searched for nothing there is", 0)))
                .then(run(() -> noHeadings(mc, "Chests, searched for nothing there is")))
                .then(shoot("ts04_chests_none"))
                .then(run(() -> tools(mc).typeSearch("")))
                .then(pause(5))
                .then(run(() -> expect(mc, ours, "Chests, the search cleared", chests.size() + 1)))
                // With nothing typed, the changed ones are under their mod again.
                .then(run(() -> headed(mc, "Chests, the search cleared", mod(changedChest[0].template().toString()))))

                // Spawners: by mob, then nothing.
                .then(run(() -> tools(mc).showSection("spawners")))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Spawners, nothing typed", spawners.size() + 2)))
                // The changed one still matches its mob from before.
                .then(run(() -> tools(mc).typeSearch("Magma")))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Spawners, searched for Magma", count(spawners, "magma") + 2)))
                .then(shoot("ts05_spawners_mob"))
                .then(run(() -> tools(mc).typeSearch("zombie")))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Spawners, searched for the mob it was changed to", 2)))
                .then(run(() -> headed(mc, "Spawners, searched for the mob it was changed to", BASTION_HEADING)))
                .then(shoot("ts05b_spawners_changed"))
                .then(run(() -> tools(mc).typeSearch(REMNANT)))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Spawners, searched for " + REMNANT, spawners.size() + 1)))
                .then(run(() -> headed(mc, "Spawners, searched for " + REMNANT, BASTION_HEADING)))
                .then(shoot("ts05c_spawners_structure"))
                // From 1.21 the trial chambers' spawners, none of them in this world, all under Not edited.
                .then(run(() -> tools(mc).typeSearch(TrialSpawners.exist() ? "Trial Chambers" : REMNANT)))
                .then(pause(10))
                .then(run(() -> {
                    if (TrialSpawners.exist()) {
                        atLeast(mc, "Spawners, searched for Trial Chambers", 14);
                        headed(mc, "Spawners, searched for Trial Chambers", StructureNames.structure(Ids.parse("trial_chambers")) + " · " + StructureNames.mod("minecraft"));
                    }
                }))
                .then(shoot("ts05d_spawners_not_edited"))
                // The change to a piece no structure uses stays under the piece's mod.
                .then(run(() -> tools(mc).typeSearch("husk")))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Spawners, searched for husk", 1)))
                .then(run(() -> headed(mc, "Spawners, searched for husk", mod(ORPHAN.template().toString()))))
                .then(run(() -> tools(mc).typeSearch(NOTHING)))
                .then(pause(10))
                .then(run(() -> expect(mc, ours, "Spawners, searched for nothing there is", 0)))
                .then(run(() -> noHeadings(mc, "Spawners, searched for nothing there is")))
                .then(shoot("ts06_spawners_none"))

                // Structures: the bastion's name.
                .then(run(() -> tools(mc).showSection("structures")))
                .then(pause(10))
                .then(run(() -> all[0] = tools(mc).listed()))
                .then(run(() -> tools(mc).typeSearch("bastion")))
                .then(pause(10))
                .then(run(() -> bastions(mc)))
                .then(run(() -> atMost(mc, "Structures", all[0], "bastion")))
                .then(shoot("ts07_structures"))
                // Your edits has a list and a search of its own, empty after the others were searched.
                .then(run(() -> tools(mc).showSection("overview")))
                .then(pause(5))
                .then(run(() -> {
                    if (!"".equals(tools(mc).searchText()) || tools(mc).listed() < 2) {
                        throw new IllegalStateException("Your edits shows the search " + tools(mc).searchText() + " and " + tools(mc).listed() + " rows");
                    }
                }))
                // Put back.
                .then(run(() -> {
                    asked.clear();
                    asked.add(PackToolsRequests.containerAction(changedChest[0].template(), changedChest[0].pos(), null));
                    asked.add(PackToolsRequests.undoSpawner(changedSpawner[0].template(), changedSpawner[0].pos()));
                    asked.add(onServer(mc, () -> SpawnerPatches.remove(ORPHAN.template(), ORPHAN.pos())));
                }))
                .then(until(() -> asked.stream().allMatch(CompletableFuture::isDone), WAIT))
                .then(run(() -> answered(asked, "putting the chest and spawner back")));
        // A check that fails part way still puts them back, or the next start of a kept game folder
        // finds the bastion changed and sends a new loot index, which reloads EMI (emi_once).
        d.ifStopped(() -> {
            if (changedChest[0] != null) {
                PackToolsRequests.containerAction(changedChest[0].template(), changedChest[0].pos(), null);
                PackToolsRequests.undoSpawner(changedSpawner[0].template(), changedSpawner[0].pos());
            }
            onServer(mc, () -> SpawnerPatches.remove(ORPHAN.template(), ORPHAN.pos()));
        });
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

    /** Runs {@code work} on the integrated server's thread. */
    private static CompletableFuture<?> onServer(Minecraft mc, Runnable work) {
        return mc.getSingleplayerServer().submit(work);
    }

    private static void answered(List<CompletableFuture<?>> asked, String what) {
        for (CompletableFuture<?> f : asked) {
            if (!f.isDone() || f.isCompletedExceptionally()) {
                throw new IllegalStateException("The server didn't answer " + what);
            }
        }
    }

    private static int count(Map<StructureSnapshot.Source, String> spots, String text) {
        return (int) spots.values().stream().filter(v -> v.toLowerCase(Locale.ROOT).contains(text.toLowerCase(Locale.ROOT))).count();
    }

    /**
     * That the list showed {@code rows} rows besides the changes the pack had before this check, which it lists
     * among the changed ones too: Finn's own 1.20.1 Fabric instance had a barrel changed in a grave yard.
     */
    private static void expect(Minecraft mc, Set<String> ours, String what, int rows) {
        int listed = tools(mc).listed();
        int others = others(mc, ours);
        if (listed - others != rows) {
            throw new IllegalStateException(what + ": the list showed " + listed + " rows, " + others + " of them changes the pack had before, not "
                    + rows + " besides those");
        }
    }

    /** How many rows the shown list has among the changed ones for changes this check didn't make. */
    private static int others(Minecraft mc, Set<String> ours) {
        Object section = Reflect.call(tools(mc), "current");
        if (!section.getClass().getSuperclass().getSimpleName().equals("ToolsPatches")) {
            return 0;
        }
        int others = 0;
        for (Object row : (List<?>) Reflect.invoke(section, "changedRows", Reflect.call(tools(mc), "state"))) {
            Object patch = Reflect.call(row, "patch");
            if (!ours.contains(spot((ResourceLocation) Reflect.call(patch, "template"), (BlockPos) Reflect.call(patch, "pos")))) {
                others++;
            }
        }
        return others;
    }

    private static String spot(ResourceLocation template, BlockPos pos) {
        return template + " " + pos.asLong();
    }

    /** That a query left fewer rows than there were, with some there to leave out. */
    /** The vanilla bastion and no more than the pack's other structures with bastion in their name or id, as mods add their own. */
    private static void bastions(Minecraft mc) {
        long pack = mc.getSingleplayerServer().registryAccess().registryOrThrow(Registries.STRUCTURE).keySet().stream()
                .filter(id -> id.toString().contains("bastion") || StructureNames.structure(id).toLowerCase(Locale.ROOT).contains("bastion"))
                .count();
        int listed = tools(mc).listed();
        if (listed < 1 || listed > pack) {
            throw new IllegalStateException("Structures, searched for bastion: the list showed " + listed + " rows, not 1 to the " + pack + " the pack has");
        }
    }

    private static void atMost(Minecraft mc, String what, int before, String query) {
        int listed = tools(mc).listed();
        if (before > 1 && listed >= before) {
            throw new IllegalStateException(what + ": searching for " + query + " left " + listed + " of " + before + " rows");
        }
    }

    /** The mod a changed row or a table goes under: the namespace's, as no structure of another mod uses the bastion's pieces. */
    private static String mod(String id) {
        return StructureNames.mod(ResourceLocation.tryParse(id).getNamespace());
    }

    private static void headed(Minecraft mc, String what, String heading) {
        if (!tools(mc).headings().contains(heading)) {
            throw new IllegalStateException(what + ": no " + heading + " heading in " + tools(mc).headings());
        }
    }

    /** That Not edited listed at least {@code rows} rows. */
    private static void atLeast(Minecraft mc, String what, int rows) {
        int listed = tools(mc).notEdited();
        if (listed < rows) {
            throw new IllegalStateException(what + ": Not edited showed " + listed + " rows, not at least " + rows);
        }
    }

    private static void noHeadings(Minecraft mc, String what) {
        if (!tools(mc).headings().isEmpty()) {
            throw new IllegalStateException(what + ": headings left with no rows under them " + tools(mc).headings());
        }
    }

    private static void kept(Minecraft mc, Set<String> ours, String what, String query, int rows) {
        if (!query.equals(tools(mc).searchText())) {
            throw new IllegalStateException(what + ": the search box holds " + tools(mc).searchText() + ", not " + query);
        }
        expect(mc, ours, what, rows);
    }
}
