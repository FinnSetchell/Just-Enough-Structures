package com.finndog.justenoughstructures.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * A form drawn from a JSON file each frame, its controls bound to paths in the file: text and number
 * fields, dropdowns, checkboxes, lists, maps of ids, and text components. Typing goes through the
 * editor screen's one text box; every change is written straight into the file. Subclasses draw the
 * cards for their kind of file from these.
 */
abstract class JsonForm<H extends JsonForm.Host> {
    /** Callbacks from the form to the editor screen. */
    interface Host {
        JsonObject draft();

        /** Called after the file changes. */
        void changed();

        /** Starts typing in a clicked field; {@code commit} receives the text when done. */
        void edit(String id, int[] rect, String text, Consumer<String> commit);

        /** The same, for a field with suggested values, which are listed under it while typing. */
        void edit(String id, int[] rect, String text, Consumer<String> commit, LootOptions.Source options);

        /** Returns the id of the field being typed in, or null. The form leaves that field for the text box to draw. */
        String editing();

        /** Records where a field was drawn this frame. */
        void drawn(String id, int[] rect);

        /** Opens a list under {@code rect} to choose one of {@code options}. */
        void choose(int[] rect, List<String> options, Function<String, String> names, String current, Consumer<String> pick);

        /** Whether all of a field just added can be seen, to start typing in it. If not, the editor scrolls to it and it's asked again. */
        default boolean reveal(int[] rect) {
            return true;
        }

        /** Shows why typed text was refused. */
        void refused(Component why);
    }

    final H host;

    JsonForm(Font font, ToolsUi ui, H host) {
        this.font = font;
        this.ui = ui;
        this.host = host;
    }

    static final int FIELD = 14;

    static final int LABEL_W = 72;

    /** Label column width this frame: narrower in a narrow form, so the controls keep room. */
    int labelW = LABEL_W;

    static final int GAP = 3;

    static final int INDENT = 6;

    final Font font;

    final ToolsUi ui;

    JsonObject draft() {
        return host.draft();
    }

    /**
     * Draws a JSON field for each setting of an unknown kind, and a link to add a setting. A new
     * setting's name is typed first, then its value.
     */
    int generic(GuiGraphics g, int x, int y, int w, String path, List<String> skip) {
        JsonObject object = JsonPaths.object(draft(), path);
        if (object == null) {
            return y;
        }
        for (Map.Entry<String, JsonElement> e : object.entrySet()) {
            if (skip.contains(e.getKey())) {
                continue;
            }
            String key = e.getKey();
            y = labelled(g, x, y, w, StructureNames.pretty(key), (cx, cw) -> raw(g, cx, y(), cw, JsonPaths.join(path, JsonPaths.key(key))));
        }
        if (!path.equals(naming)) {
            ui.link(g, text("add_setting"), x + 4, y + 1, true, () -> {
                naming = path;
                pendingEdit = path + "#setting";
            });
            return y + Gui.fineLine(font) + 5;
        }
        String id = path + "#setting";
        return row(g, x, y, w, "setting_name", (cx, cw) -> {
            int[] rect = {cx, y(), cw - 12, FIELD};
            host.drawn(id, rect);
            boolean lit = id.equals(host.editing()) || ui.hovered(rect[0], rect[1], rect[2], FIELD);
            g.fill(rect[0], rect[1], rect[0] + rect[2], rect[1] + FIELD, lit ? 0xFFFFFFFF : 0xFFA0A0A0);
            g.fill(rect[0] + 1, rect[1] + 1, rect[0] + rect[2] - 1, rect[1] + FIELD - 1, 0xFF000000);
            Consumer<String> named = name -> nameSetting(path, name.trim());
            ui.spot(rect[0], rect[1], rect[2], FIELD, () -> host.edit(id, rect, "", named));
            if (id.equals(pendingEdit)) {
                pendingEdit = null;
                host.edit(id, rect, "", named);
            }
            removeX(g, cx + cw - 8, y(), () -> naming = null);
        });
    }

    /**
     * Adds an empty setting with the typed name and starts editing its value. An empty name does
     * nothing; an existing name is refused.
     */
    void nameSetting(String path, String name) {
        naming = null;
        JsonObject object = JsonPaths.object(draft(), path);
        if (object == null || name.isEmpty()) {
            return;
        }
        if (object.has(name)) {
            host.refused(text("setting_there", name));
            return;
        }
        pendingEdit = JsonPaths.join(path, JsonPaths.key(name));
        set(pendingEdit, new JsonPrimitive(""));
    }

