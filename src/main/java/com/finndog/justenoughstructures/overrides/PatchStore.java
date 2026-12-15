package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Stores one kind of patch (containers, spawners or blocks) in its file. The file is read once, then again
 * whenever it changes. Patches are saved and removed by spot. A patch undone or replaced is
 * remembered until the next /reload, since templates loaded before then may still have it.
 */
final class PatchStore<P extends PatchStore.Spot> {
    /** What every patch names: its template, its spot in it, and the palette it's for, or {@link TemplateSpot#EVERY_PALETTE}. */
    interface Spot {
        ResourceLocation template();

        BlockPos pos();

        default int palette() {
            return TemplateSpot.EVERY_PALETTE;
        }

        default TemplateSpot spot() {
            return new TemplateSpot(template(), palette(), pos());
        }

        /** What the piece had at the spot when the change was made, as {@link Misfits.Misfit#made} gives it. */
        String against();
    }

    private final PatchFile file;
    final Misfits.Kind kind;
    /** "container", "spawner", "block" or "mob", for the log and the lang file. */
    private final String name;
    private final Function<JsonElement, P> parse;
    private final Function<P, JsonObject> toJson;
    /** What Pack tools lists a changed spot under while it waits for a /reload; null for a kind whose saves note that themselves. */
    private final Function<TemplateSpot, String> waitingKey;
    private volatile Map<ResourceLocation, List<P>> byTemplate;
    /**
     * Patches undone or replaced since the last /reload, by template, palette and spot, oldest first.
     * Loaded templates may have any one of them, so callers check which against the template.
     */
    private final Map<TemplateSpot, List<P>> undone = new ConcurrentHashMap<>();

    /**
     * {@code parse} returns null for an invalid entry, which is then skipped. Each spot saved or taken
     * back is noted as waiting for a /reload under {@code waitingKey}, unless that's null.
     */
    PatchStore(String fileName, Misfits.Kind kind, Function<JsonElement, P> parse, Function<P, JsonObject> toJson, Function<TemplateSpot, String> waitingKey) {
        if (!TemplatePatches.fileNames().contains(fileName)) {
            throw new IllegalArgumentException(fileName + " isn't one of TemplatePatches' files, so changes to it wouldn't refresh pictures");
        }
        this.file = new PatchFile(fileName);
        this.kind = kind;
        this.name = kind.id();
        this.parse = parse;
        this.toJson = toJson;
        this.waitingKey = waitingKey;
    }

    /**
     * The patches in use by template, or none while structure changes are turned off in the server's
     * settings; a change to that setting is only used from the next /reload.
     */
    Map<ResourceLocation, List<P>> patches() {
        if (!PackToolsServer.containerChangesInUse()) {
            return Map.of();
        }
        Map<ResourceLocation, List<P>> loaded = byTemplate;
        if (loaded == null) {
            load();
            loaded = byTemplate;
        }
        return loaded;
    }

