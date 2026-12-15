package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;

/**
 * Mobs added to a structure template or taken out of it, saved in mobs.json beside the block changes.
 * Each patch names the template, the mob's type and where it stands in the template; an added mob
 * carries its data too, saved with the game's data version and brought up to date by the game's own
 * fixers when a newer game reads it. Applied as the template loads, after its blocks, so every copy
 * placed from the next /reload has the change. A taken-out mob no longer in the template is skipped
 * and logged once. A patch is filed under the block the mob stands in, or the first free one above
 * it when another of the template's mob changes has that block.
 */
public final class MobPatches {
    static final PatchStore<Patch> STORE = new PatchStore<>(TemplatePatches.MOBS, Misfits.Kind.MOB, MobPatches::parse, MobPatches::toJson, null);
    /** The changes each loaded template was given as it loaded, for as long as it's in use. */
    private static final Map<StructureTemplate, List<Patch>> APPLIED = Collections.synchronizedMap(new WeakHashMap<>());
    /** How near, in blocks, a mob must stand to where a template has one to be taken for it. */
    public static final double NEAR = 0.5;

    /** A mob added to {@code template} at {@code at} with {@code nbt}, or taken out of it when {@code nbt} is null. */
    public record Patch(ResourceLocation template, BlockPos pos, ResourceLocation type, Vec3 at, CompoundTag nbt) implements PatchStore.Spot {
        public boolean added() {
            return nbt != null;
        }

        /** The mob's type and where it stood. */
        @Override
        public String against() {
            return type + " " + String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f", at.x, at.y, at.z);
        }
    }

    /**
     * A mob to add to a template, or to take out of it; {@code at} is where it stands in the template. One
     * taken out has the data it was added with, or null if it's the template's own.
     */
    public record Edit(ResourceLocation type, Vec3 at, CompoundTag nbt, boolean added) {
    }

    private MobPatches() {
    }

    public static void load() {
        STORE.load();
    }

    public static void reloaded() {
        STORE.reloaded();
    }

    public static List<Patch> all() {
        return STORE.all();
    }

    /**
     * Saves changes to one template's mobs. Taking out an added mob takes back the saved adding of it, so the file
     * doesn't hold both. Adding one never takes back a saved taking-out: what's added needn't be the
     * mob the mod's own template had there. Each mob saved waits for a /reload in Pack tools, under where it was asked to stand.
     */
    public static Outcome save(ResourceLocation id, List<Edit> edits) {
        List<Patch> saved = new ArrayList<>(all().stream().filter(patch -> patch.template().equals(id)).toList());
        Set<BlockPos> taken = new HashSet<>();
        saved.forEach(patch -> taken.add(patch.pos()));
        List<BlockPos> takenBack = new ArrayList<>();
        List<Patch> patches = new ArrayList<>();
        for (Edit edit : edits) {
            if (!edit.added() && edit.nbt() != null) {
                // Two of one type can stand together, so the one with the same data goes first. With none left, there's nothing to take out.
                saved.stream().filter(patch -> patch.added() && patch.type().equals(edit.type()) && patch.at().distanceToSqr(edit.at()) <= NEAR * NEAR)
                        .min(Comparator.<Patch, Boolean>comparing(patch -> !entity(patch).nbt.equals(withType(edit.nbt(), edit.type())))
                                .thenComparingDouble(patch -> patch.at().distanceToSqr(edit.at())))
                        .ifPresent(patch -> {
                            saved.remove(patch);
                            takenBack.add(patch.pos());
                        });
                continue;
            }
            BlockPos spot = BlockPos.containing(edit.at());
            while (!taken.add(spot)) {
                spot = spot.above();
            }
            patches.add(new Patch(id, spot, edit.type(), edit.at(), edit.added() ? edit.nbt().copy() : null));
        }
        Outcome outcome = new Outcome(true, Component.translatable("screen.justenoughstructures.mob.saved"));
        if (!patches.isEmpty()) {
            outcome = STORE.save(patches);
        }
        if (outcome.done() && !takenBack.isEmpty()) {
            outcome = STORE.remove(id, TemplateSpot.EVERY_PALETTE, takenBack);
        }
        if (outcome.done()) {
            for (Edit edit : edits) {
                PackToolsServer.waiting(PackToolsState.mobKey(id, edit.type(), edit.at().x(), edit.at().y(), edit.at().z()));
            }
        }
        return outcome;
    }

    /** Changes the mobs of a template that's just been loaded. */
    public static void apply(ResourceLocation id, StructureTemplate template) {
        List<Patch> patches = STORE.forTemplate(id);
        if (patches == null) {
            return;
        }
        APPLIED.put(template, patches);
        change(id, ((StructureTemplateAccessor) template).justenoughstructures$entities(), patches)
                .forEach(patch -> STORE.misfit(template, patch, "", Misfits.Reason.NO_MOB));
    }

