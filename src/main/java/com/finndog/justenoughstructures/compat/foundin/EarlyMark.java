package com.finndog.justenoughstructures.compat.foundin;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.screen.Gui;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

/**
 * The small "i" at the bottom of a Found in structures page while its recipe viewer shows an early
 * loot index, whose tooltip says the full list is still being built. It goes once the viewer shows
 * the finished one. Drawn live with the rows, so it comes and goes without the viewer reloading.
 *
 * <p>No viewer lets a recipe draw on its page, so the lowest row on it draws the mark just below
 * itself, at its right end. Rows are drawn top to bottom, so which is lowest is known from the frame
 * before: a row drawn no lower than the one before it starts a frame.
 */
public final class EarlyMark {
    private static final ResourceLocation ICON = JustEnoughStructures.id("textures/gui/early.png");
    private static final int SIZE = 9;
    private static final int GAP = 2;
    private static final int COLOUR = 0xFF404040;
    private static final int COLOUR_DARK = 0xFFBBBBBB;
    private static final int TOOLTIP_WIDTH = 200;

    // Client thread only, as rows are drawn there.
    private static float lastRowY = Float.NaN;
    private static float lowest = Float.NaN;
    private static float lowestBefore = Float.NaN;

    // When the mark and its tooltip were last drawn, and where the mark was on screen. Read by the scripted scenarios.
    private static volatile long drawnAt;
    private static volatile long tooltipAt;
    private static volatile int[] drawnWhere;
    private static volatile String tooltipKey;

    private EarlyMark() {
    }

    /**
     * Called by each row as it's drawn, with the pose at the row's top left corner and the mouse from
     * there. {@code early}: the viewer shows an early index. {@code held}: the finished one is here but
     * held from the viewer, so the tooltip says it's ready. {@code frame}: how far the viewer's frame
     * around a row reaches past it, so the mark goes below that. {@code dark} is for a dark background.
     */
    public static void underRow(GuiGraphics g, boolean early, boolean held, double mouseX, double mouseY, int frame, boolean dark) {
        // Once the build has failed, the early index is all there will be.
        if (!early || ClientIndex.indexFailed()) {
            return;
        }
        float y = Gui.origin(g)[1];
        if (Float.isNaN(lastRowY) || y <= lastRowY) {
            lowestBefore = lowest;
            lowest = y;
        } else {
            lowest = Math.max(lowest, y);
        }
        lastRowY = y;
        if (y != lowestBefore) {
            return;
        }
        int x = FoundInRow.WIDTH + frame - SIZE;
        int top = FoundInRow.HEIGHT + frame + GAP;
        Gui.icon(g, ICON, x, top, SIZE, SIZE, dark ? COLOUR_DARK : COLOUR, false);
        float[] origin = Gui.origin(g);
        drawnAt = System.nanoTime();
        drawnWhere = new int[]{Math.round(origin[0]) + x + SIZE / 2, Math.round(origin[1]) + top + SIZE / 2};
        if (mouseX >= x && mouseX < x + SIZE && mouseY >= top && mouseY < top + SIZE) {
            tooltip(g, origin, held, mouseX, mouseY);
        }
    }

    /** The tooltip, drawn from the screen's corner so it stays on screen as other tooltips do. */
    private static void tooltip(GuiGraphics g, float[] origin, boolean held, double mouseX, double mouseY) {
        Font font = Minecraft.getInstance().font;
        String key = held ? "viewer.justenoughstructures.early.held" : "viewer.justenoughstructures.early";
        List<FormattedCharSequence> lines = font.split(Component.translatable(key), TOOLTIP_WIDTH);
        Gui.push(g);
        Gui.translate(g, -origin[0], -origin[1]);
        g.renderTooltip(font, lines, Math.round(origin[0] + (float) mouseX), Math.round(origin[1] + (float) mouseY));
        Gui.pop(g);
        tooltipKey = key;
        tooltipAt = System.nanoTime();
    }

    /** Whether the mark has been drawn since {@code nanos}. Test hook for the scripted scenarios. */
    public static boolean drawnSince(long nanos) {
        return drawnWhere != null && drawnAt - nanos > 0;
    }

    /** Whether the mark's tooltip has been drawn since {@code nanos}. Test hook for the scripted scenarios. */
    public static boolean tooltipSince(long nanos) {
        return tooltipAt != 0 && tooltipAt - nanos > 0;
    }

    /** The lang key of the tooltip's text when it was last drawn, or null if it never has been. Test hook for the scripted scenarios. */
    public static String tooltipKey() {
        return tooltipKey;
    }

    /** The middle of the mark on screen when it was last drawn, or null if it never has been. Test hook for the scripted scenarios. */
    public static int[] where() {
        return drawnWhere;
    }
}
