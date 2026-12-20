package com.finndog.justenoughstructures.gametest.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Which chunks of a level show their entities, for the test of a mob placed in one that doesn't. */
@Mixin(ServerLevel.class)
public interface EntityManagerAccessor {
    @Accessor("entityManager")
    PersistentEntitySectionManager<Entity> jesTest$entityManager();
}
