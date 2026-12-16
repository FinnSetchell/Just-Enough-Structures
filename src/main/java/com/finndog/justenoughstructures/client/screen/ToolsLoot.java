package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.server.PackToolsState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The Loot section: the loot tables the structures use, the edited ones, or all of them, and for the
 * selected one, its status, where it's used and what it gives.
 */
final class ToolsLoot extends ToolsSection {
    private static final int LIST_ROW = 20;

    /** STRUCTURE is the tables of the structure Pack tools was opened for, offered only when it was opened for one that has some. */
    private enum Filter { USED, EDITED, ALL, STRUCTURE }

    /** The filters always offered. */
    private static final List<Filter> FILTERS = List.of(Filter.USED, Filter.EDITED, Filter.ALL);

    private final Scroller list = new Scroller();
    private final Scroller detail = new Scroller();
    private final ToolsSearch search = new ToolsSearch("screen.justenoughstructures.tools.search_tables", () -> {
        shownFor = null;
        revealSelected = false;
        list.reset();
    });
    private Filter filter = Filter.USED;
    private ResourceLocation selected;
    private List<ResourceLocation> shown = List.of();
    private String shownFor;
    private LootOdds odds;
    private ResourceLocation oddsFor;
    private LootOdds.Row hoveredRow;
    private float hoveredChance;

    ToolsLoot(PackToolsScreen screen) {
        super(screen);
        if (forStructure()) {
            filter = Filter.STRUCTURE;
        }
    }

    private boolean forStructure() {
        return screen.focus() != null && !screen.focus().tables().isEmpty();
    }

    @Override
    String count() {
        PackToolsState state = screen.state();
        return state == null || state.overrides().isEmpty() ? "" : String.valueOf(state.overrides().size());
    }

    @Override
    Object selection() {
        return selected;
    }

    @Override
    void select(Object selection) {
        selected = selection instanceof ResourceLocation id ? id : null;
        detail.reset();
        if (selected != null) {
            // Opened on a table: switch to All if the current filter would hide it.
            if (!matches(selected, filter)) {
                filter = Filter.ALL;
            }
            shownFor = null;
        }
        revealSelected = selected != null;
    }

    /**
     * Whether the list still scrolls to the selected table. It keeps doing so, as tables arrive and the
     * screen changes size, until the list is scrolled, searched or filtered by hand.
     */
    private boolean revealSelected;
    /** Whether the list and the table were last shown one at a time instead of side by side. */
    private boolean single;

    @Override
    Object parse(String text) {
        return ResourceLocation.tryParse(text);
    }

    @Override
    void stateChanged() {
        shownFor = null;
        // Fetched again, so after a /reload the chances are the ones in use now.
        oddsFor = null;
    }

    @Override
    void init(int x, int y, int w, int h) {
        revealSelected = selected != null;
        single = oneAtATime(w);
        search.hide();
        if (single && selected != null) {
            return;
        }
        int listW = listWidth(w);
        search.add(screen, font, x + 1, y + 1, listW - 2 - (newBesideSearch(listW) ? Gui.fineWidth(font, newLink().getString()) + 6 : 0));
    }

    @Override
    ToolsSearch search() {
        return search;
    }

    @Override
    int listed() {
        return shown.size();
    }

    private static Component newLink() {
        return Component.translatable("screen.justenoughstructures.tools.new_table");
    }

    private static String filterLabel(Filter f) {
        return Component.translatable("screen.justenoughstructures.tools.filter." + f.name().toLowerCase(Locale.ROOT)).getString();
    }

    /** Whether "+ New" goes beside the search box, because there's no room for it after the filters. */
    private boolean newBesideSearch(int listW) {
        int used = 0;
        for (Filter f : FILTERS) {
            used += Gui.fineWidth(font, filterLabel(f)) + 8;
        }
        return used + 4 + Gui.fineWidth(font, newLink().getString()) > listW;
    }

    @Override
    void tick() {
        search.tick();
    }

    @Override
    boolean scroll(double mouseX, double mouseY, double delta) {
        // Only the visible one scrolls; see oneAtATime.
        if ((!single || selected == null) && list.scroll(mouseX, mouseY, delta)) {
            revealSelected = false;
            return true;
        }
        return (!single || selected != null) && detail.scroll(mouseX, mouseY, delta);
    }

    /** The list's width: the full width when it's shown alone, and wider on a wide screen so ids aren't cut short. */
    private static int listWidth(int w) {
        return oneAtATime(w) ? w : Math.max(130, Math.min(340, w * 38 / 100));
    }

