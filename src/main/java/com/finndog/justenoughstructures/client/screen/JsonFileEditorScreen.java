package com.finndog.justenoughstructures.client.screen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * A screen that edits a JSON file through a {@link JsonForm}: the one text box that moves to the
 * clicked field, the list a dropdown opens, and the values suggested while typing. Subclasses lay
 * out the screen, create the text box, and route keys and the mouse to these.
 */
abstract class JsonFileEditorScreen extends BackdropScreen implements JsonForm.Host {
    /** The single text box for typing in the form, moved to the clicked field. */
    EditBox inline;
    String editingId;
    Consumer<String> editingCommit;
    /** Where each field was drawn this frame, so the text box can follow its field as the form scrolls. */
    final Map<String, int[]> fieldRects = new HashMap<>();
    Choice choice;
    /** Suggested values listed under the field being typed in, for fields that have them. */
    Suggestions suggestions;

    JsonFileEditorScreen(Component title) {
        super(title);
    }

    // ------------------------------------------------------------------ typing in the form

    @Override
    public void edit(String id, int[] rect, String text, Consumer<String> commit) {
        commitEditing();
        if (inline == null) {
            return;
        }
        editingId = id;
        editingCommit = commit;
        inline.setValue(text);
        inline.moveCursorToEnd();
        inline.setHighlightPos(0);
        place(inline, rect);
        inline.visible = true;
        setFocused(inline);
        inline.setFocused(true);
    }

    @Override
    public void edit(String id, int[] rect, String text, Consumer<String> commit, LootOptions.Source options) {
        edit(id, rect, text, commit);
        if (editingId != null && options != null) {
            suggestions = new Suggestions(rect, options, text);
        }
    }

    /** Puts a listed option in the field being typed in, as if it had been typed. */
    void pickSuggestion(LootOptions.Option option) {
        if (inline != null) {
            inline.setValue(option.id());
        }
        commitEditing();
    }

    @Override
    public String editing() {
        return editingId;
    }

    @Override
    public void drawn(String id, int[] rect) {
        fieldRects.put(id, rect);
    }

    static void place(EditBox box, int[] rect) {
        box.setX(rect[0] + 4);
        box.setY(rect[1] + 3);
        box.setWidth(Math.max(10, rect[2] - 8));
    }

    /** Writes the typed text into the table and hides the text box. */
    void commitEditing() {
        if (editingId == null) {
            return;
        }
        Consumer<String> commit = editingCommit;
        String text = inline == null ? null : inline.getValue();
        stopEditing();
        if (text != null) {
            commit.accept(text);
        }
    }

    void stopEditing() {
        editingId = null;
        editingCommit = null;
        suggestions = null;
        if (inline != null) {
            inline.visible = false;
            inline.setFocused(false);
        }
        if (getFocused() == inline) {
            setFocused(null);
        }
    }

    @Override
    public void choose(int[] rect, List<String> options, Function<String, String> names, String current, Consumer<String> pick) {
        commitEditing();
        choice = new Choice(rect, options, names, current, pick);
    }

    // ------------------------------------------------------------------ the list to choose from

    /** A dropdown list under a box in the form, like a function's kind. */
    final class Choice {
        private static final int LINE = 12;
        private final List<String> options;
        private final Function<String, String> names;
        private final String current;
        private final Consumer<String> pick;
        private final int x, y, w, h;
        final Scroll scroll = new Scroll(LINE * 2);

        Choice(int[] rect, List<String> options, Function<String, String> names, String current, Consumer<String> pick) {
            this.options = options;
            this.names = names;
            this.current = current;
            this.pick = pick;
            int widest = rect[2];
            for (String option : options) {
                widest = Math.max(widest, font.width(names.apply(option)) + 12);
            }
            h = Math.min(options.size() * LINE + 2, Math.max(60, Math.min(170, height - rect[1] - rect[3] - 8)));
            scroll.fit(h, options.size() * LINE + 2);
            // Room for the bar beside the longest name.
            w = Math.min(widest + (scroll.scrolls() ? 6 : 0), width - 12);
            x = Math.max(4, Math.min(rect[0], width - w - 4));
            int below = rect[1] + rect[3];
            y = below + h <= height - 4 ? below : Math.max(4, rect[1] - h);
            int index = options.indexOf(current);
            if (index >= 0) {
                scroll.to(index * LINE - h / 2);
            }
        }

