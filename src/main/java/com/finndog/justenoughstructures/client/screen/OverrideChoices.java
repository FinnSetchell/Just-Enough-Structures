package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.overrides.LootOverrides;
import java.util.List;
import net.minecraft.network.chat.Component;

/** What can be done with an edited loot table whose mod has changed the table since: Pack tools and the editor offer the same. */
enum OverrideChoices {
    SEE_CHANGES("see_changes"),
    MERGE("merge"),
    KEEP("keep"),
    /** Drops the edit and uses the mod's table, as Remove does. */
    USE_MODS("use_mods");

    private static final List<OverrideChoices> ALL = List.of(values());

    private final String key;

    OverrideChoices(String key) {
        this.key = key;
    }

    /** The choices for an edit in this state, in reading order: none unless its mod changed the table. */
    static List<OverrideChoices> of(LootOverrides.Status status) {
        return status == LootOverrides.Status.ORIGINAL_CHANGED ? ALL : List.of();
    }

    Component label() {
        return Component.translatable("screen.justenoughstructures.editor." + key);
    }

    /** What it does, for its tooltip, or null when the label says enough. */
    Component hint() {
        return this == SEE_CHANGES ? null : Component.translatable("screen.justenoughstructures.editor." + key + "_hint");
    }
}
