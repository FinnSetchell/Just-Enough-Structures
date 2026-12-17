package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Threads;
import com.finndog.justenoughstructures.capture.EditLayout;
import com.finndog.justenoughstructures.capture.LoadedPieces;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.Outcome;
import net.minecraft.ChatFormatting;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.Servers;
import com.finndog.justenoughstructures.mixin.PlayerListAccessor;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.EditCodecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.LevelResource;
//? if >=1.21 {
/*import net.minecraft.nbt.NbtAccounter;
*///?}

/**
 * Editing a structure in the edit dimension ({@link EditPlots}). {@code /jes edit load <structure>} saves
 * where the player is and their game mode ({@link EditRecord}) and moves them to that structure's plot
 * in creative; a second player editing the same structure joins the same plot. Nothing else of the
 * player's is touched: they keep what they have, in and out. {@code /jes edit leave} moves them back
 * and puts their game mode back. Leaving the dimension any other way (dying, another mod's teleport)
 * puts their game mode back where they are. Anyone falling out of the bottom of a plot is brought back
 * up, as the void would kill them even in creative.
 *
 * <p>Where each player was is written to the world's {@code data/justenoughstructures/edit_sessions.dat}
 * before they are moved, so a crash never loses it; a file that can't be read is moved aside, not
 * written over. Players are sent back when they leave the game, when the server stops, and when they
 * lose Pack tools access; anyone who joins with something still saved is sent back then, and anyone
 * found in the dimension with nothing saved is sent to the world spawn. A move another mod refuses is
 * told to the player, who then stays where they are. Server thread only.
 */
public final class EditSessions {
    private static final String KEYS = "commands.justenoughstructures.edit.";
    /** The format of the file, raised when what's in it changes. A file in any other is moved aside unread. */
    private static final int FORMAT = 2;
    /** Ticks between checks that everyone editing may still use Pack tools. */
    private static final int CHECK_TICKS = 20;
    /** Ticks between updates of the bar along the top, for the piece each player is in; unsaved changes are counted every {@link #CHECK_TICKS}. */
    private static final int BAR_TICKS = 5;
    /** Most blocks live copy writes in one tick, so a big fill in a piece with many copies is spread over a few ticks. */
    private static final int COPY_WRITES = 20_000;
    /** Ticks a laid-out structure waits for its chunks to tick before it's placed anyway. */
    private static final int WAIT_TICKS = 100;
    /** The time in the name of a file moved aside. */
    private static final DateTimeFormatter ASIDE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    /** Works out a structure's layout for a new plot, as a preview does, off the server thread. */
    private static final ExecutorService LAYOUTS = Threads.single("Just Enough Structures edit plots");

    /** The server whose file is read, so a new world starts from its own. */
    private static MinecraftServer server;
    /** Where each player editing was before, by player. Kept on disk. */
    private static final Map<UUID, EditRecord> RECORDS = new HashMap<>();
    /** The plot each structure being edited has, and who's in it. Plots in use are kept on disk too. */
    private static final Map<ResourceLocation, Plot> PLOTS = new HashMap<>();
    /** How each player editing sees their plot, from when it's first asked for until they stop editing or leave the game. */
    private static final Map<UUID, Viewer> VIEWERS = new HashMap<>();
    private static int ticks;
    /** Set when a file that couldn't be read couldn't be moved aside either, so it isn't written over. */
    private static boolean keepFile;

    private EditSessions() {
    }

    private static final class Plot {
        final int index;
        final Set<UUID> players = new HashSet<>();
        /** The structure placed there, once it is. Server thread only. */
        PlacedStructure placed;
        /** The structure laid out for the plot, waiting for its chunks to tick, and for how many ticks. Server thread only. */
        PlacedStructure waiting;
        int waited;
        /** Whether changes to jigsaw blocks are saved. Locked at first, to keep the pieces' connections. */
        boolean jigsawsUnlocked;
        /** The seed the structure is laid out with: its preview's first, until it's rerolled. */
        long seed;
        /** How many changes a save would keep, as last counted for the bar, and whether to count again at the next update. */
        int unsaved;
        boolean recount;
        /** Changes not saved when it was rerolled, to put back into the next placing. Server thread only. */
        List<PlacedStructure.Change> carried = List.of();
        /** Set when the plot is let go, so a placement still being worked out for it is dropped. Read off the server thread. */
        volatile boolean closed;

        Plot(int index, long seed) {
            this.index = index;
            this.seed = seed;
        }
    }

    /** How one player editing has the plot shown, and what they've been told and sent. */
    private static final class Viewer {
        /** Whether they've hidden the piece outlines. */
        boolean boxesHidden;
        /** Whether they've hidden the structure voids. */
        boolean voidsHidden;
        /** Whether they've made clicks stop at structure voids. */
        boolean voidsClickable;
        /** What they were last sent for the bar along the top, so it's only sent when it changes. */
        Messages.EditBar lastBar;
        /** Whether they've been told that another mod stopped them being sent back, so it's said once. */
        boolean toldStuck;
    }

    /** The result of a command: what to tell the player, or null for nothing, and whether it worked. */
    public record Result(boolean done, Component message) {
    }

    // ------------------------------------------------------------------ commands

