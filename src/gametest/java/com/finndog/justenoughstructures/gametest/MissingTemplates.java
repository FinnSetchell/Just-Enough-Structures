package com.finndog.justenoughstructures.gametest;

import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;

/**
 * A stand-in for templates whose files are missing, as Ad Astra 1.15.21's venus_bullet is, for one
 * capture on this thread only, through {@code MissingTemplatesMixin}: the template manager answers for
 * them as the game does for a missing file, with no template, or an empty one where one must be made,
 * without keeping either.
 */
public final class MissingTemplates {
    private static final ThreadLocal<String> PREFIX = new ThreadLocal<>();

    private MissingTemplates() {
    }

    /** Runs {@code action} with every template whose id starts with {@code prefix} missing, on this thread. */
    public static <T> T with(String prefix, Supplier<T> action) {
        PREFIX.set(prefix);
        try {
            return action.get();
        } finally {
            PREFIX.remove();
        }
    }

    public static boolean missing(ResourceLocation id) {
        String prefix = PREFIX.get();
        return prefix != null && id.toString().startsWith(prefix);
    }
}
