package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.ClientState;
import com.finndog.justenoughstructures.client.render.StructureViewport;
import com.finndog.justenoughstructures.client.screen.JesScreen;
import com.finndog.justenoughstructures.gametest.scripted.Director;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.lwjgl.glfw.GLFW;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
//? if >=1.21.11 {
/*import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.client.gui.components.toasts.ToastManager;
*///?} else {
import net.minecraft.world.level.GameRules;
import net.minecraft.client.gui.components.toasts.ToastComponent;
//?}

/**
 * Dev-only screenshot run, the same on every loader: makes a superflat world, opens the browser on
 * each structure in turn and saves a screenshot of each, and of a chest and the Loot tab, a mob or a
 * spawner for a few. Writes a summary and quits. Each loader calls {@link #tick} at the end of every
 * client tick; enabled with {@code -Djes.autoshot=<folder>}.
 */
public final class Gallery {
    private static final List<String> DEFAULT_STRUCTURES = List.of(
            "minecraft:village_plains", "minecraft:desert_pyramid", "minecraft:jungle_pyramid", "minecraft:shipwreck",
            "minecraft:igloo", "minecraft:pillager_outpost", "minecraft:swamp_hut", "minecraft:ocean_ruin_warm",
            "minecraft:ruined_portal", "minecraft:bastion_remnant", "minecraft:fortress", "minecraft:end_city",
            "minecraft:trail_ruins", "minecraft:ancient_city", "minecraft:mansion", "minecraft:stronghold");
    private static final Set<String> OPEN_CHEST = Set.of("minecraft:desert_pyramid", "minecraft:shipwreck", "minecraft:pillager_outpost");
    // Mobs and spawners draw their own little models, which are easy to break and hard to see from afar.
    private static final Set<String> OPEN_MOB = Set.of("minecraft:village_plains", "minecraft:swamp_hut", "minecraft:end_city",
            "minecraft:mansion");
    private static final Set<String> OPEN_SPAWNER = Set.of("minecraft:fortress", "minecraft:stronghold");
    private static final int TIMEOUT_TICKS = 20 * 90;
    /**
     * How long the browser's list stands without a structure before it's recorded as never listed.
     * The list comes in one piece and is only replaced when Pack tools hide, show or change a
     * structure, so one it lacks doesn't turn up later. The few seconds are for a list replaced all
     * the same. {@link #TIMEOUT_TICKS} stays the limit for a list that never comes.
     */
    private static final int UNLISTED_TICKS = 20 * 5;

    /** A big pack's /reload can take minutes. */
    private static final int RELOAD_TICKS = 20 * 300;

    private enum Step { START, WAIT_WORLD, WAIT_RELOAD, WAIT_CATALOG, WAIT_IDLE, SETTLE, REEL, SHOTS, WAIT_ROLLS, DONE }

    /**
     * One more screenshot of a structure: what to open first, what else it waits for, and what to close
     * after. {@code oldSettle} is the fixed wait it had before, kept as a least wait with {@link #keepOldSettles}.
     */
    private record Shot(String suffix, Runnable open, BooleanSupplier ready, int oldSettle, Runnable close) {
    }

