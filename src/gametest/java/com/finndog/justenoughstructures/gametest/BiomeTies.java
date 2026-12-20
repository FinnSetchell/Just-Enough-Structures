package com.finndog.justenoughstructures.gametest;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.world.level.biome.BiomeSource;

/**
 * A stand-in for Biolith (1.0.0-alpha.8, inside Promenade 4.1.1), through {@code BiomeTiesMixin} and
 * {@code TiedBiomeSourcesMixin}: a dimension's stem ties its generator's biome source to the dimension
 * type when it's made, and a multi-noise source asked for a biome before that fails as Biolith's does,
 * for one capture on this thread only.
 */
public final class BiomeTies {
    private static final Set<BiomeSource> TIED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final ThreadLocal<Boolean> STRICT = new ThreadLocal<>();

    private BiomeTies() {
    }

    /** Runs {@code action} with untied multi-noise sources failing, on this thread. */
    public static <T> T with(Supplier<T> action) {
        STRICT.set(true);
        try {
            return action.get();
        } finally {
            STRICT.remove();
        }
    }

    public static void tie(BiomeSource source) {
        TIED.add(source);
    }

    /** Fails as Biolith does when {@code source} was never tied to a dimension type. */
    public static void check(BiomeSource source) {
        if (STRICT.get() != null && !TIED.contains(source)) {
            throw new NullPointerException("Cannot invoke \"Holder.is(ResourceKey)\" because the return value of "
                    + "\"MultiNoiseBiomeSource.biolith$getDimensionType()\" is null");
        }
    }
}
