package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.client.Thumbnails;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.PackToolsState;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Pack tools' first page: anything that needs looking at, changes that no longer fit their piece, ways
 * to start, and everything changed so far. It's drawn as the review screens' lists are, in a slot well
 * with white text, each thing in a slot with its own tooltip, and a change's two sides in two slots.
 */
final class ToolsOverview extends ToolsSection {
    /** The widest the page gets, so its rows don't stretch across a wide screen. */
    private static final int WIDEST = 640;
    /** How tall a structure's line is in Needs a look, and how far its changes are set in under it. */
    private static final int ENTRY = 26;
    private static final int INDENT = 12;
    /** Secondary text on the well: lighter than the review screen's grey, which is hard to read this small. */
    private static final int DETAIL = 0xFFE0E0E0;
    /** How strongly a structure's line in Needs a look is lit, out of 255. */
    private static final int LIT = 64;
    private final Scroller scroller = new Scroller();
    /** Each slot drawn last frame, top to bottom: its middle and its tooltip. Test hook for the scripted scenarios. */
    private final List<Slot> slots = new ArrayList<>();

    private record Slot(int x, int y, List<Component> tip) {
    }

    ToolsOverview(PackToolsScreen screen) {
        super(screen);
    }

    @Override
    String count() {
        PackToolsState state = screen.state();
        return state == null || state.waiting() == 0 ? "" : String.valueOf(state.waiting());
    }

    @Override
    boolean scroll(double mouseX, double mouseY, double delta) {
        return scroller.scroll(mouseX, mouseY, delta);
    }

    /** The page itself is the slot well, so the open tab is too. */
    @Override
    Gui.Tone page() {
        return Gui.Tone.SLOT;
    }

