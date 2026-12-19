package com.finndog.justenoughstructures.client.render;

//? if >=26.1 {
/*import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/^*
 * Builds, uploads and draws the pieces of a {@link SnapshotMesh}. Each piece is uploaded to the GPU
 * as soon as it's built, and drawn with the game's pipelines for blocks outside the world's chunks,
 * like a falling block.
 ^/
final class MeshBuffers {
    // Build buffers, one per layer kind, reused for every piece. What's built is uploaded to the GPU at once.
    private static final Map<ChunkSectionLayer, ByteBufferBuilder> BUILDERS = new EnumMap<>(ChunkSectionLayer.class);

    private final SnapshotView view;
    // Transparent faces have to be drawn back to front, so they're re-sorted as the camera moves.
    private final List<Buffer> translucent = new ArrayList<>();
    /^* Largest index count of any piece that uses the shared quad index buffer. ^/
    private int sharedIndices;
    // Bytes uploaded to the GPU, and the largest piece of each layer kind, which is what the build
    // buffers grow to. For the debug log.
    private long gpuBytes;
    private final Map<ChunkSectionLayer, Long> mostInOnePiece = new EnumMap<>(ChunkSectionLayer.class);

    MeshBuffers(SnapshotView view) {
        this.view = view;
    }

    /^* Bytes uploaded to the GPU, the caps left out. ^/
    long gpuBytes() {
        return gpuBytes;
    }

    /^* Bytes the build buffers grew to: the largest piece of each layer kind. ^/
    long buildingBytes() {
        return mostInOnePiece.values().stream().mapToLong(Long::longValue).sum();
    }

    /^* Counts a piece's layer going to the GPU: {@code bytes} of vertices and indices. ^/
    private void counted(ChunkSectionLayer layer, long bytes) {
        gpuBytes += bytes;
        mostInOnePiece.merge(layer, bytes, Math::max);
    }

    /^* Draws {@code shown} into {@code color} and {@code depth}, as {@code viewMatrix} sees it. ^/
    void draw(SnapshotMesh.Shown shown, GpuTextureView color, GpuTextureView depth, Matrix4f viewMatrix, Vector3f eye) {
        Minecraft minecraft = Minecraft.getInstance();
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms()
                .writeTransform(viewMatrix, new Vector4f(1f, 1f, 1f, 1f), new Vector3f(), new Matrix4f());
        GpuTextureView atlas = minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
        // Prepared before the render pass opens, since it can't be grown while a pass is open.
        RenderSystem.AutoStorageIndexBuffer quads = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        GpuBuffer quadIndices = quads.getBuffer(Math.max(6, sharedIndices));
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder()
                .createRenderPass(() -> "Just Enough Structures preview", color, OptionalInt.empty(), depth, OptionalDouble.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            // Nearest filtering within each mip level, as vanilla does. Linear filtering makes cutout
            // edges like flowers go see-through, and distant flowers vanish.
            pass.bindTexture("Sampler0", atlas, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true));
            pass.bindTexture("Sampler2", minecraft.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
                if (!shown.any(piece -> piece.buffers().containsKey(layer))) {
                    continue;
                }
                pass.setPipeline(MeshQuads.pipeline(layer));
                if (layer == ChunkSectionLayer.TRANSLUCENT) {
                    shown.farthestFirst(eye, piece -> drawBuffer(pass, piece.buffers().get(layer), quadIndices, quads.type()));
                } else {
                    shown.each(piece -> drawBuffer(pass, piece.buffers().get(layer), quadIndices, quads.type()));
                }
            }
        }
    }

    private static void drawBuffer(RenderPass pass, Buffer buffer, GpuBuffer quadIndices, VertexFormat.IndexType quadType) {
        if (buffer == null) {
            return;
        }
        pass.setVertexBuffer(0, buffer.vertices());
        if (buffer.indices() != null) {
            pass.setIndexBuffer(buffer.indices(), buffer.indexType());
        } else {
            pass.setIndexBuffer(quadIndices, quadType);
        }
        pass.drawIndexed(0, 0, buffer.indexCount(), 1);
    }

    /^*
     * Builds layer {@code y} from row {@code fromRow}, a row at a time until the end of the layer or
     * {@code deadline}, whichever comes first, but always at least one row.
     ^/
    Piece tesselate(int y, int fromRow, long deadline, Vector3f eye) {
        Minecraft minecraft = Minecraft.getInstance();
        BlockStateModelSet models = minecraft.getModelManager().getBlockStateModelSet();
        ModelBlockRenderer blocks = new ModelBlockRenderer(minecraft.options.ambientOcclusion().get(), true, minecraft.getBlockColors());
        FluidRenderer fluids = new FluidRenderer(minecraft.getModelManager().getFluidStateModelSet());
        boolean cutoutLeaves = minecraft.options.cutoutLeaves().get();
        Map<ChunkSectionLayer, BufferBuilder> started = new EnumMap<>(ChunkSectionLayer.class);
        // Each quad goes in the layer its model names, as when the game builds chunks. Leaves that
        // the options draw opaque go in the solid layer.
        BlockQuadOutput output = MeshQuads.output(layer -> begin(started, layer));
        BlockQuadOutput solid = MeshQuads.solid(layer -> begin(started, layer));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        int z = fromRow;
        BlockModelLighter.enableCaching();
        try {
            while (z < view.size().getZ()) {
                for (int x = 0; x < view.size().getX(); x++) {
                    pos.set(x, y, z);
                    BlockState state = view.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }
                    try {
                        FluidState fluid = state.getFluidState();
                        if (!fluid.isEmpty()) {
                            fluids.tesselate(view, pos, MeshQuads.fluid(layer -> begin(started, layer), x, y, z), state, fluid);
                        }
                        if (state.getRenderShape() == RenderShape.MODEL) {
                            blocks.tesselateBlock(ModelBlockRenderer.forceOpaque(cutoutLeaves, state) ? solid : output,
                                    x, y, z, view, pos, state, models.get(state), state.getSeed(pos));
                        }
                    } catch (Throwable e) {
                        RenderFailures.rethrowIfFatal(e);
                        RenderFailures.failed("Building the model of a block", state.getBlock(), e);
                    }
                }
                z++;
                if (deadline != Long.MAX_VALUE && System.nanoTime() >= deadline) {
                    break;
                }
            }
        } finally {
            BlockModelLighter.clearCache();
        }

        Map<ChunkSectionLayer, Buffer> out = new EnumMap<>(ChunkSectionLayer.class);
        for (Map.Entry<ChunkSectionLayer, BufferBuilder> e : started.entrySet()) {
            MeshData built;
            try {
                built = MeshQuads.build(e.getValue());
            } catch (Throwable failure) {
                RenderFailures.rethrowIfFatal(failure);
                // A block stopped partway through a vertex, so this part of the layer can't be
                // finished. Its buffer still holds what was written, so it's freed and recreated.
                ByteBufferBuilder spoilt = BUILDERS.remove(e.getKey());
                if (spoilt != null) {
                    spoilt.close();
                }
                RenderFailures.failed("Finishing part of a layer", e.getKey(), failure);
                continue;
            }
            try (MeshData mesh = built) {
                if (mesh == null) {
                    continue;
                }
                // Sorted into the same buffer the mesh was built in, as the game sorts chunk sections.
                MeshData.SortState sort = e.getKey() == ChunkSectionLayer.TRANSLUCENT
                        ? MeshQuads.sort(mesh, BUILDERS.get(ChunkSectionLayer.TRANSLUCENT), eye) : null;
                // The cap, built with no deadline, isn't counted, since it's rebuilt as the slider moves.
                if (deadline != Long.MAX_VALUE) {
                    counted(e.getKey(), mesh.vertexBuffer().remaining() + (mesh.indexBuffer() == null ? 0 : mesh.indexBuffer().remaining()));
                }
                Buffer buffer = Buffer.upload(mesh, sort);
                out.put(e.getKey(), buffer);
                if (sort != null) {
                    translucent.add(buffer);
                } else if (buffer.indices() == null) {
                    sharedIndices = Math.max(sharedIndices, buffer.indexCount());
                }
            }
        }
        return new Piece(z, out);
    }

    /^* Re-sorts every transparent layer from {@code eye}, the way the game does for chunk sections. ^/
    void resort(Vector3f eye) {
        if (translucent.isEmpty()) {
            return;
        }
        VertexSorting sorting = VertexSorting.byDistance(eye.x(), eye.y(), eye.z());
        ByteBufferBuilder target = BUILDERS.computeIfAbsent(ChunkSectionLayer.TRANSLUCENT, k -> new ByteBufferBuilder(256 * 1024));
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        for (Buffer buffer : translucent) {
            try (ByteBufferBuilder.Result indices = buffer.sort().buildSortedIndexBuffer(target, sorting)) {
                if (indices != null) {
                    encoder.writeToBuffer(buffer.indices().slice(), indices.byteBuffer());
                }
            }
        }
    }

    void close(Piece piece) {
        for (Buffer buffer : piece.buffers().values()) {
            translucent.remove(buffer);
            buffer.close();
        }
    }

    /^* Forgets the pieces, once they've all been closed. ^/
    void clear() {
        translucent.clear();
    }

    /^* Part of a layer, built in one go: its rows up to {@code lastRow} (not included). ^/
    record Piece(int lastRow, Map<ChunkSectionLayer, Buffer> buffers) {
    }

    /^*
     * One layer kind of a piece, on the GPU. Only translucent ones have their own indices, since
     * they're sorted from the eye; the rest share the game's quad index buffer.
     ^/
    private record Buffer(GpuBuffer vertices, GpuBuffer indices, VertexFormat.IndexType indexType, int indexCount,
                          MeshData.SortState sort) implements AutoCloseable {
        static Buffer upload(MeshData mesh, MeshData.SortState sort) {
            GpuDevice device = RenderSystem.getDevice();
            GpuBuffer vertices = device.createBuffer(() -> "Just Enough Structures preview vertices", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
            GpuBuffer indices = mesh.indexBuffer() == null ? null : device.createBuffer(() -> "Just Enough Structures preview indices",
                    GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, mesh.indexBuffer());
            return new Buffer(vertices, indices, mesh.drawState().indexType(), mesh.drawState().indexCount(), sort);
        }

        @Override
        public void close() {
            vertices.close();
            if (indices != null) {
                indices.close();
            }
        }
    }

    private static BufferBuilder begin(Map<ChunkSectionLayer, BufferBuilder> started, ChunkSectionLayer layer) {
        return started.computeIfAbsent(layer, l -> new BufferBuilder(BUILDERS.computeIfAbsent(l, k -> new ByteBufferBuilder(256 * 1024)),
                VertexFormat.Mode.QUADS, MeshQuads.format(l)));
    }
}
*///?} else if >=1.21.11 {
/*import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/^*
 * Builds, uploads and draws the pieces of a {@link SnapshotMesh}. Each piece is uploaded to the GPU
 * as soon as it's built, and drawn with the game's pipelines for blocks outside the world's chunks,
 * like a falling block.
 ^/
final class MeshBuffers {
    // Build buffers, one per layer kind, reused for every piece. What's built is uploaded to the GPU at once.
    private static final Map<ChunkSectionLayer, ByteBufferBuilder> BUILDERS = new EnumMap<>(ChunkSectionLayer.class);

    private final SnapshotView view;
    // Transparent faces have to be drawn back to front, so they're re-sorted as the camera moves.
    private final List<Buffer> translucent = new ArrayList<>();
    /^* Largest index count of any piece that uses the shared quad index buffer. ^/
    private int sharedIndices;
    // Bytes uploaded to the GPU, and the largest piece of each layer kind, which is what the build
    // buffers grow to. For the debug log.
    private long gpuBytes;
    private final Map<ChunkSectionLayer, Long> mostInOnePiece = new EnumMap<>(ChunkSectionLayer.class);

    MeshBuffers(SnapshotView view) {
        this.view = view;
    }

    /^* Bytes uploaded to the GPU, the caps left out. ^/
    long gpuBytes() {
        return gpuBytes;
    }

    /^* Bytes the build buffers grew to: the largest piece of each layer kind. ^/
    long buildingBytes() {
        return mostInOnePiece.values().stream().mapToLong(Long::longValue).sum();
    }

    /^* Counts a piece's layer going to the GPU: {@code bytes} of vertices and indices. ^/
    private void counted(ChunkSectionLayer layer, long bytes) {
        gpuBytes += bytes;
        mostInOnePiece.merge(layer, bytes, Math::max);
    }

    /^* Draws {@code shown} into {@code color} and {@code depth}, as {@code viewMatrix} sees it. ^/
    void draw(SnapshotMesh.Shown shown, GpuTextureView color, GpuTextureView depth, Matrix4f viewMatrix, Vector3f eye) {
        Minecraft minecraft = Minecraft.getInstance();
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms()
                .writeTransform(viewMatrix, new Vector4f(1f, 1f, 1f, 1f), new Vector3f(), new Matrix4f());
        GpuTextureView atlas = minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
        // Prepared before the render pass opens, since it can't be grown while a pass is open.
        RenderSystem.AutoStorageIndexBuffer quads = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        GpuBuffer quadIndices = quads.getBuffer(Math.max(6, sharedIndices));
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder()
                .createRenderPass(() -> "Just Enough Structures preview", color, OptionalInt.empty(), depth, OptionalDouble.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            // Nearest filtering within each mip level, as vanilla does. Linear filtering makes cutout
            // edges like flowers go see-through, and distant flowers vanish.
            pass.bindTexture("Sampler0", atlas, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true));
            pass.bindTexture("Sampler2", minecraft.gameRenderer.lightTexture().getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
                if (!shown.any(piece -> piece.buffers().containsKey(layer))) {
                    continue;
                }
                pass.setPipeline(MeshQuads.pipeline(layer));
                if (layer == ChunkSectionLayer.TRANSLUCENT) {
                    shown.farthestFirst(eye, piece -> drawBuffer(pass, piece.buffers().get(layer), quadIndices, quads.type()));
                } else {
                    shown.each(piece -> drawBuffer(pass, piece.buffers().get(layer), quadIndices, quads.type()));
                }
            }
        }
    }

    private static void drawBuffer(RenderPass pass, Buffer buffer, GpuBuffer quadIndices, VertexFormat.IndexType quadType) {
        if (buffer == null) {
            return;
        }
        pass.setVertexBuffer(0, buffer.vertices());
        if (buffer.indices() != null) {
            pass.setIndexBuffer(buffer.indices(), buffer.indexType());
        } else {
            pass.setIndexBuffer(quadIndices, quadType);
        }
        pass.drawIndexed(0, 0, buffer.indexCount(), 1);
    }

    /^*
     * Builds layer {@code y} from row {@code fromRow}, a row at a time until the end of the layer or
     * {@code deadline}, whichever comes first, but always at least one row.
     ^/
    Piece tesselate(int y, int fromRow, long deadline, Vector3f eye) {
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        Map<ChunkSectionLayer, BufferBuilder> started = new EnumMap<>(ChunkSectionLayer.class);
        Function<ChunkSectionLayer, BufferBuilder> layers = layer -> begin(started, layer);
        PoseStack pose = new PoseStack();
        RandomSource random = RandomSource.create();
        List<BlockModelPart> parts = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        int z = fromRow;
        ModelBlockRenderer.enableCaching();
        try {
            while (z < view.size().getZ()) {
                for (int x = 0; x < view.size().getX(); x++) {
                    pos.set(x, y, z);
                    BlockState state = view.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }
                    try {
                        FluidState fluid = state.getFluidState();
                        if (!fluid.isEmpty()) {
                            dispatcher.renderLiquid(pos, view, MeshQuads.fluid(layers.apply(ItemBlockRenderTypes.getRenderLayer(fluid)), x, y, z), state, fluid);
                        }
                        if (state.getRenderShape() == RenderShape.MODEL) {
                            pose.pushPose();
                            pose.translate(x, y, z);
                            MeshBlocks.tesselate(dispatcher, view, pos, state, pose, random, parts, layers);
                            pose.popPose();
                        }
                    } catch (Throwable e) {
                        RenderFailures.rethrowIfFatal(e);
                        // A new pose stack, since one left pushed by the failure would offset every later block.
                        pose = new PoseStack();
                        RenderFailures.failed("Building the model of a block", state.getBlock(), e);
                    }
                }
                z++;
                if (deadline != Long.MAX_VALUE && System.nanoTime() >= deadline) {
                    break;
                }
            }
        } finally {
            ModelBlockRenderer.clearCache();
        }

        Map<ChunkSectionLayer, Buffer> out = new EnumMap<>(ChunkSectionLayer.class);
        for (Map.Entry<ChunkSectionLayer, BufferBuilder> e : started.entrySet()) {
            MeshData built;
            try {
                built = MeshQuads.build(e.getValue());
            } catch (Throwable failure) {
                RenderFailures.rethrowIfFatal(failure);
                // A block stopped partway through a vertex, so this part of the layer can't be
                // finished. Its buffer still holds what was written, so it's freed and recreated.
                ByteBufferBuilder spoilt = BUILDERS.remove(e.getKey());
                if (spoilt != null) {
                    spoilt.close();
                }
                RenderFailures.failed("Finishing part of a layer", e.getKey(), failure);
                continue;
            }
            try (MeshData mesh = built) {
                if (mesh == null) {
                    continue;
                }
                // Sorted into the same buffer the mesh was built in, as the game sorts chunk sections.
                MeshData.SortState sort = e.getKey() == ChunkSectionLayer.TRANSLUCENT
                        ? MeshQuads.sort(mesh, BUILDERS.get(ChunkSectionLayer.TRANSLUCENT), eye) : null;
                // The cap, built with no deadline, isn't counted, since it's rebuilt as the slider moves.
                if (deadline != Long.MAX_VALUE) {
                    counted(e.getKey(), mesh.vertexBuffer().remaining() + (mesh.indexBuffer() == null ? 0 : mesh.indexBuffer().remaining()));
                }
                Buffer buffer = Buffer.upload(mesh, sort);
                out.put(e.getKey(), buffer);
                if (sort != null) {
                    translucent.add(buffer);
                } else if (buffer.indices() == null) {
                    sharedIndices = Math.max(sharedIndices, buffer.indexCount());
                }
            }
        }
        return new Piece(z, out);
    }

    /^* Re-sorts every transparent layer from {@code eye}, the way the game does for chunk sections. ^/
    void resort(Vector3f eye) {
        if (translucent.isEmpty()) {
            return;
        }
        VertexSorting sorting = VertexSorting.byDistance(eye.x(), eye.y(), eye.z());
        ByteBufferBuilder target = BUILDERS.computeIfAbsent(ChunkSectionLayer.TRANSLUCENT, k -> new ByteBufferBuilder(256 * 1024));
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        for (Buffer buffer : translucent) {
            try (ByteBufferBuilder.Result indices = buffer.sort().buildSortedIndexBuffer(target, sorting)) {
                if (indices != null) {
                    encoder.writeToBuffer(buffer.indices().slice(), indices.byteBuffer());
                }
            }
        }
    }

    void close(Piece piece) {
        for (Buffer buffer : piece.buffers().values()) {
            translucent.remove(buffer);
            buffer.close();
        }
    }

    /^* Forgets the pieces, once they've all been closed. ^/
    void clear() {
        translucent.clear();
    }

    /^* Part of a layer, built in one go: its rows up to {@code lastRow} (not included). ^/
    record Piece(int lastRow, Map<ChunkSectionLayer, Buffer> buffers) {
    }

    /^*
     * One layer kind of a piece, on the GPU. Only translucent ones have their own indices, since
     * they're sorted from the eye; the rest share the game's quad index buffer.
     ^/
    private record Buffer(GpuBuffer vertices, GpuBuffer indices, VertexFormat.IndexType indexType, int indexCount,
                          MeshData.SortState sort) implements AutoCloseable {
        static Buffer upload(MeshData mesh, MeshData.SortState sort) {
            GpuDevice device = RenderSystem.getDevice();
            GpuBuffer vertices = device.createBuffer(() -> "Just Enough Structures preview vertices", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
            GpuBuffer indices = mesh.indexBuffer() == null ? null : device.createBuffer(() -> "Just Enough Structures preview indices",
                    GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, mesh.indexBuffer());
            return new Buffer(vertices, indices, mesh.drawState().indexType(), mesh.drawState().indexCount(), sort);
        }

        @Override
        public void close() {
            vertices.close();
            if (indices != null) {
                indices.close();
            }
        }
    }

    private static BufferBuilder begin(Map<ChunkSectionLayer, BufferBuilder> started, ChunkSectionLayer layer) {
        return started.computeIfAbsent(layer, l -> new BufferBuilder(BUILDERS.computeIfAbsent(l, k -> new ByteBufferBuilder(256 * 1024)),
                VertexFormat.Mode.QUADS, MeshQuads.format(l)));
    }
}
*///?} else {
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
//? if >=1.21 {
/*import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
*///?}
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
//? if forge {
/*import net.minecraft.client.resources.model.BakedModel;
import net.minecraftforge.client.model.data.ModelData;
*///?} else if neoforge {
/*import net.minecraft.client.resources.model.BakedModel;
import net.neoforged.neoforge.client.model.data.ModelData;
*///?}

