package com.finndog.justenoughstructures.network;

import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.SandboxTerrain;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.catalog.Availability;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.overrides.StructureNameFiles;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.handler.codec.DecoderException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
//? if >=1.21 {
/*import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ComponentSerialization;
*///?}

/** Binary formats for JES packets in both directions, and for the loot index cache. */
public final class Codecs {
    private static final int MAX_JSON = 1 << 20;
    private static final int MAX_PACKED_IDS = 1 << 20;
    /** Maximum length of the player notes Pack tools sends. */
    public static final int MAX_NOTES = 8192;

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

    private static CompoundTag readAnySizeNbt(FriendlyByteBuf buf) {
        //? if >=1.21 {
        /*return (CompoundTag) buf.readNbt(NbtAccounter.unlimitedHeap());
        *///?} else {
        return buf.readAnySizeNbt();
        //?}
    }

    // ------------------------------------------------------------------ catalog

    /**
     * A fingerprint of the server's structure data, so the client can tell whether its saved list
     * pictures are still valid. Null while the server is still computing it.
     */
    public static void writeFingerprint(FriendlyByteBuf buf, String fingerprint) {
        buf.writeBoolean(fingerprint != null);
        if (fingerprint != null) {
            buf.writeUtf(fingerprint);
        }
    }

    public static String readFingerprint(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readUtf() : null;
    }

    public static void writeCatalog(FriendlyByteBuf buf, List<StructureCatalog.Entry> entries) {
        buf.writeVarInt(entries.size());
        for (StructureCatalog.Entry e : entries) {
            buf.writeResourceLocation(e.id());
            writeNullableId(buf, e.type());
            writeJson(buf, e.definition());
            buf.writeVarInt(e.sets().size());
            for (StructureCatalog.SetInfo set : e.sets()) {
                buf.writeResourceLocation(set.setId());
                writeJson(buf, set.placement());
                buf.writeVarInt(set.weight());
            }
            writeInfo(buf, e.info());
            buf.writeEnum(e.availability().reason());
            buf.writeBoolean(e.availability().by() != null);
            if (e.availability().by() != null) {
                buf.writeUtf(e.availability().by());
            }
            writeNullableId(buf, e.availability().replacedBy());
            buf.writeVarInt(e.dimensions().size());
            for (ResourceLocation dimension : e.dimensions()) {
                buf.writeResourceLocation(dimension);
            }
        }
    }

    private static void writeInfo(FriendlyByteBuf buf, StructureInfo info) {
        buf.writeBoolean(info.notes() != null);
        if (info.notes() != null) {
            writeComponent(buf, info.notes());
        }
        buf.writeBoolean(info.author() != null);
        if (info.author() != null) {
            buf.writeUtf(info.author());
        }
        buf.writeBoolean(info.hideLootLocations());
    }

    private static StructureInfo readInfo(FriendlyByteBuf buf) {
        Component notes = buf.readBoolean() ? readComponent(buf) : null;
        String author = buf.readBoolean() ? buf.readUtf() : null;
        return new StructureInfo(notes, author, buf.readBoolean());
    }

