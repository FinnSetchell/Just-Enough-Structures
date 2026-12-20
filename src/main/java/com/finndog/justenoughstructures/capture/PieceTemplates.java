package com.finndog.justenoughstructures.capture;

import com.finndog.justenoughstructures.mixin.ListPoolElementAccessor;
import com.finndog.justenoughstructures.mixin.SinglePoolElementAccessor;
import com.finndog.justenoughstructures.mixin.TemplateStructurePieceAccessor;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.ListPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/**
 * Which templates a structure's piece places, for tracing its containers back to them and for laying
 * it out to edit. A new kind of piece or pool element goes here, so both know it.
 */
final class PieceTemplates {
    private PieceTemplates() {
    }

    /**
     * Gives {@code found} each template the piece places that has an id, in order, as it's come to:
     * one that can't be read leaves the ones before it found. Says whether all the piece places are
     * templates with an id; structure code builds the rest, and an empty pool element places nothing.
     */
    static boolean each(StructurePiece piece, StructureTemplateManager manager, BiConsumer<ResourceLocation, StructureTemplate> found) {
        if (piece instanceof TemplateStructurePiece templatePiece) {
            TemplateStructurePieceAccessor accessor = (TemplateStructurePieceAccessor) templatePiece;
            found.accept(accessor.justenoughstructures$templateLocation(), accessor.justenoughstructures$template());
            return true;
        }
        return piece instanceof PoolElementStructurePiece pool && each(pool.getElement(), manager, found);
    }

    /**
     * Gives {@code found} each template the piece is made from that has no file. A missing file reads
     * as no template the first time and, once the game has made an empty one in its place, as one of
     * no size.
     */
    static void missing(StructurePiece piece, StructureTemplateManager manager, Consumer<ResourceLocation> found) {
        if (piece instanceof TemplateStructurePiece templatePiece) {
            missing(((TemplateStructurePieceAccessor) templatePiece).justenoughstructures$templateLocation(), manager, found);
        } else if (piece instanceof PoolElementStructurePiece pool) {
            missing(pool.getElement(), manager, found);
        }
    }

    private static void missing(StructurePoolElement element, StructureTemplateManager manager, Consumer<ResourceLocation> found) {
        if (element instanceof SinglePoolElement single) {
            ((SinglePoolElementAccessor) single).justenoughstructures$template().left().ifPresent(id -> missing(id, manager, found));
        } else if (element instanceof ListPoolElement list) {
            for (StructurePoolElement inner : ((ListPoolElementAccessor) list).justenoughstructures$elements()) {
                missing(inner, manager, found);
            }
        }
    }

    private static void missing(ResourceLocation id, StructureTemplateManager manager, Consumer<ResourceLocation> found) {
        if (id != null && manager.get(id).map(template -> template.getSize().equals(Vec3i.ZERO)).orElse(true)) {
            found.accept(id);
        }
    }

    /** A list element places all of its elements at the same spot. */
    private static boolean each(StructurePoolElement element, StructureTemplateManager manager, BiConsumer<ResourceLocation, StructureTemplate> found) {
        if (element instanceof SinglePoolElement single) {
            Optional<ResourceLocation> named = ((SinglePoolElementAccessor) single).justenoughstructures$template().left();
            named.flatMap(manager::get).ifPresent(template -> found.accept(named.get(), template));
            return named.isPresent();
        }
        if (element instanceof ListPoolElement list) {
            boolean all = true;
            for (StructurePoolElement inner : ((ListPoolElementAccessor) list).justenoughstructures$elements()) {
                all &= each(inner, manager, found);
            }
            return all;
        }
        return false;
    }
}
