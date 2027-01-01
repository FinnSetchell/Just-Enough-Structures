package com.finndog.justenoughstructures.capture;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;

/**
 * What the capture running on a thread carries while structure code runs: whether it runs in the
 * background, the check for whether it's still wanted, where the edit dimension's layout goes, the
 * templates that wouldn't load, and the time limit for the current call into structure code. Set
 * while a capture holds the lock, or while a test sandbox runs, and gone after.
 */
final class CaptureContext {
    private static final ThreadLocal<CaptureContext> CURRENT = new ThreadLocal<>();
    /** How many sandbox calls from structure code go by between clock checks. */
    private static final int LOOKS_BETWEEN = 1024;

    /** Whether the capture runs in the background, with nobody waiting to see it yet. */
    final boolean background;
    /** Returns true once the capture is no longer wanted. Null in a test sandbox. */
    final BooleanSupplier unwanted;
    /** Set while capturing for the edit dimension: where the layout of the attempt that worked goes. */
    final EditLayout[] forEdit;
    /** Templates that couldn't be loaded during the capture. Null in a test sandbox. */
    final Set<ResourceLocation> notLoaded;
    /** Templates with no file that the pieces of a start that placed nothing were made from. */
    final Set<ResourceLocation> missing = new LinkedHashSet<>();
    /** Whether a start was found anywhere, and how often structure code looking for one read the terrain or a biome. */
    boolean started;
    private boolean finding;
    private int reads;
    /** The time limit per call into structure code, and when the current call started. */
    private final long step;
    private long since = System.nanoTime();
    private boolean resting;
    private int looks = LOOKS_BETWEEN;

    private CaptureContext(boolean background, BooleanSupplier unwanted, EditLayout[] forEdit, Set<ResourceLocation> notLoaded, long step) {
        this.background = background;
        this.unwanted = unwanted;
        this.forEdit = forEdit;
        this.notLoaded = notLoaded;
        this.step = step;
    }

    /** Starts a capture on this thread. */
    static CaptureContext beginCapture(boolean background, BooleanSupplier unwanted, EditLayout[] forEdit, long step) {
        CaptureContext context = new CaptureContext(background, unwanted, forEdit, new HashSet<>(), step);
        CURRENT.set(context);
        return context;
    }

    /** Starts a test sandbox on this thread, timed like structure code. */
    static void beginSandbox(long step) {
        CURRENT.set(new CaptureContext(false, null, null, null, step));
    }

    static void end() {
        CURRENT.remove();
    }

    /** The capture or test sandbox on this thread, or null. */
    static CaptureContext current() {
        return CURRENT.get();
    }

    /** Marks structure code as looking for a start, or done looking. */
    void finding(boolean on) {
        finding = on;
    }

    /** Counts structure code reading the terrain or a biome, if it's looking for a start. */
    void read() {
        if (finding) {
            reads++;
        }
    }

    /** Whether structure code never found a start, nor read anything while it looked: it refused before looking. */
    boolean refusedUnseen() {
        return !started && reads == 0;
    }

    /** Starts the time limit for the next call into structure code. */
    void startStep() {
        since = System.nanoTime();
        resting = false;
    }

    /** Marks structure code as returned. What reads the sandbox after this is JES code and isn't timed. */
    void rest() {
        resting = true;
    }

    /** Counts one sandbox call from structure code; true once the current call has used up its time. */
    boolean overTime() {
        if (--looks > 0) {
            return false;
        }
        looks = LOOKS_BETWEEN;
        return !resting && System.nanoTime() - since > step;
    }
}
