package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.loot.PoolLinks;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.JsonMerge;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.server.StructureFileList;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Edits the files that make up one structure, like {@link LootEditorScreen} edits a loot table. The left
 * column lists them, with the pieces of the pool or the processors of the list that's open; the middle is
 * a form for the picked one, or its JSON; the right column says how likely each of a pool's pieces is and
 * which structures use the file. Each file keeps its own unsaved changes while others are looked at.
 */
public final class StructureEditorScreen extends JsonFileEditorScreen implements Nav.Page, StructureForm.Host {
    private static final int PAD = 6;
    private static final int TOP = NavBar.TOP;
    private static final int ROW = 18;
    private static final int MOST_CONTENT = 1100;
    private static final String PREFIX = "screen.justenoughstructures.files.";
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** Each file is saved after those it can name, as the server refuses one that names something missing. */
    private static final List<StructureFiles.Kind> SAVE_ORDER = List.of(StructureFiles.Kind.PROCESSORS, StructureFiles.Kind.POOL,
            StructureFiles.Kind.BIOMES, StructureFiles.Kind.STRUCTURE, StructureFiles.Kind.SET);

    private static final ItemStack STRUCTURE_ICON = new ItemStack(Items.FILLED_MAP);
    private static final ItemStack BIOMES_ICON = new ItemStack(Items.COMPASS);
    private static final ItemStack SET_ICON = new ItemStack(Items.PAPER);
    private static final ItemStack POOL_ICON = new ItemStack(Items.JIGSAW);
    private static final ItemStack PROCESSORS_ICON = new ItemStack(Items.BRUSH);

    /** A file, by its kind and id. */
    private record Key(StructureFiles.Kind kind, ResourceLocation id) {
    }

    /** A file that's been opened, and what's been done to it since it was last saved. */
    private static final class Edit {
        final Key key;
        LootOverrides.View view;
        Component problem;
        JsonObject original;
        JsonObject draft;
        /** What was typed as JSON, while it hasn't been read back into {@link #draft}. */
        String rawText;
        boolean dirty;
        /** The piece or processor being shown, or -1 for the file itself. */
        int part = -1;
        final EditHistory history = new EditHistory();

        Edit(Key key) {
            this.key = key;
        }

        /** Reads typed JSON back into the draft. False when it can't be read. */
        boolean settle() {
            if (rawText == null) {
                return draft != null;
            }
            JsonObject parsed = parse(key.kind(), rawText);
            if (parsed == null) {
                return false;
            }
            draft = parsed;
            rawText = null;
            history.changed(draft.toString(), part, -1);
            touched();
            return true;
        }

        /** Works out whether there's anything to save: going back to what's saved, by hand or with Undo, leaves nothing. */
        void touched() {
            JsonObject saved = view == null ? null : parse(key.kind(), view.current());
            dirty = rawText != null || saved == null || !saved.equals(draft);
        }

        String json() {
            return rawText != null ? rawText : draft == null ? "" : PRETTY.toJson(draft);
        }
    }

    private final Screen parent;
    private final ResourceLocation structure;
    private final NavBar navBar = new NavBar(this);
    private final ToolsUi ui;
    private final StructureForm form;
    private List<StructureFileList.Row> rows;
    private boolean scanned = true;
    /** Files opened from another's field that the structure's list doesn't have, like a pool just named in it. */
    private final List<StructureFileList.Row> added = new ArrayList<>();
    private final Map<Key, Edit> edits = new LinkedHashMap<>();
    private Key picked;
    private boolean raw;
    /** Whether the map of the files is shown in place of the picked one. */
    private boolean mapped;
    private final StructureMap map;
    private List<PoolLinks.Link> links;
    private boolean saving;
    /** Whether the server is making a copy, which changes the structure's own file, so nothing can be changed meanwhile. */
    private boolean copying;
    private boolean sided;
    private int busyFor;
    private static final int RELIST_TICKS = 100;
    private int sinceListed;
    private static final int NO_REPLY_TICKS = 600;
    private int waited;
    private Component loadProblem;
    private Component message;
    private int messageColour;

    private Button undoButton;
    private Button redoButton;
    private Button saveButton;
    private MultiLineEditBox rawBox;
    private BoxBar rawBar;
    private HeldBar heldBar;
    private final Scroller listScroll = new Scroller();
    private final Scroller formScroll = new Scroller();
    private final Scroller sideScroll = new Scroller();
    private int contentTop, contentBottom, listX, listW, formX, formW, sideX, sideW, inset;

    public StructureEditorScreen(Screen parent, ResourceLocation structure) {
        super(Component.translatable("screen.justenoughstructures.editor.title", StructureNames.structure(structure)));
        this.parent = parent;
        this.structure = structure;
        this.ui = new ToolsUi(Minecraft.getInstance().font);
        this.form = new StructureForm(Minecraft.getInstance().font, ui, this);
        this.map = new StructureMap(Minecraft.getInstance().font);
        this.picked = new Key(StructureFiles.Kind.STRUCTURE, structure);
        if (PackToolsRequests.lastTools() == null) {
            // The names of the structures to choose from come with what Pack tools shows.
            PackToolsRequests.tools().thenAccept(tools -> LootOptions.forget());
        }
        list();
        open(picked);
    }

    // ------------------------------------------------------------------ the files

    /** Asks for the list of files, again after each save. */
    private void list() {
        boolean withLinks = mapped && (links == null || !scanned);
        PackToolsRequests.files(structure, withLinks).thenAccept(reply -> {
            if (reply.problem() != null) {
                loadProblem = reply.problem();
                return;
            }
            loadProblem = null;
            rows = reply.files().rows();
            scanned = reply.files().scanned();
            added.removeIf(row -> rows.stream().anyMatch(other -> key(other).equals(key(row))));
            LootOptions.forget();
            if (withLinks) {
                links = reply.files().links();
            }
            if (mapped && links != null) {
                layMap();
            }
            if (minecraft != null && minecraft.screen == this && editingId == null && sided != hasSide()) {
                rebuildWidgets();
            }
        });
    }