/** Builds, uploads and draws the pieces of a {@link SnapshotMesh}, in the game's vertex buffers. */
final class MeshBuffers {
    //? if >=1.21 {
    /*private static final Map<RenderType, ByteBufferBuilder> BUILDERS = new HashMap<>();
    *///?} else {
    private static final Map<RenderType, BufferBuilder> BUILDERS = new HashMap<>();
    //?}

    private final SnapshotView view;
    // Transparent faces have to be drawn back to front, so they're re-sorted as the camera moves.
    //? if >=1.21 {
    /*private final Map<VertexBuffer, MeshData.SortState> translucent = new HashMap<>();
    *///?} else {
    private final Map<VertexBuffer, BufferBuilder.SortState> translucent = new HashMap<>();
    //?}
    // Bytes uploaded to the GPU, and the largest piece of each layer kind, which is what the build
    // buffers grow to. For the debug log.
    private long gpuBytes;
    private final Map<RenderType, Long> mostInOnePiece = new HashMap<>();

    MeshBuffers(SnapshotView view) {
        this.view = view;
    }

    /** Bytes uploaded to the GPU, the caps left out. */
    long gpuBytes() {
        return gpuBytes;
    }

    /** Bytes the build buffers grew to: the largest piece of each layer kind. */
    long buildingBytes() {
        return mostInOnePiece.values().stream().mapToLong(Long::longValue).sum();
    }

