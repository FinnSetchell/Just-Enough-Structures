package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.client.Thumbnails;
import com.finndog.justenoughstructures.client.render.Highlight;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.client.render.StructureViewport;
import com.mojang.blaze3d.platform.InputConstants;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * A screen for looking over a structure's changes and deciding each one between two sides, such as
 * keep or discard. The changes are listed in tabs by kind, under the piece they're in, as rows of
 * changes that read the same. Everything can be decided at once with the buttons along the bottom, a
 * row with the two buttons on it, and one thing at a time in the tour that clicking a row starts: the
 * camera turns to each of the row's things in turn, as the browser's popups go through blocks. The
 * preview shows the piece in the ways the use offers. Each use says what its things are, what its two
 * sides are called and what deciding does.
 *
 * @param <T> one thing to decide, such as a changed block
 */
abstract class ReviewScreen<T> extends BackdropScreen {
    static final int PAD = 6;
    static final int ROW = 22;
    static final int HEADER = 12;
    private static final int TAB = 25;
    private static final int PICTURE = 16;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFFAAAAAA;
    private static final int ORANGE = 0xFFFFB060;

    /** The kinds of change, each a tab. */
    enum Tab {
        BLOCKS("blocks"), CONTAINERS("containers"), SPAWNERS("spawners"), MOBS("mobs"), REMOVED("removed");

        final String key;

        Tab(String key) {
            this.key = key;
        }

        Component title() {
            return Component.translatable("screen.justenoughstructures.review.tab." + key);
        }

        /** "1 block", "3 chests" and so on. */
        Component count(int count) {
            return Component.translatable("screen.justenoughstructures.review.count." + key + (count == 1 ? ".one" : ""), count);
        }
    }

    /**
     * One side of a thing, as its slot shows it: its item, a smaller item over its corner (a spawner's
     * mob), and the tooltip for it alone.
     */
    record Side(ItemStack icon, ItemStack badge, List<Component> tip) {
        static Side of(ItemStack icon, List<Component> tip) {
            return new Side(icon, ItemStack.EMPTY, tip);
        }

        void draw(GuiGraphics g, int x, int y) {
            g.renderItem(icon, x, y);
            if (!badge.isEmpty()) {
                Gui.push(g);
                Gui.lift(g, 200);
                Gui.smallItem(g, badge, x + 8, y + 8);
                Gui.pop(g);
            }
        }

        /** Draws it in a slot with its top left at x, y, lit under the mouse, with its tooltip alone. Returns the x after the slot. */
        int drawSlot(GuiGraphics g, ToolsUi ui, int x, int y) {
            Gui.slot(g, x, y);
            draw(g, x + 1, y + 1);
            if (ui.hovered(x, y, 18, 18)) {
                g.fill(x + 1, y + 1, x + 17, y + 17, 0x80FFFFFF);
            }
            ui.tooltip(x, y, 18, 18, tip.toArray(Component[]::new));
            ui.row(x, y, 18, 18, null, CommonComponents.joinForNarration(tip.toArray(Component[]::new)));
            return x + 18;
        }
    }

    /**
     * Things that read the same, as one row: of one kind, in one piece. {@code piece} says which piece
     * the preview shows for them, and {@code id} says which row it is when the list comes again.
     */
    record Group<T>(Tab tab, String piece, Component pieceName, Component name, List<T> items, String id) {
        static <T> Group<T> of(Tab tab, String piece, Component pieceName, Component name, List<T> items, String extra) {
            return new Group<>(tab, piece, pieceName, name, List.copyOf(items), tab + "|" + piece + "|" + name.getString() + "|" + extra);
        }
    }

