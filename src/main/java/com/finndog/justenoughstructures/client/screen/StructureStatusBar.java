package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Standing;
import com.finndog.justenoughstructures.server.StructureFileList;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

/**
 * The bar over an open file in the file editor: what was last said, or else how the file stands, with what
 * can be done about that and about the other structures sharing it.
 */
final class StructureStatusBar {
    private static final String PREFIX = "screen.justenoughstructures.files.";
    private static final int HEIGHT = 13;
    /** How many of the structures sharing a file are named in the tooltip. */
    private static final int MOST_USERS = 12;
    /** The bar reaches this far past its text. */
    private static final int EDGE = 2;

    /** Something said in place of how the file stands, in one of the colours of {@link ToolsUi}. {@code more} is for the tooltip, or null. */
    record Message(Component text, int colour, Component more) {
    }

    /** What the bar's buttons do. */
    interface Actions {
        /** Keeps or removes the open file's edit, by the numbers in {@link JesNetwork}. */
        void file(int action);

        /** Gives the structure its own copy of the open file. */
        void copy();

        /** Puts the mod's changes into the edit. */
        void merge();

        void showChanges();

        /** Runs /reload, for a file that waits for one. */
        void reload();
    }

    private final Font font;
    private final ToolsUi ui;
    private final Actions actions;

    StructureStatusBar(Font font, ToolsUi ui, Actions actions) {
        this.font = font;
        this.ui = ui;
        this.actions = actions;
    }

    /** {@code row} is the file in the list, or null if it isn't there. Over the map, {@code mapped}, only a message shows. */
    void render(GuiGraphics g, StructureEdit edit, boolean mapped, StructureFileList.Row row, Message message, int x, int right, int y) {
        if (mapped && message == null) {
            return;
        }
        int kind = message != null ? kind(message) : kind(edit);
        Component said = message != null ? message.text() : standing(edit);
        int colour = message != null ? message.colour() : ToolsUi.statusColours(kind)[1];
        g.fill(x - EDGE, y, right + EDGE, y + HEIGHT, ToolsUi.statusColours(kind)[0]);
        if (!mapped) {
            if (edit.standing().use().needsReload()) {
                right = button(g, Component.translatable("screen.justenoughstructures.tools.reload"), right, y, actions::reload);
            }
            if (message != null && row != null && row.copyable()) {
                right = copyButton(g, right, y);
            } else if (message == null) {
                right = row != null && row.users().size() > 1 ? shared(g, row, right, y, x + font.width(said) + 10) : right;
            }
            right = choices(g, edit, message != null, right, y);
        }
        String shown = Gui.clip(font, said.getString(), right - x - 6);
        g.drawString(font, shown, x, y + 3, colour, false);
        if (message != null && message.more() != null) {
            ui.tooltip(x, y, right - x, HEIGHT, said, message.more());
        } else if (!shown.equals(said.getString())) {
            ui.tooltip(x, y, right - x, HEIGHT, said);
        }
    }

    private static int kind(Message message) {
        return message.colour() == ToolsUi.bad() ? ToolsUi.STATUS_BAD : message.colour() == ToolsUi.good() ? ToolsUi.STATUS_GOOD : ToolsUi.STATUS_CHANGED;
    }

    private static int kind(StructureEdit edit) {
        return fresh(edit) ? ToolsUi.STATUS_NEW : unsaved(edit) ? ToolsUi.STATUS_CHANGED
                : edit.standing().isLeftOut() ? ToolsUi.STATUS_BAD : ToolsSection.statusKind(edit.view().status());
    }

    private static boolean fresh(StructureEdit edit) {
        return edit.view().original() == null && edit.view().current() == null;
    }

    /** Whether being unsaved is what matters most: an edit that needs a look says that instead. */
    private static boolean unsaved(StructureEdit edit) {
        LootOverrides.Status status = edit.view().status();
        return edit.dirty() && !edit.standing().isLeftOut() && (status == LootOverrides.Status.NONE || status == LootOverrides.Status.ACTIVE);
    }

    private static Component standing(StructureEdit edit) {
        LootOverrides.Status status = edit.view().status();
        if (fresh(edit)) {
            return text("status.new");
        }
        if (unsaved(edit)) {
            return Component.translatable("screen.justenoughstructures.editor.unsaved");
        }
        return status == LootOverrides.Status.ACTIVE && edit.view().original() == null && edit.standing().use() == Standing.Use.IN_USE ? text("status.own")
                : StructureFilePane.status(status, edit.standing());
    }

    /** What can be done about how the file stands. Returns the x before the buttons. */
    private int choices(GuiGraphics g, StructureEdit edit, boolean message, int right, int y) {
        List<OverrideChoices> choices = message ? List.of() : OverrideChoices.of(edit.view().status());
        if (choices.isEmpty() && edit.view().original() != null && (edit.dirty() || edit.view().status() != LootOverrides.Status.NONE)) {
            choices = List.of(OverrideChoices.SEE_CHANGES);
        }
        for (int i = choices.size() - 1; i >= 0; i--) {
            OverrideChoices choice = choices.get(i);
            right = button(g, choice.label(), right, y, switch (choice) {
                case USE_MODS -> () -> actions.file(JesNetwork.ACTION_REMOVE);
                case KEEP -> () -> actions.file(JesNetwork.ACTION_KEEP);
                case MERGE -> actions::merge;
                case SEE_CHANGES -> actions::showChanges;
            });
        }
        return right;
    }

    /** Says that other structures use the file too, naming them in the tooltip, with a button to give this one its own copy. */
    private int shared(GuiGraphics g, StructureFileList.Row row, int right, int y, int from) {
        if (row.copyable()) {
            right = copyButton(g, right, y);
        }
        String used = text("used_by", row.users().size()).getString();
        int w = Math.min(font.width(used), right - from - 4);
        if (w < 20) {
            return right;
        }
        int x = right - w - 4;
        Gui.drawClipped(g, font, used, x, y + 3, w, ToolsUi.changed(), false);
        if (ui.hovered(x, y, w, HEIGHT)) {
            List<Component> lines = new ArrayList<>(List.of(text("shared_hint")));
            row.users().stream().limit(MOST_USERS).forEach(user -> lines.add(Component.literal(name(user)).withStyle(ChatFormatting.GRAY)));
            if (row.users().size() > MOST_USERS) {
                lines.add(text("users_more", row.users().size() - MOST_USERS).withStyle(ChatFormatting.GRAY));
            }
            ui.tooltip(x, y, w, HEIGHT, lines.toArray(Component[]::new));
        }
        return x - 6;
    }

    private int copyButton(GuiGraphics g, int right, int y) {
        return button(g, text("copy"), right, y, actions::copy, text("copy_hint"));
    }

    private static String name(ResourceLocation structure) {
        String name = LootOptions.STRUCTURES.name(structure.toString());
        return name != null ? name : StructureNames.structure(structure);
    }

    private int button(GuiGraphics g, Component label, int right, int y, Runnable action, Component... tip) {
        int w = ui.buttonWidth(label);
        ui.button(g, label, right - w, y, w, HEIGHT, true, action, tip);
        return right - w - 2;
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable(PREFIX + key, args);
    }
}
