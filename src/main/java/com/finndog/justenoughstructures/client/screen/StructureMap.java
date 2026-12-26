package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.loot.PoolLinks;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.server.StructureFileList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The structure's files as a map: where it goes and its biomes round the structure, then its first pool,
 * the pools that leads to, each a step further right, and the processors they use. Dragging or the wheel
 * moves it, and a click on a file opens it.
 */
final class StructureMap {
    private static final int W = 108;
    private static final int H = 32;
    private static final int ACROSS = 24;
    private static final int DOWN = 8;
    private static final int LINE = 0xFFE0E0E0;
    /** Lines that lead back, or to a pool beside the one they leave, are fainter, as they cross the rest. */
    private static final int LINE_BACK = 0x60E0E0E0;
    /** The lines of the file under the mouse, and all the others meanwhile. */
    private static final int LINE_LIT = 0xFFFFFF55;
    private static final int LINE_DIM = 0x30E0E0E0;

    /** What the map needs to know about a file to draw it. */
    interface Look {
        String name(StructureFileList.Row row);

        /** What's been done to it, or null if it hasn't been opened. */
        StructureEdit edit(StructureFileList.Row row);

        /** Whether it's the file the map was opened from. */
        boolean from(StructureFileList.Row row);

        void open(StructureFileList.Row row);
    }

    private record Node(StructureFileList.Row row, int x, int y, int column) {
    }

    private record Line(Node from, Node to) {
    }

    private final Font font;
    private List<Node> nodes = List.of();
    private List<Line> lines = List.of();
    private int across, down;
    private double panX, panY;
    private int x, y, w, h;
    private boolean held;
    /** The file to bring to the middle once the map knows how big it is, or null. */
    private Predicate<StructureFileList.Row> centre;

    StructureMap(Font font) {
        this.font = font;
    }

    /** Places the files. {@code start} is the structure's first pool, or null if it has none. */
    void lay(List<StructureFileList.Row> rows, List<PoolLinks.Link> links, ResourceLocation start) {
        Map<ResourceLocation, StructureFileList.Row> pools = new LinkedHashMap<>();
        Map<ResourceLocation, StructureFileList.Row> processors = new LinkedHashMap<>();
        List<StructureFileList.Row> first = new ArrayList<>();
        for (Kind kind : List.of(Kind.SET, Kind.STRUCTURE, Kind.BIOMES)) {
            rows.stream().filter(row -> row.kind() == kind).forEach(first::add);
        }
        rows.stream().filter(row -> row.kind() == Kind.POOL).forEach(row -> pools.put(row.id(), row));
        rows.stream().filter(row -> row.kind() == Kind.PROCESSORS).forEach(row -> processors.put(row.id(), row));

        // Each pool goes as many columns along as it takes to reach it from the first.
        Map<ResourceLocation, Integer> steps = new LinkedHashMap<>();
        Deque<ResourceLocation> queue = new ArrayDeque<>();
        if (start != null && pools.containsKey(start)) {
            steps.put(start, 1);
            queue.add(start);
        }
        while (!queue.isEmpty()) {
            ResourceLocation from = queue.poll();
            for (PoolLinks.Link link : links) {
                if (!link.processors() && link.from().equals(from) && pools.containsKey(link.to()) && !steps.containsKey(link.to())) {
                    steps.put(link.to(), steps.get(from) + 1);
                    queue.add(link.to());
                }
            }
        }
        // Pools only an alias leads to have nothing drawn to them.
        pools.keySet().forEach(id -> steps.putIfAbsent(id, 2));
        int last = steps.values().stream().mapToInt(Integer::intValue).max().orElse(0);

        Map<Integer, List<StructureFileList.Row>> columns = new HashMap<>();
        columns.put(0, first);
        steps.forEach((id, step) -> columns.computeIfAbsent(step, key -> new ArrayList<>()).add(pools.get(id)));
        columns.put(last + 1, new ArrayList<>(processors.values()));
        int tallest = columns.values().stream().mapToInt(List::size).max().orElse(1);
        List<Node> placed = new ArrayList<>();
        Map<ResourceLocation, Node> poolNodes = new HashMap<>();
        Map<ResourceLocation, Node> processorNodes = new HashMap<>();
        Node middle = null;
        for (int column = 0; column <= last + 1; column++) {
            List<StructureFileList.Row> these = columns.getOrDefault(column, List.of());
            int top = (tallest - these.size()) * (H + DOWN) / 2;
            for (int i = 0; i < these.size(); i++) {
                StructureFileList.Row row = these.get(i);
                Node node = new Node(row, column * (W + ACROSS), top + i * (H + DOWN), column);
                placed.add(node);
                switch (row.kind()) {
                    case POOL -> poolNodes.put(row.id(), node);
                    case PROCESSORS -> processorNodes.put(row.id(), node);
                    case STRUCTURE -> middle = node;
                    default -> {
                    }
                }
            }
        }
        List<Line> drawn = new ArrayList<>();
        for (Node node : placed) {
            if (node.column() == 0 && node != middle && middle != null) {
                drawn.add(new Line(node, middle));
            }
        }
        if (middle != null && start != null && poolNodes.containsKey(start)) {
            drawn.add(new Line(middle, poolNodes.get(start)));
        }
        for (PoolLinks.Link link : links) {
            Node from = poolNodes.get(link.from());
            Node to = (link.processors() ? processorNodes : poolNodes).get(link.to());
            if (from != null && to != null && from != to) {
                drawn.add(new Line(from, to));
            }
        }
        nodes = placed;
        lines = drawn;
        across = (last + 2) * (W + ACROSS) - ACROSS;
        down = tallest * (H + DOWN) - DOWN;
    }

