package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.tools;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.server.MinecraftServer;

/**
 * Each control on Pack tools' rules page, used once: who can locate, teleport and use Pack tools,
 * a player's name added and taken off, where loot is shown, changed containers, and a whole mod
 * hidden and shown. Each change has to reach the server's settings, and the page has to show it,
 * before the next. The settings as they were are put back at the end.
 */
final class PackToolsRulesScenario {
    private static final String NAME = "Rules_Test";
    private static final int WAIT = 200;

    private PackToolsRulesScenario() {
    }

    static Director build(Minecraft mc) {
        ServerConfig.Settings[] before = new ServerConfig.Settings[1];
        Director d = new Director(mc);
        d.then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(until(() -> browser(mc).idle(), 600))
                .then(moveTo(() -> browser(mc).button("tools"), 10))
                .then(click())
                .then(until(() -> tools(mc) != null && tools(mc).loaded(), 200))
                .then(run(() -> tools(mc).showSection("rules")))
                .then(pause(10))
                .then(run(() -> before[0] = ServerConfig.get()))
                .then(shoot("r01_rules"));

        // The three level buttons are drawn in this order: locate, teleport, Pack tools.
        d.then(use(mc, () -> levelButton(mc, 0), s -> s.locatePermission() == next(before[0].locatePermission(), 0), "the locate level"));
        d.then(use(mc, () -> levelButton(mc, 1), s -> s.teleportPermission() == next(before[0].teleportPermission(), 0), "the teleport level"));
        d.then(use(mc, () -> levelButton(mc, 2), s -> s.packTools().permissionLevel() == next(before[0].packTools().permissionLevel(), -1),
                "the Pack tools level"));
        d.then(use(mc, () -> toggle(mc, "Show where loot is"), s -> s.showLootLocations() != before[0].showLootLocations(), "where loot is shown"));
        d.then(use(mc, () -> toggle(mc, "Use changed containers, spawners and blocks"), s -> s.containerChanges() != before[0].containerChanges(),
                "using changed containers"));

        d.then(run(() -> ((EditBox) Reflect.get(rules(mc), "nameBox")).setValue(NAME)))
                .then(pause(5))
                .then(use(mc, () -> spot(mc, s -> "Add".equals(label(s))), s -> s.packTools().players().contains(NAME), "a player's name added"))
                .then(use(mc, () -> spot(mc, s -> hint(s).equals("Take " + NAME + " off the list")),
                        s -> !s.packTools().players().contains(NAME), "a player's name taken off"));

        String[] mod = new String[1];
        d.then(run(() -> mod[0] = firstModChip(mc)))
                .then(use(mc, () -> spot(mc, s -> hint(s).equals("Hide the whole mod") && title(s).equals(mod[0])),
                        s -> s.hiddenMods().size() == before[0].hiddenMods().size() + 1, "a whole mod hidden"))
                .then(use(mc, () -> spot(mc, s -> hint(s).equals("Show the whole mod") && title(s).equals(mod[0].replace(chip(mod[0]), "Hidden: " + chip(mod[0])))),
                        s -> s.hiddenMods().equals(before[0].hiddenMods()),
                        "the mod shown again"))
                .then(shoot("r02_changed"));

        // Put it all back as it was.
        d.then(run(() -> {
                    MinecraftServer server = mc.getSingleplayerServer();
                    server.execute(() -> PackToolsServer.saveRules(server, before[0]));
                }))
                .then(until(() -> ServerConfig.get().equals(before[0]), WAIT))
                .then(run(() -> {
                    if (!ServerConfig.get().equals(before[0])) {
                        throw new IllegalStateException("The settings weren't put back: " + ServerConfig.get() + ", wanted " + before[0]);
                    }
                    JustEnoughStructures.LOGGER.info("PACK_TOOLS_RULES every control on the rules page reached the server");
                }));
        return d;
    }

