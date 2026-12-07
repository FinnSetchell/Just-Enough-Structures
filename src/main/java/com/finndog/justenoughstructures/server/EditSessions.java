package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.mixin.PlayerListAccessor;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
//? if >=1.21 {
/*import net.minecraft.nbt.NbtAccounter;
*///?}

/**
 * Editing a structure in the edit dimension ({@link EditPlots}). {@code /jes edit <structure>} saves
 * what {@link EditRecord} keeps (where the player is, their game mode, inventory, ender chest,
 * experience, effects, health, hunger and respawn point) and a copy of their whole save
 * ({@link EditBackups}), and moves them to that structure's plot in creative with nothing in
 * their inventory; a second player editing the same structure joins the same plot. {@code /jes edit
 * leave} moves them back and puts all of it back. Leaving the dimension any other way (dying, another
 * mod's teleport) puts their things and game mode back where they are. Anyone falling out of the
 * bottom of a plot is brought back up, as the void would kill them even in creative.
 *
 * <p>What each player had is written to the world's {@code data/justenoughstructures/edit_sessions.dat}
 * before they are moved, so a crash never loses it; a file that can't be read is moved aside, not
 * written over. Players are sent back when they leave the game, when the server stops, and when they
 * lose Pack tools access; anyone who joins with something still saved is sent back then, and anyone
 * found in the dimension with nothing saved is sent to the world spawn. A move another mod refuses is
 * told to the player, who then stays where they are with nothing lost. Server thread only.
 */
public final class EditSessions {
    private static final String KEYS = "commands.justenoughstructures.edit.";
    private static final int FORMAT = 1;
    /** Ticks between checks that everyone editing may still use Pack tools. */
    private static final int CHECK_TICKS = 20;
    /** The time in the name of a file moved aside. */
    private static final DateTimeFormatter ASIDE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    /** The server whose file is read, so a new world starts from its own. */
    private static MinecraftServer server;
    /** What each player editing had before, by player. Kept on disk. */
    private static final Map<UUID, EditRecord> RECORDS = new HashMap<>();
    /** The plot each structure being edited has, and who's in it. Plots in use are kept on disk too. */
    private static final Map<ResourceLocation, Plot> PLOTS = new HashMap<>();
    /** Players already told that another mod stopped them being sent back, so it's said once. */
    private static final Set<UUID> TOLD_STUCK = new HashSet<>();
    private static int ticks;
    /** Set when a file that couldn't be read couldn't be moved aside either, so it isn't written over. */
    private static boolean keepFile;

    private EditSessions() {
    }

    private static final class Plot {
        final int index;
        final Set<UUID> players = new HashSet<>();

        Plot(int index) {
            this.index = index;
        }
    }

    /** The result of a command: what to tell the player, and whether it worked. */
    public record Result(boolean done, Component message) {
    }

    // ------------------------------------------------------------------ commands

