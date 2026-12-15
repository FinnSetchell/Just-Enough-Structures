package com.finndog.justenoughstructures.network;

import static com.finndog.justenoughstructures.network.CatalogCodecs.readCatalog;
import static com.finndog.justenoughstructures.network.CatalogCodecs.readInfo;
import static com.finndog.justenoughstructures.network.CatalogCodecs.writeCatalog;
import static com.finndog.justenoughstructures.network.CatalogCodecs.writeInfo;
import static com.finndog.justenoughstructures.network.Codecs.readComponent;
import static com.finndog.justenoughstructures.network.Codecs.readList;
import static com.finndog.justenoughstructures.network.Codecs.readMap;
import static com.finndog.justenoughstructures.network.Codecs.writeComponent;
import static com.finndog.justenoughstructures.network.Codecs.writeList;
import static com.finndog.justenoughstructures.network.Codecs.writeMap;

import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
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
        List<BlockPatches.Patch> blocks = readList(buf, PackToolsCodecs::readBlock);
        List<MobPatches.Patch> mobs = readList(buf, PackToolsCodecs::readMob);
        List<Misfits.Misfit> misfits = readList(buf, PackToolsCodecs::readMisfit);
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
        return new PackToolsState(settings, pending, overrides, patches, spawners, blocks, mobs, misfits, structures, hidden, tables, names);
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

    /** A block, or none. */
    private static void writeState(FriendlyByteBuf buf, BlockState state) {
        buf.writeBoolean(state != null);
        if (state != null) {
            buf.writeNbt(NbtUtils.writeBlockState(state));
        }
    }

    private static BlockState readState(FriendlyByteBuf buf) {
        return buf.readBoolean() ? NbtUtils.readBlockState(Regs.getter(BuiltInRegistries.BLOCK), Codecs.readAnySizeNbt(buf)) : null;
    }

    private static void writeNullableNbt(FriendlyByteBuf buf, CompoundTag tag) {
        buf.writeBoolean(tag != null);
        if (tag != null) {
            buf.writeNbt(tag);
        }
    }

    private static CompoundTag readNullableNbt(FriendlyByteBuf buf) {
        return buf.readBoolean() ? Codecs.readAnySizeNbt(buf) : null;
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
}
