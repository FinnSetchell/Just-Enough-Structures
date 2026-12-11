package com.finndog.justenoughstructures.overrides;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/** A spot in a structure template that a patch changes: the template, the palette, or {@link #EVERY_PALETTE}, and the spot in it. */
public record TemplateSpot(ResourceLocation template, int palette, BlockPos pos) {
    /** The palette of a patch that's for the spot in every palette of its template, as container, spawner and mob patches are. */
    public static final int EVERY_PALETTE = -1;

    public TemplateSpot {
        pos = pos.immutable();
    }

    /** The spot in every palette of a template. */
    public static TemplateSpot of(ResourceLocation template, BlockPos pos) {
        return new TemplateSpot(template, EVERY_PALETTE, pos);
    }
}
