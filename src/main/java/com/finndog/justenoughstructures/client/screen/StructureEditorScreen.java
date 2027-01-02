package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.loot.PoolLinks;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.overrides.FileChecks;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Outcome;
import com.finndog.justenoughstructures.overrides.PoolAliases;
import com.finndog.justenoughstructures.overrides.Standing;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.server.StructureFileList;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.ChatFormatting;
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

/**
 * Edits the files that make up one structure, like {@link LootEditorScreen} edits a loot table. The left
 * column lists them, and beside it is a form for the picked one, its JSON, or a map of them all. Each file
 * keeps its own unsaved changes while others are looked at.
 */
public final class StructureEditorScreen extends JsonFileEditorScreen implements Nav.Page, StructureForm.Host, StructureFilePane.Host {
    private static final int PAD = 6;
    private static final int TOP = NavBar.TOP;
    private static final int MOST_CONTENT = 1100;
    private static final String PREFIX = "screen.justenoughstructures.files.";
    /** With more files than this, there's a box to search them. */
    private static final int MOST_UNSEARCHED = 12;
    private static final int SEARCH_H = 18;
    private static final int RELIST_TICKS = 100;
    private static final int NO_REPLY_TICKS = 600;
    /** What a place in a pool's or processor list's file starts with, for something in one of its pieces or processors. */
    private static final Pattern PART = Pattern.compile("^(?:elements|processors)\\.(\\d+)");

    /** The ways of looking at the files, by the names of their buttons. */
    private enum Mode {
        FORM, JSON, MAP;

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final Screen parent;
    private final ResourceLocation structure;
    private final NavBar navBar = new NavBar(this);
    private final ToolsUi ui;
    private final StructureForm form;
    private final StructureFilePane pane;
    private final StructureMap map;
    private final StructureStatusBar statusBar;
    private final StructureEdits edits = new StructureEdits(new StructureEdits.Store() {
        @Override
        public CompletableFuture<Component> save(StructureEdit edit, String json) {
            return PackToolsRequests.saveFile(edit.key().kind(), edit.key().id(), json, edit.view()).thenApply(reply -> {
                busyFor = 0;
                return reply.message();
            });
        }

        @Override
        public CompletableFuture<Void> fetch(StructureEdit edit) {
            return StructureEditorScreen.this.fetch(edit, false);
        }
    });
    /** The structure's files as the server lists them, or null before it has. */
    private List<StructureFileList.Row> rows;
    /** Files opened from another's field that the structure's list doesn't have, like a pool just named in it. */
    private final List<StructureFileList.Row> added = new ArrayList<>();
    private List<StructureFileList.Row> allRows = List.of();
    private StructureFileNames names;
    private boolean scanned = true;
    private StructureEdit.Key picked;
    private Mode mode = Mode.FORM;
    private List<PoolLinks.Link> links;
    /** Whether the server is copying, keeping or removing a file, which can replace what's open, so nothing can be changed meanwhile. */
    private boolean acting;
    /** Counts what's been asked, so a late reply can be told from the newest. */
    private int actions;
    private int listsAsked;
    private int listShown;
    private int busyFor;
    /** The server's reloads as of when the files were last fetched. */
    private int reloads = ClientRequests.reloads();
    private int sinceListed;
    private int waited;
    /** How long the open file, and what links the files on the map, have been waited for. */
    private int fileWaited;
    private int linksWaited;
    private Component loadProblem;
    private StructureStatusBar.Message message;
    private String searched = "";

    private final Map<Mode, Button> modeButtons = new EnumMap<>(Mode.class);
    private Button undoButton;
    private Button redoButton;
    private Button saveButton;
    private Button revertButton;
    private Button deleteButton;
    private EditBox search;
    private MultiLineEditBox rawBox;
    private BoxBar rawBar;
    private HeldBar heldBar;
    private final Scroller formScroll = new Scroller();
    private int contentTop, contentBottom, listX, listW, formX, formW, inset;