    private Step step = Step.START;
    private int stepTicks;
    /** For a shot's wait: the browser's last frame seen, the camera then, and how many frames in a row it has held still. */
    private long frameSeen;
    private StructureViewport.Camera cameraSeen;
    private int stillFrames;
    /** How many of the wait's ticks found a new frame, for the debug log. */
    private int framedTicks;
    /** The browser's fields a shot's wait reads, looked up when first wanted. */
    private Field lastFrameField;
    private Field popupField;
    private Field rollField;
    /** The browser's list as last seen, and how long it has stood without the structure asked for. */
    private Object listSeen;
    private int unlistedTicks;
    /** The browser's own list, which {@link JesScreen#select} looks through: null until it has arrived. Looked up when first wanted. */
    private Field screenList;
    /** How long another screen has kept the browser from opening once in the world, for {@link #closeJoinScreen}. */
    private int blockedTicks;
    private int index;
    private JesScreen screen;
    private final Deque<Shot> shots = new ArrayDeque<>();
    private Shot shot;
    private List<ResourceLocation> structures;
    private final Path out;
    private final boolean hide;
    private final JsonArray summary = new JsonArray();
    /** "*" asks for every structure the browser lists, which is only known once the server sends them. */
    private final boolean everything;
    private CompletableFuture<List<StructureCatalog.Entry>> catalog;
    /** How many structures, spread through the list, also get a chest and Loot tab shot. */
    private final int closeups;
    /** How many structures, spread through the list, also get a turning reel. */
    private final int reelCount;
    private final int reelTicks;
    /** Degrees the reel turns each tick. */
    private final float reelTurn;
    /** With "*", how many structures from each mod to shoot, or every one when 0. */
    private final int perMod;
    private Set<Integer> closeupAt = Set.of();
    private Set<Integer> reelAt = Set.of();
    private int reelFrames;
    private StructureViewport.Camera reelFrom;
    private final Set<ResourceLocation> retried = new HashSet<>();
    /**
     * Whether to /reload once the world is open, before any shots. A new world only has the data
     * packs that switch themselves on; /reload turns on every other pack a mod or the pack offers,
     * as it would for a player who ran it.
     */
    private final boolean reload;
    /** Whether the run joins the server the game was started with, by --quickPlayMultiplayer, instead of making a world. */
    private final boolean joins;
    /**
     * The notices that showed this tick before they were cleared (-1 if they can't be counted), how
     * many have been cleared in all, and in a join how long none has shown with no screen in front.
     */
    private int notices;
    private int clearedNotices;
    private int quietTicks;
    /** The toast manager's lists of notices showing and waiting, found by type when first wanted; empty if they can't be read. */
    private List<Field> noticeLists;
    private boolean noticesUncounted;
    private boolean saidParked;
    /**
     * How long to stand in the world before the browser is first opened, in ticks. A big pack goes on
     * loading for minutes after the world is joined, and a run that measures what the browser costs
     * wants that over first.
     */
    private final int settleTicks;
    /**
     * Whether every shot also waits at least as long as it did before shots waited for the picture: 10
     * ticks for a structure, 30 for a chest, the Loot tab or a spawner, 40 for a mob. From
     * {@code jes.autoshot.keepOldSettles}. The crash hunt sets it, as drawing each structure for that long
     * is part of what it tests.
     */
    private final boolean keepOldSettles;
    private int inWorldTicks;
    private ResourceManager resourcesBefore;
    /**
     * Whether to stay in the world after the last structure until the loot index's roll step has
     * finished, for at most {@link #untilRolledMinutes}, so a run sees the whole of it.
     */
    private final boolean untilRolled;
    private final int untilRolledMinutes;
    private long rollsWaitStarted;
    /** The server thread's answer to whether the roll step has finished, and whether a question is still out. */
    private volatile boolean rolled;
    private volatile boolean asking;

    private Gallery(Path out) {
        String list = System.getProperty("jes.autoshot.structures", "");
        everything = list.trim().equals("*");
        structures = everything ? new ArrayList<>() : new ArrayList<>((list.isBlank() ? DEFAULT_STRUCTURES : Arrays.asList(list.split(","))).stream()
                .map(String::trim).filter(s -> !s.isEmpty()).map(Ids::parse).toList());
        hide = Boolean.parseBoolean(System.getProperty("jes.autoshot.hidden", "true"));
        closeups = Integer.getInteger("jes.autoshot.closeups", 0);
        reelCount = Integer.getInteger("jes.autoshot.reel.count", 0);
        reelTicks = Integer.getInteger("jes.autoshot.reel", 60);
        reelTurn = Float.parseFloat(System.getProperty("jes.autoshot.reel.turn", "1.5"));
        perMod = Integer.getInteger("jes.autoshot.per.mod", 0);
        reload = Boolean.getBoolean("jes.autoshot.reload");
        joins = Boolean.getBoolean("jes.autoshot.join");
        settleTicks = Integer.getInteger("jes.autoshot.wait", 0) * 20;
        keepOldSettles = Boolean.getBoolean("jes.autoshot.keepOldSettles");
        untilRolled = Boolean.getBoolean("jes.autoshot.untilRolled");
        untilRolledMinutes = Integer.getInteger("jes.autoshot.untilRolledMinutes", 20);
        this.out = out;
        spread();
    }

