package com.finndog.justenoughstructures.gametest.scripted;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.gametest.Gallery;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * A scripted screenshot run, the same on every loader: makes a superflat world, or joins the server
 * the game was started with, plays one of the {@link Scenarios} in it, writes a summary and quits.
 * The loader's test mod calls {@link #tick} every client tick, and {@link #afterScreen} and
 * {@link #afterHud} once those are drawn, as the scripts draw a cursor and count frames there. Each
 * tick first puts the window back if it has been minimised ({@link TestWindow}), and a run whose
 * window can't be put back stops there.
 */
public final class ScriptRun {
    private enum Step { START, WAIT_WORLD, SCRIPT, DONE }

    private static final Map<Class<?>, Method> GRAPHICS = new HashMap<>();

    private Step step = Step.START;
    private int stepTicks;
    /** How long another screen has kept the world or the script from starting. */
    private int blockedTicks;
    private final Path out;
    private final boolean hide;
    private final String mode;
    /** Joins the server the game was started with (-Pjoin) instead of making a world. */
    private final boolean joins = Boolean.getBoolean("jes.autoshot.join");
    private Director director;
    private final JsonArray summary = new JsonArray();

    private ScriptRun(Path out, boolean hide, String mode) {
        this.out = out;
        this.hide = hide;
        this.mode = mode;
    }

    /** The run the settings ask for, or null when this isn't a scripted one ({@code -Djes.autoshot.mode} other than gallery). */
    public static ScriptRun fromProperties() {
        String folder = System.getProperty("jes.autoshot");
        String mode = System.getProperty("jes.autoshot.mode", "gallery");
        if (folder == null || folder.isBlank() || mode.equals("gallery")) {
            return null;
        }
        // Before the world is made, as a vanilla loot index takes seconds.
        EarlyMarkScenario.holdIfPlayed(mode);
        return new ScriptRun(Path.of(folder), Boolean.parseBoolean(System.getProperty("jes.autoshot.hidden", "true")), mode);
    }

    public void tick(Minecraft mc) {
        stepTicks++;
        if (step != Step.DONE) {
            String lost = TestWindow.check(mc, hide);
            if (lost != null) {
                JustEnoughStructures.LOGGER.error("The test window can't be put back, as {}, so the run stops", lost);
                end(mc, "window minimised: " + lost);
                return;
            }
        }
        switch (step) {
            case START -> {
                if (hide && stepTicks == 1) {
                    Gallery.hideWindow(mc);
                }
                if (joins) {
                    go(Step.WAIT_WORLD);
                    return;
                }
                blockedTicks = Gallery.menuWait(mc, blockedTicks);
                if (Gallery.canStart(mc, blockedTicks)) {
                    blockedTicks = 0;
                    Gallery.startWorld(mc, hide, "teleport".equals(mode));
                    go(Step.WAIT_WORLD);
                }
            }
            case WAIT_WORLD -> {
                blockedTicks = Gallery.closeJoinScreen(mc, blockedTicks);
                // After joining a server, wait ten seconds for the join notices to clear.
                if (mc.player != null && mc.level != null && mc.screen == null && stepTicks > (joins ? 200 : 40)) {
                    director = Scenarios.build(mode, mc);
                    go(Step.SCRIPT);
                }
            }
            case SCRIPT -> {
                director.tick();
                int minutes = Integer.getInteger("jes.autoshot.minutes", 10);
                if (director.done()) {
                    end(mc, null);
                } else if (stepTicks > 20 * 60 * minutes) {
                    end(mc, "out of time");
                    // Thrown, so the game doesn't close as if every check had been made and passed.
                    throw new IllegalStateException("The script " + mode + " wasn't done after " + minutes + " minutes of ticks");
                }
            }
            case DONE -> {
            }
        }
    }

    /** After a screen is drawn. */
    public void afterScreen(GuiGraphics graphics) {
        if (director != null) {
            director.onRender(graphics);
        }
    }

    /** After the HUD is drawn, which counts only with no screen open. */
    public void afterHud(GuiGraphics graphics) {
        if (director != null && Minecraft.getInstance().screen == null) {
            director.onRender(graphics);
        }
    }

    /**
     * Gets the GuiGraphics from a loader's render event through the no-argument method that returns
     * one, since the getter's name differs between loader versions. For 26.1 the class's new name is
     * put in by a text replacement everywhere, which a getter still called by the old name wouldn't
     * survive.
     */
    public static GuiGraphics graphics(Object event) {
        Method getter = GRAPHICS.computeIfAbsent(event.getClass(), type -> {
            for (Method method : type.getMethods()) {
                if (method.getParameterCount() == 0 && method.getReturnType() == GuiGraphics.class) {
                    return method;
                }
            }
            throw new IllegalStateException("Nothing to draw with on " + type);
        });
        try {
            return (GuiGraphics) getter.invoke(event);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void go(Step next) {
        step = next;
        stepTicks = 0;
    }

    /** Says how the script went in the summary, and why it was cut short if it was, then quits. */
    private void end(Minecraft mc, String stopped) {
        JsonObject row = new JsonObject();
        row.addProperty("mode", mode);
        row.addProperty("finished", director != null && director.done());
        row.addProperty("frames", director == null ? 0 : director.recordedFrames());
        if (stopped != null) {
            row.addProperty("stopped", stopped);
        }
        summary.add(row);
        finish(mc);
    }

    private void finish(Minecraft mc) {
        go(Step.DONE);
        Gallery.writeSummary(out, summary);
        mc.stop();
    }
}
