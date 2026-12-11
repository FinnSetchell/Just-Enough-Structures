package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.loot.LootFormat;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.JsonMerge;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.LootTableCheck;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Edits a loot table in game, as a form like misode's generator. The left column lists the table,
 * its pools and their entries; the middle shows the form for the selected one, with its functions
 * and conditions, and a sample roll; the right column shows each item's chance. The form edits the
 * table's JSON, which can also be edited directly. Saving writes an override that applies from the
 * next /reload; the server refuses a table the game can't load.
 */
public final class LootEditorScreen extends BackdropScreen implements Nav.Page, LootForm.Host {
    private static final int PAD = 6;
    private static final int TOP = NavBar.TOP;
    private static final int TREE_ROW = 18;
    /** Hover colours behind small icon buttons. REMOVE_LIT is red, for buttons that remove something. */
    static final int REMOVE_LIT = 0xFFB04040;
    static final int BUTTON_LIT = 0xFF6D6D6D;
    /** Width the selected row's buttons and grip take at its right. */
    private static final int ROW_ACTIONS = 38;
    /** Maximum combined width of the tree, form and chances columns. */
    private static final int MOST_CONTENT = 1100;
    /** Minimum form height with the sample roll under it. With less room the roll is hidden. */
    private static final int LEAST_FORM = 170;
    private static final int SLOT = 18;
    private static int good() {
        return Gui.ink(0xFF2E7D1F, Gui.GOOD_ON_DARK);
    }

    private static int bad() {
        return Gui.ink(0xFFB02020, Gui.BAD_ON_DARK);
    }

    private static int warn() {
        return Gui.ink(0xFF9A6200, Gui.WARN_ON_DARK);
    }
    private static final long PREVIEW_DELAY = 400;
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** Starting JSON for a new table: a chest table with one empty pool. */
    private static final String BLANK = "{\"type\": \"minecraft:chest\", \"pools\": [{\"rolls\": 1, \"entries\": []}]}";

    private final Screen parent;
    private final NavBar navBar = new NavBar(this);
    private final ToolsUi ui;
    private final LootForm form;
    private ResourceLocation tableId;
    /** The id the editor opened with. tableName is this id's display name. */
    private final ResourceLocation openedAs;
    private final String tableName;
    /** Receives the id a table was saved under, so the table picker can select it. Null if not needed. */
    private final Consumer<ResourceLocation> onSaved;
    /** The table a new one starts as a copy of, or null for one that starts empty. */
    private final ResourceLocation copyOf;
    /** Whether the table started as that copy. False if it was already saved, or the other table couldn't be read. */
    private boolean copied;
    // The id box for a new table, editable until it's saved, and the result of checking the id.
    private EditBox idBox;
    private Component idProblem;
    private int idCheck;
    private boolean idChecking;

    private LootOverrides.View view;
    private Component loadProblem;
    private JsonObject draft;
    private boolean raw;
    private String rawText;
    private boolean dirty;
    /** Undo and redo history, for Ctrl+Z and Ctrl+Y. */
    private final EditHistory history = new EditHistory();
    private Button undoButton;
    private Button redoButton;
    /** Whether to merge the mod's changes as soon as the table loads. Set by Pack tools' Merge. */
    private boolean mergeWhenLoaded;
    private Component message;
    private int messageColour;

    /** Selection in the tree. selectedPool is -1 for the table; selectedEntry is -1 for the pool itself. */
    private int selectedPool = -1;
    private int selectedEntry = -1;
    /** For a nested entry, its path from the pool's top-level entry, like "children.1". Empty for a top-level entry. */
    private String selectedChild = "";

    /**
     * A tree row that can be dragged: the pool or entry it shows, its JSON path, the list holding it
     * and its index there, and where the row is drawn.
     */
    private record TreeRow(int pool, int entry, String child, String path, String list, int index, int y, int indent) {
    }

    /** The rows drawn this frame, top to bottom, and where the last of them ends. */
    private final List<TreeRow> treeRows = new ArrayList<>();
    private int treeEnd;
    /** Area of the selected row's buttons, so a press on one doesn't start a drag. Null when there are none. */
    private int[] rowButtons;
    /** The row pressed on, which becomes a drag once the mouse moves a few pixels, and the mouse positions. */
    private TreeRow pressedRow;
    private double pressedY;
    private double dragY;
    private boolean draggingRow;
    private final Scroller treeScroll = new Scroller();
    private final Scroller formScroll = new Scroller();
    private final Scroller oddsScroll = new Scroller();
    /** The scroll bar being dragged: in a list over the form, the item grid or the JSON view. */
    private HeldBar heldBar;

    private LootOdds preview;
    private Component previewProblem;
    private boolean previewing;
    private long previewDue;
    private int previewRequest;
    private List<ItemStack> roll;
    private long rollSeed = ThreadLocalRandom.current().nextLong();
    private int rollRequest;
    private LootOdds.Row hoveredRow;
    private float hoveredChance;
    private ItemStack hoveredStack = ItemStack.EMPTY;

    private MultiLineEditBox rawBox;
    /** Scroll bar and wheel handling for the JSON view. It also draws the box. */
    private BoxBar rawBar;
    /** The single text box for typing in the form, moved to the clicked field. */
    private EditBox inline;
    private String editingId;
    private Consumer<String> editingCommit;
    /** Where each field was drawn this frame, so the text box can follow its field as the form scrolls. */
    private final Map<String, int[]> fieldRects = new HashMap<>();
    private Choice choice;
    /** Suggested values listed under the field being typed in, for fields that have them. */
    private Suggestions suggestions;
    private Picker picker;
    private EditBox pickerSearch;

    private int contentTop, contentBottom, treeX, treeW, formX, formW, oddsX, oddsW, rollTop;
    /** Extra inset of the columns, header and buttons from the panel's sides on a very wide screen. */
    private int inset;
    /** Scale of the sample roll's slots: 2 when there's plenty of room, otherwise 1. */
    private int rollScale = 1;

    public LootEditorScreen(Screen parent, ResourceLocation tableId, String tableName) {
        this(parent, tableId, tableName, null);
    }

    public LootEditorScreen(Screen parent, ResourceLocation tableId, String tableName, Consumer<ResourceLocation> onSaved) {
        this(parent, tableId, tableName, onSaved, null);
    }

    /** If {@code copyOf} is set and the table doesn't exist yet, it starts as a copy of that table, which isn't changed. */
    public LootEditorScreen(Screen parent, ResourceLocation tableId, String tableName, Consumer<ResourceLocation> onSaved, ResourceLocation copyOf) {
        super(Component.translatable("screen.justenoughstructures.editor.title", tableName));
        this.parent = parent;
        this.tableId = tableId;
        this.openedAs = tableId;
        this.tableName = tableName;
        this.onSaved = onSaved;
        this.copyOf = copyOf;
        this.ui = new ToolsUi(net.minecraft.client.Minecraft.getInstance().font);
        this.form = new LootForm(net.minecraft.client.Minecraft.getInstance().font, ui, this);
        load();
    }

    /** Returns true for a table no mod or datapack has and that hasn't been saved yet. */
    private boolean isNew() {
        return view != null && view.original() == null && view.current() == null;
    }

    private void load() {
        // A copy also loads its source table, the first time only. After that the draft holds the copy.
        boolean copying = copyOf != null && draft == null && rawText == null;
        CompletableFuture<Codecs.TableReply> other = copying ? ClientRequests.table(copyOf) : CompletableFuture.completedFuture(null);
        ClientRequests.table(tableId).thenAcceptBoth(other, (reply, source) -> {
            if (reply.problem() != null) {
                loadProblem = reply.problem();
                return;
            }
            view = reply.view();
            if (draft == null && rawText == null) {
                LootOverrides.View from = source != null && isNew() ? source.view() : null;
                if (from != null && from.current() != null) {
                    // An edit the game can't load is copied unchanged and opens in the JSON view.
                    boolean broken = from.status() == LootOverrides.Status.BROKEN;
                    startFrom(broken ? from.current() : TableCopy.start(from.current()), broken);
                    copied = true;
                } else {
                    startFrom(view.current() != null ? view.current() : BLANK, view.status() == LootOverrides.Status.BROKEN);
                    if (source != null && isNew()) {
                        note(Component.translatable("screen.justenoughstructures.editor.copy_missing", copyOf.toString()), warn());
                    }
                }
                dirty = false;
                // Select the first pool, where most tables keep their entries.
                if (draft != null && JsonPaths.object(draft, "pools.0") != null) {
                    selectedPool = 0;
                }
                // Undo history starts at the table as opened.
                history.start(raw || draft == null ? null : draft.toString());
            }
            if (mergeWhenLoaded) {
                mergeWhenLoaded = false;
                merge();
            }
            if (minecraft != null && minecraft.screen == this) {
                rebuildWidgets();
            }
        });
    }

    /** Loads JSON into the editor: as the form if it parses as a table and {@code asJson} is false, otherwise in the JSON view. */
    private void startFrom(String json, boolean asJson) {
        JsonObject parsed = parseObject(json);
        if (parsed == null || asJson) {
            raw = true;
            rawText = json == null ? "" : json;
            draft = parsed;
        } else {
            draft = parsed;
            rawText = null;
            raw = false;
        }
        selectedPool = -1;
        selectedEntry = -1;
        selectedChild = "";
        dirty = true;
        // Reverting to the mod's table is a change like any other, so it can be undone.
        remember();
        schedulePreview();
    }

