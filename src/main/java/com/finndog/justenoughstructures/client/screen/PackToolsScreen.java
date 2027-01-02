package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.EmiHold;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.StructureFileList;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Pack tools: everything a pack maker or server owner changes, in one place. Loot tables, the
 * containers pointed at other tables and spawners given other mobs, which structures players see
 * and what they're told about them. Opened from the browser, which it goes back to.
 */
public final class PackToolsScreen extends BackdropScreen implements Nav.Page {
    private static final int PAD = 6;
    private static final int TOP = NavBar.TOP;
    static final ResourceLocation WRENCH = JustEnoughStructures.id("textures/gui/wrench.png");
    /** How long a message from the server stays in the title row. */
    private static final long MESSAGE_MILLIS = 8000;
    private static final int ASK_AGAIN_TICKS = 100;

    /** The parts of Pack tools, down the left. */
    enum Section {
        OVERVIEW, LOOT, CHESTS, SPAWNERS, STRUCTURES;

        Component label() {
            return Component.translatable("screen.justenoughstructures.tools.section." + name().toLowerCase(Locale.ROOT));
        }

        /** The item drawn small before its name in the menu: vanilla's, so a resource pack restyles it. */
        ItemStack icon() {
            return new ItemStack(switch (this) {
                case OVERVIEW -> Items.BOOK;
                case LOOT -> Items.PAPER;
                case CHESTS -> Items.CHEST;
                case SPAWNERS -> Items.SPAWNER;
                case STRUCTURES -> Items.FILLED_MAP;
            });
        }
    }

    private final Screen parent;
    /** The structure this was opened for, or null. */
    private final ToolsFocus focus;
    private final ToolsUi ui;
    /** Loads the pictures of the structures a section shows, as the browser's list does. */
    private final ThumbnailQueue thumbnails = new ThumbnailQueue();
    /** The structures whose pictures were drawn this frame, to load the next one that isn't loaded. */
    private final List<ResourceLocation> wantedThumbnails = new ArrayList<>();
    private final NavBar navBar = new NavBar(this);
    private final Map<Section, ToolsSection> sections = new EnumMap<>(Section.class);
    private Section section;
    private PackToolsState state;
    private List<StructureCatalog.Entry> catalog = List.of();
    private Component message;
    private boolean messageGood;
    private long messageUntil;
    private int seenReloads = ClientRequests.reloads();
    /** Set when the message is about a /reload that's on its way, so it stays once that's done. */
    private boolean messageOutlastsReload;
    private LootIndex seenIndex = ClientIndex.latestIndex();
    /** Whether another screen has been over this one since it was last shown. */
    private boolean covered;
    private int seenStructures = ClientRequests.structureChanges();
    /** How long ago the state was asked for, while it isn't known yet which structures use some edited file. */
    private int sinceAsked;
    private int contentX, contentY, contentW, contentH;

    PackToolsScreen(Screen parent, Section section, Object selection) {
        this(parent, section, selection, null);
    }

    PackToolsScreen(Screen parent, Section section, Object selection, ToolsFocus focus) {
        super(Component.translatable("screen.justenoughstructures.tools.title"));
        this.parent = parent;
        this.focus = focus;
        this.ui = new ToolsUi(net.minecraft.client.Minecraft.getInstance().font);
        sections.put(Section.OVERVIEW, new ToolsOverview(this));
        sections.put(Section.LOOT, new ToolsLoot(this));
        sections.put(Section.CHESTS, new ToolsChests(this));
        sections.put(Section.SPAWNERS, new ToolsSpawners(this));
        sections.put(Section.STRUCTURES, new ToolsStructures(this));
        this.section = section;
        if (selection != null) {
            sections.get(section).select(selection);
        }
        refresh();
        ClientRequests.catalog().thenAccept(entries -> catalog = entries);
        ClientIndex.index();
    }

    // ------------------------------------------------------------------ what it shows

    /** The last Pack tools state from the server, or null until it arrives. */
    PackToolsState state() {
        return state;
    }

    /** The structure this was opened for, which its tabs offer the tables, chests and spawners of, or null. */
    ToolsFocus focus() {
        return focus;
    }

    /** The structures players can see, as the browser lists them. */
    List<StructureCatalog.Entry> catalog() {
        return catalog;
    }