        void render(GuiGraphics g, int mouseX, int mouseY) {
            g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFFFFFFFF);
            g.fill(x, y, x + w, y + h, 0xFF202020);
            Gui.scissor(g, x, y, x + w, y + h);
            int cy = y + 1 - scroll.top();
            int room = scroll.scrolls() ? 6 : 0;
            for (String option : options) {
                if (cy + LINE > y && cy < y + h) {
                    boolean over = mouseX >= x && mouseX < x + w - room && mouseY >= Math.max(cy, y) && mouseY < Math.min(cy + LINE, y + h);
                    if (over) {
                        g.fill(x, cy, x + w, cy + LINE, 0xFF4B5280);
                    }
                    int colour = option.equals(current) ? 0xFFFFFF55 : 0xFFE0E0E0;
                    Gui.drawClipped(g, font, names.apply(option), x + 4, cy + 2, w - 8 - room, colour, false);
                }
                cy += LINE;
            }
            Gui.endScissor(g);
            Gui.slimBar(g, x + w, y, h, scroll);
        }

        /** Returns the grabbed scroll bar if the press is on it, or null. */
        HeldBar grabBar(double mouseX, double mouseY) {
            return HeldBar.at(scroll, mouseX, mouseY, x + w, y, h);
        }

        int[] barPoint(float along) {
            return scroll.scrolls() ? new int[]{x + w - 3, y + 1 + Math.round((h - 3) * along)} : null;
        }

        void click(double mouseX, double mouseY) {
            String option = optionAt(mouseX, mouseY);
            if (option != null) {
                pick.accept(option);
            }
        }

        private String optionAt(double mouseX, double mouseY) {
            if (mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) {
                return null;
            }
            int index = (int) ((mouseY - y - 1 + scroll.offset()) / LINE);
            return index >= 0 && index < options.size() ? options.get(index) : null;
        }

        /** What the narrator reads for the option at a point, or null. */
        NarrationSupplier narrationAt(double mouseX, double mouseY) {
            String option = optionAt(mouseX, mouseY);
            return option == null ? null : Narration.row(Component.literal(names.apply(option)));
        }

        void scroll(double delta) {
            scroll.wheel(delta);
        }

