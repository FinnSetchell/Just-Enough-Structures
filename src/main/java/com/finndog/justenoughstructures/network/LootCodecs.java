package com.finndog.justenoughstructures.network;

import static com.finndog.justenoughstructures.network.Codecs.readIdMap;
import static com.finndog.justenoughstructures.network.Codecs.readItem;
import static com.finndog.justenoughstructures.network.Codecs.readMap;
import static com.finndog.justenoughstructures.network.Codecs.writeIdMap;
import static com.finndog.justenoughstructures.network.Codecs.writeItem;
import static com.finndog.justenoughstructures.network.Codecs.writeMap;

import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootOdds;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Loot as it's sent: rolled items, a table's odds, and the loot index. */
public final class LootCodecs {
    private LootCodecs() {
    }

    public static void writeItems(FriendlyByteBuf buf, List<ItemStack> items) {
        buf.writeVarInt(items.size());
        items.forEach(s -> writeItem(buf, s));
    }

    public static List<ItemStack> readItems(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<ItemStack> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            out.add(readItem(buf));
        }
        return out;
    }

    public static void writeOdds(FriendlyByteBuf buf, LootOdds odds) {
        writeOdds(buf, odds, Codecs::writeItem);
    }

    public static LootOdds readOdds(FriendlyByteBuf buf) {
        return readOdds(buf, Codecs::readItem);
    }

    /** Odds with each item as {@code itemWriter} writes it, for odds kept on disk, which can't have items the way a message has them. */
    public static void writeOdds(FriendlyByteBuf buf, LootOdds odds, BiConsumer<FriendlyByteBuf, ItemStack> itemWriter) {
        buf.writeResourceLocation(odds.tableId());
        buf.writeVarInt(odds.rolls());
        buf.writeVarInt(odds.emptyRolls());
        buf.writeVarInt(odds.rows().size());
        for (LootOdds.Row row : odds.rows()) {
            itemWriter.accept(buf, row.example());
            buf.writeVarInt(row.hits());
            buf.writeVarInt(row.total());
            buf.writeVarInt(row.min());
            buf.writeVarInt(row.max());
            writeMap(buf, row.variants(), FriendlyByteBuf::writeUtf, FriendlyByteBuf::writeVarInt);
        }
        // Last, after everything older versions read. Odds come last in every message they're in, so
        // older versions still read the rest and never get to this.
        buf.writeVarInt(odds.failedRolls());
        // After that, whether the chances are worked out from the table, which older servers don't send.
        buf.writeBoolean(odds.workedOut());
        // Then each row's kinds, its potions or enchantments with how often each came. Only when a row
        // has some, so odds without any are written as before.
        if (odds.rows().stream().anyMatch(row -> !row.kinds().isEmpty())) {
            for (LootOdds.Row row : odds.rows()) {
                buf.writeVarInt(row.kinds().size());
                row.kinds().forEach((key, kind) -> {
                    buf.writeUtf(key);
                    buf.writeVarInt(kind.hits());
                    itemWriter.accept(buf, kind.example());
                });
            }
        }
    }

    public static LootOdds readOdds(FriendlyByteBuf buf, Function<FriendlyByteBuf, ItemStack> itemReader) {
        ResourceLocation table = buf.readResourceLocation();
        int rolls = buf.readVarInt();
        int empty = buf.readVarInt();
        int count = buf.readVarInt();
        List<LootOdds.Row> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            rows.add(new LootOdds.Row(itemReader.apply(buf), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    new TreeMap<>(readMap(buf, b -> b.readUtf(), b -> b.readVarInt()))));
        }
        // An older server doesn't send it: its odds stop at a roll that throws, counted as one that gave nothing.
        int failed = buf.isReadable() ? buf.readVarInt() : 0;
        boolean workedOut = buf.isReadable() && buf.readBoolean();
        // Older servers, and odds with no kinds, send none.
        if (buf.isReadable()) {
            for (LootOdds.Row row : rows) {
                int kinds = buf.readVarInt();
                for (int i = 0; i < kinds; i++) {
                    String key = buf.readUtf();
                    int hits = buf.readVarInt();
                    row.kinds().put(key, new LootOdds.Row.Kind(itemReader.apply(buf), hits));
                }
            }
        }
        return new LootOdds(table, rolls, empty, rows, failed, workedOut);
    }

    public static void writeIndex(FriendlyByteBuf buf, LootIndex index) {
        writeIdMap(buf, index.tablesByStructure());
        writeIdMap(buf, index.itemsByTable());
    }

    public static LootIndex readIndex(FriendlyByteBuf buf) {
        return new LootIndex(readIdMap(buf), readIdMap(buf));
    }

    /**
     * Written after the index in the same message: whether it's an early one, with the finished one
     * still to come. Older clients stop reading at the end of the index.
     */
    public static void writeIndexEarly(FriendlyByteBuf buf, boolean early) {
        buf.writeBoolean(early);
    }

    /** Whether the index just read is an early one. Older servers send nothing after it, which reads as false. */
    public static boolean readIndexEarly(FriendlyByteBuf buf) {
        return buf.isReadable() && buf.readBoolean();
    }

    /**
     * Written after the early mark: the items each structure places itself, without a loot table.
     * Older clients stop reading before it.
     */
    public static void writeIndexPlaced(FriendlyByteBuf buf, Map<ResourceLocation, Set<ResourceLocation>> placed) {
        writeIdMap(buf, placed);
    }

    /** The items each structure places, read after the early mark. Older servers send nothing there, which reads as none. */
    public static Map<ResourceLocation, Set<ResourceLocation>> readIndexPlaced(FriendlyByteBuf buf) {
        return buf.isReadable() ? readIdMap(buf) : Map.of();
    }

    /**
     * Written after what structures place: the kinds of potion and enchanted book each table gives,
     * by item. Older clients stop reading before it.
     */
    public static void writeIndexKinds(FriendlyByteBuf buf, Map<ResourceLocation, Map<ResourceLocation, Set<String>>> kinds) {
        buf.writeVarInt(kinds.size());
        kinds.forEach((table, byItem) -> {
            buf.writeResourceLocation(table);
            buf.writeVarInt(byItem.size());
            byItem.forEach((item, keys) -> {
                buf.writeResourceLocation(item);
                buf.writeVarInt(keys.size());
                keys.forEach(buf::writeUtf);
            });
        });
    }

    /** The kinds each table gives, read after what structures place. Older servers send none. */
    public static Map<ResourceLocation, Map<ResourceLocation, Set<String>>> readIndexKinds(FriendlyByteBuf buf) {
        Map<ResourceLocation, Map<ResourceLocation, Set<String>>> out = new TreeMap<>();
        if (!buf.isReadable()) {
            return out;
        }
        int tables = buf.readVarInt();
        for (int t = 0; t < tables; t++) {
            Map<ResourceLocation, Set<String>> byItem = out.computeIfAbsent(buf.readResourceLocation(), id -> new TreeMap<>());
            int items = buf.readVarInt();
            for (int i = 0; i < items; i++) {
                Set<String> keys = byItem.computeIfAbsent(buf.readResourceLocation(), id -> new TreeSet<>());
                int count = buf.readVarInt();
                for (int k = 0; k < count; k++) {
                    keys.add(buf.readUtf());
                }
            }
        }
        return out;
    }
}
