package com.finndog.justenoughstructures.network;

import static com.finndog.justenoughstructures.network.CatalogCodecs.readCatalog;
import static com.finndog.justenoughstructures.network.CatalogCodecs.readInfo;
import static com.finndog.justenoughstructures.network.CatalogCodecs.writeCatalog;
import static com.finndog.justenoughstructures.network.CatalogCodecs.writeInfo;
import static com.finndog.justenoughstructures.network.Codecs.readComponent;
import static com.finndog.justenoughstructures.network.Codecs.readList;
import static com.finndog.justenoughstructures.network.Codecs.readMap;
import static com.finndog.justenoughstructures.network.Codecs.readNullableNbt;
import static com.finndog.justenoughstructures.network.Codecs.readState;
import static com.finndog.justenoughstructures.network.Codecs.writeComponent;
import static com.finndog.justenoughstructures.network.Codecs.writeList;
import static com.finndog.justenoughstructures.network.Codecs.writeMap;
import static com.finndog.justenoughstructures.network.Codecs.writeNullableNbt;
import static com.finndog.justenoughstructures.network.Codecs.writeState;

import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.loot.PoolLinks;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.Choices;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.overrides.Standing;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.PieceSpots;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.finndog.justenoughstructures.server.StructureFileList;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Pack tools as it's sent: the server's rules, everything Pack tools shows, and loot tables being edited. */
public final class PackToolsCodecs {
    /** Maximum length of the player notes Pack tools sends. */
    public static final int MAX_NOTES = 8192;

