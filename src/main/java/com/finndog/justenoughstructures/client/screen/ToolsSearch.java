package com.finndog.justenoughstructures.client.screen;

import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/**
 * The search box at the top of a Pack tools list. What's typed is kept here, so it's still there when
 * the screen is laid out again, after a resize or a visit to another section.
 */
final class ToolsSearch {
    private final String hint;
    private final Runnable changed;
    private EditBox box;
    private String query = "";

    /**
     * @param hint    lang key of the grey text in the empty box
     * @param changed run when what's typed changes
     */
    ToolsSearch(String hint, Runnable changed) {
        this.hint = hint;
        this.changed = changed;
    }

    /** Adds the box to this layout of the screen, holding what was typed before. */
    void add(PackToolsScreen screen, Font font, int x, int y, int w) {
        Component label = Component.translatable(hint);
        box = screen.add(new EditBox(font, x, y, w, 14, label));
        box.setMaxLength(256);
        box.setHint(label.copy().withStyle(ChatFormatting.DARK_GRAY));
        box.setValue(query);
        box.setResponder(text -> {
            if (!text.equals(query)) {
                query = text;
                changed.run();
            }
        });
    }

    /** Leaves the box out of this layout, as when the list isn't shown. */
    void hide() {
        box = null;
    }

    void tick() {
        if (box != null) {
            //? if <1.21 {
            box.tick();
            //?}
        }
    }

    /** Empties the box, so everything's listed. */
    void clear() {
        query = "";
        if (box != null) {
            box.setValue(query);
        }
    }

    /** What's typed, for knowing when a list has to be found again. */
    String query() {
        return query;
    }

    /** Whether nothing is typed, so everything matches. */
    boolean blank() {
        return query.isBlank();
    }

    /** Whether any of the texts holds what's typed, ignoring case and spaces around it. Nulls are skipped. */
    boolean matches(String... texts) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return true;
        }
        for (String text : texts) {
            if (text != null && text.toLowerCase(Locale.ROOT).contains(q)) {
                return true;
            }
        }
        return false;
    }

    /** Types into the box as a player would, or returns false when it isn't shown. Test hook for the scripted scenarios. */
    boolean type(String text) {
        if (box == null) {
            return false;
        }
        box.setValue(text);
        return true;
    }
}
