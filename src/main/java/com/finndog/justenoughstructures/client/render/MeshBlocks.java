package com.finndog.justenoughstructures.client.render;

// How a block's model goes into the preview's layers on 1.21.11. Each loader lets a model put its
// parts in more than one layer in its own way, so this follows the way each builds chunks.
//? if >=1.21.11 && <26.1 && neoforge {
/*import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

final class MeshBlocks {
    private MeshBlocks() {
    }

    /^* Writes the model of {@code state} at {@code pose}, each part into the layer {@code begin} gives for it. ^/
    static void tesselate(BlockRenderDispatcher dispatcher, SnapshotView view, BlockPos pos, BlockState state, PoseStack pose,
                          RandomSource random, List<BlockModelPart> parts, Function<ChunkSectionLayer, BufferBuilder> begin) {
        random.setSeed(state.getSeed(pos));
        parts.clear();
        dispatcher.getBlockModel(state).collectParts(view, pos, state, random, parts);
        dispatcher.renderBatched(state, pos, view, pose, begin::apply, true, parts);
        parts.clear();
    }
}
*///?} else if >=1.21.11 && <26.1 && forge {
/*import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;

final class MeshBlocks {
    private MeshBlocks() {
    }

    /^* Writes the model of {@code state} at {@code pose}, each part into the layer {@code begin} gives for it. ^/
    static void tesselate(BlockRenderDispatcher dispatcher, SnapshotView view, BlockPos pos, BlockState state, PoseStack pose,
                          RandomSource random, List<BlockModelPart> parts, Function<ChunkSectionLayer, BufferBuilder> begin) {
        BlockStateModel model = dispatcher.getBlockModel(state);
        // Seeded again for each layer, as Forge does, so every layer picks the same random variant.
        random.setSeed(state.getSeed(pos));
        for (ChunkSectionLayer layer : model.getRenderTypes(state, random, ModelData.EMPTY)) {
            random.setSeed(state.getSeed(pos));
            parts.clear();
            model.collectParts(random, parts, ModelData.EMPTY, layer);
            dispatcher.renderBatched(state, pos, view, pose, begin.apply(layer), true, parts);
        }
        parts.clear();
    }
}
*///?} else if >=1.21.11 && <26.1 {
/*import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

final class MeshBlocks {
    private MeshBlocks() {
    }

    /^* Writes the model of {@code state} at {@code pose}, each part into the layer {@code begin} gives for it. ^/
    static void tesselate(BlockRenderDispatcher dispatcher, SnapshotView view, BlockPos pos, BlockState state, PoseStack pose,
                          RandomSource random, List<BlockModelPart> parts, Function<ChunkSectionLayer, BufferBuilder> begin) {
        // Fabric API's renderer, which is what builds chunks on Fabric, so models made with it keep their layers.
        dispatcher.getModelRenderer().render(view, dispatcher.getBlockModel(state), state, pos, pose, begin::apply, true,
                state.getSeed(pos), OverlayTexture.NO_OVERLAY);
    }
}
*///?}