    /** Counts a piece's layer going to the GPU: {@code bytes} of vertices and indices. */
    private void counted(RenderType type, long bytes) {
        gpuBytes += bytes;
        mostInOnePiece.merge(type, bytes, Math::max);
    }

    /** Draws {@code shown} as {@code viewMatrix} and {@code projection} see it. */
    void draw(SnapshotMesh.Shown shown, Matrix4f viewMatrix, Matrix4f projection, Vector3f eye) {
        for (RenderType type : RenderType.chunkBufferLayers()) {
            if (!shown.any(piece -> piece.buffers().containsKey(type))) {
                continue;
            }
            type.setupRenderState();
            ShaderInstance shader = RenderSystem.getShader();
            if (shader != null) {
                // Set up once per render type, as vanilla does for chunks, not once per layer, which
                // would be hundreds of times a frame for a tall structure.
                prepare(shader, viewMatrix, projection);
                if (type == RenderType.translucent()) {
                    shown.farthestFirst(eye, piece -> drawBuffer(piece.buffers().get(type)));
                } else {
                    shown.each(piece -> drawBuffer(piece.buffers().get(type)));
                }
                shader.clear();
            }
            type.clearRenderState();
        }
        VertexBuffer.unbind();
    }

    /** Sets what vanilla's VertexBuffer.drawWithShader sets before every draw, once for a whole render type. */
    private static void prepare(ShaderInstance shader, Matrix4f viewMatrix, Matrix4f projection) {
        for (int i = 0; i < 12; i++) {
            shader.setSampler("Sampler" + i, RenderSystem.getShaderTexture(i));
        }
        if (shader.MODEL_VIEW_MATRIX != null) {
            shader.MODEL_VIEW_MATRIX.set(viewMatrix);
        }
        if (shader.PROJECTION_MATRIX != null) {
            shader.PROJECTION_MATRIX.set(projection);
        }
        //? if <1.21 {
        if (shader.INVERSE_VIEW_ROTATION_MATRIX != null) {
            shader.INVERSE_VIEW_ROTATION_MATRIX.set(RenderSystem.getInverseViewRotationMatrix());
        }
        //?}
        if (shader.COLOR_MODULATOR != null) {
            shader.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        }
        if (shader.GLINT_ALPHA != null) {
            shader.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
        }
        if (shader.FOG_START != null) {
            shader.FOG_START.set(RenderSystem.getShaderFogStart());
        }
        if (shader.FOG_END != null) {
            shader.FOG_END.set(RenderSystem.getShaderFogEnd());
        }
        if (shader.FOG_COLOR != null) {
            shader.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        }
        if (shader.FOG_SHAPE != null) {
            shader.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        }
        if (shader.TEXTURE_MATRIX != null) {
            shader.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
        }
        if (shader.GAME_TIME != null) {
            shader.GAME_TIME.set(RenderSystem.getShaderGameTime());
        }
        if (shader.SCREEN_SIZE != null) {
            Window window = Minecraft.getInstance().getWindow();
            shader.SCREEN_SIZE.set((float) window.getWidth(), (float) window.getHeight());
        }
        if (shader.CHUNK_OFFSET != null) {
            shader.CHUNK_OFFSET.set(0f, 0f, 0f);
        }
        RenderSystem.setupShaderLights(shader);
        shader.apply();
    }

