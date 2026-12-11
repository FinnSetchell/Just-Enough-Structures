package com.finndog.justenoughstructures.network;

import static com.finndog.justenoughstructures.network.LootCodecs.readOdds;
import static com.finndog.justenoughstructures.network.LootCodecs.writeOdds;

import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
//? if >=1.21 {
/*import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ComponentSerialization;
*///?}

/**
 * The pieces every JES format is built from (items, text, lists, ids), and two formats kept on disk
 * only: the loot index's structure scan and saved odds.
 */
public final class Codecs {
    private static final int MAX_JSON = 1 << 20;

    private Codecs() {
    }

    // ------------------------------------------------------------------ items and text
    // From 1.20.5 these need the game's registries, which every buffer from Blobs carries.

    public static void writeItem(FriendlyByteBuf buf, ItemStack stack) {
        //? if >=1.21 {
        /*ItemStack.OPTIONAL_STREAM_CODEC.encode((RegistryFriendlyByteBuf) buf, stack);
        *///?} else {
        buf.writeItem(stack);
        //?}
    }

    public static ItemStack readItem(FriendlyByteBuf buf) {
        //? if >=1.21 {
        /*return ItemStack.OPTIONAL_STREAM_CODEC.decode((RegistryFriendlyByteBuf) buf);
        *///?} else {
        return buf.readItem();
        //?}
    }

    public static void writeComponent(FriendlyByteBuf buf, Component component) {
        //? if >=1.21 {
        /*ComponentSerialization.TRUSTED_STREAM_CODEC.encode((RegistryFriendlyByteBuf) buf, component);
        *///?} else {
        buf.writeComponent(component);
        //?}
    }

    public static Component readComponent(FriendlyByteBuf buf) {
        //? if >=1.21 {
        /*return ComponentSerialization.TRUSTED_STREAM_CODEC.decode((RegistryFriendlyByteBuf) buf);
        *///?} else {
        return buf.readComponent();
        //?}
    }

    static CompoundTag readAnySizeNbt(FriendlyByteBuf buf) {
        //? if >=1.21 {
        /*return (CompoundTag) buf.readNbt(NbtAccounter.unlimitedHeap());
        *///?} else {
        return buf.readAnySizeNbt();
        //?}
    }

    /**
     * Odds as they're kept on disk: as {@link LootCodecs#writeOdds} writes them, but with each item by name. A
     * packet's items go by number, which only holds within one world: Forge numbers a world's items as
     * they were when it was made, and from 1.21 a world's datapacks number its enchantments.
     */
    public static void writeSavedOdds(FriendlyByteBuf buf, LootOdds odds) {
        writeOdds(buf, odds, Codecs::writeSavedItem);
    }

    public static LootOdds readSavedOdds(FriendlyByteBuf buf) {
        return readOdds(buf, Codecs::readSavedItem);
    }

    /** An item and its data by name, as the game saves them, with the count apart, as from 1.21 the game saves no more than 99. */
    private static void writeSavedItem(FriendlyByteBuf buf, ItemStack stack) {
        buf.writeVarInt(stack.getCount());
        //? if >=1.21 {
        /*RegistryAccess registries = ((RegistryFriendlyByteBuf) buf).registryAccess();
        buf.writeNbt(ItemStack.OPTIONAL_CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), stack.copyWithCount(1)).getOrThrow());
        *///?} else {
        buf.writeNbt(stack.copyWithCount(1).save(new CompoundTag()));
        //?}
    }

    /** An item written by {@link #writeSavedItem}. One that isn't in the game, from a mod that's gone, say, throws. */
    private static ItemStack readSavedItem(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        CompoundTag tag = buf.readNbt();
        //? if >=1.21 {
        /*RegistryAccess registries = ((RegistryFriendlyByteBuf) buf).registryAccess();
        ItemStack stack = ItemStack.OPTIONAL_CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), tag).getOrThrow();
        *///?} else {
        ItemStack stack = ItemStack.of(tag);
        if (stack.isEmpty() && !tag.getString("id").equals("minecraft:air")) {
            throw new DecoderException("No item " + tag.getString("id"));
        }
        //?}
        return stack.copyWithCount(count);
    }

    /** The saved part of the loot index, the structure scan, for the server's disk cache. */
    public static void writeScan(FriendlyByteBuf buf, StructureScan scan) {
        writeIdMap(buf, scan.tables());
        writeIdMap(buf, scan.templates());
        buf.writeVarInt(scan.patches().size());
        scan.patches().forEach((template, patches) -> {
            buf.writeResourceLocation(template);
            buf.writeUtf(patches);
        });
        buf.writeVarInt(scan.retry().size());
        scan.retry().forEach(buf::writeResourceLocation);
        writeIdMap(buf, scan.placed());
        buf.writeVarInt(scan.rolled().size());
        scan.rolled().forEach((table, rolled) -> {
            buf.writeResourceLocation(table);
            buf.writeUtf(rolled.hash());
            buf.writeVarInt(rolled.items().size());
            rolled.items().forEach(buf::writeResourceLocation);
        });
        buf.writeUtf(scan.rolledUnder());
        buf.writeVarInt(scan.parts().size());
        scan.parts().forEach((structure, parts) -> {
            buf.writeResourceLocation(structure);
            buf.writeVarInt(parts.size());
            parts.forEach((part, hash) -> {
                buf.writeUtf(part);
                buf.writeUtf(hash);
            });
        });
    }