    public StructureEditorScreen(Screen parent, ResourceLocation structure) {
        super(Component.translatable("screen.justenoughstructures.editor.title", StructureNames.structure(structure)));
        this.parent = parent;
        this.structure = structure;
        this.ui = new ToolsUi(Minecraft.getInstance().font);
        this.form = new StructureForm(Minecraft.getInstance().font, ui, this);
        this.pane = new StructureFilePane(Minecraft.getInstance().font, ui, this);
        this.map = new StructureMap(Minecraft.getInstance().font);
        this.statusBar = new StructureStatusBar(Minecraft.getInstance().font, ui, new StructureStatusBar.Actions() {
            @Override
            public void file(int action) {
                fileAction(action);
            }

            @Override
            public void copy() {
                StructureEditorScreen.this.copy();
            }

            @Override
            public void merge() {
                StructureEditorScreen.this.merge();
            }

            @Override
            public void showChanges() {
                StructureEditorScreen.this.showChanges();
            }

            @Override
            public void reload() {
                reloadNow();
            }
        });
        this.names = new StructureFileNames(structure, List.of());
        this.picked = ownKey();
        if (PackToolsRequests.lastTools() == null) {
            // The names of the structures to choose from come with what Pack tools shows.
            PackToolsRequests.tools().thenAccept(tools -> LootOptions.forget());
        }
        list();
        edits.open(picked);
    }

    // ------------------------------------------------------------------ the files

    /** Asks for the list of files, again after each save. */
    private void list() {
        boolean withLinks = mode == Mode.MAP && (links == null || !scanned);
        int asked = ++listsAsked;
        PackToolsRequests.files(structure, withLinks).thenAccept(reply -> {
            if (asked < listShown) {
                // The links take longer to find, so a newer list can be here already.
                if (withLinks && reply.files() != null) {
                    links = reply.files().links();
                    layMap();
                }
                return;
            }
            listShown = asked;
            if (reply.problem() != null) {
                loadProblem = reply.problem();
                return;
            }
            loadProblem = null;
            boolean searchable = search != null;
            rows = reply.files().rows();
            scanned = reply.files().scanned();
            added.removeIf(row -> rows.stream().anyMatch(other -> StructureFilePane.key(other).equals(StructureFilePane.key(row))));
            relist();
            LootOptions.forget();
            if (withLinks) {
                links = reply.files().links();
            }
            layMap();
            if (searchable != searchable() && showing() && editingId == null && !typingJson()) {
                rebuildWidgets();
            }
        });
    }

    private void relist() {
        List<StructureFileList.Row> all = new ArrayList<>(rows == null ? List.of() : rows);
        for (StructureFileList.Row row : added) {
            // The server doesn't list it yet, so how it stands is what's known here.
            StructureEdit edit = edits.get(StructureFilePane.key(row));
            boolean known = edit != null && edit.view() != null;
            all.add(new StructureFileList.Row(row.kind(), row.id(), known ? edit.view().status() : row.status(),
                    known ? edit.standing() : row.standing(), false, List.of()));
        }
        allRows = List.copyOf(all);
        names = new StructureFileNames(structure, allRows);
    }

    private boolean searchable() {
        return allRows.size() > MOST_UNSEARCHED;
    }

    private boolean showing() {
        return minecraft != null && minecraft.screen == this;
    }

    private boolean typingJson() {
        return rawBox != null && rawBox.isFocused();
    }

    /** The structure's own file. */
    private StructureEdit.Key ownKey() {
        return new StructureEdit.Key(StructureFiles.Kind.STRUCTURE, structure);
    }

    /** Places the files on the map, once it's open and both what links them and the structure's own file are here. */
    private void layMap() {
        StructureEdit own = edits.get(ownKey());
        JsonObject json = own == null ? null : own.draft();
        if (mode != Mode.MAP || links == null || json == null) {
            return;
        }
        // Where the structure has its own copy of a pool, that's what the ones before it lead to.
        Map<ResourceLocation, ResourceLocation> copies = PoolAliases.direct(json);
        Set<PoolLinks.Link> drawn = new LinkedHashSet<>();
        for (PoolLinks.Link link : links) {
            drawn.add(new PoolLinks.Link(copies.getOrDefault(link.from(), link.from()), link.processors() ? link.to() : copies.getOrDefault(link.to(), link.to()), link.processors()));
        }
        String start = JsonPaths.string(json, "start_pool", "");
        map.lay(allRows, List.copyOf(drawn), start.isEmpty() ? null : ResourceLocation.tryParse(start));
    }