    /** A dropdown of {@code options} for the value at {@code path}; an optional one can be left unset. */
    void choice(GuiGraphics g, int x, int y, int w, String path, LootOptions.Source options, boolean optional) {
        String current = JsonPaths.get(draft(), path) == null ? "" : JsonPaths.string(draft(), path, "");
        choiceBox(g, x, y, w, path, options, current, optional, picked -> set(path, picked.isEmpty() ? null : new JsonPrimitive(picked)));
    }

    void choiceBox(GuiGraphics g, int x, int y, int w, String id, LootOptions.Source options, String current, boolean optional,
                           Consumer<String> pick) {
        List<String> ids = new java.util.ArrayList<>();
        if (optional) {
            ids.add("");
        }
        options.list().forEach(o -> ids.add(o.id()));
        if (!current.isEmpty() && !ids.contains(current) && options.name(current) == null) {
            ids.add(current);
        }
        dropdown(g, x, y, w, id, ids, option -> {
            if (option.isEmpty()) {
                return text("not_set").getString();
            }
            String name = options.name(option);
            return name != null ? name : option;
        }, current, pick);
    }

    /** A yes, no or either dropdown: true, false, or left out. */
    void maybe(GuiGraphics g, int x, int y, int w, String path) {
        JsonElement value = JsonPaths.get(draft(), path);
        String current = value == null ? "" : String.valueOf(JsonPaths.bool(draft(), path));
        dropdown(g, x, y, Math.min(w, 80), path, List.of("", "true", "false"),
                option -> text(option.isEmpty() ? "either" : option.equals("true") ? "yes" : "no").getString(), current,
                picked -> set(path, picked.isEmpty() ? null : new JsonPrimitive(Boolean.parseBoolean(picked))));
    }

    /** A min and max range, either of which can be empty. A single number stays a single number. */
    void range(GuiGraphics g, int x, int y, int w, String path) {
        JsonElement value = JsonPaths.get(draft(), path);
        if (value != null && value.isJsonPrimitive()) {
            number(g, x, y, Math.min(w, 60), path, Kind.NUMBER, "");
            return;
        }
        String from = text("range_from").getString();
        String to = text("range_to").getString();
        int each = Math.max(14, Math.min(60, (w - Gui.fineWidth(font, from) - Gui.fineWidth(font, to) - 10) / 2));
        Gui.fine(g, font, from, x, y + 4, Gui.labelSoft());
        int fx = x + Gui.fineWidth(font, from) + 3;
        number(g, fx, y, each, at(path, "min"), Kind.NUMBER, "");
        int tx = fx + each + 4;
        Gui.fine(g, font, to, tx, y + 4, Gui.labelSoft());
        number(g, tx + Gui.fineWidth(font, to) + 3, y, each, at(path, "max"), Kind.NUMBER, "");
    }

    /** A list of numbers, like a chance for each enchantment level, each with an x, and a link to add one. */
    int numberList(GuiGraphics g, int x, int y, int w, String key, String path) {
        return listRows(g, x, y, w, label(key).getString(), size(path), null, () -> append(path, JsonPaths.number(0)), (index, cx, cw) -> {
            String itemPath = at(path, index);
            Gui.fine(g, font, text("level", index).getString(), cx, y() + 3, Gui.labelSoft());
            number(g, cx + 40, y(), 50, itemPath, Kind.NUMBER, "0");
            removeX(g, cx + 96, y(), () -> remove(itemPath));
        });
    }

    /** Lines of text, like lore: a box for each, an x to take it out, and a link to add another. */
    int textList(GuiGraphics g, int x, int y, int w, String key, String path) {
        return listRows(g, x, y, w, label(key).getString(), size(path), null, () -> append(path, new JsonPrimitive("")), (index, cx, cw) -> {
            String itemPath = at(path, index);
            textComponent(g, cx, y(), cw - 12, itemPath);
            removeX(g, cx + cw - 8, y(), () -> remove(itemPath));
        });
    }