    private static JsonObject parseObject(String json) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(json);
            return parsed.isJsonObject() ? LootFormat.forEditing(parsed.getAsJsonObject()) : null;
        } catch (JsonParseException e) {
            return null;
        }
    }

    /** Returns the current edit as JSON text. */
    private String json() {
        if (raw) {
            return LootFormat.forGame(rawBox != null ? rawBox.getValue() : rawText == null ? "" : rawText);
        }
        return draft == null ? "" : PRETTY.toJson(LootFormat.forGame(draft));
    }

    @Override
    public JsonObject draft() {
        return draft;
    }

    @Override
    public void changed() {
        // Record first, while the selection is still where the change was made.
        remember();
        dirty = true;
        if (message != null && messageColour == bad()) {
            message = null;
        }
        // The selection may be gone, like a removed pool.
        if (selectedPool >= 0 && JsonPaths.object(draft, JsonPaths.join("pools", selectedPool)) == null) {
            selectedPool = -1;
            selectedEntry = -1;
            selectedChild = "";
        } else if (selectedEntry >= 0 && JsonPaths.object(draft, "pools." + selectedPool + ".entries." + selectedEntry) == null) {
            selectedEntry = -1;
            selectedChild = "";
        }
        // If a nested entry is gone, select its nearest parent that still exists.
        while (!selectedChild.isEmpty() && JsonPaths.object(draft, EntryTree.path(selectedPool, selectedEntry, selectedChild)) == null) {
            selectedChild = EntryTree.parent(selectedChild);
        }
        schedulePreview();
    }

    private void schedulePreview() {
        previewDue = Util.getMillis() + PREVIEW_DELAY;
    }

    /**
     * Records the current table in the undo history. Nothing is recorded in the JSON view; switching
     * back to the form records the result as one change.
     */
    private void remember() {
        if (!raw && draft != null) {
            history.changed(draft.toString(), selectedPool, selectedEntry, selectedChild);
        }
    }

    private void undo() {
        if (canStep()) {
            // Unfinished typing counts as a change, and is the first one undone.
            commitEditing();
            show(history.undo());
        }
    }

    private void redo() {
        if (canStep()) {
            commitEditing();
            show(history.redo());
        }
    }

    /** Whether undo and redo work now: not in the JSON view, not while the item picker is open, and only once the table has loaded. */
    private boolean canStep() {
        return !raw && picker == null && view != null && draft != null;
    }

    /** Shows a table from the history and restores the selection from when it changed. */
    private void show(EditHistory.Step step) {
        if (step == null) {
            return;
        }
        draft = JsonParser.parseString(step.table()).getAsJsonObject();
        choice = null;
        boolean pool = step.pool() >= 0 && JsonPaths.object(draft, JsonPaths.join("pools", step.pool())) != null;
        selectedPool = pool ? step.pool() : -1;
        selectedEntry = pool && step.entry() >= 0 && JsonPaths.object(draft, "pools." + step.pool() + ".entries." + step.entry()) != null ? step.entry() : -1;
        selectedChild = selectedEntry >= 0 && JsonPaths.object(draft, EntryTree.path(selectedPool, selectedEntry, step.child())) != null ? step.child() : "";
        dirty = true;
        schedulePreview();
    }

    @Override
    public void select(int pool, int entry) {
        select(pool, entry, "");
    }

    @Override
    public void select(int pool, int entry, String child) {
        commitEditing();
        selectedPool = pool;
        selectedEntry = entry;
        selectedChild = entry < 0 ? "" : child;
        formScroll.reset();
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
    private void pickSuggestion(LootOptions.Option option) {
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

    private static void place(EditBox box, int[] rect) {
        box.setX(rect[0] + 4);
        box.setY(rect[1] + 3);
        box.setWidth(Math.max(10, rect[2] - 8));
    }

    /** Writes the typed text into the table and hides the text box. */
    private void commitEditing() {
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

    private void stopEditing() {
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

    @Override
    public void pickItem(String path) {
        commitEditing();
        picker = new Picker(path);
        if (pickerSearch != null) {
            pickerSearch.setValue("");
            pickerSearch.visible = true;
            setFocused(pickerSearch);
            pickerSearch.setFocused(true);
        }
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        commitEditing();
        // Close an open list of choices, as its box moves when the screen resizes.
        choice = null;
        // Tags and the server's lists may have changed since the editor was last open.
        LootOptions.forget();
        int left = PAD + 6;
        int right = width - PAD - 6;
        // On a very wide screen the columns stay together in the middle, so the form doesn't
        // stretch out with its links far from their fields.
        inset = Math.max(0, (right - left - MOST_CONTENT) / 2);
        left += inset;
        right -= inset;
        int content = right - left;
        contentTop = TOP + 46;
        contentBottom = height - PAD - 30;
        treeW = Math.max(110, Math.min(Math.max(200, content / 5), content * 27 / 100));
        oddsW = content >= 420 ? Math.max(120, Math.min(Math.max(200, content / 5), content * 25 / 100)) : 0;
        treeX = left;
        oddsX = right - oddsW;
        formX = treeX + treeW + 6;
        formW = (oddsW > 0 ? oddsX - 6 : right) - formX;
        // The sample roll goes under the form when both fit, at double size when it fits across
        // and the form still has plenty of room.
        int contentH = contentBottom - contentTop;
        rollScale = formW >= 2 * 9 * SLOT + 12 && contentH - (6 * SLOT + 44) >= 240 ? 2 : 1;
        rollTop = contentH - rollHeight() - 6 >= LEAST_FORM ? contentBottom - rollHeight() - 2 : contentBottom;

        addToolbar(left, right);
        inline = addRenderableWidget(new EditBox(font, 0, 0, 40, 9, Component.translatable("screen.justenoughstructures.editor.field")));
        inline.setBordered(false);
        inline.setMaxLength(32767);
        inline.visible = false;
        pickerSearch = addRenderableWidget(new EditBox(font, 0, 0, 100, 14, Component.translatable("screen.justenoughstructures.editor.search_items")));
        pickerSearch.setHint(Component.translatable("screen.justenoughstructures.editor.search_items").withStyle(ChatFormatting.DARK_GRAY));
        pickerSearch.setResponder(text -> {
            if (picker != null) {
                picker.query(text);
            }
        });
        pickerSearch.visible = picker != null;
        if (view == null) {
            return;
        }
        idBox = null;
        if (isNew()) {
            int labelWidth = font.width(Component.translatable("screen.justenoughstructures.editor.id")) + 4;
            int boxX = PAD + 8 + inset + labelWidth;
            idBox = addRenderableWidget(new EditBox(font, boxX, TOP + 17, Math.max(60, Math.min(240, width / 3)), 12,
                    Component.translatable("screen.justenoughstructures.editor.id")));
            idBox.setMaxLength(256);
            idBox.setValue(tableId.toString());
            idBox.setResponder(this::idChanged);
        }
        // A rebuild, like a window resize, keeps the JSON view's scroll position; a new view starts at the top.
        double rawOffset = rawBox != null ? JsonEditBox.offset(rawBox) : 0;
        rawBox = null;
        rawBar = null;
        if (raw) {
            // 8 px narrower to leave room for the scroll bar. BoxBar draws the box, so it's added with addWidget, not addRenderableWidget.
            rawBox = addWidget(JsonEditBox.create(font, treeX, contentTop, formX + formW - treeX - 8, contentBottom - contentTop,
                    Component.empty(), Component.translatable("screen.justenoughstructures.editor.json")));
            rawBar = new BoxBar(rawBox);
            rawBox.setCharacterLimit(Integer.MAX_VALUE);
            fillJson(rawText == null ? "" : rawText, rawOffset);
            rawBox.setValueListener(text -> {
                if (!text.equals(rawText)) {
                    rawText = text;
                    dirty = true;
                    schedulePreview();
                }
            });
        }
    }

    private void addToolbar(int left, int right) {
        int y = height - PAD - 26;
        Button mode = addRenderableWidget(Button.builder(Component.translatable(raw ? "screen.justenoughstructures.editor.form"
                : "screen.justenoughstructures.editor.json"), b -> toggleMode()).bounds(left, y, buttonWidth(raw ? "form" : "json"), 20).build());
        mode.active = view != null;

        int x = right;
        x -= buttonWidth("back");
        addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.editor.back"), b -> onClose())
                .bounds(x, y, buttonWidth("back"), 20).build());
        if (ClientRequests.canUsePackTools()) {
            x -= buttonWidth("save_reload") + 4;
            Button saveReload = addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.editor.save_reload"),
                    b -> save(true)).bounds(x, y, buttonWidth("save_reload"), 20).build());
            saveReload.active = view != null;
        }
        x -= buttonWidth("save") + 4;
        Button save = addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.editor.save"), b -> save(false))
                .bounds(x, y, buttonWidth("save"), 20)
                .tooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.editor.save_hint"))).build());
        save.active = view != null;
        if (view != null && view.original() != null) {
            x -= buttonWidth("revert") + 4;
            addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.editor.revert"), b -> {
                commitEditing();
                startFrom(view.original(), false);
                note(Component.translatable("screen.justenoughstructures.editor.reverted"), warn());
                rebuildWidgets();
            }).bounds(x, y, buttonWidth("revert"), 20)
                    .tooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.editor.revert_hint"))).build());
        }
        if (view != null && view.status() != LootOverrides.Status.NONE) {
            x -= buttonWidth("remove") + 4;
            addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.editor.remove"), b -> tableAction(JesNetwork.ACTION_REMOVE))
                    .bounds(x, y, buttonWidth("remove"), 20)
                    .tooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.editor.remove_hint"))).build());
        }
        // Undo and Redo go beside the JSON button when there's room before the right-hand buttons. Their keys work either way.
        int undoX = left + buttonWidth(raw ? "form" : "json") + 4;
        undoButton = null;
        redoButton = null;
        if (!raw && x - undoX >= 44) {
            undoButton = addRenderableWidget(new IconButton(undoX, y, Icons.UNDO, toolbarTip("undo"), b -> undo()));
            redoButton = addRenderableWidget(new IconButton(undoX + 24, y, Icons.REDO, toolbarTip("redo"), b -> redo()));
        }
        // In the JSON view that space holds Copy and Paste, to move a table to or from another tool.
        if (raw && x - undoX >= 44) {
            addRenderableWidget(new IconButton(undoX, y, Icons.COPY, toolbarTip("copy_json"), b -> copyJson()));
            addRenderableWidget(new IconButton(undoX + 24, y, Icons.PASTE, toolbarTip("paste_json"), b -> pasteJson()));
        }
    }

    /** Tooltip for an icon button in the toolbar: its name, then its hint. */
    private static Component toolbarTip(String key) {
        return Component.translatable("screen.justenoughstructures.editor." + key).append("\n")
                .append(Component.translatable("screen.justenoughstructures.editor." + key + "_hint"));
    }

    /**
     * Test hooks that replace the system clipboard for Copy and Paste. Null uses the real clipboard.
     * The scripted scenarios set them because their hidden window can't reach the real one.
     */
    public static Consumer<String> copyTo;
    public static java.util.function.Supplier<String> pasteFrom;

    /** Copies the table's JSON to the clipboard. */
    private void copyJson() {
        if (copyTo != null) {
            copyTo.accept(json());
        } else {
            minecraft.keyboardHandler.setClipboard(json());
        }
        note(Component.translatable("screen.justenoughstructures.editor.copied_json"), good());
    }

    /** Replaces the JSON view's text with the clipboard's. It's checked like anything typed in the box. */
    private void pasteJson() {
        String text = pasteFrom != null ? pasteFrom.get() : minecraft.keyboardHandler.getClipboard();
        if (rawBox == null || text == null || text.isBlank()) {
            note(Component.translatable("screen.justenoughstructures.editor.nothing_to_paste"), warn());
            return;
        }
        fillJson(text, 0);
        note(Component.translatable("screen.justenoughstructures.editor.pasted_json"), good());
    }

    /**
     * Puts text in the JSON view, scrolled {@code offset} pixels down. setValue moves the cursor to
     * the end and scrolls there, so the offset is set afterwards.
     */
    private void fillJson(String text, double offset) {
        rawBox.setValue(text);
        JsonEditBox.scrollTo(rawBox, offset);
    }

    private int buttonWidth(String key) {
        return font.width(Component.translatable("screen.justenoughstructures.editor." + key)) + 12;
    }

    // ------------------------------------------------------------------ actions

    private void toggleMode() {
        commitEditing();
        if (raw) {
            JsonObject parsed = parseObject(json());
            if (parsed == null) {
                note(Component.translatable("screen.justenoughstructures.editor.fix_json"), bad());
                return;
            }
            draft = parsed;
            raw = false;
            rawText = null;
            if (selectedPool >= 0 && JsonPaths.object(draft, JsonPaths.join("pools", selectedPool)) == null) {
                selectedPool = -1;
                selectedEntry = -1;
            }
            if (selectedEntry < 0 || JsonPaths.object(draft, EntryTree.path(selectedPool, selectedEntry, selectedChild)) == null) {
                selectedChild = "";
            }
            // Everything typed as JSON is one change.
            remember();
        } else {
            rawText = json();
            raw = true;
        }
        rebuildWidgets();
    }

    private void merge() {
        commitEditing();
        JsonElement base = parseObject(view.base());
        JsonElement theirs = parseObject(view.original());
        JsonElement mine = parseObject(json());
        if (base == null || theirs == null || mine == null) {
            note(Component.translatable("screen.justenoughstructures.editor.no_base"), warn());
            return;
        }
        JsonMerge.Result result = JsonMerge.merge(base, mine, theirs);
        draft = result.merged().getAsJsonObject();
        raw = false;
        rawText = null;
        changed();
        Component merged = switch (result.conflicts()) {
            case 0 -> Component.translatable("screen.justenoughstructures.editor.merged");
            case 1 -> Component.translatable("screen.justenoughstructures.editor.merged_conflict");
            default -> Component.translatable("screen.justenoughstructures.editor.merged_conflicts", result.conflicts());
        };
        note(merged, result.conflicts() == 0 ? good() : warn());
        rebuildWidgets();
    }

    /**
     * A problem to fix before saving that the server wouldn't report clearly: an unknown item, whose entry it selects, or a
     * new table's id that's bad or still being checked. Null if none.
     */
    private Component unsaveable() {
        if (!raw && draft != null) {
            JsonArray pools = JsonPaths.array(draft, "pools");
            for (int p = 0; pools != null && p < pools.size(); p++) {
                // Nested entries too; they can name an unknown item as well.
                for (EntryTree.Node node : EntryTree.of(JsonPaths.array(draft, "pools." + p + ".entries"))) {
                    String path = EntryTree.path(p, node.entry(), node.child());
                    if (LootTypes.shortId(JsonPaths.string(draft, path + ".type", "")).equals("item")
                            && !LootForm.itemExists(JsonPaths.string(draft, path + ".name", ""))) {
                        selectedPool = p;
                        selectedEntry = node.entry();
                        selectedChild = node.child();
                        return Component.translatable("screen.justenoughstructures.editor.fix_item", JsonPaths.string(draft, path + ".name", ""));
                    }
                }
            }
        }
        if (isNew()) {
            if (idProblem != null) {
                return idProblem;
            }
            if (idChecking) {
                return Component.translatable("screen.justenoughstructures.editor.id_checking");
            }
        }
        return null;
    }

    /** Called when a new table's id is typed. The id is used if it parses and no table has it already. */
    private void idChanged(String text) {
        int check = ++idCheck;
        ResourceLocation id = text.contains(":") ? ResourceLocation.tryParse(text.trim()) : null;
        if (id == null) {
            idProblem = Component.translatable("screen.justenoughstructures.editor.bad_id");
            idChecking = false;
            return;
        }
        idProblem = null;
        idChecking = true;
        ClientRequests.table(id).thenAccept(reply -> {
            if (check != idCheck) {
                return;
            }
            idChecking = false;
            LootOverrides.View other = reply.view();
            if (other != null && (other.original() != null || other.current() != null)) {
                idProblem = Component.translatable("screen.justenoughstructures.editor.id_taken", id.toString());
            } else {
                tableId = id;
            }
        });
    }

    private void save(boolean thenReload) {
        commitEditing();
        Component problem = unsaveable();
        if (problem != null) {
            note(problem, bad());
            return;
        }
        String json = json();
        ResourceLocation savedAs = tableId;
        ClientRequests.saveTable(savedAs, json).thenAccept(reply -> {
            boolean saved = reply.message() != null && reply.message().getContents() instanceof TranslatableContents t
                    && t.getKey().endsWith("override.saved");
            note(reply.message(), saved ? good() : bad());
            if (saved) {
                dirty = false;
                if (onSaved != null) {
                    onSaved.accept(savedAs);
                }
                if (thenReload) {
                    ClientRequests.reloadServer();
                    note(Component.translatable("screen.justenoughstructures.editor.saved_reloaded"), good());
                }
                refresh();
            }
        });
    }

    private void tableAction(int action) {
        ClientRequests.tableAction(tableId, action).thenAccept(reply -> {
            note(reply.message(), good());
            if (action == JesNetwork.ACTION_REMOVE) {
                draft = null;
                rawText = null;
                raw = false;
            }
            refresh();
        });
    }

    /** Fetches the table's current state again after a save or an action. */
    private void refresh() {
        boolean keepDraft = draft != null || rawText != null;
        ClientRequests.table(tableId).thenAccept(reply -> {
            if (reply.problem() != null) {
                loadProblem = reply.problem();
                return;
            }
            view = reply.view();
            if (!keepDraft) {
                startFrom(view.current(), false);
                dirty = false;
            }
            if (minecraft.screen == this) {
                rebuildWidgets();
            }
        });
    }

    @Override
    public void refused(Component why) {
        note(why, bad());
    }

    /** Opens the editor on a table this one references. Going back returns to this editor unchanged. */
    @Override
    public void openTable(String id) {
        ResourceLocation table = ResourceLocation.tryParse(id);
        if (table != null) {
            commitEditing();
            Nav.remember();
            minecraft.setScreen(new LootEditorScreen(this, table, StructureNames.lootTable(table.toString())));
        }
    }

    private void note(Component text, int colour) {
        message = text;
        messageColour = colour;
    }

    private void reroll() {
        rollSeed = ThreadLocalRandom.current().nextLong();
        requestRoll();
    }

    private void requestRoll() {
        int request = ++rollRequest;
        ClientRequests.draftRoll(tableId, json(), rollSeed, 27).thenAccept(items -> {
            if (request == rollRequest) {
                roll = items;
            }
        });
    }

    @Override
    public void tick() {
        super.tick();
        if (undoButton != null && redoButton != null) {
            undoButton.active = canStep() && history.canUndo();
            redoButton.active = canStep() && history.canRedo();
        }
        if (rawBox != null) {
            //? if <1.21 {
            rawBox.tick();
            //?}
        }
        if (idBox != null) {
            //? if <1.21 {
            idBox.tick();
            //?}
        }
        if (inline != null) {
            //? if <1.21 {
            inline.tick();
            //?}
        }
        if (pickerSearch != null) {
            //? if <1.21 {
            pickerSearch.tick();
            //?}
        }
        if (previewDue > 0 && Util.getMillis() >= previewDue && view != null) {
            previewDue = 0;
            previewing = true;
            int request = ++previewRequest;
            ClientRequests.draftOdds(tableId, json()).thenAccept(reply -> {
                if (request != previewRequest) {
                    return;
                }
                previewing = false;
                preview = reply.odds();
                previewProblem = reply.message();
            });
            requestRoll();
        }
    }

    // ------------------------------------------------------------------ keys and the mouse

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == InputConstants.KEY_ESCAPE) {
            if (picker != null) {
                closePicker();
                return true;
            }
            if (choice != null) {
                choice = null;
                return true;
            }
            if (editingId != null) {
                stopEditing();
                return true;
            }
        }
        if (editingId != null && suggestions != null) {
            if (key == InputConstants.KEY_DOWN || key == InputConstants.KEY_UP) {
                suggestions.move(key == InputConstants.KEY_DOWN ? 1 : -1);
                return true;
            }
            LootOptions.Option highlighted = suggestions.highlighted();
            if (highlighted != null && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_TAB)) {
                pickSuggestion(highlighted);
                return true;
            }
        }
        if (editingId != null && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_TAB)) {
            commitEditing();
            return true;
        }
        if (hasControlDown() && canStep()) {
            if (key == InputConstants.KEY_Y || key == InputConstants.KEY_Z && hasShiftDown()) {
                redo();
                return true;
            }
            if (key == InputConstants.KEY_Z) {
                undo();
                return true;
            }
        }
        if (key == InputConstants.KEY_S && hasControlDown() && view != null) {
            save(false);
            return true;
        }
        // Delete removes the selected pool or entry, like the cross on its row, when nothing is being typed.
        if (key == InputConstants.KEY_DELETE && canStep() && editingId == null && choice == null && selectedPool >= 0
                && !(getFocused() instanceof EditBox box && box.isFocused())) {
            removePicked();
            return true;
        }
        // Alt+Up/Down moves the selected row one place, like dragging it.
        if (hasAltDown() && (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN)
                && canStep() && editingId == null && selectedPool >= 0) {
            moved(JsonPaths.move(draft, pickedPath(), key == InputConstants.KEY_UP ? -1 : 1));
            return true;
        }
        if (picker == null && navBar.keyPressed(key, modifiers)) {
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    // What takes a click at a point takes the narration there too, in the same order. The screen's
    // widgets narrate themselves.
    @Override
    NarrationSupplier narrationAt(double mouseX, double mouseY) {
        NarrationSupplier bar = navBar.narrationAt(mouseX, mouseY);
        if (bar != null) {
            return bar;
        }
        if (picker != null) {
            return pickerSearch != null && pickerSearch.isMouseOver(mouseX, mouseY) ? null : picker.narrationAt(mouseX, mouseY);
        }
        if (choice != null) {
            return choice.narrationAt(mouseX, mouseY);
        }
        if (editingId != null && suggestions != null && suggestions.contains(mouseX, mouseY)) {
            LootOptions.Option option = suggestions.at(mouseX, mouseY);
            return option == null ? null : Narration.row(Component.literal(option.name()));
        }
        return getChildAt(mouseX, mouseY).isPresent() ? null : ui.narrationAt(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (navBar.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (picker != null) {
            if (pickerSearch != null && pickerSearch.isMouseOver(mouseX, mouseY)) {
                return super.mouseClicked(mouseX, mouseY, button);
            }
            heldBar = picker.grabBar(mouseX, mouseY);
            if (heldBar == null) {
                picker.click(mouseX, mouseY);
            }
            return true;
        }
        if (choice != null) {
            heldBar = choice.grabBar(mouseX, mouseY);
            if (heldBar == null) {
                choice.click(mouseX, mouseY);
                choice = null;
            }
            return true;
        }
        if (editingId != null && suggestions != null && suggestions.contains(mouseX, mouseY)) {
            heldBar = suggestions.grabBar(mouseX, mouseY);
            if (heldBar != null) {
                return true;
            }
            LootOptions.Option clicked = suggestions.at(mouseX, mouseY);
            if (clicked != null) {
                pickSuggestion(clicked);
            }
            return true;
        }
        if (editingId != null && !(inline != null && inline.isMouseOver(mouseX, mouseY))) {
            commitEditing();
        }
        if (rawBar != null && button == InputConstants.MOUSE_BUTTON_LEFT) {
            heldBar = rawBar.grab(mouseX, mouseY);
            if (heldBar != null) {
                return true;
            }
        }
        // A press on a tree row selects it, and may start a drag to move it.
        TreeRow under = button == InputConstants.MOUSE_BUTTON_LEFT ? rowUnder(mouseX, mouseY) : null;
        if (button == InputConstants.MOUSE_BUTTON_LEFT && ui.click(mouseX, mouseY)) {
            pressedRow = under;
            pressedY = mouseY;
            dragY = mouseY;
            draggingRow = false;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (heldBar != null) {
            heldBar.dragTo(mouseY);
            return true;
        }
        if (pressedRow != null) {
            dragY = mouseY;
            // Only after a few pixels, so a click that slips isn't a drag.
            if (Math.abs(mouseY - pressedY) > 4) {
                draggingRow = true;
            }
            if (draggingRow) {
                return true;
            }
        }
        return ui.drag(mouseY) || super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (heldBar != null) {
            heldBar.letGo();
            heldBar = null;
            return true;
        }
        if (pressedRow != null) {
            int to = dropIndex();
            int pool = dropPool();
            TreeRow row = pressedRow;
            pressedRow = null;
            if (draggingRow) {
                draggingRow = false;
                if (pool != row.pool()) {
                    // Into another pool, and select it there.
                    int at = JsonPaths.moveInto(draft, row.path(), JsonPaths.join("pools", pool) + ".entries", to);
                    if (at >= 0) {
                        select(pool, at);
                        changed();
                    }
                } else if (to != row.index()) {
                    // The press selected this row, so moved() updates the selection to its new place.
                    moved(JsonPaths.moveTo(draft, row.path(), to));
                }
                return true;
            }
        }
        ui.release();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (picker != null) {
            picker.scroll(delta);
            return true;
        }
        if (choice != null) {
            choice.scroll(delta);
            return true;
        }
        if (editingId != null && suggestions != null && suggestions.contains(mouseX, mouseY)) {
            suggestions.scroll(delta);
            return true;
        }
        // Check the JSON view first. The tree and form scrollers under it still hold their last-drawn areas.
        if (rawBar != null && rawBar.wheel(mouseX, mouseY, delta)) {
            return true;
        }
        if (treeScroll.scroll(mouseX, mouseY, delta) || oddsScroll.scroll(mouseX, mouseY, delta)) {
            return true;
        }
        if (formScroll.scroll(mouseX, mouseY, delta)) {
            commitEditing();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
        commitEditing();
        if (!dirty) {
            minecraft.setScreen(parent);
            return;
        }
        minecraft.setScreen(new ConfirmScreen(leave -> minecraft.setScreen(leave ? parent : this),
                Component.translatable("screen.justenoughstructures.editor.unsaved.title"), Component.empty()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ back and forward

    /** The editor's place in the Back and Forward history: which table. */
    private record EditorLayer(ResourceLocation id, String name, boolean isNew, ResourceLocation copyOf) implements Nav.Layer {
        @Override
        public Object key() {
            return List.of("editor", id);
        }

        @Override
        public Component label() {
            return isNew ? Component.translatable("screen.justenoughstructures.nav.new_table")
                    : Component.translatable("screen.justenoughstructures.nav.editor", name);
        }

        @Override
        public Screen open(Screen below) {
            return new LootEditorScreen(below, id, name, below instanceof TablePickerScreen picker ? picker::useSaved : null, copyOf);
        }
    }

    @Override
    public Nav.Layer layer() {
        return new EditorLayer(openedAs, tableName, isNew(), copyOf);
    }

    @Override
    public Screen below() {
        return parent;
    }

    @Override
    public boolean unsaved() {
        return dirty;
    }

    @Override
    public void discard() {
        dirty = false;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Gui.beginClipped();
        backdrop(g);
        Gui.panel(g, PAD, TOP, width - PAD * 2, height - TOP - PAD);
        boolean overlay = picker != null || choice != null;
        int mx = overlay ? -1 : mouseX;
        int my = overlay ? -1 : mouseY;
        ui.begin(mx, my);
        fieldRects.clear();
        hoveredRow = null;
        hoveredStack = ItemStack.EMPTY;
        header(g);

        if (loadProblem != null) {
            Gui.wrapped(g, font, loadProblem, treeX, contentTop + 4, width - PAD * 2 - 16, bad());
        } else if (view == null) {
            Gui.wrapped(g, font, Component.translatable("screen.justenoughstructures.editor.loading"), treeX, contentTop + 4, width - PAD * 2 - 16, Gui.labelSoft());
        } else if (!raw && draft != null) {
            renderTree(g);
            renderForm(g);
            if (rollTop < contentBottom) {
                renderRoll(g);
            }
        }
        if (oddsW > 0 && view != null) {
            renderOdds(g);
        }
        followField();
        if (rawBar != null) {
            rawBar.render(g, mx, my, partialTick);
        }
        super.render(g, mx, my, partialTick);

        if (picker != null || choice != null) {
            // Restart clipped-text tracking so only the overlay list's clipped names get tooltips.
            Gui.beginClipped();
            Gui.push(g);
            Gui.lift(g, 400);
            if (picker != null) {
                picker.render(g, mouseX, mouseY);
            } else {
                choice.render(g, mouseX, mouseY);
            }
            Gui.pop(g);
            if (pickerSearch != null && picker != null) {
                Gui.push(g);
                Gui.lift(g, 450);
                Gui.render(g, pickerSearch, mouseX, mouseY, partialTick);
                Gui.pop(g);
            }
        }
        if (suggestions != null && editingId != null) {
            Gui.push(g);
            Gui.lift(g, 400);
            suggestions.render(g, mouseX, mouseY);
            Gui.pop(g);
        }
        navBar.render(g, font, mouseX, mouseY, partialTick);

        Gui.push(g);
        Gui.lift(g, 600);
        if (picker != null && picker.hovered != null) {
            List<Component> lines = new ArrayList<>();
            lines.add(StructureNames.item(picker.hovered));
            if (Gui.advanced()) {
                lines.add(Component.literal(BuiltInRegistries.ITEM.getKey(picker.hovered).toString()).withStyle(ChatFormatting.DARK_GRAY));
            }
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        } else if (!overlay && hoveredRow != null) {
            List<Component> lines = new ArrayList<>(getTooltipFromItem(minecraft, OddsList.icon(hoveredRow)));
            lines.addAll(OddsList.tooltip(hoveredRow, hoveredChance, 1, Component.translatable("screen.justenoughstructures.container").getString()));
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        } else if (!overlay && !hoveredStack.isEmpty()) {
            g.renderTooltip(font, hoveredStack, mouseX, mouseY);
        } else if (!overlay && ui.tooltip() != null) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            ui.tooltip().forEach(line -> lines.addAll(font.split(line, 260)));
            g.renderTooltip(font, lines, mouseX, mouseY);
        } else {
            Gui.clippedTooltip(g, font, mouseX, mouseY);
        }
        Gui.pop(g);
    }

    /** Draws the title, the id, and the status line with its actions. */
    private void header(GuiGraphics g) {
        int textX = PAD + 8 + inset;
        int right = width - PAD - 8 - inset;
        String unsaved = dirty && view != null ? Component.translatable("screen.justenoughstructures.editor.unsaved").getString() : null;
        int markRoom = unsaved == null ? 0 : Gui.fineWidth(font, unsaved) + 8;
        String shownTitle = Gui.clip(font, headerTitle().getString(), right - textX - markRoom);
        Gui.drawClipped(g, font, headerTitle().getString(), textX, TOP + 6, right - textX - markRoom, Gui.label(), false);
        if (unsaved != null) {
            Gui.fine(g, font, unsaved, textX + font.width(shownTitle) + 8, TOP + 7, warn());
        }
        if (idBox != null) {
            g.drawString(font, Component.translatable("screen.justenoughstructures.editor.id"), textX, TOP + 19, Gui.labelSoft(), false);
        } else {
            Gui.fine(g, font, tableId.toString(), textX, TOP + 17, Gui.labelSoft());
        }
        if (view == null) {
            return;
        }
        // The status line: a message if there is one, otherwise the table's status.
        int barY = TOP + 30;
        Component status = message != null ? message : statusText();
        int colour = message != null ? messageColour : statusColour();
        if (idProblem != null) {
            status = idProblem;
            colour = bad();
        }
        g.fill(PAD + 6 + inset, barY, width - PAD - 6 - inset, barY + 13, ToolsUi.statusColours(statusKind())[0]);
        int actionsLeft = right;
        if (view.status() == LootOverrides.Status.ORIGINAL_CHANGED && message == null) {
            for (String key : List.of("use_mods", "keep", "merge", "see_changes")) {
                Component label = Component.translatable("screen.justenoughstructures.editor." + key);
                actionsLeft -= ui.buttonWidth(label);
                Runnable action = switch (key) {
                    // Same as Remove: the edit is set aside and the mod's table is used.
                    case "use_mods" -> () -> tableAction(JesNetwork.ACTION_REMOVE);
                    case "keep" -> () -> tableAction(JesNetwork.ACTION_KEEP);
                    case "merge" -> this::merge;
                    default -> this::showChanges;
                };
                String hint = "screen.justenoughstructures.editor." + key + "_hint";
                ui.button(g, label, actionsLeft, barY, ui.buttonWidth(label), 13, true, action,
                        net.minecraft.locale.Language.getInstance().has(hint) ? Component.translatable(hint) : null);
                actionsLeft -= 2;
            }
        }
        String text = Gui.clip(font, status.getString(), actionsLeft - textX - 6);
        g.drawString(font, text, textX, barY + 3, colour, false);
        if (!text.equals(status.getString())) {
            ui.tooltip(textX, barY, actionsLeft - textX, 13, status);
        }
    }

    private Component headerTitle() {
        if (isNew()) {
            return Component.translatable("screen.justenoughstructures.editor.new_title");
        }
        return Component.translatable("screen.justenoughstructures.editor.title", tableId.equals(openedAs) ? tableName
                : StructureNames.lootTable(tableId.toString()));
    }

    private Component statusText() {
        if (view == null) {
            return Component.empty();
        }
        if (isNew()) {
            return copied ? Component.translatable("screen.justenoughstructures.editor.status.copy", StructureNames.lootTable(copyOf.toString()))
                    : Component.translatable("screen.justenoughstructures.editor.status.new");
        }
        return ToolsSection.statusText(view.status());
    }

    private int statusColour() {
        return ToolsUi.statusColours(statusKind())[1];
    }

    /** Returns the status bar's kind, for {@link ToolsUi#statusColours}. */
    private int statusKind() {
        return view == null || isNew() ? ToolsUi.STATUS_NEW : ToolsSection.statusKind(view.status());
    }

    /** Draws the tree of the table, its pools and their entries, with links to add more. */
    private void renderTree(GuiGraphics g) {
        Gui.inset(g, treeX, contentTop, treeW, contentBottom - contentTop, Gui.Tone.PANEL);
        int top = treeScroll.begin(g, ui, treeX + 1, contentTop + 1, treeW - 2, contentBottom - contentTop - 2);
        int w = treeScroll.width();
        int x = treeX + 1;
        int y = top;
        treeRows.clear();
        rowButtons = null;
        String type = JsonPaths.string(draft, "type", "minecraft:chest");
        String typeName = LootTypes.name("table_type", type);
        y = treeRow(g, x, y, w, ItemStack.EMPTY, Component.translatable("screen.justenoughstructures.editor.card.table").getString(),
                typeName, typeName, selectedPool < 0, () -> select(-1, -1), 0, false);
        JsonArray pools = JsonPaths.array(draft, "pools");
        boolean shortWeights = shortWeights(pools, w);
        for (int p = 0; pools != null && p < pools.size(); p++) {
            int pool = p;
            String poolPath = "pools." + p;
            JsonElement rolls = JsonPaths.get(draft, poolPath + ".rolls");
            boolean poolPicked = selectedPool == p && selectedEntry < 0;
            treeRows.add(new TreeRow(p, -1, "", poolPath, "pools", p, y, 0));
            y = treeRow(g, x, y, w, ItemStack.EMPTY, Component.translatable("screen.justenoughstructures.editor.pool", p + 1).getString(),
                    rollsText(rolls), rollsAmount(rolls), poolPicked, () -> select(pool, -1), 0, poolPicked);
            if (poolPicked) {
                rowActions(g, x, y - TREE_ROW, w, "remove_pool");
            }
            // Each entry, followed by its nested entries, indented one step further.
            for (EntryTree.Node node : EntryTree.of(JsonPaths.array(draft, poolPath + ".entries"))) {
                JsonObject object = node.object();
                JsonElement weight = object.get("weight");
                // An entry that holds others has no weight.
                String weightText = EntryTree.holdsEntries(object) ? "" : weight == null ? "1" : weight.getAsString();
                String weightLabel = shortWeights || weightText.isEmpty() ? weightText
                        : Component.translatable("screen.justenoughstructures.editor.weight", weightText).getString();
                boolean picked = selectedPool == p && selectedEntry == node.entry() && selectedChild.equals(node.child());
                String path = EntryTree.path(p, node.entry(), node.child());
                int cut = path.lastIndexOf('.');
                treeRows.add(new TreeRow(p, node.entry(), node.child(), path, path.substring(0, cut), Integer.parseInt(path.substring(cut + 1)), y,
                        8 + 8 * node.depth()));
                y = treeRow(g, x, y, w, icon(object), label(object), weightLabel, weightText, picked,
                        () -> select(pool, node.entry(), node.child()), 8 + 8 * node.depth(), picked);
                if (picked) {
                    rowActions(g, x, y - TREE_ROW, w, "remove_entry");
                }
            }
            Component add = Component.translatable("screen.justenoughstructures.editor.add_item");
            ui.link(g, add, x + 12, y + 2, true, () -> {
                int index = JsonPaths.append(draft, poolPath + ".entries", LootTypes.entry("minecraft:item", null));
                select(pool, index);
                changed();
            });
            y += Gui.fineLine(font) + 6;
        }
        ui.link(g, Component.translatable("screen.justenoughstructures.editor.add_pool"), x + 4, y + 2, true, () -> {
            JsonObject pool = new JsonObject();
            pool.addProperty("rolls", 1);
            pool.add("entries", new JsonArray());
            int index = JsonPaths.append(draft, "pools", pool);
            select(index, -1);
            changed();
        });
        y += Gui.fineLine(font) + 6;
        treeEnd = y;
        dropLine(g, x, w);
        treeScroll.end(g, ui, y - top);
    }

    /**
     * Draws the selected row's drag grip, duplicate and remove buttons in place of its detail. Each
     * has a tooltip.
     */
    private void rowActions(GuiGraphics g, int x, int y, int w, String removeKey) {
        int right = x + w - 3;
        // The grip isn't included: a press on it starts a drag, like a press anywhere else on the row.
        rowButtons = new int[]{right - 24, y, 24, TREE_ROW};
        Component remove = Component.translatable("screen.justenoughstructures.editor." + removeKey);
        ui.iconButton(g, right - 10, y + 5, Icons.REMOVE, REMOVE_LIT, remove, remove.getString(), this::removePicked);
        Component duplicate = Component.translatable("screen.justenoughstructures.editor.duplicate");
        ui.iconButton(g, right - 22, y + 5, Icons.COPY_SMALL, BUTTON_LIT, duplicate, duplicate.getString(),
                () -> moved(JsonPaths.duplicate(draft, pickedPath())));
        Gui.icon(g, Icons.GRIP, right - 32, y + 5, Icons.SMALL);
        ui.tooltip(right - 34, y + 3, 11, 12, Component.translatable("screen.justenoughstructures.editor.drag_row"));
    }

    /** Returns the JSON path of the selected pool or entry. */
    private String pickedPath() {
        return selectedEntry < 0 ? JsonPaths.join("pools", selectedPool) : EntryTree.path(selectedPool, selectedEntry, selectedChild);
    }

    /** Removes the selected pool or entry and selects its parent. */
    private void removePicked() {
        JsonPaths.remove(draft, pickedPath());
        if (selectedEntry < 0) {
            select(-1, -1);
        } else if (selectedChild.isEmpty()) {
            select(selectedPool, -1);
        } else {
            select(selectedPool, selectedEntry, EntryTree.parent(selectedChild));
        }
        changed();
    }

    /** After a move or duplicate put the selection or its copy at {@code to} in its list, selects it there. Does nothing for -1. */
    private void moved(int to) {
        if (to < 0) {
            return;
        }
        if (selectedEntry < 0) {
            select(to, -1);
        } else if (selectedChild.isEmpty()) {
            select(selectedPool, to);
        } else {
            select(selectedPool, selectedEntry, EntryTree.beside(selectedChild, to));
        }
        changed();
    }

    /** Returns the tree row under the mouse, or null if there's none or the mouse is on the selected row's buttons. */
    private TreeRow rowUnder(double mouseX, double mouseY) {
        if (raw || draft == null || mouseX < treeX + 1 || mouseX >= treeX + 1 + treeScroll.width() || mouseY < contentTop + 1 || mouseY >= contentBottom - 1) {
            return null;
        }
        if (rowButtons != null && mouseX >= rowButtons[0] && mouseY >= rowButtons[1] && mouseY < rowButtons[1] + rowButtons[3]) {
            return null;
        }
        for (TreeRow row : treeRows) {
            if (mouseY >= row.y() && mouseY < row.y() + TREE_ROW) {
                return row;
            }
        }
        return null;
    }

    /** Returns the y where a row's block ends, after any nested rows. */
    private int blockEnd(TreeRow row) {
        for (int i = treeRows.indexOf(row) + 1; i < treeRows.size(); i++) {
            if (!treeRows.get(i).path().startsWith(row.path() + ".")) {
                return treeRows.get(i).y();
            }
        }
        return treeEnd;
    }

    /**
     * Returns the pool the dragged row would drop into. A top-level entry goes to the pool whose rows
     * the mouse is over; a pool or a nested entry stays in its current list.
     */
    private int dropPool() {
        if (pressedRow == null || pressedRow.entry() < 0 || !pressedRow.child().isEmpty()) {
            return pressedRow == null ? -1 : pressedRow.pool();
        }
        int pool = -1;
        for (TreeRow row : treeRows) {
            if (row.entry() < 0 && (pool < 0 || row.y() <= dragY)) {
                pool = row.pool();
            }
        }
        return pool < 0 ? pressedRow.pool() : pool;
    }

    /** Returns the rows of the list the dragged row would drop into, in order: its current list, or another pool's entries. */
    private List<TreeRow> dropList() {
        int pool = dropPool();
        if (pool == pressedRow.pool()) {
            return treeRows.stream().filter(row -> row.list().equals(pressedRow.list())).toList();
        }
        return treeRows.stream().filter(row -> row.pool() == pool && row.entry() >= 0 && row.child().isEmpty()).toList();
    }

    /** Returns the index the dragged row would drop at if released now, or its current index if it isn't being dragged. */
    private int dropIndex() {
        if (pressedRow == null || !draggingRow) {
            return pressedRow == null ? -1 : pressedRow.index();
        }
        List<TreeRow> list = dropList();
        int[] tops = new int[list.size()];
        int[] bottoms = new int[list.size()];
        for (int i = 0; i < list.size(); i++) {
            tops[i] = list.get(i).y();
            bottoms[i] = blockEnd(list.get(i));
        }
        if (dropPool() != pressedRow.pool()) {
            // Into another pool's entries, so none of them is the dragged row.
            return EntryTree.dropIndex(tops, bottoms, -1, (int) dragY);
        }
        return Math.min(EntryTree.dropIndex(tops, bottoms, pressedRow.index(), (int) dragY), Math.max(0, list.size() - 1));
    }

    /** While a row is dragged, draws a line where it would drop. */
    private void dropLine(GuiGraphics g, int x, int w) {
        if (pressedRow == null || !draggingRow) {
            return;
        }
        int pool = dropPool();
        boolean own = pool == pressedRow.pool();
        List<TreeRow> others = dropList().stream().filter(row -> !own || row.index() != pressedRow.index()).toList();
        int lineY;
        if (others.isEmpty()) {
            if (own) {
                return;
            }
            // A pool with no entries yet: just under the pool's row.
            lineY = treeRows.stream().filter(row -> row.pool() == pool && row.entry() < 0).findFirst().map(row -> row.y() + TREE_ROW).orElse(-1);
            if (lineY < 0) {
                return;
            }
        } else {
            int to = dropIndex();
            lineY = to < others.size() ? others.get(to).y() : blockEnd(others.get(others.size() - 1));
        }
        g.fill(x + 2 + pressedRow.indent(), lineY - 1, x + w - 2, lineY + 1, 0xFFFFFFFF);
    }

    /**
     * Draws a tree row and returns the y below it. {@code shortDetail}, like "15" for "weight 15",
     * replaces {@code detail} when the name wouldn't fit beside it, as the name matters more.
     */
    private int treeRow(GuiGraphics g, int x, int y, int w, ItemStack icon, String name, String detail, String shortDetail, boolean selected,
                        Runnable pick, int indent, boolean actions) {
        if (selected) {
            g.fill(x, y, x + w, y + TREE_ROW, 0xFF9D9D9D);
        } else if (ui.hovered(x, y, w, TREE_ROW)) {
            g.fill(x, y, x + w, y + TREE_ROW, Gui.rowHover());
        }
        ui.row(x, y, w, TREE_ROW, pick, Component.literal(name));
        int textX = x + 3 + indent;
        if (!icon.isEmpty()) {
            g.renderItem(icon, textX, y + 1);
            textX += 19;
        }
        if (font.width(name) > x + w - 6 - Gui.fineWidth(font, detail) - textX) {
            detail = shortDetail;
        }
        // The selected row's buttons replace its detail, which the form beside it shows anyway.
        int detailW = actions ? ROW_ACTIONS : Gui.fineWidth(font, detail);
        Gui.drawClipped(g, font, name, textX, y + 5, x + w - 6 - detailW - textX, selected ? 0xFFFFFFFF : Gui.label(), selected);
        if (!actions) {
            Gui.fine(g, font, detail, x + w - 3 - detailW, y + 6, selected ? 0xFFEEEEEE : Gui.labelSoft());
        }
        return y + TREE_ROW;
    }

    /**
     * Whether entries show only their weight, "15" instead of "weight 15". True when any entry's name
     * wouldn't fit beside the longer form, so the whole tree reads the same way.
     */
    private boolean shortWeights(JsonArray pools, int w) {
        for (int p = 0; pools != null && p < pools.size(); p++) {
            for (EntryTree.Node node : EntryTree.of(JsonPaths.array(draft, "pools." + p + ".entries"))) {
                JsonObject object = node.object();
                if (EntryTree.holdsEntries(object)) {
                    continue;
                }
                JsonElement weight = object.get("weight");
                String full = Component.translatable("screen.justenoughstructures.editor.weight", weight == null ? "1" : weight.getAsString()).getString();
                // Allow for the indent and icon, matching the room treeRow leaves for the name.
                if (font.width(label(object)) > w - 36 - 8 * node.depth() - Gui.fineWidth(font, full)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Returns a pool's roll count alone, like "2-4", for when "rolls 2-4" doesn't fit. */
    private static String rollsAmount(JsonElement rolls) {
        String kind = LootForm.providerKind(rolls);
        if (rolls == null) {
            return "1";
        } else if (kind.equals("constant")) {
            JsonElement value = rolls.isJsonObject() ? rolls.getAsJsonObject().get("value") : rolls;
            return value == null ? "?" : LootForm.shown(value);
        } else if (kind.equals("uniform")) {
            JsonObject range = rolls.getAsJsonObject();
            return Component.translatable("screen.justenoughstructures.editor.range", string(range.get("min")), string(range.get("max"))).getString();
        }
        return rollsText(rolls);
    }

    private static String rollsText(JsonElement rolls) {
        String kind = LootForm.providerKind(rolls);
        String amount;
        if (rolls == null) {
            amount = "1";
        } else if (kind.equals("constant")) {
            JsonElement value = rolls.isJsonObject() ? rolls.getAsJsonObject().get("value") : rolls;
            amount = value == null ? "?" : LootForm.shown(value);
        } else if (kind.equals("uniform")) {
            JsonObject range = rolls.getAsJsonObject();
            amount = Component.translatable("screen.justenoughstructures.editor.range", string(range.get("min")), string(range.get("max"))).getString();
        } else {
            return Component.translatable("screen.justenoughstructures.editor.rolls_formula").getString();
        }
        return Component.translatable("screen.justenoughstructures.editor.rolls", amount).getString();
    }

    private static String string(JsonElement value) {
        return value == null ? "?" : value.isJsonPrimitive() ? LootForm.shown(value) : "?";
    }

    private static ItemStack icon(JsonObject entry) {
        String kind = LootTypes.shortId(entry.has("type") ? entry.get("type").getAsString() : "minecraft:item");
        return switch (kind) {
            case "item" -> {
                String name = entry.has("name") ? entry.get("name").getAsString() : "";
                yield LootForm.itemExists(name) ? new ItemStack(Regs.value(BuiltInRegistries.ITEM, Ids.parse(name.trim()))) : new ItemStack(Items.BARRIER);
            }
            case "tag" -> new ItemStack(Items.NAME_TAG);
            case "empty" -> new ItemStack(Items.GLASS_BOTTLE);
            case "loot_table" -> new ItemStack(Items.CHEST);
            default -> new ItemStack(Items.BOOKSHELF);
        };
    }

    private static String label(JsonObject entry) {
        String type = entry.has("type") ? entry.get("type").getAsString() : "minecraft:item";
        String key = LootTypes.shortId(type).equals("loot_table") ? LootTypes.TABLE_KEY : LootTypes.shortId(type).equals("tag") ? LootTypes.TAG_KEY : "name";
        String name = entry.has(key) && entry.get(key).isJsonPrimitive() ? entry.get(key).getAsString() : "";
        // The "#" marks a tag in JSON; it isn't part of the name.
        if (name.startsWith("#")) {
            name = name.substring(1);
        }
        if (LootTypes.shortId(type).equals("item")) {
            return LootForm.itemExists(name) ? LootForm.itemName(name).getString() : name;
        }
        String kind = LootTypes.name("entry_type", type);
        return name.isEmpty() ? kind : kind + " " + StructureNames.pretty(name);
    }

    private void renderForm(GuiGraphics g) {
        int bottom = rollTop - 4;
        int top = formScroll.begin(g, ui, formX, contentTop, formW, bottom - contentTop);
        int end = form.render(g, formX, top, formScroll.width(), selectedPool, selectedEntry, selectedChild);
        formScroll.end(g, ui, end - top + 4);
    }

    /** Keeps the text box over its field as the form scrolls, and commits and hides it when the field scrolls out of view. */
    private void followField() {
        if (editingId == null || inline == null) {
            return;
        }
        int[] rect = fieldRects.get(editingId);
        int bottom = rollTop - 4;
        if (rect == null || rect[1] < contentTop || rect[1] + LootForm.FIELD > bottom) {
            commitEditing();
            return;
        }
        place(inline, rect);
    }

    private int rollHeight() {
        return 3 * SLOT * rollScale + 42;
    }

    /** Draws one sample roll of the current edit in chest slots, with a Reroll button. */
    private void renderRoll(GuiGraphics g) {
        int slot = SLOT * rollScale;
        int gridW = 9 * slot + 8;
        int x = formX + Math.max(0, (formW - gridW) / 2);
        int y = rollTop;
        Gui.panel(g, x - 2, y, gridW + 4, rollHeight());
        Component title = Component.translatable("screen.justenoughstructures.tools.one_roll");
        g.drawString(font, title, x + 4, y + 5, Gui.label(), false);
        String changes = Component.translatable("screen.justenoughstructures.editor.with_changes").getString();
        if (dirty && font.width(title) + Gui.fineWidth(font, changes) + 14 <= gridW) {
            Gui.fine(g, font, changes, x + gridW - 4 - Gui.fineWidth(font, changes), y + 6, Gui.labelSoft());
        }
        int sy = y + 16;
        for (int i = 0; i < 27; i++) {
            int sx = x + 4 + (i % 9) * slot;
            int slotY = sy + (i / 9) * slot;
            ItemStack stack = roll != null && i < roll.size() ? roll.get(i) : ItemStack.EMPTY;
            // Drawn at normal chest size and scaled as a whole: slot, item and count together.
            Gui.push(g);
            Gui.translate(g, sx, slotY);
            Gui.scale(g, rollScale);
            Gui.slot(g, 0, 0);
            if (!stack.isEmpty()) {
                g.renderItem(stack, 1, 1);
                g.renderItemDecorations(font, stack, 1, 1);
            }
            Gui.pop(g);
            if (!stack.isEmpty() && ui.hovered(sx, slotY, slot, slot)) {
                hoveredStack = stack;
            }
        }
        ui.button(g, Component.translatable("screen.justenoughstructures.reroll_loot"), x + 2, sy + 3 * slot + 3, gridW - 4, 18, true, this::reroll);
    }

    /** Draws each item's chance per container for the current edit. */
    private void renderOdds(GuiGraphics g) {
        int x = oddsX;
        Gui.band(g, font, Component.translatable("screen.justenoughstructures.odds").getString(), x, contentTop, oddsW, 13);
        int top = contentTop + 15;
        if (previewProblem != null) {
            int below = Gui.fineWrapped(g, font, previewProblem, x + 2, top, oddsW - 4, bad());
            // If the problem names a pool or entry, add a link that selects it.
            LootTableCheck.Fault fault = raw || draft == null ? null : LootTableCheck.Fault.of(previewProblem);
            if (fault != null && JsonPaths.object(draft, fault.entry() < 0 ? JsonPaths.join("pools", fault.pool())
                    : EntryTree.path(fault.pool(), fault.entry(), fault.child())) != null) {
                ui.link(g, Component.translatable("screen.justenoughstructures.editor.show_fault"), x + 2, below + 3, true,
                        () -> select(fault.pool(), fault.entry(), fault.child()));
            }
            return;
        }
        if (preview == null) {
            Gui.fine(g, font, Component.translatable("screen.justenoughstructures.rolling").getString(), x + 2, top + 2, Gui.labelSoft());
            return;
        }
        int start = oddsScroll.begin(g, ui, x, top, oddsW, contentBottom - top);
        int w = oddsScroll.width();
        int y = start;
        List<LootOdds.Row> rows = OddsList.sorted(preview, false);
        Map<LootOdds.Row, String> names = OddsList.names(rows);
        int detailRoom = OddsList.detailRoom(font, rows.stream().map(OddsList::counts).toList());
        for (LootOdds.Row row : rows) {
            float chance = (float) row.hits() / Math.max(1, preview.rolls());
            boolean over = ui.hovered(x, y, w, OddsList.ROW);
            if (y + OddsList.ROW >= top && y <= contentBottom) {
                OddsList.drawRow(g, font, OddsList.icon(row), names.get(row), OddsList.counts(row), chance, x, y, x + w, over, detailRoom);
            }
            if (over) {
                hoveredRow = row;
                hoveredChance = chance;
            }
            y += OddsList.ROW;
        }
        if (rows.isEmpty()) {
            Gui.fineWrapped(g, font, OddsList.noItems(preview), x + 2, y + 2, w - 4, Gui.labelSoft());
            y += 20;
        }
        if (previewing) {
            Gui.fine(g, font, Component.translatable("screen.justenoughstructures.rolling").getString(), x + 2, y + 2, Gui.labelSoft());
            y += 12;
        }
        oddsScroll.end(g, ui, y - start);
    }

    // ------------------------------------------------------------------ the list to choose from

    /** A dropdown list under a box in the form, like a function's kind. */
    private final class Choice {
        private static final int LINE = 12;
        private final List<String> options;
        private final Function<String, String> names;
        private final String current;
        private final Consumer<String> pick;
        private final int x, y, w, h;
        private final Scroll scroll = new Scroll(LINE * 2);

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
    private final class Suggestions {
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
        private final Scroll scroll = new Scroll(LINE * 3);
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
                widest = Math.max(widest, font.width(option.name()) + (sameAsId(option) ? 0 : Gui.fineWidth(font, option.id()) + 8) + 12);
            }
            w = Math.min(widest, Math.min(Math.max(rect[2], 320), width - 8));
            h = Math.min(shown.size(), ROWS) * LINE + 2;
            x = Math.max(4, Math.min(rect[0], width - w - 4));
            int below = rect[1] + rect[3] + 1;
            y = below + h <= height - 4 ? below : Math.max(4, rect[1] - h - 1);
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
                Gui.drawClipped(g, font, option.name(), x + 4, cy + 2, right - x - 6 - (idRoom > 0 ? idRoom + 6 : 0), 0xFFE0E0E0, false);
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

    // ------------------------------------------------------------------ the item picker

    private void closePicker() {
        picker = null;
        if (pickerSearch != null) {
            pickerSearch.visible = false;
            pickerSearch.setFocused(false);
        }
        setFocused(null);
    }

    /** A grid of every item in the game, modded ones included, to choose an entry's item. */
    private final class Picker {
        private final String path;
        private List<Item> shown;
        private final Scroll scroll = new Scroll(SLOT * 2);
        private int x, y, w, h, gridTop, gridH, columns;
        Item hovered;

        Picker(String path) {
            this.path = path;
            query("");
        }

        void query(String text) {
            String q = text.trim().toLowerCase(Locale.ROOT);
            List<Item> out = new ArrayList<>();
            for (Item item : BuiltInRegistries.ITEM) {
                if (item == Items.AIR) {
                    continue;
                }
                if (q.isEmpty() || BuiltInRegistries.ITEM.getKey(item).toString().contains(q)
                        || StructureNames.item(item).getString().toLowerCase(Locale.ROOT).contains(q)) {
                    out.add(item);
                }
            }
            if (!q.isEmpty()) {
                out.sort(Comparator.comparing((Item item) -> !StructureNames.item(item).getString().toLowerCase(Locale.ROOT).startsWith(q)));
            }
            shown = out;
            scroll.reset();
        }

        void render(GuiGraphics g, int mouseX, int mouseY) {
            // Larger on a large screen, so more items show at once.
            w = Math.min(Math.max(330, width * 2 / 5), width - 40);
            h = Math.min(Math.max(300, height * 3 / 5), height - 40);
            x = (width - w) / 2;
            y = (height - h) / 2;
            g.fill(0, 0, width, height, 0x88000000);
            Gui.panel(g, x, y, w, h);
            g.drawString(font, Component.translatable("screen.justenoughstructures.editor.pick_item"), x + 8, y + 8, Gui.label(), false);
            Component cancel = Component.translatable("gui.cancel");
            int cancelW = ui.buttonWidth(cancel);
            boolean overCancel = mouseX >= x + w - 8 - cancelW && mouseX < x + w - 8 && mouseY >= y + 5 && mouseY < y + 19;
            Gui.buttonBackground(g, x + w - 8 - cancelW, y + 5, cancelW, 14, overCancel ? 2 : 1);
            g.drawString(font, cancel, x + w - 8 - cancelW + 5, y + 8, 0xFFFFFFFF, true);
            if (pickerSearch != null) {
                pickerSearch.setX(x + 8);
                pickerSearch.setY(y + 24);
                pickerSearch.setWidth(w - 16);
            }
            gridTop = y + 44;
            gridH = h - 44 - 18;
            columns = Math.max(1, (w - 18) / SLOT);
            Gui.inset(g, x + 7, gridTop - 1, columns * SLOT + 2, gridH + 2, Gui.Tone.PANEL);
            int rows = (shown.size() + columns - 1) / columns;
            scroll.fit(gridH, rows * SLOT);
            hovered = null;
            Gui.scissor(g, x + 8, gridTop, x + 8 + columns * SLOT, gridTop + gridH);
            int first = (int) (scroll.offset() / SLOT);
            for (int i = first * columns; i < shown.size(); i++) {
                int sx = x + 8 + (i % columns) * SLOT;
                int sy = gridTop + (i / columns) * SLOT - scroll.top();
                if (sy > gridTop + gridH) {
                    break;
                }
                boolean over = mouseX >= sx && mouseX < sx + SLOT && mouseY >= Math.max(sy, gridTop) && mouseY < Math.min(sy + SLOT, gridTop + gridH);
                if (over) {
                    g.fill(sx, sy, sx + SLOT, sy + SLOT, 0x80FFFFFF);
                    hovered = shown.get(i);
                }
                g.renderItem(new ItemStack(shown.get(i)), sx + 1, sy + 1);
            }
            Gui.endScissor(g);
            Gui.scrollbar(g, x + w - 6, gridTop, gridH, scroll.offset(), scroll.most());
            String count = Component.translatable("screen.justenoughstructures.editor.items_count", shown.size()).getString();
            Gui.fine(g, font, count, x + 8, y + h - 13, Gui.labelSoft());
        }

        /** Returns the grabbed scroll bar if the press is on the grid's bar, or null. */
        HeldBar grabBar(double mouseX, double mouseY) {
            return HeldBar.at(scroll, mouseX, mouseY, x + w - 2, gridTop, gridH);
        }

        int[] barPoint(float along) {
            return scroll.scrolls() ? new int[]{x + w - 5, gridTop + 1 + Math.round((gridH - 3) * along)} : null;
        }

        private boolean onCancel(double mouseX, double mouseY) {
            int cancelW = ui.buttonWidth(Component.translatable("gui.cancel"));
            return mouseX >= x + w - 8 - cancelW && mouseX < x + w - 8 && mouseY >= y + 5 && mouseY < y + 19;
        }

        /** What the narrator reads for Cancel or the item at a point, or null. */
        NarrationSupplier narrationAt(double mouseX, double mouseY) {
            if (onCancel(mouseX, mouseY)) {
                return Narration.button(Component.translatable("gui.cancel"));
            }
            return hovered == null ? null : Narration.row(StructureNames.item(hovered));
        }

        void click(double mouseX, double mouseY) {
            // Cancel clicks like a button; a click outside closes it without a sound, as with the other popups.
            boolean cancel = onCancel(mouseX, mouseY);
            if (cancel || mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) {
                if (cancel) {
                    Gui.clickSound();
                }
                closePicker();
                return;
            }
            if (hovered != null) {
                JsonPaths.set(draft, path, new com.google.gson.JsonPrimitive(BuiltInRegistries.ITEM.getKey(hovered).toString()));
                changed();
                closePicker();
            }
        }

        void scroll(double delta) {
            scroll.wheel(delta);
        }
    }

    /** Opens the mod's table and this edit side by side. */
    public void showChanges() {
        if (view != null) {
            Nav.remember();
            minecraft.setScreen(new DiffScreen(this, tableName, view.original(), json()));
        }
    }

    /** Merges the mod's changes into the edit when the table loads, for Pack tools' Merge. */
    void mergeWhenLoaded() {
        mergeWhenLoaded = true;
    }

    // ------------------------------------------------------------------ test hooks for the scripted scenarios

    public void mergeNow() {
        if (view != null) {
            merge();
        }
    }

    /** Selects a pool, and an entry in it or -1 for the pool itself. */
    public void pick(int pool, int entry) {
        select(pool, entry);
    }

    /** Returns the centre of a tree row (entry -1 for a pool's row), or null if it isn't drawn. */
    public int[] rowAt(int pool, int entry, String child) {
        for (TreeRow row : treeRows) {
            if (row.pool() == pool && row.entry() == entry && row.child().equals(child)) {
                return new int[]{treeX + 30, row.y() + TREE_ROW / 2};
            }
        }
        return null;
    }

    /** Selects a nested entry by its path from the pool's top-level entry, like "children.1". */
    public void pickChild(int pool, int entry, String child) {
        select(pool, entry, child);
    }

    /** Undoes the last change, like Ctrl+Z. */
    public void undoNow() {
        undo();
    }

    /** Redoes the last undone change, like Ctrl+Y. */
    public void redoNow() {
        redo();
    }

    /** Returns the table being edited as text, to compare one state with another. */
    public String draftText() {
        return draft == null ? "" : draft.toString();
    }

    public boolean loaded() {
        return view != null || loadProblem != null;
    }

    /** Switches to the JSON view and fills it with text. */
    public void showJson(String text) {
        if (!raw) {
            toggleMode();
        }
        if (rawBox != null) {
            fillJson(text, 0);
        }
    }

    /** Sets the selected entry's item, as if typed in its field. */
    public void typeItem(String text) {
        if (draft != null && selectedPool >= 0 && selectedEntry >= 0) {
            JsonPaths.set(draft, EntryTree.path(selectedPool, selectedEntry, selectedChild) + ".name", new com.google.gson.JsonPrimitive(text));
            changed();
        }
    }

    /** Opens the item picker for the selected entry. */
    public void openItemPicker() {
        if (selectedPool >= 0 && selectedEntry >= 0) {
            pickItem(EntryTree.path(selectedPool, selectedEntry, selectedChild) + ".name");
        }
    }

    /** Returns where a button or link with this label was last drawn, or null. */
    public int[] buttonAt(String label) {
        return ui.centre(label);
    }

    /** Returns a point the fraction {@code along} down the scroll bar of the open item grid or list, or null if none is open or it doesn't scroll. */
    public int[] dropBar(float along) {
        return picker != null ? picker.barPoint(along) : choice != null ? choice.barPoint(along) : suggestions != null ? suggestions.barPoint(along) : null;
    }

    /** Returns how far that grid or list is scrolled, or -1 if none is open. */
    public double dropScrolled() {
        return picker != null ? picker.scroll.offset() : choice != null ? choice.scroll.offset() : suggestions != null ? suggestions.scroll.offset() : -1;
    }

    /** Returns the centre of the field or dropdown for a path in the table, as last drawn, or null. */
    public int[] fieldAt(String path) {
        int[] rect = fieldRects.get(path);
        return rect == null ? null : new int[]{rect[0] + rect[2] / 2, rect[1] + rect[3] / 2};
    }

    /** Returns the centre of an option in the open dropdown, scrolling it into view, or null. */
    public int[] optionAt(String option) {
        return choice == null ? null : choice.centre(option);
    }

    /** Presses the JSON view's Copy. */
    public void copyJsonNow() {
        copyJson();
    }

    /** Presses the JSON view's Paste. */
    public void pasteJsonNow() {
        pasteJson();
    }

    public void saveNow() {
        if (view != null) {
            save(false);
        }
    }
}