    /** Gets a file from the server. {@code afresh} shows it as it is there, dropping what's typed here. */
    private CompletableFuture<Void> fetch(StructureEdit edit, boolean afresh) {
        return PackToolsRequests.file(edit.key().kind(), edit.key().id()).thenAccept(sent -> take(edit, sent, afresh));
    }

    /** Takes in a file the server sent. */
    private void take(StructureEdit edit, PackToolsCodecs.FileReply sent, boolean afresh) {
        PackToolsCodecs.TableReply reply = sent.file();
        if (reply.problem() != null) {
            edit.failed(reply.problem());
            return;
        }
        boolean first = edit.view() == null;
        if (edit == current() && edit.outdated(reply.view())) {
            // What's being typed counts as changed here, so the file stays as it's shown.
            commitEditing();
        }
        boolean newer = edit.outdated(reply.view());
        edit.loaded(reply.view(), afresh);
        edit.stands(sent.standing());
        if (added.stream().anyMatch(row -> StructureFilePane.key(row).equals(edit.key()))) {
            relist();
        }
        if (edit.key().equals(ownKey())) {
            layMap();
        }
        // After a save there's nothing new to lay out, and doing so would take the text box from whoever is typing.
        if (edit == current() && showing() && (first || afresh || newer)) {
            rebuildWidgets();
        }
    }

    private StructureEdit current() {
        return edits.get(picked);
    }

    /** The open file in the list, or null if it isn't there. */
    private StructureFileList.Row row() {
        return allRows.stream().filter(row -> StructureFilePane.key(row).equals(picked)).findFirst().orElse(null);
    }

    @Override
    public void pick(StructureEdit.Key key, int part) {
        commitEditing();
        StructureEdit before = current();
        if (before != null) {
            before.settle();
        }
        if (!key.equals(picked)) {
            message = null;
            rawBox = null;
            fileWaited = 0;
        }
        if (mode == Mode.MAP) {
            mode = Mode.FORM;
        }
        picked = key;
        edits.open(key).show(part);
        form.reset();
        formScroll.reset();
        rebuildWidgets();
    }

    // ------------------------------------------------------------------ the list's and the map's callbacks

    @Override
    public List<StructureFileList.Row> files() {
        return rows == null ? null : allRows;
    }

    @Override
    public boolean scanned() {
        return scanned;
    }

    @Override
    public StructureFileNames names() {
        return names;
    }

    @Override
    public StructureEdit edit(StructureEdit.Key key) {
        return edits.get(key);
    }

    @Override
    public StructureEdit.Key shown() {
        return mode == Mode.MAP ? null : picked;
    }

    private final StructureMap.Look look = new StructureMap.Look() {
        @Override
        public String name(StructureFileList.Row row) {
            return names.of(row.kind(), row.id());
        }

        @Override
        public StructureEdit edit(StructureFileList.Row row) {
            return edits.get(StructureFilePane.key(row));
        }

        @Override
        public boolean from(StructureFileList.Row row) {
            return StructureFilePane.key(row).equals(picked);
        }

        @Override
        public void open(StructureFileList.Row row) {
            pick(StructureFilePane.key(row), -1);
        }
    };

    // ------------------------------------------------------------------ the form's callbacks

    @Override
    public StructureFiles.Kind kind() {
        return picked.kind();
    }

    @Override
    public JsonObject draft() {
        return current().draft();
    }

    @Override
    public JsonObject original() {
        return current().original();
    }

    @Override
    public void changed() {
        current().changed();
        message = null;
        form.mark(null);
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
        StructureEdit.Key key = new StructureEdit.Key(kind, parsed);
        if (allRows.stream().noneMatch(row -> StructureFilePane.key(row).equals(key))) {
            added.add(new StructureFileList.Row(kind, parsed, LootOverrides.Status.NONE, Standing.NONE, false, List.of()));
            relist();
        }
        pick(key, -1);
    }

    @Override
    public boolean inView(int y, int h) {
        return y + h > contentTop && y < contentBottom;
    }

    @Override
    public boolean reveal(int[] rect) {
        if (rect[1] >= contentTop && rect[1] + rect[3] <= contentBottom) {
            return true;
        }
        int inForm = rect[1] - contentTop + (int) formScroll.offset();
        formScroll.reveal(inForm - 4, inForm + rect[3] + 4);
        return false;
    }

