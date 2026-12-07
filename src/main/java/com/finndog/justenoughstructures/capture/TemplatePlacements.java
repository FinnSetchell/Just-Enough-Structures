package com.finndog.justenoughstructures.capture;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * The template being placed right now on a thread that's capturing a structure, so the capture
 * knows which template really filled each container. Pieces can place several templates at one
 * spot, and processors can drop blocks, so where a template could have put a container isn't
 * enough. On any other thread this does nothing.
 *
 * <p>A capture for the edit dimension also keeps where and how each template was placed, as it was
 * placed: some pieces only settle their height while placing (the igloo moves itself to the ground
 * and back), so the piece's own fields can't say.
 */
public final class TemplatePlacements {
    private static final ThreadLocal<Deque<StructureTemplate>> PLACING = new ThreadLocal<>();
    private static final ThreadLocal<List<Placed>> RECORDED = new ThreadLocal<>();

    /** A template placed at {@code offset}, turned and flipped about {@code pivot}. */
    record Placed(StructureTemplate template, BlockPos offset, Rotation rotation, Mirror mirror, BlockPos pivot) {
    }

    private TemplatePlacements() {
    }

    static void begin() {
        PLACING.set(new ArrayDeque<>());
    }

    static void end() {
        PLACING.remove();
    }

    /** Starts keeping every placement on this thread, forgetting any kept before. */
    static void record() {
        RECORDED.set(new ArrayList<>());
    }

    /** The placements kept since {@link #record()}, and stops keeping them. */
    static List<Placed> recorded() {
        List<Placed> out = RECORDED.get();
        RECORDED.remove();
        return out == null ? List.of() : out;
    }

    public static void push(StructureTemplate template, BlockPos offset, StructurePlaceSettings settings) {
        Deque<StructureTemplate> placing = PLACING.get();
        if (placing != null) {
            placing.push(template);
            List<Placed> recorded = RECORDED.get();
            if (recorded != null) {
                recorded.add(new Placed(template, offset.immutable(), settings.getRotation(), settings.getMirror(), settings.getRotationPivot().immutable()));
            }
        }
    }

    public static void pop() {
        Deque<StructureTemplate> placing = PLACING.get();
        if (placing != null && !placing.isEmpty()) {
            placing.pop();
        }
    }

    /** The template being placed, or null if it's structure code placing blocks itself. */
    static StructureTemplate current() {
        Deque<StructureTemplate> placing = PLACING.get();
        return placing == null ? null : placing.peek();
    }
}