    /** Asks the server for the current state again, after a change or a /reload. */
    void refresh() {
        PackToolsRequests.tools().thenAccept(fresh -> {
            boolean first = state == null;
            state = fresh;
            sections.values().forEach(ToolsSection::stateChanged);
            // Some sections only add their text boxes once there's something to show.
            if (first && minecraft != null && minecraft.screen == this) {
                rebuildWidgets();
            }
        });
        PackToolsRequests.requestOverrides();
    }

    /** Shows a message about how something went in the title row, for a few seconds. */
    void say(Component text, boolean good) {
        message = text;
        messageGood = good;
        messageUntil = Util.getMillis() + MESSAGE_MILLIS;
    }

    /** Shows the server's reply, then asks for the current state again. */
    void replied(PackToolsRequests.EditReply reply, String goodKeyEnd) {
        if (reply.message() != null) {
            say(reply.message(), JesScreen.replyIs(reply.message(), goodKeyEnd));
        }
        refresh();
    }

    /** Shows the server's reply about something it reloaded for, which the reload doesn't clear. */
    void repliedBeforeReload(PackToolsRequests.EditReply reply, String goodKeyEnd) {
        replied(reply, goodKeyEnd);
        messageOutlastsReload = reply.message() != null;
    }

    boolean waiting(String key) {
        return state != null && state.pending().contains(key);
    }

    Section section() {
        return section;
    }

    // ------------------------------------------------------------------ going places

    /** Shows another section, or another thing in one, as a step Back can return from. */
    void go(Section to, Object selection) {
        Nav.remember();
        current().leaving();
        section = to;
        sections.get(to).select(selection);
        rebuildWidgets();
    }

    /** Selects something in the current section, as a step Back can return from. */
    void pick(Object selection) {
        if (java.util.Objects.equals(selection, current().selection())) {
            return;
        }
        Nav.remember();
        current().leaving();
        current().select(selection);
        rebuildWidgets();
    }

    void toBrowser() {
        Nav.remember();
        current().leaving();
        minecraft.setScreen(parent);
    }

    /** The browser this was opened from, if it was. */
    JesScreen browser() {
        return parent instanceof JesScreen browser ? browser : null;
    }

    /** Opens a structure in the browser, on a tab and with a table selected if given. */
    void showInBrowser(ResourceLocation structure, String table) {
        JesScreen browser = browser();
        if (browser == null) {
            return;
        }
        Nav.remember();
        current().leaving();
        browser.showFromTools(structure, table == null ? InfoPanel.Tab.OVERVIEW : InfoPanel.Tab.LOOT, table);
        minecraft.setScreen(browser);
    }

    /** Opens the layout a container was picked in, with its popup open. */
    void showContainerInBrowser(ToolsChests.ChestRef ref) {
        JesScreen browser = browser();
        if (browser == null || ref.structure() == null) {
            return;
        }
        Nav.remember();
        current().leaving();
        browser.showContainerFromTools(ref);
        minecraft.setScreen(browser);
    }

    /** Back to the browser to click the chest to change. */
    void pickChest() {
        pick(JesScreen.Picking.CHEST);
    }

    /** Back to the browser to click the spawner to change. */
    void pickSpawner() {
        pick(JesScreen.Picking.SPAWNER);
    }

    private void pick(JesScreen.Picking what) {
        JesScreen browser = browser();
        if (browser == null) {
            return;
        }
        Nav.remember();
        current().leaving();
        browser.startPicking(what);
        minecraft.setScreen(browser);
    }

    /** Opens the table picker for a container. It returns here after a pick. */
    void changeChest(ToolsChests.ChestRef ref, String table) {
        ResourceLocation block = ResourceLocation.tryParse(ref.block());
        if (ref.byCode() || block == null) {
            return;
        }
        Nav.remember();
        current().leaving();
        StructureSnapshot.Source source = new StructureSnapshot.Source(ref.template(), ref.templatePos(), block, null);
        minecraft.setScreen(new TablePickerScreen(this, source, table, ref.title()));
    }

    void openEditor(ResourceLocation table, boolean merge) {
        Nav.remember();
        current().leaving();
        LootEditorScreen editor = new LootEditorScreen(this, table, StructureNames.lootTable(table.toString()));
        if (merge) {
            editor.mergeWhenLoaded();
        }
        minecraft.setScreen(editor);
    }

    /** Opens the editor on the files that make up a structure. */
    void editFiles(ResourceLocation structure) {
        Nav.remember();
        current().leaving();
        minecraft.setScreen(new StructureEditorScreen(this, structure));
    }

