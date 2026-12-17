package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.PieceSpots;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * What the Chests and Spawners sections share: picking one in the browser to change, the list of
 * changed ones, and the selected one beside it, or alone when there isn't room for both.
 */
abstract class ToolsPatches<P, R extends ToolsPatches.Ref<P>> extends ToolsSection {
    /** A container or spawner Pack tools shows: one picked in the browser, or one changed before, known only by its template. */
    interface Ref<P> {
        /** The structure it was picked in, or null. */
        ResourceLocation structure();

        /** The template it's in, or null when the structure's code places it. */
        ResourceLocation template();

        /** Where it is in that template, or null. */
        BlockPos templatePos();

        /** Whether this is the one the patch changes. */
        boolean same(P patch);

        /** Whether they're the same one in the same template, whichever layout each was picked in. */
        default boolean sameSpot(Ref<?> other) {
            return other != null && !byCode() && template().equals(other.template()) && templatePos().equals(other.templatePos());
        }

        /** Whether the structure's code places it (no template), so it can't be changed. */
        default boolean byCode() {
            return template() == null;
        }
    }

    /** What a row of the list shows: its icon, the block it's for, and below that, what it has or how it changed. */
    record Line(ItemStack icon, Component what, String detail) {
    }

    private final Class<R> refs;
    private final Scroller list = new Scroller();
    private final Scroller detail = new Scroller();
    private final ToolsSearch search;
    /** How many rows the list showed when last drawn. */
    private int listed;
    /** How many rows Not edited showed when last drawn, or -1 when it wasn't shown or was still waiting. */
    private int notEditedRows = -1;
    /** The Not edited rows, and what they were found for: the search, the spots, the changes and the structure opened for. */
    private List<Grouped<R>> unchanged = List.of();
    private String unchangedQuery;
    private Object unchangedSpots;
    private Object unchangedState;
    private Object unchangedFocus;
    /** Whether the list and the selected one were last shown one at a time instead of side by side. */
    private boolean single;
    protected R selected;

    ToolsPatches(PackToolsScreen screen, Class<R> refs, String searchHint) {
        super(screen);
        this.refs = refs;
        this.search = new ToolsSearch(searchHint, list::reset);
    }

    /** The patches saved so far. */
    abstract List<P> patches(PackToolsState state);

    abstract R refOf(P patch);

    abstract ResourceLocation templateOf(P patch);

    abstract BlockPos posOf(P patch);

    /** The ones in the structure Pack tools was opened for that can be changed. */
    abstract List<R> inFocus(ToolsFocus focus);

    /** "chest" or "spawner", for the lang keys of the pick button and list heading. */
    abstract String kind();

    /** Starts picking one in the browser. */
    abstract void pickInBrowser();

    /** Whether a change to the one at a spot in a template waits for a /reload. */
    abstract boolean waiting(ResourceLocation template, BlockPos pos);

    /** The row for one picked in the browser that hasn't been changed. */
    abstract Line browserLine(R ref);

    /** The row for a changed one. */
    abstract Line patchLine(P patch);

    /** Ids a row is also found by, besides its structure, piece and what its row says: like its loot table or mob, now and before a change. */
    abstract List<String> searchIds(R ref, P patch);

    /** One in a spot of a piece, if it's of this section's kind: a container with a loot table, or a spawner. */
    abstract R spotRef(ResourceLocation piece, PieceSpots.Spot spot);

    /** What a change here does, while nothing is selected. Returns the y below it. */
    abstract int intro(GuiGraphics g, int x, int y, int w);

    /** Draws the selected one. Returns the y below it. */
    abstract int detail(GuiGraphics g, ToolsUi ui, int x, int y, int w, R ref);

    @Override
    String count() {
        PackToolsState state = screen.state();
        return state == null || patches(state).isEmpty() ? "" : String.valueOf(patches(state).size());
    }

    @Override
    Object selection() {
        return selected;
    }

    @Override
    void select(Object selection) {
        selected = refs.isInstance(selection) ? refs.cast(selection) : null;
        detail.reset();
    }

    @Override
    void init(int x, int y, int w, int h) {
        search.hide();
        if (!oneAtATime(w) || selected == null) {
            search.add(screen, font, x + 1, y + 1, listWidth(w) - 2);
        }
    }

    @Override
    void tick() {
        search.tick();
    }

    @Override
    ToolsSearch search() {
        return search;
    }

    @Override
    int listed() {
        return listed;
    }

    /** The list's width: the full width when it's shown alone. */
    private static int listWidth(int w) {
        return oneAtATime(w) ? w : Math.max(130, Math.min(300, w * 38 / 100));
    }

