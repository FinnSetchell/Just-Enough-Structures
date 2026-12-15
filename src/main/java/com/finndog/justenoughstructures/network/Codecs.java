package com.finndog.justenoughstructures.network;

import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
//? if >=1.21 {
/*import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ComponentSerialization;
*///?}

/** The pieces every JES format is built from: items, text, lists, ids. */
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

    /** A block, or none. */
    static void writeState(FriendlyByteBuf buf, BlockState state) {
        buf.writeBoolean(state != null);
        if (state != null) {
            buf.writeNbt(NbtUtils.writeBlockState(state));
        }
    }

    static BlockState readState(FriendlyByteBuf buf) {
        return buf.readBoolean() ? NbtUtils.readBlockState(Regs.getter(BuiltInRegistries.BLOCK), readAnySizeNbt(buf)) : null;
    }

    static void writeNullableNbt(FriendlyByteBuf buf, CompoundTag tag) {
        buf.writeBoolean(tag != null);
        if (tag != null) {
            buf.writeNbt(tag);
        }
    }

    static CompoundTag readNullableNbt(FriendlyByteBuf buf) {
        return buf.readBoolean() ? readAnySizeNbt(buf) : null;
    }

    public static void writeIdMap(FriendlyByteBuf buf, Map<ResourceLocation, Set<ResourceLocation>> map) {
        buf.writeVarInt(map.size());
        for (Map.Entry<ResourceLocation, Set<ResourceLocation>> e : map.entrySet()) {
            buf.writeResourceLocation(e.getKey());
            buf.writeVarInt(e.getValue().size());
            e.getValue().forEach(buf::writeResourceLocation);
        }
    }

    public static Map<ResourceLocation, Set<ResourceLocation>> readIdMap(FriendlyByteBuf buf) {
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