    private static void drawBuffer(VertexBuffer buffer) {
        if (buffer != null) {
            buffer.bind();
            buffer.draw();
        }
    }

    /**
     * Builds layer {@code y} from row {@code fromRow}, a row at a time until the end of the layer or
     * {@code deadline}, whichever comes first, but always at least one row.
     */
    Piece tesselate(int y, int fromRow, long deadline, Vector3f eye) {
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        Map<RenderType, BufferBuilder> started = new HashMap<>();
        PoseStack pose = new PoseStack();
        RandomSource random = RandomSource.create();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        int z = fromRow;
        while (z < view.size().getZ()) {
            for (int x = 0; x < view.size().getX(); x++) {
                pos.set(x, y, z);
                BlockState state = view.getBlockState(pos);
                if (state.isAir()) {
                    continue;
                }
                try {
                    FluidState fluid = state.getFluidState();
                    if (!fluid.isEmpty()) {
                        BufferBuilder builder = begin(started, ItemBlockRenderTypes.getRenderLayer(fluid));
                        dispatcher.renderLiquid(pos, view, new OffsetConsumer(builder).at(x, y, z), state, fluid);
                    }
                    if (state.getRenderShape() == RenderShape.MODEL) {
                        //? if forge || neoforge {
                        /*// Forge and NeoForge models can choose their own render layers, often in their JSON,
                        // which the vanilla lookup doesn't know about. This is how those loaders build chunks.
                        BakedModel model = dispatcher.getBlockModel(state);
                        random.setSeed(state.getSeed(pos));
                        for (RenderType type : model.getRenderTypes(state, random, ModelData.EMPTY)) {
                            BufferBuilder builder = begin(started, type);
                            pose.pushPose();
                            pose.translate(x, y, z);
                            dispatcher.renderBatched(state, pos, view, pose, builder, true, random, ModelData.EMPTY, type);
                            pose.popPose();
                        }
                        *///?} else {
                        BufferBuilder builder = begin(started, ItemBlockRenderTypes.getChunkRenderType(state));
                        pose.pushPose();
                        pose.translate(x, y, z);
                        dispatcher.renderBatched(state, pos, view, pose, builder, true, random);
                        pose.popPose();
                        //?}
                    }
                } catch (Throwable e) {
                    RenderFailures.rethrowIfFatal(e);
                    // A new pose stack, since one left pushed by the failure would offset every later block.
                    pose = new PoseStack();
                    RenderFailures.failed("Building the model of a block", state.getBlock(), e);
                }
            }
            z++;
            if (deadline != Long.MAX_VALUE && System.nanoTime() >= deadline) {
                break;
            }
        }

        Map<RenderType, VertexBuffer> out = new HashMap<>();
        for (Map.Entry<RenderType, BufferBuilder> e : started.entrySet()) {
            //? if >=1.21 {
            /*MeshData mesh;
            try {
                mesh = e.getValue().build();
            } catch (Throwable failure) {
                RenderFailures.rethrowIfFatal(failure);
                // A block stopped partway through a vertex, so this part of the layer can't be
                // finished. Its buffer still holds what was written, so it's freed and recreated.
                ByteBufferBuilder spoilt = BUILDERS.remove(e.getKey());
                if (spoilt != null) {
                    spoilt.close();
                }
                RenderFailures.failed("Finishing part of a layer", e.getKey(), failure);
                continue;
            }
            if (mesh == null) {
                continue;
            }
            // Sorted into the same buffer the mesh was built in, as vanilla sorts chunk sections.
            MeshData.SortState sortState = e.getKey() == RenderType.translucent()
                    ? mesh.sortQuads(BUILDERS.get(RenderType.translucent()), VertexSorting.byDistance(eye.x(), eye.y(), eye.z())) : null;
            // The cap, built with no deadline, isn't counted, since it's rebuilt as the slider moves.
            if (deadline != Long.MAX_VALUE) {
                counted(e.getKey(), mesh.vertexBuffer().remaining() + (mesh.indexBuffer() == null ? 0 : mesh.indexBuffer().remaining()));
            }
            VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            buffer.bind();
            buffer.upload(mesh);
            *///?} else {
            BufferBuilder builder = e.getValue();
            BufferBuilder.SortState sortState = null;
            if (e.getKey() == RenderType.translucent()) {
                builder.setQuadSorting(VertexSorting.byDistance(eye.x(), eye.y(), eye.z()));
                sortState = builder.getSortState();
            }
            BufferBuilder.RenderedBuffer rendered = builder.endOrDiscardIfEmpty();
            if (rendered == null) {
                continue;
            }
            // The cap, built with no deadline, isn't counted, since it's rebuilt as the slider moves.
            if (deadline != Long.MAX_VALUE) {
                counted(e.getKey(), rendered.vertexBuffer().remaining() + (rendered.drawState().sequentialIndex() ? 0 : rendered.indexBuffer().remaining()));
            }
            VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            buffer.bind();
            buffer.upload(rendered);
            //?}
            out.put(e.getKey(), buffer);
            if (sortState != null) {
                translucent.put(buffer, sortState);
            }
        }
        VertexBuffer.unbind();
        return new Piece(z, out);
    }

