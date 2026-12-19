package com.finndog.justenoughstructures.client.render;

//? if >=26.4 {
/*import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.function.Function;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.joml.Vector3f;

/^*
 * How the preview's meshes write, finish and sort their quads, for Minecraft 26.4 and later. From 26.4
 * chunk sections have a packed vertex format of their own, so the quads go through {@link BlockMesh}
 * in the game's plain block format.
 ^/
final class MeshQuads {
    private MeshQuads() {
    }

    /^* The game's pipeline for blocks of {@code layer} drawn outside a chunk. ^/
    static RenderPipeline pipeline(ChunkSectionLayer layer) {
        return switch (layer) {
            case SOLID -> BlockMesh.SOLID;
            case CUTOUT -> BlockMesh.CUTOUT;
            case TRANSLUCENT -> BlockMesh.TRANSLUCENT;
        };
    }

    static VertexFormat format(ChunkSectionLayer layer) {
        return DefaultVertexFormat.BLOCK;
    }

    /^* Writes each quad into the buffer {@code begin} gives for the layer its model names. ^/
    static BlockQuadOutput output(Function<ChunkSectionLayer, BufferBuilder> begin) {
        return (qx, qy, qz, quad, instance) -> BlockMesh.put(begin.apply(quad.materialInfo().layer()), qx, qy, qz, quad, instance);
    }

    /^* Writes every quad into the buffer {@code begin} gives for the solid layer. ^/
    static BlockQuadOutput solid(Function<ChunkSectionLayer, BufferBuilder> begin) {
        return (qx, qy, qz, quad, instance) -> BlockMesh.put(begin.apply(ChunkSectionLayer.SOLID), qx, qy, qz, quad, instance);
    }

    /^* Where the fluid at {@code x, y, z} writes its quads. ^/
    static FluidRenderer.Output fluid(Function<ChunkSectionLayer, VertexConsumer> begin, int x, int y, int z) {
        return BlockMesh.fluid(begin, x, y, z);
    }

    static MeshData build(BufferBuilder builder) {
        return BlockMesh.of(builder.build());
    }

    /^* Sorts a see-through mesh's quads from {@code eye}, into {@code target}. ^/
    static MeshData.SortState sort(MeshData mesh, ByteBufferBuilder target, Vector3f eye) {
        return mesh.sortQuads(target, VertexSorting.byDistance(eye.x(), eye.y(), eye.z()), ChunkSectionLayer.TRANSLUCENT);
    }
}
*///?} else if >=26.1 {
/*import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.function.Function;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.joml.Vector3f;

/^* How the preview's meshes write, finish and sort their quads, in the game's chunk vertex formats. ^/
final class MeshQuads {
    private MeshQuads() {
    }

    /^*
     * The game's pipeline for blocks of {@code layer} drawn outside a chunk: the same shaders, without
     * cutting the structure into chunk-sized sections.
     ^/
    static RenderPipeline pipeline(ChunkSectionLayer layer) {
        return switch (layer) {
            case SOLID -> RenderPipelines.SOLID_BLOCK;
            case CUTOUT -> RenderPipelines.CUTOUT_BLOCK;
            case TRANSLUCENT -> RenderPipelines.TRANSLUCENT_BLOCK;
        };
    }

    static VertexFormat format(ChunkSectionLayer layer) {
        return layer.vertexFormat();
    }

    /^* Writes each quad into the buffer {@code begin} gives for the layer its model names. ^/
    static BlockQuadOutput output(Function<ChunkSectionLayer, BufferBuilder> begin) {
        return (qx, qy, qz, quad, instance) -> begin.apply(quad.materialInfo().layer()).putBlockBakedQuad(qx, qy, qz, quad, instance);
    }

    /^* Writes every quad into the buffer {@code begin} gives for the solid layer. ^/
    static BlockQuadOutput solid(Function<ChunkSectionLayer, BufferBuilder> begin) {
        return (qx, qy, qz, quad, instance) -> begin.apply(ChunkSectionLayer.SOLID).putBlockBakedQuad(qx, qy, qz, quad, instance);
    }

    /^* Where the fluid at {@code x, y, z} writes its quads: the game places them within the fluid's block. ^/
    static FluidRenderer.Output fluid(Function<ChunkSectionLayer, VertexConsumer> begin, int x, int y, int z) {
        return layer -> new OffsetConsumer(begin.apply(layer)).at(x, y, z);
    }

    static MeshData build(BufferBuilder builder) {
        return builder.build();
    }

    /^* Sorts a see-through mesh's quads from {@code eye}, into {@code target}. ^/
    static MeshData.SortState sort(MeshData mesh, ByteBufferBuilder target, Vector3f eye) {
        return mesh.sortQuads(target, VertexSorting.byDistance(eye.x(), eye.y(), eye.z()));
    }
}
*///?} else if >=1.21.11 {
/*import com.finndog.justenoughstructures.JustEnoughStructures;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.joml.Vector3f;

/^* How the preview's meshes pick pipelines, and finish and sort their quads, in the game's block vertex format. ^/
final class MeshQuads {
    // 1.21.11 has no translucent pipeline for blocks outside a chunk, so this is the one 26.1 adds:
    // the block shaders, blended, with fully clear pixels dropped.
    private static final RenderPipeline TRANSLUCENT = RenderPipeline.builder(RenderPipelines.BLOCK_SNIPPET)
            .withLocation(JustEnoughStructures.id("pipeline/translucent_block"))
            .withShaderDefine("ALPHA_CUTOUT", 0.01F)
            .withBlend(BlendFunction.TRANSLUCENT)
            .build();

    private MeshQuads() {
    }

    /^*
     * The game's pipeline for blocks of {@code layer} drawn outside a chunk: the same shaders, without
     * cutting the structure into chunk-sized sections.
     ^/
    static RenderPipeline pipeline(ChunkSectionLayer layer) {
        return switch (layer) {
            case SOLID -> RenderPipelines.SOLID_BLOCK;
            case CUTOUT -> RenderPipelines.CUTOUT_BLOCK;
            case TRANSLUCENT -> TRANSLUCENT;
            case TRIPWIRE -> RenderPipelines.TRIPWIRE_BLOCK;
        };
    }

    static VertexFormat format(ChunkSectionLayer layer) {
        return DefaultVertexFormat.BLOCK;
    }

    /^* Where the fluid at {@code x, y, z} writes its quads: the game places them within the fluid's section. ^/
    static VertexConsumer fluid(VertexConsumer out, int x, int y, int z) {
        return new OffsetConsumer(out).at(x, y, z);
    }

    static MeshData build(BufferBuilder builder) {
        return builder.build();
    }

    /^* Sorts a see-through mesh's quads from {@code eye}, into {@code target}. ^/
    static MeshData.SortState sort(MeshData mesh, ByteBufferBuilder target, Vector3f eye) {
        return mesh.sortQuads(target, VertexSorting.byDistance(eye.x(), eye.y(), eye.z()));
    }
}
*///?}
