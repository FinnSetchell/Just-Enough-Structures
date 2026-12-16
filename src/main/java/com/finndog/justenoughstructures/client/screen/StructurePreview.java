package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.client.render.Highlight;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.client.render.StructureViewport;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * A structure's 3D preview for a screen to show: the structure from a camera that orbits it, a tint
 * over some of its blocks, or two in different colours, and a slider that cuts it down to its bottom layers. The screen places it,
 * adds its slider and turns the camera with the mouse.
 */
public final class StructurePreview implements AutoCloseable {
    /** Room left of the layer slider for the dark end that holds its icon. */
    public static final int LAYERS_ICON_ROOM = 14;

    private final StructureViewport viewport = new StructureViewport();
    private SnapshotView view;
    private Highlight highlight;
    /** A tint in another colour beside {@link #highlight}, or null. */
    private Highlight second;
    private LayerSlider slider;
    private int x, y, width, height;

    public StructureViewport viewport() {
        return viewport;
    }

    public SnapshotView view() {
        return view;
    }

    /**
     * Shows {@code view}, or nothing for null, from the default camera. The tint stays, so a screen
     * can switch between two versions of the same piece with its changes still tinted.
     */
    public void setView(SnapshotView view) {
        this.view = view;
        viewport.setView(view);
        updateSlider();
    }

    /** Where the preview is drawn, in GUI pixels. */
    public void setBounds(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    public boolean contains(double mouseX, double mouseY) {
        return mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height;
    }

    /** A new layer slider for this preview, for the screen to add. Its icon is drawn by {@link #renderSliderEnd}. */
    public AbstractSliderButton slider(int x, int y, int width, int height) {
        slider = new LayerSlider(x, y, width, height, shown -> {
            if (view != null) {
                view.setSliceY(shown);
            }
        });
        slider.setTooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.layers_tooltip")));
        updateSlider();
        return slider;
    }

    /** Shows only the bottom {@code shown} layers, as dragging the slider there would. */
    public void setLayers(int shown) {
        if (view != null) {
            view.setSliceY(shown);
            updateSlider();
        }
    }

    private void updateSlider() {
        if (slider == null) {
            return;
        }
        slider.active = view != null;
        if (view != null) {
            slider.setLayers(view.size().getY(), view.sliceY());
        } else {
            slider.setLayers(1, 1);
        }
    }

    public Highlight highlight() {
        return highlight;
    }

    /** Tints what {@code next} is about instead of all that was tinted, or nothing for null. Those replaced are closed. */
    public void setHighlight(Highlight next) {
        if (next != highlight) {
            if (highlight != null) {
                highlight.close();
            }
            highlight = next;
        }
        setSecond(null);
    }

    private void setSecond(Highlight next) {
        if (next != second) {
            if (second != null) {
                second.close();
            }
            second = next;
        }
    }

    /**
     * Tints {@code positions}, {@link BlockPos#asLong} of positions in the structure, in {@code tint},
     * moving the tint there from wherever it was. Nothing is tinted for none, or for more than
     * {@link Highlight#MAX_BLOCKS}.
     */
    public void highlight(LongSet positions, Highlight.Tint tint) {
        Highlight next = kept(highlight, positions, tint);
        if (next != highlight) {
            setHighlight(next);
        }
        setSecond(null);
    }

    /** The same for two sets of positions at once, each in its own tint, as for the two sides of a choice. */
    public void highlight(LongSet positions, Highlight.Tint tint, LongSet others, Highlight.Tint otherTint) {
        Highlight next = kept(highlight, positions, tint);
        if (next != highlight) {
            if (highlight != null) {
                highlight.close();
            }
            highlight = next;
        }
        setSecond(kept(second, others, otherTint));
    }

    /** {@code current} where it already tints these in this colour, else a new tint for them, or null for none or too many. */
    private static Highlight kept(Highlight current, LongSet positions, Highlight.Tint tint) {
        if (positions.isEmpty() || positions.size() > Highlight.MAX_BLOCKS) {
            return null;
        }
        if (current != null && current.tint() == tint && current.positions().equals(positions)) {
            return current;
        }
        // A copy, as the tint is built from it on another thread, and the caller may change theirs.
        return new Highlight(new LongOpenHashSet(positions), tint);
    }

    /** The preview's sunken frame and backdrop, drawn behind it, or behind a message while there's no structure. */
    public void renderBackdrop(GuiGraphics g) {
        Gui.inset(g, x - 1, y - 1, width + 2, height + 2, Gui.Tone.SLOT_DARK);
        g.fillGradient(x, y, x + width, y + height, Gui.VIEW_TOP, Gui.VIEW_BOTTOM);
    }

    /** Draws the structure with its tint, and a white box around each of {@code outlines}. Nothing without a view. */
    public void render(GuiGraphics g, float partialTick, Collection<BlockPos> outlines) {
        List<Highlight> tints = new ArrayList<>(2);
        if (highlight != null) {
            tints.add(highlight);
        }
        if (second != null) {
            tints.add(second);
        }
        viewport.render(g, x, y, width, height, partialTick, outlines, tints);
    }

    /**
     * The slider's icon, on a dark end drawn with the slider's texture, white with a shadow like the
     * slider's numbers, so it reads the same on light panels and dark ones. The end is a pixel wider
     * than its room: the slider's left edge covers its right one, so they share a line.
     */
    public void renderSliderEnd(GuiGraphics g) {
        if (slider == null || !slider.visible) {
            return;
        }
        int endX = slider.getX() - LAYERS_ICON_ROOM;
        Gui.sliderTrack(g, endX, slider.getY(), LAYERS_ICON_ROOM + 1, slider.getHeight());
        Gui.icon(g, Icons.LAYERS, endX + 3, slider.getY() + 5, Icons.SMALL, Icons.SMALL,
                slider.active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
    }

    /** Lets go of what's on the GPU and the structure. It can show one again afterwards. */
    @Override
    public void close() {
        viewport.close();
        setHighlight(null);
        view = null;
    }
}