    /** Opens the editor on one of a structure's files. */
    void editFile(ResourceLocation structure, StructureFiles.Kind kind, ResourceLocation id) {
        Nav.remember();
        current().leaving();
        StructureEditorScreen editor = new StructureEditorScreen(this, structure);
        minecraft.setScreen(editor);
        editor.openFile(kind, id.toString());
    }

    /** Removes the edit of a file no structure uses, which the editor can't be opened on. */
    void removeFile(StructureFileList.Row file) {
        PackToolsRequests.file(file.kind(), file.id()).thenAccept(sent -> {
            if (sent.file().view() == null) {
                say(sent.file().problem(), false);
                return;
            }
            PackToolsRequests.fileAction(file.kind(), file.id(), sent.file().view(), JesNetwork.ACTION_REMOVE).thenAccept(reply -> replied(reply, "removed"));
        });
    }

    /** Opens the editor on a new table, which can be named before it's saved. */
    void newTable() {
        ResourceLocation id = Ids.of(JustEnoughStructures.MOD_ID, "chests/new_table");
        openEditor(id, false);
    }

    /** Opens the editor on a new table that starts as a copy of this one. The original stays unchanged. */
    void copyTable(ResourceLocation table) {
        Set<ResourceLocation> taken = new HashSet<>();
        if (state != null) {
            taken.addAll(state.tables());
            taken.addAll(state.overrides().keySet());
        }
        ResourceLocation id = TableCopy.id(table, taken);
        Nav.remember();
        current().leaving();
        minecraft.setScreen(new LootEditorScreen(this, id, StructureNames.lootTable(id.toString()), null, table));
    }

    /** Opens the diff screen: the mod's table beside the edited one. */
    void showChanges(ResourceLocation table) {
        PackToolsRequests.table(table).thenAccept(reply -> {
            if (reply.view() == null || minecraft.screen != this) {
                if (reply.problem() != null) {
                    say(reply.problem(), false);
                }
                return;
            }
            Nav.remember();
            current().leaving();
            minecraft.setScreen(new DiffScreen(this, StructureNames.lootTable(table.toString()), reply.view().original(), reply.view().current()));
        });
    }

    /** What a choice for an edit whose mod changed its table does, here. */
    Runnable choose(OverrideChoices choice, ResourceLocation table) {
        return switch (choice) {
            case SEE_CHANGES -> () -> showChanges(table);
            case MERGE -> () -> openEditor(table, true);
            case KEEP -> () -> keep(table);
            case USE_MODS -> () -> removeEdit(table);
        };
    }

    void keep(ResourceLocation table) {
        PackToolsRequests.tableAction(table, JesNetwork.ACTION_KEEP).thenAccept(reply -> replied(reply, "override.kept"));
    }

    void removeEdit(ResourceLocation table) {
        PackToolsRequests.tableAction(table, JesNetwork.ACTION_REMOVE).thenAccept(reply -> replied(reply, "override.removed"));
    }

    void undoChest(ResourceLocation template, net.minecraft.core.BlockPos pos) {
        PackToolsRequests.containerAction(template, pos, null).thenAccept(reply -> replied(reply, "container.removed"));
    }

    /**
     * Opens the mob picker for a spawner that is currently {@code block}, making {@code mob}. It
     * returns here after a pick.
     */
    void changeSpawner(ToolsSpawners.SpawnerRef ref, String mob, ResourceLocation block) {
        if (ref.byCode()) {
            return;
        }
        Nav.remember();
        current().leaving();
        minecraft.setScreen(new MobPickerScreen(this, ref.template(), ref.templatePos(), mob, block));
    }

    /**
     * Switches a spawner to {@code block}, the other spawner kind, spawning {@code mob}. With
     * {@code undo}, that matches its template, so the patch is removed instead.
     */
    void switchSpawner(ToolsSpawners.SpawnerRef ref, String mob, ResourceLocation block, boolean undo) {
        if (ref.byCode()) {
            return;
        }
        if (undo) {
            undoSpawner(ref.template(), ref.templatePos());
            return;
        }
        PackToolsRequests.spawnerAction(ref.template(), ref.templatePos(), mob, block).thenAccept(reply -> replied(reply, "spawner.saved"));
    }

    void undoSpawner(ResourceLocation template, net.minecraft.core.BlockPos pos) {
        PackToolsRequests.undoSpawner(template, pos).thenAccept(reply -> replied(reply, "spawner.removed"));
    }

