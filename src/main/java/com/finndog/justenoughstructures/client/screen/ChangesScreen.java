package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.client.Thumbnails;
import com.finndog.justenoughstructures.client.render.Highlight;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.client.render.StructureViewport;
import com.finndog.justenoughstructures.network.EditCodecs;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.mojang.blaze3d.platform.InputConstants;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The changes made in an edit plot, to look over before saving, grouped by the piece they're in. The
 * preview shows one piece's template at a time, with the changes in it or as the mod made it, so each
 * change shows once, unturned, whether or not the piece was placed in this layout. Changes in no piece
 * show as loose blocks. Each row is a change from one block to another: hovering says what, its
 * buttons undo it in the plot or show it, and clicking it goes through its blocks one at a time.
 * Opened by {@code /jes edit changes}, from the button in the edit help.
 */
public final class ChangesScreen extends BackdropScreen {
    private static final int PAD = 6;
    private static final int ROW = 20;
    private static final int HEADER = 13;
    private static final int WARN_FILL = 0x30FF9A2E;
    /** How big the structure's picture beside the title is: the browser list's size, as it can't be drawn bigger. */
    private static final int PICTURE = 16;

    /** A row of the list, said by what it's for, which stays the same when the list comes again. */
    private record RowKey(ResourceLocation template, int palette, Block before, Block after, PlacedStructure.Kind kind) {
        static RowKey of(ChangeRows.Group group, ChangeRows.Row row) {
            return new RowKey(group.template(), group.palette(), row.before(), row.after(), row.kind());
        }
    }

    /** A row of mobs, said by what it's for. */
    private record MobKey(ResourceLocation template, int palette, ResourceLocation type, boolean added) {
        static MobKey of(ChangeRows.Group group, ChangeRows.MobRow row) {
            return new MobKey(group.template(), group.palette(), row.type(), row.added());
        }
    }

    private EditCodecs.Changes changes;
    private List<ChangeRows.Group> groups;
    private final StructurePreview preview = new StructurePreview();
    private final PreviewTour tour = new PreviewTour();
    /** Loads the structure's picture for beside the title, as the browser's list does. */
    private final ThumbnailQueue thumbnails = new ThumbnailQueue();
    private final ToolsUi ui;
    private final Scroller scroller = new Scroller();
    private final Map<String, CompletableFuture<PackToolsCodecs.Piece>> pieces = new HashMap<>();
    /** The group the preview shows, or -1 for none. */
    private int shownGroup = -1;
    /** Where the preview's first block is in the plot, for a group in no piece; zero in a piece's template. */
    private BlockPos origin = BlockPos.ZERO;
    private SnapshotView after;
    private SnapshotView before;
    private boolean showingBefore;
    /** The row whose changes are tinted, or null for every change in the piece. */
    private RowKey shownRow;
    /** The row of mobs whose mobs are tinted, or null. */
    private MobKey shownMobs;
    /** The popup going through a row's blocks, or null. */
    private ChangePopup popup;
    private RowKey popupRow;
    private boolean pressedInPreview;
    /** Lists the server sends again after an undo still on its way: they update an open list but don't open one. */
    private static int updatesDue;
    /** Why the last undo wasn't done, shown over the preview, or null. */
    private Component notice;
    /** The middle of each row drawn last frame, in list order. Read by the scripted scenarios to click one. */
    private final List<int[]> rowSpots = new ArrayList<>();
    private Button beforeButton;
    private Button afterButton;
    private Button popupPrev;
    private Button popupNext;
    private Button popupUndo;
    private Button popupShow;
    private Button popupDone;

    public ChangesScreen(EditCodecs.Changes changes) {
        super(Component.translatable("screen.justenoughstructures.changes.title", StructureNames.structure(changes.structure())));
        this.ui = new ToolsUi(net.minecraft.client.Minecraft.getInstance().font);
        this.changes = changes;
        this.groups = ChangeRows.groups(changes.listed(), changes.mobs());
    }

