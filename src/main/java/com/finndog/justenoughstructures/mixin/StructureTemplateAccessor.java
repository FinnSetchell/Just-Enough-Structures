package com.finndog.justenoughstructures.mixin;

import java.util.List;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * A template's blocks, to find and patch the containers in it, and its entities, to read what loot
 * they hold. The game's own sorting of a palette's blocks, to build a palette again after changing
 * its blocks.
 */
@Mixin(StructureTemplate.class)
public interface StructureTemplateAccessor {
    /** A template with nothing in it, whose constructor is private from 26.4. */
    @Invoker("<init>")
    static StructureTemplate justenoughstructures$create() {
        throw new AssertionError();
    }

    @Accessor("palettes")
    List<StructureTemplate.Palette> justenoughstructures$palettes();

    @Accessor("entityInfoList")
    List<StructureTemplate.StructureEntityInfo> justenoughstructures$entities();

    @Accessor("size")
    void justenoughstructures$size(Vec3i size);

    /** Puts a block in the list of full blocks, block entities or other blocks, as loading a template does. */
    @Invoker("addToLists")
    static void justenoughstructures$addToLists(StructureTemplate.StructureBlockInfo info, List<StructureTemplate.StructureBlockInfo> fullBlocks,
                                                List<StructureTemplate.StructureBlockInfo> blockEntities, List<StructureTemplate.StructureBlockInfo> otherBlocks) {
        throw new AssertionError();
    }

    /** Sorts the three lists and joins them in the order the game places them. */
    @Invoker("buildInfoList")
    static List<StructureTemplate.StructureBlockInfo> justenoughstructures$buildInfoList(List<StructureTemplate.StructureBlockInfo> fullBlocks,
                                                                                       List<StructureTemplate.StructureBlockInfo> blockEntities,
                                                                                       List<StructureTemplate.StructureBlockInfo> otherBlocks) {
        throw new AssertionError();
    }
}
