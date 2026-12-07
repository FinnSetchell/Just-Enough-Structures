package com.finndog.justenoughstructures.mixin;

import java.util.List;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Makes a new palette, which starts with empty caches, to put in place of one whose blocks were changed. */
@Mixin(StructureTemplate.Palette.class)
public interface StructureTemplatePaletteAccessor {
    @Invoker("<init>")
    static StructureTemplate.Palette justenoughstructures$create(List<StructureTemplate.StructureBlockInfo> blocks) {
        throw new AssertionError();
    }
}
