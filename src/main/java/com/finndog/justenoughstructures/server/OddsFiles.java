package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.CacheFiles;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.SafeFiles;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.LootCodecs;
import io.netty.handler.codec.DecoderException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
//? if >=1.21 {
/*import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
*///?}

/**
 * The files {@link OddsStore} keeps loot chances in: each table's odds as a message has them
 * ({@link LootCodecs#writeOdds}), but with each item by name.
 */
public final class OddsFiles {
    private static final int KEPT_FILES = 4;
    private static final String SUFFIX = ".odds";

    private OddsFiles() {
    }

    /**
     * A table's kept odds. {@code forPlayers} is whether they're good enough to answer a player with:
     * worked out, or rolled as many times as the odds roll. The loot index's own rolls are fewer, and are
     * kept only for its next build.
     */
    public record Kept(String hash, LootOdds odds, boolean forPlayers) {
    }

    /** The file of the loot chances kept under this key ({@link CacheKeys#odds}). */
    static Path path(String key) {
        return ScanFiles.folder().resolve("odds-" + key + SUFFIX);
    }

    /** The odds in a file, without those that can't be read: none if there's no file, or it can't be read. */
    public static Map<ResourceLocation, Kept> read(RegistryAccess registries, Path file) {
        Map<ResourceLocation, Kept> out = new HashMap<>();
        if (!Files.exists(file)) {
            return out;
        }
        try {
            FriendlyByteBuf buf = Blobs.fromBytes(registries, Blobs.inflate(Files.readAllBytes(file)));
            int count = buf.readVarInt();
            for (int i = 0; i < count; i++) {
                ResourceLocation table = buf.readResourceLocation();
                String hash = buf.readUtf();
                boolean forPlayers = buf.readBoolean();
                byte[] odds = buf.readByteArray();
                try {
                    out.put(table, new Kept(hash, LootCodecs.readOdds(Blobs.fromBytes(registries, odds), OddsFiles::readItem), forPlayers));
                } catch (RuntimeException e) {
                    // An item from a mod that's gone, say: that table is rolled again.
                    JesLog.debug("Couldn't read the kept odds of {}", table, e);
                }
            }
            CacheFiles.markUsed(file);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't read the kept loot odds {}, so they're rolled again", file, e);
        }
        return out;
    }

    /** Saves these odds, keeping the few most recently used other files. */
    public static void write(RegistryAccess registries, Path file, Map<ResourceLocation, Kept> what) {
        // Each table's odds on their own, as odds are read to the end of what they're in, and so one
        // that can't be saved, as an item with data the game can't save, is left out on its own.
        Map<ResourceLocation, byte[]> saved = new TreeMap<>();
        what.forEach((table, k) -> {
            try {
                saved.put(table, Blobs.toBytes(registries, b -> LootCodecs.writeOdds(b, k.odds(), OddsFiles::writeItem)));
            } catch (RuntimeException e) {
                JesLog.debug("Couldn't save the kept odds of {}, so they're rolled again", table, e);
            }
        });
        try {
            byte[] bytes = Blobs.deflate(Blobs.toBytes(registries, buf -> {
                buf.writeVarInt(saved.size());
                saved.forEach((table, odds) -> {
                    Kept k = what.get(table);
                    buf.writeResourceLocation(table);
                    buf.writeUtf(k.hash());
                    buf.writeBoolean(k.forPlayers());
                    buf.writeByteArray(odds);
                });
            }));
            Files.createDirectories(file.getParent());
            SafeFiles.write(file, bytes);
            CacheFiles.keepNewest(file.getParent(), p -> p.toString().endsWith(SUFFIX), KEPT_FILES, file);
        } catch (IOException | RuntimeException e) {
            JesLog.debug("Couldn't save the kept loot odds to {}", file, e);
        }
    }

    /**
     * An item and its data by name, as the game saves them, with the count apart, as from 1.21 the game
     * saves no more than 99. A message's items go by number, which only holds within one world: Forge
     * numbers a world's items as they were when it was made, and from 1.21 a world's datapacks number
     * its enchantments.
     */
    private static void writeItem(FriendlyByteBuf buf, ItemStack stack) {
        buf.writeVarInt(stack.getCount());
        //? if >=1.21 {
        /*RegistryAccess registries = ((RegistryFriendlyByteBuf) buf).registryAccess();
        buf.writeNbt(ItemStack.OPTIONAL_CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), stack.copyWithCount(1)).getOrThrow());
        *///?} else {
        buf.writeNbt(stack.copyWithCount(1).save(new CompoundTag()));
        //?}
    }

    /** An item written by {@link #writeItem}. One that isn't in the game, from a mod that's gone, say, throws. */
    private static ItemStack readItem(FriendlyByteBuf buf) {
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
}
