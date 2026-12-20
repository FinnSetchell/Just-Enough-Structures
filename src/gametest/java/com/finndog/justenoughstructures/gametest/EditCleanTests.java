package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Structures loaded into an edit plot and left alone for a while, has nothing unsaved: nothing
 * changes state as it's placed or as its chunks tick. Each one that does is named with the first few
 * spots that changed, what they hold and what their template has there.
 */
public final class EditCleanTests {
    /** How long a structure may take to be placed before it counts as stuck. */
    private static final int PLACE_TICKS = 1200;
    /** How long it's left alone once placed, for its chunks to tick. */
    private static final int SETTLE_TICKS = 40;
    /**
     * How often a structure is entered again when something else ends the edit before it's placed, like
     * Prominence's tutorial moving a player who has just joined out of the edit dimension.
     */
    private static final int ENTRIES = 3;

    /**
     * The structures the normal run loads, one for each way a placed structure was seen to change by
     * itself: pieces overlapping where a later one leaves a spot empty (the bastion), falling blocks over
     * the voids under a piece (the desert village's sand) and fluids flowing (the plains village's street
     * water). -Pedit_all loads every installed structure instead, for the release pass.
     */
    private static final List<ResourceLocation> COVERING = List.of(Ids.parse("bastion_remnant"), Ids.parse("village_desert"),
            Ids.parse("village_plains"));

    /** When the structure being waited for was entered, for -Djes.edit.place_seconds. */
    private static long startedWaiting;

    private EditCleanTests() {
    }

    public static void editEveryStructureStartsClean(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        java.util.Set<ResourceLocation> installed = helper.getLevel().getServer().registryAccess().registryOrThrow(Registries.STRUCTURE).keySet();
        List<ResourceLocation> structures = Boolean.getBoolean("jes.edit.all") ? new ArrayList<>(new TreeSet<>(installed))
                : COVERING.stream().filter(installed::contains).toList();
        // -Djes.edit.structures=a:b,c:d with -Pedit_all loads only those, to run some again.
        String only = System.getProperty("jes.edit.structures", "");
        if (Boolean.getBoolean("jes.edit.all") && !only.isEmpty()) {
            structures = java.util.Arrays.stream(only.split(",")).map(String::trim).map(Ids::parse).filter(installed::contains).toList();
        }
        if (structures.size() < COVERING.size() && !Boolean.getBoolean("jes.edit.all")) {
            ServerConfig.set(before);
            helper.fail("a structure the check needs isn't installed: " + COVERING);
            return;
        }
        List<String> changed = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        // -Djes.edit.from=N starts at the Nth structure (counted from 1), to finish a run that stopped.
        next(helper, player, structures, Math.max(0, Integer.getInteger("jes.edit.from", 1) - 1), changed, skipped, before);
    }

    private static void next(GameTestHelper helper, ServerPlayer player, List<ResourceLocation> structures, int index,
                             List<String> changed, List<String> skipped, ServerConfig.Settings before) {
        if (index >= structures.size()) {
            ServerConfig.set(before);
            com.finndog.justenoughstructures.JustEnoughStructures.LOGGER.info("In the test of every structure placed clean: {} structures, "
                    + "{} with changes, not placed: {}", structures.size(), changed.size(), skipped);
            if (!changed.isEmpty()) {
                helper.fail(changed.size() + " of " + structures.size() + " structures have unsaved changes right after placing: " + String.join(" || ", changed));
            } else if (!skipped.isEmpty() && !Boolean.getBoolean("jes.edit.all")) {
                // Every structure installed is only reported on; the ones the normal run picked must all be placed.
                helper.fail("not placed: " + skipped);
            } else {
                helper.succeed();
            }
            return;
        }
        enter(helper, player, structures, index, changed, skipped, before, 1);
    }

