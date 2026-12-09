package com.finndog.justenoughstructures.client.render;

//? if >=26.4 {
/*import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.nio.ByteBuffer;
import java.util.function.Function;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.BlockRenderPipelineVariant;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.ARGB;
import org.joml.Vector3fc;

/^*
 * A preview mesh in the game's plain block vertex format, for Minecraft 26.4 and later. From 26.4 the
 * game packs chunk sections in a format of their own and writes and sorts quads only in that format,
 * so the preview writes its quads and sorts its see-through ones here, as the game does for blocks
 * drawn outside a chunk.
 ^/
final class BlockMesh extends MeshData {
    // The game's pipelines for blocks drawn outside a chunk.
    static final RenderPipeline SOLID = RenderPipelines.block(new RenderPipelines.BlockParameters(BlockRenderPipelineVariant.SOLID, null));
    static final RenderPipeline CUTOUT = RenderPipelines.block(new RenderPipelines.BlockParameters(BlockRenderPipelineVariant.CUTOUT, null));
    static final RenderPipeline TRANSLUCENT = RenderPipelines.block(new RenderPipelines.BlockParameters(BlockRenderPipelineVariant.TRANSLUCENT, null));

    private ByteBufferBuilder.Result indices;

    private BlockMesh(MeshData built) {
        super(built.vertexBufferSlice(), built.drawState());
    }

    /^* Takes over a mesh just built, or null for none. ^/
    static MeshData of(MeshData built) {
        return built == null ? null : new BlockMesh(built);
    }

    @Override
    public MeshData.SortState sortQuads(ByteBufferBuilder target, VertexSorting sorting, ChunkSectionLayer layer) {
        CompactVectorArray centroids = new CompactVectorArray(drawState().vertexCount() / 4);
        decodeQuadCentroids(vertexBuffer(), drawState().vertexCount(), DefaultVertexFormat.BLOCK, centroids, 0);
        MeshData.SortState sort = new MeshData.SortState(centroids, drawState().indexType());
        indices = sort.buildSortedIndexBuffer(target, sorting);
        return sort;
    }

    @Override
    public ByteBuffer indexBuffer() {
        return indices == null ? null : indices.byteBuffer();
    }

    @Override
    public void close() {
        super.close();
        if (indices != null) {
            indices.close();
        }
    }

    /^* Writes a block's quad at {@code x, y, z}. ^/
    static void put(VertexConsumer out, float x, float y, float z, BakedQuad quad, QuadInstance instance) {
        Vector3fc normal = quad.direction().getUnitVec3f();
        int emission = quad.materialInfo().lightEmission();
        for (int vertex = 0; vertex < 4; vertex++) {
            Vector3fc pos = quad.position(vertex);
            long uv = quad.packedUV(vertex);
            out.addVertex(pos.x() + x, pos.y() + y, pos.z() + z, ARGB.scaleRGB(instance.getColor(), instance.getBrightness(vertex)),
                    UVPair.unpackU(uv), UVPair.unpackV(uv), instance.overlayCoords(), instance.getLightCoordsWithEmission(vertex, emission),
                    normal.x(), normal.y(), normal.z());
        }
    }

    /^*
     * Where the fluid at {@code x, y, z} writes its quads. The game hands them over placed within the
     * fluid's chunk section, so they're moved back by the section's corner.
     ^/
    static FluidRenderer.Output fluid(Function<ChunkSectionLayer, VertexConsumer> begin, int x, int y, int z) {
        return (layer, qx, qy, qz, quad, tint, brightness, light) -> {
            VertexConsumer out = begin.apply(layer);
            Vector3fc normal = quad.direction().getUnitVec3f();
            int colour = ARGB.scaleRGB(tint, brightness);
            for (int vertex = 0; vertex < 4; vertex++) {
                Vector3fc pos = quad.position(vertex);
                long uv = quad.packedUV(vertex);
                out.addVertex(pos.x() + qx + (x & ~15), pos.y() + qy + (y & ~15), pos.z() + qz + (z & ~15), colour,
                        UVPair.unpackU(uv), UVPair.unpackV(uv), OverlayTexture.NO_OVERLAY, light, normal.x(), normal.y(), normal.z());
            }
        };
    }
}
*///?}