    @Override
    public void refused(Component why) {
        note(why, ToolsUi.bad());
    }

    private void note(Component text, int colour) {
        message = new StructureStatusBar.Message(text, colour, null);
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
        StructureEdit edit = current();
        return mode != Mode.MAP && edit != null && edit.view() != null && (mode == Mode.JSON || edit.draft() == null || edit.typing());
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
        contentTop = TOP + 46;
        contentBottom = height - PAD - 30;
        listX = left;
        listW = Math.max(110, Math.min(230, (right - left) * 28 / 100));
        formX = listX + listW + 6;
        formW = right - formX;
        addToolbar(left, right);
        addSearch();
        inline = addRenderableWidget(new EditBox(font, 0, 0, 40, 9, text("field")));
        inline.setBordered(false);
        inline.setMaxLength(32767);
        inline.visible = false;
        double offset = rawBox != null ? JsonEditBox.offset(rawBox) : 0;
        rawBox = null;
        rawBar = null;
        if (showsJson()) {
            StructureEdit edit = current();
            rawBox = addWidget(JsonEditBox.create(font, formX, contentTop, formW - 8, contentBottom - contentTop, Component.empty(), text("json")));
            rawBar = new BoxBar(rawBox);
            rawBox.setCharacterLimit(Integer.MAX_VALUE);
            rawBox.setValue(edit.json());
            JsonEditBox.scrollTo(rawBox, offset);
            rawBox.setValueListener(typed -> {
                edit.type(typed);
                message = null;
            });
        }
        updateButtons();
    }

    /** A box to search a long list of files by name, above it. */
    private void addSearch() {
        boolean typing = search != null && search.isFocused();
        search = null;
        if (!searchable()) {
            return;
        }
        Component hint = Component.translatable(PREFIX + "search");
        search = addRenderableWidget(new EditBox(font, listX + 5, contentTop + 5, listW - 10, 10, hint));
        search.setBordered(false);
        search.setHint(hint.copy().withStyle(ChatFormatting.DARK_GRAY));
        search.setValue(searched);
        search.setResponder(typed -> {
            if (!typed.equals(searched)) {
                searched = typed;
                pane.scrollToTop();
            }
        });
        if (typing) {
            setFocused(search);
            search.setFocused(true);
        }
    }

    private void addToolbar(int left, int right) {
        int y = height - PAD - 26;
        int x = left;
        modeButtons.clear();
        for (Mode each : Mode.values()) {
            Component label = each == Mode.MAP ? Component.translatable(PREFIX + "map") : text(each.key());
            int w = font.width(label) + 12;
            modeButtons.put(each, addRenderableWidget(Button.builder(label, b -> show(each)).bounds(x, y, w, 20).build()));
            x += w;
        }
        int undoX = x + 4;

        x = right - buttonWidth("back");
        addRenderableWidget(Button.builder(text("back"), b -> onClose()).bounds(x, y, buttonWidth("back"), 20).build());
        x -= buttonWidth("save") + 4;
        saveButton = addRenderableWidget(Button.builder(text("save"), b -> save()).bounds(x, y, buttonWidth("save"), 20)
                .tooltip(Tooltip.create(Component.translatable(PREFIX + "save_hint"))).build());
        undoButton = null;
        redoButton = null;
        revertButton = null;
        deleteButton = null;
        if (mode == Mode.MAP) {
            // The rest are for one file.
            return;
        }
        x -= buttonWidth("revert") + 4;
        revertButton = addRenderableWidget(Button.builder(text("revert"), b -> revert()).bounds(x, y, buttonWidth("revert"), 20)
                .tooltip(Tooltip.create(Component.translatable(PREFIX + "revert_hint"))).build());
        Component delete = Component.translatable(PREFIX + "delete_edit");
        x -= font.width(delete) + 16;
        deleteButton = addRenderableWidget(Button.builder(delete, b -> fileAction(JesNetwork.ACTION_REMOVE)).bounds(x, y, font.width(delete) + 12, 20)
                .tooltip(Tooltip.create(Component.translatable(PREFIX + "remove_hint"))).build());
        if (!showsJson() && x - undoX >= 48) {
            undoButton = addRenderableWidget(new IconButton(undoX, y, Icons.UNDO, tip("undo"), b -> step(false)));
            redoButton = addRenderableWidget(new IconButton(undoX + 24, y, Icons.REDO, tip("redo"), b -> step(true)));
        }
    }

