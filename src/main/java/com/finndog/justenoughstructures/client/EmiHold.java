package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.FileFormat;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.TrailingCommas;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.network.chat.Component;

/**
 * Hold EMI reloads, for those making a pack: while it's on, JES never makes EMI reload, as a new loot
 * index or the chest loot setting otherwise would, and EMI keeps the loot it has. A reload EMI does by
 * itself, on joining or after /reload, still takes the newest. Turned off, EMI reloads once if
 * something was held. JEI and REI take a new index without reloading, so it's EMI's alone.
 *
 * <p>Kept across restarts in emi_hold.json, not state.json, as older versions rewrite state.json
 * without what they don't know. Set from Pack tools or {@code /jes hold}, by those who can use Pack
 * tools; anyone can turn it off. Uses no client classes, so game tests can run it on a server.
 */
public final class EmiHold {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<Runnable> RELEASED = new CopyOnWriteArrayList<>();
    private static volatile Boolean on;
    // A reload was held since EMI last loaded, so EMI shows older loot or an older setting than there is.
    private static volatile boolean behind;
    // For tests: whether EMI is taken as installed, or null to look.
    private static volatile Boolean emiForTests;

    private EmiHold() {
    }

    /** Whether EMI is there for JES to hold: this build has JES's EMI plugin and EMI is installed. */
    public static boolean available() {
        if (emiForTests != null) {
            return emiForTests;
        }
        //? if emi {
        return JustEnoughStructures.modVersions().containsKey("emi");
        //?} else {
        /*return false;
        *///?}
    }

    /** Whether the hold is switched on, read from its file the first time. */
    public static boolean on() {
        if (on == null) {
            on = read(file());
        }
        return on;
    }

    /** Whether JES holds EMI's reloads now: switched on, with EMI installed. */
    public static boolean held() {
        return available() && on();
    }

    /** Whether EMI shows older loot than there is, as a reload was held. */
    public static boolean behind() {
        return held() && behind;
    }

    /** The EMI plugin held a reload. */
    public static void heldOne() {
        behind = true;
    }

    /** EMI is loading, with the newest loot and setting. */
    public static void loading() {
        behind = false;
    }

    /** Runs {@code listener} when the hold is switched off with a reload held, on the thread that switched it. */
    public static void onRelease(Runnable listener) {
        RELEASED.add(listener);
    }

    /** Switches the hold, saving it. Switched off, whatever was held is let through. */
    public static void set(boolean hold) {
        boolean was = on();
        on = hold;
        write(file(), hold);
        if (was && !hold && behind) {
            behind = false;
            RELEASED.forEach(Runnable::run);
        }
    }

    /**
     * {@code /jes hold}, with {@code wanted} true or false for on or off, or null to switch it. Turning it
     * on needs Pack tools, as the switch is there; turning it off doesn't, so nobody's left holding.
     */
    public static Reply command(Boolean wanted, boolean packTools) {
        if (!available()) {
            return new Reply(false, Component.translatable("commands.justenoughstructures.hold.no_emi"));
        }
        boolean hold = wanted != null ? wanted : !on();
        if (hold && !packTools) {
            return new Reply(false, Component.translatable("commands.justenoughstructures.hold.denied"));
        }
        if (hold == on()) {
            return new Reply(true, Component.translatable(hold ? "commands.justenoughstructures.hold.already_on" : "commands.justenoughstructures.hold.already_off"));
        }
        boolean wasBehind = behind;
        set(hold);
        return new Reply(true, Component.translatable(hold ? "commands.justenoughstructures.hold.on"
                : wasBehind ? "commands.justenoughstructures.hold.off_reloading" : "commands.justenoughstructures.hold.off"));
    }

    /** What {@code /jes hold} says, and whether it did what was asked. */
    public record Reply(boolean done, Component message) {
    }

    private static Path file() {
        return JustEnoughStructures.configDir().resolve("emi_hold.json");
    }

    /** Whether the file says the hold is on. Missing or unreadable, it's off. */
    static boolean read(Path file) {
        if (!Files.exists(file)) {
            return false;
        }
        try {
            JsonObject json = GSON.fromJson(TrailingCommas.strip(Files.readString(file)), JsonObject.class);
            return json != null && json.has("hold") && json.get("hold").isJsonPrimitive() && json.get("hold").getAsBoolean();
        } catch (IOException | JsonParseException | IllegalStateException | UnsupportedOperationException e) {
            JesLog.warnOnce("emi-hold-unreadable", "Couldn't read {}, so EMI reloads aren't held: {}", file, e.toString());
            return false;
        }
    }

    private static void write(Path file, boolean hold) {
        JsonObject json = new JsonObject();
        json.addProperty(FileFormat.KEY, FileFormat.CURRENT);
        json.addProperty("hold", hold);
        try {
            Files.createDirectories(file.getParent());
            SafeFiles.write(file, GSON.toJson(json));
        } catch (IOException e) {
            JesLog.warnOnce("emi-hold-unsaved", "Couldn't save {}, so the EMI hold lasts until the game closes: {}", file, e.toString());
        }
    }

    /** Takes EMI as installed or not, or with null looks again; and forgets the saved switch. Test hook. */
    public static void forTests(Boolean emi) {
        emiForTests = emi;
        on = null;
        behind = false;
    }

    /** Reads the switch from a given file. Test hook. */
    public static boolean readForTests(Path file) {
        return read(file);
    }
}