    /** What saved changes wait for, or that none do. */
    private static Component standing(int waiting, int reopening) {
        if (reopening == 0) {
            return Component.translatable(waiting > 0 ? "screen.justenoughstructures.tools.waiting" : "screen.justenoughstructures.tools.applied", waiting);
        }
        return waiting == 0 ? Component.translatable("screen.justenoughstructures.tools.waiting_reopen", reopening)
                : Component.translatable("screen.justenoughstructures.tools.waiting_both", waiting, reopening);
    }

    private void reloadNow() {
        PackToolsRequests.reloadServer().thenAccept(reply -> {
            if (reply.message() != null) {
                say(reply.message(), true);
            }
        });
    }

    private ToolsSection current() {
        return sections.get(section);
    }

    // ------------------------------------------------------------------ screen

    @Override
    protected void init() {
        // Back from the editor or a picker, where something may have changed, so the state is asked for again.
        if (covered) {
            covered = false;
            refresh();
        }
        // On a small screen the menu is only as wide as its names need, leaving the rest to the section.
        int menuW = Math.max(Math.min(110, width / 6), Math.min(96, menuNeeds()));
        int menuX = PAD + 5;
        contentX = menuX + menuW + 9;
        // The page's outline is as far below the top row's buttons as the screen's is above them.
        contentY = TOP + 28;
        // Inside the page's frame, which ends four pixels in from the screen's panel.
        contentW = width - PAD - 9 - contentX;
        contentH = height - PAD - 8 - contentY;
        current().init(contentX, contentY, contentW, contentH);
    }

    /** How wide the menu has to be for every section's name, and its count, to fit beside the icon in its tab. */
    private int menuNeeds() {
        int widest = 0;
        for (Section s : Section.values()) {
            String count = state == null ? "" : sections.get(s).count();
            widest = Math.max(widest, font.width(s.label()) + 22 + (count.isEmpty() ? 0 : Gui.fineWidth(font, count) + 4));
        }
        return widest;
    }

    private void ledgerTab(GuiGraphics g, Section s, int x, int y, int pageX) {
        String count = state == null ? "" : sections.get(s).count();
        ui.ledgerTab(g, s.icon(), s.label(), count, x, y, pageX, s == section, () -> {
            if (s != section) {
                go(s, null);
            }
        });
    }

    /** Lets a section add a text box or other widget. */
    <T extends GuiEventListener & net.minecraft.client.gui.components.Renderable & NarratableEntry> T add(T widget) {
        return addRenderableWidget(widget);
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientRequests.reloads() != seenReloads) {
            seenReloads = ClientRequests.reloads();
            // Changes that were waiting for it are in use now, so a "from the next /reload" message no longer applies.
            if (messageOutlastsReload) {
                messageOutlastsReload = false;
            } else {
                message = null;
            }
            refresh();
        }
        // A new loot index knows which structures use each piece, so Needs a look can group by them.
        if (ClientIndex.latestIndex() != seenIndex) {
            seenIndex = ClientIndex.latestIndex();
            refresh();
        }
        // The server finds out as it reads every structure's pools, which it may do without a new index.
        if (section == Section.OVERVIEW && state != null && state.files().stream().anyMatch(state::mayBeUsed) && ++sinceAsked >= ASK_AGAIN_TICKS) {
            sinceAsked = 0;
            refresh();
        }
        if (ClientRequests.structureChanges() != seenStructures) {
            seenStructures = ClientRequests.structureChanges();
            ClientRequests.catalog().thenAccept(entries -> catalog = entries);
        }
        current().tick();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        backdrop(g);
        Gui.panel(g, PAD, TOP, width - PAD * 2, height - TOP - PAD);
        ui.begin(mouseX, mouseY);
        thumbnails.tick(List.copyOf(wantedThumbnails), false);
        wantedThumbnails.clear();

