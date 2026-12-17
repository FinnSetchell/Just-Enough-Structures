package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.dragBy;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.settle;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.skipIf;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Director.wheel;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.command;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.onServer;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.serverUntil;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.ready;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.tools;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.client.screen.ChoicesScreen;
import com.mojang.blaze3d.platform.InputConstants;
import com.finndog.justenoughstructures.client.screen.NeedsLook;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.PackToolsState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Choosing between yours and the mod's after an update, with changes that no longer fit made on the
 * server in a folder of their own and reloaded: two shipwreck blocks made against other blocks, one for
 * a palette it doesn't have and one outside it, a zombie taken out that it doesn't have, a chest and a
 * spawner where it has neither, a block of the shipwreck's front made against another block, and two blocks of a piece no structure has now. Pack
 * tools' Overview lists them under Needs a look; the shipwreck's choices are looked at every way, picked
 * one by one and all at once, then cancelled; the gone piece's are removed and sent, which reloads. The
 * folder is let go and the game reloaded again at the end, so later scenarios see the mod's own pieces.
 */
final class ChoicesScenario {
    private static final ResourceLocation WRECK = Ids.parse("minecraft:shipwreck/upsidedown_backhalf");
    /** The palette the changes are made against, or the piece's last if it has fewer (Lithostitched's copy has one). */
    private static final int PALETTE = 2;
    private static final ResourceLocation FRONT = Ids.parse("minecraft:shipwreck/upsidedown_fronthalf");
    /** The loot table the chest that no longer fits was given. */
    private static final String LOOT = "minecraft:chests/simple_dungeon";
    /** A piece whose chest keeps its loot table in the piece, unlike the igloo's, set as it generates. */
    private static final ResourceLocation TOWER = Ids.parse("minecraft:pillager_outpost/watchtower");
    private static final String SECTION = Component.translatable("screen.justenoughstructures.tools.section.overview").getString();
    private static final String NEEDS_LOOK = Component.translatable("screen.justenoughstructures.tools.needs_look").getString();
    private static final String RECENT = Component.translatable("screen.justenoughstructures.tools.recent").getString();
    private static final ResourceLocation GONE = Ids.of("justenoughstructures", "test/renamed_piece");
    /** A change row's height: three lines and the gaps. */
    private static final int ROW = 36;

    private ChoicesScenario() {
    }