    private void layMap() {
        Edit edit = edits.get(new Key(StructureFiles.Kind.STRUCTURE, structure));
        String start = edit == null || edit.draft == null ? "" : JsonPaths.string(edit.draft, "start_pool", "");
        // Where the structure has its own copy of a pool, that's what the ones before it lead to.
        Map<ResourceLocation, ResourceLocation> copies = new HashMap<>();
        if (edit != null && edit.draft != null && edit.draft.get("pool_aliases") instanceof JsonArray aliases) {
            for (JsonElement alias : aliases) {
                ResourceLocation from = ResourceLocation.tryParse(JsonPaths.string(alias, "alias", ""));
                ResourceLocation to = ResourceLocation.tryParse(JsonPaths.string(alias, "target", ""));
                if (from != null && to != null && !to.getPath().isEmpty()) {
                    copies.put(from, to);
                }
            }
        }
        Set<PoolLinks.Link> drawn = new LinkedHashSet<>();
        for (PoolLinks.Link link : links) {
            drawn.add(new PoolLinks.Link(copies.getOrDefault(link.from(), link.from()), link.processors() ? link.to() : copies.getOrDefault(link.to(), link.to()), link.processors()));
        }
        map.lay(allRows(), List.copyOf(drawn), start.isEmpty() ? null : ResourceLocation.tryParse(start));
    }

    private static Key key(StructureFileList.Row row) {
        return new Key(row.kind(), row.id());
    }

    private Edit open(Key key) {
        Edit edit = edits.computeIfAbsent(key, Edit::new);
        if (edit.view == null && edit.problem == null) {
            fetch(edit, false);
        }
        return edit;
    }

    /** Gets a file from the server. {@code afresh} shows it as it is there, dropping what's typed here. */
    private CompletableFuture<Void> fetch(Edit edit, boolean afresh) {
        return PackToolsRequests.file(edit.key.kind(), edit.key.id()).thenAccept(reply -> {
            if (reply.problem() != null) {
                edit.problem = reply.problem();
                return;
            }
            edit.view = reply.view();
            edit.original = parse(edit.key.kind(), edit.view.original());
            if (afresh || edit.draft == null && edit.rawText == null) {
                String json = edit.view.current() != null ? edit.view.current() : edit.view.original();
                edit.draft = json == null ? blank(edit.key.kind()) : parse(edit.key.kind(), json);
                edit.rawText = edit.draft == null ? json : null;
                edit.dirty = false;
                edit.history.start(edit.draft == null ? null : edit.draft.toString());
            }
            if (edit == current() && minecraft != null && minecraft.screen == this) {
                rebuildWidgets();
            }
        });
    }

    /** What a file that doesn't exist yet starts as. */
    private static JsonObject blank(StructureFiles.Kind kind) {
        return JsonParser.parseString(switch (kind) {
            case POOL -> "{\"fallback\": \"minecraft:empty\", \"elements\": []}";
            case PROCESSORS -> "{\"processors\": []}";
            case BIOMES -> "{\"replace\": true, \"values\": []}";
            default -> "{}";
        }).getAsJsonObject();
    }

