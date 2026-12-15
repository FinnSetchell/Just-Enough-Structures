package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.client.Thumbnails;
import com.finndog.justenoughstructures.client.render.Highlight;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.client.render.StructureViewport;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.Choices;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.mojang.blaze3d.platform.InputConstants;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Choosing, for each of a structure's changes that no longer fit after an update, whether to keep
 * yours or take the mod's, with the piece of the change picked shown as it was before the update,
 * with yours, or as the mod has it now. A piece the mod removed only has Remove them. Done sends every
 * choice at once, and the server reloads once it has made them.
 */
public final class ChoicesScreen extends BackdropScreen {
    private static final int PAD = 6;
    private static final int ROW_LINES = 3;
    /** How big the structure's picture beside the title is: the browser list's size, as it can't be drawn bigger. */
    private static final int PICTURE = 16;
    /** Loads the structure's picture for beside the title, as the browser's list does. */
    private final ThumbnailQueue thumbnails = new ThumbnailQueue();

    /** The three ways the preview shows a piece. */
    private enum Showing {
        BEFORE("before"), YOURS("yours"), MODS("mods");

        final String key;

        Showing(String key) {
            this.key = "screen.justenoughstructures.choices." + key;
        }
    }

    /** A piece the mod removed, with its changes, which can only all be removed. */
    private record Gone(ResourceLocation piece, List<Misfits.Misfit> misfits) {
    }

    private final PackToolsScreen parent;
    private final PackToolsState state;
    private final NeedsLook.Entry entry;
    private final List<Misfits.Misfit> rows = new ArrayList<>();
    private final List<Gone> gone = new ArrayList<>();
    private final Map<Misfits.Misfit, Choices.Choice> picked = new HashMap<>();
    private final Map<String, CompletableFuture<PackToolsCodecs.Piece>> pieces = new HashMap<>();
    private final Map<Showing, SnapshotView> views = new LinkedHashMap<>();
    private final StructurePreview preview = new StructurePreview();
    private final ToolsUi ui;
    private final Scroller scroller = new Scroller();
    private final Map<Showing, Button> viewButtons = new LinkedHashMap<>();
    private Showing showing = Showing.YOURS;
    /** The row picked, or -1 for none. */
    private int selected = -1;
    /** The piece and palette the views are of, as {@link #pieceKey} gives it, or null. */
    private String shownPiece;
    private Button done;
    private boolean pressedInPreview;
    private boolean sent;

    public ChoicesScreen(PackToolsScreen parent, PackToolsState state, NeedsLook.Entry entry) {
        super(Component.translatable("screen.justenoughstructures.choices.title", entry.structure() != null
                ? StructureNames.structure(entry.structure()) : ToolsSection.templateName(entry.piece())));
        this.parent = parent;
        this.state = state;
        this.entry = entry;
        this.ui = new ToolsUi(net.minecraft.client.Minecraft.getInstance().font);
        Map<ResourceLocation, List<Misfits.Misfit>> gonePieces = new LinkedHashMap<>();
        for (Misfits.Misfit misfit : entry.misfits()) {
            if (misfit.reason() == Misfits.Reason.NO_PIECE) {
                gonePieces.computeIfAbsent(misfit.template(), piece -> new ArrayList<>()).add(misfit);
            } else {
                rows.add(misfit);
            }
        }
        gonePieces.forEach((piece, misfits) -> gone.add(new Gone(piece, List.copyOf(misfits))));
    }