    public static StructureScan readScan(FriendlyByteBuf buf) {
        Map<ResourceLocation, Set<ResourceLocation>> tables = readIdMap(buf);
        Map<ResourceLocation, Set<ResourceLocation>> templates = readIdMap(buf);
        int count = buf.readVarInt();
        Map<ResourceLocation, String> patches = new TreeMap<>();
        for (int i = 0; i < count; i++) {
            patches.put(buf.readResourceLocation(), buf.readUtf());
        }
        int retrying = buf.readVarInt();
        Set<ResourceLocation> retry = new TreeSet<>();
        for (int i = 0; i < retrying; i++) {
            retry.add(buf.readResourceLocation());
        }
        Map<ResourceLocation, Set<ResourceLocation>> placed = readIdMap(buf);
        int rolledCount = buf.readVarInt();
        Map<ResourceLocation, StructureScan.Rolled> rolled = new TreeMap<>();
        for (int i = 0; i < rolledCount; i++) {
            ResourceLocation table = buf.readResourceLocation();
            String hash = buf.readUtf();
            int size = buf.readVarInt();
            Set<ResourceLocation> items = new TreeSet<>();
            for (int v = 0; v < size; v++) {
                items.add(buf.readResourceLocation());
            }
            rolled.put(table, new StructureScan.Rolled(hash, items));
        }
        String rolledUnder = buf.readUtf();
        int structures = buf.readVarInt();
        Map<ResourceLocation, Map<String, String>> parts = new TreeMap<>();
        for (int i = 0; i < structures; i++) {
            ResourceLocation structure = buf.readResourceLocation();
            int partCount = buf.readVarInt();
            Map<String, String> of = new TreeMap<>();
            for (int p = 0; p < partCount; p++) {
                of.put(buf.readUtf(), buf.readUtf());
            }
            parts.put(structure, of);
        }
        return new StructureScan(tables, templates, patches, retry, placed, rolled, rolledUnder, parts);
    }

    static void writeIdMap(FriendlyByteBuf buf, Map<ResourceLocation, Set<ResourceLocation>> map) {
        buf.writeVarInt(map.size());
        for (Map.Entry<ResourceLocation, Set<ResourceLocation>> e : map.entrySet()) {
            buf.writeResourceLocation(e.getKey());
            buf.writeVarInt(e.getValue().size());
            e.getValue().forEach(buf::writeResourceLocation);
        }
    }

    static Map<ResourceLocation, Set<ResourceLocation>> readIdMap(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        Map<ResourceLocation, Set<ResourceLocation>> out = new TreeMap<>();
        for (int i = 0; i < count; i++) {
            ResourceLocation key = buf.readResourceLocation();
            int size = buf.readVarInt();
            Set<ResourceLocation> values = new TreeSet<>();
            for (int v = 0; v < size; v++) {
                values.add(buf.readResourceLocation());
            }
            out.put(key, values);
        }
        return out;
    }

    // ------------------------------------------------------------------ helpers

    // FriendlyByteBuf's list and map helpers are gone from 26.3. These write the same format: a
    // count, then each entry.
    static <T> void writeList(FriendlyByteBuf buf, Collection<T> list, BiConsumer<FriendlyByteBuf, T> writer) {
        buf.writeVarInt(list.size());
        for (T entry : list) {
            writer.accept(buf, entry);
        }
    }

    static <T> List<T> readList(FriendlyByteBuf buf, Function<FriendlyByteBuf, T> reader) {
        int count = buf.readVarInt();
        List<T> out = new ArrayList<>(Math.min(count, 1024));
        for (int i = 0; i < count; i++) {
            out.add(reader.apply(buf));
        }
        return out;
    }

    static <K, V> void writeMap(FriendlyByteBuf buf, Map<K, V> map, BiConsumer<FriendlyByteBuf, K> keys, BiConsumer<FriendlyByteBuf, V> values) {
        buf.writeVarInt(map.size());
        map.forEach((key, value) -> {
            keys.accept(buf, key);
            values.accept(buf, value);
        });
    }

    static <K, V> Map<K, V> readMap(FriendlyByteBuf buf, Function<FriendlyByteBuf, K> keys, Function<FriendlyByteBuf, V> values) {
        int count = buf.readVarInt();
        Map<K, V> out = new HashMap<>();
        for (int i = 0; i < count; i++) {
            K key = keys.apply(buf);
            out.put(key, values.apply(buf));
        }
        return out;
    }

    static void writeNullableId(FriendlyByteBuf buf, ResourceLocation id) {
        buf.writeBoolean(id != null);
        if (id != null) {
            buf.writeResourceLocation(id);
        }
    }

    static ResourceLocation readNullableId(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readResourceLocation() : null;
    }

    static void writeJson(FriendlyByteBuf buf, JsonObject json) {
        buf.writeBoolean(json != null);
        if (json != null) {
            buf.writeUtf(json.toString(), MAX_JSON);
        }
    }

    static JsonObject readJson(FriendlyByteBuf buf) {
        return buf.readBoolean() ? JsonParser.parseString(buf.readUtf(MAX_JSON)).getAsJsonObject() : null;
    }

    static List<CompoundTag> compounds(ListTag list) {
        List<CompoundTag> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            out.add(Nbt.compound(list, i));
        }
        return out;
    }
}