    @Override
    void render(GuiGraphics g, ToolsUi ui, int x, int y, int w, int h, int mouseX, int mouseY) {
        PackToolsState state = screen.state();
        slots.clear();
        int top = scroller.begin(g, ui, x, y, w, h);
        int cw = Math.min(scroller.width(), WIDEST);
        int cy = top;

        List<NeedsLook.Entry> structures = NeedsLook.structures(state);
        List<ResourceLocation> tables = NeedsLook.tables(state);
        if (!structures.isEmpty() || !tables.isEmpty()) {
            cy = heading(g, Component.translatable("screen.justenoughstructures.tools.needs_look"), x, cy);
            for (NeedsLook.Entry entry : structures) {
                cy += structureEntry(g, ui, x, cy, cw, entry);
            }
            for (ResourceLocation table : tables) {
                LootOverrides.Status status = state.overrides().get(table);
                List<RowButton> buttons = new ArrayList<>();
                if (status == LootOverrides.Status.BROKEN) {
                    buttons.add(RowButton.of("tools.edit", () -> screen.openEditor(table, false)));
                }
                for (OverrideChoices choice : OverrideChoices.of(status)) {
                    // Only Use the mod's has its hint here.
                    buttons.add(new RowButton(choice.label(), screen.choose(choice, table), choice == OverrideChoices.USE_MODS ? choice.hint() : null));
                }
                cy += change(g, ui, x, cy, cw, List.of(tableSide(table)), StructureNames.lootTable(table.toString()), null, 0,
                        statusText(status).getString(), ReviewScreen.ORANGE, buttons);
            }
            cy += 4;
        }

        int bx = x + 2;
        cy += 2;
        Object[][] starts = {{"edit", "LOOT", Items.WRITABLE_BOOK}, {"chest", "CHESTS", Items.CHEST}, {"spawner", "SPAWNERS", Items.SPAWNER},
                {"new", null, Items.PAPER}, {"hide", "STRUCTURES", Items.FILLED_MAP}, {"notes", "STRUCTURES", Items.WRITTEN_BOOK}};
        for (Object[] start : starts) {
            String key = (String) start[0];
            Component label = Component.translatable("screen.justenoughstructures.tools.start." + key);
            if (bx > x + 2 && bx + ui.itemButtonWidth(label) > x + cw - 2) {
                bx = x + 2;
                cy += ToolsUi.BUTTON + 4;
            }
            Runnable action = start[1] == null ? screen::newTable
                    : key.equals("chest") ? screen::pickChest
                    : key.equals("spawner") ? screen::pickSpawner
                    : () -> screen.go(PackToolsScreen.Section.valueOf((String) start[1]), null);
            bx += ui.itemButton(g, new ItemStack((Item) start[2]), label, bx, cy, ToolsUi.BUTTON + 2, action) + 3;
        }
        cy += ToolsUi.BUTTON + 8;

        cy = heading(g, Component.translatable("screen.justenoughstructures.tools.recent"), x, cy);
        if (state.overrides().isEmpty()) {
            cy = empty(g, Component.translatable("screen.justenoughstructures.tools.no_tables"), x, cy, cw);
        }
        for (Map.Entry<ResourceLocation, LootOverrides.Status> e : state.overrides().entrySet()) {
            cy += tableRow(g, ui, x, cy, cw, e.getKey(), e.getValue());
        }
        if (state.patches().isEmpty()) {
            cy = empty(g, Component.translatable("screen.justenoughstructures.tools.no_chests"), x, cy, cw);
        }
        for (ContainerPatches.Patch patch : state.patches()) {
            cy += chestRow(g, ui, x, cy, cw, patch);
        }
        for (SpawnerPatches.Patch patch : state.spawners()) {
            cy += spawnerRow(g, ui, x, cy, cw, patch);
        }
        Map<ResourceLocation, List<BlockPatches.Patch>> blocks = new TreeMap<>();
        state.blocks().forEach(patch -> blocks.computeIfAbsent(patch.template(), template -> new ArrayList<>()).add(patch));
        for (Map.Entry<ResourceLocation, List<BlockPatches.Patch>> e : blocks.entrySet()) {
            cy += blocksRow(g, ui, x, cy, cw, e.getKey(), e.getValue());
        }
        Map<ResourceLocation, List<MobPatches.Patch>> mobs = new TreeMap<>();
        state.mobs().forEach(patch -> mobs.computeIfAbsent(patch.template(), template -> new ArrayList<>()).add(patch));
        for (Map.Entry<ResourceLocation, List<MobPatches.Patch>> e : mobs.entrySet()) {
            cy += mobsRow(g, ui, x, cy, cw, e.getKey(), e.getValue());
        }
        scroller.end(g, ui, cy - top + 2);
    }

    /** A heading on the well, as the review screens head a piece's rows. Returns the y below it. */
    private int heading(GuiGraphics g, Component title, int x, int y) {
        g.drawString(font, title, x + 3, y + 3, ReviewScreen.GREY, true);
        return y + 14;
    }

    /** A line saying a list is empty. Returns the y below it. */
    private int empty(GuiGraphics g, Component text, int x, int y, int w) {
        Gui.fineClipped(g, font, text.getString(), x + 3, y + 2, w - 6, DETAIL, true);
        return y + Gui.fineLine(font) + 6;
    }

