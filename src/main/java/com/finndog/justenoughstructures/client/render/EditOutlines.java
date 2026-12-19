package com.finndog.justenoughstructures.client.render;

import com.finndog.justenoughstructures.client.VoidClicks;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.server.EditPlots;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
//? if >=1.21.11 {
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
 * The outlines of the pieces in the structure edit plot the player is in, as the server sent them, and
 * the structure voids near the player while they're shown. Both belong to the level they arrived in, so
 * moving to another dimension or leaving the game drops them without the server having to say so.
 */
public final class EditOutlines {
    /** How far from the player voids are drawn, each way. */
    private static final int VOID_RANGE = 16;
    /** The most voids drawn, nearest first. */
    private static final int MOST_VOIDS = 4096;
    /** How often the voids near the player are looked for again, in ticks. */
    private static final int VOID_SCAN = 10;
    /** The colour the game's structure blocks draw voids in. */
    private static final int VOID_COLOUR = 0xFF4040;
    /** A void's small cube, the one the game hits when clicks stop at it, within its block. */
    private static final double VOID_LOW = 5.0 / 16.0;
    private static final double VOID_HIGH = 11.0 / 16.0;

    private static List<Messages.EditBox> boxes = List.of();
    private static ClientLevel level;
    private static ClientLevel voidsLevel;
    private static List<BlockPos> voids = List.of();
    private static ClientLevel scannedIn;
    private static long scannedAt;

    private EditOutlines() {
    }

    public static void set(Minecraft minecraft, List<Messages.EditBox> sent) {
        boxes = List.copyOf(sent);
        level = sent.isEmpty() ? null : minecraft.level;
    }

    /** Whether the voids are drawn, and whether clicks stop at them, as the server sent them. */
    public static void setVoids(Minecraft minecraft, Messages.EditVoids sent) {
        voidsLevel = sent.shown() ? minecraft.level : null;
        voids = List.of();
        scannedIn = null;
        VoidClicks.set(sent.clickable());
    }

    /**
     * The structure voids within {@link #VOID_RANGE} blocks of the player while they're shown, found again
     * every {@link #VOID_SCAN} ticks. Chunk sections with no void in their palette are passed over whole.
     */
    private static List<BlockPos> voids(Minecraft minecraft) {
        ClientLevel now = minecraft.level;
        if (now == null || now != voidsLevel || minecraft.player == null || !now.dimension().equals(EditPlots.LEVEL)) {
            return List.of();
        }
        long time = now.getGameTime();
        if (scannedIn == now && Math.abs(time - scannedAt) < VOID_SCAN) {
            return voids;
        }
        scannedIn = now;
        scannedAt = time;
        BlockPos centre = minecraft.player.blockPosition();
        List<BlockPos> found = new ArrayList<>();
        int lowest = Math.max(0, now.getSectionIndex(centre.getY() - VOID_RANGE));
        int highest = Math.min(now.getSectionsCount() - 1, now.getSectionIndex(centre.getY() + VOID_RANGE));
        for (int cx = (centre.getX() - VOID_RANGE) >> 4; cx <= (centre.getX() + VOID_RANGE) >> 4; cx++) {
            for (int cz = (centre.getZ() - VOID_RANGE) >> 4; cz <= (centre.getZ() + VOID_RANGE) >> 4; cz++) {
                LevelChunkSection[] sections = now.getChunk(cx, cz).getSections();
                for (int index = lowest; index <= highest && index < sections.length; index++) {
                    LevelChunkSection section = sections[index];
                    if (section == null || section.hasOnlyAir() || !section.maybeHas(state -> state.is(Blocks.STRUCTURE_VOID))) {
                        continue;
                    }
                    int baseY = now.getSectionYFromSectionIndex(index) << 4;
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                if (section.getBlockState(x, y, z).is(Blocks.STRUCTURE_VOID)) {
                                    BlockPos pos = new BlockPos((cx << 4) + x, baseY + y, (cz << 4) + z);
                                    if (Math.abs(pos.getX() - centre.getX()) <= VOID_RANGE && Math.abs(pos.getY() - centre.getY()) <= VOID_RANGE
                                            && Math.abs(pos.getZ() - centre.getZ()) <= VOID_RANGE) {
                                        found.add(pos);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (found.size() > MOST_VOIDS) {
            found.sort(Comparator.comparingDouble(pos -> pos.distSqr(centre)));
            found = found.subList(0, MOST_VOIDS);
        }
        voids = List.copyOf(found);
        return voids;
    }

    /** What to draw now: nothing outside the edit dimension or in a level the boxes didn't come in. */
    public static List<Messages.EditBox> shown(Minecraft minecraft) {
        ClientLevel now = minecraft.level;
        if (now == null || now != level || !now.dimension().equals(EditPlots.LEVEL)) {
            return List.of();
        }
        return boxes;
    }

    //? if >=1.21.11 {
    /*/^*
     * Each client tick: adds the outlines to the game's own per-tick gizmos, which it draws every frame
     * until the next tick, the same on every loader.
     ^/
    public static void tick(Minecraft minecraft) {
        for (Messages.EditBox box : shown(minecraft)) {
            Gizmos.cuboid(new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1),
                    GizmoStyle.stroke(0xFF000000 | box.colour(), 2.0F));
        }
        for (BlockPos pos : voids(minecraft)) {
            Gizmos.cuboid(new AABB(pos.getX() + VOID_LOW, pos.getY() + VOID_LOW, pos.getZ() + VOID_LOW,
                    pos.getX() + VOID_HIGH, pos.getY() + VOID_HIGH, pos.getZ() + VOID_HIGH), GizmoStyle.stroke(0xFF000000 | VOID_COLOUR, 1.0F));
        }
    }
    *///?} else {
    /**
     * Draws the outlines, from a loader's world render hook. {@code pose} is the level's: on 1.20.1 it
     * holds the camera's turn, from 1.21 the game keeps that elsewhere and a new one does.
     */
    public static void draw(Minecraft minecraft, PoseStack pose, Vec3 camera) {
        List<Messages.EditBox> shown = shown(minecraft);
        List<BlockPos> voids = voids(minecraft);
        if (shown.isEmpty() && voids.isEmpty()) {
            return;
        }
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        for (Messages.EditBox box : shown) {
            LevelRenderer.renderLineBox(pose, lines, box.minX(), box.minY(), box.minZ(), box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1,
                    (box.colour() >> 16 & 0xFF) / 255.0F, (box.colour() >> 8 & 0xFF) / 255.0F, (box.colour() & 0xFF) / 255.0F, 1.0F);
        }
        for (BlockPos pos : voids) {
            LevelRenderer.renderLineBox(pose, lines, pos.getX() + VOID_LOW, pos.getY() + VOID_LOW, pos.getZ() + VOID_LOW,
                    pos.getX() + VOID_HIGH, pos.getY() + VOID_HIGH, pos.getZ() + VOID_HIGH,
                    (VOID_COLOUR >> 16 & 0xFF) / 255.0F, (VOID_COLOUR >> 8 & 0xFF) / 255.0F, (VOID_COLOUR & 0xFF) / 255.0F, 1.0F);
        }
        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }
    //?}
}