    /**
     * The mobs {@code template} has from the next /reload: the ones it was loaded with, with the changes
     * saved since and without the ones taken back since. An edit plot places these, so a save shows
     * there before the /reload.
     */
    public static List<StructureTemplate.StructureEntityInfo> pending(ResourceLocation id, StructureTemplate template) {
        List<Patch> applied = APPLIED.getOrDefault(template, List.of());
        List<Patch> inUse = STORE.patches().getOrDefault(id, List.of());
        List<StructureTemplate.StructureEntityInfo> entities = new ArrayList<>(((StructureTemplateAccessor) template).justenoughstructures$entities());
        // Only an adding is ever taken back.
        for (Patch patch : applied) {
            if (patch.added() && !inUse.contains(patch)) {
                entities.stream().filter(info -> isFrom(patch, info)).findFirst().ifPresent(entities::remove);
            }
        }
        change(id, entities, inUse.stream().filter(patch -> !applied.contains(patch)).toList());
        return entities;
    }

    /**
     * Takes mobs out of {@code entities} and then adds others, in that order so that no added mob is taken for one of the template's own.
     * Returns the takings-out that found no such mob.
     */
    private static List<Patch> change(ResourceLocation id, List<StructureTemplate.StructureEntityInfo> entities, List<Patch> patches) {
        List<Patch> missed = new ArrayList<>();
        for (Patch patch : patches) {
            if (!patch.added()) {
                int index = indexOf(entities, patch.type(), patch.at());
                if (index < 0) {
                    JesLog.warnOnce("mob-patch:" + patch.template() + "@" + patch.pos().toShortString(),
                            "Not taking the {} at {} out of {}: the template has no such mob there", patch.type(), patch.at(), id);
                    missed.add(patch);
                } else {
                    entities.remove(index);
                }
            }
        }
        patches.stream().filter(Patch::added).map(MobPatches::entity).forEach(entities::add);
        return missed;
    }

    /** Whether a mob of the template {@code id}, as {@link #pending} gives them, is one added to it rather than its own. */
    public static boolean isAdded(ResourceLocation id, StructureTemplate.StructureEntityInfo mob) {
        return STORE.patches().getOrDefault(id, List.of()).stream().anyMatch(patch -> patch.added() && isFrom(patch, mob));
    }

    private static boolean isFrom(Patch patch, StructureTemplate.StructureEntityInfo mob) {
        StructureTemplate.StructureEntityInfo added = entity(patch);
        return mob.pos.equals(added.pos) && mob.nbt.equals(added.nbt);
    }

    /** An added mob as a template keeps one. */
    private static StructureTemplate.StructureEntityInfo entity(Patch patch) {
        return new StructureTemplate.StructureEntityInfo(patch.at(), BlockPos.containing(patch.at()), withType(patch.nbt(), patch.type()));
    }

    private static CompoundTag withType(CompoundTag nbt, ResourceLocation type) {
        CompoundTag tag = nbt.copy();
        tag.putString("id", type.toString());
        return tag;
    }

    /** Where in {@code entities} a mob of {@code type} stands at {@code at}, or -1. */
    public static int indexOf(List<StructureTemplate.StructureEntityInfo> entities, ResourceLocation type, Vec3 at) {
        for (int i = 0; i < entities.size(); i++) {
            StructureTemplate.StructureEntityInfo info = entities.get(i);
            if (type.toString().equals(Nbt.string(info.nbt, "id")) && info.pos.distanceToSqr(at) <= NEAR * NEAR) {
                return i;
            }
        }
        return -1;
    }

    private static JsonObject toJson(Patch patch) {
        JsonObject entry = PatchFile.key(patch.spot());
        entry.addProperty("type", patch.type().toString());
        JsonArray at = new JsonArray();
        at.add(patch.at().x);
        at.add(patch.at().y);
        at.add(patch.at().z);
        entry.add("at", at);
        if (patch.added()) {
            PatchNbt.write(entry, patch.nbt());
        }
        return entry;
    }

    private static Patch parse(JsonElement element) {
        try {
            JsonObject entry = element.getAsJsonObject();
            ResourceLocation template = ResourceLocation.tryParse(entry.get("template").getAsString());
            ResourceLocation type = ResourceLocation.tryParse(entry.get("type").getAsString());
            BlockPos pos = PatchFile.pos(entry);
            JsonArray at = entry.getAsJsonArray("at");
            if (template == null || type == null || pos == null || at == null || at.size() != 3) {
                throw new IllegalArgumentException("it doesn't name a template, a mob type, a spot and where the mob stands");
            }
            CompoundTag nbt = PatchNbt.read(entry, (saved, savedWith) -> upToDate(saved, type, savedWith));
            return new Patch(template, pos, type, new Vec3(at.get(0).getAsDouble(), at.get(1).getAsDouble(), at.get(2).getAsDouble()), nbt);
        } catch (RuntimeException | CommandSyntaxException e) {
            // A mob from a mod that's gone, data that can't be brought up to date, or an entry broken by hand.
            JesLog.warnOnce("mob-patch-entry:" + element, "Skipping an entry in mobs.json, {}: {}", element, e.getMessage());
            return null;
        }
    }

    /** Mob data saved by an older game, brought up to date. */
    private static CompoundTag upToDate(CompoundTag nbt, ResourceLocation type, int from) {
        return PatchNbt.fixed(References.ENTITY, withType(nbt, type), from, "its data from an older game couldn't be brought up to date");
    }
}