        // The title row: what this is and any message on the left, what's waiting and the way back on the right.
        int rowY = TOP + 5;
        Gui.blit(g, WRENCH, PAD + 6, rowY - 1, 0, 0, 12, 12, 12, 12);
        g.drawString(font, title, PAD + 22, rowY + 2, ToolsUi.TEXT, false);
        int right = width - PAD - 6;
        Component back = Component.translatable("screen.justenoughstructures.tools.browser");
        right -= ui.backButtonWidth(back);
        ui.backButton(g, back, right, rowY - 1, parent != null, this::toBrowser);
        right -= 6;
        int waiting = state == null ? 0 : state.waiting();
        if (waiting > 0) {
            Component reload = Component.translatable("screen.justenoughstructures.tools.reload");
            right -= ui.buttonWidth(reload);
            ui.button(g, reload, right, rowY - 1, true, this::reloadNow);
            right -= 4;
        }
        int reopening = state == null ? 0 : state.waitingToReopen();
        Component status = standing(waiting, reopening);
        String shown = status.getString();
        if (reopening > 0 && right - Gui.fineWidth(font, shown) < PAD + 26 + font.width(title)) {
            // In a small window just how many, and the rest in the tooltip.
            shown = Component.translatable("screen.justenoughstructures.tools.waiting_short", waiting + reopening).getString();
            ui.tooltip(right - Gui.fineWidth(font, shown), rowY + 1, Gui.fineWidth(font, shown), 10, status);
        }
        right -= Gui.fineWidth(font, shown);
        Gui.fine(g, font, shown, right, rowY + 3, waiting + reopening > 0 ? ToolsUi.changed() : Gui.labelSoft());
        int needs = state == null ? 0 : NeedsLook.count(state);
        String needsText = Component.translatable("screen.justenoughstructures.tools.needs_look_count", needs).getString();
        // Left out where it would run into the title: the Overview lists them too.
        if (needs > 0 && right - Gui.fineWidth(font, needsText) - 8 >= PAD + 26 + font.width(title)) {
            right -= Gui.fineWidth(font, needsText) + 8;
            Gui.fine(g, font, needsText, right, rowY + 3, ToolsUi.changed());
            if (section != Section.OVERVIEW) {
                ui.spot(right, rowY + 1, Gui.fineWidth(font, needsText), 10, () -> go(Section.OVERVIEW, null));
            }
        }
        if (message != null && Util.getMillis() > messageUntil) {
            message = null;
        }
        if (message != null) {
            int x = PAD + 26 + font.width(title);
            String text = Gui.fineClip(font, message.getString(), right - 8 - x);
            Gui.fine(g, font, text, x, rowY + 3, messageGood ? ToolsUi.good() : ToolsUi.bad());
            ui.tooltip(x, rowY, Gui.fineWidth(font, text), 10, message);
        }

        // The sections as ledger tabs down the page's left side, each with a count of what's in it: the
        // others behind the page, then the page, then the open one joined to it.
        int menuX = PAD + 5;
        int menuW = contentX - 9 - menuX;
        int pageX = contentX - 6;
        int y = contentY - 2;
        int openY = y;
        for (Section s : Section.values()) {
            if (s == section) {
                openY = y;
            } else {
                ledgerTab(g, s, menuX, y, pageX);
            }
            y += ToolsUi.LEDGER_TAB + 2;
        }
        int pageY = contentY - 6;
        int pageR = width - PAD - 4;
        int pageB = height - PAD - 4;
        Gui.panel(g, pageX, pageY, pageR - pageX, pageB - pageY);
        ledgerTab(g, section, menuX, openY, pageX);
        // Below the menu, as it holds for every section: for pack makers tired of EMI reloading for each change.
        if (EmiHold.available()) {
            boolean hold = EmiHold.on();
            y += 6 + ui.wrappedCheck(g, Component.translatable("screen.justenoughstructures.tools.emi_hold"), menuX + 2, y + 6, menuW - 2, hold,
                    () -> EmiHold.set(!hold), Component.translatable("screen.justenoughstructures.tools.emi_hold.tooltip"));
            if (EmiHold.behind()) {
                Gui.wrapped(g, font, Component.translatable("screen.justenoughstructures.tools.emi_hold.behind"), menuX + 2, y + 3, menuW - 2, ToolsUi.changed());
            }
        }