    /** Re-sorts every transparent layer from {@code eye}, the way vanilla does for chunk sections. */
    void resort(Vector3f eye) {
        if (translucent.isEmpty()) {
            return;
        }
        //? if >=1.21 {
        /*ByteBufferBuilder sorting = BUILDERS.computeIfAbsent(RenderType.translucent(), k -> new ByteBufferBuilder(256 * 1024));
        for (Map.Entry<VertexBuffer, MeshData.SortState> e : translucent.entrySet()) {
            ByteBufferBuilder.Result indices = e.getValue().buildSortedIndexBuffer(sorting, VertexSorting.byDistance(eye.x(), eye.y(), eye.z()));
            if (indices != null) {
                e.getKey().bind();
                e.getKey().uploadIndexBuffer(indices);
            }
        }
        *///?} else {
        BufferBuilder builder = BUILDERS.computeIfAbsent(RenderType.translucent(), k -> new BufferBuilder(256 * 1024));
        for (Map.Entry<VertexBuffer, BufferBuilder.SortState> e : translucent.entrySet()) {
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            builder.restoreSortState(e.getValue());
            builder.setQuadSorting(VertexSorting.byDistance(eye.x(), eye.y(), eye.z()));
            e.setValue(builder.getSortState());
            BufferBuilder.RenderedBuffer rendered = builder.end();
            e.getKey().bind();
            e.getKey().upload(rendered);
        }
        //?}
        VertexBuffer.unbind();
    }

    void close(Piece piece) {
        for (VertexBuffer buffer : piece.buffers().values()) {
            translucent.remove(buffer);
            buffer.close();
        }
    }

    /** Forgets the pieces, once they've all been closed. */
    void clear() {
        translucent.clear();
    }

    /** Part of a layer, built in one go: its rows up to {@code lastRow} (not included). */
    record Piece(int lastRow, Map<RenderType, VertexBuffer> buffers) {
    }

    private static BufferBuilder begin(Map<RenderType, BufferBuilder> started, RenderType type) {
        return started.computeIfAbsent(type, t -> {
            //? if >=1.21 {
            /*return new BufferBuilder(BUILDERS.computeIfAbsent(t, k -> new ByteBufferBuilder(256 * 1024)), VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            *///?} else {
            BufferBuilder builder = BUILDERS.computeIfAbsent(t, k -> new BufferBuilder(256 * 1024));
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            return builder;
            //?}
        });
    }
}
//?}