    /** Clicks a control, then waits for the server's settings to pass {@code check} and the page to show them. */
    private static Director.Action use(Minecraft mc, java.util.function.Supplier<Object> control, Predicate<ServerConfig.Settings> check, String what) {
        Object[] clicked = new Object[1];
        return Director.chain(
                run(() -> {
                    clicked[0] = control.get();
                    if (clicked[0] == null) {
                        throw new IllegalStateException("No control for " + what + " on the rules page");
                    }
                    ((Runnable) Reflect.call(clicked[0], "action")).run();
                }),
                until(() -> check.test(ServerConfig.get()) && ServerConfig.get().equals(shown(mc)), WAIT),
                run(() -> {
                    if (!check.test(ServerConfig.get())) {
                        throw new IllegalStateException("Changing " + what + " didn't reach the server: " + ServerConfig.get());
                    }
                    if (!ServerConfig.get().equals(shown(mc))) {
                        throw new IllegalStateException("The rules page doesn't show " + what + " as changed: " + shown(mc));
                    }
                }),
                pause(5));
    }

    private static int next(int level, int lowest) {
        return level >= 4 ? lowest : level + 1;
    }

    private static ServerConfig.Settings shown(Minecraft mc) {
        Object state = tools(mc) == null ? null : Reflect.get(tools(mc), "state");
        return state == null ? null : (ServerConfig.Settings) Reflect.call(state, "settings");
    }

    private static Object rules(Minecraft mc) {
        for (Object section : ((java.util.Map<?, ?>) Reflect.get(tools(mc), "sections")).values()) {
            if (section.getClass().getSimpleName().equals("ToolsRules")) {
                return section;
            }
        }
        throw new IllegalStateException("Pack tools has no rules page");
    }

    /** The controls drawn in the last frame, in the order they were drawn. */
    private static List<Object> spots(Minecraft mc) {
        return new ArrayList<>((List<?>) Reflect.get(Reflect.get(tools(mc), "ui"), "spots"));
    }

    private static Object spot(Minecraft mc, Predicate<Object> which) {
        for (Object spot : spots(mc)) {
            if (Reflect.call(spot, "action") != null && which.test(spot)) {
                return spot;
            }
        }
        return null;
    }

    private static String label(Object spot) {
        Object label = Reflect.call(spot, "label");
        return label == null ? "" : (String) label;
    }

    /** What the narrator calls the control, as in "Show where loot is: ON button". */
    private static String title(Object spot) {
        return narrated(spot, "title");
    }

    /** The tooltip the narrator reads after it. */
    private static String hint(Object spot) {
        return narrated(spot, "hint");
    }

    private static String narrated(Object spot, String part) {
        Object narration = Reflect.call(spot, "narration");
        if (narration == null || !narration.getClass().getSimpleName().equals("Narration")) {
            return "";
        }
        Object text = Reflect.call(narration, part);
        return text == null ? "" : ((net.minecraft.network.chat.Component) text).getString();
    }

    /** A chip's own text, from its title: "%s button" in English. */
    private static String chip(String title) {
        return title.endsWith(" button") ? title.substring(0, title.length() - " button".length()) : title;
    }

    private static Object toggle(Minecraft mc, String name) {
        return spot(mc, s -> label(s).isEmpty() && title(s).startsWith(name + ":"));
    }

    private static Object levelButton(Minecraft mc, int index) {
        List<Object> levels = new ArrayList<>();
        for (Object spot : spots(mc)) {
            String label = label(spot);
            if (Reflect.call(spot, "action") != null
                    && (label.equals("Everyone") || label.startsWith("Level ") || label.equals("Nobody else"))) {
                levels.add(spot);
            }
        }
        return index < levels.size() ? levels.get(index) : null;
    }

    /** The narrated title of the first mod's chip that isn't hidden. */
    private static String firstModChip(Minecraft mc) {
        for (Object spot : spots(mc)) {
            if (Reflect.call(spot, "action") != null && hint(spot).equals("Hide the whole mod")) {
                return title(spot);
            }
        }
        throw new IllegalStateException("No mod to hide on the rules page");
    }
}
