package com.finndog.justenoughstructures.gametest.scripted;

import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.client.screen.BackdropScreen;
import com.finndog.justenoughstructures.client.screen.StructurePreview;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;

/**
 * A screen with nothing on it but a structure preview, embedded the way the screens for reviewing
 * edits will embed it, so its tint colours, moving tint and layers can be shot away from the browser.
 */
final class PreviewScreen extends BackdropScreen {
    final StructurePreview preview = new StructurePreview();
    private final SnapshotView view;

    private PreviewScreen(SnapshotView view) {
        super(Component.empty());
        this.view = view;
    }

    /** A screen showing {@code snapshot}, with a preview of its own. */
    static PreviewScreen of(Minecraft mc, StructureSnapshot snapshot) {
        SnapshotView view = new SnapshotView(snapshot);
        view.createRenderables(mc.level);
        return new PreviewScreen(view);
    }

    static PreviewScreen open(Minecraft mc) {
        return mc.screen instanceof PreviewScreen s ? s : null;
    }

    /** Where the structure has {@code block}, as {@link BlockPos#asLong}. */
    LongSet positionsOf(Block block) {
        LongSet out = new LongOpenHashSet();
        Vec3i size = view.size();
        for (int x = 0; x < size.getX(); x++) {
            for (int y = 0; y < size.getY(); y++) {
                for (int z = 0; z < size.getZ(); z++) {
                    if (view.rawState(x, y, z).is(block)) {
                        out.add(BlockPos.asLong(x, y, z));
                    }
                }
            }
        }
        return out;
    }

    /** Whether the structure is built and its tint is in, for the layers showing. */
    boolean ready() {
        return !preview.viewport().meshing() && preview.highlight() != null && preview.highlight().ready(view.sliceY());
    }

    @Override
    protected void init() {
        int w = width - 40;
        int h = height - 70;
        preview.setBounds(20, 20, w, h);
        addRenderableWidget(preview.slider(20 + StructurePreview.LAYERS_ICON_ROOM, 26 + h, w - StructurePreview.LAYERS_ICON_ROOM, 20));
        if (preview.view() == null) {
            preview.setView(view);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        backdrop(g);
        preview.renderBackdrop(g);
        preview.render(g, partialTick, List.of());
        preview.renderSliderEnd(g);
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void removed() {
        preview.close();
    }
}
