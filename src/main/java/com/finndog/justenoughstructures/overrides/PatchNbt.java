package com.finndog.justenoughstructures.overrides;

import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.datafixers.DSL;
import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.util.datafix.DataFixers;

/**
 * Data a patch file keeps for a block entity or a mob: written as SNBT, which keeps the kind of every
 * number where JSON numbers wouldn't, with the game's data version, in each entry, as one file can hold
 * entries saved by different versions. A newer game brings it up to date with the game's own fixers,
 * as it does for a template's file.
 */
final class PatchNbt {
    private PatchNbt() {
    }

    /** Puts {@code nbt} and the game's data version in {@code entry}. */
    static void write(JsonObject entry, CompoundTag nbt) {
        write(entry, "nbt", nbt);
    }

    /** As {@link #write(JsonObject, CompoundTag)}, under {@code key}. An entry has one data version for all it holds. */
    static void write(JsonObject entry, String key, CompoundTag nbt) {
        entry.addProperty(key, nbt.toString());
        entry.addProperty("data_version", dataVersion());
    }

    /** What brings data an older game saved up to date, given the version it was saved with. */
    interface Fixer {
        CompoundTag upToDate(CompoundTag nbt, int savedWith);
    }

    /** The data in {@code entry}, brought up to date by {@code fixer} when an older game saved it, or null if it has none. */
    static CompoundTag read(JsonObject entry, Fixer fixer) throws CommandSyntaxException {
        return read(entry, "nbt", fixer);
    }

    static CompoundTag read(JsonObject entry, String key, Fixer fixer) throws CommandSyntaxException {
        if (!entry.has(key)) {
            return null;
        }
        CompoundTag nbt = parse(entry.get(key).getAsString());
        if (!entry.has("data_version")) {
            return nbt;
        }
        int savedWith = entry.get("data_version").getAsInt();
        return savedWith >= dataVersion() ? nbt : fixer.upToDate(nbt, savedWith);
    }

    /**
     * {@code tag}, which names what it is under "id", run through the game's fixers for {@code type} from
     * {@code savedWith} to now. Throws, saying {@code failed}, when what comes out isn't a compound.
     */
    static CompoundTag fixed(DSL.TypeReference type, CompoundTag tag, int savedWith, String failed) {
        Tag fixed = DataFixers.getDataFixer().update(type, new Dynamic<>(NbtOps.INSTANCE, (Tag) tag), savedWith, dataVersion()).getValue();
        if (!(fixed instanceof CompoundTag out)) {
            throw new IllegalArgumentException(failed);
        }
        return out;
    }

    static int dataVersion() {
        //? if >=1.21.11 {
        /*return SharedConstants.getCurrentVersion().dataVersion().version();
        *///?} else {
        return SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        //?}
    }

    static CompoundTag parse(String snbt) throws CommandSyntaxException {
        //? if >=1.21.5 {
        /*return TagParser.parseCompoundFully(snbt);
        *///?} else {
        return TagParser.parseTag(snbt);
        //?}
    }
}
