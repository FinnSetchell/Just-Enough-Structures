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
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Pack tools' first page: anything that needs looking at, changes that no longer fit their piece, ways
 * to start, and everything changed so far.
 */
final class ToolsOverview extends ToolsSection {
    /** The widest the page gets, so its rows don't stretch across a wide screen. */
    private static final int WIDEST = 640;
    /**
     * How big a structure's picture is in Needs a look: the browser list's size, as it can't be drawn
     * bigger. How tall the structure's line is, and how far its changes are set in under it.
     */
    private static final int PICTURE = 16;
    private static final int ENTRY = 30;
    private static final int INDENT = 12;
    private final Scroller scroller = new Scroller();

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

    @Override
    void render(GuiGraphics g, ToolsUi ui, int x, int y, int w, int h, int mouseX, int mouseY) {
        PackToolsState state = screen.state();
        int top = scroller.begin(g, ui, x, y, Math.min(w, WIDEST), h);
        int cw = scroller.width();
        int cy = top;

        List<NeedsLook.Entry> structures = NeedsLook.structures(state);
        List<ResourceLocation> tables = NeedsLook.tables(state);
        if (!structures.isEmpty() || !tables.isEmpty()) {
            cy = ui.heading(g, Component.translatable("screen.justenoughstructures.tools.needs_look"), x, cy, cw);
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
                cy += row(g, ui, x, cy, cw, Icon.item(CHEST), StructureNames.lootTable(table.toString()), null, 0, statusText(status).getString(),
                        buttons, null, ToolsUi.statusColours(ToolsUi.STATUS_CHANGED)[0], false);
            }
            cy += 4;
        }

        int bx = x;
        String[][] starts = {{"edit", "LOOT"}, {"chest", "CHESTS"}, {"spawner", "SPAWNERS"}, {"new", null}, {"hide", "STRUCTURES"}, {"notes", "STRUCTURES"}};
        for (String[] start : starts) {
            Component label = Component.translatable("screen.justenoughstructures.tools.start." + start[0]);
            int bw = ui.buttonWidth(label) + 6;
            if (bx > x && bx + bw > x + cw) {
                bx = x;
                cy += ToolsUi.BUTTON + 3;
            }
            Runnable action = start[1] == null ? screen::newTable
                    : start[0].equals("chest") ? screen::pickChest
                    : start[0].equals("spawner") ? screen::pickSpawner
                    : () -> screen.go(PackToolsScreen.Section.valueOf(start[1]), null);
            bx += ui.button(g, label, bx, cy, bw, ToolsUi.BUTTON + 2, true, action) + 3;
        }
        cy += ToolsUi.BUTTON + 8;

        cy = ui.heading(g, Component.translatable("screen.justenoughstructures.tools.recent"), x, cy, cw);
        if (state.overrides().isEmpty()) {
            Gui.fine(g, font, Component.translatable("screen.justenoughstructures.tools.no_tables").getString(), x + 2, cy, Gui.labelSoft());
            cy += Gui.fineLine(font) + 4;
        }
        for (Map.Entry<ResourceLocation, LootOverrides.Status> e : state.overrides().entrySet()) {
            cy += tableRow(g, ui, x, cy, cw, e.getKey(), e.getValue());
        }
        if (state.patches().isEmpty()) {
            Gui.fine(g, font, Component.translatable("screen.justenoughstructures.tools.no_chests").getString(), x + 2, cy, Gui.labelSoft());
            cy += Gui.fineLine(font) + 4;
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
        Component mark = editedMark(status);
        if (screen.waiting(PackToolsState.tableKey(table))) {
            mark = Component.translatable("screen.justenoughstructures.tools.after_reload");
        }
        return row(g, ui, x, y, w, Icon.item(CHEST), StructureNames.lootTable(table.toString()), mark,
                screen.waiting(PackToolsState.tableKey(table)) ? ToolsUi.changed() : markColour(status),
                table + " · " + usedBy(table), buttons, null, 0, false);
    }