    /** Brings a file to the middle, as near as the map goes, the next time it's drawn. */
    void centreOn(Predicate<StructureFileList.Row> file) {
        centre = file;
    }

    void render(GuiGraphics g, ToolsUi ui, Look look, int x, int y, int w, int h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        if (centre != null) {
            nodes.stream().filter(node -> centre.test(node.row())).findFirst().ifPresent(node -> {
                panX = 8 + node.x() + W / 2.0 - w / 2.0;
                panY = 8 + node.y() + H / 2.0 - h / 2.0;
            });
            centre = null;
        }
        keepIn();
        g.fill(x, y, x + w, y + h, 0xFF000000);
        g.fillGradient(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF6E7C90, 0xFF343B48);
        Gui.scissor(g, x + 1, y + 1, x + w - 1, y + h - 1);
        int left = x + (across + 16 < w ? (w - across) / 2 : 8) - (int) Math.round(panX);
        int top = y + (down + 16 < h ? (h - down) / 2 : 8) - (int) Math.round(panY);
        Node over = nodes.stream().filter(node -> ui.hovered(left + node.x(), top + node.y(), W, H) && ui.hovered(x + 1, y + 1, w - 2, h - 2)).findFirst().orElse(null);
        // Those that lead back go under the rest, and the hovered file's over all of them.
        for (Line line : lines) {
            if (leadsBack(line)) {
                line(g, line, left, top, over == null ? LINE_BACK : LINE_DIM);
            }
        }
        for (Line line : lines) {
            if (!leadsBack(line)) {
                line(g, line, left, top, over == null ? LINE : LINE_DIM);
            }
        }
        for (Line line : lines) {
            if (line.from() == over || line.to() == over) {
                line(g, line, left, top, LINE_LIT);
            }
        }
        for (Node node : nodes) {
            node(g, ui, look, node, left + node.x(), top + node.y());
        }
        Gui.endScissor(g);
    }

    private static boolean leadsBack(Line line) {
        return line.to().column() <= line.from().column() && line.from().column() > 0;
    }