    protected final ToolsUi ui;
    /** The tour popup's buttons, apart from the list's, as the popup sits over the list. */
    private final ToolsUi popupUi;
    protected final StructurePreview preview = new StructurePreview();
    private final PreviewTour tour = new PreviewTour();
    private final ThumbnailQueue thumbnails = new ThumbnailQueue();
    private final Scroller scroller = new Scroller();
    protected List<Group<T>> groups = List.of();
    /** What each thing is decided as, by its {@link #key}: true for the first side. A thing not in it has its {@link #defaultSide}. */
    private final Map<Object, Boolean> chosen = new HashMap<>();
    private Tab tab;
    /** The piece the preview shows, or null. */
    private String shownPiece;
    private boolean waiting;
    private List<SnapshotView> views = List.of();
    private int view;
    /** The row the tour goes through, or null; the popup shows its thing at {@link #tourIndex}. */
    private Group<T> tourGroup;
    private int tourIndex;
    private ReviewPopup popup;
    private boolean pressedInPreview;
    /** Why the last thing asked of the server wasn't done, shown over the preview, or null. */
    protected Component notice;
    private final List<Button> viewButtons = new ArrayList<>();
    /** The preview's bottom edge: above the view buttons when they have a row of their own. */
    private int previewBottom;
    /** The middle of each row drawn last frame, in list order. Read by the scripted scenarios to click one. */
    private final List<int[]> rowSpots = new ArrayList<>();
    /** The line under each row's name drawn last frame, and each tab's count, also for the scenarios. */
    private final List<String> rowLines = new ArrayList<>();
    private final Map<Tab, String> tabCounts = new EnumMap<>(Tab.class);

    protected ReviewScreen(Component title) {
        super(title);
        this.ui = new ToolsUi(net.minecraft.client.Minecraft.getInstance().font);
        this.popupUi = new ToolsUi(net.minecraft.client.Minecraft.getInstance().font);
    }

    // ------------------------------------------------------------------ what each use says

    /** The rows, worked out again from the use's own data. */
    protected abstract List<Group<T>> makeGroups();

    /** The rows, with the palette added to a piece's name where two palettes of it would read the same. */
    private static <T> List<Group<T>> withPalettes(List<Group<T>> made) {
        Map<String, Set<String>> pieces = new HashMap<>();
        made.forEach(group -> pieces.computeIfAbsent(group.pieceName().getString(), name -> new HashSet<>()).add(group.piece()));
        List<Group<T>> out = new ArrayList<>();
        for (Group<T> group : made) {
            int hash = group.piece().lastIndexOf('#');
            Component name = pieces.get(group.pieceName().getString()).size() > 1 && hash >= 0
                    ? Component.translatable("screen.justenoughstructures.review.piece_palette", group.pieceName(), group.piece().substring(hash + 1))
                    : group.pieceName();
            out.add(new Group<>(group.tab(), group.piece(), name, group.name(), group.items(), group.id()));
        }
        return out;
    }

    /** What a thing's choice is kept by, which stays the same when the list comes again. */
    protected abstract Object key(T item);

    /** A side's name on its buttons: Keep, Discard, Mine, The mod's. */
    protected abstract Component sideName(boolean first);

    /** The bottom button that decides everything for a side. */
    protected abstract Component allName(boolean first);

    /** What a thing is decided as until it's decided: true for the first side, false for the second, null for neither. */
    protected abstract Boolean defaultSide(T item);

    /** Why a side can't be had for a thing, or null when it can. */
    protected abstract Component refusal(T item, boolean first);

    /** A thing as it was ({@code after} false) or is now, in its slot. */
    protected abstract Side side(T item, boolean after);

    /** What goes between the two slots, an arrow or "or". */
    protected abstract String between();

    /** What the tour popup says about a thing: its title, then two lines. */
    protected abstract Component[] lines(T item);

    /** Why something about a thing is said in orange, such as a save leaving it out, or null. */
    protected Component reason(T item) {
        return null;
    }

    /** The same in a few words, under a row's name, where there's little room; null to show the row's count. */
    protected abstract Component rowReason(T item);

    /** The names of the ways the preview shows a piece, on their buttons. */
    protected abstract List<Component> viewNames();

    /** What the preview says it's showing. */
    protected Component viewCaption(int index) {
        return viewNames().get(index);
    }

    protected abstract int defaultView();

    /** The view a thing is seen in, as a mob taken out is only in the piece as it was, or -1 for any. */
    protected int viewOf(T item) {
        return -1;
    }

    /** Builds the piece's views, in {@link #viewNames} order, and hands them over on the game's thread; none when there's no preview. */
    protected abstract void load(String piece, Consumer<List<SnapshotView>> done);

    /** Where a thing is in the preview's view, or null where it isn't shown. */
    protected abstract BlockPos at(T item, SnapshotView view);

    /** The structure, for its picture beside the title, or null. */
    protected abstract ResourceLocation structure();

    /** A line beside the title, or null. */
    protected Component summary() {
        return null;
    }

    protected abstract Component emptyText();

    protected abstract Component noPreview();

    /** Adds the buttons at the bottom right, ending at {@code right}, and returns where they start. */
    protected abstract int addFooter(int right, int y);

