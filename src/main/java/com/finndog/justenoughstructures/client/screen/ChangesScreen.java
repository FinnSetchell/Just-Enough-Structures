package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.capture.SandboxTerrain;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.client.render.Highlight;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.client.render.StructureViewport;
import com.finndog.justenoughstructures.network.EditCodecs;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.mojang.blaze3d.platform.InputConstants;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The changes made in an edit plot, to look over before saving: the structure as it is now, or as it
 * was, with the changes of the row picked tinted, blue where a save keeps them and orange where it
 * leaves them out. Opened by {@code /jes edit changes}, from the button in the edit help.
 */
public final class ChangesScreen extends BackdropScreen {
    private static final int PAD = 6;
    private static final int ROW = 24;
    private static final int WARN_FILL = 0x30FF9A2E;

    private final EditCodecs.Changes changes;
    private final List<ChangeRows.Row> rows;
    private final StructurePreview preview = new StructurePreview();
    private final Scroll scroll = new Scroll(ROW);
    /** Where the preview's first block is in the world. */
    private BlockPos origin = BlockPos.ZERO;
    private Vec3i size = Vec3i.ZERO;
    private SnapshotView after;
    private SnapshotView before;
    private boolean showingBefore;
    private int selected;
    private boolean pressedInPreview;
    private HeldBar heldBar;
    private Button beforeButton;
    private Button afterButton;

    public ChangesScreen(EditCodecs.Changes changes) {
        super(Component.translatable("screen.justenoughstructures.changes.title", StructureNames.structure(changes.structure())));
        this.changes = changes;
        this.rows = ChangeRows.of(changes.listed());
    }

    @Override
    protected void init() {
        if (after == null && minecraft.level != null) {
            build(minecraft.level);
        }
        preview.setBounds(previewX(), top(), previewW(), contentBottom() - top());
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
        Component save = Component.translatable("screen.justenoughstructures.changes.save", ChangeRows.kept(rows));
        int saveW = font.width(save) + 16;
        // Both stay on with nothing listed: mobs changed aren't listed yet, and a save or discard takes them too.
        addRenderableWidget(Button.builder(save, b -> run("jes edit save")).bounds(right() - saveW, y, saveW, 20).build());
        int discardW = buttonWidth("screen.justenoughstructures.changes.discard");
        addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.changes.discard"), b -> run("jes edit discard"))
                .bounds(right() - saveW - 2 - discardW, y, discardW, 20).build());
        updateButtons();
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

    // ------------------------------------------------------------------ the preview

    /**
     * The two versions of the structure: the blocks in the plot as this game sees them, with each
     * change as the server has it, and the same with each change undone. A kept change is put in at
     * every copy the structure shows; changes outside the structure are added as single blocks, so
     * the grid of pieces beside it stays out.
     */
    private void build(ClientLevel level) {
        BoundingBox shown = changes.shown();
        int minX = shown.minX(), minY = shown.minY(), minZ = shown.minZ();
        int maxX = shown.maxX(), maxY = shown.maxY(), maxZ = shown.maxZ();
        List<PlacedStructure.Listed> placed = new ArrayList<>(changes.copies());
        for (PlacedStructure.Listed change : changes.listed()) {
            BlockPos pos = change.world();
            // Kept ones are in the copies; a locked jigsaw's copy in the grid isn't shown.
            if (change.kind() == PlacedStructure.Kind.IN_PIECE || change.spot() != null && !shown.isInside(pos)) {
                continue;
            }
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
                placed.add(change);
            }
        }
        origin = new BlockPos(minX, minY, minZ);
        size = new Vec3i(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);