    @Override
    protected void init() {
        preview.setBounds(previewX(), top(), previewW(), contentBottom() - top());
        // The popup's buttons, as the browser's popups have them: the arrows, then what acts on the block, then Done.
        // Added first, so a click on one isn't taken by a button under the popup.
        popupPrev = addRenderableWidget(iconButton(Icons.STEP_LEFT, "screen.justenoughstructures.popup_previous", b -> step(-1)));
        popupNext = addRenderableWidget(iconButton(Icons.STEP_RIGHT, "screen.justenoughstructures.popup_next", b -> step(1)));
        popupUndo = addRenderableWidget(iconButton(Icons.UNDO_SMALL, "screen.justenoughstructures.changes.undo_block", b -> {
            if (popup != null) {
                undo(List.of(popup.change));
            }
        }));
        popupShow = addRenderableWidget(iconButton(Icons.OPEN, "screen.justenoughstructures.changes.show_block", b -> lookAtStep()));
        popupDone = addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> closePopup()).bounds(0, 0, 44, 20).build());
        int y = buttonsY();
        int x = previewX() - 1;
        beforeButton = addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.changes.before"), b -> show(true))
                .bounds(x, y, buttonWidth("screen.justenoughstructures.changes.before"), 20).build());
        x += beforeButton.getWidth() + 2;
        afterButton = addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.changes.after"), b -> show(false))
                .bounds(x, y, buttonWidth("screen.justenoughstructures.changes.after"), 20).build());
        x += afterButton.getWidth() + 4 + StructurePreview.LAYERS_ICON_ROOM;
        int sliderRight = previewX() + previewW() + 1;
        // Too narrow a slider is left out, hidden so its icon isn't drawn either.
        AbstractSliderButton slider = preview.slider(x, y, Math.max(1, sliderRight - x), 20);
        if (sliderRight - x >= 40) {
            addRenderableWidget(slider);
        } else {
            slider.visible = false;
        }
        Component save = Component.translatable("screen.justenoughstructures.changes.save", ChangeRows.keptInGroups(groups));
        int saveW = font.width(save) + 16;
        // Both stay on with nothing listed, as a save or discard is still what ends the editing.
        addRenderableWidget(Button.builder(save, b -> run("jes edit save")).bounds(right() - saveW, y, saveW, 20).build());
        int discardW = buttonWidth("screen.justenoughstructures.changes.discard");
        addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.changes.discard"), b -> run("jes edit discard"))
                .bounds(right() - saveW - 2 - discardW, y, discardW, 20).build());

        if (shownGroup < 0 && !groups.isEmpty()) {
            showGroup(0);
        }
        if (popup != null) {
            popup.placeAt(popupX(), height, font);
        }
        layoutPopupButtons();
        updateButtons();
    }

    private static LabelledIconButton iconButton(ResourceLocation icon, String key, Button.OnPress press) {
        Component label = Component.translatable(key);
        LabelledIconButton button = new LabelledIconButton(0, 0, 20, 20, icon, Icons.SMALL, label, press);
        button.setTooltip(Tooltip.create(label));
        return button;
    }

    private int buttonWidth(String key) {
        return font.width(Component.translatable(key)) + 16;
    }

    /** Runs an edit command as if typed, and closes the list: the chat says what came of it. */
    private void run(String command) {
        ClientPacketListener connection = minecraft.getConnection();
        onClose();
        if (connection != null) {
            connection.sendCommand(command);
        }
    }

    /**
     * The list as the server has it now, after an undo: the piece shown stays, its preview built again
     * with the camera where it is, and the popup goes on through what's left of its row.
     */
    public void update(EditCodecs.Changes fresh) {
        ChangeRows.Group was = shownGroup >= 0 && shownGroup < groups.size() ? groups.get(shownGroup) : null;
        changes = fresh;
        groups = ChangeRows.groups(fresh.listed(), fresh.mobs());
        int index = was == null ? -1 : groupOf(was.template(), was.palette());
        shownGroup = index;
        if (popup != null) {
            ChangeRows.Row row = row(popupRow);
            if (row == null || index < 0) {
                closePopup();
            } else {
                // The block undone is gone from the row: on to the one that took its place, which the
                // camera turns to once the preview's built again.
                openStep(row, Math.min(Math.max(0, popup.index), row.changes().size() - 1));
            }
        }
        if (shownMobs != null && mobRow(shownMobs) == null) {
            shownMobs = null;
        }
        if (shownRow != null && row(shownRow) == null) {
            shownRow = null;
            if (popup == null) {
                tour.end(preview);
            }
        }
        if (index < 0) {
            shownGroup = -1;
            after = before = null;
            preview.setView(null);
            tour.forget();
            if (!groups.isEmpty()) {
                showGroup(0);
            }
        } else {
            build(true);
        }
        // The Save button's count.
        rebuildWidgets();
    }

    // ------------------------------------------------------------------ the preview

    /** Shows a group: its piece's template, asked for once, or its loose blocks. */
    private void showGroup(int index) {
        if (index == shownGroup) {
            return;
        }
        closePopup();
        tour.forget();
        shownGroup = index;
        shownRow = null;
        shownMobs = null;
        after = before = null;
        preview.setView(null);
        build(false);
    }

    /** Builds the preview of the shown group, keeping the camera where it is with {@code keepCamera}. */
    private void build(boolean keepCamera) {
        if (shownGroup < 0 || shownGroup >= groups.size() || minecraft == null || minecraft.level == null) {
            return;
        }
        ChangeRows.Group group = groups.get(shownGroup);
        if (!group.inPiece()) {
            buildLoose(group, keepCamera);
            return;
        }
        String asked = pieceKey(group);
        pieces.computeIfAbsent(asked, key -> PackToolsRequests.piece(group.template(), Math.max(0, group.palette())))
                .thenAccept(piece -> minecraft.execute(() -> {
                    if (minecraft.screen == this && shownGroup >= 0 && shownGroup < groups.size() && asked.equals(pieceKey(groups.get(shownGroup)))) {
                        buildPiece(piece, groups.get(shownGroup), keepCamera);
                    }
                }));
    }

    private static String pieceKey(ChangeRows.Group group) {
        return group.template() + "#" + group.palette();
    }

    /** The piece's template as it's loaded, and the same with the group's changes put in at their spots. */
    private void buildPiece(PackToolsCodecs.Piece piece, ChangeRows.Group group, boolean keepCamera) {
        if (piece.blocks().isEmpty() || minecraft.level == null) {
            setViews(null, null, keepCamera);
            return;
        }
        LongSet changedSpots = new LongOpenHashSet();
        group.rows().forEach(row -> row.changes().forEach(change -> changedSpots.add(change.spot().local().asLong())));
        Long2ObjectMap<BlockState> states = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<CompoundTag> data = new Long2ObjectLinkedOpenHashMap<>();
        for (PackToolsCodecs.PieceBlock block : piece.blocks()) {
            // Air, and the jigsaws and voids a placed piece never shows, are left out, unless one was changed.
            boolean hidden = block.state().is(Blocks.JIGSAW) || block.state().is(Blocks.STRUCTURE_VOID);
            if (block.state().isAir() || hidden && !changedSpots.contains(block.pos().asLong())) {
                continue;
            }
            states.put(block.pos().asLong(), block.state());
            if (block.nbt() != null) {
                data.put(block.pos().asLong(), block.nbt());
            }
        }
        Vec3i size = piece.size();
        // A spot saved since the piece was loaded was something else before the change: what Undo puts back.
        Long2ObjectMap<BlockState> loaded = new Long2ObjectLinkedOpenHashMap<>();
        piece.blocks().forEach(block -> loaded.put(block.pos().asLong(), block.state()));
        for (ChangeRows.Row row : group.rows()) {
            for (PlacedStructure.Listed change : row.changes()) {
                BlockPos at = change.spot().local();
                BlockState was = change.wasInPiece() == null ? Blocks.STRUCTURE_VOID.defaultBlockState() : change.wasInPiece();
                BlockState had = loaded.getOrDefault(at.asLong(), Blocks.STRUCTURE_VOID.defaultBlockState());
                if (inside(at, size) && !was.equals(had)) {
                    put(states, data, at.asLong(), was, change.beforeData());
                }
            }
        }
        Long2ObjectMap<BlockState> changed = new Long2ObjectLinkedOpenHashMap<>(states);
        Long2ObjectMap<CompoundTag> changedData = new Long2ObjectLinkedOpenHashMap<>(data);
        for (ChangeRows.Row row : group.rows()) {
            for (PlacedStructure.Listed change : row.changes()) {
                BlockPos at = change.spot().local();
                if (inside(at, size)) {
                    put(changed, changedData, at.asLong(), change.inPiece(), change.afterData());
                }
            }
        }
        // Mobs taken out stand in the piece as it was, those added in the piece as it is now.
        List<CompoundTag> gone = new ArrayList<>();
        List<CompoundTag> added = new ArrayList<>();
        for (ChangeRows.MobRow row : group.mobs()) {
            for (PlacedStructure.ListedMob mob : row.mobs()) {
                (mob.added() ? added : gone).add(mobTag(mob));
            }
        }
        origin = BlockPos.ZERO;
        setViews(PreviewBlocks.view(piece.template(), minecraft.level, BlockPos.ZERO, size, states, data, gone),
                PreviewBlocks.view(piece.template(), minecraft.level, BlockPos.ZERO, size, changed, changedData, added), keepCamera);
    }

    /** A mob as the preview loads it: its data, with its type and its place in the piece's template. */
    private static CompoundTag mobTag(PlacedStructure.ListedMob mob) {
        CompoundTag tag = mob.data() == null ? new CompoundTag() : mob.data().copy();
        tag.putString("id", mob.type().toString());
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(mob.local().x()));
        pos.add(DoubleTag.valueOf(mob.local().y()));
        pos.add(DoubleTag.valueOf(mob.local().z()));
        tag.put("Pos", pos);
        return tag;
    }

    /** The changes in no piece, each block by itself, as it was and as it is now. */
    private void buildLoose(ChangeRows.Group group, boolean keepCamera) {
        List<PlacedStructure.Listed> all = new ArrayList<>();
        group.rows().forEach(row -> all.addAll(row.changes()));
        if (all.isEmpty()) {
            setViews(null, null, keepCamera);
            return;
        }
        BlockPos first = all.get(0).world();
        int minX = first.getX(), minY = first.getY(), minZ = first.getZ(), maxX = minX, maxY = minY, maxZ = minZ;
        List<PlacedStructure.Listed> shown = new ArrayList<>();
        for (PlacedStructure.Listed change : all) {
            BlockPos pos = change.world();
            int x0 = Math.min(minX, pos.getX()), y0 = Math.min(minY, pos.getY()), z0 = Math.min(minZ, pos.getZ());
            int x1 = Math.max(maxX, pos.getX()), y1 = Math.max(maxY, pos.getY()), z1 = Math.max(maxZ, pos.getZ());
            // One far off would make the preview too big to show; it's still listed.
            if (x1 - x0 < StructureSnapshot.MAX_SIZE && y1 - y0 < StructureSnapshot.MAX_SIZE && z1 - z0 < StructureSnapshot.MAX_SIZE) {
                minX = x0;
                minY = y0;
                minZ = z0;
                maxX = x1;
                maxY = y1;
                maxZ = z1;
                shown.add(change);
            }
        }
        origin = new BlockPos(minX, minY, minZ);
        Vec3i size = new Vec3i(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        Long2ObjectMap<BlockState> was = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<CompoundTag> wasData = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<BlockState> now = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<CompoundTag> nowData = new Long2ObjectLinkedOpenHashMap<>();
        for (PlacedStructure.Listed change : shown) {
            long key = change.world().subtract(origin).asLong();
            put(was, wasData, key, change.before(), change.beforeData());
            put(now, nowData, key, change.after(), change.afterData());
        }
        setViews(PreviewBlocks.view(changes.structure(), minecraft.level, BlockPos.ZERO, size, was, wasData),
                PreviewBlocks.view(changes.structure(), minecraft.level, BlockPos.ZERO, size, now, nowData), keepCamera);
    }

    private static boolean inside(BlockPos pos, Vec3i size) {
        return pos.getX() >= 0 && pos.getY() >= 0 && pos.getZ() >= 0 && pos.getX() < size.getX() && pos.getY() < size.getY() && pos.getZ() < size.getZ();
    }

    private static void put(Long2ObjectMap<BlockState> states, Long2ObjectMap<CompoundTag> data, long key, BlockState state, CompoundTag tag) {
        if (state == null || state.isAir() || state.is(Blocks.STRUCTURE_VOID)) {
            states.remove(key);
        } else {
            states.put(key, state);
        }
        if (tag == null) {
            data.remove(key);
        } else {
            data.put(key, tag);
        }
    }

    /** Shows the new views, as they were or as they are now, as the buttons last chose. */
    private void setViews(SnapshotView was, SnapshotView now, boolean keepCamera) {
        StructureViewport.Camera camera = keepCamera && preview.view() != null ? preview.viewport().camera() : null;
        int layers = keepCamera && preview.view() != null ? preview.view().sliceY() : -1;
        before = was;
        after = now;
        preview.setView(showingBefore ? before : after);
        if (camera != null && preview.view() != null) {
            preview.viewport().setCamera(camera);
            preview.setLayers(layers);
        }
        tint();
        updateButtons();
        // A block or row opened while its piece was on its way, or a block that took the place of
        // one undone: the camera turns to it now it's here.
        if (popup != null) {
            lookAtStep();
        } else if (!keepCamera && row(shownRow) != null) {
            lookAtRow(row(shownRow));
        } else if (!keepCamera && mobRow(shownMobs) != null) {
            lookAtMobs(mobRow(shownMobs));
        }
    }

    /** Shows the piece as it was, or as it is now, from where the camera is and with the layers as they are. */
    private void show(boolean undone) {
        SnapshotView next = undone ? before : after;
        showingBefore = undone;
        if (next != null && next != preview.view() && preview.view() != null) {
            StructureViewport.Camera camera = preview.viewport().camera();
            int layers = preview.view().sliceY();
            preview.setView(next);
            preview.viewport().setCamera(camera);
            preview.setLayers(layers);
        }
        updateButtons();
    }

    private void updateButtons() {
        if (beforeButton != null) {
            beforeButton.active = before != null && !showingBefore;
            afterButton.active = after != null && showingBefore;
        }
    }

    /** Where a mob stands in the preview: the block its feet are in, or null where that isn't shown. */
    private BlockPos shownAt(PlacedStructure.ListedMob mob) {
        BlockPos at = BlockPos.containing(mob.local());
        SnapshotView view = preview.view();
        return view == null || !inside(at, view.size()) ? null : at;
    }

    /** Where a change is in the preview, or null where it isn't shown. */
    private BlockPos shownAt(PlacedStructure.Listed change) {
        BlockPos at = change.spot() != null ? change.spot().local() : change.world().subtract(origin);
        SnapshotView view = preview.view();
        return view == null || !inside(at, view.size()) ? null : at;
    }

    /**
     * Tints the block the popup is at, or the row shown, or else every change in the piece: blue where a
     * save keeps them, orange where it leaves them out.
     */
    private void tint() {
        if (shownGroup < 0 || shownGroup >= groups.size()) {
            preview.setHighlight(null);
            return;
        }
        List<PlacedStructure.Listed> tinted = new ArrayList<>();
        List<PlacedStructure.ListedMob> tintedMobs = new ArrayList<>();
        boolean kept;
        ChangeRows.Row shown = row(shownRow);
        ChangeRows.MobRow mobsShown = mobRow(shownMobs);
        if (popup != null) {
            tinted.add(popup.change);
            kept = popup.change.kind() == PlacedStructure.Kind.IN_PIECE;
        } else if (shown != null) {
            tinted.addAll(shown.changes());
            kept = shown.kept();
        } else if (mobsShown != null) {
            tintedMobs.addAll(mobsShown.mobs());
            kept = true;
        } else {
            // Those a save keeps, mobs too, or the others where it keeps none here.
            ChangeRows.Group group = groups.get(shownGroup);
            kept = !group.mobs().isEmpty() || group.rows().stream().anyMatch(ChangeRows.Row::kept);
            group.rows().stream().filter(row -> row.kept() == kept).forEach(row -> tinted.addAll(row.changes()));
            group.mobs().forEach(row -> tintedMobs.addAll(row.mobs()));
        }
        LongSet positions = new LongOpenHashSet();
        for (PlacedStructure.Listed change : tinted) {
            BlockPos at = shownAt(change);
            if (at != null) {
                positions.add(at.asLong());
            }
        }
        for (PlacedStructure.ListedMob mob : tintedMobs) {
            BlockPos at = shownAt(mob);
            if (at != null) {
                positions.add(at.asLong());
            }
        }
        preview.highlight(positions, kept ? Highlight.Tint.YOURS : Highlight.Tint.MODS);
    }

    // ------------------------------------------------------------------ what the rows do

    /** The row the list has for this key now, or null if it's gone. */
    private ChangeRows.Row row(RowKey key) {
        if (key == null) {
            return null;
        }
        for (ChangeRows.Group group : groups) {
            for (ChangeRows.Row row : group.rows()) {
                if (RowKey.of(group, row).equals(key)) {
                    return row;
                }
            }
        }
        return null;
    }

    /** The row of mobs the list has for this key now, or null if it's gone. */
    private ChangeRows.MobRow mobRow(MobKey key) {
        if (key == null) {
            return null;
        }
        for (ChangeRows.Group group : groups) {
            for (ChangeRows.MobRow row : group.mobs()) {
                if (MobKey.of(group, row).equals(key)) {
                    return row;
                }
            }
        }
        return null;
    }

    private int groupOf(ResourceLocation template, int palette) {
        for (int i = 0; i < groups.size(); i++) {
            if (Objects.equals(groups.get(i).template(), template) && groups.get(i).palette() == palette) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Puts the mod's blocks back at these changes, at every copy in the plot; the list comes again
     * after. When the server doesn't do it, it says why, and no list comes.
     */
    private void undo(List<PlacedStructure.Listed> undone) {
        notice = null;
        updatesDue++;
        PackToolsRequests.undoEdits(undone.stream().map(PlacedStructure.Listed::world).toList()).thenAccept(reply -> minecraft.execute(() -> {
            if (reply.message() != null) {
                updatesDue = Math.max(0, updatesDue - 1);
                notice = reply.message();
            }
        }));
    }

    /**
     * Whether a list the server just sent is one it sent again after an undo, which updates an open
     * list but doesn't open one, as the player may have closed it since.
     */
    public static boolean takeUpdate() {
        if (updatesDue > 0) {
            updatesDue--;
            return true;
        }
        return false;
    }

    /** Tints only this row's changes and turns the camera to them. */
    private void showRow(RowKey key) {
        int group = groupOf(key.template(), key.palette());
        if (group < 0) {
            return;
        }
        dropPopup();
        showGroup(group);
        shownRow = key;
        shownMobs = null;
        tint();
        ChangeRows.Row row = row(key);
        if (row != null && preview.view() != null) {
            lookAtRow(row);
        }
    }

    /**
     * Tints only this row's mobs and turns the camera to them, in the piece as it was for mobs taken out
     * and as it is now for mobs added, as each stands only in that one.
     */
    private void showMobs(MobKey key) {
        int group = groupOf(key.template(), key.palette());
        if (group < 0) {
            return;
        }
        dropPopup();
        showGroup(group);
        shownRow = null;
        shownMobs = key;
        show(!key.added());
        tint();
        ChangeRows.MobRow row = mobRow(key);
        if (row != null && preview.view() != null) {
            lookAtMobs(row);
        }
    }

    /** Turns the camera to the middle of a row's mobs. */
    private void lookAtMobs(ChangeRows.MobRow row) {
        double x = 0, y = 0, z = 0;
        int count = 0, top = 0;
        BlockPos only = null;
        for (PlacedStructure.ListedMob mob : row.mobs()) {
            BlockPos at = shownAt(mob);
            if (at != null) {
                x += mob.local().x();
                y += mob.local().y() + 1;
                z += mob.local().z();
                top = Math.max(top, at.getY() + 2);
                only = at;
                count++;
            }
        }
        if (count > 0) {
            tour.lookAt(preview, x / count, y / count, z / count, count == 1 ? only : null, top);
        }
    }

    /** Turns the camera to the middle of a row's blocks. */
    private void lookAtRow(ChangeRows.Row row) {
        // The middle of its blocks, with the layers cut down to the top one if something's in the way.
        double x = 0, y = 0, z = 0;
        int count = 0, top = 0;
        BlockPos only = null;
        for (PlacedStructure.Listed change : row.changes()) {
            BlockPos at = shownAt(change);
            if (at != null) {
                x += at.getX() + 0.5;
                y += at.getY() + 0.5;
                z += at.getZ() + 0.5;
                top = Math.max(top, at.getY() + 1);
                only = at;
                count++;
            }
        }
        if (count > 0) {
            tour.lookAt(preview, x / count, y / count, z / count, count == 1 ? only : null, top);
        }
    }

    /** Opens the popup at the first block of a row, to go through them one at a time. */
    private void openRow(RowKey key) {
        int group = groupOf(key.template(), key.palette());
        ChangeRows.Row row = row(key);
        if (group < 0 || row == null) {
            return;
        }
        showGroup(group);
        shownRow = key;
        shownMobs = null;
        popupRow = key;
        openStep(row, 0);
        lookAtStep();
    }

    /** Shows the row's block at {@code index} in the popup, and tints only it. */
    private void openStep(ChangeRows.Row row, int index) {
        popup = new ChangePopup(row.changes().get(index), name(row), reason(row.kind()), index, row.changes().size());
        popup.placeAt(popupX(), height, font);
        layoutPopupButtons();
        tint();
    }

    /** The popup's arrows: on to the row's previous or next block. */
    private void step(int direction) {
        ChangeRows.Row row = row(popupRow);
        if (popup == null || row == null) {
            return;
        }
        PlacedStructure.Listed next = PreviewTour.stepFrom(row.changes(), popup.change, false, direction);
        if (next != null) {
            openStep(row, row.changes().indexOf(next));
            lookAtStep();
        }
    }

    /** Turns the camera to the block the popup is at. A piece still on its way is turned to once it's built. */
    private void lookAtStep() {
        BlockPos at = popup == null ? null : shownAt(popup.change);
        if (at != null) {
            tour.lookAt(preview, at);
        }
    }

    private void closePopup() {
        if (popup != null) {
            dropPopup();
            tour.end(preview);
        }
    }

    /** Closes the popup, leaving the camera where it is, as something else is shown next. */
    private void dropPopup() {
        popup = null;
        popupRow = null;
        layoutPopupButtons();
        tint();
    }

    /** Clicking the piece's name shows all its changes again, with the camera back where it was. */
    private void showWholeGroup(int index) {
        if (index != shownGroup) {
            showGroup(index);
            return;
        }
        closePopup();
        shownRow = null;
        shownMobs = null;
        tour.end(preview);
        tint();
    }

    private void layoutPopupButtons() {
        boolean open = popup != null;
        for (Button button : new Button[]{popupPrev, popupNext, popupUndo, popupShow, popupDone}) {
            if (button != null) {
                button.visible = open;
            }
        }
        if (!open || popupPrev == null) {
            return;
        }
        int rowY = popup.buttonRowY(font);
        popupPrev.setPosition(popup.x + 6, rowY);
        popupNext.setPosition(popup.x + 28, rowY);
        popupPrev.active = popupNext.active = popup.count > 1;
        popupUndo.setPosition(popup.x + 56, rowY);
        popupShow.setPosition(popup.x + 78, rowY);
        popupDone.setPosition(popup.x + SidePopup.WIDTH - 50, rowY);
    }

    /** A block's icon in a slot; air leaves the slot empty. */
    static ItemStack icon(Block block) {
        return block == Blocks.AIR ? ItemStack.EMPTY : InfoPanel.blockIcon(block);
    }

    /** What a row is, as its tooltip and popup title say: what was there and what's there now. */
    private static Component name(ChangeRows.Row row) {
        return row.before() == row.after() ? row.after().getName()
                : Component.translatable("screen.justenoughstructures.changes.row", row.before().getName(), row.after().getName());
    }

    /** Why a save leaves out changes of this kind, or null for those it keeps. */
    private static Component reason(PlacedStructure.Kind kind) {
        return switch (kind) {
            case IN_PIECE -> null;
            case OUTSIDE -> Component.translatable("screen.justenoughstructures.changes.outside");
            case CODE_BUILT -> Component.translatable("screen.justenoughstructures.changes.code_built");
            case LOCKED_JIGSAW -> Component.translatable("screen.justenoughstructures.changes.jigsaw");
        };
    }

    // ------------------------------------------------------------------ layout

    private int left() {
        return PAD + 8;
    }

    private int right() {
        return width - PAD - 8;
    }

    private int top() {
        return PAD + 24;
    }

    private int buttonsY() {
        return height - PAD - 28;
    }

    private int contentBottom() {
        return buttonsY() - 6;
    }

    private int listW() {
        return Math.max(110, Math.min(180, (width - PAD * 2) / 4));
    }

    private int listX() {
        return right() - listW();
    }

    private int previewX() {
        return left() + 1;
    }

    private int previewW() {
        return listX() - 10 - previewX();
    }

    /** The popup goes over the list, by the preview's right edge, so what it's about stays in view. */
    private int popupX() {
        return Math.max(previewX(), right() - SidePopup.WIDTH);
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (popup != null && popup.contains(mouseX, mouseY, font)) {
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
            closePopup();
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
        thumbnails.tick(List.of(changes.structure()), preview.viewport().meshing());
        if (Thumbnails.draw(g, changes.structure(), left(), PAD + 5, PICTURE)) {
            titleX += PICTURE + 4;
        }
        Gui.drawClipped(g, font, title.getString(), titleX, PAD + 9, right() - titleX, Gui.label(), false);
        // The list under the popup isn't hovered or clicked through it.
        boolean underPopup = popup != null && popup.contains(mouseX, mouseY, font);
        ui.begin(underPopup ? -1 : mouseX, underPopup ? -1 : mouseY);

        preview.renderBackdrop(g);
        if (preview.view() != null) {
            preview.render(g, partialTick, List.of());
            Component showing = Component.translatable(showingBefore ? "screen.justenoughstructures.changes.showing_before"
                    : "screen.justenoughstructures.changes.showing_after");
            g.drawString(font, showing, previewX() + 4, contentBottom() - 12, 0xFFFFFFFF, true);
            if (notice != null) {
                Gui.wrapped(g, font, notice, previewX() + 6, top() + 6, previewW() - 12, 0xFFFFB060);
            }
        } else if (shownGroup >= 0 && shownGroup < groups.size()) {
            ChangeRows.Group group = groups.get(shownGroup);
            CompletableFuture<PackToolsCodecs.Piece> asked = group.inPiece() ? pieces.get(pieceKey(group)) : null;
            boolean waiting = asked != null && !asked.isDone();
            Gui.wrapped(g, font, Component.translatable(waiting ? "screen.justenoughstructures.tools.loading" : "screen.justenoughstructures.changes.no_piece"),
                    previewX() + 6, top() + 6, previewW() - 12, 0xFFFFFFFF);
        }

        renderList(g);
        // Under the slider, whose left edge covers the end's right one.
        preview.renderSliderEnd(g);
        List<Component> tip = null;
        // The popup's buttons are drawn over it, after the rest.
        Button[] popupButtons = {popupPrev, popupNext, popupUndo, popupShow, popupDone};
        for (Button button : popupButtons) {
            button.visible = false;
        }
        super.render(g, mouseX, mouseY, partialTick);
        if (popup != null) {
            // Only what's cut short in the popup counts now: the rest is behind it.
            coverClipped();
            Gui.push(g);
            Gui.lift(g, 400);
            popup.render(g, font, mouseX, mouseY);
            layoutPopupButtons();
            for (Button button : popupButtons) {
                Gui.render(g, button, mouseX, mouseY, partialTick);
            }
            Gui.pop(g);
            tip = popup.tip();
        }
        if (tip == null) {
            tip = ui.tooltip();
        }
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

    private void renderList(GuiGraphics g) {
        int x = listX();
        int y0 = top();
        int w = listW();
        int h = contentBottom() - top();
        Gui.inset(g, x, y0, w, h, Gui.Tone.LIGHT);
        if (groups.isEmpty()) {
            Component none = Component.translatable("screen.justenoughstructures.changes.none");
            Gui.drawClipped(g, font, none.getString(), x + 6, y0 + 8, w - 12, Gui.labelSoft(), false);
            return;
        }
        rowSpots.clear();
        int top = scroller.begin(g, ui, x + 1, y0 + 1, w - 2, h - 2);
        int cw = scroller.width();
        int y = top;
        for (int i = 0; i < groups.size(); i++) {
            ChangeRows.Group group = groups.get(i);
            y += header(g, x + 1, y, cw, i, group);
            for (ChangeRows.Row row : group.rows()) {
                y += row(g, x + 1, y, cw, group, row);
            }
            for (ChangeRows.MobRow row : group.mobs()) {
                y += mobRow(g, x + 1, y, cw, group, row);
            }
        }
        scroller.end(g, ui, y - top);
    }

    /** A piece's name over its rows, or one for the changes in no piece; clicking it shows the piece. */
    private int header(GuiGraphics g, int x, int y, int w, int index, ChangeRows.Group group) {
        String name = group.inPiece() ? ToolsSection.templateName(group.template())
                : Component.translatable("screen.justenoughstructures.changes.no_piece_group").getString();
        boolean shown = index == shownGroup;
        if (!shown && ui.hovered(x, y, w, HEADER)) {
            g.fill(x, y, x + w, y + HEADER, Gui.rowHover());
        }
        Gui.fineClipped(g, font, name, x + 3, y + 3, w - 6, shown ? Gui.label() : Gui.labelSoft());
        ui.row(x, y, w, HEADER, () -> showWholeGroup(index), Component.literal(name));
        return HEADER;
    }

    /** A change from one block to another: what was there and what's there now, and buttons that act on it. */
    private int row(GuiGraphics g, int x, int y, int w, ChangeRows.Group group, ChangeRows.Row row) {
        RowKey key = RowKey.of(group, row);
        if (key.equals(shownRow)) {
            g.fill(x, y, x + w, y + ROW, Gui.rowSelected());
        } else if (ui.hovered(x, y, w, ROW)) {
            g.fill(x, y, x + w, y + ROW, Gui.rowHover());
        } else if (!row.kept()) {
            // Orange stays, so a change a save leaves out shows without hovering.
            g.fill(x, y, x + w, y + ROW, WARN_FILL);
        }
        Gui.slot(g, x + 2, y + 1);
        g.renderItem(icon(row.before()), x + 3, y + 2);
        g.drawString(font, "→", x + 22, y + 6, Gui.labelSoft(), false);
        Gui.slot(g, x + 30, y + 1);
        g.renderItem(icon(row.after()), x + 31, y + 2);
        ui.row(x, y, w, ROW, () -> openRow(key), name(row));
        rowSpots.add(new int[]{x + w / 3, y + ROW / 2});
        // Its buttons, on the right: Undo, then Show.
        int bx = x + w - 2 - ToolsUi.ICON_BUTTON;
        int by = y + (ROW - ToolsUi.BUTTON) / 2;
        ui.iconOnlyButton(g, Icons.OPEN, Component.translatable("screen.justenoughstructures.changes.show"), bx, by, true, () -> showRow(key), null);
        bx -= ToolsUi.ICON_BUTTON + 2;
        ui.iconOnlyButton(g, Icons.UNDO_SMALL, Component.translatable("screen.justenoughstructures.changes.undo"), bx, by, true, () -> undo(row.changes()), null);
        // The Blocks tab's tooltip, over the rest of the row.
        int count = row.changes().size();
        List<Component> notes = new ArrayList<>();
        notes.add(count == 1 ? Component.translatable("screen.justenoughstructures.changes.one_block")
                : Component.translatable("screen.justenoughstructures.changes.blocks", count));
        if (reason(row.kind()) != null) {
            notes.add(reason(row.kind()));
        }
        ui.tooltip(x, y, bx - 2 - x, ROW, InfoPanel.blockTooltip(name(row), notes, row.before(), row.after()).toArray(Component[]::new));
        return ROW;
    }

    /**
     * Mobs of one type added or taken out: an empty slot then the mob's egg for those added, the other way
     * round for those taken out. Discard puts them back; they have no Undo of their own.
     */
    private int mobRow(GuiGraphics g, int x, int y, int w, ChangeRows.Group group, ChangeRows.MobRow row) {
        MobKey key = MobKey.of(group, row);
        if (key.equals(shownMobs)) {
            g.fill(x, y, x + w, y + ROW, Gui.rowSelected());
        } else if (ui.hovered(x, y, w, ROW)) {
            g.fill(x, y, x + w, y + ROW, Gui.rowHover());
        }
        ItemStack mob = ToolsSpawners.mobIcon(row.type().toString());
        Gui.slot(g, x + 2, y + 1);
        g.renderItem(row.added() ? ItemStack.EMPTY : mob, x + 3, y + 2);
        g.drawString(font, "→", x + 22, y + 6, Gui.labelSoft(), false);
        Gui.slot(g, x + 30, y + 1);
        g.renderItem(row.added() ? mob : ItemStack.EMPTY, x + 31, y + 2);
        Component name = StructureNames.mob(row.type().toString());
        ui.row(x, y, w, ROW, () -> showMobs(key), name);
        rowSpots.add(new int[]{x + w / 3, y + ROW / 2});
        int bx = x + w - 2 - ToolsUi.ICON_BUTTON;
        int by = y + (ROW - ToolsUi.BUTTON) / 2;
        ui.iconOnlyButton(g, Icons.OPEN, Component.translatable("screen.justenoughstructures.changes.show"), bx, by, true, () -> showMobs(key), null);
        int count = row.mobs().size();
        Component[] tip = count == 1 ? new Component[]{name} : new Component[]{name, Component.translatable("screen.justenoughstructures.changes.mobs", count)};
        ui.tooltip(x, y, bx - 2 - x, ROW, tip);
        return ROW;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        thumbnails.close();
        preview.close();
        after = null;
        before = null;
        super.removed();
    }
}
