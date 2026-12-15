package com.finndog.justenoughstructures.overrides;

import java.util.List;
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
        List<Misfits.Misfit> misfits = Misfits.check(templates);
        int done = 0;
        Component problem = null;
        for (Pick pick : picks) {
            Misfits.Misfit misfit = misfits.stream().filter(found -> found.kind() == pick.kind() && found.template().equals(pick.template())
                    && found.palette() == pick.palette() && found.pos().equals(pick.pos())).findFirst().orElse(null);
            if (misfit == null || pick.choice() == Choice.MINE && !canKeep(misfit.reason())) {
                continue;
            }
            Outcome outcome = pick.choice() == Choice.MINE ? keep(templates, misfit) : TemplatePatches.store(misfit.kind())
                    .remove(misfit.template(), misfit.palette(), List.of(misfit.pos()));
            if (outcome.done()) {
                done++;
            } else if (problem == null) {
                problem = outcome.message();
            }
        }
        return new Result(done, problem);
    }

    /** How many picks were carried out, and the first problem, or null. */
    public record Result(int done, Component problem) {
    }

    /** Saves a change again against what the piece has at its spot now, the old one going to the removed list first. */
    private static Outcome keep(StructureTemplateManager templates, Misfits.Misfit misfit) {
        return switch (misfit.kind()) {
            case BLOCK -> {
                BlockPatches.Patch patch = BlockPatches.STORE.find(misfit.template(), misfit.palette(), misfit.pos());
                if (patch == null) {
                    yield new Outcome(false, Component.translatable("screen.justenoughstructures.block.none"));
                }
                Outcome removed = BlockPatches.STORE.remove(misfit.template(), misfit.palette(), List.of(misfit.pos()));
                // Saved over the loaded piece, which has the mod's block there, as the change didn't fit it.
                yield removed.done() ? BlockPatches.save(templates, misfit.template(), misfit.palette(),
                        List.of(new BlockPatches.Edit(misfit.pos(), patch.block(), patch.nbt()))) : removed;
            }
            case CONTAINER -> {
                ContainerPatches.Patch patch = ContainerPatches.STORE.find(misfit.template(), misfit.pos());
                if (patch == null) {
                    yield new Outcome(false, Component.translatable("screen.justenoughstructures.container.none"));
                }
                Outcome removed = ContainerPatches.STORE.remove(misfit.template(), misfit.pos());
                yield removed.done() ? ContainerPatches.STORE.save(new ContainerPatches.Patch(patch.template(), patch.pos(), patch.block(),
                        afterBlock(misfit.now()), patch.table())) : removed;
            }
            case SPAWNER -> {
                SpawnerPatches.Patch patch = SpawnerPatches.STORE.find(misfit.template(), misfit.pos());
                if (patch == null) {
                    yield new Outcome(false, Component.translatable("screen.justenoughstructures.spawner.none"));
                }
                Outcome removed = SpawnerPatches.STORE.remove(misfit.template(), misfit.pos());
                yield removed.done() ? SpawnerPatches.STORE.save(new SpawnerPatches.Patch(patch.template(), patch.pos(), patch.block(),
                        afterBlock(misfit.now()), patch.others(), patch.mob(), patch.to())) : removed;
            }
            // A mob taken out that the piece hasn't got has nothing to be kept against.
            case MOB -> new Outcome(false, Component.translatable("screen.justenoughstructures.mob.none"));
        };
    }

    /** What a container's or spawner's misfit says the piece has now, after its block: "minecraft:chest minecraft:chests/x" gives the table. */
    private static String afterBlock(String now) {
        int space = now.indexOf(' ');
        return space < 0 ? "" : now.substring(space + 1);
    }
}