    @Override
    protected void init() {
        preview.setBounds(previewX(), top(), previewW(), contentBottom() - top());
        int y = buttonsY();
        // Done and Cancel first, so on a narrow screen nothing is over them.
        Component doneLabel = Component.translatable("gui.done");
        int doneW = font.width(doneLabel) + 16;
        done = addRenderableWidget(Button.builder(doneLabel, b -> send()).bounds(right() - doneW, y, doneW, 20).build());
        Component cancel = Component.translatable("gui.cancel");
        int cancelW = font.width(cancel) + 16;
        addRenderableWidget(Button.builder(cancel, b -> onClose()).bounds(right() - doneW - 2 - cancelW, y, cancelW, 20).build());
        int x = previewX() - 1;
        // The view buttons share what room is left before them, each as wide as its label where they fit.
        int room = right() - doneW - 2 - cancelW - 6 - x;
        int wanted = 0;
        for (Showing each : Showing.values()) {
            wanted += font.width(Component.translatable(each.key)) + 16 + 2;
        }
        viewButtons.clear();
        for (Showing each : Showing.values()) {
            Component label = Component.translatable(each.key);
            int w = wanted <= room ? font.width(label) + 16 : Math.max(20, room / Showing.values().length - 2);
            Button button = addRenderableWidget(Button.builder(label, b -> show(each)).bounds(x, y, w, 20).build());
            viewButtons.put(each, button);
            x += button.getWidth() + 2;
        }
        x += 2 + StructurePreview.LAYERS_ICON_ROOM;
        int sliderRight = previewX() + previewW() + 1;
        AbstractSliderButton slider = preview.slider(x, y, Math.max(1, sliderRight - x), 20);
        if (sliderRight - x >= 40) {
            addRenderableWidget(slider);
        } else {
            slider.visible = false;
        }
        if (selected < 0) {
            select(rows.isEmpty() ? -1 : 0);
        }
        updateButtons();
    }