    /** Draws the list item at {@code index} (from 0) in place of a row's control. */
    interface ListRow {
        void draw(int index, int x, int w);
    }

    /**
     * Draws a row for each of a list's {@code count} items with {@code row}, the list's label on the
     * first, then a row with an add link that runs {@code add}. {@code empty}, if given, shows beside
     * that link when the list is empty, to say what that means. Returns the y below them.
     */
    int listRows(GuiGraphics g, int x, int y, int w, String label, int count, Component empty, Runnable add, ListRow row) {
        for (int i = 0; i <= count; i++) {
            int index = i;
            y = labelled(g, x, y, w, i == 0 ? label : "", (cx, cw) -> {
                if (index < count) {
                    row.draw(index, cx, cw);
                    return;
                }
                if (count == 0 && empty != null) {
                    Gui.fine(g, font, empty.getString(), cx, y() + 3, Gui.labelSoft());
                }
                Component link = text("add");
                ui.link(g, link, cx + cw - Gui.fineWidth(font, link.getString()), y() + 3, true, add);
            });
        }
        return y;
    }

    /** Returns the size of the list at the path, or 0 if there's no list. */
    int size(String path) {
        JsonArray items = JsonPaths.array(draft(), path);
        return items == null ? 0 : items.size();
    }

    static String at(String path, Object part) {
        return JsonPaths.join(path, part);
    }