    private static boolean lowOnMemory(CaptureResult result) {
        return result.reason() != null && result.reason().getContents() instanceof TranslatableContents t && t.getKey().endsWith("error.low_memory");
    }

    /** Picks which structures get close-ups and a reel, spread evenly through the list. */
    private void spread() {
        closeupAt = spread(structures.size(), closeups);
        reelAt = spread(structures.size(), reelCount);
    }

    private static Set<Integer> spread(int size, int wanted) {
        Set<Integer> at = new HashSet<>();
        for (int k = 0; k < Math.min(size, wanted); k++) {
            at.add((int) ((k + 0.5) * size / Math.min(size, wanted)));
        }
        return at;
    }

    /** With "*", whether the server's said which structures there are yet. */
    private boolean listed() {
        if (!everything || !structures.isEmpty()) {
            return true;
        }
        if (catalog == null) {
            catalog = ClientRequests.catalog();
        }
        if (!catalog.isDone()) {
            return false;
        }
        List<ResourceLocation> all = catalog.isCompletedExceptionally() ? List.of()
                : catalog.join().stream().map(StructureCatalog.Entry::id).toList();
        structures = new ArrayList<>(perMod > 0 ? perMod(all, perMod) : all);
        JustEnoughStructures.LOGGER.info("Gallery: {} structures, of {} listed", structures.size(), all.size());
        spread();
        return true;
    }

    /** Up to {@code each} structures from every mod, spread through that mod's part of the list. */
    private static List<ResourceLocation> perMod(List<ResourceLocation> all, int each) {
        Map<String, List<ResourceLocation>> byMod = new LinkedHashMap<>();
        for (ResourceLocation id : all) {
            byMod.computeIfAbsent(id.getNamespace(), k -> new ArrayList<>()).add(id);
        }
        List<ResourceLocation> out = new ArrayList<>();
        for (List<ResourceLocation> ids : byMod.values()) {
            for (int i : new TreeSet<>(spread(ids.size(), each))) {
                out.add(ids.get(i));
            }
        }
        return out;
    }

    /**
     * Clears the game's notices (toasts) as they show, as they'd cover the shots: vanilla's
     * advancements, recipes and the notice on joining a server whose chat can't be verified, and any a
     * mod shows the same way. Called every tick once in the world, so one is gone before it's drawn.
     * Returns how many there were, or -1 if they can't be counted (then it clears every tick).
     */
    private int clearNotices(Minecraft mc) {
        //? if >=26.2 {
        /*ToastManager toasts = mc.gui.toastManager();
        *///?} else if >=1.21.11 {
        /*ToastManager toasts = mc.getToastManager();
        *///?} else {
        ToastComponent toasts = mc.getToasts();
        //?}
        int count = countNotices(toasts);
        if (count != 0) {
            toasts.clear();
            if (count > 0) {
                clearedNotices += count;
                JesLog.debug("Gallery: cleared {} notices, {} in all", count, clearedNotices);
            }
        }
        return count;
    }

