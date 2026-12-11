package com.finndog.justenoughstructures.network;

import static com.finndog.justenoughstructures.network.Codecs.compounds;
import static com.finndog.justenoughstructures.network.Codecs.readAnySizeNbt;
import static com.finndog.justenoughstructures.network.Codecs.readComponent;
import static com.finndog.justenoughstructures.network.Codecs.writeComponent;

import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.SandboxTerrain;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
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
import net.minecraft.world.level.block.state.BlockState;

/** A captured structure as it's sent and kept: the reply to a capture request, and its blocks. */
public final class CaptureCodecs {
    private CaptureCodecs() {
    }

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
}