    private boolean matches(ResourceLocation table, Filter f) {
        PackToolsState state = screen.state();
        return switch (f) {
            case ALL -> true;
            case EDITED -> state != null && state.overrides().containsKey(table);
            case STRUCTURE -> screen.focus().uses(table);
            case USED -> FoundIn.allTables().contains(table) || state != null && state.overrides().containsKey(table) && !state.tables().contains(table);
        };
    }

    private void show(Filter f) {
        filter = f;
        shownFor = null;
        revealSelected = false;
        list.reset();
    }

    /** The tables the filter and search leave, found again only when either of them or the loot index changes. */
    private List<ResourceLocation> shown() {
        PackToolsState state = screen.state();
        String key = filter + "|" + search.query() + "|" + FoundIn.changes() + "|" + state.overrides().keySet().hashCode();
        if (key.equals(shownFor)) {
            return shown;
        }
        Set<ResourceLocation> all = new LinkedHashSet<>(state.tables());
        all.addAll(state.overrides().keySet());
        all.addAll(FoundIn.allTables());
        List<ResourceLocation> out = new ArrayList<>();
        for (ResourceLocation table : all) {
            if (matches(table, filter) && search.matches(table.toString(), StructureNames.lootTable(table.toString()))) {
                out.add(table);
            }
        }
        // While searching, the edited ones first. Grouped by the mod of the table's namespace, as the Structures tab groups structures.
        boolean split = !search.blank();
        out.sort(Comparator.comparing((ResourceLocation t) -> split && !state.overrides().containsKey(t))
                .thenComparing(t -> StructureNames.mod(t.getNamespace()), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(t -> StructureNames.lootTable(t.toString())).thenComparing(ResourceLocation::toString));
        shown = out;
        shownFor = key;
        return out;
    }

    @Override
    void render(GuiGraphics g, ToolsUi ui, int x, int y, int w, int h, int mouseX, int mouseY) {
        PackToolsState state = screen.state();
        hoveredRow = null;
        single = oneAtATime(w);
        if (single && selected != null) {
            int cy = backToList(g, ui, x, y);
            detail(g, ui, x, cy, w, y + h - cy, state);
            return;
        }
        int leftW = listWidth(w);
        // The filters, and a new table, under the search box, or beside it when there's no room after the filters.
        int fy = y + 19;
        int fx = x;
        for (Filter f : FILTERS) {
            fx += ui.tabChip(g, filterLabel(f), fx, fy, filter == f, () -> show(f)) + 2;
        }
        Component newLink = newLink();
        int linkX = x + leftW - 2 - Gui.fineWidth(font, newLink.getString());
        ui.link(g, newLink, linkX, newBesideSearch(leftW) ? y + 4 : fy + 2, true, screen::newTable);

        if (forStructure()) {
            // A row to itself, as a structure's name can be long.
            fy += ui.chipHeight() + 2;
            ui.tabChip(g, StructureNames.structure(screen.focus().structure()), x, fy, leftW, filter == Filter.STRUCTURE, () -> show(Filter.STRUCTURE));
        }

        int listTop = fy + ui.chipHeight() + 4;
        Gui.inset(g, x, listTop, leftW, y + h - listTop, Gui.Tone.PANEL);
        List<ResourceLocation> tables = shown();
        int top = list.begin(g, ui, x + 1, listTop + 1, leftW - 2, y + h - listTop - 2);
        int rw = list.width();
        int ry = top;
        String namespace = null;
        String mod = null;
        Boolean edited = null;
        for (ResourceLocation table : tables) {
            // While searching, the edited ones under a heading of their own, above the rest.
            if (!search.blank() && !Boolean.valueOf(state.overrides().containsKey(table)).equals(edited)) {
                edited = state.overrides().containsKey(table);
                String heading = edited ? "screen.justenoughstructures.tools.filter.edited" : "screen.justenoughstructures.tools.not_edited";
                Gui.fine(g, font, Component.translatable(heading).getString(), x + 4, ry + 3, Gui.labelSoft());
                headings.add(Component.translatable(heading).getString());
                ry += Gui.fineLine(font) + 5;
                namespace = null;
                mod = null;
            }
            if (!table.getNamespace().equals(namespace)) {
                namespace = table.getNamespace();
                String now = StructureNames.mod(namespace);
                if (!now.equals(mod)) {
                    mod = now;
                    ry += modHeader(g, x + 1, ry, rw, mod, rw - 6);
                }
            }
            if (revealSelected && table.equals(selected)) {
                list.reveal(ry - top, ry - top + LIST_ROW);
            }
            if (ry + LIST_ROW >= listTop && ry <= y + h) {
                listRow(g, ui, x + 1, ry, rw, table, state.overrides().get(table));
            }
            ry += LIST_ROW;
        }
        if (tables.isEmpty()) {
            Component none = Component.translatable(FoundIn.ready() || filter != Filter.USED ? "screen.justenoughstructures.tools.no_match"
                    : ClientIndex.indexFailed() ? "screen.justenoughstructures.index_failed" : "screen.justenoughstructures.indexing");
            Gui.fineWrapped(g, font, none, x + 4, ry + 3, rw - 8, Gui.labelSoft());
            ry += 20;
        }
        list.end(g, ui, ry - top);
        if (single) {
            return;
        }

        int dx = x + leftW + 6;
        int dw = Math.min(w - leftW - 6, READABLE);
        if (selected != null) {
            detail(g, ui, dx, y, dw, h, state);
        }
    }

    private void listRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, ResourceLocation table, LootOverrides.Status status) {
        boolean isSelected = table.equals(selected);
        if (isSelected) {
            g.fill(x, y, x + w, y + LIST_ROW - 1, Gui.ink(0xFF9D9D9D, ToolsUi.PICKED_ON_DARK));
        } else if (ui.hovered(x, y, w, LIST_ROW - 1)) {
            g.fill(x, y, x + w, y + LIST_ROW - 1, Gui.rowHover());
        }
        ui.row(x, y, w, LIST_ROW - 1, () -> screen.pick(table), Component.literal(StructureNames.lootTable(table.toString())));
        Component mark = editedMark(status);
        String markText = mark == null ? "" : mark.getString();
        int markW = markText.isEmpty() ? 0 : Gui.fineWidth(font, markText) + 4;
        Gui.drawClipped(g, font, StructureNames.lootTable(table.toString()), x + 3, y + 1, w - 6 - markW, isSelected ? 0xFFFFFFFF : ToolsUi.TEXT, isSelected);
        if (!markText.isEmpty()) {
            Gui.fine(g, font, markText, x + w - 3 - Gui.fineWidth(font, markText), y + 2, isSelected ? 0xFFFFFFFF : markColour(status));
        }
        Gui.fineClipped(g, font, table.toString(), x + 3, y + 11, w - 6, isSelected ? 0xFFDDDDDD : Gui.labelSoft());
        g.fill(x, y + LIST_ROW - 1, x + w, y + LIST_ROW, Gui.ink(0xFFB0B0B0, ToolsUi.LINE_ON_DARK));
    }