    /** Which buttons can be used now. The view that's open is the one that can't be pressed. */
    private void updateButtons() {
        StructureEdit edit = current();
        boolean loaded = edit != null && edit.view() != null;
        Mode open = showsJson() ? Mode.JSON : mode;
        modeButtons.forEach((each, button) -> button.active = each != open && (loaded || each == Mode.MAP && rows != null));
        saveButton.active = !edits.saving() && (editingId != null || edits.unsaved() > 0);
        if (revertButton != null) {
            revertButton.active = loaded && edit.view().original() != null && !edit.asOriginal();
        }
        if (deleteButton != null) {
            deleteButton.active = loaded && edit.view().status() != LootOverrides.Status.NONE;
        }
        if (undoButton != null) {
            undoButton.active = canStep() && edit.canUndo();
            redoButton.active = canStep() && edit.canRedo();
        }
    }

    private static Component tip(String key) {
        return text(key).copy().append("\n").append(text(key + "_hint"));
    }

    // ------------------------------------------------------------------ actions

    private void show(Mode wanted) {
        commitEditing();
        StructureEdit edit = current();
        boolean readable = edit == null || edit.settle();
        mode = wanted;
        if (wanted == Mode.MAP) {
            links = null;
            linksWaited = 0;
            edits.open(ownKey());
            map.centreOn(row -> StructureFilePane.key(row).equals(picked));
            list();
        } else if (wanted == Mode.FORM && !readable) {
            note(text("fix_json"), ToolsUi.bad());
        }
        rebuildWidgets();
    }

    private boolean canStep() {
        StructureEdit edit = current();
        return edit != null && edit.draft() != null && mode != Mode.MAP && !showsJson();
    }

    private void step(boolean redo) {
        if (!canStep()) {
            return;
        }
        commitEditing();
        if (current().step(redo)) {
            message = null;
            form.mark(null);
            choice = null;
        }
    }

    private void revert() {
        commitEditing();
        if (current().typing() && !current().settle()) {
            // Undo can't bring back JSON that doesn't read.
            unlessKept(this::revertNow);
        } else {
            revertNow();
        }
    }

