package com.finndog.justenoughstructures.overrides;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/**
 * Saved structure changes that no longer fit their piece, because its mod changed or removed it. Each
 * loaded piece keeps the ones found as it loaded, so a /reload, which loads every piece again, starts
 * them afresh. {@link #check} goes through every changed piece, loading the ones nothing has used yet.
 */
public final class Misfits {
    /** What a change changes. */
    public enum Kind {
        BLOCK, CONTAINER, SPAWNER, MOB;

        /** As the patch files, the log and the lang file name it. */
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Why a change doesn't fit. Only {@link #CHANGED}'s change is still used. */
    public enum Reason {
        /** The piece is gone: its mod removed or renamed it. */
        NO_PIECE,
        /** The piece has no such palette. */
        NO_PALETTE,
        /** The spot is outside the piece. */
        OUTSIDE,
        /** The piece has another block there. */
        OTHER_BLOCK,
        /** The piece's block there holds other data. */
        OTHER_DATA,
        /** The piece has no such mob there to take out. */
        NO_MOB,
        /** The piece has no such container there. */
        NO_CONTAINER,
        /** The piece has no such spawner there. */
        NO_SPAWNER,
        /** A spawner can't become that block in this game. */
        CANT_BECOME,
        /** The mod changed the container's loot table or the spawner's mob; the change is used over it. */
        CHANGED
    }

    /**
     * A change to {@code template} that doesn't fit. {@code palette} is the palette's index, or
     * {@link TemplateSpot#EVERY_PALETTE}; {@code pos} the spot. {@code made} is what the change was made
     * against and {@code now} what the piece has there now, "" for nothing.
     */
    public record Misfit(ResourceLocation template, Kind kind, int palette, BlockPos pos, String made, String now, Reason reason) {
        public boolean used() {
            return reason == Reason.CHANGED;
        }
    }

    /** What each loaded piece was found with as it loaded, for as long as it's in use. */
    private static final Map<StructureTemplate, List<Misfit>> FOUND = Collections.synchronizedMap(new WeakHashMap<>());

    private Misfits() {
    }

    /** Notes a change that doesn't fit {@code template} as it loads, in place of one noted for the same spot. */
    static void found(StructureTemplate template, Kind kind, PatchStore.Spot change, String now, Reason reason) {
        Misfit misfit = new Misfit(change.template(), kind, change.palette(), change.pos(), change.against(), now, reason);
        FOUND.compute(template, (key, before) -> {
            List<Misfit> out = before == null ? new ArrayList<>() : new ArrayList<>(before);
            out.removeIf(other -> other.kind() == kind && other.palette() == misfit.palette() && other.pos().equals(misfit.pos()));
            out.add(misfit);
            return List.copyOf(out);
        });
    }

    /** What {@code template} was found with as it loaded. */
    public static List<Misfit> of(StructureTemplate template) {
        return FOUND.getOrDefault(template, List.of());
    }

    /** A saved change, as a misfit names it. */
    private record Saved(Kind kind, int palette, BlockPos pos, String made) {
    }

    /**
     * Every change in use that doesn't fit its piece, by piece. Loads each changed piece nothing has
     * loaded yet; a piece that won't load is gone, and none of its changes fit.
     */
    public static List<Misfit> check(StructureTemplateManager templates) {
        List<Misfit> out = new ArrayList<>();
        for (ResourceLocation id : TemplatePatches.changed()) {
            Optional<StructureTemplate> template = templates.get(id);
            if (template.isPresent()) {
                // The record is the piece's as it loaded; a change undone or replaced since in Pack tools is gone from the
                // saved ones at once, but the piece keeps its record until the next /reload.
                Set<Saved> saved = new HashSet<>();
                TemplatePatches.forEachChange(id, (kind, change) -> saved.add(new Saved(kind, change.palette(), change.pos(), change.against())));
                of(template.get()).stream().filter(misfit -> saved.contains(new Saved(misfit.kind(), misfit.palette(), misfit.pos(), misfit.made()))).forEach(out::add);
            } else {
                TemplatePatches.forEachChange(id, (kind, change) -> out.add(new Misfit(id, kind, change.palette(), change.pos(), change.against(), "", Reason.NO_PIECE)));
            }
        }
        return out;
    }
}