    /** The choices changed: buttons that count them can update. */
    protected void choicesChanged() {
    }

    // ------------------------------------------------------------------ choices

    /** What a thing is decided as: true for the first side, false for the second, null for neither. */
    protected Boolean choice(T item) {
        Object key = key(item);
        return chosen.containsKey(key) ? chosen.get(key) : defaultSide(item);
    }

    /** Every thing, over every tab. */
    protected List<T> items() {
        List<T> all = new ArrayList<>();
        groups.forEach(group -> all.addAll(group.items()));
        return all;
    }

    /**
     * Decides these for a side, where it can be had. When all of them already are, those that start
     * undecided are taken back.
     */
    void pick(List<T> items, boolean first) {
        List<T> allowed = items.stream().filter(item -> refusal(item, first) == null).toList();
        boolean all = !allowed.isEmpty() && allowed.stream().allMatch(item -> Objects.equals(choice(item), first));
        for (T item : allowed) {
            if (all && defaultSide(item) == null) {
                chosen.remove(key(item));
            } else {
                chosen.put(key(item), first);
            }
        }
        tint();
        choicesChanged();
    }

    /** The bottom buttons: every thing decided for a side, where it can be had. */
    protected void pickAll(boolean first) {
        for (T item : items()) {
            if (refusal(item, first) == null) {
                chosen.put(key(item), first);
            }
        }
        tint();
        choicesChanged();
    }

    private boolean allChosen(List<T> items, boolean first) {
        List<T> allowed = items.stream().filter(item -> refusal(item, first) == null).toList();
        return !allowed.isEmpty() && allowed.stream().allMatch(item -> Objects.equals(choice(item), first));
    }

    // ------------------------------------------------------------------ the list coming and going

    @Override
    protected void init() {
        if (tab == null) {
            groups = withPalettes(makeGroups());
            tab = firstTab();
        }
        int y = buttonsY();
        int x = listX();
        for (boolean first : new boolean[]{true, false}) {
            Component label = allName(first);
            int w = font.width(label) + 12;
            addRenderableWidget(Button.builder(label, b -> pickAll(first)).bounds(x, y, w, 20).build());
            x += w + 2;
        }
        int footerLeft = addFooter(right(), y);
        // The view buttons go in what room is left before the bottom right ones, each as wide as its label.
        // Where their labels don't fit there, they get a row of their own under the preview.
        List<Component> names = viewNames();
        int wanted = names.stream().mapToInt(name -> font.width(name) + 12 + 2).sum();
        int room = footerLeft - 4 - (previewX() - 1);
        int viewY = wanted <= room ? y : y - 22;
        if (viewY != y) {
            room = right() + 2 - (previewX() - 1);
        }
        previewBottom = viewY == y ? contentBottom() : viewY - 6;
        preview.setBounds(previewX(), previewY(), previewW(), previewBottom - previewY());
        x = previewX() - 1;
        viewButtons.clear();
        for (int i = 0; i < names.size(); i++) {
            int index = i;
            int w = wanted <= room ? font.width(names.get(i)) + 12 : Math.max(20, room / names.size() - 2);
            Button button = addRenderableWidget(Button.builder(names.get(i), b -> showView(index)).bounds(x, viewY, w, 20).build());
            viewButtons.add(button);
            x += w + 2;
        }
        if (viewY != y) {
            // The slider's end, before it, lines up with the view buttons above.
            x = previewX() - 3;
        }
        x += 2 + StructurePreview.LAYERS_ICON_ROOM;
        int sliderRight = footerLeft - 4;
        // Too narrow a slider is left out, hidden so its icon isn't drawn either.
        AbstractSliderButton slider = preview.slider(x, y, Math.max(1, sliderRight - x), 20);
        if (sliderRight - x >= 40) {
            addRenderableWidget(slider);
        } else {
            slider.visible = false;
        }
        if (shownPiece == null) {
            view = defaultView();
            List<Group<T>> shown = shownGroups();
            if (!shown.isEmpty()) {
                showPiece(shown.get(0).piece());
            }
        }
        if (popup != null) {
            popup.placeAt(popupX(), height, font);
        }
        updateViewButtons();
    }

    private Tab firstTab() {
        return groups.stream().map(Group::tab).min(Enum::compareTo).orElse(Tab.BLOCKS);
    }

