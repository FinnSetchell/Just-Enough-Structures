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
import com.mojang.serialization.Dynamic;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.DataFixers;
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
    private static final PatchStore<Patch> STORE = new PatchStore<>("mobs.json", "mob", MobPatches::parse, MobPatches::toJson, null);
    /** How near, in blocks, a mob must stand to where a template has one to be taken for it. */
    public static final double NEAR = 0.5;

    /** A mob added to {@code template} at {@code at} with {@code nbt}, or taken out of it when {@code nbt} is null. */
    public record Patch(ResourceLocation template, BlockPos pos, ResourceLocation type, Vec3 at, CompoundTag nbt) implements PatchStore.Spot {
        public boolean added() {
            return nbt != null;
        }
    }

    /** A mob to add to a template, with its data, or to take out of it, with null data; {@code at} is where it stands in the template. */
    public record Edit(ResourceLocation type, Vec3 at, CompoundTag nbt) {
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
     * Saves changes to one template's mobs. Adding a mob takes back a saved taking-out of the same
     * mob, and taking one out takes back a saved adding, so the file holds only what differs from the
     * mod's own template. Each mob saved waits for a /reload in Pack tools, under where it was asked to stand.
     */
    public static Outcome save(ResourceLocation id, List<Edit> edits) {
        List<Patch> saved = new ArrayList<>(all().stream().filter(patch -> patch.template().equals(id)).toList());
        Set<BlockPos> taken = new HashSet<>();
        saved.forEach(patch -> taken.add(patch.pos()));
        List<BlockPos> takenBack = new ArrayList<>();
        List<Patch> patches = new ArrayList<>();
        for (Edit edit : edits) {
            Patch opposite = null;
            for (Patch patch : saved) {
                if (patch.added() != (edit.nbt() != null) && patch.type().equals(edit.type()) && patch.at().distanceToSqr(edit.at()) <= NEAR * NEAR) {
                    opposite = patch;
                    break;
                }
            }
            if (opposite != null) {
                saved.remove(opposite);
                takenBack.add(opposite.pos());
                continue;
            }
            BlockPos spot = BlockPos.containing(edit.at());
            while (!taken.add(spot)) {
                spot = spot.above();
            }
            patches.add(new Patch(id, spot, edit.type(), edit.at(), edit.nbt() == null ? null : edit.nbt().copy()));
        }
        Outcome outcome = new Outcome(true, Component.translatable("screen.justenoughstructures.mob.saved"));
        if (!patches.isEmpty()) {
            outcome = STORE.save(patches);
        }
        if (outcome.done() && !takenBack.isEmpty()) {
            outcome = STORE.remove(id, PatchStore.Spot.EVERY_PALETTE, takenBack);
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
        List<StructureTemplate.StructureEntityInfo> entities = ((StructureTemplateAccessor) template).justenoughstructures$entities();
        for (Patch patch : patches) {
            try {
                if (patch.added()) {
                    CompoundTag nbt = patch.nbt().copy();
                    nbt.putString("id", patch.type().toString());
                    entities.add(new StructureTemplate.StructureEntityInfo(patch.at(), BlockPos.containing(patch.at()), nbt));
                    continue;
                }
                int index = indexOf(entities, patch.type(), patch.at());
                if (index < 0) {
                    JesLog.warnOnce(skippedKey(patch), "Not taking the {} at {} out of {}: the template has no such mob there", patch.type(), patch.at(), id);
                } else {
                    entities.remove(index);
                }
            } catch (RuntimeException e) {
                JesLog.warnOnce(skippedKey(patch), "Couldn't change the mobs of {}", id, e);
            }
        }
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

    private static String skippedKey(Patch patch) {
        return "mob-patch:" + patch.template() + "@" + patch.pos().toShortString();
    }

    private static JsonObject toJson(Patch patch) {
        JsonObject entry = PatchFile.key(patch.template(), PatchStore.Spot.EVERY_PALETTE, patch.pos());
        entry.addProperty("type", patch.type().toString());
        JsonArray at = new JsonArray();
        at.add(patch.at().x);
        at.add(patch.at().y);
        at.add(patch.at().z);
        entry.add("at", at);
        if (patch.added()) {
            entry.addProperty("nbt", patch.nbt().toString());
            entry.addProperty("data_version", BlockPatches.dataVersion());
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
            CompoundTag nbt = null;
            if (entry.has("nbt")) {
                nbt = BlockPatches.parseNbt(entry.get("nbt").getAsString());
                if (entry.has("data_version")) {
                    nbt = upToDate(nbt, type, entry.get("data_version").getAsInt());
                }
            }
            return new Patch(template, pos, type, new Vec3(at.get(0).getAsDouble(), at.get(1).getAsDouble(), at.get(2).getAsDouble()), nbt);
        } catch (RuntimeException | CommandSyntaxException e) {
            // A mob from a mod that's gone, data that can't be brought up to date, or an entry broken by hand.
            JesLog.warnOnce("mob-patch-entry:" + element, "Skipping an entry in mobs.json, {}: {}", element, e.getMessage());
            return null;
        }
    }

    /** Mob data saved by an older game, brought up to date by the game's own fixers, as it does for a template's file. */
    private static CompoundTag upToDate(CompoundTag nbt, ResourceLocation type, int from) {
        int now = BlockPatches.dataVersion();
        if (from >= now) {
            return nbt;
        }
        CompoundTag tag = nbt.copy();
        tag.putString("id", type.toString());
        Tag fixed = DataFixers.getDataFixer().update(References.ENTITY, new Dynamic<>(NbtOps.INSTANCE, (Tag) tag), from, now).getValue();
        if (!(fixed instanceof CompoundTag out)) {
            throw new IllegalArgumentException("its data from an older game couldn't be brought up to date");
        }
        return out;
    }
}
