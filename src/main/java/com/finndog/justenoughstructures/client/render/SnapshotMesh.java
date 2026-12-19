package com.finndog.justenoughstructures.client.render;

import com.finndog.justenoughstructures.JesLog;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import org.joml.Matrix4f;
import org.joml.Vector3f;
//? if >=1.21.11 {
/*import com.mojang.blaze3d.textures.GpuTextureView;
*///?}

/**
 * GPU meshes for a snapshot, one set per Y layer so the layer slider can hide the top of the
 * structure without rebuilding everything. The layer the slider cuts through gets its own "cap"
 * mesh, built as if everything above it were air, so its top faces aren't missing.
 *
 * <p>Layers are built a few at a time from the render thread, within a time budget. A layer too big for
 * one frame's budget is built in pieces, a few rows at a time, over as many frames as it takes. How a
 * piece is built, uploaded and drawn differs between versions, and is up to {@link MeshBuffers}.
 */
public final class SnapshotMesh implements AutoCloseable {
    private final SnapshotView view;
    private final MeshBuffers buffers;
    /** Each finished layer, in the pieces it was built in. */
    private final List<List<MeshBuffers.Piece>> layers = new ArrayList<>();
    /** Pieces built so far for the current layer, and the next row to build. */
    private final List<MeshBuffers.Piece> current = new ArrayList<>();
    private int nextRow;
    private List<MeshBuffers.Piece> cap = List.of();
    private int capY = -1;
    private boolean closed;
    /** Where the see-through faces were last sorted from. */
    private final Vector3f sortedFrom = new Vector3f(Float.NaN, 0, 0);

    public SnapshotMesh(SnapshotView view) {
        this.view = view;
        this.buffers = new MeshBuffers(view);
    }

    public boolean building() {
        return layers.size() < view.size().getY();
    }

    public float progress() {
        if (view.size().getY() == 0) {
            return 1f;
        }
        return (layers.size() + (float) nextRow / Math.max(1, view.size().getZ())) / view.size().getY();
    }

    /** Builds layers until {@code budgetNanos} is used up. Translucent faces are sorted from {@code eye}. */
    public void buildSome(long budgetNanos, Vector3f eye) {
        long deadline = System.nanoTime() + budgetNanos;
        int keepSlice = view.sliceY();
        view.setSliceY(view.size().getY());
        try {
            while (building() && System.nanoTime() < deadline) {
                MeshBuffers.Piece piece = buffers.tesselate(layers.size(), nextRow, deadline, eye);
                current.add(piece);
                nextRow = piece.lastRow();
                if (nextRow >= view.size().getZ()) {
                    layers.add(List.copyOf(current));
                    current.clear();
                    nextRow = 0;
                    if (!building()) {
                        logSize();
                    }
                }
            }
        } finally {
            view.setSliceY(keepSlice);
        }
    }

    /** Logs the finished mesh's GPU size and build buffer size at debug level. */
    private void logSize() {
        if (JesLog.enabled()) {
            JesLog.debug("Mesh of {}: {} KB on the GPU in {} pieces, and its building buffers needed {} KB",
                    view.snapshot().structureId(), buffers.gpuBytes() / 1024, layers.stream().mapToInt(List::size).sum(), buffers.buildingBytes() / 1024);
        }
    }

    //? if >=1.21.11 {
    /*/^* Draws the layers below the slice into {@code color} and {@code depth}, as {@code viewMatrix} sees them. ^/
    public void draw(GpuTextureView color, GpuTextureView depth, Matrix4f viewMatrix, Vector3f eye) {
        buffers.draw(shown(eye), color, depth, viewMatrix, eye);
    }
    *///?} else {
    /** Draws the layers below the slice, as {@code viewMatrix} and {@code projection} see them. */
    public void draw(Matrix4f viewMatrix, Matrix4f projection, Vector3f eye) {
        buffers.draw(shown(eye), viewMatrix, projection, eye);
    }
    //?}