    private static void enter(GameTestHelper helper, ServerPlayer player, List<ResourceLocation> structures, int index,
                              List<String> changed, List<String> skipped, ServerConfig.Settings before, int entries) {
        ResourceLocation structure = structures.get(index);
        EditSessions.Result entered = EditSessions.enter(player, structure);
        if (!entered.done()) {
            skipped.add(structure + " (" + entered.message().getString() + ")");
            com.finndog.justenoughstructures.JustEnoughStructures.LOGGER.info("Edit-all {}/{}: {} not entered: {}", index + 1, structures.size(), structure, entered.message().getString());
            next(helper, player, structures, index + 1, changed, skipped, before);
            return;
        }
        if (index == 0 && entries == 1 && !Boolean.getBoolean("jes.edit.all")) {
            // As Prominence's tutorial does to a player who has just joined: moves them out of the edit dimension
            // before the first structure is placed, so the normal run checks that the structure is entered again.
            Players.teleport(player, helper.getLevel(), player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
        }
        waitPlaced(helper, player, structures, index, changed, skipped, before, 0, entries);
    }

    private static void waitPlaced(GameTestHelper helper, ServerPlayer player, List<ResourceLocation> structures, int index,
                                   List<String> changed, List<String> skipped, ServerConfig.Settings before, int waited, int entries) {
        ResourceLocation structure = structures.get(index);
        if (EditSessions.placed(structure) == null && !EditSessions.editing(player) && entries < ENTRIES) {
            // Something else ended the edit before the structure was placed, so its plot was emptied.
            com.finndog.justenoughstructures.JustEnoughStructures.LOGGER.info("Edit-all {}/{}: {} was left after {} ticks, with the player moved to {}; "
                    + "entering again", index + 1, structures.size(), structure, waited, Ids.of(Players.level(player).dimension()));
            enter(helper, player, structures, index, changed, skipped, before, entries + 1);
            return;
        }
        if (EditSessions.placed(structure) == null) {
            // -Djes.edit.place_seconds=N waits N seconds of real time instead: the test server ticks as fast as it can
            // while it waits, so 1200 ticks can be over in two seconds while a big structure is still being laid out.
            long seconds = Long.getLong("jes.edit.place_seconds", 0);
            if (waited == 0) {
                startedWaiting = System.nanoTime();
            }
            boolean waitedEnough = seconds > 0 ? System.nanoTime() - startedWaiting >= seconds * 1_000_000_000L : waited >= PLACE_TICKS;
            if (waitedEnough) {
                skipped.add(structure + " (not placed in " + waited + " ticks)");
                com.finndog.justenoughstructures.JustEnoughStructures.LOGGER.info("Edit-all {}/{}: {} not placed in {} ticks, {} s", index + 1, structures.size(), structure, waited,
                        (System.nanoTime() - startedWaiting) / 1_000_000_000L);
                EditSessions.leave(player);
                next(helper, player, structures, index + 1, changed, skipped, before);
            } else {
                helper.runAfterDelay(1, () -> waitPlaced(helper, player, structures, index, changed, skipped, before, waited + 1, entries));
            }
            return;
        }
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            PlacedStructure placed = EditSessions.placed(structure);
            if (placed != null) {
                ServerLevel level = EditPlots.level(helper.getLevel().getServer());
                List<PlacedStructure.Change> unsaved = placed.changes(level, false).inPieces();
                List<PlacedStructure.MobChange> mobs = placed.mobChanges(level);
                com.finndog.justenoughstructures.JustEnoughStructures.LOGGER.info("Edit-all {}/{}: {} placed after {} ticks, {} pieces, top bar {}, "
                        + "{} block changes, {} mob changes", index + 1, structures.size(), structure, waited, placed.pieces().size(),
                        placed.unsaved(level, false), unsaved.size(), mobs.size());
                if (!unsaved.isEmpty() || !mobs.isEmpty()) {
                    changed.add(structure + ": " + unsaved.size() + " unsaved, " + named(level, unsaved) + (mobs.isEmpty() ? "" : "; " + mobs.size() + " mobs changed"));
                    com.finndog.justenoughstructures.JustEnoughStructures.LOGGER.info("Edit-all changes in {}: {}", structure, detail(level, unsaved, mobs));
                }
            }
            EditSessions.leave(player);
            next(helper, player, structures, index + 1, changed, skipped, before);
        });
    }

    /** Up to 40 changed spots, with their data and the template's, and every mob change, for the -Pedit_all log. */
    static String detail(ServerLevel level, List<PlacedStructure.Change> unsaved, List<PlacedStructure.MobChange> mobs) {
        List<String> out = new ArrayList<>();
        for (PlacedStructure.Change change : unsaved.subList(0, Math.min(40, unsaved.size()))) {
            StructureTemplate.StructureBlockInfo template = null;
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(change.piece())) {
                if (info.pos().equals(change.local())) {
                    template = info;
                }
            }
            out.add("[block " + change.piece().template().id() + " #" + change.piece().palette() + " local " + change.local().toShortString()
                    + " world " + change.world().toShortString() + " holds " + level.getBlockState(change.world()) + " data " + change.nbt()
                    + " | template " + (template == null ? "a void" : template.state() + " data " + template.nbt()) + "]");
        }
        for (PlacedStructure.MobChange mob : mobs) {
            out.add("[mob " + (mob.added() ? "added " : "gone ") + mob.type() + " in " + mob.piece().template().id() + " #" + mob.piece().palette()
                    + " at " + mob.local() + " data " + mob.nbt() + "]");
        }
        // Every changed spot, by what it holds and what its template has: how many, and at which heights.
        java.util.Map<Object, java.util.Map<net.minecraft.core.BlockPos, StructureTemplate.StructureBlockInfo>> byPiece = new java.util.IdentityHashMap<>();
        java.util.Map<String, int[]> kinds = new java.util.TreeMap<>();
        for (PlacedStructure.Change change : unsaved) {
            StructureTemplate.StructureBlockInfo template = byPiece.computeIfAbsent(change.piece(), piece -> {
                java.util.Map<net.minecraft.core.BlockPos, StructureTemplate.StructureBlockInfo> map = new java.util.HashMap<>();
                PlacedStructure.blocks(change.piece()).forEach(info -> map.put(info.pos(), info));
                return map;
            }).get(change.local());
            String kind = level.getBlockState(change.world()).getBlock() + " <- " + (template == null ? "a void" : template.state().getBlock());
            int[] tally = kinds.computeIfAbsent(kind, key -> new int[]{0, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE});
            tally[0]++;
            tally[1] = Math.min(tally[1], change.world().getY());
            tally[2] = Math.max(tally[2], change.world().getY());
            tally[3] = Math.min(tally[3], change.local().getY());
            tally[4] = Math.max(tally[4], change.local().getY());
        }
        kinds.forEach((kind, t) -> out.add("[tally " + kind + ": " + t[0] + " at world y " + t[1] + ".." + t[2] + ", local y " + t[3] + ".." + t[4] + "]"));
        return String.join(" ", out);
    }

    /** The first few changed spots: where, in which template, what's there and what the template has. */
    static String named(ServerLevel level, List<PlacedStructure.Change> unsaved) {
        List<String> named = new ArrayList<>();
        for (PlacedStructure.Change change : unsaved.subList(0, Math.min(3, unsaved.size()))) {
            BlockState expected = null;
            for (StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(change.piece())) {
                if (info.pos().equals(change.local())) {
                    expected = info.state();
                }
            }
            named.add(change.piece().template().id() + " " + change.local().toShortString() + " holds " + level.getBlockState(change.world())
                    + ", template " + (expected == null ? "a void" : expected));
        }
        return String.join("; ", named);
    }
}