    /** The rows of the open tab. */
    private List<Group<T>> shownGroups() {
        return groups.stream().filter(group -> group.tab() == tab).toList();
    }

    /**
     * The use's data changed, as after an undo or when someone else changes the shared plot: the rows are
     * worked out again, the choices kept for what's still there, the piece shown built again with the
     * camera where it is, and the tour goes on through what's left of its row.
     */
    protected void refresh() {
        groups = withPalettes(makeGroups());
        Set<Object> keys = new HashSet<>();
        groups.forEach(group -> group.items().forEach(item -> keys.add(key(item))));
        chosen.keySet().retainAll(keys);
        if (groups.stream().noneMatch(group -> group.tab() == tab)) {
            tab = firstTab();
        }
        if (tourGroup != null) {
            Group<T> again = groups.stream().filter(group -> group.id().equals(tourGroup.id())).findFirst().orElse(null);
            if (again == null) {
                closeTour();
            } else {
                tourGroup = again;
                openStep(Math.min(tourIndex, again.items().size() - 1));
            }
        }
        if (shownPiece != null && groups.stream().anyMatch(group -> group.piece().equals(shownPiece))) {
            load(shownPiece, true);
        } else {
            shownPiece = null;
            views = List.of();
            preview.setView(null);
            tour.forget();
            List<Group<T>> shown = shownGroups();
            if (!shown.isEmpty()) {
                showPiece(shown.get(0).piece());
            }
        }
        choicesChanged();
    }

    private void selectTab(Tab next) {
        closeTour();
        tab = next;
        scroller.reset();
        List<Group<T>> shown = shownGroups();
        if (!shown.isEmpty()) {
            showPiece(shown.get(0).piece());
        }
        tint();
    }

    // ------------------------------------------------------------------ the preview

    /** Shows a piece, asked for once; the camera starts afresh. */
    private void showPiece(String piece) {
        if (piece.equals(shownPiece)) {
            return;
        }
        tour.forget();
        shownPiece = piece;
        views = List.of();
        preview.setView(null);
        load(piece, false);
    }

    private void load(String piece, boolean keepCamera) {
        waiting = true;
        load(piece, built -> {
            if (minecraft != null && minecraft.screen == this && piece.equals(shownPiece)) {
                waiting = false;
                setViews(built, keepCamera);
            }
        });
    }

    /** Shows the new views, the one the buttons last chose, keeping the camera where it is with {@code keepCamera}. */
    private void setViews(List<SnapshotView> built, boolean keepCamera) {
        StructureViewport.Camera camera = keepCamera && preview.view() != null ? preview.viewport().camera() : null;
        int layers = keepCamera && preview.view() != null ? preview.view().sliceY() : -1;
        views = built;
        preview.setView(views.isEmpty() ? null : views.get(Math.min(view, views.size() - 1)));
        if (camera != null && preview.view() != null) {
            preview.viewport().setCamera(camera);
            preview.setLayers(layers);
        }
        tint();
        updateViewButtons();
        // A thing opened while its piece was on its way: the camera turns to it now it's here.
        if (popup != null && !keepCamera) {
            lookAtStep();
        }
    }

    /** Shows the piece another way, from where the camera is and with the layers as they are. */
    void showView(int index) {
        view = index;
        SnapshotView next = index < views.size() ? views.get(index) : null;
        if (next != null && next != preview.view() && preview.view() != null) {
            StructureViewport.Camera camera = preview.viewport().camera();
            int layers = preview.view().sliceY();
            preview.setView(next);
            preview.viewport().setCamera(camera);
            preview.setLayers(layers);
        }
        tint();
        updateViewButtons();
    }

    private void updateViewButtons() {
        for (int i = 0; i < viewButtons.size(); i++) {
            viewButtons.get(i).active = i != view && i < views.size();
        }
    }

    /**
     * Tints the thing the tour is at, or else the shown piece's things in the open tab: blue for those
     * on the first side or not decided, orange for those on the second. A spot with both is blue.
     */
    private void tint() {
        SnapshotView shown = preview.view();
        if (shown == null) {
            preview.setHighlight(null);
            return;
        }
        List<T> tinted = new ArrayList<>();
        if (popup != null && tourGroup != null) {
            tinted.add(tourGroup.items().get(tourIndex));
        } else {
            shownGroups().stream().filter(group -> group.piece().equals(shownPiece)).forEach(group -> tinted.addAll(group.items()));
        }
        LongSet first = new LongOpenHashSet();
        LongSet second = new LongOpenHashSet();
        for (T item : tinted) {
            BlockPos at = at(item, shown);
            if (at != null) {
                (Boolean.FALSE.equals(choice(item)) ? second : first).add(at.asLong());
            }
        }
        second.removeAll(first);
        preview.highlight(first, Highlight.Tint.YOURS, second, Highlight.Tint.MODS);
    }