    /**
     * Readies the layers for a frame seen from {@code eye}, and says which to draw. See-through faces
     * are sorted again once the eye has moved far enough, and the cap is built for where the slider is.
     */
    private Shown shown(Vector3f eye) {
        // Re-sort see-through faces once the eye has moved far enough to change their order. From
        // far away that takes a bigger move, which keeps a spinning preview of a big structure
        // from re-sorting every frame.
        float fromCentre = eye.distance(view.size().getX() / 2f, view.size().getY() / 2f, view.size().getZ() / 2f);
        float threshold = Math.max(1.5f, fromCentre * 0.04f);
        if (Float.isNaN(sortedFrom.x()) || sortedFrom.distanceSquared(eye) > threshold * threshold) {
            sortedFrom.set(eye);
            buffers.resort(eye);
        }
        int slice = view.sliceY();
        boolean sliced = slice < view.size().getY();
        if (sliced && capY != slice - 1) {
            cap.forEach(buffers::close);
            cap = List.of(buffers.tesselate(slice - 1, 0, Long.MAX_VALUE, eye));
            capY = slice - 1;
        }
        int fullLayers = Math.min(layers.size(), sliced ? slice - 1 : slice);
        // The cap, when there is one, is the layer straight above the full ones.
        int drawn = fullLayers + (sliced && layers.size() >= slice - 1 ? 1 : 0);
        return new Shown(layers, cap, fullLayers, drawn);
    }

    /** The pieces a frame draws: the first {@code fullLayers} layers, then the cap, {@code drawn} layers in all. */
    record Shown(List<List<MeshBuffers.Piece>> layers, List<MeshBuffers.Piece> cap, int fullLayers, int drawn) {
        /** Whether any piece drawn passes {@code test}. */
        boolean any(Predicate<MeshBuffers.Piece> test) {
            for (int y = 0; y < drawn; y++) {
                for (MeshBuffers.Piece piece : layer(y)) {
                    if (test.test(piece)) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** Each piece drawn, from the bottom up. */
        void each(Consumer<MeshBuffers.Piece> draw) {
            for (int y = 0; y < drawn; y++) {
                for (MeshBuffers.Piece piece : layer(y)) {
                    draw.accept(piece);
                }
            }
        }

        /**
         * Each piece drawn, the layers furthest from {@code eye} first, so nearer see-through ones blend
         * over them from below as well as above, and the same for the pieces of each layer.
         */
        void farthestFirst(Vector3f eye, Consumer<MeshBuffers.Piece> draw) {
            SnapshotMesh.farthestFirst(drawn, (int) Math.floor(eye.y()), y -> {
                List<MeshBuffers.Piece> pieces = layer(y);
                SnapshotMesh.farthestFirst(pieces.size(), pieceAt(pieces, eye.z()), i -> draw.accept(pieces.get(i)));
            });
        }

        private List<MeshBuffers.Piece> layer(int y) {
            return y < fullLayers ? layers.get(y) : cap;
        }
    }

    /** Which of a layer's pieces has the row {@code z} in it, or the nearest one. */
    private static int pieceAt(List<MeshBuffers.Piece> pieces, float z) {
        for (int i = 0; i < pieces.size(); i++) {
            if (z < pieces.get(i).lastRow()) {
                return i;
            }
        }
        return pieces.size() - 1;
    }

    /** Calls {@code draw} with 0 to {@code count - 1}, furthest from {@code nearest} first. */
    private static void farthestFirst(int count, int nearest, IntConsumer draw) {
        nearest = Math.max(0, Math.min(count - 1, nearest));
        int low = 0;
        int high = count - 1;
        while (low <= high) {
            // The farther end goes next.
            if (nearest - low >= high - nearest) {
                draw.accept(low++);
            } else {
                draw.accept(high--);
            }
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        layers.forEach(layer -> layer.forEach(buffers::close));
        layers.clear();
        current.forEach(buffers::close);
        current.clear();
        cap.forEach(buffers::close);
        cap = List.of();
        buffers.clear();
    }
}
