package com.finndog.justenoughstructures.client.render;

import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.server.EditPlots;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
//? if >=26.1 {
/*import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
*///?} else {
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
//?}

/**
 * The outlines of the pieces in the structure edit plot the player is in, as the server sent them.
 * They belong to the level they arrived in, so moving to another dimension or leaving the game drops
 * them without the server having to say so.
 */
public final class EditOutlines {
    private static List<Codecs.EditBox> boxes = List.of();
    private static ClientLevel level;

    private EditOutlines() {
    }

    public static void set(Minecraft minecraft, List<Codecs.EditBox> sent) {
        boxes = List.copyOf(sent);
        level = sent.isEmpty() ? null : minecraft.level;
    }

    /** What to draw now: nothing outside the edit dimension or in a level the boxes didn't come in. */
    public static List<Codecs.EditBox> shown(Minecraft minecraft) {
        ClientLevel now = minecraft.level;
        if (now == null || now != level || !now.dimension().equals(EditPlots.LEVEL)) {
            return List.of();
        }
        return boxes;
    }

    //? if >=26.1 {
    /*/^*
     * Each client tick: adds the outlines to the game's own per-tick gizmos, which it draws every frame
     * until the next tick, the same on every loader.
     ^/
    public static void tick(Minecraft minecraft) {
        for (Codecs.EditBox box : shown(minecraft)) {
            Gizmos.cuboid(new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1),
                    GizmoStyle.stroke(0xFF000000 | box.colour(), 2.0F));
        }
    }
    *///?} else {
    /**
     * Draws the outlines, from a loader's world render hook. {@code pose} is the level's: on 1.20.1 it
     * holds the camera's turn, from 1.21 the game keeps that elsewhere and a new one does.
     */
    public static void draw(Minecraft minecraft, PoseStack pose, Vec3 camera) {
        List<Codecs.EditBox> shown = shown(minecraft);
        if (shown.isEmpty()) {
            return;
        }
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        for (Codecs.EditBox box : shown) {
            LevelRenderer.renderLineBox(pose, lines, box.minX(), box.minY(), box.minZ(), box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1,
                    (box.colour() >> 16 & 0xFF) / 255.0F, (box.colour() >> 8 & 0xFF) / 255.0F, (box.colour() & 0xFF) / 255.0F, 1.0F);
        }
        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }
    //?}
}