    // ------------------------------------------------------------------ the tour

    /** Clicking a row: its piece shown, and the popup at its first thing. */
    void startTour(Group<T> group) {
        if (!group.piece().equals(shownPiece)) {
            closeTour();
            showPiece(group.piece());
        }
        tourGroup = group;
        openStep(0);
    }

    private void openStep(int index) {
        tourIndex = index;
        T item = tourGroup.items().get(index);
        Component[] said = lines(item);
        popup = new ReviewPopup(said[0], index, tourGroup.items().size(), side(item, false), side(item, true), between(), said[1], said[2],
                reason(item));
        popup.placeAt(popupX(), height, font);
        int seen = viewOf(item);
        if (seen >= 0 && seen != view) {
            showView(seen);
        }
        tint();
        lookAtStep();
    }

    /** The popup's arrows: on to the row's previous or next thing, going round. */
    void step(int direction) {
        if (tourGroup == null) {
            return;
        }
        List<T> items = tourGroup.items();
        T next = PreviewTour.stepFrom(items, items.get(tourIndex), false, direction);
        if (next != null) {
            openStep(items.indexOf(next));
        }
    }

    /** Turns the camera to the thing the popup is at. A piece still on its way is turned to once it's built. */
    private void lookAtStep() {
        if (tourGroup == null || preview.view() == null) {
            return;
        }
        BlockPos at = at(tourGroup.items().get(tourIndex), preview.view());
        if (at != null) {
            tour.lookAt(preview, at);
        }
    }

    void closeTour() {
        if (popup != null) {
            popup = null;
            tourGroup = null;
            tour.end(preview);
            tint();
        }
    }

    /** Clicking a piece's name: the tour ends, and the piece shows with all its things tinted. */
    private void showWholePiece(String piece) {
        closeTour();
        showPiece(piece);
        tint();
    }

    // ------------------------------------------------------------------ layout

    int left() {
        return PAD + 8;
    }

    int right() {
        return width - PAD - 8;
    }

    private int tabsY() {
        return PAD + 18;
    }

    private int listTop() {
        return tabsY() + 21;
    }

    int buttonsY() {
        return height - PAD - 28;
    }

    private int contentBottom() {
        return buttonsY() - 6;
    }

    private int listX() {
        return left();
    }

    private int listW() {
        return Math.max(SidePopup.WIDTH + 8, Math.min(260, (right() - left()) * 9 / 20));
    }

    private int previewX() {
        return listX() + listW() + 6;
    }

    private int previewY() {
        return tabsY() + 2;
    }

    private int previewW() {
        return right() - previewX();
    }

    /** The popup sits over the list, so the preview stays in view. */
    private int popupX() {
        return listX() + (listW() - SidePopup.WIDTH) / 2;
    }

    // ------------------------------------------------------------------ input