    /** A new object from key and value pairs, for adding to a list. */
    static JsonObject object(Object... pairs) {
        JsonObject out = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            Object value = pairs[i + 1];
            out.add((String) pairs[i], value instanceof Number n ? JsonPaths.number(n.doubleValue()) : new JsonPrimitive(String.valueOf(value)));
        }
        return out;
    }

    /** Draws a card's title bar, with an optional link at the right. Returns the y below it. */
    int head(GuiGraphics g, int x, int y, int w, Component title, Component action, Runnable onAction) {
        g.fill(x, y, x + w, y + 14, 0xFF8B8B8B);
        int right = x + w - 4;
        if (action != null) {
            right -= Gui.fineWidth(font, action.getString());
            ui.headLink(g, action, right, y + 4, onAction);
        }
        Gui.drawClipped(g, font, title.getString(), x + 4, y + 3, Math.max(20, right - x - 10), 0xFFFFFFFF, true);
        return y + 16;
    }

    /** Draws a card's border once its height is known. Returns the y below it. */
    int end(GuiGraphics g, int x, int top, int y, int w) {
        int bottom = y + 2;
        g.fill(x, top, x + 1, bottom, 0xFF8B8B8B);
        g.fill(x + w - 1, top, x + w, bottom, 0xFF8B8B8B);
        g.fill(x, bottom - 1, x + w, bottom, 0xFF8B8B8B);
        return bottom;
    }

    /** The y of the row being drawn, read by the control lambdas through y(). */
    int rowY;

    /** The label of the row being drawn, or null, so the narrator can say which setting a control is. */
    String rowLabel;

    int y() {
        return rowY;
    }

    interface Control {
        void draw(int x, int w);
    }

    /** A label and its control. Returns the y below them. */
    int row(GuiGraphics g, int x, int y, int w, String key, Control control) {
        // A tooltip on the label explaining the field, where the lang file has one.
        String help = helpKey(key);
        if (Language.getInstance().has(help)) {
            ui.tooltip(x, y, labelW, FIELD, Component.translatable(help));
        }
        return labelled(g, x, y, w, label(key).getString(), control);
    }

    /** What a field is called. */
    Component label(String key) {
        return text("field." + key);
    }

    /** The lang key of what explains a field. */
    String helpKey(String key) {
        return "screen.justenoughstructures.editor.help." + key;
    }

    int labelled(GuiGraphics g, int x, int y, int w, String label, Control control) {
        Gui.fineClipped(g, font, label, x + 4, y + (FIELD - Gui.fineLine(font)) / 2 + 1, labelW - 8, Gui.labelSoftSmall());
        rowY = y;
        rowLabel = label.isEmpty() ? null : label;
        control.draw(x + labelW, w - labelW - 4);
        rowLabel = null;
        return y + FIELD + GAP;
    }

    void soft(GuiGraphics g, int x, String text) {
        g.drawString(font, text, x, rowY + 3, Gui.labelSoft(), false);
    }

    /** What a typed field holds, which decides how its text is read back. */
    enum Kind { TEXT, OPTIONAL_TEXT, INT, NUMBER, RAW, COMPONENT }

    /** A text field, drawn here and edited through the editor's single text box when clicked. */
    void field(GuiGraphics g, int x, int y, int w, String path, Kind kind, String shown) {
        box(g, x, y, w, path, shown, text -> commit(path, kind, text));
        if (kind == Kind.RAW && font.width(shown) > w - 8) {
            ui.tooltip(x, y, w, FIELD, Component.literal(shown));
        }
    }

    /** Draws a field box showing {@code shown}; typed text goes to {@code typed}. {@code id} identifies the box in the form. */
    void box(GuiGraphics g, int x, int y, int w, String id, String shown, Consumer<String> typed) {
        int[] rect = {x, y, w, FIELD};
        host.drawn(id, rect);
        boolean editing = id.equals(host.editing());
        boolean over = ui.hovered(x, y, w, FIELD);
        g.fill(x, y, x + w, y + FIELD, over || editing ? 0xFFFFFFFF : 0xFFA0A0A0);
        g.fill(x + 1, y + 1, x + w - 1, y + FIELD - 1, 0xFF000000);
        if (!editing) {
            Gui.drawClipped(g, font, shown, x + 4, y + 3, w - 8, 0xFFE0E0E0, false);
        }
        outline(g, id, rect);
        ui.spot(x, y, w, FIELD, () -> host.edit(id, rect, shown, typed));
        if (id.equals(pendingEdit) && host.reveal(rect)) {
            pendingEdit = null;
            host.edit(id, rect, shown, typed);
        }
    }

    void text(GuiGraphics g, int x, int y, int w, String path, boolean optional) {
        field(g, x, y, w, path, optional ? Kind.OPTIONAL_TEXT : Kind.TEXT, JsonPaths.string(draft(), path, ""));
    }

    void number(GuiGraphics g, int x, int y, int w, String path, Kind kind, String fallback) {
        JsonElement value = JsonPaths.get(draft(), path);
        field(g, x, y, w, path, kind, value == null ? fallback : shown(value));
    }

    /** A value as it reads in a field: whole numbers without ".0", as people write them. */
    static String shown(JsonElement value) {
        if (value instanceof JsonPrimitive p && p.isNumber()) {
            double number = p.getAsDouble();
            return number == Math.rint(number) && Math.abs(number) < 1e15 ? String.valueOf((long) number) : p.getAsString();
        }
        return value.isJsonPrimitive() ? value.getAsString() : value.toString();
    }

    void raw(GuiGraphics g, int x, int y, int w, String path) {
        JsonElement value = JsonPaths.get(draft(), path);
        String shown = value == null ? "" : value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : value.toString();
        field(g, x, y, w, path, Kind.RAW, shown);
    }

    /** Yes or no; {@code fallback} is what the game takes when it's left out, as some default to yes. */
    void check(GuiGraphics g, int x, int y, String path, boolean fallback) {
        JsonElement value = JsonPaths.get(draft(), path);
        boolean on = value == null ? fallback : JsonPaths.bool(draft(), path);
        ui.check(g, text(on ? "yes" : "no"), named(text(on ? "yes" : "no")), x, y + 3, on, () -> set(path, new JsonPrimitive(!on)));
    }

    /** A box showing the current choice, which opens the list of options. */
    void dropdown(GuiGraphics g, int x, int y, int w, String id, List<String> options, Function<String, String> names, String current,
                          Consumer<String> pick) {
        int[] rect = {x, y, w, FIELD};
        host.drawn(id, rect);
        boolean over = ui.hovered(x, y, w, FIELD);
        g.fill(x, y, x + w, y + FIELD, over ? 0xFFFFFFFF : 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + FIELD - 1, over ? 0xFF7A7A7A : 0xFF6D6D6D);
        Gui.drawClipped(g, font, names.apply(current), x + 4, y + 3, w - 16, 0xFFFFFFFF, true);
        Gui.blit(g, Icons.DROPDOWN, x + w - 10, y + 5, 0, 0, Icons.DROPDOWN_W, Icons.DROPDOWN_H, Icons.DROPDOWN_W, Icons.DROPDOWN_H);
        outline(g, id, rect);
        Component value = Component.literal(names.apply(current));
        ui.press(x, y, w, FIELD, () -> host.choose(rect, options, names, current, pick),
                Narration.button(rowLabel == null ? value : CommonComponents.optionNameValue(Component.literal(rowLabel), value)));
    }

    /** What the narrator calls a control on the row being drawn: the row's label, or {@code fallback} on a row without one. */
    Component named(Component fallback) {
        return rowLabel == null ? fallback : Component.literal(rowLabel);
    }

    private static final int WRONG = 0xFFFF5555;

    /** Where something's wrong, which is outlined in red, or null. */
    private String wrong;
    private boolean outlined;

    /** Whether what's wrong still has to be scrolled to. */
    boolean seeking;

    /** Outlines the field at a path in red and scrolls to it, or with null none. */
    void mark(String path) {
        wrong = path;
        outlined = false;
        seeking = path != null;
    }

    String marked() {
        return wrong;
    }

    /** Whether a field has been outlined for it. Test hook for the scripted scenarios. */
    boolean outlined() {
        return outlined;
    }

    /** Outlines a field just drawn if it holds what's wrong, which may be further in, like a block state's name. */
    private void outline(GuiGraphics g, String id, int[] rect) {
        if (wrong == null || !wrong.equals(id) && !wrong.startsWith(id + ".")) {
            return;
        }
        if (seeking && host.reveal(rect)) {
            seeking = false;
        }
        outlined = true;
        int right = rect[0] + rect[2];
        int bottom = rect[1] + rect[3];
        g.fill(rect[0] - 1, rect[1] - 1, right + 1, rect[1] + 1, WRONG);
        g.fill(rect[0] - 1, bottom - 1, right + 1, bottom + 1, WRONG);
        g.fill(rect[0] - 1, rect[1] + 1, rect[0] + 1, bottom - 1, WRONG);
        g.fill(right - 1, rect[1] + 1, right + 1, bottom - 1, WRONG);
    }

    /** A field just added to a list, to start typing in as soon as it's drawn. */
    String pendingEdit;

    /** Path of the function, condition or entry getting a new setting while its name is typed. Null for none. */
    String naming;

    /**
     * A field for an id, like an enchantment or a potion, with suggested values listed under it while
     * typing. It shows the id's name, and the id itself while typing; an id the game doesn't know
     * shows in amber.
     */
    void pick(GuiGraphics g, int x, int y, int w, String path, LootOptions.Source options, boolean optional) {
        // Some take a list or the whole thing written out as well as an id, which is shown as JSON.
        JsonElement now = JsonPaths.get(draft(), path);
        String value = now == null || now.isJsonNull() ? "" : now.isJsonPrimitive() ? now.getAsString() : now.toString();
        pickBox(g, x, y, w, path, value, options, text -> {
            String typed = text.trim();
            if (!typed.equals(value.trim())) {
                commit(path, typed.startsWith("[") || typed.startsWith("{") ? Kind.RAW : optional ? Kind.OPTIONAL_TEXT : Kind.TEXT, text);
            }
        });
    }

    /** What a field shows for an id that's one of its options, or null for one the game doesn't know. */
    String shownName(LootOptions.Source options, String id) {
        return options.name(id);
    }

    void pickBox(GuiGraphics g, int x, int y, int w, String id, String value, LootOptions.Source options, Consumer<String> commit) {
        int[] rect = {x, y, w, FIELD};
        host.drawn(id, rect);
        boolean editing = id.equals(host.editing());
        boolean over = ui.hovered(x, y, w, FIELD);
        g.fill(x, y, x + w, y + FIELD, over || editing ? 0xFFFFFFFF : 0xFFA0A0A0);
        g.fill(x + 1, y + 1, x + w - 1, y + FIELD - 1, 0xFF000000);
        String name = shownName(options, value.trim());
        if (!editing) {
            ItemStack icon = options.icon(value.trim());
            int textX = x + 4;
            if (!icon.isEmpty()) {
                Gui.smallItem(g, icon, x + 2, y + 1);
                textX += 12;
            }
            int colour = name != null || value.isBlank() ? 0xFFE0E0E0 : 0xFFFFC060;
            Gui.drawClipped(g, font, name != null ? name : value, textX, y + 3, x + w - 12 - textX, colour, false);
            for (int i = 0; i < 4; i++) {
                g.fill(x + w - 10 + i, y + 5 + i, x + w - 3 - i, y + 6 + i, 0xFFA0A0A0);
            }
            if (over && !value.isBlank()) {
                ui.tooltip(x, y, w, FIELD, name != null ? Component.literal(value) : text("not_in_game"));
            }
        }
        outline(g, id, rect);
        ui.spot(x, y, w, FIELD, () -> host.edit(id, rect, value, commit, options));
        if (id.equals(pendingEdit) && host.reveal(rect)) {
            pendingEdit = null;
            host.edit(id, rect, value, commit, options);
        }
    }

    /**
     * A list of ids, like the enchantments to choose from: a box for each with a remove button, and a
     * link to add another. {@code empty} says what an empty list means.
     */
    int idList(GuiGraphics g, int x, int y, int w, String key, String path, LootOptions.Source options, Component empty) {
        int count = size(path);
        return listRows(g, x, y, w, label(key).getString(), count, empty, () -> {
            pendingEdit = at(path, count);
            append(path, new JsonPrimitive(""));
        }, (index, cx, cw) -> {
            String itemPath = at(path, index);
            // An emptied box is removed from the list, not left as an empty id.
            pickBox(g, cx, y(), cw - 12, itemPath, JsonPaths.string(draft(), itemPath, ""), options, text -> {
                if (text.isBlank()) {
                    remove(itemPath);
                } else {
                    commit(itemPath, Kind.TEXT, text);
                }
            });
            removeX(g, cx + cw - 8, y(), () -> remove(itemPath));
        });
    }

    //? if >=1.21 {
    /*// A set of ids as 1.20.5 writes them: one id or a tag with its "#" in a single box, or a list of
    // ids with a box each. Adding to a single id makes it a list; a tag can't be listed with others.
    int holderSet(GuiGraphics g, int x, int y, int w, String key, String path, LootOptions.Source one, LootOptions.Source each,
                          Component empty) {
        if (JsonPaths.get(draft(), path) instanceof JsonArray) {
            return idList(g, x, y, w, key, path, each, empty);
        }
        String current = JsonPaths.string(draft(), path, "");
        return row(g, x, y, w, key, (cx, cw) -> {
            Component add = text("add");
            boolean listable = !current.isBlank() && !current.startsWith("#");
            int addW = listable ? Gui.fineWidth(font, add.getString()) + 6 : 0;
            int boxW = cw - addW - (current.isBlank() ? 0 : 12);
            pickBox(g, cx, y(), boxW, path, current, one, typed -> {
                if (typed.isBlank()) {
                    remove(path);
                } else {
                    commit(path, Kind.TEXT, typed);
                }
            });
            if (current.isBlank() && empty != null && !path.equals(host.editing())) {
                Gui.fine(g, font, empty.getString(), cx + 4, y() + 3, Gui.labelSoft());
            }
            if (!current.isBlank()) {
                removeX(g, cx + boxW + 4, y(), () -> remove(path));
            }
            if (listable) {
                ui.link(g, add, cx + cw - addW + 6, y() + 3, true, () -> {
                    JsonArray list = new JsonArray();
                    list.add(current);
                    list.add("");
                    pendingEdit = at(path, 1);
                    set(path, list);
                });
            }
        });
    }

    *///?}
    /** Renames a key of an object, keeping its position and value. */
    void renameKey(String path, String from, String to) {
        JsonObject map = JsonPaths.object(draft(), path);
        if (map == null || to.equals(from) && !to.isEmpty()) {
            return;
        }
        if (to.isEmpty()) {
            // An unnamed new key is removed; an existing key keeps its name.
            if (from.isEmpty()) {
                JsonPaths.remove(draft(), JsonPaths.join(path, JsonPaths.key(from)));
                map.remove("");
                host.changed();
            }
            return;
        }
        JsonObject renamed = new JsonObject();
        map.entrySet().forEach(e -> {
            if (e.getKey().equals(from)) {
                renamed.add(to, e.getValue());
            } else if (!e.getKey().equals(to)) {
                renamed.add(e.getKey(), e.getValue());
            }
        });
        set(path, renamed);
    }

    /** Draws the fields of one object in a list. Returns the y below them. */
    interface ObjectFields {
        int draw(int x, int y, int w, String path);
    }

    /**
     * A list of objects, like a stew's effects: a small card for each, its fields drawn by
     * {@code fields}, with an x to take it out, and a link to add another made by {@code fresh}.
     */
    int objectList(GuiGraphics g, int x, int y, int w, String key, String path, java.util.function.Supplier<JsonObject> fresh, ObjectFields fields) {
        int count = size(path);
        y += 2;
        Gui.fineClipped(g, font, label(key).getString(), x + 4, y + 1, w - 60, Gui.labelSoftSmall());
        Component add = text("add");
        ui.link(g, add, x + w - 4 - Gui.fineWidth(font, add.getString()), y + 1, true, () -> append(path, fresh.get()));
        y += Gui.fineLine(font) + 4;
        for (int i = 0; i < count; i++) {
            String itemPath = JsonPaths.join(path, i);
            int top = y;
            int cx = x + INDENT;
            int cw = w - INDENT * 2;
            g.fill(cx, y, cx + cw, y + 12, 0xFFB0B0B0);
            Gui.fine(g, font, String.valueOf(i + 1), cx + 4, y + 2, Gui.labelSoft());
            removeX(g, cx + cw - 9, y, () -> remove(itemPath));
            y = fields.draw(cx, y + 14, cw, itemPath);
            y = end(g, cx, top, y, cw) + 3;
        }
        return y;
    }

    /** A dark red remove button on a card. */
    void removeX(GuiGraphics g, int x, int y, Runnable action) {
        ui.iconButton(g, x - 1, y + 3, Icons.REMOVE, LootEditorScreen.REMOVE_LIT, 0xFF6A1010, text("remove"), null, action);
    }

    /**
     * Text the game shows, like a name or a line of lore. Plain text is kept as it's typed; JSON text
     * components, like {"text": "...", "color": "gold"}, are kept as they are.
     */
    void textComponent(GuiGraphics g, int x, int y, int w, String path) {
        JsonElement value = JsonPaths.get(draft(), path);
        if (!TextStyle.simple(value)) {
            // Too complex for the colour and style buttons, so it's shown as JSON.
            field(g, x, y, w, path, Kind.COMPONENT, value.isJsonPrimitive() ? value.getAsString() : value.toString());
            return;
        }
        int styleW = 38;
        box(g, x, y, w - styleW, path, TextStyle.text(value), typed -> {
            String trimmed = typed.trim();
            JsonElement parsed = null;
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                try {
                    parsed = JsonParser.parseString(trimmed);
                } catch (JsonParseException e) {
                    // Not JSON after all: plain text.
                }
            }
            // The colour and style stay with the words as they're retyped.
            JsonElement now = trimmed.isEmpty() ? null : parsed != null ? parsed : TextStyle.with(value, "text", new JsonPrimitive(typed));
            if (now == null ? value != null : !now.equals(value)) {
                set(path, now);
            }
        });
        // A colour swatch, which opens the list of colours.
        int sx = x + w - styleW + 3;
        String colour = TextStyle.colour(value);
        int[] swatch = {sx, y + 2, 10, 10};
        host.drawn(path + "#color", swatch);
        g.fill(sx, y + 2, sx + 10, y + 12, ui.hovered(sx, y + 2, 10, 10) ? 0xFFFFFFFF : 0xFF000000);
        g.fill(sx + 1, y + 3, sx + 9, y + 11, 0xFF000000 | TextStyle.rgb(colour));
        List<String> colours = new java.util.ArrayList<>(List.of(""));
        colours.addAll(TextStyle.COLOURS);
        if (!colours.contains(colour)) {
            colours.add(colour);
        }
        int listW = Math.min(90, w);
        Component colourName = text("text_colour", colour.isEmpty() ? text("not_set") : Component.literal(StructureNames.pretty(colour)));
        ui.press(sx, y + 2, 10, 10, () -> host.choose(new int[]{x + w - listW, y, listW, FIELD}, colours,
                id -> id.isEmpty() ? text("not_set").getString() : StructureNames.pretty(id), colour,
                picked -> set(path, TextStyle.with(value, "color", picked.isEmpty() ? null : new JsonPrimitive(picked)))), Narration.button(colourName));
        ui.tooltip(sx, y + 2, 10, 10, colourName);
        styleToggle(g, sx + 13, y, path, value, "bold", Icons.BOLD);
        styleToggle(g, sx + 24, y, path, value, "italic", Icons.ITALIC);
    }

    /**
     * Draws a bold or italic toggle with three states: on (green, pressed), off (red, struck through)
     * and unset (faint; the game decides, and it italicises names and lore by default). Each click
     * moves to the next.
     */
    void styleToggle(GuiGraphics g, int x, int y, String path, JsonElement value, String key, ResourceLocation icon) {
        Boolean now = TextStyle.flag(value, key);
        host.drawn(path + "#" + key, new int[]{x, y + 1, 9, 12});
        boolean over = ui.hovered(x, y + 1, 9, 12);
        if (Boolean.TRUE.equals(now)) {
            g.fill(x, y + 2, x + 10, y + 13, 0xFF000000);
            g.fill(x + 1, y + 3, x + 10, y + 13, 0xFF2E5B1D);
        }
        int ink = over ? 0xFFFFFF55 : now == null ? 0xFF707070 : now ? 0xFFFFFFFF : 0xFF6A1010;
        // When on, the icon gets a button's shadow; otherwise the panel's soft shadow.
        Gui.icon(g, icon, x + 1, y + 3, Icons.SMALL, Icons.SMALL, ink, Boolean.TRUE.equals(now));
        if (Boolean.FALSE.equals(now)) {
            for (int i = 0; i < 9; i++) {
                g.fill(x + 1 + i, y + 11 - i, x + 2 + i, y + 12 - i, 0xFF6A1010);
            }
        }
        Component state = text("text_" + key + (now == null ? "_unset" : now ? "_yes" : "_no"));
        ui.press(x, y + 1, 9, 12, () -> set(path, TextStyle.with(value, key, now == null ? new JsonPrimitive(true) : now ? new JsonPrimitive(false) : null)),
                Narration.button(state));
        ui.tooltip(x, y + 1, 9, 12, state);
    }

    void set(String path, JsonElement value) {
        JsonPaths.set(draft(), path, value);
        host.changed();
    }

    void remove(String path) {
        JsonPaths.remove(draft(), path);
        host.changed();
    }

    void append(String path, JsonElement value) {
        JsonPaths.append(draft(), path, value);
        host.changed();
    }

    /** Writes typed text to the path as the field's kind. A bad number is refused; RAW text that isn't JSON is stored as a string. */
    void commit(String path, Kind kind, String text) {
        String trimmed = text.trim();
        JsonElement before = JsonPaths.get(draft(), path);
        JsonElement value;
        switch (kind) {
            case INT, NUMBER -> {
                if (trimmed.isEmpty()) {
                    value = null;
                } else {
                    try {
                        double number = Double.parseDouble(trimmed);
                        value = kind == Kind.INT ? new JsonPrimitive(Math.round(number)) : JsonPaths.number(number);
                    } catch (NumberFormatException e) {
                        host.refused(text("not_a_number", trimmed));
                        return;
                    }
                }
            }
            case RAW -> {
                if (trimmed.isEmpty()) {
                    value = null;
                } else {
                    JsonElement parsed;
                    try {
                        parsed = JsonParser.parseString(trimmed);
                    } catch (JsonParseException e) {
                        parsed = new JsonPrimitive(trimmed);
                    }
                    value = parsed;
                }
            }
            case OPTIONAL_TEXT -> value = trimmed.isEmpty() ? null : new JsonPrimitive(trimmed);
            case COMPONENT -> {
                // JSON as it is; anything else is plain text.
                JsonElement parsed = null;
                if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                    try {
                        parsed = JsonParser.parseString(trimmed);
                    } catch (JsonParseException e) {
                        // Not JSON after all: plain text.
                    }
                }
                value = trimmed.isEmpty() ? null : parsed != null ? parsed : new JsonPrimitive(text);
            }
            default -> value = new JsonPrimitive(trimmed);
        }
        if (value == null ? before == null : value.equals(before)) {
            return;
        }
        set(path, value);
    }

    static Component text(String key, Object... args) {
        return Component.translatable("screen.justenoughstructures.editor." + key, args);
    }
}