    static Director build(Minecraft mc) {
        String mine = label("screen.justenoughstructures.choices.mine");
        String mods = label("screen.justenoughstructures.choices.theirs");
        Director d = new Director(mc);
        int[] scale = new int[1];
        int[] all = new int[1];
        // A piece notes what doesn't fit as it loads, so the game reloads, as after an update.
        d.then(onServer(mc, ChoicesScenario::misfit))
                .then(command(mc, "reload"))
                .then(settle(40, 2400))
                .then(serverUntil(mc, server -> Misfits.check(server.getStructureManager()).stream().anyMatch(misfit -> misfit.template().equals(WRECK)),
                        2400, "the reload to find the shipwreck's changes not fitting"))
                .then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 100))
                .then(until(() -> ready(mc), 3600))
                // With the loot index in, Needs a look puts each piece under the structures using it.
                .then(until(FoundIn::ready, 3600))
                .then(moveTo(() -> browser(mc).button("tools"), 15))
                .then(click())
                .then(until(() -> tools(mc) != null && tools(mc).loaded(), 400))
                .then(check(() -> tools(mc) != null && tools(mc).loaded(), () -> "Pack tools didn't open"))
                // From another section, the top bar's count goes to the Overview.
                .then(run(() -> tools(mc).showSection("loot")))
                .then(pause(20))
                // Another tab open, the mouse over the Chests tab behind the page.
                .then(moveTo(() -> tab(mc, "screen.justenoughstructures.tools.section.chests"), 10))
                .then(pause(10))
                .then(shoot("ch00_loot_tab"))
                // The open tab's join with the page at the largest GUI scale.
                .then(run(() -> scale[0] = Review.guiScale(mc, 4)))
                .then(pause(10))
                .then(shoot("ch00b_loot_tab_big_gui"))
                .then(run(() -> Review.guiScale(mc, scale[0])))
                .then(pause(10))
                // Clicking a tab opens its section.
                .then(moveTo(() -> tab(mc, "screen.justenoughstructures.tools.section.overview"), 10))
                .then(click())
                .then(pause(20))
                .then(check(() -> "OVERVIEW".equals(String.valueOf(Reflect.get(tools(mc), "section"))),
                        () -> "The Overview tab opened " + Reflect.get(tools(mc), "section")))
                .then(skipIf(() -> topBarCount(mc) == null, Director.chain(moveTo(() -> topBarCount(mc), 10), click(), pause(20))))
                .then(run(() -> tools(mc).showSection("overview")))
                .then(pause(30))
                .then(check(() -> entries(mc).size() >= 2, () -> "Needs a look lists " + entries(mc)))
                // Needs a look over Recent, each by mod.
                .then(check(() -> headed(mc, NEEDS_LOOK, RECENT), () -> "Your edits' headings are " + tools(mc).headings()))
                .then(run(() -> all[0] = tools(mc).listed()))
                .then(shoot("ch01_needs_look"))
                // A kind's chip leaves the edits with that kind of change, the structures needing a look among them.
                .then(moveTo(() -> tools(mc).buttonAt(label("screen.justenoughstructures.tools.kind.pieces")), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> tools(mc).listed() > 0 && tools(mc).listed() < all[0] && headed(mc, NEEDS_LOOK, RECENT),
                        () -> "Pieces left " + tools(mc).listed() + " of " + all[0] + " rows under " + tools(mc).headings()))
                .then(shoot("ch01a_edits_pieces"))
                .then(moveTo(() -> tools(mc).buttonAt(label("screen.justenoughstructures.tools.filter.all")), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> tools(mc).listed() == all[0], () -> "All left " + tools(mc).listed() + " of " + all[0] + " rows"))
                // A search for a piece finds the structure that needs a look by its changes, and its edits in Recent.
                .then(run(() -> tools(mc).typeSearch("backhalf")))
                .then(pause(10))
                .then(check(() -> headed(mc, NEEDS_LOOK, RECENT) && tools(mc).listed() < all[0],
                        () -> "Searching backhalf left " + tools(mc).listed() + " rows under " + tools(mc).headings()))
                .then(shoot("ch01b_edits_search"))
                // A search that finds nothing leaves no headings.
                .then(run(() -> tools(mc).typeSearch("zzz_matches_nothing")))
                .then(pause(10))
                .then(check(() -> tools(mc).listed() == 0 && tools(mc).headings().isEmpty(),
                        () -> "Searching for nothing left " + tools(mc).listed() + " rows under " + tools(mc).headings()))
                .then(run(() -> tools(mc).typeSearch("")))
                .then(pause(5))
                // The shipwreck selected: its changes beside the list, each one's two sides in a slot with its
                // own tooltip: what the change was made against, with its id.
                .then(run(() -> pickEntry(mc, WRECK)))
                .then(pause(10))
                .then(moveTo(() -> Review.overviewSlot(mc, "minecraft:emerald_block"), 10))
                .then(pause(10))
                .then(check(() -> Review.toolsTooltip(mc).contains("minecraft:emerald_block") && Review.toolsTooltip(mc).size() >= 2,
                        () -> "the Overview's slot made against an emerald block says " + Review.toolsTooltip(mc)))
                .then(shoot("ch01b_overview_tooltip"))
                // The changed chest in Recent: its table after the change, in its slot's tooltip.
                .then(run(() -> tools(mc).pickFor("overview", chestKey(mc))))
                .then(pause(10))
                .then(moveTo(() -> Review.overviewSlot(mc, LOOT), 10))
                .then(pause(10))
                .then(check(() -> Review.toolsTooltip(mc).contains(LOOT) && Review.toolsTooltip(mc).stream().anyMatch(line -> line.startsWith("Loot: ")),
                        () -> "the Overview's changed chest says " + Review.toolsTooltip(mc)))
                .then(shoot("ch01c_overview_recent"))
                // The spawner, and the piece's blocks and mobs, each beside the list.
                .then(run(() -> tools(mc).pickFor("overview", spawnerKey(mc))))
                .then(pause(5))
                .then(check(() -> Review.toolsSlotCount(mc) == 2, () -> "the changed spawner shows " + Review.toolsSlotCount(mc) + " slots"))
                .then(run(() -> tools(mc).pickFor("overview", "blocks:" + WRECK)))
                .then(pause(5))
                .then(check(() -> Review.toolsSlotCount(mc) >= 2, () -> "the piece's changed blocks show " + Review.toolsSlotCount(mc) + " slots"))
                .then(shoot("ch01d_edits_blocks"))
                .then(run(() -> tools(mc).pickFor("overview", "mobs:" + WRECK)))
                .then(pause(5))
                .then(check(() -> Review.toolsSlotCount(mc) >= 1, () -> "the piece's changed mobs show " + Review.toolsSlotCount(mc) + " slots"))
                // Clicking the list's first row selects it, the structure Needs a look starts with.
                .then(moveTo(() -> firstRow(mc), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> String.valueOf(Review.overviewSelected(mc)).startsWith("structure:"),
                        () -> "clicking the first row selected " + Review.overviewSelected(mc)))
                // At the largest GUI scale the list is longer than its room, and the wheel scrolls it.
                .then(run(() -> scale[0] = Review.guiScale(mc, 4)))
                .then(pause(10))
                .then(shoot("ch01e_edits_big_gui"))
                .then(moveTo(() -> firstRow(mc), 10))
                .then(wheel(-3))
                .then(pause(10))
                .then(check(() -> Review.overviewListScroll(mc) > 0, () -> "the wheel left Your edits' list at " + Review.overviewListScroll(mc)))
                .then(shoot("ch01f_edits_wheel"))
                // On a page too narrow for both, the selected edit shows alone with a way back to the list.
                .then(run(() -> Review.narrowGui(mc, 260)))
                .then(pause(10))
                .then(check(() -> backToList(mc) != null, () -> "the narrow page shows no way back to the list"))
                .then(shoot("ch01g_edits_narrow_one"))
                .then(moveTo(() -> backToList(mc), 10))
                .then(click())
                .then(pause(10))
                // Then the list alone, its kind chips on more than one line.
                .then(check(() -> Review.overviewSelected(mc) == null && tools(mc).listed() > 0, () -> "Back left " + Review.overviewSelected(mc) + " selected"))
                .then(check(() -> chipY(mc, "screen.justenoughstructures.tools.kind.pieces") > chipY(mc, "screen.justenoughstructures.tools.filter.all"),
                        () -> "the kind chips stayed on one line on the narrow page"))
                .then(shoot("ch01h_edits_narrow_list"))
                .then(run(() -> Review.guiScale(mc, scale[0])))
                .then(pause(10))
                // A change the mod's update changed under it, still used: the watchtower's chest, marked Yours used.
                .then(run(() -> pickEntry(mc, TOWER)))
                .then(pause(10))
                .then(check(() -> entry(mc, TOWER).misfits().stream().anyMatch(Misfits.Misfit::used),
                        () -> "the watchtower's chest change isn't marked used: " + entry(mc, TOWER)))
                .then(shoot("ch01i_edits_used"))
                // The shipwreck's changes: blocks and mobs, nothing decided.
                .then(run(() -> pickEntry(mc, WRECK)))
                .then(pause(10))
                .then(moveTo(() -> look(mc), 12))
                .then(click())
                .then(until(() -> choices(mc) != null && Review.previewShown(choices(mc)), 600))
                .then(check(() -> choices(mc) != null && Review.previewShown(choices(mc)), () -> "the shipwreck's choices didn't open with a preview: " + mc.screen))
                .then(check(() -> Review.tab(choices(mc)).equals("BLOCKS") && tabs(mc).contains("MOBS") && Review.decidedAll(choices(mc), null) == items(mc)
                        && !doneActive(mc), () -> "the shipwreck's choices are " + describe(mc)))
                .then(pause(30))
                .then(shoot("ch02_choices"))
                // Each tab counts the changes in it, and two palettes of a piece have headers of their own.
                .then(check(() -> Review.tabCountProblem(choices(mc)) == null, () -> Review.tabCountProblem(choices(mc))))
                .then(check(() -> Review.headerProblem(choices(mc)) == null, () -> Review.headerProblem(choices(mc))))
                // The narrator reads what's under the mouse: a tab, a row, a slot's tooltip and a side's button.
                .then(narrates(mc, "the Blocks tab", () -> Review.tabSpot(choices(mc), "BLOCKS"),
                        () -> Component.translatable("gui.narrate.tab", Review.tooltip(choices(mc)).get(0)).getString()))
                .then(narrates(mc, "the first row", () -> Review.rowSpot(choices(mc), 0), () -> Review.name(Review.shown(choices(mc)).get(0))))
                .then(narrates(mc, "the first row's slot", () -> Review.slot(choices(mc), 0, false), () -> Review.tooltip(choices(mc)).get(0)))
                .then(narrates(mc, "the first row's Mine", () -> Review.rowButton(choices(mc), 0, mine).centre(),
                        () -> Component.translatable("gui.narrate.button", mine).getString()))
                // At GUI scale 4 on a 1920 by 1080 window, the view buttons' labels show in full.
                .then(run(() -> Review.layoutAs(mc, 480, 270)))
                .then(pause(3))
                .then(check(() -> Review.viewButtonsProblem(choices(mc)) == null, () -> "at 480 by 270, " + Review.viewButtonsProblem(choices(mc))))
                .then(run(() -> Review.layoutBack(mc)))
                .then(pause(3))
                .then(check(() -> Review.viewButtonsProblem(choices(mc)) == null, () -> "back at the run's own size, " + Review.viewButtonsProblem(choices(mc))))
                .then(moveTo(() -> Review.viewButton(choices(mc), 0), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Review.view(choices(mc)) == 0, () -> "Before the update didn't show"))
                .then(shoot("ch03_before_update"))
                .then(moveTo(() -> Review.viewButton(choices(mc), 2), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Review.view(choices(mc)) == 2, () -> "The mod's now didn't show"))
                .then(moveTo(() -> Review.previewMiddle(choices(mc)), 10))
                .then(dragBy(60, -15, 12))
                .then(wheel(2))
                .then(pause(10))
                .then(shoot("ch04_mods_now"))
                .then(moveTo(() -> Review.viewButton(choices(mc), 1), 10))
                .then(click())
                .then(pause(6))
                // The first block row's tour, the mod's block hovered: its own tooltip alone.
                .then(moveTo(() -> Review.rowSpot(choices(mc), blockRow(mc, 0)), 10))
                .then(click())
                .then(pause(30))
                .then(check(() -> Review.popup(choices(mc)) != null, () -> "clicking the first block row didn't start its tour"))
                .then(check(() -> Review.tourProblem(choices(mc)) == null, () -> "at the first block row's tour, " + Review.tourProblem(choices(mc))))
                .then(run(() -> mc.options.advancedItemTooltips = true))
                .then(moveTo(() -> popupSlot(mc, true), 10))
                .then(pause(10))
                .then(check(() -> Review.tooltip(choices(mc)).stream().anyMatch(line -> line.startsWith("minecraft:"))
                        && Review.tooltip(choices(mc)).stream().noneMatch(line -> line.equals("minecraft:gold_block")),
                        () -> "the mod's slot's tooltip is " + Review.tooltip(choices(mc))))
                .then(shoot("ch05_tour_tooltip"))
                .then(check(() -> choices(mc).narration().contains(Review.tooltip(choices(mc)).get(0)),
                        () -> "the tour's slot is narrated as \"" + choices(mc).narration() + "\", its tooltip is " + Review.tooltip(choices(mc))))
                .then(run(() -> mc.options.advancedItemTooltips = false))
                // Mine for that block alone, from the tour.
                .then(narrates(mc, "the tour's Mine", () -> Review.popupButton(choices(mc), mine),
                        () -> Component.translatable("gui.narrate.button", mine).getString()))
                .then(click())
                .then(pause(6))
                .then(check(() -> Review.decidedAll(choices(mc), true) == 1 && doneActive(mc), () -> "Mine in the tour left " + describe(mc)))
                .then(check(() -> Review.tourProblem(choices(mc)) == null, () -> "with Mine picked in the tour, " + Review.tourProblem(choices(mc))))
                .then(shoot("ch06_tour_mine"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(pause(6))
                .then(check(() -> choices(mc) != null && Review.popup(choices(mc)) == null, () -> "Escape didn't end only the tour: " + mc.screen))
                // The mod's for the second block row, and again to take it back.
                .then(moveTo(() -> Review.rowButton(choices(mc), blockRow(mc, 1), mods).centre(), 10))
                .then(click())
                .then(pause(4))
                .then(check(() -> Review.decided(choices(mc), Review.shown(choices(mc)).get(blockRow(mc, 1)), false) > 0,
                        () -> "the row's The mod's left " + describe(mc)))
                // The row picked as the mod's is tinted orange, where its piece is the one shown.
                .then(check(() -> !Review.part(Review.shown(choices(mc)).get(blockRow(mc, 1)), "piece").equals(Reflect.get(choices(mc), "shownPiece"))
                                || Review.tints(choices(mc)).getOrDefault("MODS", 0) > 0,
                        () -> "with a row picked as the mod's the tints are " + Review.tints(choices(mc))))
                .then(shoot("ch06b_mods_tinted"))
                .then(click())
                .then(pause(4))
                .then(check(() -> Review.decidedAll(choices(mc), false) == 0, () -> "The mod's again left " + describe(mc)))
                // A change that can't be kept: Mine refused, and says why.
                .then(moveTo(() -> Review.rowButton(choices(mc), refusedRow(mc), mine).centre(), 10))
                .then(pause(10))
                .then(check(() -> !Review.rowButton(choices(mc), refusedRow(mc), mine).acts() && !Review.tooltip(choices(mc)).isEmpty(),
                        () -> "the row Mine can't be had for has Mine " + Review.rowButton(choices(mc), refusedRow(mc), mine) + ", tooltip " + Review.tooltip(choices(mc))))
                .then(shoot("ch07_cant_keep"))
                // The row says why in a few words, whole; the full reason is for its tooltip and tour.
                .then(check(() -> !Review.clippedText().contains(label("screen.justenoughstructures.choices.cant_keep")),
                        () -> "a row cuts its reason short: " + Review.clippedText()))
                // The mob's tab, its tour shown in the piece.
                .then(moveTo(() -> Review.tabSpot(choices(mc), "MOBS"), 10))
                .then(click())
                .then(pause(10))
                .then(moveTo(() -> Review.rowSpot(choices(mc), 0), 10))
                .then(click())
                .then(until(() -> Review.previewShown(choices(mc)), 200))
                .then(pause(20))
                .then(check(() -> Review.popup(choices(mc)) != null, () -> "the mob's tour didn't open"))
                .then(shoot("ch08_mob_tour"))
                .then(moveTo(() -> Review.popupButton(choices(mc), label("gui.done")), 10))
                .then(click())
                .then(pause(6))
                // The chest and the spawner the piece has no place for: their own tabs, yours in full in the tooltip.
                .then(run(() -> mc.options.advancedItemTooltips = true))
                .then(moveTo(() -> Review.tabSpot(choices(mc), "CONTAINERS"), 10))
                .then(click())
                .then(pause(10))
                .then(moveTo(() -> Review.slot(choices(mc), 0, false), 10))
                .then(pause(10))
                .then(check(() -> Review.tab(choices(mc)).equals("CONTAINERS") && Review.tooltip(choices(mc)).contains(LOOT)
                        && Review.tooltip(choices(mc)).stream().anyMatch(line -> line.startsWith("Loot: ")),
                        () -> "the Containers tab has " + describe(mc) + ", your chest's tooltip " + Review.tooltip(choices(mc))))
                .then(moveTo(() -> Review.slot(choices(mc), 0, true), 10))
                .then(pause(10))
                .then(check(() -> !Review.tooltip(choices(mc)).isEmpty() && !Review.tooltip(choices(mc)).contains(LOOT),
                        () -> "the mod's side of the chest says " + Review.tooltip(choices(mc))))
                .then(shoot("ch13_container"))
                .then(moveTo(() -> Review.tabSpot(choices(mc), "SPAWNERS"), 10))
                .then(click())
                .then(pause(10))
                .then(moveTo(() -> Review.slot(choices(mc), 0, false), 10))
                .then(pause(10))
                // From 1.21 yours makes it a trial spawner, which shows as one.
                .then(check(() -> Review.tab(choices(mc)).equals("SPAWNERS") && Review.tooltip(choices(mc)).contains(yourSpawner().getName().getString())
                                && Review.tooltip(choices(mc)).contains(BuiltInRegistries.BLOCK.getKey(yourSpawner()).toString()),
                        () -> "the Spawners tab has " + describe(mc) + ", your spawner's tooltip " + Review.tooltip(choices(mc))))
                .then(shoot("ch14_spawner"))
                .then(run(() -> mc.options.advancedItemTooltips = false))
                // The shipwreck's other piece, under the same structure where a pack doesn't replace it.
                .then(moveTo(() -> Review.tabSpot(choices(mc), "BLOCKS"), 10))
                .then(click())
                .then(pause(6))
                .then(skipIf(() -> rowOfPiece(mc, FRONT) < 0, Director.chain(
                        moveTo(() -> Review.rowSpot(choices(mc), rowOfPiece(mc, FRONT)), 10),
                        click(),
                        until(() -> Review.previewShown(choices(mc)), 200),
                        pause(20),
                        shoot("ch09_other_piece"),
                        pressKey(InputConstants.KEY_ESCAPE))))
                // All at once.
                .then(moveTo(() -> Review.centre(Review.button(choices(mc), label("screen.justenoughstructures.choices.all_mine"))), 10))
                .then(click())
                .then(pause(4))
                .then(check(() -> Review.decidedAll(choices(mc), true) == keepable(mc), () -> "Keep all mine left " + describe(mc)))
                .then(moveTo(() -> Review.centre(Review.button(choices(mc), label("screen.justenoughstructures.choices.all_mods"))), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Review.decidedAll(choices(mc), false) == items(mc), () -> "Take all the mod's left " + describe(mc)))
                .then(shoot("ch10_all_mods"))
                .then(moveTo(() -> Review.centre(Review.button(choices(mc), label("gui.cancel"))), 10))
                .then(click())
                .then(until(() -> tools(mc) != null, 100))
                .then(pause(20))
                .then(check(() -> tools(mc) != null && entries(mc).size() >= 2, () -> "Cancel didn't go back to Pack tools with nothing sent: " + mc.screen))
                // The gone piece's changes: The mod's removes them, and Done sends that, which reloads.
                .then(run(() -> pickEntry(mc, null)))
                .then(pause(10))
                .then(moveTo(() -> look(mc), 12))
                .then(click())
                .then(until(() -> choices(mc) != null, 100))
                .then(pause(20))
                .then(check(() -> choices(mc) != null && Review.tab(choices(mc)).equals("REMOVED") && !doneActive(mc)
                        && !Review.rowButton(choices(mc), 0, mine).acts(), () -> "the gone piece's choices are " + describe(mc)))
                // Its row says how many changes go, not again that the piece is gone.
                .then(check(() -> !Review.rowLines(choices(mc)).isEmpty() && !Review.rowLines(choices(mc)).get(0).equals(label("screen.justenoughstructures.choices.gone_piece")),
                        () -> "the gone piece's row says " + Review.rowLines(choices(mc))))
                .then(moveTo(() -> Review.rowButton(choices(mc), 0, mods).centre(), 10))
                .then(click())
                .then(pause(4))
                .then(click())
                .then(pause(4))
                .then(check(() -> Review.decidedAll(choices(mc), false) == 0, () -> "The mod's twice left " + describe(mc)))
                .then(click())
                .then(pause(10))
                .then(check(() -> Review.decidedAll(choices(mc), false) == 2 && doneActive(mc), () -> "The mod's left " + describe(mc)))
                .then(shoot("ch11_remove_gone"))
                .then(moveTo(() -> Review.centre(Review.button(choices(mc), label("gui.done"))), 10))
                .then(click())
                .then(until(() -> tools(mc) != null, 600))
                .then(settle(40, 2400))
                .then(until(() -> tools(mc) != null && entries(mc).stream().noneMatch(entry -> GONE.equals(entry.piece())), 1200))
                .then(check(() -> tools(mc) != null && entries(mc).stream().noneMatch(entry -> GONE.equals(entry.piece())),
                        () -> "the gone piece still needs a look after Done: " + (tools(mc) == null ? mc.screen : entries(mc))))
                .then(pause(20))
                .then(shoot("ch12_after_done"))
                // Back to the mod's own pieces for whatever runs next.
                .then(run(() -> mc.setScreen(null)))
                .then(onServer(mc, server -> leave()))
                .then(command(mc, "reload"))
                .then(settle(40, 2400))
                .then(run(() -> JustEnoughStructures.LOGGER.info("CHOICES done")));
        return d;
    }

    // ------------------------------------------------------------------ the changes, made on the server

    /** Writes changes that don't fit into a folder of their own, and uses it. */
    private static void misfit(MinecraftServer server) {
        StructureTemplate wreck = server.getStructureManager().get(WRECK)
                .orElseThrow(() -> new IllegalStateException(WRECK + " didn't load"));
        List<StructureTemplate.Palette> palettes = ((StructureTemplateAccessor) wreck).justenoughstructures$palettes();
        int palette = Math.min(PALETTE, palettes.size() - 1);
        List<StructureTemplate.StructureBlockInfo> plain = palettes.get(palette).blocks().stream()
                .filter(info -> info.nbt() == null && !info.state().isAir() && info.state() == info.state().getBlock().defaultBlockState()).toList();
        if (plain.size() < 2) {
            throw new IllegalStateException(WRECK + " has " + plain.size() + " plain blocks in palette " + palette);
        }
        StructureTemplate front = server.getStructureManager().get(FRONT).orElseThrow(() -> new IllegalStateException(FRONT + " didn't load"));
        StructureTemplate.StructureBlockInfo frontBlock = ((StructureTemplateAccessor) front).justenoughstructures$palettes().get(0).blocks().stream()
                .filter(info -> info.nbt() == null && !info.state().isAir()).findFirst().orElseThrow(() -> new IllegalStateException(FRONT + " has no plain block"));
        StructureTemplate tower = server.getStructureManager().get(TOWER).orElseThrow(() -> new IllegalStateException(TOWER + " didn't load"));
        StructureTemplate.StructureBlockInfo towerChest = ((StructureTemplateAccessor) tower).justenoughstructures$palettes().get(0).blocks().stream()
                .filter(info -> !ContainerPatches.tableOf(info).isEmpty()).findFirst().orElseThrow(() -> new IllegalStateException(TOWER + " has no chest with a table"));
        try {
            Path dir = Files.createTempDirectory("jes-choices-scenario");
            Files.writeString(dir.resolve("blocks.json"), "{\"patches\": [" + """
                    {"template": "%1$s", "palette": %2$d, "pos": %3$s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%1$s", "palette": %2$d, "pos": %4$s, "original": {"Name": "minecraft:diamond_block"}, "block": {"Name": "minecraft:glass"}},
                    {"template": "%1$s", "palette": 99, "pos": [0, 0, 0], "original": "void", "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%1$s", "palette": %2$d, "pos": [0, 300, 0], "original": "void", "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%6$s", "palette": 0, "pos": %7$s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%5$s", "palette": 0, "pos": [0, 1, 2], "original": {"Name": "minecraft:stone"}, "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%5$s", "palette": 0, "pos": [1, 1, 2], "original": {"Name": "minecraft:stone"}, "block": {"Name": "minecraft:glass"}}
                    """.formatted(WRECK, palette, pos(plain.get(0).pos()), pos(plain.get(plain.size() - 1).pos()), GONE, FRONT, pos(frontBlock.pos())) + "]}");
            // A chest and a spawner where the piece has neither now, and the watchtower's chest, made against
            // another table than the one it has now, so the mod changed it under the change.
            Files.writeString(dir.resolve("containers.json"), "{\"patches\": [" + """
                    {"template": "%s", "pos": %s, "block": "minecraft:chest", "original": "minecraft:chests/shipwreck_supply", "table": "%s"},
                    {"template": "%s", "pos": %s, "block": "%s", "original": "minecraft:chests/simple_dungeon", "table": "%s"}
                    """.formatted(WRECK, pos(plain.get(0).pos()), LOOT, TOWER, pos(towerChest.pos()), SpawnerPatches.blockOf(towerChest), LOOT) + "]}");
            Files.writeString(dir.resolve("spawners.json"), "{\"patches\": [" + """
                    {"template": "%s", "pos": %s, "block": "minecraft:spawner", "original": "", "mob": "minecraft:skeleton"%s}
                    """.formatted(WRECK, pos(plain.get(0).pos()), TrialSpawners.exist() ? ", \"to\": \"minecraft:trial_spawner\"" : "") + "]}");
            Files.writeString(dir.resolve("mobs.json"), "{\"patches\": [" + """
                    {"template": "%s", "pos": [1, 1, 1], "type": "minecraft:zombie", "at": [1.5, 1.0, 1.5]}
                    """.formatted(WRECK) + "]}");
            LootOverrides.setFolder(dir);
        } catch (IOException e) {
            throw new IllegalStateException("Couldn't write the changes", e);
        }
        reloaded();
    }

    private static void leave() {
        LootOverrides.setFolder(null);
        reloaded();
    }

    private static void reloaded() {
        BlockPatches.reloaded();
        ContainerPatches.reloaded();
        SpawnerPatches.reloaded();
        MobPatches.reloaded();
    }

    private static String pos(BlockPos pos) {
        return "[" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "]";
    }

    // ------------------------------------------------------------------ reading the screens

    private static ChoicesScreen choices(Minecraft mc) {
        return mc.screen instanceof ChoicesScreen s ? s : null;
    }

    private static List<NeedsLook.Entry> entries(Minecraft mc) {
        PackToolsState state = (PackToolsState) Reflect.get(tools(mc), "state");
        return state == null ? List.of() : NeedsLook.structures(state);
    }

    /** The entry for this piece, or for a gone piece with {@code piece} null. */
    private static NeedsLook.Entry entry(Minecraft mc, ResourceLocation piece) {
        List<NeedsLook.Entry> entries = entries(mc);
        for (NeedsLook.Entry entry : entries) {
            boolean gone = entry.misfits().stream().allMatch(misfit -> misfit.reason() == Misfits.Reason.NO_PIECE);
            if (piece == null ? gone : !gone && entry.misfits().stream().anyMatch(misfit -> misfit.template().equals(piece))) {
                return entry;
            }
        }
        throw new IllegalStateException("No entry for " + (piece == null ? "the gone piece" : piece) + " among " + entries);
    }

    /** Selects the entry for this piece in Your edits, as clicking its row does. */
    private static void pickEntry(Minecraft mc, ResourceLocation piece) {
        NeedsLook.Entry entry = entry(mc, piece);
        tools(mc).pickFor("overview", "structure:" + (entry.structure() != null ? entry.structure() : entry.piece()));
    }

    /** The key Your edits selects the changed chest by. */
    private static String chestKey(Minecraft mc) {
        PackToolsState state = (PackToolsState) Reflect.get(tools(mc), "state");
        ContainerPatches.Patch patch = state.patches().get(0);
        return "chest:" + patch.template() + "@" + patch.pos().toShortString();
    }

    /** The spawner yours makes: from 1.21 a trial spawner. */
    private static net.minecraft.world.level.block.Block yourSpawner() {
        //? if >=1.21 {
        /*return net.minecraft.world.level.block.Blocks.TRIAL_SPAWNER;
        *///?} else {
        return net.minecraft.world.level.block.Blocks.SPAWNER;
        //?}
    }

    /** The key Your edits selects the changed spawner by. */
    private static String spawnerKey(Minecraft mc) {
        PackToolsState state = (PackToolsState) Reflect.get(tools(mc), "state");
        SpawnerPatches.Patch patch = state.spawners().get(0);
        return "spawner:" + patch.template() + "@" + patch.pos().toShortString();
    }

    /** The middle of the list's first row: the first spot after the kind chips that acts and has no label. */
    private static int[] firstRow(Minecraft mc) {
        List<EditReview.Spot> spots = EditReview.spots(tools(mc));
        String last = label("screen.justenoughstructures.tools.kind.pieces");
        boolean past = false;
        for (EditReview.Spot spot : spots) {
            if (past && spot.acts() && spot.label() == null) {
                return spot.centre();
            }
            past |= last.equals(spot.label());
        }
        throw new IllegalStateException("No row after the kind chips in " + spots);
    }

    /** The middle of the button back to Your edits' list, or null. The open tab has the same label, but doesn't click. */
    private static int[] backToList(Minecraft mc) {
        return EditReview.spots(tools(mc)).stream().filter(spot -> spot.clicks() && SECTION.equals(spot.label())).map(EditReview.Spot::centre)
                .findFirst().orElse(null);
    }

    /** The y of the kind chip with this label's key. */
    private static int chipY(Minecraft mc, String key) {
        String label = label(key);
        return EditReview.spots(tools(mc)).stream().filter(spot -> label.equals(spot.label())).mapToInt(EditReview.Spot::y)
                .findFirst().orElseThrow(() -> new IllegalStateException("No chip " + label));
    }

    /** The Look button beside the list, for the selected structure. */
    private static int[] look(Minecraft mc) {
        int[] at = tools(mc).buttonAt(Component.translatable("screen.justenoughstructures.tools.look").getString());
        if (at == null) {
            throw new IllegalStateException("No Look beside Your edits' list");
        }
        return at;
    }

    /** Whether the list's headings have these in this order. */
    private static boolean headed(Minecraft mc, String first, String then) {
        List<String> headings = tools(mc).headings();
        return headings.indexOf(first) >= 0 && headings.indexOf(then) > headings.indexOf(first);
    }


    /** The middle of a Pack tools tab, by its name's lang key. */
    private static int[] tab(Minecraft mc, String key) {
        String label = label(key);
        return EditReview.spots(tools(mc)).stream().filter(spot -> label.equals(spot.label())).findFirst().map(EditReview.Spot::centre)
                .orElseThrow(() -> new IllegalStateException("No tab " + label));
    }

    /** The top bar's count of what needs a look, a spot that only acts off the Overview, or null if none's drawn. */
    private static int[] topBarCount(Minecraft mc) {
        if (tools(mc) == null) {
            return null;
        }
        return EditReview.spots(tools(mc)).stream().filter(spot -> !spot.clicks() && spot.acts() && spot.h() == 10 && spot.y() < 40)
                .findFirst().map(EditReview.Spot::centre).orElse(null);
    }

    private static boolean doneActive(Minecraft mc) {
        Button done = (Button) Reflect.get(choices(mc), "done");
        return done != null && done.active;
    }

    private static List<String> tabs(Minecraft mc) {
        return Review.groups(choices(mc)).stream().map(group -> String.valueOf(Review.part(group, "tab"))).distinct().toList();
    }

    private static long items(Minecraft mc) {
        return Review.groups(choices(mc)).stream().mapToLong(group -> Review.items(group).size()).sum();
    }

    private static String describe(Minecraft mc) {
        if (choices(mc) == null) {
            return "no choices screen";
        }
        return Review.groups(choices(mc)).stream().map(group -> Review.part(group, "tab") + " " + Review.part(group, "piece") + ": " + Review.name(group)
                + " x" + Review.items(group).size() + " (" + Review.decided(choices(mc), group, true) + " mine, " + Review.decided(choices(mc), group, false)
                + " the mod's)").toList().toString();
    }

    /** The open tab's {@code nth} row of the backhalf's changes made against another block, which Mine can keep. */
    private static int blockRow(Minecraft mc, int nth) {
        return rowWhere(mc, misfit -> misfit.template().equals(WRECK) && misfit.reason() == Misfits.Reason.OTHER_BLOCK, nth);
    }

    /** The open tab's first row Mine can't be had for. */
    private static int refusedRow(Minecraft mc) {
        return rowWhere(mc, misfit -> !com.finndog.justenoughstructures.overrides.Choices.canKeep(misfit.reason()), 0);
    }

    /** The open tab's first row of a piece, or -1. */
    private static int rowOfPiece(Minecraft mc, ResourceLocation piece) {
        List<?> shown = Review.shown(choices(mc));
        for (int i = 0; i < shown.size(); i++) {
            if (((Misfits.Misfit) Review.items(shown.get(i)).get(0)).template().equals(piece)) {
                return i;
            }
        }
        return -1;
    }

    private static int rowWhere(Minecraft mc, java.util.function.Predicate<Misfits.Misfit> wanted, int nth) {
        List<?> shown = Review.shown(choices(mc));
        int seen = 0;
        for (int i = 0; i < shown.size(); i++) {
            if (wanted.test((Misfits.Misfit) Review.items(shown.get(i)).get(0)) && seen++ == nth) {
                return i;
            }
        }
        throw new IllegalStateException("No row " + nth + " of that kind in " + describe(mc));
    }

    /** How many changes Mine can be picked for. */
    private static long keepable(Minecraft mc) {
        return Review.groups(choices(mc)).stream().flatMap(group -> Review.items(group).stream())
                .filter(misfit -> com.finndog.justenoughstructures.overrides.Choices.canKeep(((Misfits.Misfit) misfit).reason())).count();
    }

    /** The middle of one of the tour popup's two slots. */
    private static int[] popupSlot(Minecraft mc, boolean after) {
        Object popup = Review.popup(choices(mc));
        return new int[]{Reflect.getInt(popup, "x") + (after ? 44 : 8) + 8, Reflect.getInt(popup, "y") + 18 + 8};
    }

    /** Moves to a spot and checks the narrator would read {@code expected} there. */
    private static Director.Action narrates(Minecraft mc, String what, java.util.function.Supplier<int[]> where, java.util.function.Supplier<String> expected) {
        return Director.chain(moveTo(where, 10), pause(6),
                check(() -> choices(mc).narration().contains(expected.get()),
                        () -> what + " is narrated as \"" + choices(mc).narration() + "\", not with \"" + expected.get() + "\""));
    }

    private static String label(String key) {
        return Component.translatable(key).getString();
    }
}
