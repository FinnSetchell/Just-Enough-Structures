package com.finndog.justenoughstructures.gametest.scripted;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * Reading and clicking the review screen both edit review scenarios drive: its rows by tab, what
 * each thing is decided as, and the spots its list and its tour popup drew last frame.
 */
final class Review {
    /** A row's height, and a piece name's. */
    static final int ROW = 22;
    static final int TAB_H = 21;

    private Review() {
    }

    /** A part of a record the screen keeps, such as a row's {@code items}. */
    static Object part(Object record, String name) {
        for (RecordComponent component : record.getClass().getRecordComponents()) {
            if (component.getName().equals(name)) {
                try {
                    component.getAccessor().setAccessible(true);
                    return component.getAccessor().invoke(record);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("No " + name + " on " + record.getClass());
    }

    /** Every row, over every tab. */
    static List<?> groups(Object screen) {
        return (List<?>) Reflect.get(screen, "groups");
    }

    static String tab(Object screen) {
        return String.valueOf(Reflect.get(screen, "tab"));
    }

    /** The open tab's rows, in the order they're drawn. */
    static List<?> shown(Object screen) {
        String tab = tab(screen);
        return groups(screen).stream().filter(group -> String.valueOf(part(group, "tab")).equals(tab)).toList();
    }

    static List<?> items(Object group) {
        return (List<?>) part(group, "items");
    }

    static String name(Object group) {
        return ((Component) part(group, "name")).getString();
    }

    /** The index among the open tab's rows of the first whose name has {@code text}, failing if there's none. */
    static int row(Object screen, String text) {
        List<?> shown = shown(screen);
        for (int i = 0; i < shown.size(); i++) {
            if (name(shown.get(i)).contains(text)) {
                return i;
            }
        }
        throw new IllegalStateException("No row with " + text + " in " + shown.stream().map(Review::name).toList());
    }

    /** What a thing is decided as: true for the first side, false for the second, null for neither. */
    static Boolean choice(Object screen, Object item) {
        for (Class<?> c = screen.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals("choice") && m.getParameterCount() == 1) {
                    try {
                        m.setAccessible(true);
                        return (Boolean) m.invoke(screen, item);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
        }
        throw new IllegalStateException("No choice() on " + screen.getClass());
    }

    /** How many of a row's things are decided as {@code side}. */
    static long decided(Object screen, Object group, Boolean side) {
        return items(group).stream().filter(item -> java.util.Objects.equals(choice(screen, item), side)).count();
    }

    /** How many things over every tab are decided as {@code side}. */
    static long decidedAll(Object screen, Boolean side) {
        return groups(screen).stream().mapToLong(group -> decided(screen, group, side)).sum();
    }

    @SuppressWarnings("unchecked")
    static Map<Object, Boolean> chosen(Object screen) {
        return (Map<Object, Boolean>) Reflect.get(screen, "chosen");
    }

    /** The middle of a row of the open tab. */
    @SuppressWarnings("unchecked")
    static int[] rowSpot(Object screen, int index) {
        List<int[]> spots = (List<int[]>) Reflect.get(screen, "rowSpots");
        if (index >= spots.size()) {
            throw new IllegalStateException("Row " + index + " isn't drawn; " + spots.size() + " are");
        }
        return spots.get(index);
    }

    /** A row's button with this label, acting or not. */
    static EditReview.Spot rowButton(Object screen, int index, String label) {
        EditReview.Spot row = EditReview.rows(screen, ROW).get(index);
        return EditReview.spots(screen).stream().filter(spot -> spot.clicks() && row.holds(spot) && label.equals(spot.label())).findFirst()
                .orElseThrow(() -> new IllegalStateException("Row " + index + " has no " + label + " button"));
    }

    /** The first of the list's slots in a row: the thing as it was. Its second is 28 or so pixels on. */
    static int[] slot(Object screen, int index, boolean after) {
        EditReview.Spot row = EditReview.rows(screen, ROW).get(index);
        int x = row.x() + 2 + 9;
        if (after) {
            // The second slot is after the first and what's between them, an arrow or "or".
            String between = screen instanceof com.finndog.justenoughstructures.client.screen.ChoicesScreen
                    ? label("screen.justenoughstructures.review.or") : "→";
            x = row.x() + 2 + 18 + net.minecraft.client.Minecraft.getInstance().font.width(between) + 4 + 9;
        }
        return new int[]{x, row.y() + 11};
    }

    /** The tab with this name, as the enum says it: BLOCKS, MOBS... */
    static int[] tabSpot(Object screen, String tab) {
        List<String> tabs = groups(screen).stream().map(group -> String.valueOf(part(group, "tab"))).distinct()
                .sorted(java.util.Comparator.comparingInt(name -> List.of("BLOCKS", "CONTAINERS", "SPAWNERS", "MOBS", "REMOVED").indexOf(name))).toList();
        List<EditReview.Spot> spots = EditReview.spots(screen).stream().filter(spot -> spot.clicks() && spot.h() == TAB_H).toList();
        int index = tabs.indexOf(tab);
        if (index < 0 || index >= spots.size()) {
            throw new IllegalStateException("No " + tab + " tab among " + tabs);
        }
        return spots.get(index).centre();
    }

    /** One of the tour popup's buttons, by label. */
    static int[] popupButton(Object screen, String label) {
        return EditReview.spots(screen, "popupUi").stream().filter(spot -> spot.acts() && label.equals(spot.label())).findFirst()
                .map(EditReview.Spot::centre).orElseThrow(() -> new IllegalStateException("The popup has no " + label + " button"));
    }

    static Object popup(Object screen) {
        return Reflect.get(screen, "popup");
    }

    static int tourIndex(Object screen) {
        return popup(screen) == null ? -1 : Reflect.getInt(screen, "tourIndex");
    }

    static int view(Object screen) {
        return Reflect.getInt(screen, "view");
    }

    /** One of the view buttons along the bottom. */
    @SuppressWarnings("unchecked")
    static int[] viewButton(Object screen, int index) {
        Button button = ((List<Button>) Reflect.get(screen, "viewButtons")).get(index);
        return new int[]{button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2};
    }

    /** A vanilla button the screen added, by label. */
    static Button button(Object screen, String label) {
        return ((net.minecraft.client.gui.screens.Screen) screen).children().stream()
                .filter(child -> child instanceof Button button && button.getMessage().getString().equals(label)).map(child -> (Button) child).findFirst()
                .orElseThrow(() -> new IllegalStateException("No " + label + " button on " + screen));
    }

    static int[] centre(Button button) {
        return new int[]{button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2};
    }

    static boolean previewShown(Object screen) {
        Object preview = screen == null ? null : Reflect.get(screen, "preview");
        return preview != null && Reflect.call(preview, "view") != null;
    }

    static int[] previewMiddle(Object screen) {
        Object preview = Reflect.get(screen, "preview");
        return new int[]{Reflect.getInt(preview, "x") + Reflect.getInt(preview, "width") / 2, Reflect.getInt(preview, "y") + Reflect.getInt(preview, "height") / 2};
    }

    /** The tooltip lines the list or the popup would show now, as text. */
    @SuppressWarnings("unchecked")
    static List<String> tooltip(Object screen) {
        Object popup = popup(screen);
        List<Component> lines = popup != null && Reflect.get(popup, "hoveredTip") != null ? (List<Component>) Reflect.get(popup, "hoveredTip")
                : (List<Component>) Reflect.call(Reflect.get(screen, "ui"), "tooltip");
        return lines == null ? List.of() : lines.stream().map(Component::getString).toList();
    }

    /** Every highlight the preview keeps now, however many that is. */
    private static List<com.finndog.justenoughstructures.client.render.Highlight> highlights(Object screen) {
        Object preview = Reflect.get(screen, "preview");
        List<com.finndog.justenoughstructures.client.render.Highlight> out = new java.util.ArrayList<>();
        for (java.lang.reflect.Field field : preview.getClass().getDeclaredFields()) {
            if (field.getType() == com.finndog.justenoughstructures.client.render.Highlight.class) {
                try {
                    field.setAccessible(true);
                    var highlight = (com.finndog.justenoughstructures.client.render.Highlight) field.get(preview);
                    if (highlight != null && highlight.tint() != null) {
                        out.add(highlight);
                    }
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return out;
    }

    /** How many blocks each tint colour covers in the preview now, by the tint's name, such as YOURS and MODS. */
    static Map<String, Integer> tints(Object screen) {
        Map<String, Integer> out = new java.util.TreeMap<>();
        highlights(screen).forEach(highlight -> out.merge(highlight.tint().name(), highlight.positions().size(), Integer::sum));
        return out;
    }

    /** The tint's name over a block of the preview, or null. */
    static String tintAt(Object screen, net.minecraft.core.BlockPos pos) {
        return highlights(screen).stream().filter(highlight -> highlight.positions().contains(pos.asLong())).map(highlight -> highlight.tint().name())
                .findFirst().orElse(null);
    }

    /** Where the tour's thing is in the preview, or null. */
    @SuppressWarnings("unchecked")
    static net.minecraft.core.BlockPos tourSpot(Object screen) {
        Object group = Reflect.get(screen, "tourGroup");
        if (group == null) {
            return null;
        }
        Object item = ((List<?>) part(group, "items")).get(Reflect.getInt(screen, "tourIndex"));
        Object preview = Reflect.get(screen, "preview");
        return (net.minecraft.core.BlockPos) Reflect.invoke(screen, "at", item, Reflect.call(preview, "view"));
    }

    /**
     * What's wrong with the tour's step, or null: its thing alone tinted, blue while it's on the first
     * side or not decided and orange on the second, and the camera turned to it.
     */
    static String tourProblem(Object screen) {
        net.minecraft.core.BlockPos at = tourSpot(screen);
        if (at == null) {
            return "the tour's thing has no spot in the preview";
        }
        Object group = Reflect.get(screen, "tourGroup");
        Object item = ((List<?>) part(group, "items")).get(Reflect.getInt(screen, "tourIndex"));
        String want = Boolean.FALSE.equals(choice(screen, item)) ? "MODS" : "YOURS";
        int tinted = tints(screen).values().stream().mapToInt(Integer::intValue).sum();
        if (!want.equals(tintAt(screen, at)) || tinted != 1) {
            return "the tour's thing at " + at.toShortString() + " is tinted " + tintAt(screen, at) + ", not " + want + ", with " + tinted + " tinted";
        }
        var viewport = (com.finndog.justenoughstructures.client.render.StructureViewport) Reflect.call(Reflect.get(screen, "preview"), "viewport");
        var camera = viewport.camera();
        double off = Math.abs(camera.focusX() - at.getX() - 0.5) + Math.abs(camera.focusY() - at.getY() - 0.5) + Math.abs(camera.focusZ() - at.getZ() - 0.5);
        if (off > 0.6) {
            return "the camera looks at " + camera.focusX() + ", " + camera.focusY() + ", " + camera.focusZ() + ", not the tour's thing at " + at.toShortString();
        }
        return null;
    }

    /** The middle of the list's name over a piece's rows, such as "In no piece". */
    static int[] header(Object screen, String name) {
        return EditReview.spots(screen).stream().filter(spot -> !spot.clicks() && spot.acts() && spot.h() < ROW)
                .filter(spot -> name.equals(narration(screen, spot.centre()))).findFirst().map(EditReview.Spot::centre)
                .orElseThrow(() -> new IllegalStateException("No piece name " + name + " in the list"));
    }

    /** What the narrator reads for the list's control at a point, as text. */
    static String narration(Object screen, int[] at) {
        Object said = Reflect.invoke(Reflect.get(screen, "ui"), "narrationAt", (double) at[0], (double) at[1]);
        return said == null ? "" : String.valueOf(((net.minecraft.network.chat.Component) Review.part(said, "title")).getString());
    }

    static String label(String key) {
        return Component.translatable(key).getString();
    }

    /** Pack tools' Your edits section. */
    private static Object overview(net.minecraft.client.Minecraft mc) {
        return ((Map<?, ?>) Reflect.get(Screens.tools(mc), "sections")).values().stream()
                .filter(section -> section.getClass().getSimpleName().equals("ToolsOverview")).findFirst().orElseThrow();
    }

    /** How many slots Your edits drew last frame. */
    static int toolsSlotCount(net.minecraft.client.Minecraft mc) {
        return ((List<?>) Reflect.get(overview(mc), "slots")).size();
    }

    /** How far Your edits' list is scrolled. */
    static double overviewListScroll(net.minecraft.client.Minecraft mc) {
        return (Double) Reflect.call(Reflect.get(overview(mc), "list"), "offset");
    }

    /**
     * Lays the screen out about {@code width} wide, a GUI scale past the largest the options allow, as on
     * a small window. {@link #guiScale} puts it back.
     */
    static void narrowGui(net.minecraft.client.Minecraft mc, int width) {
        com.mojang.blaze3d.platform.Window window = mc.getWindow();
        window.setGuiScale(Math.max(1, (int) Math.ceil((double) window.getWidth() / width)));
        //? if >=1.21.11 {
        /*mc.screen.resize(window.getGuiScaledWidth(), window.getGuiScaledHeight());
        *///?} else {
        mc.screen.resize(mc, window.getGuiScaledWidth(), window.getGuiScaledHeight());
        //?}
    }

    /** The key of the edit Your edits has selected, or null. */
    static String overviewSelected(net.minecraft.client.Minecraft mc) {
        return (String) Reflect.get(overview(mc), "selected");
    }

    /** The middle of the Overview's slot whose tooltip has this line. */
    @SuppressWarnings("unchecked")
    static int[] overviewSlot(net.minecraft.client.Minecraft mc, String line) {
        Object overview = overview(mc);
        List<String> seen = new java.util.ArrayList<>();
        for (Object slot : (List<?>) Reflect.get(overview, "slots")) {
            List<String> tip = ((List<Component>) Reflect.get(slot, "tip")).stream().map(Component::getString).toList();
            if (tip.contains(line)) {
                return new int[]{Reflect.getInt(slot, "x"), Reflect.getInt(slot, "y")};
            }
            seen.add(tip.toString());
        }
        throw new IllegalStateException("No slot in the Overview says " + line + ": " + seen);
    }

    /** The tooltip Pack tools shows now, line by line. */
    @SuppressWarnings("unchecked")
    static List<String> toolsTooltip(net.minecraft.client.Minecraft mc) {
        List<Component> lines = (List<Component>) Reflect.call(Reflect.get(Screens.tools(mc), "ui"), "tooltip");
        return lines == null ? List.of() : lines.stream().map(Component::getString).toList();
    }

    /**
     * Lays the open screen out {@code width} by {@code height}, as GUI scale 4 does on a 1920 by 1080
     * window (480 by 270), on whatever window the run has. Only the layout is checked like this: the
     * window still draws at its own scale. {@link #layoutBack} puts it back.
     */
    static void layoutAs(net.minecraft.client.Minecraft mc, int width, int height) {
        //? if >=1.21.11 {
        /*mc.screen.resize(width, height);
        *///?} else {
        mc.screen.resize(mc, width, height);
        //?}
    }

    static void layoutBack(net.minecraft.client.Minecraft mc) {
        com.mojang.blaze3d.platform.Window window = mc.getWindow();
        layoutAs(mc, window.getGuiScaledWidth(), window.getGuiScaledHeight());
    }

    /**
     * What's wrong with the review screen's view buttons as laid out: a label wider than its button, which
     * vanilla then scrolls, or a button over another or off the screen. Null when nothing is.
     */
    @SuppressWarnings("unchecked")
    static String viewButtonsProblem(Object screen) {
        net.minecraft.client.gui.screens.Screen shown = (net.minecraft.client.gui.screens.Screen) screen;
        net.minecraft.client.gui.Font font = net.minecraft.client.Minecraft.getInstance().font;
        List<Button> views = (List<Button>) Reflect.get(screen, "viewButtons");
        for (Button view : views) {
            String label = view.getMessage().getString();
            if (font.width(label) > view.getWidth() - 4) {
                return "'" + label + "' needs " + font.width(label) + " but its button is " + view.getWidth() + " wide, at " + shown.width + " by " + shown.height;
            }
            if (view.getX() < 0 || view.getX() + view.getWidth() > shown.width || view.getY() + view.getHeight() > shown.height) {
                return "'" + label + "' is off the screen";
            }
            for (var child : shown.children()) {
                if (child != view && child instanceof net.minecraft.client.gui.components.AbstractWidget other && other.visible
                        && view.getX() < other.getX() + other.getWidth() && other.getX() < view.getX() + view.getWidth()
                        && view.getY() < other.getY() + other.getHeight() && other.getY() < view.getY() + view.getHeight()) {
                    return "'" + label + "' is over '" + other.getMessage().getString() + "'";
                }
            }
        }
        return null;
    }

    /** The line under each row's name in the open tab, as last drawn. */
    @SuppressWarnings("unchecked")
    static List<String> rowLines(Object screen) {
        return List.copyOf((List<String>) Reflect.get(screen, "rowLines"));
    }

    /** A tab whose count isn't the number of things in its rows, or null when none is. */
    static String tabCountProblem(Object screen) {
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) Reflect.get(screen, "tabCounts")).entrySet()) {
            int things = groups(screen).stream().filter(group -> part(group, "tab") == entry.getKey()).mapToInt(group -> items(group).size()).sum();
            if (!String.valueOf(things).equals(entry.getValue())) {
                return "the " + entry.getKey() + " tab says " + entry.getValue() + " for " + things + " changes";
            }
        }
        return null;
    }

    /** Two pieces, such as two palettes of one template, under headers with the same name; null when there are none. */
    static String headerProblem(Object screen) {
        Map<String, java.util.Set<String>> pieces = new java.util.HashMap<>();
        for (Object group : groups(screen)) {
            pieces.computeIfAbsent(((Component) part(group, "pieceName")).getString(), name -> new java.util.TreeSet<>()).add((String) part(group, "piece"));
        }
        return pieces.entrySet().stream().filter(entry -> entry.getValue().size() > 1).map(entry -> "'" + entry.getKey() + "' heads " + entry.getValue())
                .findFirst().orElse(null);
    }

    /** The text cut short in the last frame drawn, in full. */
    static List<String> clippedText() {
        try {
            java.lang.reflect.Field field = com.finndog.justenoughstructures.client.screen.Gui.class.getDeclaredField("CLIPPED");
            field.setAccessible(true);
            return ((List<?>) field.get(null)).stream().map(clipped -> (String) Reflect.get(clipped, "text")).toList();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Sets the GUI scale and lays the screen out again. Returns the scale it had. */
    static int guiScale(net.minecraft.client.Minecraft mc, int scale) {
        int was = mc.options.guiScale().get();
        mc.options.guiScale().set(scale);
        //? if >=1.21.11 {
        /*mc.resizeGui();
        *///?} else {
        mc.resizeDisplay();
        //?}
        return was;
    }
}
