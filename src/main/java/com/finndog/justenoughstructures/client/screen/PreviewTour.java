package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.client.render.StructureViewport;
import java.util.List;
import net.minecraft.core.BlockPos;

/**
 * Going through several things in a preview one at a time, as a popup's arrows do: the camera turns
 * to each from the same distance, cutting the layers down to it when something is in the way, and
 * goes back to where it was when the tour ends.
 */
final class PreviewTour {
    /** How far from each thing the camera comes, the same for every one. */
    private static final float DISTANCE = 10f;

    /** The camera before the tour turned it, to go back to when it ends, or null before it starts. */
    private StructureViewport.Camera from;
    /** The layers showing when the tour first turned the camera, to put back when it ends, or -1. */
    private int slice = -1;
    /** Set when the preview changed size during the tour, so ending it fits the structure to the new size. */
    private boolean refitAfter;
    /** Zoom the player set during the tour, kept for the next thing it goes to; 0 for none. */
    private float zoom;

    /** Whether the tour has turned the camera, and not ended. */
    boolean on() {
        return from != null;
    }

    /** Turns the camera to the middle of a block. */
    void lookAt(StructurePreview preview, BlockPos pos) {
        lookAt(preview, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, pos, pos.getY() + 1);
    }

    /**
     * Turns the camera to x, y, z, where {@code target} is when it's a block. {@code top} is the layer
     * just above it, which the layers are cut down to when, from where the camera ends up, something
     * solid is in the way: a shulker in an End City room is behind the roof. Otherwise the layers stay
     * as the player left them, or all show if they hid it.
     */
    void lookAt(StructurePreview preview, double x, double y, double z, BlockPos target, int top) {
        SnapshotView view = preview.view();
        if (view == null) {
            return;
        }
        StructureViewport viewport = preview.viewport();
        StructureViewport.Camera now = viewport.camera();
        // The first one is seen from the same distance every time; going on to the next keeps a zoom the player chose.
        float distance = from != null && zoom > 0 ? zoom : DISTANCE;
        if (from == null) {
            from = now;
            slice = view.sliceY();
        }
        StructureViewport.Camera to = new StructureViewport.Camera(now.yaw(), now.pitch(), distance, (float) x, (float) y, (float) z, now.moved());
        int keep = top > slice ? view.size().getY() : slice;
        int cut = viewport.blocked(to, target, keep) ? top : keep;
        if (cut != view.sliceY()) {
            preview.setLayers(cut);
        }
        viewport.glideTo(to);
    }

    /** Zooms on what the tour has the camera turned to, and keeps the zoom for the next thing it goes to. */
    void zoom(StructureViewport viewport, double delta) {
        viewport.zoom(delta);
        if (from != null) {
            zoom = viewport.targetDistance();
        }
    }

    /** The preview changed size: it's fitted to the new size now, or once the tour ends. */
    void resized(StructureViewport viewport) {
        if (from == null) {
            viewport.refit();
        } else {
            refitAfter = true;
        }
    }

    /** Ends the tour: the earlier zoom, centre and layers come back, keeping the angle the player turned to. */
    void end(StructurePreview preview) {
        StructureViewport viewport = preview.viewport();
        if (from != null) {
            StructureViewport.Camera now = viewport.camera();
            StructureViewport.Camera back = new StructureViewport.Camera(now.yaw(), now.pitch(), from.distance(),
                    from.focusX(), from.focusY(), from.focusZ(), now.moved());
            if (refitAfter) {
                // The zoom from before was for another size of preview: fit to this one instead.
                viewport.setCamera(back);
                viewport.refit();
            } else {
                viewport.glideTo(back);
            }
            from = null;
        }
        // The layers too, if the tour cut the structure open to show something inside.
        SnapshotView view = preview.view();
        if (slice >= 0 && view != null && view.sliceY() != slice) {
            preview.setLayers(slice);
        }
        slice = -1;
        refitAfter = false;
        zoom = 0;
    }

    /** Forgets the tour without moving the camera back, as when the preview shows something else. */
    void forget() {
        from = null;
        slice = -1;
        refitAfter = false;
        zoom = 0;
    }

    /**
     * The one after {@code current} among {@code same}, or before it when {@code direction} is -1, going
     * round. From the overview the first step goes to the first or the last one. Null when there's no other.
     */
    static <T> T stepFrom(List<T> same, T current, boolean overview, int direction) {
        if (same.size() <= 1) {
            return null;
        }
        int at = overview ? (direction > 0 ? -1 : same.size()) : same.indexOf(current);
        return same.get(Math.floorMod(at + direction, same.size()));
    }
}
