package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.editor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.screen.LootEditorScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.Component;

/**
 * The loot editor's form for functions whose settings changed shape over versions, from a table
 * typed into the JSON view: random enchantments from one tag, from a list, and lore added at a line
 * or written over in part. From 1.21 these draw the id set box and the list's mode rows; on 1.20.1
 * the older settings. Nothing is saved.
 */
final class FormControlsScenario {
    private static final String TABLE = """
            {"type": "minecraft:chest", "pools": [{"rolls": 1, "entries": [
              {"type": "minecraft:item", "name": "minecraft:book", "functions": [
                {"function": "minecraft:enchant_randomly", "options": "#minecraft:on_random_loot"},
                {"function": "minecraft:set_lore", "lore": ["\\"First\\""], "mode": "insert", "offset": 1}]},
              {"type": "minecraft:item", "name": "minecraft:book", "functions": [
                {"function": "minecraft:enchant_randomly", "options": ["minecraft:sharpness", "minecraft:mending"]},
                {"function": "minecraft:set_lore", "lore": ["\\"Second\\""], "mode": "replace_section", "offset": 0, "size": 2}]}
            ]}]}""";

    private FormControlsScenario() {
    }

    static Director build(Minecraft mc) {
        Director d = new Director(mc);
        d.then(run(() -> mc.setScreen(new LootEditorScreen(null, Ids.of("justenoughstructures", "chests/form_controls"), "Form controls"))))
                .then(until(() -> editor(mc) != null && editor(mc).loaded(), 400))
                .then(pause(20))
                .then(run(() -> editor(mc).showJson(TABLE)))
                .then(pause(20))
                .then(shoot("fc01_json"))
                .then(moveTo(() -> widget(mc, "screen.justenoughstructures.editor.form"), 15))
                .then(click())
                .then(pause(30))
                .then(run(() -> editor(mc).pick(0, 0)))
                .then(pause(30))
                .then(shoot("fc02_one_tag_insert"))
                .then(run(() -> editor(mc).pick(0, 1)))
                .then(pause(30))
                .then(shoot("fc03_list_replace_section"))
                .then(run(() -> {
                    editor(mc).discard();
                    editor(mc).onClose();
                }))
                .then(until(() -> mc.screen == null, 100));
        return d;
    }

    /** The middle of the editor's button with this label. */
    private static int[] widget(Minecraft mc, String key) {
        String label = Component.translatable(key).getString();
        for (GuiEventListener child : mc.screen.children()) {
            if (child instanceof AbstractWidget w && w.getMessage().getString().equals(label)) {
                return new int[]{w.getX() + w.getWidth() / 2, w.getY() + w.getHeight() / 2};
            }
        }
        throw new IllegalStateException("No " + label + " button on " + mc.screen);
    }
}
