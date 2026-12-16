package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.chain;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * What the edit review scenarios share: work done on the game's own server, commands run as the
 * player, checks that stop the scenario, and the click spots a Pack tools style screen drew last frame,
 * which it keeps to itself.
 */
final class EditReview {
    private EditReview() {
    }

    /** A spot a screen's {@code ToolsUi} drew: a whole row when it doesn't click, else a button or chip. */
    record Spot(int x, int y, int w, int h, boolean clicks, boolean acts, String label) {
        int[] centre() {
            return new int[]{x + w / 2, y + h / 2};
        }

        boolean holds(Spot other) {
            return other.x >= x && other.y >= y && other.x + other.w <= x + w && other.y + other.h <= y + h;
        }
    }

    /** Every spot the screen's {@code ui} drew last frame, in the order it drew them. */
    static List<Spot> spots(Object screen) {
        return spots(screen, "ui");
    }

    /** The same for another of the screen's {@code ToolsUi}s, such as a popup's. */
    static List<Spot> spots(Object screen, String field) {
        Object ui = Reflect.get(screen, field);
        List<Spot> out = new ArrayList<>();
        for (Object spot : (List<?>) Reflect.get(ui, "spots")) {
            out.add(new Spot((Integer) part(spot, "x"), (Integer) part(spot, "y"), (Integer) part(spot, "w"), (Integer) part(spot, "h"),
                    (Boolean) part(spot, "clicks"), part(spot, "action") != null, (String) part(spot, "label")));
        }
        return out;
    }

    private static Object part(Object record, String name) {
        for (RecordComponent component : record.getClass().getRecordComponents()) {
            if (component.getName().equals(name)) {
                try {
                    component.getAccessor().setAccessible(true);
                    return component.getAccessor().invoke(record);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("No " + name + " on " + record.getClass());
    }

    /** The rows of a list, {@code height} high, in the order drawn. */
    static List<Spot> rows(Object screen, int height) {
        return spots(screen).stream().filter(spot -> !spot.clicks() && spot.acts() && spot.h() == height).toList();
    }

    /** The buttons and chips that act, drawn on a row, in the order drawn. */
    static List<Spot> on(Object screen, Spot row) {
        return spots(screen).stream().filter(spot -> spot.clicks() && spot.acts() && row.holds(spot)).toList();
    }

    /** The middle of the first spot that acts with this label, failing if there's none. */
    static int[] labelled(Object screen, String label) {
        return spots(screen).stream().filter(spot -> spot.acts() && label.equals(spot.label())).findFirst().map(Spot::centre)
                .orElseThrow(() -> new IllegalStateException("No " + label + " on " + screen));
    }

    /** The middle of a vanilla button the screen keeps in a field. */
    static int[] widget(Object screen, String field) {
        AbstractWidget button = (AbstractWidget) Reflect.get(screen, field);
        if (button == null || !button.visible) {
            throw new IllegalStateException("The " + field + " button isn't shown on " + screen);
        }
        return new int[]{button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2};
    }

    /** Stops the scenario, saying what went wrong, unless {@code ok}. */
    static Director.Action check(BooleanSupplier ok, Supplier<String> problem) {
        return run(() -> {
            if (!ok.getAsBoolean()) {
                throw new IllegalStateException(problem.get());
            }
        });
    }

    /** Does {@code work} on the game's own server, then goes on. */
    static Director.Action onServer(Minecraft mc, Consumer<MinecraftServer> work) {
        AtomicBoolean done = new AtomicBoolean();
        RuntimeException[] failed = {null};
        return chain(
                run(() -> {
                    done.set(false);
                    failed[0] = null;
                    MinecraftServer server = mc.getSingleplayerServer();
                    server.execute(() -> {
                        try {
                            work.accept(server);
                        } catch (RuntimeException e) {
                            failed[0] = e;
                        }
                        done.set(true);
                    });
                }),
                until(done::get, 400),
                run(() -> {
                    if (!done.get()) {
                        throw new IllegalStateException("The server didn't get round to the scenario's work");
                    }
                    if (failed[0] != null) {
                        throw failed[0];
                    }
                }));
    }

    /** Waits until {@code ready} holds on the server, asked once a frame there, for up to {@code frames}. */
    static Director.Action serverUntil(Minecraft mc, Predicate<MinecraftServer> ready, int frames, String what) {
        AtomicBoolean yes = new AtomicBoolean();
        AtomicBoolean asking = new AtomicBoolean();
        return chain(
                run(() -> yes.set(false)),
                until(() -> {
                    if (!asking.getAndSet(true)) {
                        MinecraftServer server = mc.getSingleplayerServer();
                        server.execute(() -> {
                            yes.set(ready.test(server));
                            asking.set(false);
                        });
                    }
                    return yes.get();
                }, frames),
                run(() -> {
                    if (!yes.get()) {
                        throw new IllegalStateException("Waited in vain for " + what);
                    }
                }));
    }

    /** Runs a command as the player, on the server, as if typed. */
    static Director.Action command(Minecraft mc, String command) {
        return onServer(mc, server -> {
            ServerPlayer player = player(mc, server);
            server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), command);
        });
    }

    /** The server's side of the game's own player. */
    static ServerPlayer player(Minecraft mc, MinecraftServer server) {
        UUID id = mc.player.getUUID();
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) {
            throw new IllegalStateException("The server has no player " + id);
        }
        return player;
    }
}
