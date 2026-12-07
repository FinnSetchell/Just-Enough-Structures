package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Stores one kind of patch (containers, spawners or blocks) in its file. The file is read once, then again
 * whenever it changes. Patches are saved and removed one spot at a time. An undone patch is
 * remembered until the next /reload, since templates loaded before then still have it.
 */
final class PatchStore<P extends PatchStore.Spot> {
    /** What every patch names: its template, its spot in it, and the palette it's for, or -1 for every palette. */
    interface Spot {
        ResourceLocation template();

        BlockPos pos();

        default int palette() {
            return -1;
        }
    }

    private final PatchFile file;
    /** "container", "spawner" or "block", for the log and the lang file. */
    private final String kind;
    private final Function<JsonElement, P> parse;
    private final Function<P, JsonObject> toJson;
    private volatile Map<ResourceLocation, List<P>> byTemplate;
    /** Patches undone, by template, palette and spot. */
    private final Map<List<Object>, P> undone = new ConcurrentHashMap<>();

    /** {@code parse} returns null for an invalid entry, which is then skipped. */
    PatchStore(String fileName, String kind, Function<JsonElement, P> parse, Function<P, JsonObject> toJson) {
        this.file = new PatchFile(fileName);
        this.kind = kind;
        this.parse = parse;
        this.toJson = toJson;
    }

    /** The patches in use by template, or none while changes to containers and spawners are turned off. */
    Map<ResourceLocation, List<P>> patches() {
        if (!ServerConfig.get().containerChanges()) {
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
        return find(template, -1, pos);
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
    Component save(P patch) {
        return save(List.of(patch));
    }

    /** Saves patches all at once, each replacing any for the same spot. They apply from the next /reload. */
    synchronized Component save(List<P> patches) {
        try {
            file.save(patches.stream().map(toJson).toList());
        } catch (IOException | RuntimeException e) {
            P first = patches.isEmpty() ? null : patches.get(0);
            Object where = first == null ? "" : first.pos();
            Object template = first == null ? "" : first.template();
            JustEnoughStructures.LOGGER.warn("Couldn't save the " + kind + " patch for {} in {}: {}", where, template, e.toString());
            JesLog.debug("Couldn't save the " + kind + " patch for {} in {}", where, template, e);
            return Component.translatable("screen.justenoughstructures.override.save_failed", String.valueOf(e.getMessage()));
        }
        load();
        return Component.translatable("screen.justenoughstructures." + kind + ".saved");
    }

    /** Stops patching a spot. The patch moves to the file's removed list instead of being deleted. */
    Component remove(ResourceLocation template, BlockPos pos) {
        return remove(template, -1, List.of(pos));
    }

    /** Stops patching these spots of one palette of a template, or of every palette for -1. */
    synchronized Component remove(ResourceLocation template, int palette, Collection<BlockPos> spots) {
        List<P> removing = new ArrayList<>();
        for (P patch : all()) {
            if (patch.template().equals(template) && patch.palette() == palette && spots.contains(patch.pos())) {
                removing.add(patch);
            }
        }
        try {
            if (!file.remove(spots.stream().map(pos -> PatchFile.key(template, palette, pos)).toList())) {
                return Component.translatable("screen.justenoughstructures." + kind + ".none");
            }
        } catch (IOException | RuntimeException e) {
            return Component.translatable("screen.justenoughstructures.override.save_failed", String.valueOf(e.getMessage()));
        }
        for (P patch : removing) {
            undone.put(List.of(template, palette, patch.pos()), patch);
        }
        load();
        return Component.translatable("screen.justenoughstructures." + kind + ".removed");
    }

    /** The patch undone at a spot since the last /reload, or null. */
    P undone(ResourceLocation template, BlockPos pos) {
        return undone(template, -1, pos);
    }

    P undone(ResourceLocation template, int palette, BlockPos pos) {
        return undone.get(List.of(template, palette, pos));
    }
}
