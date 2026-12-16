package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.chain;
import static com.finndog.justenoughstructures.gametest.scripted.Director.dragBy;
import static com.finndog.justenoughstructures.gametest.scripted.Director.dragTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.skipIf;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Director.wheel;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.command;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.onServer;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.serverUntil;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.widget;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.offset;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.screen.ChangeRows;
import com.finndog.justenoughstructures.client.screen.ChangesScreen;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The Your changes list, opened in a real edit plot of the pillager outpost after changing it on the
 * server: three blocks of one kind made gold, one of another taken out, one in another piece, a locked
 * jigsaw where there's one, and glass put outside every piece. Then its rows are hovered, shown and
 * clicked, the popup stepped through and one block undone from it, the preview turned, panned, zoomed
 * and shown as it was, the changes in no piece picked, a whole row undone, a piece's only change undone
 * from its popup, and the rest undone down to an empty list. The plot is discarded and left at the end.
 */
final class ChangesListScenario {
    private static final ResourceLocation OUTPOST = Ids.parse("minecraft:pillager_outpost");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final int ROW = 20;
    private static final int HEADER = 13;
    private static final int GOLD = 3;

    /** What the server changed, for the checks: each kind of change's block before. */
    private static final Map<String, Block> MADE = new LinkedHashMap<>();

    private ChangesListScenario() {
    }

