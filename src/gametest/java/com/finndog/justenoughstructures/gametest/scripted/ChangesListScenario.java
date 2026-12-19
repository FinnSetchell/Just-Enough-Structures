package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.chain;
import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.dragBy;
import static com.finndog.justenoughstructures.gametest.scripted.Director.dragTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.skipIf;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Director.wheel;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.command;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.onServer;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.serverUntil;
import static com.finndog.justenoughstructures.gametest.scripted.Review.label;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.offset;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.screen.ChangesScreen;
import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
//? if >=1.21.11 {
/*import net.minecraft.world.entity.monster.zombie.Zombie;
*///?} else {
import net.minecraft.world.entity.monster.Zombie;
//?}
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The Your changes screen, opened in a real edit plot of the pillager outpost after changing it on the
 * server: three blocks of one kind made gold, one of another taken out, one in another piece, a locked
 * jigsaw where there's one, glass put outside every piece, and a zombie added. Its tabs, a tooltip, the
 * views and the preview's camera are looked at; the gold row's tour is stepped through and one block
 * discarded from it; the gold row discarded and kept as a whole; the jigsaw's Keep refused; the
 * zombie's tour; a change made meanwhile comes in with the choices kept; Keep all; then Save puts the
 * gold back and saves the rest, into a folder of the scenario's own. Discard all ends it, and the plot
 * is left.
 */
final class ChangesListScenario {
    private static final ResourceLocation OUTPOST = Ids.parse("minecraft:pillager_outpost");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final int GOLD = 3;
    /** The loot table the chest put in is given. */
    private static final String LOOT = "minecraft:chests/simple_dungeon";

    /** What the server changed, for the checks: each kind of change's block before. */
    private static final Map<String, Block> MADE = new LinkedHashMap<>();
    /** The folder saves go to while the scenario runs. */
    private static Path folder;

    private ChangesListScenario() {
    }

