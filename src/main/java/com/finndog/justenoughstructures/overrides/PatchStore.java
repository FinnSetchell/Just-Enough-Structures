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

/**
 * Stores one kind of patch (containers, spawners or blocks) in its file. The file is read once, then again
 * whenever it changes. Patches are saved and removed by spot. A patch undone or replaced is
 * remembered until the next /reload, since templates loaded before then may still have it.
 */
final class PatchStore<P extends PatchStore.Spot> {
    /** What every patch names: its template, its spot in it, and the palette it's for, or {@link #EVERY_PALETTE}. */
    interface Spot {
        /** The palette of a patch that's for the spot in every palette of its template, as container and spawner patches are. */
        int EVERY_PALETTE = -1;

        ResourceLocation template();

        BlockPos pos();

        default int palette() {
            return EVERY_PALETTE;
        }
    }

    /** What Pack tools lists a changed spot under while it waits for a /reload. */
    interface WaitingKey {
        String of(ResourceLocation template, int palette, BlockPos pos);
    }

    private final PatchFile file;
    /** "container", "spawner" or "block", for the log and the lang file. */
    private final String kind;
    private final Function<JsonElement, P> parse;
    private final Function<P, JsonObject> toJson;
    /** Null for a kind whose saves note what waits themselves. */
    private final WaitingKey waitingKey;
    private volatile Map<ResourceLocation, List<P>> byTemplate;
    /**
     * Patches undone or replaced since the last /reload, by template, palette and spot, oldest first.
     * Loaded templates may have any one of them, so callers check which against the template.
     */
    private final Map<List<Object>, List<P>> undone = new ConcurrentHashMap<>();

    /**
     * {@code parse} returns null for an invalid entry, which is then skipped. Each spot saved or taken
     * back is noted as waiting for a /reload under {@code waitingKey}, unless that's null.
     */
    PatchStore(String fileName, String kind, Function<JsonElement, P> parse, Function<P, JsonObject> toJson, WaitingKey waitingKey) {
        if (!LootOverrides.PATCH_FILES.contains(fileName)) {
            throw new IllegalArgumentException(fileName + " isn't in LootOverrides.PATCH_FILES, so changes to it wouldn't refresh pictures");
        }
        this.file = new PatchFile(fileName);
        this.kind = kind;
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
            JesLog.warnOnce(kind + "-patches:" + path + "|" + e.getMessage(), "Couldn't read the " + kind + " patches in {}, leaving " + kind + "s as they are: {}",
                    path, e.toString());
            JesLog.debug("Couldn't read the " + kind + " patches in {}", path, e);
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
            JesLog.debug("Couldn't read the " + kind + " patches in {}", file.path(), e);
        }
        return out;
    }

    P find(ResourceLocation template, BlockPos pos) {
        return find(template, Spot.EVERY_PALETTE, pos);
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
    synchronized Outcome save(List<P> patches) {
        if (patches.isEmpty()) {
            return new Outcome(false, Component.translatable("screen.justenoughstructures." + kind + ".nothing"));
        }
        Set<List<Object>> spots = new HashSet<>();
        patches.forEach(patch -> spots.add(spotOf(patch)));
        List<P> replaced = all().stream().filter(patch -> spots.contains(spotOf(patch))).toList();
        try {
            file.save(patches.stream().map(toJson).toList());
        } catch (IOException | RuntimeException e) {
            P first = patches.isEmpty() ? null : patches.get(0);
            Object where = first == null ? "" : first.pos();
            Object template = first == null ? "" : first.template();
            JustEnoughStructures.LOGGER.warn("Couldn't save the " + kind + " patch for {} in {}: {}", where, template, e.toString());
            JesLog.debug("Couldn't save the " + kind + " patch for {} in {}", where, template, e);
            return new Outcome(false, Component.translatable("screen.justenoughstructures.override.save_failed", String.valueOf(e.getMessage())));
        }
        replaced.forEach(this::displaced);
        load();
        patches.forEach(patch -> waiting(patch.template(), patch.palette(), patch.pos()));
        return new Outcome(true, Component.translatable("screen.justenoughstructures." + kind + ".saved"));
    }

    /** Stops patching a spot. The patch moves to the file's removed list instead of being deleted. */
    Outcome remove(ResourceLocation template, BlockPos pos) {
        return remove(template, Spot.EVERY_PALETTE, List.of(pos));
    }

    /**
     * Stops patching these spots of one palette of a template, or the patches made for every palette
     * for {@link Spot#EVERY_PALETTE}.
     */
    synchronized Outcome remove(ResourceLocation template, int palette, Collection<BlockPos> spots) {
        Set<BlockPos> wanted = new HashSet<>(spots);
        List<P> removing = new ArrayList<>();
        for (P patch : all()) {
            if (patch.template().equals(template) && patch.palette() == palette && wanted.contains(patch.pos())) {
                removing.add(patch);
            }
        }
        try {
            if (!file.remove(wanted.stream().map(pos -> PatchFile.key(template, palette, pos)).toList())) {
                return new Outcome(false, Component.translatable("screen.justenoughstructures." + kind + ".none"));
            }
        } catch (IOException | RuntimeException e) {
            return new Outcome(false, Component.translatable("screen.justenoughstructures.override.save_failed", String.valueOf(e.getMessage())));
        }
        removing.forEach(this::displaced);
        load();
        wanted.forEach(pos -> waiting(template, palette, pos));
        return new Outcome(true, Component.translatable("screen.justenoughstructures." + kind + ".removed"));
    }

    /** The last patch undone or replaced at a spot since the last /reload, or null. */
    P undone(ResourceLocation template, BlockPos pos) {
        List<P> list = undone(template, Spot.EVERY_PALETTE, pos);
        return list.isEmpty() ? null : list.get(list.size() - 1);
    }

    /** The last patch undone or replaced at each spot of one palette of a template since the last /reload. */
    List<P> undone(ResourceLocation template, int palette) {
        List<P> out = new ArrayList<>();
        undone.forEach((spot, list) -> {
            if (spot.get(0).equals(template) && spot.get(1).equals(palette)) {
                out.add(list.get(list.size() - 1));
            }
        });
        return out;
    }

    /** Every patch undone or replaced at a spot since the last /reload, oldest first. */
    List<P> undone(ResourceLocation template, int palette, BlockPos pos) {
        return undone.getOrDefault(List.of(template, palette, pos), List.of());
    }

    private void waiting(ResourceLocation template, int palette, BlockPos pos) {
        if (waitingKey != null) {
            PackToolsServer.waiting(waitingKey.of(template, palette, pos));
        }
    }

    private void displaced(P patch) {
        // A new list each time, so a reader on another thread never sees one half changed.
        undone.merge(spotOf(patch), List.of(patch), (before, added) -> {
            List<P> out = new ArrayList<>(before);
            out.addAll(added);
            return List.copyOf(out);
        });
    }

    private static List<Object> spotOf(Spot patch) {
        return List.of(patch.template(), patch.palette(), patch.pos());
    }
}