    private void line(GuiGraphics g, Line line, int left, int top, int colour) {
        Node from = line.from();
        Node to = line.to();
        if (from.column() == to.column()) {
            // Above or below each other: straight down for neighbours, else round the side.
            Node upper = from.y() < to.y() ? from : to;
            Node lower = upper == from ? to : from;
            int side = left + from.x() + W + 6;
            if (lower.y() - upper.y() <= H + DOWN) {
                down(g, left + from.x() + W / 2, top + upper.y() + H, top + lower.y(), colour);
            } else {
                along(g, left + from.x() + W, side, top + upper.y() + H / 2, colour);
                along(g, left + from.x() + W, side, top + lower.y() + H / 2, colour);
                down(g, side, top + upper.y() + H / 2, top + lower.y() + H / 2, colour);
            }
            return;
        }
        boolean forward = to.column() > from.column();
        int x1 = left + from.x() + (forward ? W : 0);
        int x2 = left + to.x() + (forward ? 0 : W);
        // Turns just before the file it leads to, so lines from one pool share the way there.
        int turn = forward ? x2 - ACROSS / 2 : x2 + ACROSS / 2;
        int y1 = top + from.y() + H / 2;
        int y2 = top + to.y() + H / 2;
        along(g, Math.min(x1, turn), Math.max(x1, turn), y1, colour);
        down(g, turn, Math.min(y1, y2), Math.max(y1, y2), colour);
        along(g, Math.min(turn, x2), Math.max(turn, x2), y2, colour);
    }

    private static void along(GuiGraphics g, int x1, int x2, int y, int colour) {
        g.fill(x1, y, x2 + 1, y + 1, colour);
    }

    private static void down(GuiGraphics g, int x, int y1, int y2, int colour) {
        g.fill(x, y1, x + 1, y2 + 1, colour);
    }

    private void node(GuiGraphics g, ToolsUi ui, Look look, Node node, int nx, int ny) {
        int x1 = Math.max(nx, x + 1);
        int y1 = Math.max(ny, y + 1);
        int x2 = Math.min(nx + W, x + w - 1);
        int y2 = Math.min(ny + H, y + h - 1);
        if (x1 >= x2 || y1 >= y2) {
            return;
        }
        StructureFileList.Row row = node.row();
        boolean over = ui.hovered(x1, y1, x2 - x1, y2 - y1);
        if (look.from(row)) {
            g.fill(nx - 1, ny - 1, nx + W + 1, ny + H + 1, 0xFFFFFFFF);
        }
        g.fill(nx, ny, nx + W, ny + H, over ? 0xFFFFFFFF : 0xFF000000);
        Gui.tone(g, nx + 1, ny + 1, nx + W - 1, ny + H - 1, Gui.Tone.PANEL);
        g.fill(nx + 1, ny + 1, nx + W - 1, ny + 16, Gui.BAND);
        Gui.smallItem(g, StructureFilePane.icon(row.kind()), nx + 3, ny + 2);
        ui.press(x1, y1, x2 - x1, y2 - y1, () -> look.open(row), Narration.button(Component.literal(look.name(row))));
        ui.tooltip(x1, y1, x2 - x1, y2 - y1, Component.literal(row.id().toString()));
        // After the file's own tooltip, so a badge's shows over it.
        int right = StructureFilePane.marks(g, ui, row, look.edit(row), nx + W - 4, ny + 4);
        Gui.drawClipped(g, font, look.name(row), nx + 18, ny + 4, right - nx - 20, 0xFFFFFFFF, true);
        Component kind = Component.translatable("screen.justenoughstructures.files.map." + row.kind().key());
        Gui.fine(g, font, kind.getString(), nx + 4, ny + 20, Gui.labelSoftSmall());
        if (row.users().size() > 1) {
            String shared = "×" + row.users().size();
            Gui.fine(g, font, shared, nx + W - 4 - Gui.fineWidth(font, shared), ny + 20, Gui.labelSoftSmall());
        }
    }

    private void keepIn() {
        panX = Math.max(0, Math.min(panX, Math.max(0, across + 16 - w)));
        panY = Math.max(0, Math.min(panY, Math.max(0, down + 16 - h)));
    }

    private boolean contains(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    boolean press(double mouseX, double mouseY) {
        held = contains(mouseX, mouseY);
        return held;
    }

    boolean drag(double dx, double dy) {
        if (held) {
            panX -= dx;
            panY -= dy;
            keepIn();
        }
        return held;
    }

    void release() {
        held = false;
    }

    /** The wheel moves it up and down, or along when it only goes on that way. */
    boolean scroll(double mouseX, double mouseY, double delta, boolean sideways) {
        if (!contains(mouseX, mouseY)) {
            return false;
        }
        if (sideways || down + 16 <= h) {
            panX -= delta * 24;
        } else {
            panY -= delta * 24;
        }
        keepIn();
        return true;
    }
}