    /** {@code /jes edit load <structure>}. The caller checks that the player may use Pack tools. */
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
        Plot plot = PLOTS.get(structure);
        boolean newPlot = plot == null;
        if (newPlot) {
            plot = new Plot(freeIndex(), StructureCapture.defaultSeed(structure));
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
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        JustEnoughStructures.LOGGER.info("{} is editing {} in plot {}", player.getScoreboardName(), structure, plot.index);
        if (plot.placed != null) {
            toArrival(player, level, plot.placed);
        } else if (newPlot) {
            startPlacing(server, structure, plot);
        }
        // Said once as the structure loads, on a line of its own in the game's warning colour.
        return new Result(true, Component.translatableWithFallback(KEYS + "entered",
                "Editing %s in creative, in a separate dimension. Type /jes edit leave to go back as you were", structure.toString())
                .append("\n").append(Component.translatableWithFallback(KEYS + "experimental", "This is experimental, so you may run into bugs")
                        .withStyle(ChatFormatting.GOLD)));
    }

    /** {@code /jes edit leave}. */
    public static Result leave(ServerPlayer player) {
        use(Players.server(player));
        EditRecord record = RECORDS.get(player.getUUID());
        if (record == null) {
            return notEditing();
        }
        if (!sendBack(player, record)) {
            return failed("refused_leave", "Another mod stopped you leaving the structure edit dimension. You're still editing; try /jes edit leave again");
        }
        return new Result(true, Component.translatableWithFallback(KEYS + "left", "You're back where you were before editing"));
    }

    /**
     * The block changes in the plot of the structure the player is editing, for the list shown before a
     * save: those a save keeps, from the same look the save takes, and those it leaves out. Empty when the
     * player isn't editing or the structure isn't placed yet.
     */
    public static List<PlacedStructure.Listed> changes(ServerPlayer player) {
        PlacedStructure.Changes changes = allChanges(player);
        return changes == null ? List.of() : changes.listed();
    }

    /** The mobs added to the plot of the structure the player is editing or taken out of it, for the same list. Empty when nothing's placed. */
    public static List<PlacedStructure.ListedMob> mobChanges(ServerPlayer player) {
        Plot plot = plotOf(player);
        return plot == null || plot.placed == null ? List.of() : plot.placed.listedMobs(EditPlots.level(Players.server(player)));
    }

    /** The changes in the player's plot, with every copy of each brought up to date first, or null if nothing's placed. */
    private static PlacedStructure.Changes allChanges(ServerPlayer player) {
        Plot plot = plotOf(player);
        if (plot == null || plot.placed == null) {
            return null;
        }
        ServerLevel level = EditPlots.level(Players.server(player));
        copyChanges(level, Integer.MAX_VALUE);
        return plot.placed.changes(level, plot.jigsawsUnlocked);
    }

    /**
     * {@code /jes edit changes}: sends the player the list of their changes, for their game to show
     * before they save. A game without JES can't show it, so its player is told what {@code status} says.
     */
    public static Result sendChanges(ServerPlayer player) {
        return sendChanges(player, false);
    }

