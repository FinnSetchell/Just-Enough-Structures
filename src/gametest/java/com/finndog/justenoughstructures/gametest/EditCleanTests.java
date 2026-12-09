package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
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
     * The structures the normal run loads, one for each way a placed structure was seen to change by
     * itself: pieces overlapping where a later one leaves a spot empty (the bastion), falling blocks over
     * the voids under a piece (the desert village's sand) and fluids flowing (the plains village's street
     * water). -Pedit_all loads every installed structure instead, for the release pass.
     */
    private static final List<ResourceLocation> COVERING = List.of(Ids.parse("bastion_remnant"), Ids.parse("village_desert"),
            Ids.parse("village_plains"));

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
        if (structures.size() < COVERING.size() && !Boolean.getBoolean("jes.edit.all")) {
            ServerConfig.set(before);
            helper.fail("a structure the check needs isn't installed: " + COVERING);
            return;
        }
        List<String> changed = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        next(helper, player, structures, 0, changed, skipped, before);
    }

    private static void next(GameTestHelper helper, ServerPlayer player, List<ResourceLocation> structures, int index,
                             List<String> changed, List<String> skipped, ServerConfig.Settings before) {
        if (index >= structures.size()) {
            ServerConfig.set(before);
            com.finndog.justenoughstructures.JustEnoughStructures.LOGGER.info("In the test of every structure placed clean: {} structures, "
                    + "{} with changes, not placed: {}", structures.size(), changed.size(), skipped);
            if (changed.isEmpty()) {
                helper.succeed();
            } else {
                helper.fail(changed.size() + " of " + structures.size() + " structures have unsaved changes right after placing: " + String.join(" || ", changed));
            }
            return;
        }
        ResourceLocation structure = structures.get(index);
        EditSessions.Result entered = EditSessions.enter(player, structure);
        if (!entered.done()) {
            skipped.add(structure + " (" + entered.message().getString() + ")");
            next(helper, player, structures, index + 1, changed, skipped, before);
            return;
        }
        waitPlaced(helper, player, structures, index, changed, skipped, before, 0);
    }

    private static void waitPlaced(GameTestHelper helper, ServerPlayer player, List<ResourceLocation> structures, int index,
                                   List<String> changed, List<String> skipped, ServerConfig.Settings before, int waited) {
        ResourceLocation structure = structures.get(index);
        if (EditSessions.placed(structure) == null) {
            if (waited >= PLACE_TICKS) {
                skipped.add(structure + " (not placed in " + PLACE_TICKS + " ticks)");
                EditSessions.leave(player);
                next(helper, player, structures, index + 1, changed, skipped, before);
            } else {
                helper.runAfterDelay(1, () -> waitPlaced(helper, player, structures, index, changed, skipped, before, waited + 1));
            }
            return;
        }
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            PlacedStructure placed = EditSessions.placed(structure);
            if (placed != null) {
                ServerLevel level = EditPlots.level(helper.getLevel().getServer());
                List<PlacedStructure.Change> unsaved = placed.changes(level, false).inPieces();
                if (!unsaved.isEmpty()) {
                    changed.add(structure + ": " + unsaved.size() + " unsaved, " + named(level, unsaved));
                }
            }
            EditSessions.leave(player);
            next(helper, player, structures, index + 1, changed, skipped, before);
        });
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
