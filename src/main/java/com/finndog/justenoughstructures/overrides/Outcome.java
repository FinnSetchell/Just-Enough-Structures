package com.finndog.justenoughstructures.overrides;

import net.minecraft.network.chat.Component;

/** What saving or taking back changes did: whether the file changed, and what to tell the player. */
public record Outcome(boolean done, Component message) {
}