        if (state == null) {
            Gui.wrapped(g, font, Component.translatable("screen.justenoughstructures.tools.loading"), contentX, contentY + 2, contentW, Gui.labelSoft());
        } else {
            current().headings.clear();
            current().render(g, ui, contentX, contentY, contentW, contentH, mouseX, mouseY);
        }
        super.render(g, mouseX, mouseY, partialTick);
        current().renderOver(g, ui, mouseX, mouseY);
        navBar.render(g, font, mouseX, mouseY, partialTick);
        List<Component> tip = ui.tooltip();
        Gui.push(g);
        Gui.lift(g, 600);
        if (tip != null) {
            List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
            for (Component line : tip) {
                lines.addAll(font.split(line, 260));
            }
            g.renderTooltip(font, lines, mouseX, mouseY);
        } else {
            clippedTooltip(g, mouseX, mouseY);
        }
        Gui.pop(g);
    }

    // The nav bar, then the screen's widgets, like the sections' text boxes, which narrate themselves,
    // then the controls drawn here: the order a click goes in.
    @Override
    NarrationSupplier narrationAt(double mouseX, double mouseY) {
        NarrationSupplier bar = navBar.narrationAt(mouseX, mouseY);
        if (bar != null || getChildAt(mouseX, mouseY).isPresent()) {
            return bar;
        }
        return ui.narrationAt(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (navBar.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && current().clickFirst(mouseX, mouseY)) {
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && ui.click(mouseX, mouseY)) {
            setFocused(null);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        return ui.drag(mouseY) || super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        ui.release();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return current().scroll(mouseX, mouseY, delta) || super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (navBar.keyPressed(key, modifiers)) {
            return true;
        }
        if (current().keyPressed(key, modifiers)) {
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        current().leaving();
        minecraft.setScreen(parent);
    }

    /** A section draws this structure's picture: it's loaded when it isn't yet, a frame or so later. */
    void wantThumbnail(ResourceLocation id) {
        wantedThumbnails.add(id);
    }

    @Override
    public void removed() {
        // Another screen's opened over this one.
        covered = true;
        thumbnails.close();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ back and forward

    /** Where Pack tools is: a section, what's selected in it, and the structure it was opened for, or null. */
    private record ToolsLayer(Section section, Object selection, ToolsFocus focus) implements Nav.Layer {
        @Override
        public Object key() {
            return Arrays.asList("tools", section, selection, focus == null ? null : focus.structure());
        }

        @Override
        public Component label() {
            return Component.translatable("screen.justenoughstructures.nav.tools", section.label());
        }

        @Override
        public boolean sameScreen(Nav.Layer other) {
            return other instanceof ToolsLayer place && place.focus == focus;
        }

        @Override
        public Screen open(Screen below) {
            return new PackToolsScreen(below, section, selection, focus);
        }
    }

    @Override
    public Nav.Layer layer() {
        return new ToolsLayer(section, current().selection(), focus);
    }

    @Override
    public Screen below() {
        return parent;
    }

    @Override
    public void restore(Nav.Layer layer) {
        if (layer instanceof ToolsLayer place) {
            current().leaving();
            section = place.section();
            sections.get(section).select(place.selection());
            if (minecraft != null && minecraft.screen == this) {
                rebuildWidgets();
            }
        }
    }

    // ------------------------------------------------------------------ test hooks for the scripted scenarios

    public void showSection(String name) {
        Section to = Section.valueOf(name.toUpperCase(Locale.ROOT));
        if (to != section) {
            go(to, null);
        }
    }

    public boolean loaded() {
        return state != null;
    }

    public void startPicking() {
        pickChest();
    }

    /** Types into the shown section's search box. */
    public void typeSearch(String text) {
        ToolsSearch search = current().search();
        if (search == null || !search.type(text)) {
            throw new IllegalStateException("The " + section + " section shows no search box");
        }
    }

    /** What the shown section's search box holds, or null without one. */
    public String searchText() {
        ToolsSearch search = current().search();
        return search == null ? null : search.query();
    }

    /** How many rows the shown section's list showed when last drawn, or -1 without a list. */
    public int listed() {
        return current().listed();
    }

    /** How many rows the shown section's Not edited list showed when last drawn, or -1 when it wasn't shown or was waiting. */
    public int notEdited() {
        return current() instanceof ToolsPatches<?, ?> patches ? patches.notEditedListed() : -1;
    }

    /** The shown section's list headings when last drawn, top to bottom: mods, and any sections above them. */
    public List<String> headings() {
        return List.copyOf(current().headings);
    }

    public void typeNotes(String text) {
        ((ToolsStructures) sections.get(Section.STRUCTURES)).typeNotes(text);
    }

    /** Where the box for a structure's name is, or null while it isn't shown. */
    public int[] nameBox() {
        return ((ToolsStructures) sections.get(Section.STRUCTURES)).nameBoxCentre();
    }

    /** Where a button or link with this label was last drawn, or null. */
    public int[] buttonAt(String label) {
        return ui.centre(label);
    }

    /** A point part of the way down one of the scroll bars last drawn, the first being 0, or null. */
    public int[] scrollBar(int index, float along) {
        return ui.barPoint(index, along);
    }

    /** How far the list with that scroll bar is scrolled, or -1 without one. */
    public double scrolled(int index) {
        return ui.scrolled(index);
    }

    public void pickFor(String name, String selection) {
        Section to = Section.valueOf(name.toUpperCase(Locale.ROOT));
        go(to, sections.get(to).parse(selection));
    }
}
