package com.finndog.justenoughstructures.overrides;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/** What saving or taking back changes did: whether the file changed, and what to tell the player. */
public record Outcome(boolean done, Component message) {
    /** Whether a message to the player is the one whose lang key ends like this. */
    public static boolean says(Component message, String keyEnd) {
        return message != null && message.getContents() instanceof TranslatableContents t && t.getKey().endsWith(keyEnd);
    }
}
