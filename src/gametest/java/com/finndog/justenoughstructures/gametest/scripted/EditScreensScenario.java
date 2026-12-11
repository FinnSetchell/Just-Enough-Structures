package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Director.wheel;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.screen.EditContainerScreen;
import com.finndog.justenoughstructures.client.screen.EditSpawnerScreen;
import com.finndog.justenoughstructures.network.Messages;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/**
 * The chest and spawner screens of the edit plot, opened as the server would open them: the chest
 * with its loot, scrolled and hovered, then the spawner, each closed with Escape. Nothing is saved.
 */
final class EditScreensScenario {
    private EditScreensScenario() {
    }

    static Director build(Minecraft mc) {
        Messages.EditContainer chest = new Messages.EditContainer(BlockPos.ZERO, Ids.parse("minecraft:igloo/top"), new BlockPos(2, 1, 2),
                Ids.parse("minecraft:chest"), "minecraft:chests/igloo_chest", "", false, 27);
        CompoundTag entity = new CompoundTag();
        entity.putString("id", "minecraft:zombie");
        CompoundTag data = new CompoundTag();
        data.put("entity", entity);
        CompoundTag tag = new CompoundTag();
        tag.put("SpawnData", data);
        Messages.EditSpawner spawner = new Messages.EditSpawner(BlockPos.ZERO, Ids.parse("minecraft:igloo/bottom"), new BlockPos(3, 2, 3),
                Ids.parse("minecraft:spawner"), tag, "minecraft:zombie", 0, "");
        Director d = new Director(mc);
        d.then(run(() -> EditContainerScreen.open(mc, chest)))
                .then(until(() -> mc.screen instanceof EditContainerScreen, 40))
                .then(pause(40))
                .then(moveTo(() -> centre(mc), 20))
                .then(pause(10))
                .then(shoot("e01_chest"))
                .then(wheel(-1))
                .then(pause(10))
                .then(shoot("e02_chest_scrolled"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> mc.screen == null, 40))
                .then(run(() -> EditSpawnerScreen.open(mc, spawner)))
                .then(until(() -> mc.screen instanceof EditSpawnerScreen, 40))
                .then(pause(20))
                .then(moveTo(() -> centre(mc), 20))
                .then(pause(10))
                .then(shoot("e03_spawner"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> mc.screen == null, 40));
        return d;
    }

    private static int[] centre(Minecraft mc) {
        return new int[]{mc.getWindow().getGuiScaledWidth() / 2, mc.getWindow().getGuiScaledHeight() / 2};
    }
}