    /** The selected table: what it is, its status, where it's used, and every item's chance. */
    private void detail(GuiGraphics g, ToolsUi ui, int x, int y, int w, int h, PackToolsState state) {
        ResourceLocation table = selected;
        LootOverrides.Status status = state.overrides().getOrDefault(table, LootOverrides.Status.NONE);
        List<RowButton> buttons = new ArrayList<>();
        buttons.add(RowButton.of("tools.edit", () -> screen.openEditor(table, false)));
        buttons.add(new RowButton(Component.translatable("screen.justenoughstructures.tools.copy_table"), () -> screen.copyTable(table),
                Component.translatable("screen.justenoughstructures.tools.copy_table_hint")));
        if (status != LootOverrides.Status.NONE) {
            buttons.add(new RowButton(Component.translatable("screen.justenoughstructures.tools.remove_edit"), () -> screen.removeEdit(table),
                    Component.translatable("screen.justenoughstructures.editor.remove_hint")));
        }
        int cy = y + row(g, ui, x, y, w, Icon.item(CHEST), StructureNames.lootTable(table.toString()), null, 0, table.toString(), buttons, null, 0, false) + 2;

        boolean waiting = screen.waiting(PackToolsState.tableKey(table));
        Component text = statusText(status);
        if (waiting) {
            // Some statuses end a sentence and some don't.
            text = text.copy().append(text.getString().endsWith(".") ? " " : ". ")
                    .append(Component.translatable("screen.justenoughstructures.tools.waiting_this"));
        }
        cy += ui.status(g, text, x, cy, w, statusKind(status)) + 2;
        List<OverrideChoices> choices = OverrideChoices.of(status);
        if (!choices.isEmpty()) {
            // Side by side, wrapping onto a new line when the next one doesn't fit.
            int lx = x + 2;
            for (OverrideChoices choice : choices) {
                Component label = choice.label();
                if (lx > x + 2 && lx + font.width(label) > x + w) {
                    lx = x + 2;
                    cy += font.lineHeight + 3;
                }
                lx += ui.link(g, label, lx, cy, false, screen.choose(choice, table), choice.hint()) + 8;
            }
            cy += font.lineHeight + 4;
        }

        // Where it's used, each opening that structure in the browser on this table.
        Set<ResourceLocation> used = FoundIn.structuresUsing(table);
        Gui.fineClipped(g, font, Component.translatable(used.isEmpty() ? "screen.justenoughstructures.tools.used_in_none"
                : "screen.justenoughstructures.tools.used_in").getString(), x, cy, w, Gui.labelSoft());
        cy += Gui.fineLine(font) + 2;
        int cx = x;
        int count = 0;
        List<ResourceLocation> sorted = new ArrayList<>(used);
        sorted.sort(Comparator.comparing(StructureNames::structure));
        for (ResourceLocation structure : sorted) {
            if (count == 14) {
                Gui.fine(g, font, Component.translatable("screen.justenoughstructures.and_more", sorted.size() - 14).getString(), cx, cy + 2, Gui.labelSoft());
                break;
            }
            String name = StructureNames.structure(structure);
            int chipW = Gui.fineWidth(font, name) + 6;
            if (cx > x && cx + chipW > x + w) {
                cx = x;
                cy += ui.chipHeight() + 2;
            }
            cx += ui.chip(g, name, cx, cy, false, () -> screen.showInBrowser(structure, table.toString()),
                    Component.literal(name), Component.translatable("screen.justenoughstructures.tools.open_in_browser").withStyle(ChatFormatting.YELLOW)) + 2;
            count++;
        }
        cy += (used.isEmpty() ? 0 : ui.chipHeight()) + 6;

        Gui.band(g, font, Component.translatable("screen.justenoughstructures.odds").getString(), x, cy, w, 13);
        cy += 15;
        if (!table.equals(oddsFor)) {
            oddsFor = table;
            odds = null;
            ClientRequests.odds(table).thenAccept(o -> {
                if (table.equals(oddsFor)) {
                    odds = o;
                }
            });
        }
        int top = detail.begin(g, ui, x, cy, w, y + h - cy);
        int ow = detail.width();
        int oy = top;
        if (odds == null) {
            Gui.fine(g, font, Component.translatable("screen.justenoughstructures.rolling").getString(), x + 2, oy + 2, Gui.labelSoft());
            oy += 14;
        } else if (odds.rows().isEmpty()) {
            Gui.fine(g, font, OddsList.noItems(odds).getString(), x + 2, oy + 2, Gui.labelSoft());
            oy += 14;
        } else {
            List<LootOdds.Row> rows = OddsList.sorted(odds, false);
            Map<LootOdds.Row, String> names = OddsList.names(rows);
            List<String> counts = new ArrayList<>();
            rows.forEach(r -> counts.add(OddsList.counts(r)));
            // Every bar starts after the widest count, so they line up.
            int room = OddsList.detailRoom(font, counts);
            for (int i = 0; i < rows.size(); i++) {
                LootOdds.Row r = rows.get(i);
                float chance = (float) r.hits() / Math.max(1, odds.rolls());
                boolean over = ui.hovered(x, oy, ow, OddsList.ROW);
                if (oy + OddsList.ROW >= cy && oy <= y + h) {
                    OddsList.drawRow(g, font, OddsList.icon(r), names.get(r), counts.get(i), chance, x, oy, x + ow, over, room);
                }
                if (over) {
                    hoveredRow = r;
                    hoveredChance = chance;
                }
                oy += OddsList.ROW;
            }
        }
        detail.end(g, ui, oy - top);
    }

    @Override
    void renderOver(GuiGraphics g, ToolsUi ui, int mouseX, int mouseY) {
        if (hoveredRow != null) {
            List<Component> lines = new ArrayList<>(net.minecraft.client.gui.screens.Screen.getTooltipFromItem(net.minecraft.client.Minecraft.getInstance(),
                    OddsList.icon(hoveredRow)));
            lines.addAll(OddsList.tooltip(hoveredRow, hoveredChance, 1, Component.translatable("screen.justenoughstructures.container").getString()));
            Gui.push(g);
            Gui.lift(g, 600);
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
            Gui.pop(g);
        }
    }
}