        int[] centre(String option) {
            int index = options.indexOf(option);
            if (index < 0) {
                return null;
            }
            scroll.to(index * LINE);
            return new int[]{x + w / 2, y + 1 + index * LINE - scroll.top() + LINE / 2};
        }
    }

    // ------------------------------------------------------------------ options while typing

    /**
     * Suggested values listed under the field being typed in, like misode's generator: all of them
     * until something is typed, then those whose name or id contains the text, with matches at the
     * start first. Up and Down move through them, and Enter, Tab or a click fills one in. Text that
     * isn't listed, like an id from a mod that isn't installed, can still be entered with Enter.
     */
    final class Suggestions {
        private static final int LINE = 12;
        private static final int ROWS = 10;
        private final int[] rect;
        private final LootOptions.Source source;
        /** The text when the list opened. Until it changes, every option shows, with the current value highlighted. */
        private final String opened;
        private String query;
        private List<LootOptions.Option> shown = List.of();
        private int highlight = -1;
        // Three rows per wheel notch. Stored in pixels like other lists, and read back as whole rows.
        final Scroll scroll = new Scroll(LINE * 3);
        private int x, y, w, h;

        Suggestions(int[] rect, LootOptions.Source source, String opened) {
            this.rect = rect;
            this.source = source;
            this.opened = opened;
        }

        private void update() {
            String text = inline == null ? "" : inline.getValue();
            String q = text.equals(opened) ? "" : text.trim().toLowerCase(Locale.ROOT);
            if (q.equals(query)) {
                return;
            }
            query = q;
            List<LootOptions.Option> all = source.list();
            highlight = -1;
            if (q.isEmpty()) {
                shown = all;
                for (int i = 0; i < all.size(); i++) {
                    if (all.get(i).id().equals(opened.trim()) || source.name(opened.trim()) != null && all.get(i).name().equals(source.name(opened.trim()))) {
                        highlight = i;
                        break;
                    }
                }
            } else {
                List<LootOptions.Option> starting = new ArrayList<>();
                List<LootOptions.Option> containing = new ArrayList<>();
                for (LootOptions.Option option : all) {
                    String id = option.id().toLowerCase(Locale.ROOT);
                    String path = id.substring(id.indexOf(':') + 1);
                    String name = option.name().toLowerCase(Locale.ROOT);
                    if (id.startsWith(q) || path.startsWith(q) || name.startsWith(q)) {
                        starting.add(option);
                    } else if (id.contains(q) || name.contains(q)) {
                        containing.add(option);
                    }
                }
                shown = new ArrayList<>(starting);
                shown.addAll(containing);
                // Only a match at the start is highlighted for Enter; otherwise Enter keeps the typed text.
                highlight = starting.isEmpty() ? -1 : 0;
            }
            scroll.fit(ROWS * LINE, shown.size() * LINE);
            scroll.to(highlight < 0 ? 0 : (highlight - ROWS / 2) * LINE);
            layout();
        }

        /** Returns the first visible row. */
        private int first() {
            return (int) Math.round(scroll.offset() / LINE);
        }

        private void layout() {
            int widest = rect[2];
            for (int i = 0; i < Math.min(shown.size(), 300); i++) {
                LootOptions.Option option = shown.get(i);
                widest = Math.max(widest, iconRoom() + font.width(option.name()) + (sameAsId(option) ? 0 : Gui.fineWidth(font, option.id()) + 8) + 12);
            }
            w = Math.min(widest, Math.min(Math.max(rect[2], 320), width - 8));
            h = Math.min(shown.size(), ROWS) * LINE + 2;
            x = Math.max(4, Math.min(rect[0], width - w - 4));
            int below = rect[1] + rect[3] + 1;
            y = below + h <= height - 4 ? below : Math.max(4, rect[1] - h - 1);
        }

        private int iconRoom() {
            return source.hasIcons() ? 13 : 0;
        }

        private boolean sameAsId(LootOptions.Option option) {
            return option.name().equalsIgnoreCase(option.id());
        }

        void render(GuiGraphics g, int mouseX, int mouseY) {
            update();
            if (shown.isEmpty()) {
                return;
            }
            g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFFFFFFFF);
            g.fill(x, y, x + w, y + h, 0xFF202020);
            int first = first();
            int rows = Math.min(shown.size() - first, ROWS);
            for (int i = 0; i < rows; i++) {
                int index = first + i;
                LootOptions.Option option = shown.get(index);
                int cy = y + 1 + i * LINE;
                boolean over = mouseX >= x && mouseX < x + w && mouseY >= cy && mouseY < cy + LINE;
                if (index == highlight || over) {
                    g.fill(x, cy, x + w, cy + LINE, index == highlight ? 0xFF4B5280 : 0xFF3A3A3A);
                }
                int right = x + w - (shown.size() > ROWS ? 8 : 3);
                int idRoom = sameAsId(option) ? 0 : Math.min(Gui.fineWidth(font, option.id()), (right - x) / 2);
                ItemStack icon = source.icon(option.id());
                if (!icon.isEmpty()) {
                    Gui.smallItem(g, icon, x + 2, cy);
                }
                Gui.drawClipped(g, font, option.name(), x + 4 + iconRoom(), cy + 2, right - x - 6 - iconRoom() - (idRoom > 0 ? idRoom + 6 : 0), 0xFFE0E0E0, false);
                if (idRoom > 0) {
                    Gui.fineClipped(g, font, option.id(), right - idRoom, cy + 3, idRoom, 0xFF8C8C8C);
                }
            }
            Gui.slimBar(g, x + w, y, h, scroll);
        }

        /** Returns the grabbed scroll bar if the press is on it, or null. */
        HeldBar grabBar(double mouseX, double mouseY) {
            update();
            return shown.isEmpty() ? null : HeldBar.at(scroll, mouseX, mouseY, x + w, y, h);
        }

        int[] barPoint(float along) {
            update();
            return !shown.isEmpty() && scroll.scrolls() ? new int[]{x + w - 3, y + 1 + Math.round((h - 3) * along)} : null;
        }

        boolean contains(double mouseX, double mouseY) {
            update();
            return !shown.isEmpty() && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        }

        LootOptions.Option at(double mouseX, double mouseY) {
            int index = (int) ((mouseY - y - 1) / LINE) + first();
            return index >= 0 && index < shown.size() ? shown.get(index) : null;
        }

        void move(int direction) {
            update();
            if (shown.isEmpty()) {
                return;
            }
            highlight = Math.max(0, Math.min(shown.size() - 1, highlight + direction));
            if (highlight < first()) {
                scroll.to(highlight * LINE);
            } else if (highlight >= first() + ROWS) {
                scroll.to((highlight - ROWS + 1) * LINE);
            }
        }

        LootOptions.Option highlighted() {
            update();
            return highlight >= 0 && highlight < shown.size() ? shown.get(highlight) : null;
        }

        void scroll(double delta) {
            // Three whole rows per notch, however small the wheel delta.
            scroll.to((first() - (int) Math.signum(delta) * 3) * LINE);
        }
    }
}
