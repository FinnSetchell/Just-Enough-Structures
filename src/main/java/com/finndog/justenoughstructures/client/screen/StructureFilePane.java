package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Standing;
import com.finndog.justenoughstructures.overrides.StructureFileCheck;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.server.StructureFileList;
import com.google.gson.JsonArray;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The file editor's left column: the structure's files by kind, how each stands, and while a pool's piece
 * or a list's processor is open, the others beside it.
 */
final class StructureFilePane {
    private static final int ROW = 18;
    private static final int SOFT_ON_SELECTED = 0xFFD0D0D0;

    private static final ItemStack STRUCTURE_ICON = new ItemStack(Items.FILLED_MAP);
    private static final ItemStack BIOMES_ICON = new ItemStack(Items.COMPASS);
    private static final ItemStack SET_ICON = new ItemStack(Items.PAPER);
    private static final ItemStack POOL_ICON = new ItemStack(Items.JIGSAW);
    private static final ItemStack PROCESSORS_ICON = new ItemStack(Items.BRUSH);

    /** What the list needs from the editor. */
    interface Host {
        /** The files, or null while they're on their way. */
        List<StructureFileList.Row> files();

        /** Whether the structure's pools have been read, so that all of its files are listed. */
        boolean scanned();

        StructureFileNames names();

        /** What's been done to a file, or null if it hasn't been opened. */
        StructureEdit edit(StructureEdit.Key key);

        /** The file that's shown, or null when none is, as while the map is. */
        StructureEdit.Key shown();

        void pick(StructureEdit.Key key, int part);
    }

    private final Font font;
    private final ToolsUi ui;
    private final Host host;
    private final Scroller scroll = new Scroller();

    StructureFilePane(Font font, ToolsUi ui, Host host) {
        this.font = font;
        this.ui = ui;
        this.host = host;
    }

    boolean scroll(double mouseX, double mouseY, double delta) {
        return scroll.scroll(mouseX, mouseY, delta);
    }

    void scrollToTop() {
        scroll.reset();
    }

    /** Draws the files whose name or id has {@code search} in it, or all of them when it's empty. */
    void render(GuiGraphics g, int x, int y, int w, int h, String search) {
        Gui.inset(g, x, y, w, h, Gui.Tone.PANEL);
        int top = scroll.begin(g, ui, x + 1, y + 1, w - 2, h - 2);
        int end = files(g, x + 1, top, scroll.width(), search.trim().toLowerCase(Locale.ROOT));
        scroll.end(g, ui, end - top);
    }

    private int files(GuiGraphics g, int x, int y, int w, String search) {
        List<StructureFileList.Row> all = host.files();
        if (all == null) {
            return note(g, "loading", x, y, w);
        }
        int top = y;
        for (Kind kind : List.of(Kind.STRUCTURE, Kind.BIOMES, Kind.SET)) {
            for (StructureFileList.Row row : all.stream().filter(row -> row.kind() == kind).toList()) {
                String shown = label(all, host.names(), key(row));
                if (matches(row, shown, search)) {
                    y = file(g, x, y, w, row, shown);
                }
            }
        }
        for (Kind kind : List.of(Kind.POOL, Kind.PROCESSORS)) {
            boolean headed = false;
            for (StructureFileList.Row row : all) {
                String name = row.kind() == kind ? host.names().of(kind, row.id()) : null;
                if (name == null || !matches(row, name, search)) {
                    continue;
                }
                if (!headed) {
                    Gui.fine(g, font, text("kind." + kind.key()).getString(), x + 4, y + 5, Gui.labelSoftSmall());
                    y += Gui.fineLine(font) + 7;
                    headed = true;
                }
                y = file(g, x, y, w, row, name);
                y = parts(g, x, y, w, key(row));
            }
        }
        if (y == top) {
            y = note(g, "none_found", x, y, w);
        }
        return host.scanned() ? y : note(g, "not_scanned", x, y, w);
    }

    private int note(GuiGraphics g, String key, int x, int y, int w) {
        return Gui.fineWrapped(g, font, text(key), x + 4, y + 5, w - 8, Gui.labelSoftSmall()) + 4;
    }

    /** By its name or id, or if it's a pool that's been opened, by a piece in it. */
    private boolean matches(StructureFileList.Row row, String name, String search) {
        if (search.isEmpty() || name.toLowerCase(Locale.ROOT).contains(search) || row.id().toString().contains(search)) {
            return true;
        }
        StructureEdit edit = row.kind() == Kind.POOL ? host.edit(key(row)) : null;
        JsonArray pieces = edit == null || edit.draft() == null ? null : JsonPaths.array(edit.draft(), "elements");
        return pieces != null && pieces.toString().contains(search);
    }

    private int file(GuiGraphics g, int x, int y, int w, StructureFileList.Row row, String name) {
        StructureEdit.Key key = key(row);
        StructureEdit edit = host.edit(key);
        boolean selected = key.equals(host.shown()) && (edit == null || edit.part() < 0);
        back(g, x, y, w, ROW, selected, () -> host.pick(key, -1), name);
        Gui.smallItem(g, icon(row.kind()), x + 3, y + 3);
        int right = x + w - 3;
        if (row.users().size() > 1) {
            String shared = "×" + row.users().size();
            right -= Gui.fineWidth(font, shared);
            Gui.fine(g, font, shared, right, y + 6, selected ? SOFT_ON_SELECTED : Gui.labelSoftSmall());
            ui.tooltip(right - 2, y, x + w - right, ROW, text("used_by", row.users().size()));
            right -= 4;
        }
        right = marks(g, ui, row, edit, right, y + 4);
        Gui.drawClipped(g, font, name, x + 18, y + 5, right - x - 20, selected ? 0xFFFFFFFF : Gui.label(), selected);
        return y + ROW;
    }

