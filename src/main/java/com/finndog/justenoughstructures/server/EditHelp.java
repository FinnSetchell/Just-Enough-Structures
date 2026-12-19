package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * What {@code /jes edit help} says: a button for each edit command, which runs that command when
 * clicked in chat and says what it does when hovered over, so the buttons and the typed commands go the
 * same way. Toggles show the way they'd switch now. Also the line players get as they start editing,
 * pointing them at the help.
 */
public final class EditHelp {
    private static final String KEYS = "commands.justenoughstructures.edit.help.";

    private EditHelp() {
    }

    /** The lines of {@code /jes edit help} for this player. */
    public static List<Component> lines(ServerPlayer player) {
        ResourceLocation structure = EditSessions.structure(player);
        if (structure == null) {
            return List.of(Component.translatableWithFallback(KEYS + "not_editing",
                    "You're not editing a structure. Type /jes edit load <structure>, or pick Edit in world on a structure in Pack tools"));
        }
        boolean boxes = EditSessions.boxesShown(player);
        boolean jigsaws = EditSessions.jigsawsUnlocked(player);
        Messages.EditVoids voids = EditSessions.voids(player);
        return List.of(
                Component.translatableWithFallback(KEYS + "title", "Editing %s. Click a button, or hover over one to see what it does:",
                        structure.toString()),
                row(changes(player),
                        button("save", "Save", "save_hover", "Keeps the changed blocks, to use from the next /reload", "/jes edit save", false),
                        button("discard", "Discard", "discard_hover", "Throws away the changes not saved and places the structure again", "/jes edit discard", false),
                        button("status", "Status", "status_hover", "Says how many changed blocks a save would keep and leave out", "/jes edit status", false),
                        button("reroll", "Reroll", "reroll_hover", "Places the structure again with another layout", "/jes edit reroll", false),
                        button("seed", "Seed...", "seed_hover", "Puts the reroll command in the chat box, to type the seed to lay it out with", "/jes edit reroll ", true)),
                row(boxes
                                ? button("boxes_off", "Hide outlines", "boxes_off_hover", "Hides the outline around each piece", "/jes edit boxes off", false)
                                : button("boxes_on", "Show outlines", "boxes_on_hover", "Shows the outline around each piece, in its template's colour", "/jes edit boxes on", false),
                        voids.shown()
                                ? button("voids_hide", "Hide voids", "voids_hide_hover", "Stops drawing the structure voids", "/jes edit voids hide", false)
                                : button("voids_show", "Show voids", "voids_show_hover", "Draws the structure voids near you as small red boxes", "/jes edit voids show", false),
                        voids.clickable()
                                ? button("voids_through", "Click through voids", "voids_through_hover", "Clicks go through structure voids to the block behind", "/jes edit voids hitbox off", false)
                                : button("voids_click", "Click voids", "voids_click_hover", "Clicks stop at structure voids, so you can break them", "/jes edit voids hitbox on", false),
                        jigsaws
                                ? button("jigsaws_lock", "Lock jigsaws", "jigsaws_lock_hover", "Saves leave out changes to jigsaw blocks again", "/jes edit jigsaws lock", false)
                                : button("jigsaws_unlock", "Unlock jigsaws", "jigsaws_unlock_hover", "Lets saves keep changes to jigsaw blocks, which decide how the pieces join", "/jes edit jigsaws unlock", false),
                        button("leave", "Leave", "leave_hover", "Takes you back to where you were before editing", "/jes edit leave", false)));
    }

    /** The button that shows the list of changes, for a game with JES to show it, or null. */
    private static Component changes(ServerPlayer player) {
        return JesNetwork.canSend(player, JesNetwork.TRANSFER)
                ? button("changes", "Changes", "changes_hover", "Lists each change with a preview of it, to look over before saving", "/jes edit changes", false)
                : null;
    }

    /** The line sent as a player starts editing: the help is there, with the command itself to click. */
    public static Component hint() {
        return Component.translatableWithFallback(KEYS + "hint", "Type %s for buttons to save, reroll, leave and more",
                button("hint_command", "/jes edit help", "hint_hover", "Shows the buttons", "/jes edit help", false));
    }

    /**
     * The line sent as a player starts editing, after the one saying what they're editing: the feature isn't
     * finished, and other mods can change a structure as it loads, which a save would keep.
     */
    public static Component disclaimer() {
        return Component.translatableWithFallback(KEYS + "disclaimer",
                "%s this feature is still a work in progress. If the top bar shows changes as soon as the structure loads, you didn't make them, "
                        + "but saving would still apply them to new copies of this structure. Either leave this structure unedited, or use %s to keep only the changes you want",
                Component.translatableWithFallback(KEYS + "disclaimer_label", "Disclaimer:").withStyle(ChatFormatting.GOLD),
                button("disclaimer_command", "/jes edit changes", "changes_hover", "Lists each change with a preview of it, to look over before saving",
                        "/jes edit changes", false));
    }

    /** Buttons side by side, leaving out any that's null. */
    private static Component row(Component... buttons) {
        MutableComponent row = Component.empty();
        boolean first = true;
        for (Component button : buttons) {
            if (button == null) {
                continue;
            }
            if (!first) {
                row.append(" ");
            }
            row.append(button);
            first = false;
        }
        return row;
    }

    /** A chat button: runs {@code command}, or with {@code suggest} puts it in the chat box, and shows what it does and the command on hover. */
    private static Component button(String key, String fallback, String hoverKey, String hoverFallback, String command, boolean suggest) {
        Component hover = Component.translatableWithFallback(KEYS + hoverKey, hoverFallback)
                .append("\n").append(Component.literal(command.trim()).withStyle(ChatFormatting.GRAY));
        //? if >=26.1 {
        /*ClickEvent click = suggest ? new ClickEvent.SuggestCommand(command) : new ClickEvent.RunCommand(command);
        HoverEvent show = new HoverEvent.ShowText(hover);
        *///?} else {
        ClickEvent click = new ClickEvent(suggest ? ClickEvent.Action.SUGGEST_COMMAND : ClickEvent.Action.RUN_COMMAND, command);
        HoverEvent show = new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover);
        //?}
        return Component.translatableWithFallback(KEYS + "button", "[%s]", Component.translatableWithFallback(KEYS + key, fallback))
                .withStyle(style -> style.withColor(ChatFormatting.AQUA).withClickEvent(click).withHoverEvent(show));
    }
}