    public static List<StructureCatalog.Entry> readCatalog(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<StructureCatalog.Entry> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ResourceLocation id = buf.readResourceLocation();
            ResourceLocation type = readNullableId(buf);
            JsonObject definition = readJson(buf);
            int setCount = buf.readVarInt();
            List<StructureCatalog.SetInfo> sets = new ArrayList<>(setCount);
            for (int s = 0; s < setCount; s++) {
                sets.add(new StructureCatalog.SetInfo(buf.readResourceLocation(), readJson(buf), buf.readVarInt()));
            }
            StructureInfo info = readInfo(buf);
            Availability.Reason reason = buf.readEnum(Availability.Reason.class);
            String by = buf.readBoolean() ? buf.readUtf() : null;
            Availability availability = new Availability(reason, by, readNullableId(buf));
            int dimensionCount = buf.readVarInt();
            List<ResourceLocation> dimensions = new ArrayList<>(dimensionCount);
            for (int d = 0; d < dimensionCount; d++) {
                dimensions.add(buf.readResourceLocation());
            }
            out.add(new StructureCatalog.Entry(id, type, definition, sets, info, availability, dimensions));
        }
        return out;
    }

    /** Structure names saved in Pack tools: for each language, each lang key and its name. */
    public static void writeNames(FriendlyByteBuf buf, Map<String, Map<String, String>> names) {
        writeMap(buf, names, FriendlyByteBuf::writeUtf, (b, keys) -> writeMap(b, keys, FriendlyByteBuf::writeUtf, FriendlyByteBuf::writeUtf));
    }

    public static Map<String, Map<String, String>> readNames(FriendlyByteBuf buf) {
        return readMap(buf, b -> b.readUtf(StructureNameFiles.MAX_LANGUAGE),
                b -> readMap(b, FriendlyByteBuf::readUtf, c -> c.readUtf(StructureNameFiles.MAX_NAME)));
    }

    /** Each structure tag with the listed structures in it, for searching by tag. */
    public static void writeTags(FriendlyByteBuf buf, Map<ResourceLocation, List<ResourceLocation>> tags) {
        writeMap(buf, tags, FriendlyByteBuf::writeResourceLocation, (b, members) -> writeList(b, members, FriendlyByteBuf::writeResourceLocation));
    }

    public static Map<ResourceLocation, List<ResourceLocation>> readTags(FriendlyByteBuf buf) {
        return readMap(buf, FriendlyByteBuf::readResourceLocation, b -> readList(b, FriendlyByteBuf::readResourceLocation));
    }

    // ------------------------------------------------------------------ Pack tools

    public static void writeSettings(FriendlyByteBuf buf, ServerConfig.Settings s) {
        writeList(buf, s.hiddenStructures().stream().sorted().toList(), FriendlyByteBuf::writeResourceLocation);
        writeList(buf, s.hiddenMods().stream().sorted().toList(), FriendlyByteBuf::writeUtf);
        buf.writeVarInt(s.locatePermission());
        buf.writeVarInt(s.teleportPermission());
        buf.writeBoolean(s.showLootLocations());
        writeList(buf, s.packTools().players(), FriendlyByteBuf::writeUtf);
        buf.writeVarInt(s.packTools().permissionLevel() + 1);
        buf.writeBoolean(s.containerChanges());
    }

    public static ServerConfig.Settings readSettings(FriendlyByteBuf buf) {
        Set<ResourceLocation> structures = Set.copyOf(readList(buf, FriendlyByteBuf::readResourceLocation));
        Set<String> mods = Set.copyOf(readList(buf, b -> b.readUtf(256)));
        int locate = buf.readVarInt();
        int teleport = buf.readVarInt();
        boolean showLoot = buf.readBoolean();
        List<String> players = List.copyOf(readList(buf, b -> b.readUtf(64)));
        int level = buf.readVarInt() - 1;
        boolean containers = buf.readBoolean();
        return new ServerConfig.Settings(structures, mods, locate, teleport, showLoot, new ServerConfig.PackTools(players, level), containers);
    }

    public static void writeTools(FriendlyByteBuf buf, PackToolsState state) {
        writeSettings(buf, state.settings());
        writeList(buf, state.pending().stream().sorted().toList(), FriendlyByteBuf::writeUtf);
        buf.writeVarInt(state.overrides().size());
        state.overrides().forEach((id, status) -> {
            buf.writeResourceLocation(id);
            buf.writeEnum(status);
        });
        buf.writeVarInt(state.patches().size());
        for (ContainerPatches.Patch patch : state.patches()) {
            buf.writeResourceLocation(patch.template());
            buf.writeBlockPos(patch.pos());
            buf.writeResourceLocation(patch.block());
            buf.writeUtf(patch.original());
            buf.writeResourceLocation(patch.table());
        }
        buf.writeVarInt(state.spawners().size());
        for (SpawnerPatches.Patch patch : state.spawners()) {
            buf.writeResourceLocation(patch.template());
            buf.writeBlockPos(patch.pos());
            buf.writeResourceLocation(patch.block());
            buf.writeUtf(patch.original());
            buf.writeVarInt(patch.others());
            buf.writeUtf(patch.mob());
            buf.writeBoolean(patch.to() != null);
            if (patch.to() != null) {
                buf.writeResourceLocation(patch.to());
            }
        }
        buf.writeVarInt(state.structures().size());
        state.structures().forEach((id, written) -> {
            buf.writeResourceLocation(id);
            writeInfo(buf, written.info());
            buf.writeBoolean(written.fromPack());
        });
        writeCatalog(buf, state.hidden());
        writeList(buf, state.tables(), FriendlyByteBuf::writeResourceLocation);
        writeMap(buf, state.names(), FriendlyByteBuf::writeUtf, (b, ids) -> writeList(b, ids, FriendlyByteBuf::writeResourceLocation));
    }

    public static PackToolsState readTools(FriendlyByteBuf buf) {
        ServerConfig.Settings settings = readSettings(buf);
        Set<String> pending = Set.copyOf(readList(buf, FriendlyByteBuf::readUtf));
        Map<ResourceLocation, LootOverrides.Status> overrides = new TreeMap<>();
        int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            overrides.put(buf.readResourceLocation(), buf.readEnum(LootOverrides.Status.class));
        }
        List<ContainerPatches.Patch> patches = new ArrayList<>();
        count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            patches.add(new ContainerPatches.Patch(buf.readResourceLocation(), buf.readBlockPos(), buf.readResourceLocation(), buf.readUtf(),
                    buf.readResourceLocation()));
        }
        List<SpawnerPatches.Patch> spawners = new ArrayList<>();
        count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            spawners.add(new SpawnerPatches.Patch(buf.readResourceLocation(), buf.readBlockPos(), buf.readResourceLocation(), buf.readUtf(),
                    buf.readVarInt(), buf.readUtf(), buf.readBoolean() ? buf.readResourceLocation() : null));
        }
        Map<ResourceLocation, PackToolsState.Written> structures = new TreeMap<>();
        count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            ResourceLocation id = buf.readResourceLocation();
            StructureInfo info = readInfo(buf);
            structures.put(id, new PackToolsState.Written(info, buf.readBoolean()));
        }
        List<StructureCatalog.Entry> hidden = readCatalog(buf);
        List<ResourceLocation> tables = readList(buf, FriendlyByteBuf::readResourceLocation);
        Map<String, List<ResourceLocation>> names = readMap(buf, FriendlyByteBuf::readUtf, b -> readList(b, FriendlyByteBuf::readResourceLocation));
        return new PackToolsState(settings, pending, overrides, patches, spawners, structures, hidden, tables, names);
    }

    // ------------------------------------------------------------------ captures

    public static void writeCapture(FriendlyByteBuf buf, ResourceLocation id, long seed, CaptureResult result) {
        buf.writeResourceLocation(id);
        buf.writeLong(seed);
        buf.writeVarLong(result.millis());
        buf.writeVarInt(result.attempts().size());
        result.attempts().forEach(c -> writeComponent(buf, c));
        buf.writeBoolean(result.succeeded());
        if (result.succeeded()) {
            writeSnapshot(buf, result.snapshot());
        } else {
            writeComponent(buf, result.reason());
            buf.writeBoolean(result.temporary());
        }
    }

    /** The reply to a capture request. */
    public record CaptureReply(ResourceLocation id, long seed, CaptureResult result) {
    }

    public static CaptureReply readCapture(FriendlyByteBuf buf) {
        ResourceLocation id = buf.readResourceLocation();
        long seed = buf.readLong();
        long millis = buf.readVarLong();
        int attemptCount = buf.readVarInt();
        List<Component> attempts = new ArrayList<>(attemptCount);
        for (int i = 0; i < attemptCount; i++) {
            attempts.add(readComponent(buf));
        }
        CaptureResult result;
        if (buf.readBoolean()) {
            result = CaptureResult.success(readSnapshot(buf), attempts, millis);
        } else {
            Component reason = readComponent(buf);
            result = buf.readBoolean() ? CaptureResult.temporaryFailure(reason, attempts, millis) : CaptureResult.failure(reason, attempts, millis);
        }
        return new CaptureReply(id, seed, result);
    }

    /** Packs a capture as it's sent and saved: written, then compressed. */
    public static byte[] packCapture(RegistryAccess registries, ResourceLocation id, long seed, CaptureResult result) {
        return Blobs.deflate(Blobs.toBytes(registries, buf -> writeCapture(buf, id, seed, result)));
    }

    /** Unpacks a capture as it arrives: decompressed, then read. */
    public static CaptureReply unpackCapture(RegistryAccess registries, byte[] packed) {
        return readCapture(Blobs.fromBytes(registries, Blobs.inflate(packed)));
    }

    public static void writeSnapshot(FriendlyByteBuf buf, StructureSnapshot s) {
        buf.writeResourceLocation(s.structureId());
        buf.writeLong(s.seed());
        buf.writeEnum(s.terrain());
        buf.writeBlockPos(s.origin());
        buf.writeVarInt(s.size().getX());
        buf.writeVarInt(s.size().getY());
        buf.writeVarInt(s.size().getZ());
        buf.writeVarInt(s.pieceCount());

        // Block states go by name, not numeric id, so a palette survives any id mismatch.
        buf.writeVarInt(s.palette().size());
        for (BlockState state : s.palette()) {
            buf.writeNbt(NbtUtils.writeBlockState(state));
        }
        // Positions go as zigzag deltas between cell indices (x fastest, then z, then y), the order
        // blocks are stored in, so most deltas are 1. Palette indices follow separately, where runs of
        // one block are common. Both compress far smaller than a position and a block each.
        int count = s.blockCount();
        buf.writeVarInt(count);
        long previous = -1;
        for (int i = 0; i < count; i++) {
            long at = cellIndex(s.size(), s.packedPosition(i));
            buf.writeVarLong(zigzag(at - previous));
            previous = at;
        }
        for (int i = 0; i < count; i++) {
            buf.writeVarInt(s.paletteIndex(i));
        }

        CompoundTag extra = new CompoundTag();
        ListTag blockEntities = new ListTag();
        blockEntities.addAll(s.blockEntities());
        ListTag entities = new ListTag();
        entities.addAll(s.entities());
        extra.put("BlockEntities", blockEntities);
        extra.put("Entities", entities);
        buf.writeNbt(extra);
    }

    public static StructureSnapshot readSnapshot(FriendlyByteBuf buf) {
        ResourceLocation id = buf.readResourceLocation();
        long seed = buf.readLong();
        SandboxTerrain terrain = buf.readEnum(SandboxTerrain.class);
        BlockPos origin = buf.readBlockPos();
        Vec3i size = new Vec3i(buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        int pieces = buf.readVarInt();

        int paletteSize = buf.readVarInt();
        List<BlockState> palette = new ArrayList<>(paletteSize);
        for (int i = 0; i < paletteSize; i++) {
            palette.add(NbtUtils.readBlockState(Regs.getter(BuiltInRegistries.BLOCK), buf.readNbt()));
        }
        if (Math.min(size.getX(), Math.min(size.getY(), size.getZ())) < 1
                || Math.max(size.getX(), Math.max(size.getY(), size.getZ())) > StructureSnapshot.MAX_SIZE) {
            throw new DecoderException("A structure's size is out of range: " + size);
        }
        long cells = (long) size.getX() * size.getY() * size.getZ();
        int count = buf.readVarInt();
        if (count < 0 || count > cells) {
            throw new DecoderException("A structure says it has " + count + " blocks in " + cells + " places");
        }
        int[] positions = new int[count];
        int[] states = new int[count];
        long at = -1;
        for (int i = 0; i < count; i++) {
            at += unzigzag(buf.readVarLong());
            if (at < 0 || at >= cells) {
                throw new DecoderException("A structure's block is outside it");
            }
            positions[i] = packedPosition(size, at);
        }
        for (int i = 0; i < count; i++) {
            states[i] = buf.readVarInt();
            if (states[i] < 0 || states[i] >= paletteSize) {
                throw new DecoderException("A structure's block isn't in its palette");
            }
        }

        CompoundTag extra = readAnySizeNbt(buf);
        List<CompoundTag> blockEntities = compounds(Nbt.list(extra, "BlockEntities", Tag.TAG_COMPOUND));
        List<CompoundTag> entities = compounds(Nbt.list(extra, "Entities", Tag.TAG_COMPOUND));
        return new StructureSnapshot(id, seed, terrain, origin, size, palette, positions, states, blockEntities, entities, pieces);
    }

    /** The block's index in its box, counting x first, then z, then y. */
    private static long cellIndex(Vec3i size, int packed) {
        return ((long) StructureSnapshot.unpackY(packed) * size.getZ() + StructureSnapshot.unpackZ(packed)) * size.getX()
                + StructureSnapshot.unpackX(packed);
    }

    private static int packedPosition(Vec3i size, long cell) {
        int x = (int) (cell % size.getX());
        long rest = cell / size.getX();
        return StructureSnapshot.pack(x, (int) (rest / size.getZ()), (int) (rest % size.getZ()));
    }

    /** Zigzag encoding, so small negative steps stay small: 0, -1, 1, -2, 2 become 0, 1, 2, 3, 4. */
    private static long zigzag(long step) {
        return (step << 1) ^ (step >> 63);
    }

    private static long unzigzag(long stored) {
        return (stored >>> 1) ^ -(stored & 1);
    }

    // ------------------------------------------------------------------ loot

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

    /**
     * Odds as they're kept on disk: as {@link #writeOdds} writes them, but with each item by name. A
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

    private static void writeOdds(FriendlyByteBuf buf, LootOdds odds, BiConsumer<FriendlyByteBuf, ItemStack> itemWriter) {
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

    private static LootOdds readOdds(FriendlyByteBuf buf, Function<FriendlyByteBuf, ItemStack> itemReader) {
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

    // ------------------------------------------------------------------ loot index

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

    private static void writeIdMap(FriendlyByteBuf buf, Map<ResourceLocation, Set<ResourceLocation>> map) {
        buf.writeVarInt(map.size());
        for (Map.Entry<ResourceLocation, Set<ResourceLocation>> e : map.entrySet()) {
            buf.writeResourceLocation(e.getKey());
            buf.writeVarInt(e.getValue().size());
            e.getValue().forEach(buf::writeResourceLocation);
        }
    }

    private static Map<ResourceLocation, Set<ResourceLocation>> readIdMap(FriendlyByteBuf buf) {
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

    // ------------------------------------------------------------------ loot table editing

    /** A loot table for the editor, or the reason it can't be shown. */
    public record TableReply(LootOverrides.View view, Component problem) {
    }

    public static void writeTable(FriendlyByteBuf buf, TableReply reply) {
        buf.writeBoolean(reply.problem() != null);
        if (reply.problem() != null) {
            writeComponent(buf, reply.problem());
            return;
        }
        LootOverrides.View view = reply.view();
        buf.writeResourceLocation(view.id());
        buf.writeEnum(view.status());
        writeText(buf, view.current());
        writeText(buf, view.original());
        writeText(buf, view.base());
    }

    public static TableReply readTable(FriendlyByteBuf buf) {
        if (buf.readBoolean()) {
            return new TableReply(null, readComponent(buf));
        }
        ResourceLocation id = buf.readResourceLocation();
        LootOverrides.Status status = buf.readEnum(LootOverrides.Status.class);
        return new TableReply(new LootOverrides.View(id, readText(buf), readText(buf), readText(buf), status), null);
    }

    /** An edited table sent to the server: its id and its JSON. */
    public static void writeDraft(FriendlyByteBuf buf, ResourceLocation id, String json) {
        buf.writeResourceLocation(id);
        writeText(buf, json);
    }

    public record Draft(ResourceLocation id, String json) {
    }

    /** An edit to roll once, into a container of {@code size} slots. */
    public record DraftRoll(Draft draft, long seed, int size) {
    }

    public static void writeDraftRoll(FriendlyByteBuf buf, ResourceLocation id, String json, long seed, int size) {
        writeDraft(buf, id, json);
        buf.writeLong(seed);
        buf.writeVarInt(size);
    }

    public static DraftRoll readDraftRoll(FriendlyByteBuf buf) {
        return new DraftRoll(readDraft(buf), buf.readLong(), buf.readVarInt());
    }

    public static Draft readDraft(FriendlyByteBuf buf) {
        return new Draft(buf.readResourceLocation(), readText(buf));
    }

    /** Text of any length, or null. Loot tables can be longer than a string packet field allows. */
    private static void writeText(FriendlyByteBuf buf, String text) {
        buf.writeBoolean(text != null);
        if (text != null) {
            buf.writeByteArray(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String readText(FriendlyByteBuf buf) {
        return buf.readBoolean() ? new String(buf.readByteArray(), StandardCharsets.UTF_8) : null;
    }

    // ------------------------------------------------------------------ small messages
    // Each of these is a whole packet. Changing its fields or their order needs a JesNetwork.PROTOCOL
    // bump. The exception is a field appended at the end: older readers stop before it, since every
    // loader hands JES the whole packet and none rejects leftover bytes.

    /**
     * Loot index build progress: structures done out of the total. {@code failed} when the build
     * stopped there, so nothing more comes until the next /reload. {@code chestItems} are the items
     * the server's chest loot can give, which recipe viewers show a waiting row on until the index
     * arrives. {@code firstComing} while the server has sent no index yet and is making its first,
     * which reading the pools gives in seconds, so EMI's first load waits for it.
     */
    public record IndexProgress(int done, int total, boolean failed, Set<ResourceLocation> chestItems, boolean firstComing) {
        public IndexProgress(int done, int total, boolean failed, Set<ResourceLocation> chestItems) {
            this(done, total, failed, chestItems, false);
        }

        public IndexProgress(int done, int total) {
            this(done, total, false);
        }

        public IndexProgress(int done, int total, boolean failed) {
            this(done, total, failed, Set.of());
        }
    }

    // failed, then chestItems, then firstComing, are appended last, so older clients skip them. From
    // older servers they read as false, none and false.
    public static void writeIndexProgress(FriendlyByteBuf buf, IndexProgress progress) {
        buf.writeVarInt(progress.done());
        buf.writeVarInt(progress.total());
        buf.writeBoolean(progress.failed());
        buf.writeByteArray(packIds(progress.chestItems()));
        buf.writeBoolean(progress.firstComing());
    }

    public static IndexProgress readIndexProgress(FriendlyByteBuf buf) {
        int done = buf.readVarInt();
        int total = buf.readVarInt();
        boolean failed = buf.isReadable() && buf.readBoolean();
        Set<ResourceLocation> chestItems = buf.isReadable() ? unpackIds(buf.readByteArray(MAX_PACKED_IDS)) : Set.of();
        boolean firstComing = buf.isReadable() && buf.readBoolean();
        return new IndexProgress(done, total, failed, chestItems, firstComing);
    }

    /** Ids, compressed, as a modpack's chest loot names hundreds of items. Nothing at all for none. */
    static byte[] packIds(Set<ResourceLocation> ids) {
        if (ids.isEmpty()) {
            return new byte[0];
        }
        return Blobs.deflate(Blobs.toBytes(RegistryAccess.EMPTY, buf -> {
            buf.writeVarInt(ids.size());
            new TreeSet<>(ids).forEach(buf::writeResourceLocation);
        }));
    }

    static Set<ResourceLocation> unpackIds(byte[] packed) {
        if (packed.length == 0) {
            return Set.of();
        }
        FriendlyByteBuf buf = Blobs.fromBytes(RegistryAccess.EMPTY, Blobs.inflate(packed, MAX_PACKED_IDS * 8));
        int count = buf.readVarInt();
        Set<ResourceLocation> ids = new TreeSet<>();
        for (int i = 0; i < count; i++) {
            ids.add(buf.readResourceLocation());
        }
        return Collections.unmodifiableSet(ids);
    }

    /**
     * The server settings a player's browser gets: the permission levels for locate and teleport,
     * whether a held structure compass can be set searching, and whether the player can use Pack
     * tools. {@code reloaded} makes it drop what it cached before a /reload; {@code structuresChanged}
     * drops only the structure list.
     */
    public record BrowserSettings(int locatePermission, int teleportPermission, boolean reloaded, boolean compassSearch, boolean packTools,
                                  boolean structuresChanged) {
    }

    public static void writeBrowserSettings(FriendlyByteBuf buf, BrowserSettings settings) {
        buf.writeVarInt(settings.locatePermission());
        buf.writeVarInt(settings.teleportPermission());
        buf.writeBoolean(settings.reloaded());
        buf.writeBoolean(settings.compassSearch());
        buf.writeBoolean(settings.packTools());
        buf.writeBoolean(settings.structuresChanged());
    }

    public static BrowserSettings readBrowserSettings(FriendlyByteBuf buf) {
        int locate = buf.readVarInt();
        int teleport = buf.readVarInt();
        boolean reloaded = buf.readBoolean();
        boolean compass = buf.readBoolean();
        boolean packTools = buf.readBoolean();
        boolean structuresChanged = buf.readBoolean();
        return new BrowserSettings(locate, teleport, reloaded, compass, packTools, structuresChanged);
    }

    /** Each overridden loot table and its status. */
    public static void writeOverrides(FriendlyByteBuf buf, Map<ResourceLocation, LootOverrides.Status> statuses) {
        buf.writeVarInt(statuses.size());
        statuses.forEach((id, status) -> {
            buf.writeResourceLocation(id);
            buf.writeVarInt(status.ordinal());
        });
    }

    /** Skips statuses this version doesn't know. */
    public static Map<ResourceLocation, LootOverrides.Status> readOverrides(FriendlyByteBuf buf) {
        Map<ResourceLocation, LootOverrides.Status> statuses = new HashMap<>();
        LootOverrides.Status[] all = LootOverrides.Status.values();
        int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            ResourceLocation id = buf.readResourceLocation();
            int status = buf.readVarInt();
            if (status >= 0 && status < all.length) {
                statuses.put(id, all[status]);
            }
        }
        return statuses;
    }

    /** The server's reply to an edit: a message, and for a draft, the odds it would give. Either can be null. */
    public record EditReply(int requestId, Component message, LootOdds odds) {
    }

    public static void writeEditReply(FriendlyByteBuf buf, EditReply reply) {
        buf.writeVarInt(reply.requestId());
        buf.writeBoolean(reply.message() != null);
        if (reply.message() != null) {
            writeComponent(buf, reply.message());
        }
        buf.writeBoolean(reply.odds() != null);
        if (reply.odds() != null) {
            writeOdds(buf, reply.odds());
        }
    }

    public static EditReply readEditReply(FriendlyByteBuf buf) {
        int requestId = buf.readVarInt();
        Component message = buf.readBoolean() ? readComponent(buf) : null;
        LootOdds odds = buf.readBoolean() ? readOdds(buf) : null;
        return new EditReply(requestId, message, odds);
    }

    /** The message for the player after a locate, or after setting a compass searching. */
    public record LocateReply(int requestId, Component reply) {
    }

    public static void writeLocateReply(FriendlyByteBuf buf, LocateReply reply) {
        buf.writeVarInt(reply.requestId());
        writeComponent(buf, reply.reply());
    }

    public static LocateReply readLocateReply(FriendlyByteBuf buf) {
        int requestId = buf.readVarInt();
        return new LocateReply(requestId, readComponent(buf));
    }

    /** Opens a player's browser, on a structure or, with null, as it was left. */
    public static void writeOpenBrowser(FriendlyByteBuf buf, ResourceLocation structure) {
        writeNullableId(buf, structure);
    }

    public static ResourceLocation readOpenBrowser(FriendlyByteBuf buf) {
        return readNullableId(buf);
    }

    /** One outline in a structure edit plot: a piece's box and its colour as 0xRRGGBB. */
    public record EditBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int colour) {
    }

    /** The outlines of the pieces in a player's edit plot; none when they leave it. */
    public static void writeEditBoxes(FriendlyByteBuf buf, List<EditBox> boxes) {
        writeList(buf, boxes, (out, box) -> {
            out.writeVarInt(box.minX());
            out.writeVarInt(box.minY());
            out.writeVarInt(box.minZ());
            out.writeVarInt(box.maxX());
            out.writeVarInt(box.maxY());
            out.writeVarInt(box.maxZ());
            out.writeInt(box.colour());
        });
    }

    public static List<EditBox> readEditBoxes(FriendlyByteBuf buf) {
        return readList(buf, in -> new EditBox(in.readVarInt(), in.readVarInt(), in.readVarInt(),
                in.readVarInt(), in.readVarInt(), in.readVarInt(), in.readInt()));
    }

    /**
     * How the structure voids in an edit plot are for a player: drawn as small boxes or not, and whether
     * clicks stop at them. {@link #NONE}, sent as they stop editing, is how the game itself has them.
     */
    public record EditVoids(boolean shown, boolean clickable) {
        public static final EditVoids NONE = new EditVoids(false, true);
    }

    public static void writeEditVoids(FriendlyByteBuf buf, EditVoids voids) {
        buf.writeBoolean(voids.shown());
        buf.writeBoolean(voids.clickable());
    }

    public static EditVoids readEditVoids(FriendlyByteBuf buf) {
        return new EditVoids(buf.readBoolean(), buf.readBoolean());
    }

    /**
     * What the bar along the top of the screen shows while editing: the structure and the seed it was
     * laid out with, how many changes a save would keep (-1 while it's still being placed), and the
     * piece the player is in, as its template and outline colour (0xRRGGBB). A piece built by code has
     * no template and {@code codeBuilt}; outside every piece there's neither. No structure takes the bar away.
     */
    public record EditBar(ResourceLocation structure, long seed, int unsaved, ResourceLocation piece, int colour, boolean codeBuilt) {
        public static final EditBar NONE = new EditBar(null, 0L, 0, null, 0, false);
    }

    public static void writeEditBar(FriendlyByteBuf buf, EditBar bar) {
        writeNullableId(buf, bar.structure());
        if (bar.structure() == null) {
            return;
        }
        buf.writeLong(bar.seed());
        buf.writeVarInt(bar.unsaved() + 1);
        writeNullableId(buf, bar.piece());
        buf.writeInt(bar.colour());
        buf.writeBoolean(bar.codeBuilt());
    }

    public static EditBar readEditBar(FriendlyByteBuf buf) {
        ResourceLocation structure = readNullableId(buf);
        if (structure == null) {
            return EditBar.NONE;
        }
        long seed = buf.readLong();
        int unsaved = buf.readVarInt() - 1;
        return new EditBar(structure, seed, unsaved, readNullableId(buf), buf.readInt(), buf.readBoolean());
    }

    /**
     * A loot container right-clicked in an edit plot: where it is, its template and spot there, its
     * block, the table it shows, the table it had before a switch (or null), whether that table only
     * applies from the next /reload, and how many slots it has.
     */
    public record EditContainer(BlockPos pos, ResourceLocation template, BlockPos spot, ResourceLocation block, String table,
                                String patchedFrom, boolean waiting, int size) {
    }

    public static void writeEditContainer(FriendlyByteBuf buf, EditContainer container) {
        buf.writeBlockPos(container.pos());
        buf.writeResourceLocation(container.template());
        buf.writeBlockPos(container.spot());
        buf.writeResourceLocation(container.block());
        buf.writeUtf(container.table());
        buf.writeBoolean(container.patchedFrom() != null);
        if (container.patchedFrom() != null) {
            buf.writeUtf(container.patchedFrom());
        }
        buf.writeBoolean(container.waiting());
        buf.writeVarInt(container.size());
    }

    /**
     * A spawner or trial spawner right-clicked in an edit plot: where it is, its template and spot,
     * its block, its data as the browser describes it, its likeliest mob and how many others, and
     * what it made before a Pack tools switch, if it was switched.
     */
    public record EditSpawner(BlockPos pos, ResourceLocation template, BlockPos spot, ResourceLocation block, CompoundTag tag,
                              String mob, int others, String patchedFrom) {
    }

    public static void writeEditSpawner(FriendlyByteBuf buf, EditSpawner spawner) {
        buf.writeBlockPos(spawner.pos());
        buf.writeResourceLocation(spawner.template());
        buf.writeBlockPos(spawner.spot());
        buf.writeResourceLocation(spawner.block());
        buf.writeNbt(spawner.tag());
        buf.writeUtf(spawner.mob());
        buf.writeVarInt(spawner.others());
        buf.writeBoolean(spawner.patchedFrom() != null);
        if (spawner.patchedFrom() != null) {
            buf.writeUtf(spawner.patchedFrom());
        }
    }

    public static EditSpawner readEditSpawner(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        ResourceLocation template = buf.readResourceLocation();
        BlockPos spot = buf.readBlockPos();
        ResourceLocation block = buf.readResourceLocation();
        CompoundTag tag = readAnySizeNbt(buf);
        String mob = buf.readUtf();
        int others = buf.readVarInt();
        return new EditSpawner(pos, template, spot, block, tag, mob, others, buf.readBoolean() ? buf.readUtf() : null);
    }

    public static EditContainer readEditContainer(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        ResourceLocation template = buf.readResourceLocation();
        BlockPos spot = buf.readBlockPos();
        ResourceLocation block = buf.readResourceLocation();
        String table = buf.readUtf();
        String patchedFrom = buf.readBoolean() ? buf.readUtf() : null;
        return new EditContainer(pos, template, spot, block, table, patchedFrom, buf.readBoolean(), buf.readVarInt());
    }

    // ------------------------------------------------------------------ helpers

    // FriendlyByteBuf's list and map helpers are gone from 26.3. These write the same format: a
    // count, then each entry.
    private static <T> void writeList(FriendlyByteBuf buf, Collection<T> list, BiConsumer<FriendlyByteBuf, T> writer) {
        buf.writeVarInt(list.size());
        for (T entry : list) {
            writer.accept(buf, entry);
        }
    }

    private static <T> List<T> readList(FriendlyByteBuf buf, Function<FriendlyByteBuf, T> reader) {
        int count = buf.readVarInt();
        List<T> out = new ArrayList<>(Math.min(count, 1024));
        for (int i = 0; i < count; i++) {
            out.add(reader.apply(buf));
        }
        return out;
    }

    private static <K, V> void writeMap(FriendlyByteBuf buf, Map<K, V> map, BiConsumer<FriendlyByteBuf, K> keys, BiConsumer<FriendlyByteBuf, V> values) {
        buf.writeVarInt(map.size());
        map.forEach((key, value) -> {
            keys.accept(buf, key);
            values.accept(buf, value);
        });
    }

    private static <K, V> Map<K, V> readMap(FriendlyByteBuf buf, Function<FriendlyByteBuf, K> keys, Function<FriendlyByteBuf, V> values) {
        int count = buf.readVarInt();
        Map<K, V> out = new HashMap<>();
        for (int i = 0; i < count; i++) {
            K key = keys.apply(buf);
            out.put(key, values.apply(buf));
        }
        return out;
    }

    private static void writeNullableId(FriendlyByteBuf buf, ResourceLocation id) {
        buf.writeBoolean(id != null);
        if (id != null) {
            buf.writeResourceLocation(id);
        }
    }

    private static ResourceLocation readNullableId(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readResourceLocation() : null;
    }

    private static void writeJson(FriendlyByteBuf buf, JsonObject json) {
        buf.writeBoolean(json != null);
        if (json != null) {
            buf.writeUtf(json.toString(), MAX_JSON);
        }
    }

    private static JsonObject readJson(FriendlyByteBuf buf) {
        return buf.readBoolean() ? JsonParser.parseString(buf.readUtf(MAX_JSON)).getAsJsonObject() : null;
    }

    private static List<CompoundTag> compounds(ListTag list) {
        List<CompoundTag> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            out.add(Nbt.compound(list, i));
        }
        return out;
    }
}