    // Reads the control under the mouse: the tour popup's when it's over it, else the list's tabs,
    // rows, slots and buttons. The vanilla buttons along the bottom read themselves.
    @Override
    NarrationSupplier narrationAt(double mouseX, double mouseY) {
        if (popup != null && popup.contains(mouseX, mouseY, font)) {
            NarrationSupplier button = popupUi.narrationAt(mouseX, mouseY);
            List<Component> tip = popup.tip();
            return button != null || tip == null ? button : Narration.row(CommonComponents.joinForNarration(tip.toArray(Component[]::new)));
        }
        return getChildAt(mouseX, mouseY).isPresent() ? null : ui.narrationAt(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (popup != null && popup.contains(mouseX, mouseY, font)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT && popupUi.click(mouseX, mouseY)) {
                setFocused(null);
            }
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT && ui.click(mouseX, mouseY)) {
            setFocused(null);
            return true;
        }
        if (preview.view() != null && preview.contains(mouseX, mouseY)) {
            pressedInPreview = true;
            preview.viewport().pressed();
            setFocused(null);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (ui.drag(mouseY)) {
            return true;
        }
        if (pressedInPreview) {
            if (button == InputConstants.MOUSE_BUTTON_RIGHT || button == InputConstants.MOUSE_BUTTON_MIDDLE || hasShiftDown()) {
                preview.viewport().pan(dx, dy);
            } else {
                preview.viewport().rotate(dx, dy);
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        pressedInPreview = false;
        ui.release();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (preview.view() != null && preview.contains(mouseX, mouseY)) {
            tour.zoom(preview.viewport(), delta);
            return true;
        }
        if ((popup == null || !popup.contains(mouseX, mouseY, font)) && scroller.scroll(mouseX, mouseY, delta)) {
            return true;
        }
        // The layer slider takes the wheel too.
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == InputConstants.KEY_ESCAPE && popup != null) {
            closeTour();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        backdrop(g);
        Gui.panel(g, PAD, PAD, width - PAD * 2, height - PAD * 2);
        // The structure's picture, where there's one, as small as the browser list has it.
        int titleX = left();
        ResourceLocation structure = structure();
        if (structure != null) {
            thumbnails.tick(List.of(structure), preview.viewport().meshing());
            if (Thumbnails.draw(g, structure, left(), PAD + 2, PICTURE)) {
                titleX += PICTURE + 4;
            }
        }
        int titleW = Math.min(font.width(title), right() - titleX);
        Gui.drawClipped(g, font, title.getString(), titleX, PAD + 6, right() - titleX, Gui.label(), false);
        Component summary = summary();
        if (summary != null) {
            Gui.fineClipped(g, font, summary.getString(), titleX + titleW + 8, PAD + 7, right() - titleX - titleW - 8, Gui.labelSoft());
        }
        // The list under the popup isn't hovered or clicked through it.
        boolean underPopup = popup != null && popup.contains(mouseX, mouseY, font);
        ui.begin(underPopup ? -1 : mouseX, underPopup ? -1 : mouseY);

        preview.renderBackdrop(g);
        if (preview.view() != null) {
            preview.render(g, partialTick, List.of());
            g.drawString(font, viewCaption(view), previewX() + 4, previewBottom - 12, WHITE, true);
        } else if (shownPiece != null) {
            Gui.wrapped(g, font, waiting ? Component.translatable("screen.justenoughstructures.tools.loading") : noPreview(), previewX() + 6,
                    previewY() + 6, previewW() - 12, WHITE);
        }
        if (notice != null) {
            Gui.wrapped(g, font, notice, previewX() + 6, previewY() + 6, previewW() - 12, ORANGE);
        }

        renderList(g);
        // Under the slider, whose left edge covers the end's right one.
        preview.renderSliderEnd(g);
        super.render(g, mouseX, mouseY, partialTick);
        List<Component> tip = null;
        if (popup != null) {
            // Only what's cut short in the popup counts now: the rest is behind it.
            coverClipped();
            Gui.push(g);
            Gui.lift(g, 400);
            popupUi.begin(mouseX, mouseY);
            popup.render(g, font, mouseX, mouseY);
            renderPopupButtons(g);
            Gui.pop(g);
            tip = popup.tip() != null ? popup.tip() : popupUi.tooltip();
        }
        if (tip == null) {
            tip = ui.tooltip();
        }
        Gui.push(g);
        Gui.lift(g, 600);
        if (tip != null) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            for (Component line : tip) {
                lines.addAll(font.split(line, 260));
            }
            g.renderTooltip(font, lines, mouseX, mouseY);
        } else {
            clippedTooltip(g, mouseX, mouseY);
        }
        Gui.pop(g);
    }

    /** The popup's buttons, on its bottom row: the arrows, the two sides for its thing alone, then Done. */
    private void renderPopupButtons(GuiGraphics g) {
        int x = popup.x;
        int y = popup.buttonRowY(font);
        boolean several = tourGroup.items().size() > 1;
        x += 5;
        x += popupUi.iconOnlyButton(g, Icons.STEP_LEFT, Component.translatable("screen.justenoughstructures.popup_previous"), x, y, 18, 20, several,
                () -> step(-1), null) + 1;
        x += popupUi.iconOnlyButton(g, Icons.STEP_RIGHT, Component.translatable("screen.justenoughstructures.popup_next"), x, y, 18, 20, several,
                () -> step(1), null) + 4;
        T item = tourGroup.items().get(tourIndex);
        for (boolean first : new boolean[]{true, false}) {
            Component label = sideName(first);
            Component refused = refusal(item, first);
            int w = font.width(label) + 10;
            x += popupUi.button(g, label, x, y, w, 20, refused == null, Objects.equals(choice(item), first), () -> pick(List.of(item), first),
                    refused == null ? new Component[0] : new Component[]{refused}) + 1;
        }
        Component done = Component.translatable("gui.done");
        int doneW = font.width(done) + 10;
        popupUi.button(g, done, popup.x + SidePopup.WIDTH - 5 - doneW, y, doneW, 20, true, this::closeTour);
    }

    private void renderList(GuiGraphics g) {
        int x = listX();
        int w = listW();
        int top = listTop();
        int h = contentBottom() - top;
        // The tabs that have rows, the open one drawn after the panel so it joins it.
        List<Tab> tabs = groups.stream().map(Group::tab).distinct().sorted().toList();
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i) != tab) {
                Gui.tab(g, x + i * TAB, tabsY(), false);
            }
        }
        Gui.panel(g, x, top, w, h);
        for (int i = 0; i < tabs.size(); i++) {
            Tab each = tabs.get(i);
            int tx = x + i * TAB;
            if (each == tab) {
                Gui.tab(g, tx, tabsY(), true);
            }
            List<Group<T>> in = groups.stream().filter(group -> group.tab() == each).toList();
            g.renderItem(tabIcon(in.get(0)), tx + 4, tabsY() + 3);
            String count = String.valueOf(in.stream().mapToInt(group -> group.items().size()).sum());
            tabCounts.put(each, count);
            Gui.push(g);
            Gui.lift(g, 200);
            g.drawString(font, count, tx + 22 - font.width(count), tabsY() + 12, WHITE, true);
            Gui.pop(g);
            ui.press(tx, tabsY(), 24, 21, each == tab ? null : () -> selectTab(each), Narration.tab(each.title(), each == tab));
            ui.tooltip(tx, tabsY(), 24, 21, each.title());
        }
        int lx = x + 4;
        int ly = top + 4;
        int lw = w - 8;
        int lh = h - 8;
        Gui.inset(g, lx, ly, lw, lh, Gui.Tone.SLOT);
        rowSpots.clear();
        rowLines.clear();
        if (groups.isEmpty()) {
            Gui.wrapped(g, font, emptyText(), lx + 5, ly + 5, lw - 10, WHITE);
            return;
        }
        int scrollTop = scroller.begin(g, ui, lx + 1, ly + 1, lw - 2, lh - 2);
        int cw = scroller.width();
        int y = scrollTop;
        String piece = null;
        for (Group<T> group : shownGroups()) {
            if (!group.piece().equals(piece)) {
                piece = group.piece();
                y += header(g, lx + 1, y, cw, group);
            }
            y += row(g, lx + 1, y, cw, group);
        }
        scroller.end(g, ui, y - scrollTop);
    }

    /** A tab's icon: its first row's thing as it is now, or as it was where nothing is there now; the barrier for removed pieces. */
    private ItemStack tabIcon(Group<T> group) {
        if (group.tab() == Tab.REMOVED) {
            return nothing();
        }
        ItemStack now = side(group.items().get(0), true).icon();
        return now.is(Items.BARRIER) ? side(group.items().get(0), false).icon() : now;
    }

    /** A piece's name over its rows; clicking it shows the piece with all its things. */
    private int header(GuiGraphics g, int x, int y, int w, Group<T> group) {
        String piece = group.piece();
        if (ui.hovered(x, y, w, HEADER)) {
            Gui.toneFaint(g, x, y, x + w, y + HEADER, Gui.Tone.LIGHT, 64);
        }
        Gui.drawClipped(g, font, group.pieceName().getString(), x + 3, y + 2, w - 6, piece.equals(shownPiece) ? WHITE : GREY, true);
        ui.row(x, y, w, HEADER, () -> showWholePiece(piece), group.pieceName());
        return HEADER;
    }

    /** A row: its two sides, its name and how many, and the two sides' buttons for the whole row. */
    private int row(GuiGraphics g, int x, int y, int w, Group<T> group) {
        boolean touring = tourGroup != null && tourGroup.id().equals(group.id());
        if (touring) {
            Gui.toneFaint(g, x, y, x + w, y + ROW, Gui.Tone.LIGHT, 115);
        } else if (ui.hovered(x, y, w, ROW)) {
            Gui.toneFaint(g, x, y, x + w, y + ROW, Gui.Tone.LIGHT, 64);
        }
        T first = group.items().get(0);
        Component reason = rowReason(first);
        Component under = reason != null ? reason : group.tab().count(group.items().size());
        Component full = reason(first);
        ui.row(x, y, w, ROW, () -> startTour(group), CommonComponents.joinForNarration(group.name(), full != null ? full : under));
        rowSpots.add(new int[]{x + w / 3, y + ROW / 2});
        int sx = side(first, false).drawSlot(g, ui, x + 2, y + 2);
        String between = between();
        int bw = font.width(between) + 4;
        g.drawString(font, between, sx + 2, y + 7, WHITE, true);
        int textX = side(first, true).drawSlot(g, ui, sx + bw, y + 2) + 2;
        // The two sides' buttons, on the right.
        Component a = sideName(true);
        Component b = sideName(false);
        int wa = font.width(a) + 8;
        int wb = font.width(b) + 8;
        int bx = x + w - 2 - wb;
        sideButton(g, group, false, b, bx, y + 5, wb);
        bx -= wa + 1;
        sideButton(g, group, true, a, bx, y + 5, wa);
        int textW = bx - 3 - textX;
        Gui.drawClipped(g, font, group.name().getString(), textX, y + 3, textW, WHITE, true);
        Gui.drawClipped(g, font, under.getString(), textX, y + 12, textW, reason != null ? ORANGE : GREY, true);
        if (reason != null && full != null && !full.getString().equals(reason.getString())) {
            ui.tooltip(textX, y + 11, Math.min(textW, font.width(reason)), 10, full);
        }
        rowLines.add(under.getString());
        return ROW;
    }

    private void sideButton(GuiGraphics g, Group<T> group, boolean first, Component label, int x, int y, int w) {
        Component refused = group.items().stream().map(item -> refusal(item, first)).filter(Objects::nonNull).findFirst().orElse(null);
        boolean any = group.items().stream().anyMatch(item -> refusal(item, first) == null);
        ui.button(g, label, x, y, w, 13, any, allChosen(group.items(), first), () -> pick(group.items(), first),
                any || refused == null ? new Component[0] : new Component[]{refused});
    }

    // ------------------------------------------------------------------ tooltips

    /**
     * The debug-style tooltip for one block, as F3 shows a block: its name, where it has one its loot
     * table's name, its block state values (true in green, false in red), then the loot table's id
     * and the block's id. {@code described} holds the state's values in brackets, as the game writes a
     * block state.
     */
    static List<Component> blockTip(Component name, String id, String described, String lootTable, Component extra) {
        List<Component> lines = new ArrayList<>();
        lines.add(name);
        if (lootTable != null && !lootTable.isEmpty()) {
            lines.add(Component.translatable("screen.justenoughstructures.review.loot", StructureNames.lootTable(lootTable)).withStyle(ChatFormatting.GOLD));
        }
        if (extra != null) {
            lines.add(extra.copy().withStyle(ChatFormatting.GRAY));
        }
        int open = described == null ? -1 : described.indexOf('[');
        int close = described == null ? -1 : described.indexOf(']', open + 1);
        if (open >= 0 && close > open + 1) {
            for (String pair : described.substring(open + 1, close).split(",")) {
                int eq = pair.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String value = pair.substring(eq + 1);
                ChatFormatting colour = value.equals("true") ? ChatFormatting.GREEN : value.equals("false") ? ChatFormatting.RED : ChatFormatting.WHITE;
                lines.add(Component.literal(pair.substring(0, eq) + ": ").append(Component.literal(value).withStyle(colour)));
            }
        }
        if (lootTable != null && !lootTable.isEmpty()) {
            lines.add(Component.literal(lootTable).withStyle(ChatFormatting.DARK_GRAY));
        }
        if (id != null) {
            lines.add(Component.literal(id).withStyle(ChatFormatting.DARK_GRAY));
        }
        return lines;
    }

    /** The tooltip for nothing being there. */
    static List<Component> nothingTip() {
        return List.of(Component.translatable("screen.justenoughstructures.review.nothing"));
    }

    /** What stands for nothing in a slot. */
    static ItemStack nothing() {
        return new ItemStack(Items.BARRIER);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        // A piece still on its way isn't shown in a screen that's gone.
        shownPiece = null;
        thumbnails.close();
        preview.close();
        views = List.of();
        super.removed();
    }
}
