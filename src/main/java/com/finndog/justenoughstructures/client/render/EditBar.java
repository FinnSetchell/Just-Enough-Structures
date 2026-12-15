package com.finndog.justenoughstructures.client.render;

import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.server.EditPlots;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;

/**
 * The slim bar along the top of the screen while editing a structure: the structure, the piece the
 * player is in, named in its outline's colour, how many changed blocks a save would keep and the seed,
 * as the server sent them. Like the outlines it belongs to the
 * level it arrived in, so it goes with a move to another dimension or leaving the game.
 */
public final class EditBar {
    private static final String KEYS = "screen.justenoughstructures.edit_bar.";
    private static final int HEIGHT = 12;
    private static final int BACKGROUND = 0xA0000000;
    private static final int TEXT = 0xFFFFFFFF;

    private static Messages.EditBar bar;
    private static ClientLevel level;

    private EditBar() {
    }

    public static void set(Minecraft minecraft, Messages.EditBar sent) {
        bar = sent.structure() == null ? null : sent;
        level = bar == null ? null : minecraft.level;
    }

    /** What to show now: nothing outside the edit dimension or in a level the bar didn't come in. */
    public static Messages.EditBar shown(Minecraft minecraft) {
        ClientLevel now = minecraft.level;
        if (bar == null || now == null || now != level || !now.dimension().equals(EditPlots.LEVEL)) {
            return null;
        }
        return bar;
    }

    /** Draws the bar, from a loader's HUD hook. Nothing while the HUD is hidden with F1. */
    public static void draw(Minecraft minecraft, GuiGraphics g) {
        Messages.EditBar shown = shown(minecraft);
        // A screen's own title goes where the bar is; chat is at the bottom, so it keeps the bar.
        if (shown == null || hudHidden(minecraft) || minecraft.screen != null && !(minecraft.screen instanceof ChatScreen)) {
            return;
        }
        Font font = minecraft.font;
        int width = minecraft.getWindow().getGuiScaledWidth();
        Component line = fit(font, shown, width - 8);
        g.fill(0, 0, width, HEIGHT, BACKGROUND);
        g.drawString(font, line, Math.max(4, (width - font.width(line)) / 2), 2, TEXT);
    }

    private static boolean hudHidden(Minecraft minecraft) {
        //? if >=26.2 {
        /*return minecraft.gui.hud.isHidden();
        *///?} else {
        return minecraft.options.hideGui;
        //?}
    }

    /**
     * The bar's text, the most that fits: the seed goes first, then the piece is named by the last part
     * of its template's path only.
     */
    static Component fit(Font font, Messages.EditBar shown, int room) {
        for (int step = 0; step < 3; step++) {
            Component line = line(shown, step < 1, step < 2);
            if (step == 2 || font.width(line) <= room) {
                return line;
            }
        }
        throw new IllegalStateException();
    }

    private static Component line(Messages.EditBar shown, boolean seed, boolean wholePiece) {
        List<Component> parts = new ArrayList<>();
        parts.add(Component.translatable(KEYS + "structure", StructureNames.structure(shown.structure())));
        if (shown.unsaved() < 0) {
            parts.add(Component.translatable(KEYS + "placing").withStyle(ChatFormatting.GRAY));
        } else {
            parts.add(piece(shown, wholePiece));
            parts.add(shown.unsaved() > 0
                    ? Component.translatable(KEYS + "unsaved", shown.unsaved()).withStyle(ChatFormatting.YELLOW)
                    : Component.translatable(KEYS + "all_saved").withStyle(ChatFormatting.GRAY));
        }
        if (seed) {
            parts.add(Component.translatable(KEYS + "seed", String.valueOf(shown.seed())).withStyle(ChatFormatting.GRAY));
        }
        MutableComponent line = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                line.append(Component.translatable(KEYS + "separator").withStyle(ChatFormatting.DARK_GRAY));
            }
            line.append(parts.get(i));
        }
        return line;
    }

    private static Component piece(Messages.EditBar shown, boolean whole) {
        if (shown.piece() == null) {
            return Component.translatable(KEYS + (shown.codeBuilt() ? "code_built" : "no_piece")).withStyle(ChatFormatting.GRAY);
        }
        String path = shown.piece().getPath();
        String name = whole ? shown.piece().toString() : path.substring(path.lastIndexOf('/') + 1);
        return Component.translatable(KEYS + "piece",
                Component.literal(name).withStyle(style -> style.withColor(TextColor.fromRgb(shown.colour()))));
    }
}