    /** An edited table: what it is, where it's used, and what can be done with it. */
    int tableRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, ResourceLocation table, LootOverrides.Status status) {
        List<RowButton> buttons = new ArrayList<>();
        buttons.add(RowButton.of("tools.edit", () -> screen.openEditor(table, false)));
        for (OverrideChoices choice : OverrideChoices.of(status)) {
            // Remove, after them, does what Use the mod's does.
            if (choice != OverrideChoices.USE_MODS) {
                buttons.add(new RowButton(choice.label(), screen.choose(choice, table)));
            }
        }
        buttons.add(new RowButton(Component.translatable("screen.justenoughstructures.editor.remove"), () -> screen.removeEdit(table),
                Component.translatable("screen.justenoughstructures.editor.remove_hint")));
        boolean waiting = screen.waiting(PackToolsState.tableKey(table));
        Component mark = waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : editedMark(status);
        // The table's id is in its slot's tooltip, so the line under it says only where it's used.
        return change(g, ui, x, y, w, List.of(tableSide(table)), StructureNames.lootTable(table.toString()), mark,
                waiting ? ReviewScreen.ORANGE : wellMarkColour(status), usedBy(table), DETAIL, buttons);
    }

    /** A loot table, as its slot shows it: a chest, and its name and id. */
    private static ReviewScreen.Side tableSide(ResourceLocation table) {
        return ReviewScreen.Side.of(CHEST, List.of(Component.literal(StructureNames.lootTable(table.toString())),
                Component.literal(table.toString()).withStyle(ChatFormatting.DARK_GRAY)));
    }

    /** A mark's colour on the well, by how a table's edit stands. */
    private static int wellMarkColour(LootOverrides.Status status) {
        return switch (status) {
            case ORIGINAL_CHANGED, ORIGINAL_MISSING -> ReviewScreen.ORANGE;
            case BROKEN -> Gui.BAD_ON_DARK;
            default -> Gui.GOOD_ON_DARK;
        };
    }

    /** A changed container: where it is, what it held and holds now, and a way to open or undo it. */
    int chestRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, ContainerPatches.Patch patch) {
        Block block = Regs.value(BuiltInRegistries.BLOCK, patch.block());
        String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(patch.template()), block.getName()).getString();
        boolean waiting = screen.waiting(PackToolsState.chestKey(patch.template(), patch.pos()));
        String detail = Component.translatable("screen.justenoughstructures.tools.changed", tableName(patch.original()),
                StructureNames.lootTable(patch.table().toString())).getString();
        List<RowButton> buttons = List.of(
                RowButton.of("tools.open", () -> screen.go(PackToolsScreen.Section.CHESTS, ToolsChests.ChestRef.of(patch))),
                new RowButton(Component.translatable("screen.justenoughstructures.container.undo"), () -> screen.undoChest(patch.template(), patch.pos()),
                        Component.translatable("screen.justenoughstructures.container.undo_hint")));
        ItemStack icon = InfoPanel.blockIcon(block);
        List<ReviewScreen.Side> sides = List.of(
                ReviewScreen.Side.of(icon, ReviewScreen.blockTip(block.getName(), patch.block().toString(), null, patch.original(), null)),
                ReviewScreen.Side.of(icon, ReviewScreen.blockTip(block.getName(), patch.block().toString(), null, patch.table().toString(), null)));
        return change(g, ui, x, y, w, sides, name, waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : null,
                ReviewScreen.ORANGE, detail, DETAIL, buttons);
    }

    /** A changed spawner: where it is, what it made and makes now, and a way to open or undo it. */
    private int spawnerRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, SpawnerPatches.Patch patch) {
        String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(patch.template()),
                Regs.value(BuiltInRegistries.BLOCK, patch.target()).getName()).getString();
        boolean waiting = screen.waiting(PackToolsState.spawnerKey(patch.template(), patch.pos()));
        List<RowButton> buttons = List.of(
                RowButton.of("tools.open", () -> screen.go(PackToolsScreen.Section.SPAWNERS, ToolsSpawners.SpawnerRef.of(patch))),
                new RowButton(Component.translatable("screen.justenoughstructures.container.undo"), () -> screen.undoSpawner(patch.template(), patch.pos()),
                        Component.translatable("screen.justenoughstructures.container.undo_hint")));
        List<ReviewScreen.Side> sides = List.of(ChoicesScreen.spawner(patch.block().toString(), patch.original()),
                ChoicesScreen.spawner(patch.target().toString(), patch.mob()));
        return change(g, ui, x, y, w, sides, name, waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : null,
                ReviewScreen.ORANGE, ToolsSpawners.changed(patch), DETAIL, buttons);
    }

    /** A piece's changed blocks: the piece and how many. */
    private int blocksRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, ResourceLocation template, List<BlockPatches.Patch> patches) {
        boolean waiting = patches.stream().anyMatch(patch -> screen.waiting(PackToolsState.blockKey(template, patch.palette(), patch.pos())));
        BlockState shown = patches.stream().map(BlockPatches.Patch::block).filter(state -> state != null && !state.isAir()).findFirst().orElse(null);
        return change(g, ui, x, y, w, List.of(ChangesScreen.block(shown, null)), templateName(template),
                waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : null, ReviewScreen.ORANGE,
                Component.translatable("screen.justenoughstructures.tools.blocks_changed", patches.size()).getString(), DETAIL, List.of());
    }

    /** A piece's added and taken out mobs: the piece and how many. */
    private int mobsRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, ResourceLocation template, List<MobPatches.Patch> patches) {
        boolean waiting = patches.stream().anyMatch(patch -> screen.waiting(PackToolsState.mobKey(template, patch.type(), patch.at().x, patch.at().y, patch.at().z)));
        return change(g, ui, x, y, w, List.of(ChoicesScreen.mob(patches.get(0).type().toString())), templateName(template),
                waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : null, ReviewScreen.ORANGE,
                Component.translatable("screen.justenoughstructures.tools.mobs_changed", patches.size()).getString(), DETAIL, List.of());
    }

    /**
     * A structure with changes that no longer fit, or a piece no structure uses now: its picture, how
     * many changes need a choice and how many still fit, then each one that doesn't, under it.
     */
    private int structureEntry(GuiGraphics g, ToolsUi ui, int x, int y, int w, NeedsLook.Entry entry) {
        int top = y;
        Gui.toneFaint(g, x, y, x + w, y + ENTRY, Gui.Tone.LIGHT, LIT);
        String name = entry.structure() != null ? StructureNames.structure(entry.structure()) : templateName(entry.piece());
        int sx = x + 2;
        int sy = y + (ENTRY - 18) / 2;
        Gui.slot(g, sx, sy);
        // Nothing in the slot while it's loading, or for a piece no structure uses.
        if (entry.structure() != null) {
            screen.wantThumbnail(entry.structure());
            Thumbnails.draw(g, entry.structure(), sx + 1, sy + 1, 16);
        }
        ResourceLocation id = entry.structure() != null ? entry.structure() : entry.piece();
        List<Component> tip = List.of(Component.literal(name), Component.literal(id.toString()).withStyle(ChatFormatting.DARK_GRAY));
        slots.add(new Slot(sx + 9, sy + 9, tip));
        ui.tooltip(sx, sy, 18, 18, tip.toArray(Component[]::new));
        int textX = sx + 18 + 4;
        Component look = Component.translatable("screen.justenoughstructures.tools.look");
        int lookX = x + w - 4 - ui.buttonWidth(look);
        ui.button(g, look, lookX, y + (ENTRY - ToolsUi.BUTTON) / 2, true,
                () -> net.minecraft.client.Minecraft.getInstance().setScreen(new ChoicesScreen(screen, screen.state(), entry)));
        Gui.drawClipped(g, font, name, textX, y + 4, lookX - 4 - textX, ReviewScreen.WHITE, true);
        Gui.fineClipped(g, font, Component.translatable("screen.justenoughstructures.tools.needs_choice", entry.misfits().size(), entry.fit()).getString(),
                textX, y + 15, lookX - 4 - textX, DETAIL, true);
        y += ENTRY;
        for (Misfits.Misfit misfit : entry.misfits()) {
            y += misfitRow(g, ui, x + INDENT, y, w - INDENT, misfit);
        }
        return y - top;
    }

    /**
     * A change that no longer fits its piece: where it is and why, with what it was made against and
     * what the piece has there now in two slots, their ids in the slots' tooltips.
     */
    private int misfitRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, Misfits.Misfit misfit) {
        String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(misfit.template()),
                Component.translatable(kindKey(misfit.kind()), misfit.pos().toShortString())).getString();
        List<ReviewScreen.Side> sides = List.of(ChoicesScreen.described(misfit.kind(), misfit.made()), ChoicesScreen.described(misfit.kind(), misfit.now()));
        return change(g, ui, x, y, w, sides, name, misfit.used() ? Component.translatable("screen.justenoughstructures.tools.misfit.used") : null,
                ReviewScreen.ORANGE, Component.translatable(reasonKey(misfit.reason())).getString(), ReviewScreen.ORANGE, List.of());
    }

    /**
     * A row on the well, as the review screens draw one: one slot, or a change's two with an arrow
     * between, then its name with a mark after it, a line under it in {@code detailColour}, and buttons
     * on the right, or under the name when beside it they'd leave it too little room. Returns its height.
     */
    private int change(GuiGraphics g, ToolsUi ui, int x, int y, int w, List<ReviewScreen.Side> sides, String name, Component mark, int markColour,
                       String detail, int detailColour, List<RowButton> buttons) {
        int sx = x + 2;
        for (int i = 0; i < sides.size(); i++) {
            if (i > 0) {
                g.drawString(font, "→", sx + 2, y + 7, ReviewScreen.WHITE, true);
                sx += font.width("→") + 4;
            }
            slots.add(new Slot(sx + 9, y + 2 + 9, sides.get(i).tip()));
            sx = sides.get(i).drawSlot(g, ui, sx, y + 2);
        }
        int textX = sx + 3;
        int markW = mark == null ? 0 : badgeWidth(font, mark) + 4;
        int lines = buttonLines(ui, x, w, textX, font.width(name) + markW, buttons);
        int right = drawButtons(g, ui, x, y, w, textX, lines > 0, buttons);
        int room = Math.max(0, right - 2 - textX);
        String shown = Gui.clip(font, name, Math.max(0, room - markW));
        Gui.drawClipped(g, font, name, textX, y + 3, Math.max(0, room - markW), ReviewScreen.WHITE, true);
        if (mark != null) {
            int markX = textX + font.width(shown) + 4;
            if (markIcon(mark) != null) {
                Gui.icon(g, markIcon(mark), markX, y + 3, Icons.SMALL, Icons.SMALL, markColour, true);
            } else {
                Gui.fineClipped(g, font, mark.getString(), markX, y + 4, Gui.fineWidth(font, mark.getString()), markColour, true);
            }
            ui.tooltip(markX, y + 3, badgeWidth(font, mark), Icons.SMALL, mark);
        }
        Gui.fineClipped(g, font, detail, textX, y + 13, room, detailColour, true);
        return lines > 0 ? ROW + lines * (ToolsUi.BUTTON + 2) + 1 : ROW;
    }

    private static String kindKey(Misfits.Kind kind) {
        return switch (kind) {
            case BLOCK -> "screen.justenoughstructures.tools.misfit.block";
            case CONTAINER -> "screen.justenoughstructures.tools.misfit.container";
            case SPAWNER -> "screen.justenoughstructures.tools.misfit.spawner";
            case MOB -> "screen.justenoughstructures.tools.misfit.mob";
        };
    }

    private static String reasonKey(Misfits.Reason reason) {
        return switch (reason) {
            case NO_PIECE -> "screen.justenoughstructures.tools.misfit.no_piece";
            case NO_PALETTE -> "screen.justenoughstructures.tools.misfit.no_palette";
            case OUTSIDE -> "screen.justenoughstructures.tools.misfit.outside";
            case OTHER_BLOCK -> "screen.justenoughstructures.tools.misfit.other_block";
            case OTHER_DATA -> "screen.justenoughstructures.tools.misfit.other_data";
            case NO_MOB -> "screen.justenoughstructures.tools.misfit.no_mob";
            case NO_CONTAINER -> "screen.justenoughstructures.tools.misfit.no_container";
            case NO_SPAWNER -> "screen.justenoughstructures.tools.misfit.no_spawner";
            case CANT_BECOME -> "screen.justenoughstructures.tools.misfit.cant_become";
            case CHANGED -> "screen.justenoughstructures.tools.misfit.changed";
        };
    }

    static String tableName(String table) {
        return table == null || table.isEmpty() ? Component.translatable("screen.justenoughstructures.tools.no_table").getString()
                : StructureNames.lootTable(table);
    }
}