    private void revertNow() {
        current().revert();
        note(Component.translatable(PREFIX + "reverted"), ToolsUi.changed());
        rebuildWidgets();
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

    private void merge() {
        commitEditing();
        if (!current().settle()) {
            note(text("fix_json"), ToolsUi.bad());
            return;
        }
        int conflicts = current().merge();
        if (conflicts < 0) {
            note(Component.translatable(PREFIX + "no_base"), ToolsUi.changed());
            return;
        }
        note(switch (conflicts) {
            case 0 -> text("merged");
            case 1 -> text("merged_conflict");
            default -> text("merged_conflicts", conflicts);
        }, conflicts == 0 ? ToolsUi.good() : ToolsUi.changed());
        rebuildWidgets();
    }

    private void save() {
        commitEditing();
        if (edits.saving()) {
            return;
        }
        busyFor = 0;
        form.mark(null);
        boolean any = edits.save(new StructureEdits.Saved() {
            @Override
            public void all(int files, Component reply, boolean reopen) {
                note(files == 1 ? reply : Component.translatable(PREFIX + (reopen ? "saved_all" : "saved_all_reload"), files), ToolsUi.good());
                list();
            }

            @Override
            public void refused(StructureEdit edit, Component why, List<StructureEdit> saved) {
                // On top of this, a question or the changes may be open, which stay.
                if (showing() && (mode == Mode.MAP || edit != current())) {
                    pick(edit.key(), edit.part());
                }
                note(saved.isEmpty() ? why : Component.translatable(PREFIX + "saved_some", saved.stream().map(done -> label(done.key())).collect(Collectors.joining(", ")),
                        label(edit.key()), why), ToolsUi.bad());
                showWrong(edit, why);
                list();
            }
        });
        if (!any) {
            note(Component.translatable(PREFIX + "nothing"), ToolsUi.changed());
        }
    }

    /** Opens the piece or processor with what the server won't take, with its field in red, and has the game's own words in the tooltip. */
    private void showWrong(StructureEdit edit, Component why) {
        String game = FileChecks.game(why);
        if (!game.isEmpty()) {
            message = new StructureStatusBar.Message(message.text(), message.colour(), Component.literal(game).withStyle(ChatFormatting.GRAY));
        }
        String path = FileChecks.place(why);
        if (path == null || edit != current() || !showing() || mode != Mode.FORM) {
            return;
        }
        Matcher part = PART.matcher(path);
        int index = part.find() ? Integer.parseInt(part.group(1)) : -1;
        if (index != edit.part()) {
            StructureStatusBar.Message said = message;
            pick(edit.key(), index);
            message = said;
        }
        form.mark(path);
    }

    private String label(StructureEdit.Key file) {
        return StructureFilePane.label(allRows, names, file);
    }

    private void fileAction(int action) {
        commitEditing();
        if (acting || edits.saving()) {
            return;
        }
        StructureEdit edit = current();
        if (action == JesNetwork.ACTION_REMOVE && edit.dirty()) {
            unlessKept(() -> send(edit, action));
        } else {
            send(edit, action);
        }
    }

    /**
     * Gives the structure its own copy of the open file, with what's unsaved in it. The shared file goes back
     * to how it's saved. Other files keep their unsaved changes, and so does the structure's own, which the
     * server has name the copy.
     */
    private void copy() {
        commitEditing();
        if (acting || edits.saving()) {
            return;
        }
        StructureEdit edit = current();
        StructureEdit own = edits.open(ownKey());
        if (!edit.settle() || own.dirty() && !own.settle()) {
            note(text("fix_json"), ToolsUi.bad());
            return;
        }
        acting = true;
        int asked = ++actions;
        busyFor = 0;
        setFocused(null);
        PackToolsRequests.copyFile(edit.key().kind(), edit.key().id(), structure, edit.json()).thenAccept(reply -> {
            boolean waited = acting && asked == actions;
            boolean copied = Outcome.says(reply.message(), "files.copied");
            if (waited) {
                acting = false;
            }
            if (copied) {
                StructureEdit.Key copy = new StructureEdit.Key(edit.key().kind(), StructureFileList.copyId(structure, edit.key().id()));
                edits.close(copy);
                PackToolsRequests.file(ownKey().kind(), structure).thenAccept(sent -> {
                    if (sent.file().view() != null) {
                        own.rebase(sent.file().view());
                        own.stands(sent.standing());
                        layMap();
                    }
                });
                // If it was given up on, more may have been changed since, so that stays.
                fetch(edit, waited);
                if (waited) {
                    openFile(copy.kind(), copy.id().toString());
                }
            }
            if (waited) {
                note(reply.message(), copied ? ToolsUi.good() : ToolsUi.bad());
            }
            list();
        });
    }

    private void send(StructureEdit edit, int action) {
        acting = true;
        int asked = ++actions;
        busyFor = 0;
        // Nor typed: keys and clicks are ignored until the reply.
        setFocused(null);
        PackToolsRequests.fileAction(edit.key().kind(), edit.key().id(), edit.view(), action).thenAccept(reply -> {
            if (!acting || asked != actions) {
                // It was given up on, and more may have been changed since, so that stays.
                fetch(edit, false);
                list();
                return;
            }
            acting = false;
            boolean removed = Outcome.says(reply.message(), "files.removed") || Outcome.says(reply.message(), "override.removed");
            fetch(edit, removed);
            note(reply.message(), removed || Outcome.says(reply.message(), "override.kept") ? ToolsUi.good() : ToolsUi.bad());
            list();
        });
    }

    /** Has the server run /reload, which a saved biome tag waits for. */
    private void reloadNow() {
        PackToolsRequests.reloadServer().thenAccept(reply -> {
            if (reply.message() != null) {
                note(reply.message(), ToolsUi.changed());
            }
        });
    }

    /** After a /reload: asks again how each file stands. One with unsaved changes stays as it is, so a save still tells of a newer one. */
    private void reloaded() {
        message = null;
        for (StructureEdit edit : edits.opened()) {
            PackToolsRequests.file(edit.key().kind(), edit.key().id()).thenAccept(sent -> {
                if (edit.dirty() || edit == current() && editingId != null) {
                    edit.stands(sent.standing());
                } else {
                    take(edit, sent, false);
                }
            });
        }
        list();
    }

    private void showChanges() {
        commitEditing();
        StructureEdit edit = current();
        Nav.remember();
        minecraft.setScreen(new DiffScreen(this, edit.key().id().toString(), edit.originalJson(), edit.json(), false));
    }

    @Override
    public void tick() {
        super.tick();
        if (rows == null && loadProblem == null && ++waited > NO_REPLY_TICKS) {
            loadProblem = Component.translatable(PREFIX + "no_reply");
        }
        StructureEdit open = current();
        if (open != null && open.view() == null && open.problem() == null && ++fileWaited > NO_REPLY_TICKS) {
            open.failed(Component.translatable(PREFIX + "no_reply"));
        }
        if (mode == Mode.MAP && links == null) {
            linksWaited++;
        }
        // While the server reads the structure's pools, there may be more to list.
        if (rows != null && !scanned && ++sinceListed >= RELIST_TICKS) {
            sinceListed = 0;
            list();
        }
        if ((edits.saving() || acting) && ++busyFor > NO_REPLY_TICKS) {
            edits.giveUp();
            acting = false;
            note(Component.translatable(PREFIX + "slow_reply"), ToolsUi.bad());
        }
        // Not while a file is being saved or acted on, as that fetches it too.
        if (reloads != ClientRequests.reloads() && !edits.saving() && !acting) {
            reloads = ClientRequests.reloads();
            reloaded();
        }
        updateButtons();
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
        if (search != null) {
            //? if <1.21 {
            search.tick();
            //?}
        }
    }

    // ------------------------------------------------------------------ keys and the mouse

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (acting && key != InputConstants.KEY_ESCAPE) {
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
        if (hasControlDown() && canStep() && !(search != null && search.isFocused())) {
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
        if (acting) {
            return true;
        }
        boolean inField = editingId != null && inline != null && inline.isMouseOver(mouseX, mouseY);
        boolean typing = inField || suggestions != null && suggestions.contains(mouseX, mouseY);
        if (editingId != null && (!typing || button > InputConstants.MOUSE_BUTTON_MIDDLE)) {
            // Before the bar, which asks whether anything's unsaved as it leaves.
            int removals = form.removals();
            commitEditing();
            if (form.removals() != removals) {
                // An emptied field took its row out of a list, so something else is under the mouse now.
                return true;
            }
        } else if (inField && !(suggestions != null && suggestions.contains(mouseX, mouseY))) {
            // Moves the cursor. The field drawn under the box would start over.
            return super.mouseClicked(mouseX, mouseY, button);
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
            if (heldBar != null || ui.click(mouseX, mouseY) || mode == Mode.MAP && map.press(mouseX, mouseY)) {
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
        return mode == Mode.MAP && map.drag(dx, dy) || ui.drag(mouseY) || super.mouseDragged(mouseX, mouseY, button, dx, dy);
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
        if (pane.scroll(mouseX, mouseY, delta)) {
            return true;
        }
        if (mode == Mode.MAP) {
            return map.scroll(mouseX, mouseY, delta, hasShiftDown());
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
        return rows != null && current() != null && current().view() != null && (mode != Mode.MAP || links != null);
    }

    /** Whether every pool the structure reaches is listed. */
    public boolean allListed() {
        return rows != null && scanned;
    }

    /** Opens a file, and one of its pieces or processors, or -1 for the file itself. */
    public void pickFile(StructureFiles.Kind kind, String id, int part) {
        openFile(kind, id);
        current().show(part);
    }

    /** Shows the form, the JSON or the map, by the names of their buttons. */
    public void showView(String mode) {
        show(Mode.valueOf(mode.toUpperCase(Locale.ROOT)));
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

    /** The middle of a field of the form as last drawn, or null if it isn't shown. */
    public int[] fieldAt(String path) {
        int[] rect = fieldRects.get(path);
        return rect == null ? null : new int[]{rect[0] + rect[2] / 2, rect[1] + rect[3] / 2};
    }

    /** The middle of an option in the open list, or null. */
    public int[] optionAt(String option) {
        return choice == null ? null : choice.centre(option);
    }

    /** The place in the file whose field is outlined in red, or nothing. */
    public String marked() {
        return form.marked() == null ? "" : form.marked();
    }

    /** Whether that outline has been drawn. */
    public boolean outlined() {
        return form.outlined();
    }

    /** The lang key of the message in the bar, or nothing. */
    public String said() {
        return message != null && message.text().getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }

    /** How the open file's edit stands with the game, by its name in {@link Standing.Use}. */
    public String stands() {
        return current().standing().use().name();
    }

    public void changesNow() {
        showChanges();
    }

    public void removeNow() {
        fileAction(JesNetwork.ACTION_REMOVE);
    }

    public void copyNow() {
        copy();
    }

    /** The id of the file that's open. */
    public String openId() {
        return current().key().id().toString();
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
        return edits.unsaved() > 0;
    }

    @Override
    public void discard() {
        edits.discard();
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
        StructureEdit edit = current();
        Component problem = loadProblem != null ? loadProblem : edit == null ? null : edit.problem();
        renderList(g);
        if (problem != null) {
            Gui.wrapped(g, font, problem, formX, contentTop + 4, formW, ToolsUi.bad());
        } else if (edit == null || edit.view() == null) {
            loading(g, "loading");
        } else if (mode == Mode.MAP) {
            if (links == null && linksWaited > NO_REPLY_TICKS) {
                Gui.wrapped(g, font, Component.translatable(PREFIX + "no_reply"), formX, contentTop + 4, formW, ToolsUi.bad());
            } else if (links == null) {
                loading(g, "map_loading");
            } else {
                map.render(g, ui, look, formX, contentTop, formW, contentBottom - contentTop);
            }
        } else if (rawBar == null && edit.draft() != null) {
            int top = formScroll.begin(g, ui, formX, contentTop, formW, contentBottom - contentTop);
            int end = form.render(g, formX, top, formScroll.width(), edit.part());
            formScroll.end(g, ui, end - top + 4);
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

    private void loading(GuiGraphics g, String key) {
        Gui.wrapped(g, font, Component.translatable(PREFIX + key), formX, contentTop + 4, formW, Gui.labelSoft());
    }

    private void renderList(GuiGraphics g) {
        int top = contentTop;
        if (search != null) {
            Gui.searchBox(g, listX, top, listW, SEARCH_H);
            top += SEARCH_H + 2;
        }
        pane.render(g, listX, top, listW, contentBottom - top, search == null ? "" : searched);
    }

    /** The title, the picked file's id, and the bar saying how it stands. */
    private void header(GuiGraphics g) {
        int x = PAD + 8 + inset;
        int right = width - PAD - 8 - inset;
        StructureEdit edit = current();
        boolean mapped = mode == Mode.MAP;
        // The open file's own changes are told in the bar.
        int others = edits.unsaved() - (!mapped && edit != null && edit.dirty() ? 1 : 0);
        String mark = others == 0 ? "" : others == 1 ? Component.translatable(PREFIX + (mapped ? "unsaved_one" : "unsaved_other")).getString()
                : Component.translatable(PREFIX + (mapped ? "unsaved" : "unsaved_others"), others).getString();
        int markRoom = Gui.fineWidth(font, mark) + 8;
        String named = mapped || picked.equals(ownKey()) ? title.getString()
                : Component.translatable(PREFIX + "title", StructureNames.structure(structure), StructureFilePane.label(allRows, names, picked)).getString();
        String shown = Gui.clip(font, named, right - x - markRoom);
        Gui.drawClipped(g, font, named, x, TOP + 6, right - x - markRoom, Gui.label(), false);
        Gui.fine(g, font, mark, x + font.width(shown) + 8, TOP + 7, ToolsUi.changed());
        Gui.fineClipped(g, font, mapped ? Component.translatable(PREFIX + "map_hint").getString() : picked.id().toString(), x, TOP + 17, right - x, Gui.labelSoftSmall());
        if (edit != null && edit.view() != null) {
            statusBar.render(g, edit, mapped, row(), message, x, right, TOP + 30);
        }
    }
}