    private PackToolsCodecs() {
    }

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
        writeList(buf, state.blocks(), PackToolsCodecs::writeBlock);
        writeList(buf, state.mobs(), PackToolsCodecs::writeMob);
        writeList(buf, state.misfits(), PackToolsCodecs::writeMisfit);
        writeMap(buf, state.pieceStructures(), FriendlyByteBuf::writeResourceLocation, (b, ids) -> writeList(b, ids, FriendlyByteBuf::writeResourceLocation));
        buf.writeVarInt(state.structures().size());
        state.structures().forEach((id, written) -> {
            buf.writeResourceLocation(id);
            writeInfo(buf, written.info());
            buf.writeBoolean(written.fromPack());
        });
        writeCatalog(buf, state.hidden());
        writeList(buf, state.tables(), FriendlyByteBuf::writeResourceLocation);
        writeMap(buf, state.names(), FriendlyByteBuf::writeUtf, (b, ids) -> writeList(b, ids, FriendlyByteBuf::writeResourceLocation));
        // After the rest, where JES 1.4.2 and older stop reading.
        writeList(buf, state.files(), PackToolsCodecs::writeRow);
        buf.writeBoolean(state.scanned());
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
        List<BlockPatches.Patch> blocks = readList(buf, PackToolsCodecs::readBlock);
        List<MobPatches.Patch> mobs = readList(buf, PackToolsCodecs::readMob);
        List<Misfits.Misfit> misfits = readList(buf, PackToolsCodecs::readMisfit);
        Map<ResourceLocation, List<ResourceLocation>> pieceStructures = readMap(buf, FriendlyByteBuf::readResourceLocation,
                b -> readList(b, FriendlyByteBuf::readResourceLocation));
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
        List<StructureFileList.Row> files = buf.isReadable() ? readList(buf, PackToolsCodecs::readRow) : List.of();
        boolean scanned = !buf.isReadable() || buf.readBoolean();
        return new PackToolsState(settings, pending, overrides, patches, spawners, blocks, mobs, misfits, pieceStructures, structures, hidden, tables, names, files, scanned);
    }

    /** A changed block; a block goes by name rather than numeric id, as in a captured structure. */
    private static void writeBlock(FriendlyByteBuf buf, BlockPatches.Patch patch) {
        buf.writeResourceLocation(patch.template());
        buf.writeVarInt(patch.palette());
        buf.writeBlockPos(patch.pos());
        writeState(buf, patch.original());
        writeNullableNbt(buf, patch.originalNbt());
        writeState(buf, patch.block());
        writeNullableNbt(buf, patch.nbt());
    }

    private static BlockPatches.Patch readBlock(FriendlyByteBuf buf) {
        return new BlockPatches.Patch(buf.readResourceLocation(), buf.readVarInt(), buf.readBlockPos(), readState(buf), readNullableNbt(buf), readState(buf),
                readNullableNbt(buf));
    }

    private static void writeMob(FriendlyByteBuf buf, MobPatches.Patch patch) {
        buf.writeResourceLocation(patch.template());
        buf.writeBlockPos(patch.pos());
        buf.writeResourceLocation(patch.type());
        buf.writeDouble(patch.at().x);
        buf.writeDouble(patch.at().y);
        buf.writeDouble(patch.at().z);
        writeNullableNbt(buf, patch.nbt());
    }

    private static MobPatches.Patch readMob(FriendlyByteBuf buf) {
        return new MobPatches.Patch(buf.readResourceLocation(), buf.readBlockPos(), buf.readResourceLocation(), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                readNullableNbt(buf));
    }

    /** A change that doesn't fit. What it was made against and what's there now can be long block entity data, so they go as text of any length. */
    private static void writeMisfit(FriendlyByteBuf buf, Misfits.Misfit misfit) {
        buf.writeResourceLocation(misfit.template());
        buf.writeEnum(misfit.kind());
        buf.writeVarInt(misfit.palette() + 1);
        buf.writeBlockPos(misfit.pos());
        writeText(buf, misfit.made());
        writeText(buf, misfit.now());
        buf.writeEnum(misfit.reason());
    }

    private static Misfits.Misfit readMisfit(FriendlyByteBuf buf) {
        return new Misfits.Misfit(buf.readResourceLocation(), buf.readEnum(Misfits.Kind.class), buf.readVarInt() - 1, buf.readBlockPos(), readText(buf), readText(buf),
                buf.readEnum(Misfits.Reason.class));
    }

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

    /** One of a structure's files for the editor, as {@link TableReply} has a loot table, and how its edit stands. */
    public record FileReply(TableReply file, Standing standing) {
    }

    public static void writeFile(FriendlyByteBuf buf, FileReply reply) {
        writeTable(buf, reply.file());
        writeStanding(buf, reply.standing());
    }

    public static FileReply readFile(FriendlyByteBuf buf) {
        return new FileReply(readTable(buf), readStanding(buf));
    }

    private static void writeStanding(FriendlyByteBuf buf, Standing standing) {
        buf.writeEnum(standing.use());
        buf.writeBoolean(standing.why() != null);
        if (standing.why() != null) {
            writeComponent(buf, standing.why());
        }
    }

    private static Standing readStanding(FriendlyByteBuf buf) {
        Standing.Use use = buf.readEnum(Standing.Use.class);
        return new Standing(use, buf.readBoolean() ? readComponent(buf) : null);
    }

    private static void writeRow(FriendlyByteBuf buf, StructureFileList.Row row) {
        buf.writeEnum(row.kind());
        buf.writeResourceLocation(row.id());
        buf.writeEnum(row.status());
        writeStanding(buf, row.standing());
        buf.writeBoolean(row.copyable());
        writeList(buf, row.users(), FriendlyByteBuf::writeResourceLocation);
    }

    private static StructureFileList.Row readRow(FriendlyByteBuf buf) {
        return new StructureFileList.Row(buf.readEnum(StructureFiles.Kind.class), buf.readResourceLocation(), buf.readEnum(LootOverrides.Status.class),
                readStanding(buf), buf.readBoolean(), readList(buf, FriendlyByteBuf::readResourceLocation));
    }

    /** A structure's files for the editor's list, or the reason they can't be shown. */
    public record FilesReply(StructureFileList.Files files, Component problem) {
    }

    public static void writeFiles(FriendlyByteBuf buf, FilesReply reply) {
        buf.writeBoolean(reply.problem() != null);
        if (reply.problem() != null) {
            writeComponent(buf, reply.problem());
            return;
        }
        buf.writeBoolean(reply.files().scanned());
        writeList(buf, reply.files().rows(), PackToolsCodecs::writeRow);
        writeMap(buf, reply.files().names(), FriendlyByteBuf::writeUtf, (b, ids) -> writeList(b, ids, FriendlyByteBuf::writeResourceLocation));
        writeList(buf, reply.files().links(), (b, link) -> {
            b.writeResourceLocation(link.from());
            b.writeResourceLocation(link.to());
            b.writeBoolean(link.processors());
        });
    }

    public static FilesReply readFiles(FriendlyByteBuf buf) {
        if (buf.readBoolean()) {
            return new FilesReply(null, readComponent(buf));
        }
        boolean scanned = buf.readBoolean();
        return new FilesReply(new StructureFileList.Files(readList(buf, PackToolsCodecs::readRow), scanned,
                readMap(buf, FriendlyByteBuf::readUtf, b -> readList(b, FriendlyByteBuf::readResourceLocation)),
                readList(buf, b -> new PoolLinks.Link(b.readResourceLocation(), b.readResourceLocation(), b.readBoolean()))), null);
    }

    /** An edited structure file sent to the server. */
    public record FileDraft(StructureFiles.Kind kind, String was, Draft draft) {
    }

    public static void writeFileDraft(FriendlyByteBuf buf, StructureFiles.Kind kind, String was, ResourceLocation id, String json) {
        buf.writeEnum(kind);
        buf.writeUtf(was);
        writeDraft(buf, id, json);
    }

    public static FileDraft readFileDraft(FriendlyByteBuf buf) {
        return new FileDraft(buf.readEnum(StructureFiles.Kind.class), buf.readUtf(), readDraft(buf));
    }

    /** A file for {@code structure} to have its own copy of, which starts as the draft. */
    public record CopyDraft(StructureFiles.Kind kind, ResourceLocation structure, Draft draft) {
    }

    public static void writeCopyDraft(FriendlyByteBuf buf, StructureFiles.Kind kind, ResourceLocation structure, ResourceLocation id, String json) {
        buf.writeEnum(kind);
        buf.writeResourceLocation(structure);
        writeDraft(buf, id, json);
    }

    public static CopyDraft readCopyDraft(FriendlyByteBuf buf) {
        return new CopyDraft(buf.readEnum(StructureFiles.Kind.class), buf.readResourceLocation(), readDraft(buf));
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

    /** Places in an edit plot, for the Your changes list's Undo. */
    public static void writePlaces(FriendlyByteBuf buf, List<BlockPos> places) {
        writeList(buf, places, (b, pos) -> b.writeBlockPos(pos));
    }

    public static List<BlockPos> readPlaces(FriendlyByteBuf buf) {
        return readList(buf, b -> b.readBlockPos());
    }

    public static void writeChoices(FriendlyByteBuf buf, List<Choices.Pick> picks) {
        writeList(buf, picks, (b, pick) -> {
            b.writeEnum(pick.kind());
            b.writeResourceLocation(pick.template());
            b.writeVarInt(pick.palette());
            b.writeBlockPos(pick.pos());
            b.writeEnum(pick.choice());
        });
    }

    public static List<Choices.Pick> readChoices(FriendlyByteBuf buf) {
        return readList(buf, b -> new Choices.Pick(b.readEnum(Misfits.Kind.class), b.readResourceLocation(), b.readVarInt(), b.readBlockPos(),
                b.readEnum(Choices.Choice.class)));
    }

    /**
     * One palette of a piece, as the server has it loaded: its size and each block in it, with its data.
     * No blocks when the server hasn't got the piece or palette, or it's too big to show.
     */
    public record Piece(ResourceLocation template, int palette, Vec3i size, List<PieceBlock> blocks) {
    }

    public record PieceBlock(BlockPos pos, BlockState state, CompoundTag nbt) {
    }

    public static void writePiece(FriendlyByteBuf buf, Piece piece) {
        buf.writeResourceLocation(piece.template());
        buf.writeVarInt(piece.palette());
        buf.writeVarInt(piece.size().getX());
        buf.writeVarInt(piece.size().getY());
        buf.writeVarInt(piece.size().getZ());
        writeList(buf, piece.blocks(), (b, block) -> {
            b.writeBlockPos(block.pos());
            writeState(b, block.state());
            writeNullableNbt(b, block.nbt());
        });
    }

    public static Piece readPiece(FriendlyByteBuf buf) {
        ResourceLocation template = buf.readResourceLocation();
        int palette = buf.readVarInt();
        Vec3i size = new Vec3i(buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        return new Piece(template, palette, size, readList(buf, b -> new PieceBlock(b.readBlockPos(), readState(b), readNullableNbt(b))));
    }

    /** The containers and spawners in each structure's pieces, for Pack tools' Not edited lists. */
    public static void writeSpots(FriendlyByteBuf buf, PieceSpots.Spots spots) {
        buf.writeBoolean(spots.ready());
        buf.writeVarInt(spots.structures().size());
        spots.structures().forEach((structure, pieces) -> {
            buf.writeResourceLocation(structure);
            buf.writeVarInt(pieces.size());
            pieces.forEach(buf::writeResourceLocation);
        });
        buf.writeVarInt(spots.pieces().size());
        spots.pieces().forEach((piece, list) -> {
            buf.writeResourceLocation(piece);
            buf.writeVarInt(list.size());
            for (PieceSpots.Spot spot : list) {
                buf.writeBlockPos(spot.pos());
                buf.writeResourceLocation(spot.block());
                buf.writeBoolean(spot.spawner());
                buf.writeUtf(spot.what());
                buf.writeVarInt(spot.others());
            }
        });
    }

    public static PieceSpots.Spots readSpots(FriendlyByteBuf buf) {
        boolean ready = buf.readBoolean();
        Map<ResourceLocation, List<ResourceLocation>> structures = new TreeMap<>();
        int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            ResourceLocation structure = buf.readResourceLocation();
            int size = buf.readVarInt();
            List<ResourceLocation> pieces = new ArrayList<>(size);
            for (int p = 0; p < size; p++) {
                pieces.add(buf.readResourceLocation());
            }
            structures.put(structure, pieces);
        }
        Map<ResourceLocation, List<PieceSpots.Spot>> pieces = new TreeMap<>();
        count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            ResourceLocation piece = buf.readResourceLocation();
            int size = buf.readVarInt();
            List<PieceSpots.Spot> list = new ArrayList<>(size);
            for (int s = 0; s < size; s++) {
                list.add(new PieceSpots.Spot(buf.readBlockPos(), buf.readResourceLocation(), buf.readBoolean(), buf.readUtf(), buf.readVarInt()));
            }
            pieces.put(piece, list);
        }
        return new PieceSpots.Spots(ready, structures, pieces);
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
}