    /** A template's patches, for when it's just been loaded, or null for none. Never throws. */
    List<P> forTemplate(ResourceLocation id) {
        try {
            return patches().get(id);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Reads the patches again as the server starts or after a /reload. Every template loads again from
     * then on, so none still has an undone patch, and the undone ones are forgotten.
     */
    synchronized void reloaded() {
        undone.clear();
        load();
    }

    /** Reads the patches again. Templates loaded from then on use them; templates already loaded are only replaced on /reload. */
    synchronized void load() {
        Map<ResourceLocation, List<P>> out = new HashMap<>();
        try {
            for (JsonElement element : file.entries()) {
                P patch = parse.apply(element);
                if (patch != null) {
                    out.computeIfAbsent(patch.template(), id -> new ArrayList<>()).add(patch);
                }
            }
        } catch (IOException | RuntimeException e) {
            // Logged once per problem, since the file is read on every /reload.
            Path path = file.path();
            JesLog.warnOnce(name + "-patches:" + path + "|" + e.getMessage(), "Couldn't read the " + name + " patches in {}, leaving " + name + "s as they are: {}",
                    path, e.toString());
            JesLog.debug("Couldn't read the " + name + " patches in {}", path, e);
        }
        byTemplate = out;
    }

    /** Every patch saved, in the order they were saved, whether or not changes are in use. */
    synchronized List<P> all() {
        List<P> out = new ArrayList<>();
        try {
            for (JsonElement element : file.entries()) {
                P patch = parse.apply(element);
                if (patch != null) {
                    out.add(patch);
                }
            }
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't read the " + name + " patches in {}", file.path(), e);
        }
        return out;
    }

    P find(ResourceLocation template, BlockPos pos) {
        return find(template, TemplateSpot.EVERY_PALETTE, pos);
    }

    P find(ResourceLocation template, int palette, BlockPos pos) {
        for (P patch : patches().getOrDefault(template, List.of())) {
            if (patch.palette() == palette && patch.pos().equals(pos)) {
                return patch;
            }
        }
        return null;
    }

    /** Saves a patch, replacing any for the same spot. It applies from the next /reload. */
    Outcome save(P patch) {
        return save(List.of(patch));
    }

    /** Saves patches all at once, each replacing any for the same spot. They apply from the next /reload. */
    Outcome save(List<P> patches) {
        return save(patches, false);
    }

    /**
     * Saves a patch in place of the one at its spot, which moves to the file's removed list in the same
     * write, so it's never lost and never kept twice. It applies from the next /reload.
     */
    Outcome replace(P patch) {
        return save(List.of(patch), true);
    }

    private synchronized Outcome save(List<P> patches, boolean keepReplaced) {
        if (patches.isEmpty()) {
            return new Outcome(false, Component.translatable("screen.justenoughstructures." + name + ".nothing"));
        }
        Set<TemplateSpot> spots = new HashSet<>();
        patches.forEach(patch -> spots.add(patch.spot()));
        List<P> replaced = all().stream().filter(patch -> spots.contains(patch.spot())).toList();
        try {
            file.save(patches.stream().map(toJson).toList(), keepReplaced);
        } catch (IOException | RuntimeException e) {
            P first = patches.isEmpty() ? null : patches.get(0);
            Object where = first == null ? "" : first.pos();
            Object template = first == null ? "" : first.template();
            JustEnoughStructures.LOGGER.warn("Couldn't save the " + name + " patch for {} in {}: {}", where, template, e.toString());
            JesLog.debug("Couldn't save the " + name + " patch for {} in {}", where, template, e);
            return new Outcome(false, Component.translatable("screen.justenoughstructures.override.save_failed", String.valueOf(e.getMessage())));
        }
        replaced.forEach(this::displaced);
        load();
        patches.forEach(patch -> waiting(patch.spot()));
        return new Outcome(true, Component.translatable("screen.justenoughstructures." + name + ".saved"));
    }

    /** Stops patching a spot. The patch moves to the file's removed list instead of being deleted. */
    Outcome remove(ResourceLocation template, BlockPos pos) {
        return remove(template, TemplateSpot.EVERY_PALETTE, List.of(pos));
    }

    /**
     * Stops patching these spots of one palette of a template, or the patches made for every palette
     * for {@link TemplateSpot#EVERY_PALETTE}.
     */
    synchronized Outcome remove(ResourceLocation template, int palette, Collection<BlockPos> spots) {
        Set<TemplateSpot> wanted = new HashSet<>();
        spots.forEach(pos -> wanted.add(new TemplateSpot(template, palette, pos)));
        List<P> removing = new ArrayList<>();
        for (P patch : all()) {
            if (wanted.contains(patch.spot())) {
                removing.add(patch);
            }
        }
        try {
            if (!file.remove(wanted)) {
                return new Outcome(false, Component.translatable("screen.justenoughstructures." + name + ".none"));
            }
        } catch (IOException | RuntimeException e) {
            return new Outcome(false, Component.translatable("screen.justenoughstructures.override.save_failed", String.valueOf(e.getMessage())));
        }
        removing.forEach(this::displaced);
        load();
        wanted.forEach(this::waiting);
        return new Outcome(true, Component.translatable("screen.justenoughstructures." + name + ".removed"));
    }

    /** The last patch undone or replaced at a spot since the last /reload, or null. */
    P undone(ResourceLocation template, BlockPos pos) {
        List<P> list = undone(template, TemplateSpot.EVERY_PALETTE, pos);
        return list.isEmpty() ? null : list.get(list.size() - 1);
    }

    /** The last patch undone or replaced at each spot of one palette of a template since the last /reload. */
    List<P> undone(ResourceLocation template, int palette) {
        List<P> out = new ArrayList<>();
        undone.forEach((spot, list) -> {
            if (spot.template().equals(template) && spot.palette() == palette) {
                out.add(list.get(list.size() - 1));
            }
        });
        return out;
    }

    /** Every patch undone or replaced at a spot since the last /reload, oldest first. */
    List<P> undone(ResourceLocation template, int palette, BlockPos pos) {
        return undone.getOrDefault(new TemplateSpot(template, palette, pos), List.of());
    }

    /** Notes that {@code patch} doesn't fit {@code template}, which is loading; {@code now} is what the template has there. */
    void misfit(StructureTemplate template, P patch, String now, Misfits.Reason reason) {
        Misfits.found(template, kind, patch, now, reason);
    }

    private void waiting(TemplateSpot spot) {
        if (waitingKey != null) {
            PackToolsServer.waiting(waitingKey.apply(spot));
        }
    }

    private void displaced(P patch) {
        // A new list each time, so a reader on another thread never sees one half changed.
        undone.merge(patch.spot(), List.of(patch), (before, added) -> {
            List<P> out = new ArrayList<>(before);
            out.addAll(added);
            return List.copyOf(out);
        });
    }
}
