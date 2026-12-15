package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/**
 * What Pack tools' choices after an update do to the saved changes that no longer fit. Mine saves the
 * change again against what the piece has there now, so it fits; The mod's stops making it. Either way
 * the change as it was goes to its file's removed list, so it can be found and put back by hand.
 */
public final class Choices {
    /** Keep the change, made again over the mod's version, or let the mod's version be. */
    public enum Choice {
        MINE, MODS
    }

    /** A choice for one change that doesn't fit, named as its {@link Misfits.Misfit} names it. */
    public record Pick(Misfits.Kind kind, ResourceLocation template, int palette, BlockPos pos, Choice choice) {
    }

    private Choices() {
    }

    /**
     * Whether Mine can be chosen for a change that doesn't fit for this reason: only where the piece still
     * has a block of that kind there to make it over. Elsewhere there's nothing to keep it against.
     */
    public static boolean canKeep(Misfits.Reason reason) {
        return reason == Misfits.Reason.OTHER_BLOCK || reason == Misfits.Reason.OTHER_DATA || reason == Misfits.Reason.CHANGED;
    }

    /**
     * Carries out the picks, each against the change as it doesn't fit now: a pick for a change that fits
     * again, or was changed or undone since, is left out. They apply from the next /reload. Returns how
     * many were carried out, and the first problem, if any.
     */
    public static Result apply(StructureTemplateManager templates, List<Pick> picks) {
        Map<Spot, Misfits.Misfit> misfits = new HashMap<>();
        for (Misfits.Misfit misfit : Misfits.check(templates)) {
            misfits.putIfAbsent(new Spot(misfit.kind(), misfit.template(), misfit.palette(), misfit.pos()), misfit);
        }
        // One choice for each change, the last made: two for one would undo each other.
        Map<Spot, Choice> chosen = new LinkedHashMap<>();
        for (Pick pick : picks) {
            Spot spot = new Spot(pick.kind(), pick.template(), pick.palette(), pick.pos());
            if (misfits.containsKey(spot)) {
                chosen.remove(spot);
                chosen.put(spot, pick.choice());
            }
        }
        int done = 0;
        Component problem = null;
        for (Map.Entry<Spot, Choice> pick : chosen.entrySet()) {
            Misfits.Misfit misfit = misfits.get(pick.getKey());
            Choice choice = pick.getValue();
            if (choice == Choice.MINE && !canKeep(misfit.reason())) {
                continue;
            }
            Outcome outcome = choice == Choice.MINE ? keep(templates, misfit) : TemplatePatches.store(misfit.kind())
                    .remove(misfit.template(), misfit.palette(), List.of(misfit.pos()));
            if (outcome.done()) {
                done++;
            } else if (problem == null) {
                problem = outcome.message();
            }
        }
        return new Result(done, problem);
    }

    /** What a pick and a misfit name a change by. */
    private record Spot(Misfits.Kind kind, ResourceLocation template, int palette, BlockPos pos) {
    }

    /** How many picks were carried out, and the first problem, or null. */
    public record Result(int done, Component problem) {
    }

    /**
     * Saves a change again against what the piece has at its spot now. The change as it was goes to the
     * removed list in the same write, so a save that fails leaves it as it was.
     */
    private static Outcome keep(StructureTemplateManager templates, Misfits.Misfit misfit) {
        return switch (misfit.kind()) {
            case BLOCK -> {
                BlockPatches.Patch patch = BlockPatches.STORE.find(misfit.template(), misfit.palette(), misfit.pos());
                yield patch == null ? refused("block.none") : BlockPatches.keepOver(templates, patch);
            }
            case CONTAINER -> {
                ContainerPatches.Patch patch = ContainerPatches.STORE.find(misfit.template(), misfit.pos());
                if (patch == null) {
                    yield refused("container.none");
                }
                yield !ServerConfig.get().containerChanges() ? refused("container.turned_off")
                        : ContainerPatches.STORE.replace(new ContainerPatches.Patch(patch.template(), patch.pos(), patch.block(), afterBlock(misfit.now()), patch.table()));
            }
            case SPAWNER -> {
                SpawnerPatches.Patch patch = SpawnerPatches.STORE.find(misfit.template(), misfit.pos());
                if (patch == null) {
                    yield refused("spawner.none");
                }
                yield !ServerConfig.get().containerChanges() ? refused("spawner.turned_off")
                        : SpawnerPatches.STORE.replace(new SpawnerPatches.Patch(patch.template(), patch.pos(), patch.block(), afterBlock(misfit.now()),
                                patch.others(), patch.mob(), patch.to()));
            }
            // A mob taken out that the piece hasn't got has nothing to be kept against.
            case MOB -> refused("mob.none");
        };
    }

    private static Outcome refused(String key) {
        return new Outcome(false, Component.translatable("screen.justenoughstructures." + key));
    }

    /** What a container's or spawner's misfit says the piece has now, after its block: "minecraft:chest minecraft:chests/x" gives the table. */
    private static String afterBlock(String now) {
        int space = now.indexOf(' ');
        return space < 0 ? "" : now.substring(space + 1);
    }
}