    private void updateButtons() {
        viewButtons.forEach((each, button) -> button.active = each != showing && views.containsKey(each));
        if (done != null) {
            done.active = !picked.isEmpty() && !sent;
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /** Sends every choice at once; Pack tools says what came of it. */
    private void send() {
        List<Choices.Pick> picks = new ArrayList<>();
        picked.forEach((misfit, choice) -> picks.add(new Choices.Pick(misfit.kind(), misfit.template(), misfit.palette(), misfit.pos(), choice)));
        sent = true;
        updateButtons();
        PackToolsRequests.choose(picks).thenAccept(reply -> minecraft.execute(() -> {
            // Back to Pack tools only from here: the player may have gone on elsewhere meanwhile.
            if (minecraft.screen == this) {
                minecraft.setScreen(parent);
            }
            parent.repliedBeforeReload(reply, "choices.done");
        }));
    }

    // ------------------------------------------------------------------ choosing

    private void pick(Misfits.Misfit misfit, Choices.Choice choice) {
        // Picking the one already picked takes it back.
        if (picked.get(misfit) == choice) {
            picked.remove(misfit);
        } else {
            picked.put(misfit, choice);
        }
        updateButtons();
    }

    private void pickAll(Choices.Choice choice) {
        for (Misfits.Misfit misfit : rows) {
            if (choice != Choices.Choice.MINE || Choices.canKeep(misfit.reason())) {
                picked.put(misfit, choice);
            }
        }
        updateButtons();
    }

    private void removeGone(Gone piece) {
        boolean all = piece.misfits().stream().allMatch(misfit -> picked.get(misfit) == Choices.Choice.MODS);
        piece.misfits().forEach(misfit -> {
            if (all) {
                picked.remove(misfit);
            } else {
                picked.put(misfit, Choices.Choice.MODS);
            }
        });
        updateButtons();
    }

    // ------------------------------------------------------------------ the preview

    /** Picks a row, shows its piece and tints its spot. */
    private void select(int row) {
        selected = row;
        if (row < 0 || row >= rows.size()) {
            shownPiece = null;
            views.clear();
            preview.setView(null);
            updateButtons();
            return;
        }
        Misfits.Misfit misfit = rows.get(row);
        String key = pieceKey(misfit);
        if (!key.equals(shownPiece)) {
            shownPiece = key;
            views.clear();
            preview.setView(null);
            updateButtons();
            pieces.computeIfAbsent(key, k -> PackToolsRequests.piece(misfit.template(), Math.max(0, misfit.palette())))
                    .thenAccept(piece -> minecraft.execute(() -> {
                        if (minecraft.screen == this && key.equals(shownPiece)) {
                            build(piece);
                            tint();
                        }
                    }));
        } else {
            tint();
        }
    }

    /** A mob, chest or spawner change is for every palette, so its preview shows the first. */
    private static String pieceKey(Misfits.Misfit misfit) {
        return misfit.template() + "#" + Math.max(0, misfit.palette());
    }

    /** Tints the picked row's spot. A mob change's spot is where the mob stands. */
    private void tint() {
        if (selected < 0 || selected >= rows.size()) {
            return;
        }
        Misfits.Misfit misfit = rows.get(selected);
        BlockPos at = misfit.pos();
        if (misfit.kind() == Misfits.Kind.MOB) {
            MobPatches.Patch mob = state.mobs().stream().filter(patch -> patch.template().equals(misfit.template()) && patch.pos().equals(misfit.pos()))
                    .findFirst().orElse(null);
            at = mob == null ? null : BlockPos.containing(mob.at());
        }
        LongSet positions = new LongOpenHashSet();
        if (at != null) {
            positions.add(at.asLong());
        }
        preview.highlight(positions, Highlight.Tint.MODS);
    }

    /**
     * The piece as it was before the update, with your changes, and as the mod has it now. The server
     * sends it as loaded, with each change that fits in it and each that doesn't left out; a block
     * change's block from before is what it was made against, so before the update is right at the
     * changed spots.
     */
    private void build(PackToolsCodecs.Piece piece) {
        views.clear();
        if (piece.blocks().isEmpty() || minecraft.level == null) {
            updateButtons();
            return;
        }
        Long2ObjectMap<BlockState> states = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<CompoundTag> data = new Long2ObjectLinkedOpenHashMap<>();
        for (PackToolsCodecs.PieceBlock block : piece.blocks()) {
            // Air, and the jigsaws a placed piece never shows, are left out.
            if (block.state().isAir() || block.state().is(Blocks.JIGSAW) || block.state().is(Blocks.STRUCTURE_VOID)) {
                continue;
            }
            states.put(block.pos().asLong(), block.state());
            if (block.nbt() != null) {
                data.put(block.pos().asLong(), block.nbt());
            }
        }
        Set<BlockPos> misfitting = new HashSet<>();
        state.misfits().stream().filter(misfit -> misfit.kind() == Misfits.Kind.BLOCK && misfit.template().equals(piece.template())
                && misfit.palette() == piece.palette()).forEach(misfit -> misfitting.add(misfit.pos()));
        Map<Showing, Long2ObjectMap<BlockState>> shownStates = new LinkedHashMap<>();
        Map<Showing, Long2ObjectMap<CompoundTag>> shownData = new LinkedHashMap<>();
        for (Showing each : Showing.values()) {
            shownStates.put(each, new Long2ObjectLinkedOpenHashMap<>(states));
            shownData.put(each, new Long2ObjectLinkedOpenHashMap<>(data));
        }
        for (BlockPatches.Patch patch : state.blocks()) {
            if (!patch.template().equals(piece.template()) || patch.palette() != piece.palette()) {
                continue;
            }
            if (!inside(patch.pos(), piece.size())) {
                continue;
            }
            long key = patch.pos().asLong();
            boolean fits = !misfitting.contains(patch.pos());
            // The loaded piece has a change that fits, and the mod's block where one doesn't.
            put(shownStates.get(Showing.BEFORE), shownData.get(Showing.BEFORE), key, patch.original(), patch.originalNbt());
            put(shownStates.get(Showing.YOURS), shownData.get(Showing.YOURS), key, patch.block(), patch.nbt());
            if (fits) {
                put(shownStates.get(Showing.MODS), shownData.get(Showing.MODS), key, patch.original(), patch.originalNbt());
            }
        }
        StructureViewport.Camera camera = preview.view() == null ? null : preview.viewport().camera();
        for (Showing each : Showing.values()) {
            views.put(each, PreviewBlocks.view(piece.template(), minecraft.level, BlockPos.ZERO, piece.size(), shownStates.get(each), shownData.get(each)));
        }
        SnapshotView old = preview.view();
        preview.setView(views.get(showing));
        if (camera != null && old != null) {
            preview.viewport().setCamera(camera);
        }
        updateButtons();
    }

    private static boolean inside(BlockPos pos, Vec3i size) {
        return pos.getX() >= 0 && pos.getY() >= 0 && pos.getZ() >= 0 && pos.getX() < size.getX() && pos.getY() < size.getY() && pos.getZ() < size.getZ();
    }

    private static void put(Long2ObjectMap<BlockState> states, Long2ObjectMap<CompoundTag> data, long key, BlockState state, CompoundTag nbt) {
        if (state == null || state.isAir()) {
            states.remove(key);
        } else {
            states.put(key, state);
        }
        if (nbt == null) {
            data.remove(key);
        } else {
            data.put(key, nbt);
        }
    }

    /** Shows the piece another way, from where the camera is and with the layers as they are. */
    private void show(Showing next) {
        SnapshotView view = views.get(next);
        showing = next;
        if (view != null && view != preview.view() && preview.view() != null) {
            StructureViewport.Camera camera = preview.viewport().camera();
            int layers = preview.view().sliceY();
            preview.setView(view);
            preview.viewport().setCamera(camera);
            preview.setLayers(layers);
            tint();
        }
        updateButtons();
    }

    // ------------------------------------------------------------------ what each row says

    /** Where a change is: its kind and spot, after its piece's name when the structure has several pieces. */
    private Component where(Misfits.Misfit misfit) {
        Component spot = Component.translatable(switch (misfit.kind()) {
            case BLOCK -> "screen.justenoughstructures.tools.misfit.block";
            case CONTAINER -> "screen.justenoughstructures.tools.misfit.container";
            case SPAWNER -> "screen.justenoughstructures.tools.misfit.spawner";
            case MOB -> "screen.justenoughstructures.tools.misfit.mob";
        }, misfit.pos().toShortString());
        boolean onePiece = entry.misfits().stream().map(Misfits.Misfit::template).distinct().count() == 1;
        return onePiece ? spot : Component.translatable("screen.justenoughstructures.tools.chest_name", ToolsSection.templateName(misfit.template()), spot);
    }

    /** What your change makes the spot. */
    private Component yours(Misfits.Misfit misfit) {
        return switch (misfit.kind()) {
            case BLOCK -> state.blocks().stream().filter(patch -> same(misfit, patch.template(), patch.palette(), patch.pos())).findFirst()
                    .map(patch -> blockName(patch.block())).orElse(nothing());
            case CONTAINER -> state.patches().stream().filter(patch -> same(misfit, patch.template(), Misfits.Kind.CONTAINER, patch.pos())).findFirst()
                    .map(patch -> (Component) Component.literal(StructureNames.lootTable(patch.table().toString()))).orElse(nothing());
            case SPAWNER -> state.spawners().stream().filter(patch -> same(misfit, patch.template(), Misfits.Kind.SPAWNER, patch.pos())).findFirst()
                    .map(patch -> StructureNames.mob(patch.mob())).orElse(nothing());
            case MOB -> state.mobs().stream().filter(patch -> patch.template().equals(misfit.template()) && patch.pos().equals(misfit.pos())).findFirst()
                    .map(patch -> (Component) Component.translatable("screen.justenoughstructures.choices.taken_out", StructureNames.mob(patch.type().toString())))
                    .orElse(nothing());
        };
    }

    private static boolean same(Misfits.Misfit misfit, ResourceLocation template, int palette, BlockPos pos) {
        return misfit.template().equals(template) && misfit.palette() == palette && misfit.pos().equals(pos);
    }

    private static boolean same(Misfits.Misfit misfit, ResourceLocation template, Misfits.Kind kind, BlockPos pos) {
        return misfit.kind() == kind && misfit.template().equals(template) && misfit.pos().equals(pos);
    }

    /** What the mod has at the spot now, as the server described it. */
    private static Component mods(Misfits.Misfit misfit) {
        String now = misfit.now();
        if (now.isEmpty()) {
            return nothing();
        }
        int space = now.indexOf(' ');
        String rest = space < 0 ? "" : now.substring(space + 1);
        return switch (misfit.kind()) {
            case CONTAINER -> rest.isEmpty() || rest.startsWith("{") ? blockName(now) : Component.literal(StructureNames.lootTable(rest));
            case SPAWNER -> rest.isEmpty() ? blockName(now) : StructureNames.mob(rest);
            default -> blockName(now);
        };
    }

    /** A block's name from how the server writes one, "minecraft:oak_stairs[facing=east] {...}". */
    private static Component blockName(String described) {
        String id = described.split("[\\[ {]", 2)[0];
        ResourceLocation parsed = ResourceLocation.tryParse(id);
        return parsed == null ? Component.literal(id) : Regs.value(BuiltInRegistries.BLOCK, parsed).getName();
    }

    private static Component blockName(BlockState state) {
        return state == null || state.isAir() ? nothing() : state.getBlock().getName();
    }

    private static Component nothing() {
        return Component.translatable("screen.justenoughstructures.tools.misfit.nothing");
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
        return Math.max(170, Math.min(300, (width - PAD * 2) * 2 / 5));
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

    private int rowHeight() {
        return ROW_LINES * 10 + 6;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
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
            preview.viewport().zoom(delta);
            return true;
        }
        // The list, then the layer slider.
        return scroller.scroll(mouseX, mouseY, delta) || super.mouseScrolled(mouseX, mouseY, delta);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        backdrop(g);
        Gui.panel(g, PAD, PAD, width - PAD * 2, height - PAD * 2);
        ui.begin(mouseX, mouseY);
        String summary = Component.translatable("screen.justenoughstructures.choices.summary", entry.fit(), entry.misfits().size()).getString();
        int titleW = Math.min(font.width(title), right() - left());
        // The structure's picture, where there's one, as small as the browser list has it.
        int titleX = left();
        if (entry.structure() != null) {
            thumbnails.tick(List.of(entry.structure()), preview.viewport().meshing());
        }
        if (entry.structure() != null && Thumbnails.draw(g, entry.structure(), left(), PAD + 5, PICTURE)) {
            titleX += PICTURE + 4;
        }
        titleW = Math.min(titleW, right() - titleX);
        Gui.drawClipped(g, font, title.getString(), titleX, PAD + 9, right() - titleX, Gui.label(), false);
        Gui.fineClipped(g, font, summary, titleX + titleW + 8, PAD + 10, right() - titleX - titleW - 8, Gui.labelSoft());

        preview.renderBackdrop(g);
        if (preview.view() != null && !views.isEmpty()) {
            preview.render(g, partialTick, List.of());
            g.drawString(font, Component.translatable(showing.key), previewX() + 4, contentBottom() - 12, 0xFFFFFFFF, true);
        } else {
            Component note = selected < 0 ? Component.translatable("screen.justenoughstructures.choices.no_preview")
                    : pieces.containsKey(shownPiece) && pieces.get(shownPiece).isDone() ? Component.translatable("screen.justenoughstructures.choices.no_preview")
                    : Component.translatable("screen.justenoughstructures.tools.loading");
            Gui.wrapped(g, font, note, previewX() + 6, top() + 6, previewW() - 12, 0xFFFFFFFF);
        }

        renderList(g, mouseX, mouseY);
        preview.renderSliderEnd(g);
        super.render(g, mouseX, mouseY, partialTick);
        Gui.push(g);
        Gui.lift(g, 600);
        List<Component> tip = ui.tooltip();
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

    private void renderList(GuiGraphics g, int mouseX, int mouseY) {
        int x = listX();
        int y0 = top();
        int w = listW();
        // The buttons for every change at once sit under the list.
        int bulkY = contentBottom() - ToolsUi.BUTTON;
        int h = bulkY - 4 - y0;
        Gui.inset(g, x, y0, w, h, Gui.Tone.LIGHT);
        int top = scroller.begin(g, ui, x + 1, y0 + 1, w - 2, h - 2);
        int cw = scroller.width();
        int y = top;
        for (Gone piece : gone) {
            y += goneRow(g, x + 1, y, cw, piece);
        }
        for (int i = 0; i < rows.size(); i++) {
            y += row(g, x + 1, y, cw, i);
        }
        scroller.end(g, ui, y - top);

        Component allMods = Component.translatable("screen.justenoughstructures.choices.all_mods");
        Component allMine = Component.translatable("screen.justenoughstructures.choices.all_mine");
        // Each as wide as its label, or half the list each where both don't fit.
        boolean fit = ui.buttonWidth(allMods) + 2 + ui.buttonWidth(allMine) <= w;
        int modsW = fit ? ui.buttonWidth(allMods) : (w - 2) / 2;
        int mineW = fit ? ui.buttonWidth(allMine) : w - 2 - modsW;
        int bx = x + w - modsW;
        ui.button(g, allMods, bx, bulkY, modsW, ToolsUi.BUTTON, !rows.isEmpty(), () -> pickAll(Choices.Choice.MODS));
        bx -= 2 + mineW;
        ui.button(g, allMine, bx, bulkY, mineW, ToolsUi.BUTTON, rows.stream().anyMatch(misfit -> Choices.canKeep(misfit.reason())),
                () -> pickAll(Choices.Choice.MINE));
    }

    /** A change: where it is, yours and the mod's, and Mine and The mod's to choose between. Returns its height. */
    private int row(GuiGraphics g, int x, int y, int w, int index) {
        Misfits.Misfit misfit = rows.get(index);
        int h = rowHeight();
        if (index == selected) {
            g.fill(x, y, x + w, y + h, 0x30FF9A2E);
            Gui.outlined(g, x, y, w, h, 0xFFB06200, 0);
        } else if (ui.hovered(x, y, w, h)) {
            g.fill(x, y, x + w, y + h, Gui.rowHover());
        }
        ui.row(x, y, w, h, () -> select(index), where(misfit));
        Choices.Choice choice = picked.get(misfit);
        String mineLabel = Component.translatable("screen.justenoughstructures.choices.mine").getString();
        String modsLabel = Component.translatable("screen.justenoughstructures.choices.theirs").getString();
        int chipsW = Math.max(Gui.fineWidth(font, mineLabel), Gui.fineWidth(font, modsLabel)) + 6;
        int chipX = x + w - chipsW - 4;
        boolean canKeep = Choices.canKeep(misfit.reason());
        ui.chip(g, mineLabel, chipX, y + 4, choice == Choices.Choice.MINE, canKeep ? () -> pick(misfit, Choices.Choice.MINE) : null,
                canKeep ? null : Component.translatable("screen.justenoughstructures.choices.cant_keep"));
        ui.chip(g, modsLabel, chipX, y + 6 + ui.chipHeight(), choice == Choices.Choice.MODS, () -> pick(misfit, Choices.Choice.MODS));
        int textW = chipX - 4 - (x + 4);
        Gui.drawClipped(g, font, where(misfit).getString(), x + 4, y + 3, textW, Gui.label(), false);
        Gui.fineClipped(g, font, Component.translatable("screen.justenoughstructures.choices.yours_line", yours(misfit)).getString(), x + 4, y + 14, textW,
                Gui.labelSoft());
        Gui.fineClipped(g, font, Component.translatable("screen.justenoughstructures.choices.mods_line", mods(misfit)).getString(), x + 4, y + 24, textW,
                Gui.labelSoft());
        g.fill(x, y + h - 1, x + w, y + h, Gui.ink(0xFFB0B0B0, ToolsUi.LINE_ON_DARK));
        return h;
    }

    /** A piece the mod removed: what happened, and Remove them. Returns its height. */
    private int goneRow(GuiGraphics g, int x, int y, int w, Gone piece) {
        Component text = Component.translatable("screen.justenoughstructures.choices.gone", ToolsSection.templateName(piece.piece()), piece.misfits().size());
        int textH = font.split(text, w - 8).size() * (font.lineHeight + 1);
        int h = textH + ToolsUi.BUTTON + 10;
        g.fill(x, y, x + w, y + h, ToolsUi.statusColours(ToolsUi.STATUS_CHANGED)[0]);
        Gui.wrapped(g, font, text, x + 4, y + 3, w - 8, ToolsUi.TEXT);
        boolean removing = piece.misfits().stream().allMatch(misfit -> picked.get(misfit) == Choices.Choice.MODS);
        ui.chip(g, Component.translatable("screen.justenoughstructures.choices.remove").getString(), x + 4, y + textH + 6, removing, () -> removeGone(piece));
        g.fill(x, y + h - 1, x + w, y + h, Gui.ink(0xFFB0B0B0, ToolsUi.LINE_ON_DARK));
        return h;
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
        views.clear();
        super.removed();
    }
}