    /** Whether a row matches the search: by its structure's name or id, its piece's name or id, what its row says, or {@link #searchIds}. */
    private boolean found(R ref, P patch, Line line) {
        if (search.blank()) {
            return true;
        }
        List<String> texts = new ArrayList<>(searchIds(ref, patch));
        texts.add(line.what().getString());
        texts.add(line.detail());
        if (ref.structure() != null) {
            texts.add(StructureNames.structure(ref.structure()));
            texts.add(ref.structure().toString());
        }
        if (ref.template() != null) {
            texts.add(templateName(ref.template()));
            texts.add(ref.template().toString());
        }
        return search.matches(texts.toArray(String[]::new));
    }

    @Override
    Object parse(String text) {
        PackToolsState state = screen.state();
        if (state == null) {
            return null;
        }
        for (P patch : patches(state)) {
            if (templateOf(patch).toString().equals(text)) {
                return refOf(patch);
            }
        }
        return null;
    }

    @Override
    boolean scroll(double mouseX, double mouseY, double delta) {
        // Only the visible one scrolls; see oneAtATime.
        return (!single || selected == null) && list.scroll(mouseX, mouseY, delta)
                || (!single || selected != null) && detail.scroll(mouseX, mouseY, delta);
    }

    /** A row in the list, under the heading of the group it's in: a changed one, or in Not edited, one nobody changed. */
    private record Grouped<T>(String group, T patch) {
    }