    /** The other pieces of the pool, or processors of the list, while one is open. The file's own form lists them otherwise. */
    private int parts(GuiGraphics g, int x, int y, int w, StructureEdit.Key key) {
        StructureEdit edit = key.equals(host.shown()) ? host.edit(key) : null;
        if (edit == null || edit.draft() == null || edit.part() < 0) {
            return y;
        }
        boolean pool = key.kind() == Kind.POOL;
        JsonArray items = JsonPaths.array(edit.draft(), pool ? "elements" : "processors");
        float[] shares = pool ? StructureForm.shares(items) : new float[0];
        int h = Gui.fineLine(font) + 5;
        for (int i = 0; items != null && i < items.size(); i++) {
            int index = i;
            String name = pool ? StructureFileNames.piece(JsonPaths.get(items.get(i), "element")) : StructureFileNames.processor(items.get(i));
            boolean selected = edit.part() == i;
            back(g, x, y, w, h, selected, () -> host.pick(key, index), name);
            String percent = pool ? StructureForm.percent(shares[i]) : "";
            int percentX = x + w - 3 - Gui.fineWidth(font, percent);
            Gui.fineClipped(g, font, name, x + 20, y + 3, percentX - x - 26, selected ? 0xFFFFFFFF : Gui.label());
            Gui.fine(g, font, percent, percentX, y + 3, selected ? SOFT_ON_SELECTED : Gui.labelSoftSmall());
            y += h;
        }
        return y + 2;
    }

    private void back(GuiGraphics g, int x, int y, int w, int h, boolean selected, Runnable action, String name) {
        if (selected) {
            g.fill(x, y, x + w, y + h, Gui.rowSelected());
        } else if (ui.hovered(x, y, w, h)) {
            g.fill(x, y, x + w, y + h, Gui.rowHover());
        }
        ui.row(x, y, w, h, action, Component.literal(name));
    }

    // ------------------------------------------------------------------ shared with the map

    static StructureEdit.Key key(StructureFileList.Row row) {
        return new StructureEdit.Key(row.kind(), row.id());
    }

    static ItemStack icon(Kind kind) {
        return switch (kind) {
            case STRUCTURE -> STRUCTURE_ICON;
            case BIOMES -> BIOMES_ICON;
            case SET -> SET_ICON;
            case POOL -> POOL_ICON;
            case PROCESSORS -> PROCESSORS_ICON;
        };
    }

    /** Draws a file's badge and its mark for unsaved changes, ending at {@code right}. Returns the x before them. */
    static int marks(GuiGraphics g, ToolsUi ui, StructureFileList.Row row, StructureEdit edit, int right, int y) {
        ResourceLocation badge = row.standing().isLeftOut() ? Icons.EDITED_BROKEN : switch (row.status()) {
            case BROKEN -> Icons.EDITED_BROKEN;
            case ORIGINAL_CHANGED, ORIGINAL_MISSING -> Icons.EDITED_CHANGED;
            default -> row.standing().use().waits() ? Icons.AFTER_RELOAD : row.status() == LootOverrides.Status.ACTIVE ? Icons.EDITED : null;
        };
        if (badge != null) {
            right -= Icons.SMALL;
            Gui.icon(g, badge, right, y, Icons.SMALL);
            ui.tooltip(right, y - 2, Icons.SMALL, Icons.SMALL + 4, switch (row.standing().use()) {
                case AFTER_RELOAD -> text("waits.reload");
                case AFTER_RELOAD_AND_REOPEN -> text("waits.reload_reopen");
                default -> status(row.status(), row.standing());
            });
            right -= 3;
        }
        if (edit != null && edit.dirty()) {
            right -= 5;
            g.fill(right, y + 3, right + 4, y + 7, ToolsUi.changed());
            ui.tooltip(right - 1, y - 2, 6, Icons.SMALL + 4, Component.translatable("screen.justenoughstructures.editor.unsaved"));
            right -= 3;
        }
        return right;
    }

    /** How a file stands, in words. */
    static Component status(LootOverrides.Status status, Standing standing) {
        if (status == LootOverrides.Status.BROKEN && standing.why() != null && !standing.isLeftOut()) {
            return text("status.broken_why", StructureFileCheck.reason(standing.why()));
        }
        return switch (standing.use()) {
            case LEFT_OUT -> standing.why();
            case AFTER_REOPEN -> text("status." + (status == LootOverrides.Status.NONE ? "removed" : "reopen"));
            case AFTER_RELOAD -> text("status." + (status == LootOverrides.Status.NONE ? "removed_reload" : "reload"));
            case AFTER_RELOAD_AND_REOPEN -> text("status." + (status == LootOverrides.Status.NONE ? "removed_reload_reopen" : "reload_reopen"));
            case NONE, IN_USE -> text("status." + status.name().toLowerCase(Locale.ROOT));
        };
    }

    /** What a file is called: a pool or processor list by its name, and the others by what they're for, with the name too if there's more than one. */
    static String label(List<StructureFileList.Row> all, StructureFileNames names, StructureEdit.Key file) {
        String name = names.of(file.kind(), file.id());
        if (file.kind() == Kind.POOL || file.kind() == Kind.PROCESSORS) {
            return name;
        }
        String use = text("kind." + file.kind().key()).getString();
        return all.stream().filter(row -> row.kind() == file.kind()).count() > 1 ? use + ": " + name : use;
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("screen.justenoughstructures.files." + key, args);
    }
}
