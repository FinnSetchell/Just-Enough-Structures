package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Director.wheel;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.command;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.player;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.serverUntil;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.widget;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.client.screen.EditContainerScreen;
import com.finndog.justenoughstructures.client.screen.EditSpawnerScreen;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.server.EditSessions;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * The chest and spawner screens of the edit plot, opened in one as the server would open them. The chest:
 * its loot, scrolled and hovered, the Chances and Roll tabs, Roll again, both Pack tools links and back,
 * then a click outside to close it. The spawner: its Pack tools link and back, then Done. Nothing is saved.
 */
final class EditScreensScenario {
    private static final String SCREEN = "com.finndog.justenoughstructures.client.screen.";
    private static final long[] SEED = {0L};
    private static final ResourceLocation IGLOO = Ids.parse("minecraft:igloo");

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
        // In a plot, as the server says there whether this player may use Pack tools, which the popups' links need.
        d.then(command(mc, "jes edit load " + IGLOO))
                .then(serverUntil(mc, server -> EditSessions.placed(IGLOO) != null, 2400, "the igloo to be placed in its plot"))
                .then(until(PackToolsRequests::canUsePackTools, 100))
                .then(check(PackToolsRequests::canUsePackTools, () -> "In the plot, the server never said Pack tools can be used"))
                .then(pause(40))
                .then(run(() -> EditContainerScreen.open(mc, chest)))
                .then(until(() -> mc.screen instanceof EditContainerScreen, 40))
                .then(pause(40))
                .then(moveTo(() -> centre(mc), 20))
                .then(pause(10))
                .then(shoot("e01_chest"))
                .then(wheel(-1))
                .then(pause(10))
                .then(shoot("e02_chest_scrolled"))
                // The Chances tab, then back to the roll.
                .then(moveTo(link(mc, "ChestPopup", "ODDS"), 12))
                .then(click())
                .then(pause(10))
                .then(check(() -> "ODDS".equals(view(mc)), () -> "the Chances tab left the chest on " + view(mc)))
                .then(shoot("e02b_chest_chances"))
                .then(moveTo(link(mc, "ChestPopup", "ROLL"), 12))
                .then(click())
                .then(pause(10))
                .then(check(() -> "ROLL".equals(view(mc)), () -> "the Roll tab left the chest on " + view(mc)))
                // Roll again: a new seed and a new roll that comes back.
                .then(run(() -> SEED[0] = seed(mc)))
                .then(moveTo(() -> widget(mc.screen, "reroll"), 12))
                .then(click())
                .then(until(() -> seed(mc) != SEED[0] && Reflect.get(popup(mc), "items") != null, 200))
                .then(check(() -> seed(mc) != SEED[0], () -> "Roll again kept the seed " + SEED[0]))
                .then(check(() -> Reflect.get(popup(mc), "items") != null, () -> "Roll again never got its items back"))
                .then(shoot("e02c_chest_rolled_again"))
                // The chest's Pack tools link opens Chests, and Escape comes back to the chest.
                .then(moveTo(link(mc, "ChestPopup", "TOOLS_CONTAINER"), 12))
                .then(click())
                .then(until(() -> "CHESTS".equals(section(mc)), 100))
                .then(check(() -> "CHESTS".equals(section(mc)), () -> "the chest's Pack tools link opened " + mc.screen + " on " + section(mc)))
                .then(pause(20))
                .then(shoot("e02d_chest_tools"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> mc.screen instanceof EditContainerScreen, 60))
                .then(check(() -> mc.screen instanceof EditContainerScreen, () -> "Escape from Pack tools went to " + mc.screen))
                .then(pause(10))
                // The table's link opens Loot, and back again.
                .then(moveTo(link(mc, "ChestPopup", "TOOLS_TABLE"), 12))
                .then(click())
                .then(until(() -> "LOOT".equals(section(mc)), 100))
                .then(check(() -> "LOOT".equals(section(mc)), () -> "the table's Pack tools link opened " + mc.screen + " on " + section(mc)))
                .then(pause(20))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> mc.screen instanceof EditContainerScreen, 60))
                .then(check(() -> mc.screen instanceof EditContainerScreen, () -> "Escape from the Loot section went to " + mc.screen))
                .then(pause(10))
                // A click outside the popup closes it.
                .then(moveTo(() -> new int[]{6, 6}, 12))
                .then(click())
                .then(until(() -> mc.screen == null, 40))
                .then(check(() -> mc.screen == null, () -> "a click outside the chest left " + mc.screen + " open"))
                .then(run(() -> EditSpawnerScreen.open(mc, spawner)))
                .then(until(() -> mc.screen instanceof EditSpawnerScreen, 40))
                .then(pause(20))
                .then(moveTo(() -> centre(mc), 20))
                .then(pause(10))
                .then(shoot("e03_spawner"))
                // The spawner's Pack tools link opens Spawners, and back.
                .then(moveTo(link(mc, "SpawnerPopup", "TOOLS"), 12))
                .then(click())
                .then(until(() -> "SPAWNERS".equals(section(mc)), 100))
                .then(check(() -> "SPAWNERS".equals(section(mc)), () -> "the spawner's Pack tools link opened " + mc.screen + " on " + section(mc)))
                .then(pause(20))
                .then(shoot("e04_spawner_tools"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> mc.screen instanceof EditSpawnerScreen, 60))
                .then(check(() -> mc.screen instanceof EditSpawnerScreen, () -> "Escape from the Spawners section went to " + mc.screen))
                .then(pause(10))
                .then(moveTo(() -> widget(mc.screen, "close"), 12))
                .then(click())
                .then(until(() -> mc.screen == null, 40))
                .then(check(() -> mc.screen == null, () -> "Done left " + mc.screen + " open"))
                .then(command(mc, "jes edit leave"))
                .then(serverUntil(mc, server -> !EditSessions.editing(player(mc, server)), 400, "the player to leave the plot"))
                .then(run(() -> JustEnoughStructures.LOGGER.info("Edit screens: every control answered")));
        return d;
    }

    private static Object popup(Minecraft mc) {
        return Reflect.get(mc.screen, "popup");
    }

    private static String view(Minecraft mc) {
        return mc.screen instanceof EditContainerScreen ? String.valueOf(Reflect.get(popup(mc), "view")) : "no chest: " + mc.screen;
    }

    private static long seed(Minecraft mc) {
        return (Long) Reflect.get(popup(mc), "seed");
    }

    private static String section(Minecraft mc) {
        Object screen = mc.screen;
        return screen != null && screen.getClass().getName().equals(SCREEN + "PackToolsScreen") ? String.valueOf(Reflect.call(screen, "section")) : null;
    }

    /** The middle of a tab or link of the open popup, failing if it isn't shown. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Supplier<int[]> link(Minecraft mc, String popupClass, String action) {
        return () -> {
            try {
                Class enumClass = Class.forName(SCREEN + popupClass + "$Action");
                int[] at = (int[]) Reflect.invoke(popup(mc), "linkCentre", Enum.valueOf(enumClass, action));
                if (at == null) {
                    throw new IllegalStateException("No " + action + " link on " + mc.screen);
                }
                return at;
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    private static int[] centre(Minecraft mc) {
        return new int[]{mc.getWindow().getGuiScaledWidth() / 2, mc.getWindow().getGuiScaledHeight() / 2};
    }
}