        Long2ObjectMap<BlockState> states = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<CompoundTag> data = new Long2ObjectLinkedOpenHashMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = shown.minX(); x <= shown.maxX(); x++) {
            for (int y = shown.minY(); y <= shown.maxY(); y++) {
                for (int z = shown.minZ(); z <= shown.maxZ(); z++) {
                    pos.set(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    // The plot keeps the pieces' jigsaw blocks, which a placed structure never shows; they'd
                    // cover the tints. One a change is about is put back below.
                    if (state.isAir() || state.is(Blocks.JIGSAW)) {
                        continue;
                    }
                    long key = pos.asLong();
                    states.put(key, state);
                    BlockEntity blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
                    if (blockEntity != null) {
                        //? if >=1.21 {
                        /*data.put(key, blockEntity.saveWithFullMetadata(level.registryAccess()));
                        *///?} else {
                        data.put(key, blockEntity.saveWithFullMetadata());
                        //?}
                    }
                }
            }
        }
        after = view(level, states, data, placed, false);
        before = view(level, states, data, placed, true);
        preview.setView(after);
        select(0);
    }

    private SnapshotView view(ClientLevel level, Long2ObjectMap<BlockState> blocks, Long2ObjectMap<CompoundTag> blockData,
                              List<PlacedStructure.Listed> placed, boolean undone) {
        Long2ObjectMap<BlockState> states = new Long2ObjectLinkedOpenHashMap<>(blocks);
        Long2ObjectMap<CompoundTag> data = new Long2ObjectLinkedOpenHashMap<>(blockData);
        for (PlacedStructure.Listed change : placed) {
            long key = change.world().asLong();
            BlockState state = undone ? change.before() : change.after();
            CompoundTag tag = undone ? change.beforeData() : change.afterData();
            if (state == null || state.isAir()) {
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
        List<BlockState> palette = new ArrayList<>();
        Object2IntOpenHashMap<BlockState> paletteIndex = new Object2IntOpenHashMap<>();
        int[] positions = new int[states.size()];
        int[] indices = new int[states.size()];
        List<CompoundTag> blockEntities = new ArrayList<>();
        int i = 0;
        for (Long2ObjectMap.Entry<BlockState> entry : states.long2ObjectEntrySet()) {
            BlockPos at = BlockPos.of(entry.getLongKey());
            BlockState state = entry.getValue();
            int index = paletteIndex.getOrDefault(state, -1);
            if (index < 0) {
                index = palette.size();
                palette.add(state);
                paletteIndex.put(state, index);
            }
            int x = at.getX() - origin.getX(), y = at.getY() - origin.getY(), z = at.getZ() - origin.getZ();
            positions[i] = StructureSnapshot.pack(x, y, z);
            indices[i++] = index;
            CompoundTag tag = data.get(entry.getLongKey());
            if (tag != null && state.hasBlockEntity()) {
                CompoundTag local = tag.copy();
                local.putInt("x", x);
                local.putInt("y", y);
                local.putInt("z", z);
                blockEntities.add(local);
            }
        }
        StructureSnapshot snapshot = new StructureSnapshot(changes.structure(), 0, SandboxTerrain.LAND, origin, size, palette, positions, indices,
                blockEntities, List.of(), 1);
        SnapshotView view = new SnapshotView(snapshot);
        view.createRenderables(level);
        return view;
    }

    /** Shows the structure with its changes undone, or as it is now, from where the camera is and with the layers as they are. */
    private void show(boolean undone) {
        SnapshotView next = undone ? before : after;
        if (next == null || next == preview.view()) {
            return;
        }
        StructureViewport.Camera camera = preview.viewport().camera();
        int layers = preview.view().sliceY();
        preview.setView(next);
        preview.viewport().setCamera(camera);
        preview.setLayers(layers);
        showingBefore = undone;
        updateButtons();
    }

    private void updateButtons() {
        if (beforeButton != null) {
            beforeButton.active = before != null && !showingBefore;
            afterButton.active = after != null && showingBefore;
        }
    }

    /** Picks a row and tints its changes where the preview shows them, a kept one at each of its copies. */
    private void select(int row) {
        selected = row;
        if (row < 0 || row >= rows.size()) {
            preview.setHighlight(null);
            return;
        }
        ChangeRows.Row picked = rows.get(row);
        List<PlacedStructure.Listed> shownAt = picked.changes();
        if (picked.kept()) {
            Set<PlacedStructure.Spot> spots = new HashSet<>();
            picked.changes().forEach(change -> spots.add(change.spot()));
            shownAt = changes.copies().stream().filter(copy -> spots.contains(copy.spot())).toList();
        }
        LongSet positions = new LongOpenHashSet();
        for (PlacedStructure.Listed change : shownAt) {
            BlockPos local = change.world().subtract(origin);
            if (local.getX() >= 0 && local.getY() >= 0 && local.getZ() >= 0
                    && local.getX() < size.getX() && local.getY() < size.getY() && local.getZ() < size.getZ()) {
                positions.add(local.asLong());
            }
        }
        preview.highlight(positions, picked.kept() ? Highlight.Tint.YOURS : Highlight.Tint.MODS);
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
        return Math.max(150, Math.min(260, (width - PAD * 2) * 2 / 5));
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

    // ------------------------------------------------------------------ input

    private int rowAt(double mouseX, double mouseY) {
        if (mouseX < listX() || mouseX >= listX() + listW() || mouseY < top() + 1 || mouseY >= contentBottom() - 1) {
            return -1;
        }
        int row = (int) ((mouseY - top() - 1 + scroll.top()) / ROW);
        return row < rows.size() ? row : -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT) {
            fitScroll();
            heldBar = HeldBar.at(scroll, mouseX, mouseY, listX() + listW() - 1, top() + 1, contentBottom() - top() - 2);
            if (heldBar != null) {
                return true;
            }
            int row = rowAt(mouseX, mouseY);
            if (row >= 0) {
                Gui.clickSound();
                select(row);
                return true;
            }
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
        if (heldBar != null) {
            heldBar.dragTo(mouseY);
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
        if (heldBar != null) {
            heldBar.letGo();
            heldBar = null;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (preview.view() != null && preview.contains(mouseX, mouseY)) {
            preview.viewport().zoom(delta);
            return true;
        }
        if (mouseX >= listX() && mouseX < listX() + listW() && mouseY >= top() && mouseY < contentBottom()) {
            fitScroll();
            scroll.wheel(delta);
            return true;
        }
        // The layer slider takes the wheel too.
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    private void fitScroll() {
        scroll.fit(contentBottom() - top() - 2, rows.size() * ROW);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        backdrop(g);
        Gui.panel(g, PAD, PAD, width - PAD * 2, height - PAD * 2);
        Gui.drawClipped(g, font, title.getString(), left(), PAD + 9, right() - left(), Gui.label(), false);

        preview.renderBackdrop(g);
        preview.render(g, partialTick, List.of());
        Component showing = Component.translatable(showingBefore ? "screen.justenoughstructures.changes.showing_before"
                : "screen.justenoughstructures.changes.showing_after");
        g.drawString(font, showing, previewX() + 4, contentBottom() - 12, 0xFFFFFFFF, true);

        renderList(g, mouseX, mouseY);
        // Under the slider, whose left edge covers the end's right one.
        preview.renderSliderEnd(g);
        super.render(g, mouseX, mouseY, partialTick);
        Gui.push(g);
        Gui.lift(g, 600);
        clippedTooltip(g, mouseX, mouseY);
        Gui.pop(g);
    }

    private void renderList(GuiGraphics g, int mouseX, int mouseY) {
        int x = listX();
        int y0 = top();
        int h = contentBottom() - top();
        int w = listW();
        Gui.inset(g, x, y0, w, h, Gui.Tone.LIGHT);
        fitScroll();
        if (rows.isEmpty()) {
            Component none = Component.translatable("screen.justenoughstructures.changes.none");
            Gui.drawClipped(g, font, none.getString(), x + 6, y0 + 8, w - 12, Gui.labelSoft(), false);
            return;
        }
        int room = scroll.scrolls() ? 6 : 0;
        int hovered = rowAt(mouseX, mouseY);
        Gui.scissor(g, x + 1, y0 + 1, x + w - 1, y0 + h - 1);
        int y = y0 + 1 - scroll.top();
        for (int i = 0; i < rows.size(); i++, y += ROW) {
            if (y + ROW < y0 || y > y0 + h) {
                continue;
            }
            ChangeRows.Row row = rows.get(i);
            if (i == selected) {
                g.fill(x + 1, y, x + w - 1, y + ROW, Gui.rowSelected());
            } else if (i == hovered) {
                g.fill(x + 1, y, x + w - 1, y + ROW, Gui.rowHover());
            } else if (!row.kept()) {
                g.fill(x + 1, y, x + w - 1, y + ROW, WARN_FILL);
            }
            boolean same = row.before() == row.after();
            g.renderItem(new ItemStack(row.before()), x + 4, y + 4);
            int textX = x + 24;
            if (!same) {
                g.drawString(font, "\u2192", x + 22, y + 8, Gui.labelSoft(), false);
                g.renderItem(new ItemStack(row.after()), x + 30, y + 4);
                textX = x + 50;
            }
            Component name = same ? row.after().getName()
                    : Component.translatable("screen.justenoughstructures.changes.row", row.before().getName(), row.after().getName());
            Gui.drawClipped(g, font, name.getString(), textX, y + 3, x + w - 4 - room - textX, Gui.label(), false);
            Gui.drawClipped(g, font, subline(row).getString(), textX, y + 13, x + w - 4 - room - textX,
                    row.kept() ? Gui.labelSoft() : Gui.ink(0xFF8A4A00, 0xFFFFB060), false);
        }
        Gui.endScissor(g);
        Gui.scrollbar(g, x + w - 5, y0 + 1, h - 2, scroll.offset(), scroll.most());
    }

    /** How many blocks a row is, and for those a save leaves out, why. */
    private static Component subline(ChangeRows.Row row) {
        int count = row.changes().size();
        Component blocks = count == 1 ? Component.translatable("screen.justenoughstructures.changes.one_block")
                : Component.translatable("screen.justenoughstructures.changes.blocks", count);
        return switch (row.kind()) {
            case IN_PIECE -> blocks;
            case OUTSIDE -> Component.translatable("screen.justenoughstructures.changes.outside", blocks);
            case CODE_BUILT -> Component.translatable("screen.justenoughstructures.changes.code_built", blocks);
            case LOCKED_JIGSAW -> Component.translatable("screen.justenoughstructures.changes.jigsaw", blocks);
        };
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        preview.close();
        after = null;
        before = null;
        super.removed();
    }
}