    /** The same, as an {@code update} that only brings a list already open up to date. */
    private static Result sendChanges(ServerPlayer player, boolean update) {
        if (!PackToolsAccess.allowed(player)) {
            return failed("denied", "Only those who can use Pack tools can edit structures");
        }
        Plot plot = plotOf(player);
        if (plot == null) {
            return notEditing();
        }
        if (plot.placed == null) {
            return notPlacedYet();
        }
        if (!JesNetwork.canSend(player, JesNetwork.TRANSFER)) {
            return status(player);
        }
        PlacedStructure.Changes all = allChanges(player);
        BoundingBox shown = plot.placed.shown();
        // The copies in the grid beside the structure aren't shown, so they aren't sent.
        // A trial spawner's mobs are often in a config only the server can read, so they're written on its data.
        List<PlacedStructure.Listed> listed = all.listed().stream().map(change -> describedTrial(change, Players.server(player).getResourceManager())).toList();
        EditCodecs.Changes changes = new EditCodecs.Changes(structure(player), shown, listed,
                all.copies().stream().filter(copy -> shown.isInside(copy.world())).toList(), mobChanges(player), update);
        JesServer.sendBlob(player, JesNetwork.KIND_EDIT_CHANGES, 0,
                Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> EditCodecs.write(buf, changes))));
        return new Result(true, null);
    }

    /** The change, with a trial spawner's mobs and loot written on each side's data. */
    private static PlacedStructure.Listed describedTrial(PlacedStructure.Listed change, net.minecraft.server.packs.resources.ResourceManager resources) {
        CompoundTag before = describedTrial(change.beforeData(), resources);
        CompoundTag after = describedTrial(change.afterData(), resources);
        return before == change.beforeData() && after == change.afterData() ? change
                : new PlacedStructure.Listed(change.world(), change.spot(), change.kind(), change.before(), before, change.after(), after, change.inPiece(), change.wasInPiece());
    }

    private static CompoundTag describedTrial(CompoundTag data, net.minecraft.server.packs.resources.ResourceManager resources) {
        if (data == null || !Nbt.string(data, "id").equals(TrialSpawners.ID)) {
            return data;
        }
        CompoundTag copy = data.copy();
        TrialSpawners.describe(copy, resources);
        return copy;
    }

    /**
     * Sends the list of changes again to everyone editing the structure in this plot whose game shows it,
     * as an update: a list one of them has open is brought up to date, and none is opened.
     */
    private static void sendUpdates(MinecraftServer server, Plot plot) {
        for (UUID id : plot.players) {
            ServerPlayer inside = server.getPlayerList().getPlayer(id);
            if (inside != null && PackToolsAccess.allowed(inside) && JesNetwork.canSend(inside, JesNetwork.TRANSFER)) {
                sendChanges(inside, true);
            }
        }
    }

    /**
     * Undoes the player's changes at these places in their plot, each at every copy of its piece, then
     * sends everyone editing it the list of changes again. A place that holds no change is left as it is.
     */
    public static Result undo(ServerPlayer player, List<BlockPos> places) {
        Plot plot = plotOf(player);
        if (plot == null) {
            return notEditing();
        }
        if (plot.placed == null) {
            return notPlacedYet();
        }
        ServerLevel level = EditPlots.level(Players.server(player));
        // What other copies show is brought up to date first, so it isn't copied back over the undone spot.
        copyChanges(level, Integer.MAX_VALUE);
        int written = plot.placed.undo(level, places);
        plot.recount = true;
        sendUpdates(Players.server(player), plot);
        return new Result(true, Component.translatableWithFallback(KEYS + "undone", "Put back %s blocks", written));
    }

    /** The result of a save: whether anything was saved, what to say, and the warnings about changes left out. */
    public record Saved(boolean done, Component message, List<Component> warnings) {
    }

    /**
     * {@code /jes edit save}: saves the changes made inside the pieces of the structure the player is
     * editing, each to its template's spot in the palette shown, to use from the next /reload. Changes
     * outside every piece, in pieces built by code, or to jigsaw blocks while they're locked are left
     * out, with a warning for each kind; the rest is still saved.
     */
    public static Saved save(ServerPlayer player) {
        Plot plot = plotOf(player);
        if (plot == null) {
            return new Saved(false, notEditing().message(), List.of());
        }
        if (plot.placed == null) {
            return new Saved(false, notPlacedYet().message(), List.of());
        }
        MinecraftServer server = Players.server(player);
        ServerLevel level = EditPlots.level(server);
        copyChanges(level, Integer.MAX_VALUE);
        PlacedStructure.Changes changes = plot.placed.changes(level, plot.jigsawsUnlocked);
        List<Component> warnings = new ArrayList<>();
        warn(warnings, changes.outside(), "ignored_outside", "%s blocks are outside the structure's bounds and will be ignored");
        warn(warnings, changes.codeBuilt(), "ignored_code_built", "%s blocks are in pieces built by the structure's code and will be ignored");
        warn(warnings, changes.jigsaws(), "ignored_jigsaw", "%s jigsaw blocks are locked and will be ignored. Type /jes edit jigsaws unlock to change them");
        List<PlacedStructure.MobChange> mobChanges = plot.placed.mobChanges(level);
        if (changes.inPieces().isEmpty() && mobChanges.isEmpty()) {
            return new Saved(false, Component.translatableWithFallback(KEYS + "nothing_changed", "Nothing in the pieces has changed, so there's nothing to save"), warnings);
        }
        // One save per template and palette; a spot put back to the mod's own block takes its saved change back.
        Map<String, List<PlacedStructure.Change>> groups = new LinkedHashMap<>();
        for (PlacedStructure.Change change : changes.inPieces()) {
            groups.computeIfAbsent(change.piece().template().id() + "#" + change.piece().palette(), key -> new ArrayList<>()).add(change);
        }
        int count = 0;
        for (List<PlacedStructure.Change> group : groups.values()) {
            PlacedStructure.Piece piece = group.get(0).piece();
            ResourceLocation id = piece.template().id();
            List<BlockPatches.Edit> edits = new ArrayList<>();
            List<BlockPos> putBack = new ArrayList<>();
            // One change for each template spot, however many copies show it.
            List<PlacedStructure.Change> kept = PlacedStructure.distinct(group);
            for (PlacedStructure.Change change : kept) {
                BlockPatches.Patch patch = BlockPatches.find(id, piece.palette(), change.local());
                if (patch != null && isOwn(level, change, patch)) {
                    putBack.add(change.local());
                } else {
                    edits.add(new BlockPatches.Edit(change.local(), change.block(), change.nbt()));
                }
            }
            List<Outcome> outcomes = new ArrayList<>();
            if (!edits.isEmpty()) {
                outcomes.add(BlockPatches.save(server.getStructureManager(), id, piece.palette(), edits));
            }
            if (!putBack.isEmpty()) {
                outcomes.add(BlockPatches.remove(id, piece.palette(), putBack));
            }
            for (Outcome outcome : outcomes) {
                if (!outcome.done()) {
                    return new Saved(false, outcome.message(), warnings);
                }
            }
            // Copies that hold something else at a spot, as one changed some way live copy didn't see, stay unsaved.
            Map<PlacedStructure.Spot, PlacedStructure.Change> savedAs = new HashMap<>();
            for (PlacedStructure.Change change : kept) {
                savedAs.put(PlacedStructure.Spot.of(change), change);
            }
            plot.placed.saved(level, group.stream().filter(change -> plot.placed.alike(level, savedAs.get(PlacedStructure.Spot.of(change)), change)).toList());
            for (PlacedStructure.Change change : kept) {
                PackToolsServer.waiting(PackToolsState.blockKey(id, piece.palette(), change.local()));
            }
            count += kept.size();
        }
        // One save per template, as mobs aren't kept by palette.
        Map<ResourceLocation, List<MobPatches.Edit>> mobEdits = new LinkedHashMap<>();
        for (PlacedStructure.MobChange change : mobChanges) {
            mobEdits.computeIfAbsent(change.piece().template().id(), key -> new ArrayList<>())
                    .add(new MobPatches.Edit(change.type(), change.local(), change.nbt(), change.added()));
        }
        for (Map.Entry<ResourceLocation, List<MobPatches.Edit>> entry : mobEdits.entrySet()) {
            Outcome outcome = MobPatches.save(entry.getKey(), entry.getValue());
            if (!outcome.done()) {
                return new Saved(false, outcome.message(), warnings);
            }
            for (MobPatches.Edit edit : entry.getValue()) {
                PackToolsServer.waiting(PackToolsState.mobKey(entry.getKey(), edit.type(), edit.at().x(), edit.at().y(), edit.at().z()));
            }
        }
        plot.placed.mobsSettled(level, true);
        count += mobChanges.size();
        plot.recount = true;
        sendUpdates(server, plot);
        JustEnoughStructures.LOGGER.info("{} saved {} change(s) to {}", player.getScoreboardName(), count, structure(player));
        return new Saved(true, Component.translatableWithFallback(KEYS + "saved", "Saved %s changes. They're used from the next /reload", count), warnings);
    }

    /** Whether a spot holds what its template had there before {@code patch}. Not known for data in a patch saved before JES kept that. */
    private static boolean isOwn(ServerLevel level, PlacedStructure.Change change, BlockPatches.Patch patch) {
        BlockState block = change.block();
        if (!Objects.equals(patch.original(), block)) {
            return false;
        }
        return block == null || !block.hasBlockEntity() || patch.originalNbt() != null
                && BlockData.same(change.nbt(), BlockData.asPlaced(level, change.world(), block, patch.originalNbt()));
    }

    /** {@code /jes edit discard}: throws away the changes not saved, placing the structure again as it was laid out. */
    public static Result discard(ServerPlayer player) {
        Plot plot = plotOf(player);
        if (plot == null) {
            return notEditing();
        }
        if (plot.placed == null) {
            return notPlacedYet();
        }
        ServerLevel level = EditPlots.level(Players.server(player));
        PlacedStructure again = plot.placed.again();
        plot.placed = null;
        EditPlots.clear(level, plot.index);
        lay(level, plot, again);
        return new Result(true, Component.translatableWithFallback(KEYS + "discarded",
                "The changes you haven't saved are thrown away, and the structure is being placed again"));
    }

    /** {@code /jes edit status}: what the player is editing, how many changes a save would keep and leave out, and whether jigsaw blocks are locked. */
    public static Result status(ServerPlayer player) {
        Plot plot = plotOf(player);
        if (plot == null) {
            return notEditing();
        }
        String structure = structure(player).toString();
        if (plot.placed == null) {
            return new Result(true, Component.translatableWithFallback(KEYS + "status_placing", "You're editing %s. It's still being placed", structure));
        }
        ServerLevel level = EditPlots.level(Players.server(player));
        copyChanges(level, Integer.MAX_VALUE);
        PlacedStructure.Changes changes = plot.placed.changes(level, plot.jigsawsUnlocked);
        Component jigsaws = plot.jigsawsUnlocked
                ? Component.translatableWithFallback(KEYS + "jigsaws_state_unlocked", "unlocked")
                : Component.translatableWithFallback(KEYS + "jigsaws_state_locked", "locked");
        return new Result(true, Component.translatableWithFallback(KEYS + "status",
                "You're editing %s. A save would keep %s changes and leave out %s. Jigsaw blocks are %s",
                structure, PlacedStructure.distinct(changes.inPieces()).size() + plot.placed.mobChanges(EditPlots.level(Players.server(player))).size(), changes.outside() + changes.codeBuilt() + changes.jigsaws(), jigsaws));
    }

    /** {@code /jes edit jigsaws unlock|lock}: whether saves keep changes to jigsaw blocks, for everyone editing the structure. */
    public static Result jigsaws(ServerPlayer player, boolean unlocked) {
        Plot plot = plotOf(player);
        if (plot == null) {
            return notEditing();
        }
        plot.jigsawsUnlocked = unlocked;
        plot.recount = true;
        return new Result(true, unlocked
                ? Component.translatableWithFallback(KEYS + "jigsaws_unlocked", "Saves now keep changes to jigsaw blocks. They decide how the pieces join, so take care")
                : Component.translatableWithFallback(KEYS + "jigsaws_locked", "Saves leave out changes to jigsaw blocks again"));
    }

    /**
     * {@code /jes edit reroll [seed]}: lays the structure out again with another seed, or the one given,
     * and places it again, for everyone editing it. Block changes not saved come with it, put into the
     * grid and copied from there into the new layout. Refused while mobs added or taken out aren't saved,
     * as those can't come along; a save or discard comes first.
     */
    public static Result reroll(ServerPlayer player, Long wanted) {
        MinecraftServer server = Players.server(player);
        Plot plot = plotOf(player);
        if (plot == null) {
            return notEditing();
        }
        if (plot.placed == null) {
            return notPlacedYet();
        }
        ServerLevel level = EditPlots.level(server);
        copyChanges(level, Integer.MAX_VALUE);
        int mobs = plot.placed.mobChanges(level).size();
        if (mobs > 0) {
            return failed("reroll_unsaved_mobs", "%s changes to mobs aren't saved. Type /jes edit save or /jes edit discard before rerolling", mobs);
        }
        plot.carried = PlacedStructure.distinct(plot.placed.changes(level, plot.jigsawsUnlocked).inPieces());
        plot.seed = wanted != null ? wanted : java.util.concurrent.ThreadLocalRandom.current().nextLong();
        plot.placed = null;
        plot.unsaved = 0;
        EditPlots.clear(level, plot.index);
        for (UUID id : plot.players) {
            ServerPlayer inside = server.getPlayerList().getPlayer(id);
            if (inside != null) {
                sendOutlines(inside, List.of());
            }
        }
        ResourceLocation structure = structure(player);
        JustEnoughStructures.LOGGER.info("{} rerolled {} in plot {} with seed {}", player.getScoreboardName(), structure, plot.index, plot.seed);
        startPlacing(server, structure, plot);
        return new Result(true, Component.translatableWithFallback(KEYS + "rerolled",
                "Placing %s again with seed %s", structure.toString(), String.valueOf(plot.seed)));
    }

    /** {@code /jes edit boxes on|off}: shows or hides the piece outlines, for this player. */
    public static Result boxes(ServerPlayer player, boolean shown) {
        Plot plot = plotOf(player);
        if (plot == null) {
            return notEditing();
        }
        viewer(player).boxesHidden = !shown;
        if (shown) {
            if (plot.placed != null) {
                sendOutlines(player, plot.placed.outlines());
            }
            return new Result(true, Component.translatableWithFallback(KEYS + "boxes_shown", "The pieces' outlines are shown"));
        }
        sendOutlines(player, List.of());
        return new Result(true, Component.translatableWithFallback(KEYS + "boxes_hidden", "The pieces' outlines are hidden. Type /jes edit boxes on to show them"));
    }

    /** {@code /jes edit voids show|hide}: draws the structure voids near the player as small boxes, or doesn't, for this player. */
    public static Result showVoids(ServerPlayer player, boolean shown) {
        use(Players.server(player));
        if (!editing(player)) {
            return notEditing();
        }
        viewer(player).voidsHidden = !shown;
        sendVoids(player, voids(player));
        // Nothing said: the player sees the voids come or go.
        return new Result(true, null);
    }

    /** {@code /jes edit voids hitbox on|off}: whether clicks stop at structure voids, for this player. */
    public static Result voidHitbox(ServerPlayer player, boolean on) {
        use(Players.server(player));
        if (!editing(player)) {
            return notEditing();
        }
        viewer(player).voidsClickable = on;
        sendVoids(player, voids(player));
        // Nothing said: the player finds out with the next click.
        return new Result(true, null);
    }

    /** The plot of the structure the player is editing, or null if they aren't, or it has none since the server last stopped. */
    private static Plot plotOf(ServerPlayer player) {
        use(Players.server(player));
        ResourceLocation structure = structure(player);
        return structure == null ? null : PLOTS.get(structure);
    }

    private static Result notEditing() {
        return failed("not_editing", "You're not editing a structure");
    }

    private static Result notPlacedYet() {
        return failed("not_placed_yet", "The structure isn't placed yet. Try again in a moment");
    }

    private static void warn(List<Component> warnings, int count, String key, String fallback) {
        if (count > 0) {
            warnings.add(Component.translatableWithFallback(KEYS + key, fallback, count).withStyle(ChatFormatting.YELLOW));
        }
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
                        "You were still editing a structure, so you've been sent back to where you were"));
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
        VIEWERS.remove(player.getUUID());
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
        closePlots();
        // Before the rest is forgotten, so anyone who couldn't be sent back is still in the file.
        write();
        reset();
    }

    /**
     * Just before the edit dimension ticks: takes on what was changed by hand since it last did, so
     * that's never mixed up with what the dimension then does to the same block, as a hopper emptying
     * the chest that was just put on it.
     */
    public static void beforeTick(ServerLevel level) {
        if (level.getServer() == server && !RECORDS.isEmpty()) {
            copyChanges(level, COPY_WRITES);
        }
    }

    /**
     * Each tick: brings back up anyone editing who fell out of their plot, and every second sends back
     * anyone editing who can no longer use Pack tools, and tries again for anyone not yet sent back.
     */
    public static void tick(MinecraftServer ticking) {
        if (ticking != server || RECORDS.isEmpty()) {
            EditCopies.forget();
            return;
        }
        ServerLevel level = EditPlots.level(ticking);
        if (level != null) {
            holdChanged(level);
            copyChanges(level, COPY_WRITES);
            catchFalling(ticking, level);
            for (Map.Entry<ResourceLocation, Plot> plot : List.copyOf(PLOTS.entrySet())) {
                if (plot.getValue().waiting != null && !plot.getValue().closed) {
                    placeWhenTicking(ticking, level, plot.getKey(), plot.getValue());
                }
            }
            if (ticks % BAR_TICKS == 0) {
                updateBars(ticking, level, ticks == 0);
            }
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
                            "You were still editing a structure, so you've been sent back to where you were"));
                }
            }
        }
    }

    /** After a player respawns, as a new player: puts their game mode back if they died while editing. */
    public static void respawned(ServerPlayer player) {
        ServerLevel level = EditPlots.level(Players.server(player));
        if (RECORDS.containsKey(player.getUUID()) && Players.level(player) != level) {
            restore(player);
        }
    }

    /** After a player moves between dimensions: puts their game mode back if they left the edit dimension. */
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

    /** The seed the structure being edited is laid out with, or null if no one is editing it. For tests and the help. */
    public static Long seed(ResourceLocation structure) {
        Plot plot = PLOTS.get(structure);
        return plot == null ? null : plot.seed;
    }

    /** The structure the player is editing, or null. */
    public static ResourceLocation structure(ServerPlayer player) {
        EditRecord record = RECORDS.get(player.getUUID());
        return record == null ? null : record.structure();
    }

    /** Whether saves of the structure the player is editing keep changes to jigsaw blocks. */
    public static boolean jigsawsUnlocked(ServerPlayer player) {
        Plot plot = plotOf(player);
        return plot != null && plot.jigsawsUnlocked;
    }

    /** Whether the player has the piece outlines shown. */
    public static boolean boxesShown(ServerPlayer player) {
        return !viewer(player).boxesHidden;
    }

    /** Forgets everything but the file, as a server stopping without its hooks would. For tests. */
    public static void forget() {
        reset();
    }

    /** The file each world keeps them in. */
    public static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(JustEnoughStructures.MOD_ID).resolve("edit_sessions.dat");
    }

    // ------------------------------------------------------------------ inside

    /** Forgets everything kept for one server, as it stops and before the next one's file is read. */
    private static void reset() {
        server = null;
        RECORDS.clear();
        closePlots();
        VIEWERS.clear();
        EditCopies.forget();
        ticks = 0;
        keepFile = false;
    }

    /** Forgets every plot, so a placement still being worked out for one is dropped. */
    private static void closePlots() {
        PLOTS.values().forEach(plot -> plot.closed = true);
        PLOTS.clear();
    }

    private static Viewer viewer(ServerPlayer player) {
        return VIEWERS.computeIfAbsent(player.getUUID(), id -> new Viewer());
    }

    /**
     * Moves the player back to where they were and puts their game mode back. Says whether that
     * worked; if another mod refused the move, they're still editing.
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
     * Falling out of the bottom of the world kills a player even in creative, and they'd drop what they
     * carry into a plot that is emptied, so anyone editing who drops below the bottom of the edit
     * dimension goes back to where they arrived in their plot, well before the void can hurt them.
     */
    private static void catchFalling(MinecraftServer ticking, ServerLevel level) {
        int bottom = Levels.minY(level);
        for (Map.Entry<UUID, EditRecord> entry : List.copyOf(RECORDS.entrySet())) {
            ServerPlayer player = ticking.getPlayerList().getPlayer(entry.getKey());
            Plot plot = PLOTS.get(entry.getValue().structure());
            if (player == null || plot == null || Players.level(player) != level || player.getY() >= bottom) {
                continue;
            }
            BlockPos middle = plot.placed != null ? plot.placed.arrival() : EditPlots.middle(plot.index);
            player.resetFallDistance();
            Players.teleport(player, level, middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5, player.getYRot(), player.getXRot());
            if (player.getAbilities().mayfly) {
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
            }
        }
    }

    /** Puts the player's game mode back where they are, and forgets them. */
    private static void restore(ServerPlayer player) {
        EditRecord record = RECORDS.get(player.getUUID());
        if (record == null) {
            return;
        }
        record.restore(player);
        // Back in their own game mode: written to their own file before they leave ours, so a crash
        // between the two can't leave them saved in creative with nothing to send them back.
        ((PlayerListAccessor) Players.server(player).getPlayerList()).justenoughstructures$save(player);
        RECORDS.remove(player.getUUID());
        leavePlot(player.getUUID(), record);
        write();
        sendOutlines(player, List.of());
        sendVoids(player, Messages.EditVoids.NONE);
        sendBar(player, Messages.EditBar.NONE);
        VIEWERS.remove(player.getUUID());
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

    /**
     * Lays the structure out on another thread, the same way as its preview, with the plot's seed (the
     * preview's first, until it's rerolled), then places it in the plot on the server thread and brings everyone there beside it.
     */
    private static void startPlacing(MinecraftServer server, ResourceLocation structure, Plot plot) {
        long seed = plot.seed;
        LAYOUTS.execute(() -> {
            StructureCapture.ForEdit capture;
            try {
                capture = StructureCapture.captureForEdit(server, structure, seed, () -> plot.closed);
            } catch (Throwable e) {
                // Including other mods' errors, so the players inside are always told.
                JesLog.errorOnce("edit-layout:" + structure, "Laying out {} for the structure edit dimension failed", structure, e);
                capture = null;
            }
            StructureCapture.ForEdit done = capture;
            Servers.nextTick(server, () -> placeLaidOut(server, structure, plot, done));
        });
    }

    private static void placeLaidOut(MinecraftServer server, ResourceLocation structure, Plot plot, StructureCapture.ForEdit capture) {
        ServerLevel level = EditPlots.level(server);
        if (plot.closed || server != EditSessions.server || PLOTS.get(structure) != plot || level == null) {
            return;
        }
        if (capture == null || capture.layout() == null) {
            String why = capture == null || capture.result() == null ? "" : capture.result().error();
            tellPlot(server, plot, Component.translatableWithFallback(KEYS + "not_placed",
                    "%s couldn't be placed here: %s", structure.toString(), why));
            return;
        }
        lay(level, plot, PlacedStructure.in(plot.index, capture.layout(), gridTemplates(server, structure, capture.layout())));
    }

    /**
     * The templates for the grid beside a structure: every one its pools can place, as the loot index
     * found them, and every one this layout placed, which is all there is before the index is ready.
     */
    private static Map<ResourceLocation, StructureTemplate> gridTemplates(MinecraftServer server, ResourceLocation structure, EditLayout layout) {
        Map<ResourceLocation, StructureTemplate> templates = new TreeMap<>();
        for (EditLayout.Template template : layout.templates()) {
            templates.putIfAbsent(template.id(), template.template());
        }
        LoadedPieces.during(server, () -> {
            for (ResourceLocation id : LootIndexStore.templates(structure)) {
                if (!templates.containsKey(id)) {
                    server.getStructureManager().get(id).ifPresent(template -> templates.put(id, template));
                }
            }
            return null;
        });
        return templates;
    }

    /** Holds the chunks under {@code placed} and has it placed once they tick. */
    private static void lay(ServerLevel level, Plot plot, PlacedStructure placed) {
        EditPlots.hold(level, placed.area());
        plot.waiting = placed;
        plot.waited = 0;
    }

    /**
     * Places a plot's structure once its chunks tick their entities, or after {@link #WAIT_TICKS}. Until
     * then the level doesn't find the mobs in them, so the ones placed would count as changes and the
     * ones a player adds wouldn't.
     */
    private static void placeWhenTicking(MinecraftServer server, ServerLevel level, ResourceLocation structure, Plot plot) {
        PlacedStructure placed = plot.waiting;
        if (!EditPlots.entitiesTicking(level, placed.area()) && ++plot.waited < WAIT_TICKS) {
            return;
        }
        plot.waiting = null;
        long started = System.nanoTime();
        EditMobs.placing(() -> placed.place(level));
        placed.putSaved(level);
        long millis = (System.nanoTime() - started) / 1_000_000;
        placed.mobsSettled(level, false);
        plot.placed = placed;
        plot.recount = true;
        if (!plot.carried.isEmpty()) {
            int carried = placed.carry(level, plot.carried);
            JustEnoughStructures.LOGGER.info("Put {} of {} change(s) not saved back into {}'s new layout", carried, plot.carried.size(), structure);
            plot.carried = List.of();
        }
        JustEnoughStructures.LOGGER.info("Placed {} in structure edit plot {}: {} template piece(s), {} built by code, {} grid cell(s), {} left out of the grid, in {} ms",
                structure, plot.index, placed.pieces().size() - placed.grid().size(), placed.codeBuilt().size(), placed.grid().size(), placed.leftOut(), millis);
        for (UUID id : plot.players) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null && Players.level(player) == level) {
                toArrival(player, level, placed);
            }
        }
        tellPlot(server, plot, Component.translatableWithFallback(KEYS + "placed",
                "%s is placed. Its pieces are as their templates are, with structure voids where a piece leaves the ground as it is", structure.toString()));
        if (placed.leftOut() > 0) {
            tellPlot(server, plot, Component.translatableWithFallback(KEYS + "grid_left_out",
                    "%s pieces didn't fit in the grid and are left out", placed.leftOut()).withStyle(ChatFormatting.YELLOW));
        }
    }

    private static void toArrival(ServerPlayer player, ServerLevel level, PlacedStructure placed) {
        BlockPos arrival = placed.arrival();
        Players.teleport(player, level, arrival.getX() + 0.5, arrival.getY(), arrival.getZ() + 0.5, 0.0F, 20.0F);
        if (player.getAbilities().mayfly) {
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }
        sendOutlines(player, viewer(player).boxesHidden ? List.of() : placed.outlines());
        sendVoids(player, voids(player));
    }

    /** How the player has the structure voids. */
    public static Messages.EditVoids voids(ServerPlayer player) {
        Viewer viewer = viewer(player);
        return new Messages.EditVoids(!viewer.voidsHidden, viewer.voidsClickable);
    }

    private static void sendVoids(ServerPlayer player, Messages.EditVoids voids) {
        if (!player.hasDisconnected() && JesNetwork.canSend(player, JesNetwork.EDIT_VOIDS)) {
            FriendlyByteBuf buf = Blobs.buffer(Players.level(player).registryAccess());
            Messages.writeEditVoids(buf, voids);
            JesNetwork.send(player, JesNetwork.EDIT_VOIDS, buf);
        }
    }

    /** Shows the player the outlines of the plot's pieces, or with none, takes them away. */
    private static void sendOutlines(ServerPlayer player, List<Messages.EditBox> outlines) {
        if (!player.hasDisconnected() && JesNetwork.canSend(player, JesNetwork.EDIT_BOXES)) {
            FriendlyByteBuf buf = Blobs.buffer(Players.level(player).registryAccess());
            Messages.writeEditBoxes(buf, outlines);
            JesNetwork.send(player, JesNetwork.EDIT_BOXES, buf);
        }
    }

    /**
     * Keeps each chunk of a plot in use that had a block changed since the last tick loaded until the
     * plot is let go, so it's emptied then too: chunks further out are only emptied if they're loaded.
     */
    private static void holdChanged(ServerLevel level) {
        for (long chunk : EditCopies.chunks()) {
            int x = (int) chunk;
            int z = (int) (chunk >>> 32);
            if (PLOTS.values().stream().anyMatch(plot -> EditPlots.inPlot(plot.index, x, z))) {
                level.setChunkForced(x, z, true);
            }
        }
    }

    /**
     * Copies each block changed in a plot since it last ran into the other copies of its piece, oldest
     * first, until {@code most} blocks are written; the rest wait. Each tick runs it with {@link #COPY_WRITES},
     * and a command that counts or saves changes runs it to the end first, so it sees a change made
     * earlier in the same tick.
     */
    private static void copyChanges(ServerLevel level, int most) {
        long start = System.nanoTime();
        int taken = 0;
        int written = 0;
        while (written < most) {
            EditCopies.Noted noted = EditCopies.next();
            if (noted == null) {
                break;
            }
            taken++;
            for (Plot plot : PLOTS.values()) {
                if (plot.placed != null && plot.placed.area().isInside(noted.pos())) {
                    written += plot.placed.changed(level, noted.pos(), noted.byHand(), plot.jigsawsUnlocked);
                    plot.recount = true;
                    break;
                }
            }
        }
        if (taken > 0) {
            EditCopies.measured(taken, written, System.nanoTime() - start);
        }
    }

    /**
     * Brings the bar along the top up to date for everyone in a plot: the piece each is in, and when
     * {@code recount}, or after a save or another change to what's counted, how many changes a save would keep.
     */
    private static void updateBars(MinecraftServer server, ServerLevel level, boolean recount) {
        for (Map.Entry<ResourceLocation, Plot> entry : PLOTS.entrySet()) {
            Plot plot = entry.getValue();
            if (plot.placed != null && (recount || plot.recount)) {
                plot.unsaved = plot.placed.unsaved(level, plot.jigsawsUnlocked);
                plot.recount = false;
            }
            for (UUID id : plot.players) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player != null && Players.level(player) == level) {
                    sendBar(player, bar(entry.getKey(), plot, player));
                }
            }
        }
    }

    private static Messages.EditBar bar(ResourceLocation structure, Plot plot, ServerPlayer player) {
        PlacedStructure placed = plot.placed;
        if (placed == null) {
            return new Messages.EditBar(structure, plot.seed, -1, null, 0, false);
        }
        BlockPos at = player.blockPosition();
        PlacedStructure.Piece piece = placed.pieceAt(at);
        return piece != null
                ? new Messages.EditBar(structure, plot.seed, plot.unsaved, piece.template().id(), placed.colour(piece), false)
                : new Messages.EditBar(structure, plot.seed, plot.unsaved, null, 0, placed.inCodeBuilt(at));
    }

    /** Sends the player what the bar shows, unless it's what they were sent last. */
    private static void sendBar(ServerPlayer player, Messages.EditBar bar) {
        Viewer viewer = viewer(player);
        if (bar.equals(viewer.lastBar) || player.hasDisconnected() || !JesNetwork.canSend(player, JesNetwork.EDIT_BAR)) {
            return;
        }
        FriendlyByteBuf buf = Blobs.buffer(Players.level(player).registryAccess());
        Messages.writeEditBar(buf, bar);
        JesNetwork.send(player, JesNetwork.EDIT_BAR, buf);
        viewer.lastBar = bar;
    }

    private static void tellPlot(MinecraftServer server, Plot plot, Component message) {
        for (UUID id : plot.players) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                player.sendSystemMessage(message);
            }
        }
    }

    /** The structure placed in a plot whose area holds {@code pos}, or null if none does. */
    public static PlacedStructure placedAt(BlockPos pos) {
        for (Plot plot : PLOTS.values()) {
            if (plot.placed != null && plot.placed.area().isInside(pos)) {
                return plot.placed;
            }
        }
        return null;
    }

    /** The structure placed in the plot of a structure being edited, or null if none is yet. For tests and the commands. */
    public static PlacedStructure placed(ResourceLocation structure) {
        Plot plot = PLOTS.get(structure);
        return plot == null ? null : plot.placed;
    }

    private static void closeIfEmpty(ServerLevel level, ResourceLocation structure, Plot plot) {
        if (plot.players.isEmpty() && PLOTS.get(structure) == plot) {
            plot.closed = true;
            PLOTS.remove(structure);
            EditPlots.release(level, plot.index);
        }
    }

    private static boolean isInPlot(EditRecord record) {
        Plot plot = PLOTS.get(record.structure());
        return plot != null;
    }

    private static void stuck(ServerPlayer player) {
        Viewer viewer = viewer(player);
        if (!viewer.toldStuck) {
            viewer.toldStuck = true;
            player.sendSystemMessage(Component.translatableWithFallback(KEYS + "stuck",
                    "Another mod stopped you leaving the structure edit dimension. Where you were is kept until you can leave"));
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
        reset();
        server = current;
        CompoundTag file = read(current);
        if (file != null) {
            CompoundTag players = Nbt.compound(file, "players");
            for (String key : Nbt.keys(players)) {
                try {
                    RECORDS.put(UUID.fromString(key), EditRecord.load(Nbt.compound(players, key)));
                } catch (RuntimeException e) {
                    // Kept in the log, as the next write leaves it out.
                    JustEnoughStructures.LOGGER.error("Couldn't read where player {} was before editing a structure, in {}: {}",
                            key, file(current), Nbt.compound(players, key), e);
                }
            }
        }
        return file;
    }

    /** The file, or null when there's none, or it can't be read or is in another format, and then it's moved aside. */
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
            JustEnoughStructures.LOGGER.error("Couldn't read {}, where players were before editing structures", path, e);
            setAside(path);
            return null;
        }
        int format = Nbt.getInt(file, "format");
        if (format != FORMAT) {
            // Anyone it still has inside goes to the world spawn when they join.
            JustEnoughStructures.LOGGER.error("{}, where players were before editing structures, is in format {}, and this Just Enough Structures reads format {}",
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
            JustEnoughStructures.LOGGER.error("Moved it to {}, so what's in it is kept", aside.getFileName());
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
            JustEnoughStructures.LOGGER.error("Couldn't save {}, where players were before editing structures", path, e);
            return false;
        }
    }
}