    static Director build(Minecraft mc) {
        boolean advanced = mc.options.advancedItemTooltips;
        Director d = new Director(mc);
        d.then(run(MADE::clear))
                .then(command(mc, "jes edit load " + OUTPOST))
                .then(serverUntil(mc, server -> EditSessions.placed(OUTPOST) != null
                        && EditPlots.level(server) == EditReview.player(mc, server).level(), 2400, "the outpost to be placed in its plot"))
                .then(pause(60))
                .then(onServer(mc, ChangesListScenario::change))
                .then(pause(10))
                .then(command(mc, "jes edit changes"))
                .then(until(() -> list(mc) != null, 400))
                .then(check(() -> list(mc) != null, () -> "/jes edit changes didn't open the list, " + mc.screen + " is open"))
                .then(until(() -> previewShown(mc), 600))
                .then(check(() -> previewShown(mc), () -> "the first piece's preview never came"))
                .then(check(() -> groups(mc).size() >= 2 && rowCount(mc) >= 3, () -> "the list has " + describe(mc)))
                .then(pause(30))
                .then(shoot("cl01_list"))
                // The gold row's tooltip, with the ids advanced tooltips add.
                .then(run(() -> mc.options.advancedItemTooltips = true))
                .then(moveTo(() -> rowSpot(mc, goldRow(mc)), 12))
                .then(pause(10))
                .then(shoot("cl02_row_tooltip"))
                // Before and after.
                .then(moveTo(() -> widget(list(mc), "beforeButton"), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Reflect.get(list(mc), "showingBefore").equals(true), () -> "Before didn't show the piece as it was"))
                .then(shoot("cl03_before"))
                .then(moveTo(() -> widget(list(mc), "afterButton"), 10))
                .then(click())
                .then(pause(6))
                .then(check(() -> Reflect.get(list(mc), "showingBefore").equals(false), () -> "After didn't show the piece as it is"))
                // Turned and zoomed by hand.
                .then(moveTo(() -> previewMiddle(mc), 10))
                .then(dragBy(-80, 20, 16))
                .then(wheel(2))
                .then(pause(10))
                .then(shoot("cl04_turned"))
                // Show on the gold row: only its blocks tinted, the camera turned to them.
                .then(moveTo(() -> rowButton(mc, goldRow(mc), "screen.justenoughstructures.changes.show"), 12))
                .then(click())
                .then(pause(30))
                .then(check(() -> Reflect.get(list(mc), "shownRow") != null && popup(mc) == null, () -> "Show didn't pick the gold row alone"))
                .then(shoot("cl05_show_row"))
                // Clicking the row opens its first block, and the arrows go through the rest.
                .then(moveTo(() -> rowSpot(mc, goldRow(mc)), 10))
                .then(click())
                .then(pause(30))
                .then(check(() -> popup(mc) != null && popupIndex(mc) == 0 && Reflect.getInt(popup(mc), "count") == GOLD,
                        () -> "the gold row's popup isn't at its first of " + GOLD + " blocks: " + popup(mc)))
                .then(shoot("cl06_popup"))
                .then(moveTo(() -> widget(list(mc), "popupNext"), 10))
                .then(click())
                .then(pause(30))
                .then(check(() -> popupIndex(mc) == 1, () -> "the popup's next arrow went to block " + popupIndex(mc)))
                .then(shoot("cl07_popup_next"))
                .then(moveTo(() -> widget(list(mc), "popupPrev"), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> popupIndex(mc) == 0, () -> "the popup's back arrow went to block " + popupIndex(mc)))
                .then(moveTo(() -> widget(list(mc), "popupShow"), 10))
                .then(click())
                .then(pause(20))
                // Undo from the popup: the block goes back, the list comes again, and the popup stays on the row.
                .then(moveTo(() -> widget(list(mc), "popupUndo"), 10))
                .then(click())
                .then(until(() -> rowSize(mc, Blocks.GOLD_BLOCK) == GOLD - 1, 200))
                .then(pause(30))
                .then(check(() -> rowSize(mc, Blocks.GOLD_BLOCK) == GOLD - 1 && popup(mc) != null && Reflect.getInt(popup(mc), "count") == GOLD - 1,
                        () -> "undoing one block left " + describe(mc) + ", popup " + popup(mc)))
                .then(shoot("cl08_block_undone"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(pause(10))
                .then(check(() -> list(mc) != null && popup(mc) == null, () -> "Escape didn't close only the popup: " + mc.screen))
                .then(run(() -> mc.options.advancedItemTooltips = advanced))
                // The changes in no piece, as loose blocks.
                .then(moveTo(() -> header(mc, looseGroup(mc)), 10))
                .then(click())
                .then(until(() -> previewShown(mc), 200))
                .then(pause(20))
                .then(check(() -> Reflect.getInt(list(mc), "shownGroup") == looseGroup(mc) && previewShown(mc),
                        () -> "picking the changes in no piece showed group " + Reflect.getInt(list(mc), "shownGroup")))
                .then(moveTo(() -> rowSpot(mc, firstRowOf(mc, looseGroup(mc))), 10))
                .then(pause(10))
                .then(shoot("cl09_no_piece"))
                // Back to the gold row's piece, then its name again for every change in it.
                .then(moveTo(() -> header(mc, groupOf(mc, Blocks.GOLD_BLOCK)), 10))
                .then(click())
                .then(until(() -> previewShown(mc), 200))
                .then(pause(10))
                .then(moveTo(() -> rowSpot(mc, goldRow(mc)), 10))
                .then(click())
                .then(pause(10))
                .then(moveTo(() -> header(mc, groupOf(mc, Blocks.GOLD_BLOCK)), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> popup(mc) == null && Reflect.get(list(mc), "shownRow") == null, () -> "the piece's name didn't show all its changes again"))
                // Undo a whole row: the gold row goes.
                .then(moveTo(() -> rowButton(mc, goldRow(mc), "screen.justenoughstructures.changes.undo"), 10))
                .then(click())
                .then(until(() -> rowSize(mc, Blocks.GOLD_BLOCK) == 0, 200))
                .then(pause(30))
                .then(check(() -> rowSize(mc, Blocks.GOLD_BLOCK) == 0, () -> "Undo, every block left " + describe(mc)))
                .then(moveTo(() -> previewMiddle(mc), 10))
                .then(pause(6))
                .then(shoot("cl10_row_undone"))
                // Undo from the popup on the only change in its piece: the piece goes from the list.
                .then(moveTo(() -> rowSpot(mc, rowTo(mc, Blocks.EMERALD_BLOCK)), 10))
                .then(click())
                .then(pause(20))
                .then(check(() -> popup(mc) != null, () -> "the emerald row's popup didn't open"))
                .then(moveTo(() -> widget(list(mc), "popupUndo"), 10))
                .then(click())
                .then(until(() -> rowSize(mc, Blocks.EMERALD_BLOCK) == 0, 200))
                .then(until(() -> previewShown(mc), 200))
                .then(pause(20))
                .then(check(() -> rowSize(mc, Blocks.EMERALD_BLOCK) == 0 && popup(mc) == null && Reflect.getInt(list(mc), "shownGroup") == 0,
                        () -> "undoing the piece's last change left " + describe(mc) + ", popup " + popup(mc)))
                .then(shoot("cl11_piece_gone"))
                // Panned with the right button, and the wheel over the list.
                .then(moveTo(() -> previewMiddle(mc), 10))
                .then(dragTo(() -> offset(previewMiddle(mc), 50, 20), 12, InputConstants.MOUSE_BUTTON_RIGHT))
                .then(moveTo(() -> rowSpot(mc, 0), 10))
                .then(wheel(-1))
                .then(pause(6))
                // Every change left undone, one row at a time, down to an empty list.
                .then(undoFirst(mc))
                .then(undoFirst(mc))
                .then(undoFirst(mc))
                .then(undoFirst(mc))
                .then(pause(20))
                .then(check(() -> groups(mc).isEmpty(), () -> "undoing every row left " + describe(mc)))
                .then(shoot("cl12_nothing_left"))
                // Discard throws the rest away and closes the list; then back out of the plot.
                .then(moveTo(() -> buttonLabelled(mc, "screen.justenoughstructures.changes.discard"), 10))
                .then(click())
                .then(until(() -> mc.screen == null, 100))
                .then(check(() -> mc.screen == null, () -> "Discard left " + mc.screen + " open"))
                .then(serverUntil(mc, server -> EditSessions.changes(EditReview.player(mc, server)).isEmpty(), 400, "the discard to put the outpost back"))
                .then(command(mc, "jes edit leave"))
                .then(serverUntil(mc, server -> EditPlots.level(server) != EditReview.player(mc, server).level(), 400, "the player to leave the plot"))
                .then(run(() -> JustEnoughStructures.LOGGER.info("CHANGES_LIST done: {}", MADE.keySet())));
        return d;
    }

    // ------------------------------------------------------------------ the changes, made on the server

    /**
     * Makes the changes: three spots of the most common plain block in one piece made gold, a spot of
     * another kind there taken out, one spot in another piece made emerald where there is one, and glass
     * in the air outside every piece.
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

    // ------------------------------------------------------------------ reading the list

    private static ChangesScreen list(Minecraft mc) {
        return mc.screen instanceof ChangesScreen s ? s : null;
    }

    @SuppressWarnings("unchecked")
    private static List<ChangeRows.Group> groups(Minecraft mc) {
        return (List<ChangeRows.Group>) Reflect.get(list(mc), "groups");
    }

    private static int rowCount(Minecraft mc) {
        return groups(mc).stream().mapToInt(group -> group.rows().size()).sum();
    }

    private static String describe(Minecraft mc) {
        StringBuilder out = new StringBuilder();
        for (ChangeRows.Group group : groups(mc)) {
            out.append(group.inPiece() ? group.template() + "#" + group.palette() : "in no piece").append(": ");
            for (ChangeRows.Row row : group.rows()) {
                out.append(row.before()).append(" to ").append(row.after()).append(" x").append(row.changes().size()).append(", ");
            }
        }
        return out.toString();
    }

    private static boolean previewShown(Minecraft mc) {
        Object preview = list(mc) == null ? null : Reflect.get(list(mc), "preview");
        return preview != null && Reflect.call(preview, "view") != null;
    }

    private static Object popup(Minecraft mc) {
        return Reflect.get(list(mc), "popup");
    }

    private static int popupIndex(Minecraft mc) {
        Object popup = popup(mc);
        return popup == null ? -1 : Reflect.getInt(popup, "index");
    }

    /** The index, over every group, of the row of blocks made gold. */
    private static int goldRow(Minecraft mc) {
        return rowTo(mc, Blocks.GOLD_BLOCK);
    }

    /** Undoes the first row with its Undo button, if there's one, and waits for the list to come again without it. */
    private static Director.Action undoFirst(Minecraft mc) {
        int[] before = {0};
        return skipIf(() -> list(mc) == null || rowCount(mc) == 0, chain(
                run(() -> before[0] = rowCount(mc)),
                moveTo(() -> rowButton(mc, 0, "screen.justenoughstructures.changes.undo"), 8),
                click(),
                until(() -> rowCount(mc) < before[0], 200),
                check(() -> rowCount(mc) < before[0], () -> "Undo, every block on the first row left " + describe(mc)),
                pause(10)));
    }

    private static int rowTo(Minecraft mc, Block after) {
        int index = 0;
        for (ChangeRows.Group group : groups(mc)) {
            for (ChangeRows.Row row : group.rows()) {
                if (row.after() == after) {
                    return index;
                }
                index++;
            }
        }
        throw new IllegalStateException("No row to " + after + " in " + describe(mc));
    }

    private static int rowSize(Minecraft mc, Block after) {
        return groups(mc).stream().flatMap(group -> group.rows().stream()).filter(row -> row.after() == after)
                .mapToInt(row -> row.changes().size()).sum();
    }

    private static int groupOf(Minecraft mc, Block after) {
        List<ChangeRows.Group> groups = groups(mc);
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i).rows().stream().anyMatch(row -> row.after() == after)) {
                return i;
            }
        }
        throw new IllegalStateException("No group has a row to " + after + ": " + describe(mc));
    }

    private static int looseGroup(Minecraft mc) {
        List<ChangeRows.Group> groups = groups(mc);
        for (int i = 0; i < groups.size(); i++) {
            if (!groups.get(i).inPiece()) {
                return i;
            }
        }
        throw new IllegalStateException("No changes in no piece: " + describe(mc));
    }

    private static int firstRowOf(Minecraft mc, int group) {
        int index = 0;
        for (int i = 0; i < group; i++) {
            index += groups(mc).get(i).rows().size();
        }
        return index;
    }

    @SuppressWarnings("unchecked")
    private static int[] rowSpot(Minecraft mc, int index) {
        List<int[]> spots = (List<int[]>) Reflect.get(list(mc), "rowSpots");
        if (index >= spots.size()) {
            throw new IllegalStateException("Row " + index + " isn't drawn; " + spots.size() + " are");
        }
        return spots.get(index);
    }

    /** One of a row's buttons, found by the label it's drawn with. */
    private static int[] rowButton(Minecraft mc, int index, String key) {
        String label = Component.translatable(key).getString();
        EditReview.Spot row = EditReview.rows(list(mc), ROW).get(index);
        return EditReview.on(list(mc), row).stream().filter(spot -> label.equals(spot.label())).findFirst().map(EditReview.Spot::centre)
                .orElseThrow(() -> new IllegalStateException("Row " + index + " has no " + label + " button"));
    }

    private static int[] header(Minecraft mc, int group) {
        List<EditReview.Spot> headers = EditReview.rows(list(mc), HEADER);
        if (group >= headers.size()) {
            throw new IllegalStateException("Group " + group + "'s name isn't drawn; " + headers.size() + " are");
        }
        return headers.get(group).centre();
    }

    private static int[] previewMiddle(Minecraft mc) {
        Object preview = Reflect.get(list(mc), "preview");
        int x = Reflect.getInt(preview, "x"), y = Reflect.getInt(preview, "y"), w = Reflect.getInt(preview, "width"), h = Reflect.getInt(preview, "height");
        return new int[]{x + w / 2, y + h / 2};
    }

    private static int[] buttonLabelled(Minecraft mc, String key) {
        String label = Component.translatable(key).getString();
        return list(mc).children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.Button button
                        && button.getMessage().getString().equals(label)).map(child -> (net.minecraft.client.gui.components.Button) child)
                .findFirst().map(button -> new int[]{button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2})
                .orElseThrow(() -> new IllegalStateException("No " + label + " button on the list"));
    }
}