    /** {@code /jes edit <structure>}. The caller checks that the player may use Pack tools. */
    public static Result enter(ServerPlayer player, ResourceLocation structure) {
        MinecraftServer server = Players.server(player);
        use(server);
        ServerLevel level = EditPlots.level(server);
        if (level == null) {
            return failed("no_dimension", "The structure edit dimension isn't loaded, as Just Enough Structures' data pack is turned off");
        }
        EditRecord editing = RECORDS.get(player.getUUID());
        if (editing != null) {
            return failed("already", "You're already editing %s. Type /jes edit leave first", editing.structure().toString());
        }
        if (Players.level(player) == level) {
            return failed("inside", "You're already in the structure edit dimension");
        }
        if (!EditBackups.write(player)) {
            return failed("not_saved", "Couldn't save where you were, so you weren't moved. The log says why");
        }
        Plot plot = PLOTS.get(structure);
        boolean newPlot = plot == null;
        if (newPlot) {
            plot = new Plot(freeIndex());
            PLOTS.put(structure, plot);
            EditPlots.hold(level, plot.index, true);
        }
        RECORDS.put(player.getUUID(), EditRecord.capture(player, structure));
        if (!write()) {
            RECORDS.remove(player.getUUID());
            closeIfEmpty(level, structure, plot);
            return failed("not_saved", "Couldn't save where you were, so you weren't moved. The log says why");
        }
        BlockPos middle = EditPlots.middle(plot.index);
        if (!Players.teleport(player, level, middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5, player.getYRot(), player.getXRot())) {
            RECORDS.remove(player.getUUID());
            closeIfEmpty(level, structure, plot);
            write();
            return failed("refused_enter", "Another mod stopped you going into the structure edit dimension");
        }
        plot.players.add(player.getUUID());
        EditRecord.empty(player);
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        JustEnoughStructures.LOGGER.info("{} is editing {} in plot {}. Put back when they leave: their place, game mode, inventory, ender chest, "
                + "experience, effects, health, hunger and respawn point. Other mods' slots and backpacks stay with them as they are. "
                + "A copy of their whole save is in {}: to give them back everything from before editing, copy it over their file in playerdata while they're offline",
                player.getScoreboardName(), structure, plot.index, EditBackups.file(server, player.getUUID()));
        player.sendSystemMessage(Component.translatableWithFallback(KEYS + "other_slots",
                "Accessory slots and backpacks from other mods stay as they are while you edit, so don't move anything in or out of them until you've left"));
        return new Result(true, Component.translatableWithFallback(KEYS + "entered",
                "Editing %s. Type /jes edit leave to go back", structure.toString()));
    }

    /** {@code /jes edit leave}. */
    public static Result leave(ServerPlayer player) {
        use(Players.server(player));
        EditRecord record = RECORDS.get(player.getUUID());
        if (record == null) {
            return failed("not_editing", "You're not editing a structure");
        }
        if (!sendBack(player, record)) {
            return failed("refused_leave", "Another mod stopped you leaving the structure edit dimension. You're still editing; try /jes edit leave again");
        }
        return new Result(true, Component.translatableWithFallback(KEYS + "left", "You're back where you were before editing"));
    }

    // ------------------------------------------------------------------ hooks

    /** When the server has started: empties and lets go of plots a crash left in use. */
    public static void started(MinecraftServer started) {
        CompoundTag file = load(started);
        ServerLevel level = EditPlots.level(started);
        if (level != null && file != null) {
            int[] plots = Nbt.intArray(file, "plots");
            for (int index : plots) {
                EditPlots.release(level, index);
            }
            if (plots.length > 0) {
                JustEnoughStructures.LOGGER.info("Emptied {} structure edit plot(s) left in use when the server last stopped", plots.length);
                write();
            }
        }
    }

    /** When a player joins: sends them back if something of theirs is still saved, or out if they're stranded in the dimension. */
    public static void joined(ServerPlayer player) {
        MinecraftServer server = Players.server(player);
        use(server);
        EditRecord record = RECORDS.get(player.getUUID());
        ServerLevel level = EditPlots.level(server);
        if (record != null) {
            // After a crash, or a leave hook that didn't run.
            JustEnoughStructures.LOGGER.info("{} joined while still editing {}, so they're sent back", player.getScoreboardName(), record.structure());
            if (sendBack(player, record)) {
                player.sendSystemMessage(Component.translatableWithFallback(KEYS + "sent_back",
                        "You were still editing a structure, so you've been sent back with your things"));
            } else {
                stuck(player);
            }
        } else if (level != null && Players.level(player) == level) {
            JustEnoughStructures.LOGGER.warn("{} joined in the structure edit dimension with nothing saved to send them back to, so they go to the world spawn",
                    player.getScoreboardName());
            toWorldSpawn(server, player);
            player.setGameMode(server.getDefaultGameType());
            player.sendSystemMessage(Component.translatableWithFallback(KEYS + "stranded",
                    "You were in the structure edit dimension with nothing saved to go back to, so you've been sent to the world spawn"));
        }
    }

    /** When a player leaves the game, before their data is saved: sends them back. */
    public static void left(ServerPlayer player) {
        EditRecord record = RECORDS.get(player.getUUID());
        if (record != null && Players.server(player) == server) {
            sendBack(player, record);
            // Sent back or not, they no longer hold the plot; if they weren't, they're sent back when they join.
            leavePlot(player.getUUID(), record);
        }
        TOLD_STUCK.remove(player.getUUID());
    }