    /** A processor list can be written as just the list, which the form shows as the usual object. */
    private static JsonObject parse(StructureFiles.Kind kind, String json) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (parsed.isJsonArray() && kind == StructureFiles.Kind.PROCESSORS) {
                JsonObject list = new JsonObject();
                list.add("processors", parsed);
                return list;
            }
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (JsonParseException e) {
            return null;
        }
    }

    private Edit current() {
        return edits.get(picked);
    }

    private StructureFileList.Row row() {
        return allRows().stream().filter(row -> key(row).equals(picked)).findFirst().orElse(null);
    }

    private List<StructureFileList.Row> allRows() {
        List<StructureFileList.Row> out = new ArrayList<>(rows == null ? List.of() : rows);
        out.addAll(added);
        return out;
    }

    private void pick(Key key, int part) {
        commitEditing();
        Edit before = current();
        if (before != null) {
            before.settle();
        }
        boolean other = !key.equals(picked);
        picked = key;
        Edit edit = open(key);
        edit.part = part;
        formScroll.reset();
        sideScroll.reset();
        if (other) {
            message = null;
            rawBox = null;
        }
        rebuildWidgets();
    }

    private long unsavedFiles() {
        return edits.values().stream().filter(edit -> edit.dirty).count();
    }

    // ------------------------------------------------------------------ the form's callbacks

    @Override
    public StructureFiles.Kind kind() {
        return picked.kind();
    }

    @Override
    public JsonObject draft() {
        return current().draft;
    }

    @Override
    public JsonObject original() {
        return current().original;
    }

    @Override
    public void changed() {
        Edit edit = current();
        edit.history.changed(edit.draft.toString(), edit.part, -1);
        edit.touched();
        forgetRefusal();
    }

    private void forgetRefusal() {
        if (message != null && messageColour == ToolsUi.bad()) {
            message = null;
        }
    }

    /** Whether the right column has anything to say about the open file. If not, the form gets its room. */
    private boolean hasSide() {
        StructureFileList.Row row = row();
        return picked.kind() != StructureFiles.Kind.PROCESSORS || row != null && !row.users().isEmpty();
    }

    @Override
    public void pickPart(int index) {
        pick(picked, index);
    }

    @Override
    public void openFile(StructureFiles.Kind kind, String id) {
        ResourceLocation parsed = ResourceLocation.tryParse(id);
        if (parsed == null) {
            return;
        }
        Key key = new Key(kind, parsed);
        if (allRows().stream().noneMatch(row -> key(row).equals(key))) {
            added.add(new StructureFileList.Row(kind, parsed, LootOverrides.Status.NONE, false, false, List.of()));
        }
        pick(key, -1);
    }

    @Override
    public void refused(Component why) {
        note(why, ToolsUi.bad());
    }

    private void note(Component text, int colour) {
        message = text;
        messageColour = colour;
    }

    // ------------------------------------------------------------------ layout

    private static Component text(String key, Object... args) {
        return Component.translatable("screen.justenoughstructures.editor." + key, args);
    }

    private int buttonWidth(String key) {
        return font.width(text(key)) + 12;
    }

    /** Whether the JSON is shown: when it's been asked for, or the file can't be read any other way. */
    private boolean showsJson() {
        Edit edit = current();
        return !mapped && edit != null && edit.view != null && (raw || edit.draft == null || edit.rawText != null);
    }

    @Override
    protected void init() {
        commitEditing();
        choice = null;
        int left = PAD + 6;
        int right = width - PAD - 6;
        inset = Math.max(0, (right - left - MOST_CONTENT) / 2);
        left += inset;
        right -= inset;
        int content = right - left;
        contentTop = TOP + 46;
        contentBottom = height - PAD - 30;
        listX = left;
        listW = Math.max(110, Math.min(230, content * 28 / 100));
        sided = hasSide();
        sideW = sided && content >= 420 ? Math.max(110, Math.min(210, content * 24 / 100)) : 0;
        sideX = right - sideW;
        formX = listX + listW + 6;
        formW = (sideW > 0 ? sideX - 6 : right) - formX;
        addToolbar(left, right);
        inline = addRenderableWidget(new EditBox(font, 0, 0, 40, 9, text("field")));
        inline.setBordered(false);
        inline.setMaxLength(32767);
        inline.visible = false;
        double offset = rawBox != null ? JsonEditBox.offset(rawBox) : 0;
        rawBox = null;
        rawBar = null;
        if (showsJson()) {
            Edit edit = current();
            rawBox = addWidget(JsonEditBox.create(font, formX, contentTop, right - formX - 8, contentBottom - contentTop, Component.empty(), text("json")));
            rawBar = new BoxBar(rawBox);
            rawBox.setCharacterLimit(Integer.MAX_VALUE);
            String shown = edit.json();
            rawBox.setValue(shown);
            JsonEditBox.scrollTo(rawBox, offset);
            rawBox.setValueListener(typed -> {
                if (!typed.equals(edit.json())) {
                    edit.rawText = typed;
                    edit.dirty = true;
                }
            });
        }
    }

    private void addToolbar(int left, int right) {
        Edit edit = current();
        boolean loaded = edit != null && edit.view != null;
        int y = height - PAD - 26;
        // The view that's open is the one that can't be pressed.
        int modeX = left;
        for (String mode : List.of("form", "json", "map")) {
            Component label = mode.equals("map") ? Component.translatable(PREFIX + "map") : text(mode);
            Button button = addRenderableWidget(Button.builder(label, b -> show(mode)).bounds(modeX, y, font.width(label) + 12, 20).build());
            button.active = !mode.equals(mapped ? "map" : showsJson() ? "json" : "form") && (loaded || mode.equals("map") && rows != null);
            modeX += font.width(label) + 12;
        }

        int x = right - buttonWidth("back");
        addRenderableWidget(Button.builder(text("back"), b -> onClose()).bounds(x, y, buttonWidth("back"), 20).build());
        x -= buttonWidth("save") + 4;
        saveButton = addRenderableWidget(Button.builder(text("save"), b -> save()).bounds(x, y, buttonWidth("save"), 20)
                .tooltip(Tooltip.create(Component.translatable(PREFIX + "save_hint"))).build());
        if (loaded && edit.view.original() != null) {
            x -= buttonWidth("revert") + 4;
            addRenderableWidget(Button.builder(text("revert"), b -> revert()).bounds(x, y, buttonWidth("revert"), 20)
                    .tooltip(Tooltip.create(Component.translatable(PREFIX + "revert_hint"))).build());
        }
        if (loaded && edit.view.status() != LootOverrides.Status.NONE) {
            x -= buttonWidth("remove") + 4;
            addRenderableWidget(Button.builder(text("remove"), b -> fileAction(JesNetwork.ACTION_REMOVE)).bounds(x, y, buttonWidth("remove"), 20)
                    .tooltip(Tooltip.create(Component.translatable(PREFIX + "remove_hint"))).build());
        }
        int undoX = modeX + 4;
        undoButton = null;
        redoButton = null;
        if (!mapped && !showsJson() && x - undoX >= 48) {
            undoButton = addRenderableWidget(new IconButton(undoX, y, Icons.UNDO, tip("undo"), b -> step(false)));
            redoButton = addRenderableWidget(new IconButton(undoX + 24, y, Icons.REDO, tip("redo"), b -> step(true)));
        }
    }

    private static Component tip(String key) {
        return text(key).copy().append("\n").append(text(key + "_hint"));
    }

    // ------------------------------------------------------------------ actions

    private void show(String mode) {
        commitEditing();
        Edit edit = current();
        if (mode.equals("map")) {
            edit.settle();
            mapped = true;
            links = null;
            list();
        } else {
            if (mode.equals("form") && !edit.settle()) {
                mapped = false;
                rebuildWidgets();
                note(text("fix_json"), ToolsUi.bad());
                return;
            }
            mapped = false;
            raw = mode.equals("json");
        }
        rebuildWidgets();
    }

    private boolean canStep() {
        Edit edit = current();
        return edit != null && edit.draft != null && !mapped && !showsJson();
    }

    private void step(boolean redo) {
        if (!canStep()) {
            return;
        }
        commitEditing();
        Edit edit = current();
        EditHistory.Step step = redo ? edit.history.redo() : edit.history.undo();
        if (step != null) {
            edit.draft = JsonParser.parseString(step.table()).getAsJsonObject();
            edit.part = step.pool();
            edit.touched();
            forgetRefusal();
            choice = null;
        }
    }

    private void revert() {
        commitEditing();
        Edit edit = current();
        if (edit.rawText != null && !edit.settle()) {
            // Undo can't bring back JSON that doesn't read.
            unlessKept(() -> revert(edit));
            return;
        }
        revert(edit);
    }

    /** Asks before the open file's unsaved changes are dropped for good. */
    private void unlessKept(Runnable drop) {
        minecraft.setScreen(new ConfirmScreen(yes -> {
            minecraft.setScreen(this);
            if (yes) {
                drop.run();
            }
        }, Component.translatable(PREFIX + "lose"), Component.empty()));
    }

    private void revert(Edit edit) {
        edit.rawText = null;
        edit.draft = parse(edit.key.kind(), edit.view.original());
        if (edit.draft == null) {
            edit.rawText = edit.view.original();
        }
        edit.part = -1;
        edit.touched();
        if (edit.draft != null) {
            edit.history.changed(edit.draft.toString(), -1, -1);
        }
        note(Component.translatable(PREFIX + "reverted"), ToolsUi.changed());
        rebuildWidgets();
    }

    private void merge() {
        commitEditing();
        Edit edit = current();
        JsonObject base = parse(edit.key.kind(), edit.view.base());
        if (base == null || edit.original == null || !edit.settle()) {
            note(text("no_base"), ToolsUi.changed());
            return;
        }
        JsonMerge.Result result = JsonMerge.merge(base, edit.draft, edit.original);
        edit.draft = result.merged().getAsJsonObject();
        changed();
        note(switch (result.conflicts()) {
            case 0 -> text("merged");
            case 1 -> text("merged_conflict");
            default -> text("merged_conflicts", result.conflicts());
        }, result.conflicts() == 0 ? ToolsUi.good() : ToolsUi.changed());
        rebuildWidgets();
    }

    /** Saves every changed file, one after another, and stops at the first the game can't use, showing it. */
    private void save() {
        commitEditing();
        if (saving) {
            return;
        }
        List<Edit> changed = new ArrayList<>(edits.values().stream().filter(edit -> edit.dirty).toList());
        if (changed.isEmpty()) {
            note(Component.translatable(PREFIX + "nothing"), ToolsUi.changed());
            return;
        }
        changed.sort(Comparator.comparingInt(edit -> SAVE_ORDER.indexOf(edit.key.kind())));
        saving = true;
        busyFor = 0;
        saveNext(changed, 0, 0, changed.stream().anyMatch(edit -> !edit.key.kind().reloads()));
    }

    /**
     * Saves the first of the files left. One that names a file still to be saved goes to the back of the
     * queue; {@code putBack} counts those since the last that saved, so it ends when none left can be.
     */
    private void saveNext(List<Edit> left, int done, int putBack, boolean reopen) {
        Edit edit = left.get(0);
        String json = edit.json();
        PackToolsRequests.saveFile(edit.key.kind(), edit.key.id(), json, edit.view).thenAccept(reply -> {
            busyFor = 0;
            boolean saved = says(reply.message(), "files.saved", "files.saved_biomes");
            if (!saved && says(reply.message(), "files.missing") && putBack + 1 < left.size()) {
                left.add(left.remove(0));
                saveNext(left, done, putBack + 1, reopen);
                return;
            }
            if (!saved) {
                if (says(reply.message(), "files.changed_since")) {
                    // Saving again replaces the newer one, now the player knows of it.
                    fetch(edit, false).thenRun(() -> saving = false);
                } else {
                    saving = false;
                }
                mapped = false;
                if (minecraft.screen == this) {
                    pick(edit.key, edit.part);
                }
                note(reply.message(), ToolsUi.bad());
                list();
                return;
            }
            // Something typed while it was being saved is still unsaved.
            edit.dirty = !json.equals(edit.json());
            CompletableFuture<Void> fetched = fetch(edit, false);
            left.remove(0);
            if (!left.isEmpty()) {
                saveNext(left, done + 1, 0, reopen);
                return;
            }
            // Not before the file is back, as the next save says which version it was made from.
            fetched.thenRun(() -> saving = false);
            note(done == 0 ? reply.message() : Component.translatable(PREFIX + (reopen ? "saved_all" : "saved_all_reload"), done + 1), ToolsUi.good());
            list();
        });
    }

    private static boolean says(Component reply, String... keys) {
        if (reply != null && reply.getContents() instanceof TranslatableContents contents) {
            for (String key : keys) {
                if (contents.getKey().endsWith(key)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void fileAction(int action) {
        commitEditing();
        Edit edit = current();
        if (action == JesNetwork.ACTION_COPY && unsavedFiles() > 0) {
            // The copy is of the saved file, and changes the structure's own file.
            note(Component.translatable(PREFIX + "save_first"), ToolsUi.changed());
            return;
        }
        if (action == JesNetwork.ACTION_REMOVE && edit.dirty) {
            unlessKept(() -> send(edit, action));
            return;
        }
        send(edit, action);
    }

    private void send(Edit edit, int action) {
        copying = action == JesNetwork.ACTION_COPY;
        busyFor = 0;
        PackToolsRequests.fileAction(edit.key.kind(), edit.key.id(), structure, action).thenAccept(reply -> {
            copying = false;
            boolean done = says(reply.message(), "files.copied", "files.removed", "override.removed", "override.kept");
            if (action == JesNetwork.ACTION_COPY && says(reply.message(), "files.copied")) {
                edits.clear();
                ResourceLocation copy = StructureFileList.copyId(structure, edit.key.id());
                openFile(edit.key.kind(), copy.toString());
            } else if (action == JesNetwork.ACTION_REMOVE) {
                fetch(edit, done);
            } else {
                fetch(edit, false);
            }
            note(reply.message(), done ? ToolsUi.good() : ToolsUi.bad());
            list();
        });
    }

    private void showChanges() {
        commitEditing();
        Edit edit = current();
        Nav.remember();
        minecraft.setScreen(new DiffScreen(this, edit.key.id().toString(), edit.original == null ? edit.view.original() : PRETTY.toJson(edit.original), edit.json(), false));
    }

    @Override
    public void tick() {
        super.tick();
        // A server with an older JES doesn't know the question, so it never answers.
        if (rows == null && loadProblem == null && ++waited > NO_REPLY_TICKS) {
            loadProblem = Component.translatable(PREFIX + "no_reply");
        }
        // While the server reads the structure's pools, there may be more to list.
        if (rows != null && !scanned && ++sinceListed >= RELIST_TICKS) {
            sinceListed = 0;
            list();
        }
        if ((saving || copying) && ++busyFor > NO_REPLY_TICKS) {
            saving = false;
            copying = false;
            note(Component.translatable(PREFIX + "no_reply"), ToolsUi.bad());
        }
        Edit edit = current();
        if (undoButton != null && redoButton != null) {
            undoButton.active = canStep() && edit.history.canUndo();
            redoButton.active = canStep() && edit.history.canRedo();
        }
        if (saveButton != null) {
            saveButton.active = !saving && (editingId != null || unsavedFiles() > 0);
        }
        if (rawBox != null) {
            //? if <1.21 {
            rawBox.tick();
            //?}
        }
        if (inline != null) {
            //? if <1.21 {
            inline.tick();
            //?}
        }
    }

    // ------------------------------------------------------------------ keys and the mouse

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (copying && key != InputConstants.KEY_ESCAPE) {
            return true;
        }
        boolean enter = key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_TAB;
        if (key == InputConstants.KEY_ESCAPE) {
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
            if (highlighted != null && enter) {
                pickSuggestion(highlighted);
                return true;
            }
        }
        if (editingId != null && enter) {
            commitEditing();
            return true;
        }
        if (hasControlDown() && canStep()) {
            if (key == InputConstants.KEY_Y || key == InputConstants.KEY_Z) {
                step(key == InputConstants.KEY_Y || hasShiftDown());
                return true;
            }
        }
        if (key == InputConstants.KEY_S && hasControlDown()) {
            save();
            return true;
        }
        return navBar.keyPressed(key, modifiers) || super.keyPressed(key, scan, modifiers);
    }

    @Override
    NarrationSupplier narrationAt(double mouseX, double mouseY) {
        NarrationSupplier bar = navBar.narrationAt(mouseX, mouseY);
        if (bar != null) {
            return bar;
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
        if (copying) {
            return true;
        }
        // Before the bar, which asks whether anything's unsaved as it leaves.
        boolean typing = inline != null && inline.isMouseOver(mouseX, mouseY) || suggestions != null && suggestions.contains(mouseX, mouseY);
        if (editingId != null && (!typing || button > InputConstants.MOUSE_BUTTON_MIDDLE)) {
            commitEditing();
        }
        if (navBar.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (choice != null) {
            heldBar = choice.grabBar(mouseX, mouseY);
            if (heldBar == null) {
                Choice open = choice;
                choice = null;
                open.click(mouseX, mouseY);
            }
            return true;
        }
        if (editingId != null && suggestions != null && suggestions.contains(mouseX, mouseY)) {
            heldBar = suggestions.grabBar(mouseX, mouseY);
            LootOptions.Option clicked = heldBar != null ? null : suggestions.at(mouseX, mouseY);
            if (clicked != null) {
                pickSuggestion(clicked);
            }
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT) {
            heldBar = rawBar == null ? null : rawBar.grab(mouseX, mouseY);
            if (heldBar != null || ui.click(mouseX, mouseY) || mapped && map.press(mouseX, mouseY)) {
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (heldBar != null) {
            heldBar.dragTo(mouseY);
            return true;
        }
        return mapped && map.drag(dx, dy) || ui.drag(mouseY) || super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (heldBar != null) {
            heldBar.letGo();
            heldBar = null;
            return true;
        }
        map.release();
        ui.release();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (choice != null) {
            choice.scroll(delta);
            return true;
        }
        if (editingId != null && suggestions != null && suggestions.contains(mouseX, mouseY)) {
            suggestions.scroll(delta);
            return true;
        }
        if (rawBar != null && rawBar.wheel(mouseX, mouseY, delta)) {
            return true;
        }
        if (mapped) {
            return map.scroll(mouseX, mouseY, delta, hasShiftDown()) || listScroll.scroll(mouseX, mouseY, delta);
        }
        if (listScroll.scroll(mouseX, mouseY, delta) || rawBar == null && sideScroll.scroll(mouseX, mouseY, delta)) {
            return true;
        }
        if (rawBar == null && formScroll.scroll(mouseX, mouseY, delta)) {
            commitEditing();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
        commitEditing();
        if (!unsaved()) {
            minecraft.setScreen(parent);
            return;
        }
        minecraft.setScreen(new ConfirmScreen(leave -> minecraft.setScreen(leave ? parent : this), text("unsaved.title"), Component.empty()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ back and forward

    /** The editor's place in the Back and Forward history: which structure's files. */
    private record EditorLayer(ResourceLocation structure) implements Nav.Layer {
        @Override
        public Object key() {
            return List.of("structure_editor", structure);
        }

        @Override
        public Component label() {
            return Component.translatable("screen.justenoughstructures.nav.editor", StructureNames.structure(structure));
        }

        @Override
        public Screen open(Screen below) {
            return new StructureEditorScreen(below, structure);
        }
    }

    // ------------------------------------------------------------------ test hooks for the scripted scenarios

    public boolean loaded() {
        return rows != null && current() != null && current().view != null && (!mapped || links != null);
    }

    /** Whether every pool the structure reaches is listed. */
    public boolean allListed() {
        return rows != null && scanned;
    }

    /** Opens a file, and one of its pieces or processors, or -1 for the file itself. */
    public void pickFile(StructureFiles.Kind kind, String id, int part) {
        mapped = false;
        openFile(kind, id);
        current().part = part;
    }

    /** Shows the form, the JSON or the map, by the names of their buttons. */
    public void showView(String mode) {
        show(mode);
    }

    /** Changes a setting of the open file, as if typed in its field. */
    public void setValue(String path, String json) {
        JsonPaths.set(draft(), path, JsonParser.parseString(json));
        changed();
    }

    public String value(String path) {
        return String.valueOf(JsonPaths.get(draft(), path));
    }

    public void saveNow() {
        save();
    }

    public void undoNow() {
        step(false);
    }

    /** The lang key of the message in the bar, or nothing. */
    public String said() {
        return message != null && message.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }

    public void changesNow() {
        showChanges();
    }

    public void removeNow() {
        fileAction(JesNetwork.ACTION_REMOVE);
    }

    public void copyNow() {
        fileAction(JesNetwork.ACTION_COPY);
    }

    /** The id of the file that's open. */
    public String openId() {
        return current().key.id().toString();
    }

    @Override
    public Nav.Layer layer() {
        return new EditorLayer(structure);
    }

    @Override
    public Screen below() {
        return parent;
    }

    @Override
    public boolean unsaved() {
        return unsavedFiles() > 0;
    }

    @Override
    public void discard() {
        edits.values().forEach(edit -> edit.dirty = false);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        backdrop(g);
        Gui.panel(g, PAD, TOP, width - PAD * 2, height - TOP - PAD);
        boolean overlay = choice != null;
        int mx = overlay ? -1 : mouseX;
        int my = overlay ? -1 : mouseY;
        ui.begin(mx, my);
        fieldRects.clear();
        header(g);
        Edit edit = current();
        Component problem = loadProblem != null ? loadProblem : edit == null ? null : edit.problem;
        if (problem != null) {
            Gui.wrapped(g, font, problem, formX, contentTop + 4, formW, ToolsUi.bad());
        } else if (edit == null || edit.view == null) {
            Gui.wrapped(g, font, Component.translatable(PREFIX + "loading"), formX, contentTop + 4, formW, Gui.labelSoft());
        }
        renderList(g);
        if (mapped && problem == null) {
            if (links == null) {
                Gui.wrapped(g, font, Component.translatable(PREFIX + "map_loading"), formX, contentTop + 4, formW, Gui.labelSoft());
            } else {
                map.render(g, ui, look, formX, contentTop, width - PAD - 6 - inset - formX, contentBottom - contentTop);
            }
        } else if (problem == null && edit != null && edit.view != null && rawBar == null && edit.draft != null) {
            int top = formScroll.begin(g, ui, formX, contentTop, formW, contentBottom - contentTop);
            int end = form.render(g, formX, top, formScroll.width(), edit.part);
            formScroll.end(g, ui, end - top + 4);
            if (sideW > 0) {
                renderSide(g, edit);
            }
        }
        followField();
        if (rawBar != null) {
            rawBar.render(g, mx, my, partialTick);
        }
        super.render(g, mx, my, partialTick);
        if (choice != null) {
            coverClipped();
            Gui.push(g);
            Gui.lift(g, 400);
            choice.render(g, mouseX, mouseY);
            Gui.pop(g);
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
        if (!overlay && ui.tooltip() != null) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            ui.tooltip().forEach(line -> lines.addAll(font.split(line, 260)));
            g.renderTooltip(font, lines, mouseX, mouseY);
        } else {
            clippedTooltip(g, mouseX, mouseY);
        }
        Gui.pop(g);
    }

    /** Keeps the text box over its field as the form scrolls, and hides it once the field is out of view. */
    private void followField() {
        if (editingId == null || inline == null) {
            return;
        }
        int[] rect = fieldRects.get(editingId);
        if (rect == null || rect[1] < contentTop || rect[1] + StructureForm.FIELD > contentBottom) {
            commitEditing();
            return;
        }
        place(inline, rect);
    }

    /** The title, the picked file's id, and the bar saying how it stands. */
    private void header(GuiGraphics g) {
        int textX = PAD + 8 + inset;
        int right = width - PAD - 8 - inset;
        long unsaved = unsavedFiles();
        String mark = unsaved == 0 ? "" : unsaved == 1 ? text("unsaved").getString() : Component.translatable(PREFIX + "unsaved", unsaved).getString();
        int markRoom = Gui.fineWidth(font, mark) + 8;
        String shown = Gui.clip(font, title.getString(), right - textX - markRoom);
        Gui.drawClipped(g, font, title.getString(), textX, TOP + 6, right - textX - markRoom, Gui.label(), false);
        Gui.fine(g, font, mark, textX + font.width(shown) + 8, TOP + 7, ToolsUi.changed());
        Gui.fineClipped(g, font, picked.id().toString(), textX, TOP + 17, right - textX, Gui.labelSoft());

        Edit edit = current();
        if (edit == null || edit.view == null) {
            return;
        }
        int barY = TOP + 30;
        StructureFileList.Row row = row();
        LootOverrides.Status status = edit.view.status();
        boolean fresh = edit.view.original() == null && edit.view.current() == null;
        int kind = fresh ? ToolsUi.STATUS_NEW : ToolsSection.statusKind(status);
        Component said = message != null ? message
                : fresh ? Component.translatable(PREFIX + "status.new")
                : row != null && row.reopen() ? Component.translatable(PREFIX + "status.reopen")
                : status == LootOverrides.Status.ACTIVE && edit.view.original() == null ? Component.translatable(PREFIX + "status.own")
                : Component.translatable(PREFIX + "status." + status.name().toLowerCase(java.util.Locale.ROOT));
        int colour = message != null ? messageColour : ToolsUi.statusColours(kind)[1];
        g.fill(PAD + 6 + inset, barY, width - PAD - 6 - inset, barY + 13, ToolsUi.statusColours(message == null ? kind : messageColour == ToolsUi.bad() ? ToolsUi.STATUS_BAD
                : messageColour == ToolsUi.good() ? ToolsUi.STATUS_GOOD : ToolsUi.STATUS_CHANGED)[0]);
        int actionsLeft = right;
        List<OverrideChoices> choices = message != null ? List.of() : OverrideChoices.of(status);
        if (choices.isEmpty() && edit.view.original() != null && (edit.dirty || status != LootOverrides.Status.NONE)) {
            choices = List.of(OverrideChoices.SEE_CHANGES);
        }
        for (int i = choices.size() - 1; i >= 0; i--) {
            OverrideChoices choice = choices.get(i);
            Component label = choice.label();
            actionsLeft -= ui.buttonWidth(label);
            Runnable action = switch (choice) {
                case USE_MODS -> () -> fileAction(JesNetwork.ACTION_REMOVE);
                case KEEP -> () -> fileAction(JesNetwork.ACTION_KEEP);
                case MERGE -> this::merge;
                case SEE_CHANGES -> this::showChanges;
            };
            ui.button(g, label, actionsLeft, barY, ui.buttonWidth(label), 13, true, action);
            actionsLeft -= 2;
        }
        String text = Gui.clip(font, said.getString(), actionsLeft - textX - 6);
        g.drawString(font, text, textX, barY + 3, colour, false);
        if (!text.equals(said.getString())) {
            ui.tooltip(textX, barY, actionsLeft - textX, 13, said);
        }
    }

    // ------------------------------------------------------------------ the list of files

    private void renderList(GuiGraphics g) {
        Gui.inset(g, listX, contentTop, listW, contentBottom - contentTop, Gui.Tone.PANEL);
        int top = listScroll.begin(g, ui, listX + 1, contentTop + 1, listW - 2, contentBottom - contentTop - 2);
        int w = listScroll.width();
        int x = listX + 1;
        int y = top;
        if (rows == null) {
            Gui.fine(g, font, Component.translatable(PREFIX + "loading").getString(), x + 4, y + 4, Gui.labelSoft());
            listScroll.end(g, ui, ROW);
            return;
        }
        List<StructureFileList.Row> all = allRows();
        for (StructureFiles.Kind kind : List.of(StructureFiles.Kind.STRUCTURE, StructureFiles.Kind.BIOMES, StructureFiles.Kind.SET)) {
            List<StructureFileList.Row> these = all.stream().filter(row -> row.kind() == kind).toList();
            for (StructureFileList.Row row : these) {
                // More than one of these is told apart by its id.
                String name = Component.translatable(PREFIX + "kind." + kind.key()).getString();
                y = fileRow(g, x, y, w, row, these.size() > 1 ? name + ": " + shortName(row) : name);
            }
        }
        for (StructureFiles.Kind kind : List.of(StructureFiles.Kind.POOL, StructureFiles.Kind.PROCESSORS)) {
            List<StructureFileList.Row> these = all.stream().filter(row -> row.kind() == kind).toList();
            if (these.isEmpty()) {
                continue;
            }
            Gui.fine(g, font, Component.translatable(PREFIX + "kind." + kind.key()).getString(), x + 4, y + 5, Gui.labelSoft());
            y += Gui.fineLine(font) + 7;
            for (StructureFileList.Row row : these) {
                y = fileRow(g, x, y, w, row, shortName(row));
                if (!mapped && key(row).equals(picked)) {
                    y = parts(g, x, y, w);
                }
            }
        }
        if (!scanned) {
            y = Gui.fineWrapped(g, font, Component.translatable(PREFIX + "not_scanned"), x + 4, y + 5, w - 8, Gui.labelSoft()) + 4;
        }
        listScroll.end(g, ui, y - top);
    }

    /**
     * A file's name in the list: the last part of its id, with the mod's when it isn't the structure's own.
     * One of the same name as another, like a zombie village's houses, has its folder's name in front.
     */
    private String shortName(StructureFileList.Row row) {
        String path = row.id().getPath();
        int own = path.indexOf(StructureFileList.OWN_COPY);
        if (own >= 0) {
            path = path.substring(own + StructureFileList.OWN_COPY.length());
        }
        int last = path.lastIndexOf('/');
        String name = path.substring(last + 1);
        String ending = "/" + name;
        if (last > 0 && allRows().stream().anyMatch(other -> other.kind() == row.kind() && !other.id().equals(row.id()) && other.id().getPath().endsWith(ending)
                && !other.id().getPath().contains(StructureFileList.OWN_COPY) && own < 0)) {
            name = path.substring(path.lastIndexOf('/', last - 1) + 1).replace('/', '_');
        }
        String shown = StructureNames.pretty(name);
        if (own >= 0) {
            shown = Component.translatable(PREFIX + "own_copy", shown).getString();
        }
        String mod = row.id().getNamespace();
        return mod.equals(structure.getNamespace()) ? shown : shown + " (" + StructureNames.mod(mod) + ")";
    }

    private int fileRow(GuiGraphics g, int x, int y, int w, StructureFileList.Row row, String name) {
        Key key = key(row);
        Edit edit = edits.get(key);
        boolean selected = !mapped && key.equals(picked) && (edit == null || edit.part < 0);
        rowBack(g, x, y, w, ROW, selected, () -> {
            mapped = false;
            pick(key, -1);
        }, name);
        Gui.smallItem(g, icon(row.kind()), x + 3, y + 3);
        int right = x + w - 3;
        if (row.users().size() > 1) {
            String shared = "×" + row.users().size();
            right -= Gui.fineWidth(font, shared);
            Gui.fine(g, font, shared, right, y + 6, selected ? 0xFFD0D0D0 : Gui.labelSoft());
            ui.tooltip(right - 2, y, x + w - right, ROW, Component.translatable(PREFIX + "used_by", row.users().size()));
            right -= 4;
        }
        ResourceLocation badge = row.status() == LootOverrides.Status.BROKEN ? Icons.EDITED_BROKEN
                : row.status() == LootOverrides.Status.ORIGINAL_CHANGED || row.status() == LootOverrides.Status.ORIGINAL_MISSING ? Icons.EDITED_CHANGED
                : row.reopen() ? Icons.AFTER_RELOAD : row.status() == LootOverrides.Status.ACTIVE ? Icons.EDITED : null;
        if (badge != null) {
            right -= Icons.SMALL;
            Gui.icon(g, badge, right, y + 4, Icons.SMALL);
            ui.tooltip(right, y, Icons.SMALL, ROW, Component.translatable(PREFIX + (row.reopen() ? "status.reopen"
                    : "status." + row.status().name().toLowerCase(java.util.Locale.ROOT))));
            right -= 3;
        }
        if (edit != null && edit.dirty) {
            right -= 5;
            g.fill(right, y + 7, right + 4, y + 11, ToolsUi.changed());
            ui.tooltip(right - 1, y, 6, ROW, text("unsaved"));
            right -= 3;
        }
        Gui.drawClipped(g, font, name, x + 18, y + 5, right - x - 20, selected ? 0xFFFFFFFF : Gui.label(), selected);
        return y + ROW;
    }

    private final StructureMap.Look look = new StructureMap.Look() {
        @Override
        public String name(StructureFileList.Row row) {
            return row.kind() == StructureFiles.Kind.STRUCTURE ? StructureNames.structure(row.id()) : shortName(row);
        }

        @Override
        public ItemStack icon(StructureFileList.Row row) {
            return StructureEditorScreen.icon(row.kind());
        }

        @Override
        public boolean changed(StructureFileList.Row row) {
            Edit edit = edits.get(key(row));
            return row.status() != LootOverrides.Status.NONE || edit != null && edit.dirty;
        }

        @Override
        public void open(StructureFileList.Row row) {
            mapped = false;
            pick(key(row), -1);
        }
    };

    private static ItemStack icon(StructureFiles.Kind kind) {
        return switch (kind) {
            case STRUCTURE -> STRUCTURE_ICON;
            case BIOMES -> BIOMES_ICON;
            case SET -> SET_ICON;
            case POOL -> POOL_ICON;
            case PROCESSORS -> PROCESSORS_ICON;
        };
    }

    private void rowBack(GuiGraphics g, int x, int y, int w, int h, boolean selected, Runnable action, String name) {
        if (selected) {
            g.fill(x, y, x + w, y + h, Gui.rowSelected());
        } else if (ui.hovered(x, y, w, h)) {
            g.fill(x, y, x + w, y + h, Gui.rowHover());
        }
        ui.row(x, y, w, h, action, Component.literal(name));
    }

    /** The picked pool's pieces, or the picked list's processors, under it. */
    private int parts(GuiGraphics g, int x, int y, int w) {
        Edit edit = current();
        if (edit == null || edit.draft == null) {
            return y;
        }
        boolean pool = picked.kind() == StructureFiles.Kind.POOL;
        JsonArray items = JsonPaths.array(edit.draft, pool ? "elements" : "processors");
        int h = Gui.fineLine(font) + 5;
        for (int i = 0; items != null && i < items.size(); i++) {
            int index = i;
            String name = pool ? StructureForm.pieceName(JsonPaths.get(items.get(i), "element")) : StructureForm.processorName(items.get(i));
            boolean selected = edit.part == i;
            rowBack(g, x, y, w, h, selected, () -> pick(picked, index), name);
            String percent = pool ? StructureForm.percent(StructureForm.share(items, i)) : "";
            int room = w - 24 - Gui.fineWidth(font, percent) - 6;
            Gui.fineClipped(g, font, name, x + 20, y + 3, room, selected ? 0xFFFFFFFF : Gui.label());
            Gui.fine(g, font, percent, x + w - 3 - Gui.fineWidth(font, percent), y + 3, selected ? 0xFFD0D0D0 : Gui.labelSoft());
            y += h;
        }
        return y + 2;
    }

    // ------------------------------------------------------------------ the right column

    /** A pool's chances, then which structures use the file, with a button to give this one its own copy. */
    private void renderSide(GuiGraphics g, Edit edit) {
        int top = sideScroll.begin(g, ui, sideX, contentTop, sideW, contentBottom - contentTop);
        int w = sideScroll.width();
        int y = top;
        JsonArray elements = picked.kind() == StructureFiles.Kind.POOL ? JsonPaths.array(edit.draft, "elements") : null;
        if (elements != null && !elements.isEmpty()) {
            y = ui.heading(g, Component.translatable(PREFIX + "chances"), sideX, y, w);
            for (int i = 0; i < elements.size(); i++) {
                float share = StructureForm.share(elements, i);
                String percent = StructureForm.percent(share);
                int percentW = Gui.fineWidth(font, percent);
                Gui.fineClipped(g, font, StructureForm.pieceName(JsonPaths.get(elements.get(i), "element")), sideX, y, w - percentW - 6, Gui.label());
                Gui.fine(g, font, percent, sideX + w - percentW, y, Gui.label());
                y += Gui.fineLine(font) + 1;
                g.fill(sideX, y, sideX + w, y + 2, 0xFF8B8B8B);
                g.fill(sideX, y, sideX + Math.round(w * share), y + 2, 0xFF3F8A2E);
                y += 6;
            }
            y += 6;
        }
        StructureFileList.Row row = row();
        if (row != null && !row.users().isEmpty()) {
            y = ui.heading(g, Component.translatable(PREFIX + (row.users().size() == 1 ? "used_here" : "used_by"), row.users().size()), sideX, y, w);
            if (row.users().size() > 1) {
                y = Gui.fineWrapped(g, font, Component.translatable(PREFIX + "shared_hint"), sideX, y, w, Gui.labelSoft()) + 4;
                if (row.copyable()) {
                    Component copy = Component.translatable(PREFIX + "copy");
                    ui.button(g, copy, sideX, y, Math.min(w, ui.buttonWidth(copy)), ToolsUi.BUTTON, true, () -> fileAction(JesNetwork.ACTION_COPY),
                            Component.translatable(PREFIX + "copy_hint"));
                    y += ToolsUi.BUTTON + 5;
                }
            }
            for (ResourceLocation user : row.users()) {
                ToolsSection.Icon.structure(user).draw(g, sideX, y);
                Gui.fineClipped(g, font, StructureNames.structure(user), sideX + 20, y + 5, w - 22, Gui.label());
                y += 18;
            }
        }
        sideScroll.end(g, ui, y - top + 4);
    }
}