    static Director build(Minecraft mc) {
        boolean advanced = mc.options.advancedItemTooltips;
        String keep = label("screen.justenoughstructures.changes.keep");
        String discard = label("screen.justenoughstructures.changes.discard");
        String gold = Blocks.GOLD_BLOCK.getName().getString();
        Director d = new Director(mc);
        d.then(run(MADE::clear))
                .then(run(FAILED::clear))
                .then(command(mc, "jes edit load " + OUTPOST))
                .then(serverUntil(mc, server -> EditSessions.placed(OUTPOST) != null
                        && EditPlots.level(server) == EditReview.player(mc, server).level(), 2400, "the outpost to be placed in its plot"))
                .then(pause(60))
                .then(onServer(mc, ChangesListScenario::change))
                .then(pause(10))
                .then(command(mc, "jes edit changes"))
                .then(until(() -> list(mc) != null, 400))
                .then(check(() -> list(mc) != null, () -> "/jes edit changes didn't open the list, " + mc.screen + " is open"))
                .then(until(() -> Review.previewShown(list(mc)), 600))
                .then(check(() -> Review.previewShown(list(mc)), () -> "the first piece's preview never came"))
                .then(check(() -> Review.tab(list(mc)).equals("BLOCKS") && Review.shown(list(mc)).size() >= 3, () -> "the Blocks tab has " + describe(mc)))
                .then(check(() -> tabs(mc).contains("MOBS"), () -> "no Mobs tab for the zombie: " + describe(mc)))
                .then(check(() -> goldGroup(mc) != null && Review.items(goldGroup(mc)).size() == GOLD && Review.decided(list(mc), goldGroup(mc), true) == GOLD,
                        () -> "the gold row isn't " + GOLD + " blocks kept: " + describe(mc)))
                // A trial spawner is filed with the spawners, under its mob.
                .then(check(() -> !MADE.containsKey("trial") || Review.groups(list(mc)).stream().anyMatch(group -> String.valueOf(Review.part(group, "tab")).equals("SPAWNERS")
                                && Review.name(group).contains(StructureNames.mob("minecraft:breeze").getString())),
                        () -> "no Spawners row for the breeze trial spawner: " + Review.groups(list(mc)).stream().map(group -> Review.part(group, "tab") + " " + Review.name(group)).toList()))
                .then(pause(30))
                .then(shoot("cl01_list"))
                // Rows say why in a few words, whole, and each tab counts the changes in it.
                .then(check(() -> Stream.of("jigsaw", "outside", "code_built").map(key -> label("screen.justenoughstructures.changes." + key)).noneMatch(Review.clippedText()::contains),
                        () -> "a row cuts its reason short: " + Review.clippedText()))
                .then(check(() -> Review.tabCountProblem(list(mc)) == null, () -> Review.tabCountProblem(list(mc))))
                .then(check(() -> Review.headerProblem(list(mc)) == null, () -> Review.headerProblem(list(mc))))
                // At GUI scale 4 on a 1920 by 1080 window, the view buttons' labels show in full.
                .then(run(() -> Review.layoutAs(mc, 480, 270)))
                .then(pause(3))
                .then(check(() -> Review.viewButtonsProblem(list(mc)) == null, () -> "at 480 by 270, " + Review.viewButtonsProblem(list(mc))))
                .then(run(() -> Review.layoutBack(mc)))
                .then(pause(3))
                // The tooltip of the gold row's second slot: the gold block alone, with its id.
                .then(run(() -> mc.options.advancedItemTooltips = true))
                .then(moveTo(() -> Review.slot(list(mc), goldRow(mc), true), 12))
                .then(pause(10))
                .then(check(() -> Review.tooltip(list(mc)).size() >= 2 && Review.tooltip(list(mc)).get(0).equals(gold)
                                && Review.tooltip(list(mc)).contains("minecraft:gold_block") && Review.tooltip(list(mc)).stream().noneMatch(line -> line.equals(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(MADE.get("gold")).toString())),
                        () -> "the gold slot's tooltip is " + Review.tooltip(list(mc))))
                .then(shoot("cl02_tooltip"))
                .then(moveTo(() -> Review.slot(list(mc), goldRow(mc), false), 6))
                .then(pause(6))
                .then(check(() -> !Review.tooltip(list(mc)).isEmpty() && !Review.tooltip(list(mc)).get(0).equals(gold),
                        () -> "the first slot's tooltip is the gold one: " + Review.tooltip(list(mc))))
                // Before and after.
                .then(moveTo(() -> Review.viewButton(list(mc), 0), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Review.view(list(mc)) == 0, () -> "Before didn't show the piece as it was"))
                .then(shoot("cl03_before"))
                .then(moveTo(() -> Review.viewButton(list(mc), 1), 10))
                .then(click())
                .then(pause(6))
                .then(check(() -> Review.view(list(mc)) == 1, () -> "After didn't show the piece as it is"))
                // Turned and zoomed by hand, and panned.
                .then(moveTo(() -> Review.previewMiddle(list(mc)), 10))
                .then(dragBy(-80, 20, 16))
                .then(wheel(2))
                .then(dragTo(() -> offset(Review.previewMiddle(list(mc)), 30, 10), 10, InputConstants.MOUSE_BUTTON_RIGHT))
                .then(pause(10))
                // The list's piece names: In no piece shows the changes outside every piece, all tinted, and the
                // gold row's piece name shows that piece with all its changes tinted.
                .then(skipIf(() -> !MADE.containsKey("glass"), chain(
                        moveTo(() -> Review.header(list(mc), label("screen.justenoughstructures.changes.no_piece_group")), 10),
                        click(),
                        pause(20),
                        soft(() -> "loose".equals(Reflect.get(list(mc), "shownPiece")) && looseTinted(mc) == looseCount(mc),
                                () -> "In no piece shows " + Reflect.get(list(mc), "shownPiece") + " with tints " + Review.tints(list(mc))),
                        shoot("cl03c_in_no_piece"))))
                .then(moveTo(() -> Review.header(list(mc), pieceName(goldGroup(mc))), 10))
                .then(click())
                .then(until(() -> Review.previewShown(list(mc)), 200))
                .then(pause(20))
                .then(soft(() -> Review.part(goldGroup(mc), "piece").equals(Reflect.get(list(mc), "shownPiece"))
                                && Review.tints(list(mc)).getOrDefault("YOURS", 0) >= GOLD,
                        () -> "the gold row's piece name shows " + Reflect.get(list(mc), "shownPiece") + " with tints " + Review.tints(list(mc))))
                .then(shoot("cl03d_piece_name"))
                // A piece still on its way when the changes in no piece are shown: they keep their tint.
                .then(skipIf(() -> !MADE.containsKey("glass"), chain(
                        run(() -> lateThenLoose(mc)),
                        pause(60),
                        // Tinted again, as any choice or view does, after the piece's reply.
                        moveTo(() -> Review.viewButton(list(mc), 0), 10),
                        click(),
                        pause(10),
                        soft(() -> looseTinted(mc) == looseCount(mc), () -> "after a piece came late, " + looseTinted(mc) + " of the "
                                + looseCount(mc) + " changes in no piece are tinted"),
                        shoot("cl03b_loose_tinted"))))
                // The gold row's tour: its first block, then on and back.
                .then(moveTo(() -> Review.rowSpot(list(mc), goldRow(mc)), 10))
                .then(click())
                .then(pause(30))
                .then(check(() -> Review.popup(list(mc)) != null && Review.tourIndex(list(mc)) == 0 && Reflect.getInt(Review.popup(list(mc)), "count") == GOLD,
                        () -> "the gold row's tour isn't at its first of " + GOLD + " blocks"))
                .then(tourChecked(mc, "first gold block"))
                .then(shoot("cl04_tour"))
                .then(moveTo(() -> Review.popupButton(list(mc), label("screen.justenoughstructures.popup_next")), 10))
                .then(click())
                .then(pause(30))
                .then(check(() -> Review.tourIndex(list(mc)) == 1, () -> "the next arrow went to block " + Review.tourIndex(list(mc))))
                .then(tourChecked(mc, "second gold block"))
                .then(shoot("cl05_tour_next"))
                // Discard for this block alone.
                .then(moveTo(() -> Review.popupButton(list(mc), discard), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Review.decided(list(mc), goldGroup(mc), false) == 1 && Review.decided(list(mc), goldGroup(mc), true) == GOLD - 1,
                        () -> "Discard in the tour decided " + Review.decided(list(mc), goldGroup(mc), false) + " gold blocks"))
                .then(tourChecked(mc, "discarded gold block"))
                .then(moveTo(() -> Review.popupButton(list(mc), label("screen.justenoughstructures.popup_previous")), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Review.tourIndex(list(mc)) == 0, () -> "the back arrow went to block " + Review.tourIndex(list(mc))))
                .then(pause(20))
                .then(tourChecked(mc, "first gold block again"))
                .then(moveTo(() -> Review.slot(list(mc), goldRow(mc), true), 4))
                .then(moveTo(() -> popupSlot(mc, true), 10))
                .then(pause(6))
                .then(check(() -> !Review.tooltip(list(mc)).isEmpty() && Review.tooltip(list(mc)).get(0).equals(gold), () -> "the popup's gold slot says " + Review.tooltip(list(mc))))
                .then(shoot("cl06_tour_block_discarded"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(pause(10))
                .then(check(() -> list(mc) != null && Review.popup(list(mc)) == null, () -> "Escape didn't end only the tour: " + mc.screen))
                .then(run(() -> mc.options.advancedItemTooltips = advanced))
                // The whole row: Discard, then Keep, then Discard again.
                .then(rowClick(mc, discard))
                .then(check(() -> Review.decided(list(mc), goldGroup(mc), false) == GOLD, () -> "the row's Discard left " + describe(mc)))
                .then(shoot("cl07_row_discarded"))
                // The discarded ones tinted orange beside the rest, and Discard shown and read as the picked side.
                .then(soft(() -> Review.tints(list(mc)).getOrDefault("MODS", 0) == GOLD, () -> "with the gold row discarded the tints are "
                        + Review.tints(list(mc))))
                .then(soft(() -> Review.narration(list(mc), Review.rowButton(list(mc), goldRow(mc), discard).centre()).startsWith(selected())
                                && !Review.narration(list(mc), Review.rowButton(list(mc), goldRow(mc), keep).centre()).startsWith(selected()),
                        () -> "the picked Discard is read as " + Review.narration(list(mc), Review.rowButton(list(mc), goldRow(mc), discard).centre())))
                .then(moveTo(() -> Review.rowButton(list(mc), goldRow(mc), keep).centre(), 10))
                .then(pause(10))
                .then(shoot("cl07b_picked_and_hovered"))
                .then(rowClick(mc, keep))
                .then(check(() -> Review.decided(list(mc), goldGroup(mc), true) == GOLD, () -> "the row's Keep left " + describe(mc)))
                .then(rowClick(mc, discard))
                // The locked jigsaw: listed once, Keep refused with the reason.
                .then(skipIf(() -> !MADE.containsKey("lapis"), chain(
                        check(() -> Review.items(Review.shown(list(mc)).get(jigsawRow(mc))).size() == 1, () -> "the jigsaw is listed more than once: " + describe(mc)),
                        check(() -> !Review.rowButton(list(mc), jigsawRow(mc), keep).acts() && Review.rowButton(list(mc), jigsawRow(mc), discard).acts(),
                                () -> "the jigsaw's Keep can be pressed, or its Discard can't"),
                        check(() -> Review.decided(list(mc), Review.shown(list(mc)).get(jigsawRow(mc)), null) == 1, () -> "the jigsaw starts decided"),
                        moveTo(() -> Review.rowButton(list(mc), jigsawRow(mc), keep).centre(), 10),
                        pause(10),
                        check(() -> Review.tooltip(list(mc)).contains(label("screen.justenoughstructures.changes.jigsaw")), () -> "Keep says " + Review.tooltip(list(mc))),
                        shoot("cl08_jigsaw"))))
                // The chest: its own tab, its loot table named on the row and given in full in the tooltip.
                .then(run(() -> mc.options.advancedItemTooltips = true))
                .then(moveTo(() -> Review.tabSpot(list(mc), "CONTAINERS"), 10))
                .then(click())
                .then(pause(10))
                .then(moveTo(() -> Review.slot(list(mc), 0, true), 10))
                .then(pause(10))
                .then(check(() -> Review.tab(list(mc)).equals("CONTAINERS") && Review.name(Review.shown(list(mc)).get(0)).startsWith("Loot: ")
                        && Review.tooltip(list(mc)).contains(LOOT) && Review.tooltip(list(mc)).stream().anyMatch(line -> line.startsWith("Loot: ")),
                        () -> "the Containers tab has " + describe(mc) + ", its chest's tooltip " + Review.tooltip(list(mc))))
                .then(shoot("cl12_loot_tooltip"))
                // The spawner: its own tab, the mob it spawns in the tooltip.
                .then(moveTo(() -> Review.tabSpot(list(mc), "SPAWNERS"), 10))
                .then(click())
                .then(pause(10))
                .then(moveTo(() -> Review.slot(list(mc), Review.row(list(mc), label("entity.minecraft.zombie")), true), 10))
                .then(pause(10))
                .then(check(() -> Review.tab(list(mc)).equals("SPAWNERS") && Review.tooltip(list(mc)).contains("minecraft:spawner")
                        && Review.tooltip(list(mc)).stream().anyMatch(line -> line.contains(label("entity.minecraft.zombie"))),
                        () -> "the Spawners tab has " + describe(mc) + ", its spawner's tooltip " + Review.tooltip(list(mc))))
                // From 1.21, the trial spawner beside it, as a trial spawner making breezes.
                .then(skipIf(() -> !MADE.containsKey("trial"), Director.chain(
                        moveTo(() -> Review.slot(list(mc), Review.row(list(mc), label("entity.minecraft.breeze")), true), 10),
                        pause(10),
                        check(() -> Review.tooltip(list(mc)).contains("minecraft:trial_spawner"), () -> "the trial spawner's tooltip is " + Review.tooltip(list(mc))),
                        shoot("cl_trial_spawner"))))
                .then(shoot("cl13_spawner_tooltip"))
                .then(run(() -> mc.options.advancedItemTooltips = advanced))
                // The zombie: its tab, Discard refused, and its tour in the piece as it is now.
                .then(moveTo(() -> Review.tabSpot(list(mc), "MOBS"), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Review.tab(list(mc)).equals("MOBS") && !Review.rowButton(list(mc), 0, discard).acts(), () -> "the Mobs tab has " + describe(mc)))
                // From Before, so the tour has to turn to After to show the zombie.
                .then(moveTo(() -> Review.viewButton(list(mc), 0), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Review.view(list(mc)) == 0, () -> "Before didn't show before the zombie's tour"))
                .then(moveTo(() -> Review.rowSpot(list(mc), 0), 10))
                .then(click())
                .then(until(() -> Review.previewShown(list(mc)), 200))
                .then(pause(30))
                .then(check(() -> Review.popup(list(mc)) != null && Review.view(list(mc)) == 1, () -> "the zombie's tour isn't open in After"))
                .then(tourChecked(mc, "zombie"))
                .then(shoot("cl09_mob_tour"))
                .then(moveTo(() -> Review.popupButton(list(mc), label("gui.done")), 10))
                .then(click())
                .then(pause(6))
                .then(moveTo(() -> Review.tabSpot(list(mc), "BLOCKS"), 10))
                .then(click())
                .then(pause(10))
                // Someone changes the plot meanwhile, with the gold row's tour open: the list comes again where
                // it is, the tour and the choices kept.
                .then(moveTo(() -> Review.rowSpot(list(mc), goldRow(mc)), 10))
                .then(click())
                .then(pause(10))
                .then(onServer(mc, ChangesListScenario::changeMore))
                .then(command(mc, "jes edit changes"))
                .then(until(() -> list(mc) != null && rowWith(mc, Blocks.DIAMOND_BLOCK.getName().getString()) >= 0, 200))
                .then(pause(20))
                .then(check(() -> rowWith(mc, Blocks.DIAMOND_BLOCK.getName().getString()) >= 0 && Review.decided(list(mc), goldGroup(mc), false) == GOLD,
                        () -> "the update left " + describe(mc)))
                .then(check(() -> Review.popup(list(mc)) != null && Review.tourIndex(list(mc)) == 0, () -> "the update closed the gold row's tour"))
                .then(shoot("cl10_update"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(pause(6))
                // Keep all, then the gold row discarded again for the save.
                .then(moveTo(() -> Review.centre(Review.button(list(mc), label("screen.justenoughstructures.changes.keep_all"))), 10))
                .then(click())
                .then(pause(6))
                .then(check(() -> Review.decidedAll(list(mc), false) == 0, () -> "Keep all left " + Review.decidedAll(list(mc), false) + " discarded"))
                .then(rowClick(mc, discard))
                .then(pause(10))
                .then(shoot("cl11_before_save"))
                // Save: the gold put back at every copy, the rest saved, the list closed.
                .then(onServer(mc, server -> useFolder()))
                .then(moveTo(() -> Review.centre(saveButton(mc)), 10))
                .then(click())
                .then(until(() -> mc.screen == null, 200))
                .then(check(() -> mc.screen == null, () -> "Save left " + mc.screen + " open"))
                .then(serverUntil(mc, server -> EditSessions.changes(EditReview.player(mc, server)).stream()
                        .noneMatch(change -> change.after() != null && change.after().is(Blocks.GOLD_BLOCK)), 400, "the discarded gold to be put back"))
                .then(check(() -> Files.exists(folder.resolve("blocks.json")), () -> "Save wrote nothing to " + folder))
                // Discard all only marks every block as discarded, like Keep all.
                .then(command(mc, "jes edit changes"))
                .then(until(() -> list(mc) != null, 400))
                .then(pause(20))
                .then(moveTo(() -> Review.centre(Review.button(list(mc), label("screen.justenoughstructures.changes.discard_all"))), 10))
                .then(click())
                .then(pause(10))
                .then(soft(() -> list(mc) != null && blocksNotDiscarded(mc) == 0, () -> "Discard all " + (list(mc) == null ? "closed the list"
                        : "left " + describe(mc))))
                .then(skipIf(() -> list(mc) == null, shoot("cl14_discard_all")))
                // Start over, once confirmed: everything thrown away, mobs too, and the outpost placed again.
                .then(skipIf(() -> list(mc) == null, chain(
                        moveTo(() -> Review.centre(Review.button(list(mc), label("screen.justenoughstructures.changes.start_over"))), 10),
                        click(),
                        until(() -> mc.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen, 40),
                        pause(10),
                        shoot("cl15_start_over_confirm"),
                        moveTo(() -> Review.centre(Review.button(mc.screen, label("gui.yes"))), 10),
                        click())))
                .then(until(() -> mc.screen == null, 100))
                .then(check(() -> mc.screen == null, () -> "Starting over left " + mc.screen + " open"))
                .then(serverUntil(mc, server -> EditSessions.changes(EditReview.player(mc, server)).isEmpty(), 400, "the discard to put the outpost back"))
                .then(command(mc, "jes edit leave"))
                .then(serverUntil(mc, server -> EditPlots.level(server) != EditReview.player(mc, server).level(), 400, "the player to leave the plot"))
                .then(onServer(mc, server -> leaveFolder()))
                .then(check(() -> FAILED.isEmpty(), () -> "failed: " + FAILED))
                .then(run(() -> JustEnoughStructures.LOGGER.info("CHANGES_LIST done: {}", MADE.keySet())));
        return d;
    }

    /** Checks that don't stop the run, so one run shows each that fails; the run fails at the end if any did. */
    private static final List<String> FAILED = new ArrayList<>();

    private static Director.Action soft(java.util.function.BooleanSupplier ok, java.util.function.Supplier<String> problem) {
        return run(() -> {
            if (!ok.getAsBoolean()) {
                String said = problem.get();
                FAILED.add(said);
                JustEnoughStructures.LOGGER.error("CHANGES_LIST check failed: {}", said);
            }
        });
    }

    /** The tour's step tinted by its side alone, and the camera turned to it. */
    private static Director.Action tourChecked(Minecraft mc, String what) {
        return soft(() -> Review.tourProblem(list(mc)) == null, () -> "at the " + what + ", " + Review.tourProblem(list(mc)));
    }

    private static String pieceName(Object group) {
        return ((net.minecraft.network.chat.Component) Review.part(group, "pieceName")).getString();
    }

    private static String selected() {
        return label("narrator.select").replace("%s", "").trim();
    }

    /**
     * Shows another piece, asked for again, and before it comes the changes in no piece: the piece's
     * reply comes after they're shown.
     */
    @SuppressWarnings("unchecked")
    private static void lateThenLoose(Minecraft mc) {
        ChangesScreen screen = list(mc);
        String first = (String) Reflect.get(screen, "shownPiece");
        Reflect.invoke(screen, "showWholePiece", "loose");
        ((Map<String, ?>) Reflect.get(screen, "pieces")).remove(first);
        Reflect.invoke(screen, "showWholePiece", first);
        Reflect.invoke(screen, "showWholePiece", "loose");
    }

    private static int looseTinted(Minecraft mc) {
        return Review.tints(list(mc)).values().stream().mapToInt(Integer::intValue).sum();
    }

    /** The changes in no piece, in the open tab. */
    private static int looseCount(Minecraft mc) {
        return Review.shown(list(mc)).stream().filter(group -> "loose".equals(Review.part(group, "piece"))).mapToInt(group -> Review.items(group).size()).sum();
    }

    /** Blocks kept or undecided, over the Blocks tab. */
    private static long blocksNotDiscarded(Minecraft mc) {
        return Review.groups(list(mc)).stream().filter(group -> String.valueOf(Review.part(group, "tab")).equals("BLOCKS"))
                .mapToLong(group -> Review.items(group).size() - Review.decided(list(mc), group, false)).sum();
    }

    /** Clicks a button on the gold row and waits a moment. */
    private static Director.Action rowClick(Minecraft mc, String label) {
        return chain(moveTo(() -> Review.rowButton(list(mc), goldRow(mc), label).centre(), 10), click(), pause(6));
    }


    // ------------------------------------------------------------------ the changes, made on the server

    /**
     * Makes the changes: three spots of the most common plain block in one piece made gold, a spot of
     * another kind there taken out, one spot in another piece made emerald where there is one, and glass
     * in the air outside every piece, a chest with a loot table and a zombie spawner, and a zombie where the
     * block was taken out.
     */
    private static void change(MinecraftServer server) {
        PlacedStructure placed = EditSessions.placed(OUTPOST);
        ServerLevel level = EditPlots.level(server);
        BoundingBox shown = placed.shown();
        // Each piece's plain spots, by block, one place in the plot for each spot.
        Map<String, Map<Block, Map<PlacedStructure.Spot, BlockPos>>> byPiece = new LinkedHashMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(shown.minX(), shown.minY(), shown.minZ(), shown.maxX(), shown.maxY(), shown.maxZ())) {
            PlacedStructure.Change owner = placed.spotAt(pos);
            BlockState here = level.getBlockState(pos);
            if (owner == null || here != owner.block() || here.isAir() || here.hasBlockEntity() || here.is(Blocks.JIGSAW)
                    || !here.isCollisionShapeFullBlock(level, pos)) {
                continue;
            }
            String piece = owner.piece().template().id() + "#" + owner.piece().palette();
            byPiece.computeIfAbsent(piece, key -> new LinkedHashMap<>()).computeIfAbsent(here.getBlock(), key -> new LinkedHashMap<>())
                    .putIfAbsent(PlacedStructure.Spot.of(owner), pos.immutable());
        }
        String main = null;
        Block common = null;
        int most = 0;
        for (Map.Entry<String, Map<Block, Map<PlacedStructure.Spot, BlockPos>>> piece : byPiece.entrySet()) {
            for (Map.Entry<Block, Map<PlacedStructure.Spot, BlockPos>> block : piece.getValue().entrySet()) {
                if (block.getValue().size() > most && block.getKey() != Blocks.GOLD_BLOCK && block.getKey() != Blocks.EMERALD_BLOCK) {
                    most = block.getValue().size();
                    main = piece.getKey();
                    common = block.getKey();
                }
            }
        }
        if (most < GOLD + 1) {
            throw new IllegalStateException("No piece of the outpost has " + (GOLD + 1) + " plain spots of one block: " + byPiece.keySet());
        }
        List<BlockPos> gold = new ArrayList<>(byPiece.get(main).get(common).values()).subList(0, GOLD);
        gold.forEach(pos -> level.setBlock(pos, Blocks.GOLD_BLOCK.defaultBlockState(), FLAGS));
        MADE.put("gold", common);
        // A spot of another block taken out, or one more of the same where the piece has no other.
        Map<Block, Map<PlacedStructure.Spot, BlockPos>> mainBlocks = byPiece.get(main);
        Block common0 = common;
        Block takenOut = mainBlocks.keySet().stream().filter(block -> block != common0).findFirst().orElse(common);
        BlockPos outPos = takenOut == common ? new ArrayList<>(mainBlocks.get(common).values()).get(GOLD) : mainBlocks.get(takenOut).values().iterator().next();
        level.setBlock(outPos, Blocks.AIR.defaultBlockState(), FLAGS);
        MADE.put("air", takenOut);
        // A zombie added where the block was taken out, standing still.
        Zombie zombie = new Zombie(level);
        zombie.setPos(outPos.getX() + 0.5, outPos.getY(), outPos.getZ() + 0.5);
        zombie.setNoAi(true);
        zombie.setPersistenceRequired();
        level.addFreshEntity(zombie);
        // A chest with a loot table and a zombie spawner in place of two more of its spots.
        List<BlockPos> spots = new ArrayList<>(byPiece.get(main).get(common).values());
        if (spots.size() < GOLD + 4) {
            throw new IllegalStateException(main + " has too few spots of " + common + " for a chest and a spawner too");
        }
        setblock(server, level, spots.get(GOLD + 1), "minecraft:chest{LootTable:\"" + LOOT + "\"}");
        setblock(server, level, spots.get(GOLD + 2), "minecraft:spawner{SpawnData:{entity:{id:\"minecraft:zombie\"}}}");
        MADE.put("chest", common);
        MADE.put("spawner", common);
        // From 1.21 a trial spawner too, making breezes.
        //? if >=1.21 {
        /*setblock(server, level, spots.get(GOLD + 3), "minecraft:trial_spawner{normal_config:{spawn_potentials:[{weight:1,data:{entity:{id:\"minecraft:breeze\"}}}]}}");
        MADE.put("trial", common);
        *///?}
        String mainPiece = main;
        byPiece.entrySet().stream().filter(piece -> !piece.getKey().equals(mainPiece)).findFirst().ifPresent(other -> {
            Map.Entry<Block, Map<PlacedStructure.Spot, BlockPos>> block = other.getValue().entrySet().iterator().next();
            level.setBlock(block.getValue().values().iterator().next(), Blocks.EMERALD_BLOCK.defaultBlockState(), FLAGS);
            MADE.put("emerald", block.getKey());
        });
        // A locked jigsaw changed: listed, and left out of a save.
        for (BlockPos pos : BlockPos.betweenClosed(shown.minX(), shown.minY(), shown.minZ(), shown.maxX(), shown.maxY(), shown.maxZ())) {
            PlacedStructure.Change owner = placed.spotAt(pos);
            if (owner != null && owner.block().is(Blocks.JIGSAW) && shown.isInside(pos)) {
                level.setBlock(pos, Blocks.LAPIS_BLOCK.defaultBlockState(), FLAGS);
                MADE.put("lapis", level.getBlockState(pos).getBlock());
                break;
            }
        }
        BoundingBox area = placed.area();
        BlockPos outside = null;
        for (BlockPos pos : BlockPos.betweenClosed(area.minX(), area.maxY() - 1, area.minZ(), area.maxX(), area.maxY() - 1, area.maxZ())) {
            if (placed.spotAt(pos) == null && !placed.inCodeBuilt(pos) && level.getBlockState(pos).isAir()) {
                outside = pos.immutable();
                break;
            }
        }
        if (outside == null) {
            throw new IllegalStateException("The outpost's plot has no empty spot outside every piece at its top");
        }
        level.setBlock(outside, Blocks.GLASS.defaultBlockState(), FLAGS);
        MADE.put("glass", Blocks.AIR);
        JustEnoughStructures.LOGGER.info("CHANGES_LIST made {} in {}, glass at {}", MADE, main, outside);
    }

    /** Places a block with its data by the game's own command, which reads the data the same on every version. */
    private static void setblock(MinecraftServer server, ServerLevel level, BlockPos pos, String block) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + block);
        if (!level.getBlockState(pos).hasBlockEntity()) {
            throw new IllegalStateException("setblock left " + level.getBlockState(pos) + " at " + pos);
        }
    }

    /** One more change, as another player in the plot might make: a spot of the main block made diamond. */
    private static void changeMore(MinecraftServer server) {
        PlacedStructure placed = EditSessions.placed(OUTPOST);
        ServerLevel level = EditPlots.level(server);
        BoundingBox shown = placed.shown();
        Block common = MADE.get("gold");
        for (BlockPos pos : BlockPos.betweenClosed(shown.minX(), shown.minY(), shown.minZ(), shown.maxX(), shown.maxY(), shown.maxZ())) {
            PlacedStructure.Change owner = placed.spotAt(pos);
            if (owner != null && level.getBlockState(pos).is(common) && owner.block().is(common)) {
                level.setBlock(pos, Blocks.DIAMOND_BLOCK.defaultBlockState(), FLAGS);
                return;
            }
        }
        throw new IllegalStateException("No spot of " + common + " left to make diamond");
    }

    /** Saves go to a folder of the scenario's own, so the mod's pieces are left as they are. */
    private static void useFolder() {
        try {
            folder = Files.createTempDirectory("jes-changes-scenario");
        } catch (IOException e) {
            throw new IllegalStateException("Couldn't make a folder for the save", e);
        }
        LootOverrides.setFolder(folder);
        BlockPatches.reloaded();
        MobPatches.reloaded();
    }

    private static void leaveFolder() {
        LootOverrides.setFolder(null);
        BlockPatches.reloaded();
        MobPatches.reloaded();
    }

    // ------------------------------------------------------------------ reading the list

    private static ChangesScreen list(Minecraft mc) {
        return mc.screen instanceof ChangesScreen s ? s : null;
    }

    private static List<String> tabs(Minecraft mc) {
        return Review.groups(list(mc)).stream().map(group -> String.valueOf(Review.part(group, "tab"))).distinct().toList();
    }

    private static String describe(Minecraft mc) {
        if (list(mc) == null) {
            return "no list";
        }
        List<String> out = new ArrayList<>();
        for (Object group : Review.groups(list(mc))) {
            out.add(Review.part(group, "tab") + " " + Review.part(group, "piece") + ": " + Review.name(group) + " x" + Review.items(group).size()
                    + " (" + Review.decided(list(mc), group, true) + " kept, " + Review.decided(list(mc), group, false) + " discarded)");
        }
        return String.join("; ", out);
    }

    /** The index, in the open tab, of the row whose name has this text, or -1. */
    private static int rowWith(Minecraft mc, String text) {
        List<?> shown = Review.shown(list(mc));
        for (int i = 0; i < shown.size(); i++) {
            if (Review.name(shown.get(i)).contains(text)) {
                return i;
            }
        }
        return -1;
    }

    /** The row of blocks made gold, in the open tab. */
    private static int goldRow(Minecraft mc) {
        return Review.row(list(mc), " → " + Blocks.GOLD_BLOCK.getName().getString());
    }

    private static Object goldGroup(Minecraft mc) {
        return Review.groups(list(mc)).stream().filter(group -> Review.name(group).endsWith(" → " + Blocks.GOLD_BLOCK.getName().getString())).findFirst().orElse(null);
    }

    private static int jigsawRow(Minecraft mc) {
        return Review.row(list(mc), Blocks.LAPIS_BLOCK.getName().getString());
    }

    /** The middle of one of the tour popup's two slots. */
    private static int[] popupSlot(Minecraft mc, boolean after) {
        Object popup = Review.popup(list(mc));
        return new int[]{Reflect.getInt(popup, "x") + (after ? 44 : 8) + 8, Reflect.getInt(popup, "y") + 18 + 8};
    }

    private static net.minecraft.client.gui.components.Button saveButton(Minecraft mc) {
        String start = label("screen.justenoughstructures.changes.save").replace("%s", "").trim();
        return list(mc).children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.Button button
                        && button.getMessage().getString().startsWith(start)).map(child -> (net.minecraft.client.gui.components.Button) child)
                .findFirst().orElseThrow(() -> new IllegalStateException("No Save button"));
    }
}