    /** As the server stops, while players are still in it: sends everyone back and empties the plots. */
    public static void stopping(MinecraftServer stopping) {
        if (stopping != server) {
            return;
        }
        for (ServerPlayer player : List.copyOf(stopping.getPlayerList().getPlayers())) {
            EditRecord record = RECORDS.get(player.getUUID());
            if (record != null) {
                sendBack(player, record);
            }
        }
        ServerLevel level = EditPlots.level(stopping);
        if (level != null) {
            for (Plot plot : PLOTS.values()) {
                EditPlots.release(level, plot.index);
            }
        }
        PLOTS.clear();
        write();
        server = null;
        RECORDS.clear();
        TOLD_STUCK.clear();
    }

    /**
     * Each tick: brings back up anyone editing who fell out of their plot, and every second sends back
     * anyone editing who can no longer use Pack tools, and tries again for anyone not yet sent back.
     */
    public static void tick(MinecraftServer ticking) {
        if (ticking != server || RECORDS.isEmpty()) {
            return;
        }
        ServerLevel level = EditPlots.level(ticking);
        if (level != null) {
            catchFalling(ticking, level);
        }
        if (++ticks < CHECK_TICKS) {
            return;
        }
        ticks = 0;
        for (Map.Entry<UUID, EditRecord> entry : List.copyOf(RECORDS.entrySet())) {
            ServerPlayer player = ticking.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                continue;
            }
            if (Players.level(player) != level) {
                // Left without any of the hooks seeing it.
                restore(player);
            } else if (!PackToolsAccess.allowed(player)) {
                if (sendBack(player, entry.getValue())) {
                    player.sendSystemMessage(Component.translatableWithFallback(KEYS + "no_access",
                            "You can no longer use Pack tools, so you've been sent back"));
                } else {
                    stuck(player);
                }
            } else if (!isInPlot(entry.getValue())) {
                // Still saved from before the server last stopped: send them back.
                if (sendBack(player, entry.getValue())) {
                    player.sendSystemMessage(Component.translatableWithFallback(KEYS + "sent_back",
                            "You were still editing a structure, so you've been sent back with your things"));
                }
            }
        }
    }

    /** After a player respawns, as a new player: puts their things back if they died while editing. */
    public static void respawned(ServerPlayer player) {
        ServerLevel level = EditPlots.level(Players.server(player));
        if (RECORDS.containsKey(player.getUUID()) && Players.level(player) != level) {
            restore(player);
        }
    }

    /** After a player moves between dimensions: puts their things back if they left the edit dimension. */
    public static void changedLevel(ServerPlayer player, ResourceKey<Level> from) {
        if (from.equals(EditPlots.LEVEL) && !Players.level(player).dimension().equals(EditPlots.LEVEL)
                && RECORDS.containsKey(player.getUUID())) {
            restore(player);
        }
    }

    // ------------------------------------------------------------------ for tests and the commands

    public static boolean editing(ServerPlayer player) {
        return RECORDS.containsKey(player.getUUID());
    }

    /** The plot of the structure being edited, or -1 if no one is editing it. */
    public static int plot(ResourceLocation structure) {
        Plot plot = PLOTS.get(structure);
        return plot == null ? -1 : plot.index;
    }

    /** Forgets everything but the file, as a server stopping without its hooks would. For tests. */
    public static void forget() {
        server = null;
        RECORDS.clear();
        PLOTS.clear();
        TOLD_STUCK.clear();
        keepFile = false;
    }

    /** The file each world keeps them in. */
    public static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(JustEnoughStructures.MOD_ID).resolve("edit_sessions.dat");
    }

    // ------------------------------------------------------------------ inside

    /**
     * Moves the player back to where they were and puts their things back. Says whether that worked;
     * if another mod refused the move, nothing is put back and they're still editing.
     */
    private static boolean sendBack(ServerPlayer player, EditRecord record) {
        MinecraftServer server = Players.server(player);
        ServerLevel level = EditPlots.level(server);
        if (Players.level(player) == level) {
            ServerLevel home = server.getLevel(record.home());
            boolean moved;
            if (home == null) {
                JustEnoughStructures.LOGGER.warn("{} was in {} before editing, which is gone, so they go to the world spawn",
                        player.getScoreboardName(), Ids.of(record.home()));
                moved = toWorldSpawn(server, player);
            } else {
                moved = Players.teleport(player, home, record.x(), record.y(), record.z(), record.yRot(), record.xRot());
            }
            if (!moved) {
                JustEnoughStructures.LOGGER.warn("Another mod stopped {} leaving the structure edit dimension", player.getScoreboardName());
                return false;
            }
        }
        // The dimension change hook may have done this already.
        restore(player);
        return true;
    }

    /**
     * Falling out of the bottom of the world kills a player even in creative, and with them goes what
     * other mods keep in slots JES doesn't swap, so anyone editing who drops below the bottom of the
     * edit dimension goes back to where they arrived in their plot, well before the void can hurt them.
     */
    private static void catchFalling(MinecraftServer ticking, ServerLevel level) {
        int bottom = Levels.minY(level);
        for (Map.Entry<UUID, EditRecord> entry : List.copyOf(RECORDS.entrySet())) {
            ServerPlayer player = ticking.getPlayerList().getPlayer(entry.getKey());
            Plot plot = PLOTS.get(entry.getValue().structure());
            if (player == null || plot == null || Players.level(player) != level || player.getY() >= bottom) {
                continue;
            }
            BlockPos middle = EditPlots.middle(plot.index);
            player.resetFallDistance();
            Players.teleport(player, level, middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5, player.getYRot(), player.getXRot());
            if (player.getAbilities().mayfly) {
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
            }
        }
    }

    /** Puts the player's things and game mode back where they are, and forgets them. */
    private static void restore(ServerPlayer player) {
        EditRecord record = RECORDS.get(player.getUUID());
        if (record == null) {
            return;
        }
        record.restore(player);
        // Their things are on them again: written to their own file before they leave ours, so a crash
        // between the two can't lose them.
        ((PlayerListAccessor) Players.server(player).getPlayerList()).justenoughstructures$save(player);
        RECORDS.remove(player.getUUID());
        TOLD_STUCK.remove(player.getUUID());
        leavePlot(player.getUUID(), record);
        write();
        JustEnoughStructures.LOGGER.info("{} stopped editing {}", player.getScoreboardName(), record.structure());
    }

    private static void leavePlot(UUID id, EditRecord record) {
        Plot plot = PLOTS.get(record.structure());
        if (plot != null && plot.players.remove(id)) {
            ServerLevel level = server == null ? null : EditPlots.level(server);
            if (level != null) {
                closeIfEmpty(level, record.structure(), plot);
            }
            write();
        }
    }

    private static void closeIfEmpty(ServerLevel level, ResourceLocation structure, Plot plot) {
        if (plot.players.isEmpty() && PLOTS.get(structure) == plot) {
            PLOTS.remove(structure);
            EditPlots.release(level, plot.index);
        }
    }

    private static boolean isInPlot(EditRecord record) {
        Plot plot = PLOTS.get(record.structure());
        return plot != null;
    }

    private static void stuck(ServerPlayer player) {
        if (TOLD_STUCK.add(player.getUUID())) {
            player.sendSystemMessage(Component.translatableWithFallback(KEYS + "stuck",
                    "Another mod stopped you leaving the structure edit dimension. Your things are kept until you can leave"));
        }
    }

    private static boolean toWorldSpawn(MinecraftServer server, ServerPlayer player) {
        //? if >=26.1 {
        /*net.minecraft.world.level.storage.LevelData.RespawnData spawn = server.getRespawnData();
        ServerLevel level = server.getLevel(spawn.dimension());
        if (level == null) {
            level = server.overworld();
        }
        BlockPos pos = spawn.pos();
        return Players.teleport(player, level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, spawn.yaw(), 0.0F);
        *///?} else {
        ServerLevel level = server.overworld();
        BlockPos pos = level.getSharedSpawnPos();
        return Players.teleport(player, level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, level.getSharedSpawnAngle(), 0.0F);
        //?}
    }

    private static int freeIndex() {
        Set<Integer> used = new HashSet<>();
        PLOTS.values().forEach(plot -> used.add(plot.index));
        int index = 0;
        while (used.contains(index)) {
            index++;
        }
        return index;
    }

    private static Result failed(String key, String fallback, Object... args) {
        return new Result(false, Component.translatableWithFallback(KEYS + key, fallback, args));
    }

    /** Reads the world's file the first time the server is seen. */
    private static void use(MinecraftServer current) {
        if (current != server) {
            load(current);
        }
    }

    /** Forgets the last world's sessions and reads this one's file. Returns the file, or null if there's none to use. */
    private static CompoundTag load(MinecraftServer current) {
        server = current;
        RECORDS.clear();
        PLOTS.clear();
        TOLD_STUCK.clear();
        keepFile = false;
        CompoundTag file = read(current);
        if (file != null) {
            CompoundTag players = Nbt.compound(file, "players");
            for (String key : Nbt.keys(players)) {
                try {
                    RECORDS.put(UUID.fromString(key), EditRecord.load(Nbt.compound(players, key)));
                } catch (RuntimeException e) {
                    // Kept in the log, as the next write leaves it out.
                    JustEnoughStructures.LOGGER.error("Couldn't read what player {} had before editing a structure, in {}: {}",
                            key, file(current), Nbt.compound(players, key), e);
                }
            }
        }
        return file;
    }

    /** The file, or null when there's none, or it can't be read or is from a newer JES, and then it's moved aside. */
    private static CompoundTag read(MinecraftServer server) {
        Path path = file(server);
        if (!Files.exists(path)) {
            return null;
        }
        CompoundTag file;
        try (InputStream in = Files.newInputStream(path)) {
            //? if >=1.21 {
            /*file = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            *///?} else {
            file = NbtIo.readCompressed(in);
            //?}
        } catch (IOException | RuntimeException e) {
            JustEnoughStructures.LOGGER.error("Couldn't read {}, what players had before editing structures", path, e);
            setAside(path);
            return null;
        }
        int format = Nbt.getInt(file, "format");
        if (format > FORMAT) {
            JustEnoughStructures.LOGGER.error("{}, what players had before editing structures, is in format {}, from a newer Just Enough Structures; this one reads up to {}",
                    path, format, FORMAT);
            setAside(path);
            return null;
        }
        return file;
    }

    /** Moves a file that can't be used out of the way, so the new one written in its place doesn't lose what's in it. */
    private static void setAside(Path path) {
        Path aside = path.resolveSibling(path.getFileName() + ".unreadable-" + LocalDateTime.now().format(ASIDE_TIME));
        try {
            Files.move(path, aside);
            JustEnoughStructures.LOGGER.error("Moved it to {}, so what's in it is kept. Players who were editing when it was written can be given their things back "
                    + "by hand from the copies of their saves in {}", aside.getFileName(), path.resolveSibling("edit_backups"));
        } catch (IOException | RuntimeException e) {
            keepFile = true;
            JustEnoughStructures.LOGGER.error("Couldn't move {} aside either, so it's left as it is, and no one can edit structures until it's moved or deleted",
                    path, e);
        }
    }

    /** Writes the file now. Says whether it was written. */
    private static boolean write() {
        if (server == null || keepFile) {
            return false;
        }
        CompoundTag file = new CompoundTag();
        file.putInt("format", FORMAT);
        CompoundTag players = new CompoundTag();
        RECORDS.forEach((id, record) -> players.put(id.toString(), record.save()));
        file.put("players", players);
        file.putIntArray("plots", PLOTS.values().stream().mapToInt(plot -> plot.index).sorted().toArray());
        Path path = file(server);
        try {
            Files.createDirectories(path.getParent());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            NbtIo.writeCompressed(file, bytes);
            SafeFiles.write(path, bytes.toByteArray());
            return true;
        } catch (IOException | RuntimeException e) {
            JustEnoughStructures.LOGGER.error("Couldn't save {}, what players had before editing structures", path, e);
            return false;
        }
    }
}
