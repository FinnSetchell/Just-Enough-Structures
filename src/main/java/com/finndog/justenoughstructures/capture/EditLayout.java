package com.finndog.justenoughstructures.capture;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.EmptyPoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/**
 * A structure as the preview laid it out, for placing in the edit dimension: what it built
 * ({@code snapshot}), each template it placed, where and how, in the order they were placed, and the
 * boxes of the pieces its code built without a template. Positions are the sandbox's.
 */
public record EditLayout(StructureSnapshot snapshot, List<Template> templates, List<BoundingBox> codeBuilt) {

    /** A template placed at {@code offset}, turned and flipped about {@code pivot}. */
    public record Template(ResourceLocation id, StructureTemplate template, BlockPos offset, Rotation rotation, Mirror mirror, BlockPos pivot) {
        public StructurePlaceSettings settings() {
            return new StructurePlaceSettings().setRotation(rotation).setMirror(mirror).setRotationPivot(pivot);
        }

        public BoundingBox box() {
            return template.getBoundingBox(settings(), offset);
        }
    }

    /**
     * The templates of a structure's own pieces that were placed, each once, and the boxes of the
     * pieces built by code. A template that no piece names (structure code placing one itself) is
     * left out, as there's no id to save its changes under; its blocks are in the snapshot.
     */
    static EditLayout of(StructureSnapshot snapshot, StructureStart start, StructureTemplateManager manager, List<TemplatePlacements.Placed> placed) {
        Map<StructureTemplate, ResourceLocation> ids = new IdentityHashMap<>();
        List<BoundingBox> codeBuilt = new ArrayList<>();
        for (StructurePiece piece : start.getPieces()) {
            boolean places = !(piece instanceof PoolElementStructurePiece pool && pool.getElement() instanceof EmptyPoolElement);
            if (!PieceTemplates.each(piece, manager, (id, template) -> ids.put(template, id)) && places) {
                codeBuilt.add(piece.getBoundingBox());
            }
        }
        List<Template> out = new ArrayList<>();
        for (TemplatePlacements.Placed one : placed) {
            ResourceLocation id = ids.get(one.template());
            if (id == null) {
                continue;
            }
            Template template = new Template(id, one.template(), one.offset(), one.rotation(), one.mirror(), one.pivot());
            // Placed again in each chunk it reaches: kept once.
            if (out.stream().noneMatch(other -> other.template() == template.template() && other.offset().equals(template.offset())
                    && other.rotation() == template.rotation() && other.mirror() == template.mirror())) {
                out.add(template);
            }
        }
        return new EditLayout(snapshot, List.copyOf(out), List.copyOf(codeBuilt));
    }
}
