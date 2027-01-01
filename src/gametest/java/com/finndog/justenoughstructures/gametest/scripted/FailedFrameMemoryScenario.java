package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.run;

import net.minecraft.client.Minecraft;
//? if >=26.2 {
/*import com.finndog.justenoughstructures.client.render.StructureViewport;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
*///?}

/**
 * From 26.2 the game writes every frame's vertices into one shared memory, and only starts it again
 * from the top once every part written into it has been let go. A part is let go when the frame
 * uploads it. When a preview's frame fails, the parts finished before the failure are never uploaded,
 * so unless the preview lets go of them the memory grows with every later frame, the world's
 * included, until the game crashes ("Maximum capacity of ByteBufferBuilder exceeded").
 *
 * <p>Which parts come before a failure depends on an order that changes with each start of the game,
 * so this check writes the parts itself: one finished part, then half a vertex of another, as a
 * renderer that fails part way through leaves them. Then the preview's handling of a failed frame
 * runs, and the shared memory must hold nothing.
 */
final class FailedFrameMemoryScenario {
    private FailedFrameMemoryScenario() {
    }

    static Director build(Minecraft mc) {
        Director d = new Director(mc);
        d.then(run(() -> check(mc)));
        return d;
    }

    //? if >=26.2 {
    /*private static void check(Minecraft mc) {
        FeatureRenderDispatcher features = mc.gameRenderer.featureRenderDispatcher();
        StagedVertexBuffer staged;
        try {
            staged = (StagedVertexBuffer) field(FeatureRenderDispatcher.class, "stagedVertexBuffer").get(features);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("couldn't find the game's shared vertex memory", e);
        }
        var finished = staged.appendDraw(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS);
        var first = staged.getVertexBuilder(finished);
        for (int i = 0; i < 4; i++) {
            first.addVertex(i, 0f, 0f).setColor(0xFFFFFFFF);
        }
        var broken = staged.appendDraw(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS);
        // Starting the second part finishes the first. Its vertex is left without a colour.
        staged.getVertexBuilder(broken).addVertex(0f, 0f, 0f);
        StructureViewport.dropFailedFrame(features);
        try {
            ByteBufferBuilder memory = (ByteBufferBuilder) field(StagedVertexBuffer.class, "stagingBuffer").get(staged);
            int parts = (int) field(ByteBufferBuilder.class, "resultCount").get(memory);
            long written = (long) field(ByteBufferBuilder.class, "writeOffset").get(memory);
            if (parts != 0 || written != 0) {
                throw new IllegalStateException("After a preview's frame failed, the game's shared vertex memory still holds " + parts
                        + " parts and " + written + " bytes, so it would grow with every frame");
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("couldn't read the game's shared vertex memory", e);
        }
    }

    private static java.lang.reflect.Field field(Class<?> owner, String name) throws NoSuchFieldException {
        java.lang.reflect.Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
    *///?} else {
    private static void check(Minecraft mc) {
        throw new UnsupportedOperationException("the game has no shared vertex memory for frames before 26.2");
    }
    //?}
}