    /**
     * The notices showing and waiting: the toast manager's List and Deque, found by type, as their
     * names differ between versions and are obfuscated in some. -1 if they can't be read.
     */
    private int countNotices(Object toasts) {
        try {
            if (noticeLists == null) {
                List<Field> found = new ArrayList<>();
                for (Class<?> c = toasts.getClass(); c != Object.class; c = c.getSuperclass()) {
                    for (Field f : c.getDeclaredFields()) {
                        if (f.getType() == List.class || f.getType() == Deque.class) {
                            f.setAccessible(true);
                            found.add(f);
                        }
                    }
                }
                noticeLists = found;
            }
            if (!noticeLists.isEmpty()) {
                int count = 0;
                for (Field f : noticeLists) {
                    count += ((Collection<?>) f.get(toasts)).size();
                }
                return count;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            JesLog.debug("Gallery: the notices couldn't be read", e);
        }
        if (!noticesUncounted) {
            noticesUncounted = true;
            JustEnoughStructures.LOGGER.info("Gallery: can't count the notices in this game, so they're cleared every tick and a join waits 15 s for them");
        }
        noticeLists = List.of();
        return -1;
    }

    /**
     * Keeps the game's mouse in the bottom left corner, left of the structure list and below every
     * panel, where nothing answers it: no block in the preview is outlined, no row or button lit and
     * no tooltip shown. Otherwise it's wherever the real cursor last was over the game's window, often
     * the middle, and what's under it shows in the shots. Done every tick, as only the real cursor
     * moves it otherwise.
     */
    private void parkMouse(Minecraft mc) {
        int x = 1;
        int y = mc.getWindow().getGuiScaledHeight() - 2;
        Director.placeMouse(mc, x, y);
        if (!saidParked) {
            saidParked = true;
            JustEnoughStructures.LOGGER.info("Gallery: the game's mouse is kept at {},{}, where nothing answers it", x, y);
        }
    }

    /**
     * Closes a screen a pack opens on joining, like a welcome page or a quest book, once it has kept a
     * run waiting ten seconds in the world, as nothing is going to click it. Takes and returns how
     * long it has been open.
     */
    public static int closeJoinScreen(Minecraft mc, int blockedTicks) {
        if (mc.player == null || mc.level == null || mc.screen == null) {
            return 0;
        }
        if (blockedTicks + 1 > 200) {
            JustEnoughStructures.LOGGER.info("Autoshot closed {} to carry on", mc.screen.getClass().getName());
            mc.setScreen(null);
            return 0;
        }
        return blockedTicks + 1;
    }

    /** The gallery the run's settings ask for, or null when this isn't a screenshot run. */
    public static Gallery fromProperties() {
        String folder = System.getProperty("jes.autoshot");
        return folder == null || folder.isBlank() ? null : new Gallery(Path.of(folder));
    }

    public void tick(Minecraft mc) {
        stepTicks++;
        if (mc.level != null) {
            notices = clearNotices(mc);
        }
        if (screen != null) {
            parkMouse(mc);
        }
        switch (step) {
            case START -> {
                if (hide && stepTicks == 1) {
                    hideWindow(mc);
                }
                blockedTicks = menuWait(mc, blockedTicks);
                if (joins) {
                    go(Step.WAIT_WORLD);
                } else if (canStart(mc, blockedTicks)) {
                    blockedTicks = 0;
                    startWorld(mc, hide, false);
                    go(Step.WAIT_WORLD);
                }
            }
            case WAIT_WORLD -> {
                blockedTicks = closeJoinScreen(mc, blockedTicks);
                inWorldTicks = mc.player != null && mc.level != null ? inWorldTicks + 1 : 0;
                // On a server, the notices that pop up on joining would cover the shots: half a second with
                // none and no screen in front, or 15 s after joining at most.
                quietTicks = inWorldTicks > 0 && mc.screen == null && notices == 0 ? quietTicks + 1 : 0;
                boolean quiet = quietTicks >= 10;
                if (mc.player != null && mc.level != null && mc.screen == null && stepTicks > 40 && inWorldTicks > settleTicks
                        && (!joins || quiet || inWorldTicks > 300)) {
                    if (settleTicks > 0) {
                        JustEnoughStructures.LOGGER.info("Autoshot stood in the world for {} s before opening the browser", inWorldTicks / 20);
                    }
                    if (joins) {
                        JustEnoughStructures.LOGGER.info("Gallery: opening the browser {} ticks after joining, {}", inWorldTicks,
                                quiet ? "with no notice showing" : "the longest a join waits");
                    }
                    //? if >=1.21.11 {
                    /*stopTheSun(mc);
                    *///?}
                    MinecraftServer server = mc.getSingleplayerServer();
                    if (reload && server != null) {
                        resourcesBefore = server.getResourceManager();
                        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload"));
                        go(Step.WAIT_RELOAD);
                    } else {
                        openBrowser(mc);
                    }
                }
            }
            case WAIT_RELOAD -> {
                // A finished reload swaps in a new resource manager.
                MinecraftServer server = mc.getSingleplayerServer();
                if (server == null || server.getResourceManager() != resourcesBefore || stepTicks > RELOAD_TICKS) {
                    openBrowser(mc);
                }
            }
            case WAIT_CATALOG -> {
                keepScreen(mc);
                if (!listed()) {
                    return;
                }
                if (index >= structures.size()) {
                    afterLast(mc);
                } else if (screen.select(structures.get(index))) {
                    go(Step.WAIT_IDLE);
                } else if (missingFromList() || stepTicks > TIMEOUT_TICKS) {
                    record(structures.get(index), null, "never listed");
                    next();
                }
            }
            case WAIT_IDLE -> {
                keepScreen(mc);
                if (screen.idle()) {
                    go(Step.SETTLE);
                } else if (stepTicks > TIMEOUT_TICKS) {
                    record(structures.get(index), null, "timed out");
                    next();
                }
            }
            case SETTLE -> {
                keepScreen(mc);
                if (settled(() -> true, keepOldSettles ? 10 : 0)) {
                    ResourceLocation id = structures.get(index);
                    shoot(mc, name(id));
                    CaptureResult result = screen.result();
                    record(id, result, null);
                    if (result != null && lowOnMemory(result) && retried.add(id)) {
                        // The server turned it away while short on memory, so it's tried again at the end, once.
                        structures.add(id);
                    }
                    if (result != null && result.succeeded()) {
                        planShots(id, result.snapshot());
                        if (reelAt.contains(index)) {
                            startReel(mc);
                            return;
                        }
                    }
                    nextShot();
                } else if (stepTicks > TIMEOUT_TICKS) {
                    record(structures.get(index), null, "timed out");
                    next();
                }
            }
            case REEL -> {
                keepScreen(mc);
                reelFrame(mc);
                if (stepTicks >= reelTicks) {
                    nextShot();
                }
            }
            case SHOTS -> {
                keepScreen(mc);
                if (settled(shot.ready(), keepOldSettles ? shot.oldSettle() : 0)) {
                    shoot(mc, name(structures.get(index)) + "_" + shot.suffix());
                    shot.close().run();
                    nextShot();
                } else if (stepTicks > TIMEOUT_TICKS) {
                    // Its other close-ups are left out too: whatever held this one up would hold them.
                    record(structures.get(index), null, "timed out");
                    shot.close().run();
                    shots.clear();
                    next();
                }
            }
            case WAIT_ROLLS -> {
                keepScreen(mc);
                waitForRolls(mc);
            }
            case DONE -> {
            }
        }
    }

    /** After the last structure: quits, or with {@link #untilRolled} first waits for the roll step. */
    private void afterLast(Minecraft mc) {
        if (!untilRolled) {
            finish(mc);
            return;
        }
        JustEnoughStructures.LOGGER.info("Gallery: the last structure is done, waiting up to {} minutes for the roll step", untilRolledMinutes);
        rollsWaitStarted = System.nanoTime();
        go(Step.WAIT_ROLLS);
    }

    /**
     * Quits once the loot index's roll step has finished, or after {@link #untilRolledMinutes}. The
     * index's state belongs to the server thread, so it's asked there, once a second. The index is only
     * finished once its tables have been rolled, the same moment the roll step logs "Rolled".
     */
    private void waitForRolls(Minecraft mc) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            JustEnoughStructures.LOGGER.info("Gallery: there's no server in this game to watch the roll step on, quitting");
            finish(mc);
        } else if (rolled) {
            JustEnoughStructures.LOGGER.info("Gallery: the roll step finished, quitting");
            finish(mc);
        } else if (System.nanoTime() - rollsWaitStarted >= TimeUnit.MINUTES.toNanos(untilRolledMinutes)) {
            JustEnoughStructures.LOGGER.info("Gallery: the roll step hadn't finished after {} minutes, quitting", untilRolledMinutes);
            finish(mc);
        } else if (!asking && stepTicks % 20 == 1) {
            asking = true;
            server.execute(() -> {
                rolled = LootIndexStore.ready();
                asking = false;
            });
        }
    }

    /**
     * A few seconds of the structure turning, a frame a tick, into screenshots/reel, numbered on from
     * the last structure's so they make one video. The camera's turned here rather than left to the
     * preview's own spin, which stops whenever the window says the cursor is over it.
     */
    private void startReel(Minecraft mc) {
        new File(mc.gameDirectory, "screenshots/reel").mkdirs();
        ClientState.spin = false;
        reelFrom = viewport().camera();
        go(Step.REEL);
    }

    private void reelFrame(Minecraft mc) {
        StructureViewport.Camera c = reelFrom;
        viewport().setCamera(new StructureViewport.Camera(c.yaw() + stepTicks * reelTurn, c.pitch(), c.distance(), c.focusX(), c.focusY(), c.focusZ(), c.moved()));
        shoot(mc, String.format("reel/f_%05d", reelFrames++));
    }

    private StructureViewport viewport() {
        try {
            Field field = JesScreen.class.getDeclaredField("viewport");
            field.setAccessible(true);
            return (StructureViewport) field.get(screen);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("No preview to turn", e);
        }
    }

    /** The closer looks at a structure, after its first screenshot. */
    private void planShots(ResourceLocation id, StructureSnapshot snapshot) {
        if (OPEN_CHEST.contains(id.toString()) || closeupAt.contains(index)) {
            snapshot.containers().stream().filter(c -> c.lootTable() != null).findFirst().ifPresent(chest -> {
                shots.add(new Shot("chest", () -> screen.openContainer(chest), this::rollIn, 30, () -> screen.closeContainer()));
                shots.add(new Shot("loot", () -> screen.showLootTab(), () -> oddsIn(snapshot), 30, () -> screen.showInfoTab()));
            });
        }
        if (OPEN_MOB.contains(id.toString())) {
            List<Entity> mobs = screen.placedMobs();
            if (!mobs.isEmpty()) {
                shots.add(new Shot("mob", () -> screen.openMobPopup(mobs.get(0)), () -> true, 40, () -> screen.closeContainer()));
            }
        }
        if (OPEN_SPAWNER.contains(id.toString())) {
            List<StructureSnapshot.Spawner> spawners = snapshot.spawners();
            if (!spawners.isEmpty()) {
                shots.add(new Shot("spawner", () -> screen.openSpawnerPopup(spawners.get(0)), () -> true, 30, () -> screen.closeContainer()));
            }
        }
    }

    /**
     * Whether a shot can be taken: the preview is idle, the camera held still from one frame the
     * browser drew to the next with {@code ready} true, and it has drawn two more since, as a panel
     * lays itself out again a frame or two after what it shows changes (the Loot tab makes room for
     * its scroll bar once the odds are in). Counted in frames, not ticks, as some games draw one only
     * every few ticks (26.1.2 Forge, every 2 to 10).
     * The camera only moves as a frame is drawn, gliding to a close-up for half a second. Not before
     * {@code leastTicks} ticks into the wait either.
     */
    private boolean settled(BooleanSupplier ready, int leastTicks) {
        long drawn = lastFrame();
        if (drawn != frameSeen) {
            StructureViewport.Camera now = viewport().camera();
            boolean still = now.equals(cameraSeen) && screen.idle() && ready.getAsBoolean();
            frameSeen = drawn;
            cameraSeen = now;
            stillFrames = still ? stillFrames + 1 : 0;
            framedTicks++;
        }
        if (stillFrames < 3 || stepTicks < leastTicks) {
            return false;
        }
        JesLog.debug("Gallery: {} {} after {} ticks, {} of them with a new frame", structures.get(index),
                step == Step.SHOTS ? shot.suffix() : "shot", stepTicks, framedTicks);
        return true;
    }

    /** When the browser last drew a frame, as it stamps each one. */
    private long lastFrame() {
        try {
            if (lastFrameField == null) {
                lastFrameField = JesScreen.class.getDeclaredField("lastFrame");
                lastFrameField.setAccessible(true);
            }
            return lastFrameField.getLong(screen);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Can't tell when the browser drew", e);
        }
    }

    /** Whether the chest popup's roll has come back from the server; until then it says "Rolling...". */
    private boolean rollIn() {
        try {
            if (popupField == null) {
                popupField = JesScreen.class.getDeclaredField("popup");
                popupField.setAccessible(true);
            }
            Object popup = popupField.get(screen);
            if (popup == null) {
                return false;
            }
            if (rollField == null) {
                rollField = popup.getClass().getDeclaredField("items");
                rollField.setAccessible(true);
            }
            return rollField.get(popup) != null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Can't read the chest popup", e);
        }
    }

    /**
     * Whether every loot table in the structure has its odds, which the Loot tab says "Rolling..." until.
     * It goes through them as the tab does, in the same order, and stops at the same one, so it only
     * asks for odds the tab has asked for. And whether the finished loot index has reached the client,
     * or the server has said none is coming: the tab draws "In other layouts" from it.
     */
    private static boolean oddsIn(StructureSnapshot snapshot) {
        if (!ClientIndex.indexFailed() && (!ClientIndex.indexReady() || ClientIndex.indexFilling())) {
            return false;
        }
        for (String table : snapshot.containers().stream().map(StructureSnapshot.Container::lootTable).filter(t -> t != null).distinct().toList()) {
            ResourceLocation id = ResourceLocation.tryParse(table);
            if (id != null && !ClientRequests.odds(id).isDone()) {
                return false;
            }
        }
        return true;
    }

    private void nextShot() {
        shot = shots.poll();
        if (shot == null) {
            next();
        } else {
            shot.open().run();
            go(Step.SHOTS);
        }
    }

    private void next() {
        index++;
        go(Step.WAIT_CATALOG);
    }

    private void openBrowser(Minecraft mc) {
        screen = new JesScreen();
        // The preview holds still, so a shot's angle doesn't depend on how long it was up. Set after
        // the browser has read its saved settings, which would turn it back on.
        ClientState.spin = false;
        mc.setScreen(screen);
        go(Step.WAIT_CATALOG);
    }

    private void go(Step next) {
        step = next;
        stepTicks = 0;
        unlistedTicks = 0;
        if (next == Step.SETTLE || next == Step.SHOTS) {
            // The camera only moves as a frame is drawn, so this is the camera of the last one.
            frameSeen = lastFrame();
            cameraSeen = viewport().camera();
            stillFrames = 0;
            framedTicks = 0;
        }
    }

    /**
     * Whether the browser's list has stood {@link #UNLISTED_TICKS} without the structure asked for,
     * counted from when it arrived or was last replaced. False while it hasn't arrived.
     */
    private boolean missingFromList() {
        Object list;
        try {
            if (screenList == null) {
                screenList = JesScreen.class.getDeclaredField("catalog");
                screenList.setAccessible(true);
            }
            list = screenList.get(screen);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Can't read the browser's list", e);
        }
        if (list == null || list != listSeen) {
            listSeen = list;
            unlistedTicks = 0;
            return false;
        }
        return ++unlistedTicks > UNLISTED_TICKS;
    }

    private void keepScreen(Minecraft mc) {
        if (mc.screen != screen) {
            mc.setScreen(screen);
        }
    }

    private static String name(ResourceLocation id) {
        return id.getNamespace() + "_" + id.getPath().replace('/', '_');
    }

    private static void shoot(Minecraft mc, String file) {
        grab(mc, file + ".png");
    }

    /** Saves what's on screen to {@code file} in the screenshots folder. */
    public static void grab(Minecraft mc, String file) {
        //? if >=1.21.11 {
        /*Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(), 1, message -> {
        });
        *///?} else {
        Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(), message -> {
        });
        //?}
    }

    private void record(ResourceLocation id, CaptureResult result, String problem) {
        JsonObject row = new JsonObject();
        row.addProperty("structure", id.toString());
        if (result == null) {
            row.addProperty("ok", false);
            row.addProperty("error", problem);
        } else {
            row.addProperty("ok", result.succeeded());
            row.addProperty("millis", result.millis());
            if (result.succeeded()) {
                StructureSnapshot s = result.snapshot();
                row.addProperty("blocks", s.blockCount());
                row.addProperty("size", s.size().getX() + "x" + s.size().getY() + "x" + s.size().getZ());
                row.addProperty("containers", s.containers().size());
                row.addProperty("entities", s.entities().size());
                row.addProperty("terrain", s.terrain().name());
            } else {
                row.addProperty("error", result.error());
                // What each terrain said, which explains a structure that wouldn't generate anywhere.
                JsonArray attempts = new JsonArray();
                result.attempts().forEach(a -> attempts.add(a.getString()));
                row.add("attempts", attempts);
            }
        }
        summary.add(row);
        // Written as it goes, so a long run that dies part way still says how far it got.
        writeSummary(out, summary);
    }

    /** What a run found, as summary.json in {@code out}. */
    public static void writeSummary(Path out, JsonArray summary) {
        try {
            Files.createDirectories(out);
            Files.writeString(out.resolve("summary.json"), new GsonBuilder().setPrettyPrinting().create().toJson(summary), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Couldn't write the autoshot summary", e);
        }
    }

    private void finish(Minecraft mc) {
        go(Step.DONE);
        writeSummary(out, summary);
        mc.stop();
    }

    /** Whether the game has finished starting up, with nothing left loading over the title screen. */
    public static boolean ready(Minecraft mc) {
        // Wait for the loading overlay too: creating the world mid-reload renders chunks before shaders exist.
        return mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen);
    }

    /**
     * Whether a run can start its world: from the title screen, or after ten seconds of a pack's own
     * screen in front of it, like a welcome page, which nothing is going to click. Takes and returns
     * how long that screen has been there.
     */
    public static int menuWait(Minecraft mc, int ticks) {
        if (ready(mc) || mc.getOverlay() != null || mc.level != null || mc.screen == null) {
            return 0;
        }
        if (ticks == 200) {
            JustEnoughStructures.LOGGER.info("Autoshot starting the world from behind {}", mc.screen.getClass().getName());
        }
        return ticks + 1;
    }

    public static boolean canStart(Minecraft mc, int menuTicks) {
        return ready(mc) || menuTicks > 200;
    }

    //? if >=26.1 {
    /*// Stops the sun moving, so the world behind the screen stays still between shots. From 26.1 a new
    // world's rules can only be changed once it's open.
    private static void stopTheSun(Minecraft mc) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server != null) {
            server.execute(() -> server.getGameRules().set(GameRules.ADVANCE_TIME, false, server));
        }
    }
    *///?} else if >=1.21.11 {
    /*// Stops the sun moving, so the world behind the screen stays still between shots.
    private static void stopTheSun(Minecraft mc) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server != null) {
            server.execute(() -> server.overworld().getGameRules().set(GameRules.ADVANCE_TIME, false, server));
        }
    }
    *///?}

    /**
     * Hides the game's window. Done on the first tick, as well as when the world is created, so a run
     * in a launcher barely shows while the game loads and stays out of the way.
     */
    public static void hideWindow(Minecraft mc) {
        //? if >=1.21.11 {
        /*GLFW.glfwHideWindow(mc.getWindow().handle());
        *///?} else {
        GLFW.glfwHideWindow(mc.getWindow().getWindow());
        //?}
    }

    /** Sets the window up and makes a superflat world; with {@code structures} it gets villages, for trying locate and teleport. */
    public static void startWorld(Minecraft mc, boolean hide, boolean structures) {
        if (hide) {
            hideWindow(mc);
        }
        //? if >=26.1 {
        /*mc.options.guiScale().set(Integer.getInteger("jes.autoshot.gui", 2));
        mc.resizeGui();
        // The sun is stopped once the world is open, as its rules can't be set before.
        LevelSettings settings = new LevelSettings("JES autoshot", GameType.CREATIVE,
                new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel("jes-autoshot", settings, new WorldOptions(0L, structures, false),
                registries -> registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        *///?} else if >=1.21.11 {
        /*mc.options.guiScale().set(Integer.getInteger("jes.autoshot.gui", 2));
        mc.resizeDisplay();
        // The sun is stopped once the world is open, as on 26.1.
        LevelSettings settings = new LevelSettings("JES autoshot", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                new GameRules(WorldDataConfiguration.DEFAULT.enabledFeatures()), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel("jes-autoshot", settings, new WorldOptions(0L, structures, false),
                registries -> registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        *///?} else {
        mc.options.guiScale().set(Integer.getInteger("jes.autoshot.gui", 2));
        mc.resizeDisplay();
        // Stop the sun moving, so the world behind the screen stays still between shots.
        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
        LevelSettings settings = new LevelSettings("JES autoshot", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                rules, WorldDataConfiguration.DEFAULT);
        //?}
        //? if >=1.21.11 {
        /*// World already created above.
        *///?} else if >=1.21 {
        /*mc.createWorldOpenFlows().createFreshLevel("jes-autoshot", settings, new WorldOptions(0L, structures, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        *///?} else {
        mc.createWorldOpenFlows().createFreshLevel("jes-autoshot", settings, new WorldOptions(0L, structures, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
        //?}
    }
}