    /**
     * The changed ones the search finds, in their groups. With nothing typed, grouped by their structure's mod,
     * as the Structures tab groups structures. While searching, grouped by the structures that use their piece
     * instead, so a structure's name finds its changed ones: under each structure the search finds, or, when
     * the search finds the row itself, under every structure using its piece. A piece no structure is known to
     * use stays under its mod.
     */
    private List<Grouped<P>> changedRows(PackToolsState state) {
        List<Grouped<P>> out = new ArrayList<>();
        for (P patch : patches(state)) {
            boolean itself = found(refOf(patch), patch, patchLine(patch));
            if (search.blank()) {
                out.add(new Grouped<>(modOf(patch, state), patch));
                continue;
            }
            boolean any = false;
            for (ResourceLocation structure : state.pieceStructures().getOrDefault(templateOf(patch), List.of())) {
                if (itself || search.matches(StructureNames.structure(structure), structure.toString())) {
                    out.add(new Grouped<>(structureHeading(structure), patch));
                    any = true;
                }
            }
            if (!any && itself) {
                out.add(new Grouped<>(modOf(patch, state), patch));
            }
        }
        out.sort(Comparator.comparing(Grouped::group, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /**
     * The Not edited section while searching: the ones in every structure's pieces that nobody has changed,
     * under each structure the search finds, or whose own row it finds. Those of the structure Pack tools
     * was opened for that are listed above already aren't listed again. Only the rows in sight are drawn,
     * as a big modpack can have thousands. Returns the y below it.
     */
    private int notEdited(GuiGraphics g, ToolsUi ui, int x, int cy, int rw, List<R> focused, int visibleTop, int visibleBottom) {
        PieceSpots.Spots spots = PackToolsRequests.spots();
        String waiting = spots == null ? "screen.justenoughstructures.tools.reading_pieces" : !spots.ready() ? "screen.justenoughstructures.indexing" : null;
        List<Grouped<R>> rows = waiting == null ? unchanged(spots, focused) : List.of();
        if (waiting == null && rows.isEmpty()) {
            notEditedRows = 0;
            return cy;
        }
        cy += 4 + listHeading(g, x, cy + 4, Component.translatable("screen.justenoughstructures.tools.not_edited").getString(), Gui.labelSoft());
        if (waiting != null) {
            return Gui.fineWrapped(g, font, Component.translatable(waiting), x + 4, cy, rw - 8, Gui.labelSoft()) + 4;
        }
        notEditedRows = rows.size();
        String group = null;
        int rowH = 0;
        for (Grouped<R> grouped : rows) {
            if (!grouped.group().equals(group)) {
                group = grouped.group();
                cy += modHeader(g, x + 1, cy, rw, group, rw - 6);
            }
            R ref = grouped.patch();
            if (rowH > 0 && (cy + rowH < visibleTop || cy > visibleBottom)) {
                cy += rowH;
                continue;
            }
            Line line = browserLine(ref);
            String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(ref.template()), line.what()).getString();
            rowH = row(g, ui, x + 1, cy, rw, Icon.item(line.icon()), name, null, 0, line.detail(), List.of(), () -> screen.pick(ref), 0, ref.sameSpot(selected));
            cy += rowH;
        }
        return cy;
    }

    /** The Not edited rows for the search, found again only when the search, the spots, the changes or the structure opened for change. */
    private List<Grouped<R>> unchanged(PieceSpots.Spots spots, List<R> focused) {
        PackToolsState state = screen.state();
        if (search.query().equals(unchangedQuery) && spots == unchangedSpots && state == unchangedState && screen.focus() == unchangedFocus) {
            return unchanged;
        }
        Set<String> changed = new HashSet<>();
        for (P patch : patches(state)) {
            changed.add(templateOf(patch) + " " + posOf(patch).asLong());
        }
        List<Grouped<R>> out = new ArrayList<>();
        spots.structures().forEach((structure, pieces) -> {
            boolean whole = search.matches(StructureNames.structure(structure), structure.toString());
            String heading = structureHeading(structure);
            for (ResourceLocation piece : pieces) {
                for (PieceSpots.Spot spot : spots.pieces().getOrDefault(piece, List.of())) {
                    R ref = spotRef(piece, spot);
                    if (ref == null || changed.contains(piece + " " + spot.pos().asLong()) || focused.stream().anyMatch(ref::sameSpot)) {
                        continue;
                    }
                    if (whole || found(ref, null, browserLine(ref))) {
                        out.add(new Grouped<>(heading, ref));
                    }
                }
            }
        });
        out.sort(Comparator.comparing((Grouped<R> row) -> row.group(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(row -> templateName(row.patch().template())));
        unchanged = out;
        unchangedQuery = search.query();
        unchangedSpots = spots;
        unchangedState = state;
        unchangedFocus = screen.focus();
        return out;
    }

    /** How many rows Not edited showed when last drawn, or -1 when it wasn't shown or was still waiting. Test hook for the scripted scenarios. */
    int notEditedListed() {
        return notEditedRows;
    }

    /** A structure's heading in the list, as {@link #where} names it. */
    private static String structureHeading(ResourceLocation structure) {
        return StructureNames.structure(structure) + " · " + StructureNames.mod(structure.getNamespace());
    }

    /** The mod of the structure whose piece {@code patch} changes, or of the piece itself when no structure is known to use it. */
    private String modOf(P patch, PackToolsState state) {
        ResourceLocation template = templateOf(patch);
        List<ResourceLocation> users = state.pieceStructures().getOrDefault(template, List.of());
        return StructureNames.mod((users.isEmpty() ? template : users.get(0)).getNamespace());
    }

    /** The patch for {@code ref}, or null if it has none. */
    P patchOf(R ref) {
        if (ref == null || screen.state() == null) {
            return null;
        }
        for (P patch : patches(screen.state())) {
            if (ref.same(patch)) {
                return patch;
            }
        }
        return null;
    }

    @Override
    void render(GuiGraphics g, ToolsUi ui, int x, int y, int w, int h, int mouseX, int mouseY) {
        single = oneAtATime(w);
        if (single && selected != null) {
            int cy = backToList(g, ui, x, y);
            int dTop = detail.begin(g, ui, x, cy, w, y + h - cy);
            int end = detail(g, ui, x, dTop, detail.width(), selected);
            detail.end(g, ui, end - dTop);
            return;
        }
        int leftW = listWidth(w);
        // Under the search box, as wide as the list, or as its label where that's wider, reaching over the column beside it.
        Component pick = Component.translatable("screen.justenoughstructures.tools.pick_" + kind());
        int pickW = Math.min(w, Math.max(leftW, ui.buttonWidth(pick)));
        ui.button(g, pick, x, y + 19, pickW, 18, screen.browser() != null, this::pickInBrowser,
                Component.translatable("screen.justenoughstructures.tools.pick_" + kind() + "_hint"));
        int listTop = y + 41;
        Gui.inset(g, x, listTop, leftW, y + h - listTop, Gui.Tone.PANEL);
        int top = list.begin(g, ui, x + 1, listTop + 1, leftW - 2, y + h - listTop - 2);
        int rw = list.width();
        int cy = top + 2;
        if (single) {
            // No room beside the list, so what this is for goes above it.
            cy = intro(g, x + 4, cy, rw - 8) + 6;
        }
        PackToolsState state = screen.state();
        List<R> focused = screen.focus() == null ? List.of() : inFocus(screen.focus());
        List<R> offered = new ArrayList<>();
        for (R ref : focused) {
            P patch = patchOf(ref);
            if (found(ref, patch, patch == null ? browserLine(ref) : patchLine(patch))) {
                offered.add(ref);
            }
        }
        List<Grouped<P>> changed = changedRows(state);
        listed = offered.size() + changed.size();
        if (!offered.isEmpty()) {
            // The structure Pack tools was opened for, so one of its own can be picked here.
            Gui.fineClipped(g, font, StructureNames.structure(screen.focus().structure()), x + 4, cy, rw - 8, Gui.labelSoft());
            cy += Gui.fineLine(font) + 2;
            for (R ref : offered) {
                P patch = patchOf(ref);
                Line line = patch == null ? browserLine(ref) : patchLine(patch);
                String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(ref.template()), line.what()).getString();
                cy += row(g, ui, x + 1, cy, rw, Icon.item(line.icon()), name, null, 0, line.detail(), List.of(), () -> screen.pick(ref), 0, ref.sameSpot(selected));
            }
            cy += 4;
        }
        if (selected != null && selected.structure() != null && patchOf(selected) == null && focused.stream().noneMatch(selected::sameSpot)) {
            Gui.fine(g, font, Component.translatable("screen.justenoughstructures.tools.from_browser").getString(), x + 4, cy, Gui.labelSoft());
            cy += Gui.fineLine(font) + 2;
            Line line = browserLine(selected);
            String name = Component.translatable("screen.justenoughstructures.tools.chest_name", StructureNames.structure(selected.structure()), line.what())
                    .getString();
            cy += row(g, ui, x + 1, cy, rw, Icon.item(line.icon()), name, null, 0, line.detail(), List.of(), null, 0, true) + 4;
        }
        Gui.fine(g, font, Component.translatable("screen.justenoughstructures.tools.changed_" + kind() + "s").getString(), x + 4, cy, Gui.labelSoft());
        cy += Gui.fineLine(font) + 2;
        if (changed.isEmpty()) {
            // The search hid them, or hid everything in the list; otherwise there are none yet.
            String none = !patches(state).isEmpty() || offered.isEmpty() && !search.blank() ? "no_match" : "none_yet";
            Gui.fine(g, font, Component.translatable("screen.justenoughstructures.tools." + none).getString(), x + 4, cy, Gui.labelSoft());
            cy += Gui.fineLine(font) + 4;
        }
        String group = null;
        for (Grouped<P> grouped : changed) {
            if (!grouped.group().equals(group)) {
                group = grouped.group();
                cy += modHeader(g, x + 1, cy, rw, group, rw - 6);
            }
            P patch = grouped.patch();
            R ref = refOf(patch);
            boolean isSelected = selected != null && selected.same(patch);
            Line line = patchLine(patch);
            String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(templateOf(patch)), line.what()).getString();
            String detailText = line.detail();
            if (waiting(templateOf(patch), posOf(patch))) {
                detailText += " " + Component.translatable("screen.justenoughstructures.tools.after_reload_brackets").getString();
            }
            cy += row(g, ui, x + 1, cy, rw, Icon.item(line.icon()), name, null, 0, detailText, List.of(), () -> screen.pick(ref), 0, isSelected);
        }
        notEditedRows = -1;
        if (!search.blank()) {
            cy = notEdited(g, ui, x, cy, rw, focused, listTop, y + h);
        }
        list.end(g, ui, cy - top + 2);
        if (single) {
            return;
        }

        int dx = x + leftW + 6;
        int dw = Math.min(w - leftW - 6, READABLE);
        int dy = pickW > leftW ? listTop : y;
        int dTop = detail.begin(g, ui, dx, dy, dw, y + h - dy);
        int end = selected == null ? intro(g, dx, dTop + 4, detail.width()) : detail(g, ui, dx, dTop, detail.width(), selected);
        detail.end(g, ui, end - dTop);
    }

    /** Where one is: its structure and mod when it was picked in one, or else its template. */
    static String where(Ref<?> ref) {
        return ref.structure() == null ? ref.template().toString()
                : structureHeading(ref.structure());
    }

    /** The bar under a changed one saying what it's changed from, with Undo. Returns the y below it. */
    int undoBar(GuiGraphics g, ToolsUi ui, Component changed, int x, int y, int w, Runnable undo) {
        Component label = Component.translatable("screen.justenoughstructures.container.undo");
        int undoW = ui.buttonWidth(label);
        int barH = ui.status(g, changed, x, y, w - undoW - 4, ToolsUi.STATUS_CHANGED);
        g.fill(x + w - undoW - 4, y, x + w, y + barH, ToolsUi.statusColours(ToolsUi.STATUS_CHANGED)[0]);
        ui.button(g, label, x + w - undoW - 2, y + (barH - ToolsUi.BUTTON) / 2, true, undo,
                Component.translatable("screen.justenoughstructures.container.undo_hint"));
        return y + Math.max(barH, ToolsUi.BUTTON) + 3;
    }

    /** Whether its patch was undone and is waiting for a /reload. */
    boolean waitingUndo(R ref) {
        return ref.template() != null && waiting(ref.template(), ref.templatePos());
    }
}
