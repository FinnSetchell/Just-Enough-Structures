package com.finndog.justenoughstructures.network;

import static com.finndog.justenoughstructures.network.Codecs.readAnySizeNbt;
import static com.finndog.justenoughstructures.network.Codecs.readComponent;
import static com.finndog.justenoughstructures.network.Codecs.readList;
import static com.finndog.justenoughstructures.network.Codecs.readNullableId;
import static com.finndog.justenoughstructures.network.Codecs.writeComponent;
import static com.finndog.justenoughstructures.network.Codecs.writeList;
import static com.finndog.justenoughstructures.network.Codecs.writeNullableId;
import static com.finndog.justenoughstructures.network.LootCodecs.readOdds;
import static com.finndog.justenoughstructures.network.LootCodecs.writeOdds;

import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** The small messages the server sends, each a whole packet. */
public final class Messages {
    private static final int MAX_PACKED_IDS = 1 << 20;

    private Messages() {
    }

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
     * drops only the structure list. {@code features} is what else the server can do, as
     * {@link JesNetwork#FEATURE_FILE_EDITOR} and so on added up; one from before those sends none.
     */
    public record BrowserSettings(int locatePermission, int teleportPermission, boolean reloaded, boolean compassSearch, boolean packTools,
                                  boolean structuresChanged, int features) {
    }

    public static void writeBrowserSettings(FriendlyByteBuf buf, BrowserSettings settings) {
        buf.writeVarInt(settings.locatePermission());
        buf.writeVarInt(settings.teleportPermission());
        buf.writeBoolean(settings.reloaded());
        buf.writeBoolean(settings.compassSearch());
        buf.writeBoolean(settings.packTools());
        buf.writeBoolean(settings.structuresChanged());
        // After the rest, where a JES from before this stops reading.
        buf.writeVarInt(settings.features());
    }

    public static BrowserSettings readBrowserSettings(FriendlyByteBuf buf) {
        int locate = buf.readVarInt();
        int teleport = buf.readVarInt();
        boolean reloaded = buf.readBoolean();
        boolean compass = buf.readBoolean();
        boolean packTools = buf.readBoolean();
        boolean structuresChanged = buf.readBoolean();
        return new BrowserSettings(locate, teleport, reloaded, compass, packTools, structuresChanged, buf.isReadable() ? buf.readVarInt() : 0);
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
}