    /** A changed container: where it is, what it was and is now, and a way to open or undo it. */
    int chestRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, ContainerPatches.Patch patch) {
        String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(patch.template()),
                Regs.value(BuiltInRegistries.BLOCK, patch.block()).getName()).getString();
        boolean waiting = screen.waiting(PackToolsState.chestKey(patch.template(), patch.pos()));
        String detail = Component.translatable("screen.justenoughstructures.tools.changed", tableName(patch.original()),
                StructureNames.lootTable(patch.table().toString())).getString();
        List<RowButton> buttons = List.of(
                RowButton.of("tools.open", () -> screen.go(PackToolsScreen.Section.CHESTS, ToolsChests.ChestRef.of(patch))),
                new RowButton(Component.translatable("screen.justenoughstructures.container.undo"), () -> screen.undoChest(patch.template(), patch.pos()),
                        Component.translatable("screen.justenoughstructures.container.undo_hint")));
        return row(g, ui, x, y, w, Icon.item(new net.minecraft.world.item.ItemStack(Regs.value(BuiltInRegistries.BLOCK, patch.block()))), name,
                waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : null, ToolsUi.changed(), detail, buttons, null, 0, false);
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
        return row(g, ui, x, y, w, Icon.item(ToolsSpawners.mobIcon(patch.mob())), name,
                waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : null, ToolsUi.changed(),
                ToolsSpawners.changed(patch), buttons, null, 0, false);
    }

    /** A piece's changed blocks: the piece and how many. */
    private int blocksRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, ResourceLocation template, List<BlockPatches.Patch> patches) {
        boolean waiting = patches.stream().anyMatch(patch -> screen.waiting(PackToolsState.blockKey(template, patch.palette(), patch.pos())));
        BlockState shown = patches.stream().map(BlockPatches.Patch::block).filter(state -> state != null && !state.isAir()).findFirst().orElse(null);
        return row(g, ui, x, y, w, Icon.item(shown == null ? ItemStack.EMPTY : new ItemStack(shown.getBlock())), templateName(template),
                waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : null, ToolsUi.changed(),
                Component.translatable("screen.justenoughstructures.tools.blocks_changed", patches.size()).getString(), List.of(), null, 0, false);
    }

    /** A piece's added and taken out mobs: the piece and how many. */
    private int mobsRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, ResourceLocation template, List<MobPatches.Patch> patches) {
        boolean waiting = patches.stream().anyMatch(patch -> screen.waiting(PackToolsState.mobKey(template, patch.type(), patch.at().x, patch.at().y, patch.at().z)));
        return row(g, ui, x, y, w, Icon.item(ToolsSpawners.mobIcon(patches.get(0).type().toString())), templateName(template),
                waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : null, ToolsUi.changed(),
                Component.translatable("screen.justenoughstructures.tools.mobs_changed", patches.size()).getString(), List.of(), null, 0, false);
    }

    /**
     * A structure with changes that no longer fit, or a piece no structure uses now: its picture, how
     * many changes need a choice and how many still fit, then each one that doesn't, under it.
     */
    private int structureEntry(GuiGraphics g, ToolsUi ui, int x, int y, int w, NeedsLook.Entry entry) {
        int top = y;
        g.fill(x, y, x + w, y + ENTRY, ToolsUi.statusColours(ToolsUi.STATUS_CHANGED)[0]);
        // Nothing in its place while it's loading, or for a piece no structure uses.
        if (entry.structure() != null) {
            screen.wantThumbnail(entry.structure());
            Thumbnails.draw(g, entry.structure(), x + 4, y + (ENTRY - PICTURE) / 2, PICTURE);
        }
        int textX = x + PICTURE + 10;
        Component look = Component.translatable("screen.justenoughstructures.tools.look");
        int lookX = x + w - 4 - ui.buttonWidth(look);
        ui.button(g, look, lookX, y + (ENTRY - ToolsUi.BUTTON) / 2, true,
                () -> net.minecraft.client.Minecraft.getInstance().setScreen(new ChoicesScreen(screen, screen.state(), entry)));
        String name = entry.structure() != null ? StructureNames.structure(entry.structure()) : templateName(entry.piece());
        Gui.drawClipped(g, font, name, textX, y + 5, lookX - 4 - textX, ToolsUi.TEXT, false);
        Gui.fineClipped(g, font, Component.translatable("screen.justenoughstructures.tools.needs_choice", entry.misfits().size(), entry.fit()).getString(),
                textX, y + 17, lookX - 4 - textX, Gui.labelSoft());
        y += ENTRY;
        for (Misfits.Misfit misfit : entry.misfits()) {
            y += misfitRow(g, ui, x + INDENT, y, w - INDENT, misfit);
        }
        return y - top;
    }

    /** A change that no longer fits its piece: where it is, why, and what it was made against and the piece has there now. */
    private int misfitRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, Misfits.Misfit misfit) {
        String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(misfit.template()),
                Component.translatable(kindKey(misfit.kind()), misfit.pos().toShortString())).getString();
        String detail = Component.translatable(reasonKey(misfit.reason())).getString();
        if (!misfit.made().isEmpty() || !misfit.now().isEmpty()) {
            detail = Component.translatable("screen.justenoughstructures.tools.misfit.detail", detail, orNothing(misfit.made()), orNothing(misfit.now())).getString();
        }
        return row(g, ui, x, y, w, Icon.item(new ItemStack(Items.BARRIER)), name,
                misfit.used() ? Component.translatable("screen.justenoughstructures.tools.misfit.used") : null, ToolsUi.changed(), detail, List.of(), null, 0, false);
    }

    private static String orNothing(String text) {
        return text.isEmpty() ? Component.translatable("screen.justenoughstructures.tools.misfit.nothing").getString() : text;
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
