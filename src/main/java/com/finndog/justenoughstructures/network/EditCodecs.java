package com.finndog.justenoughstructures.network;

import static com.finndog.justenoughstructures.network.Codecs.readList;
import static com.finndog.justenoughstructures.network.Codecs.readNullableNbt;
import static com.finndog.justenoughstructures.network.Codecs.readState;
import static com.finndog.justenoughstructures.network.Codecs.writeList;
import static com.finndog.justenoughstructures.network.Codecs.writeNullableNbt;
import static com.finndog.justenoughstructures.network.Codecs.writeState;

import com.finndog.justenoughstructures.server.PlacedStructure;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/** The changes in an edit plot as they're sent, for the list a player looks over before saving. */
public final class EditCodecs {
    private EditCodecs() {
    }

    /**
     * The changes to {@code structure}: where the structure stands in the plot, without the grid of
     * pieces beside it, each change, those a save leaves out too, and each place in {@code shown}
     * that a kept change shows, for the preview, then the mobs added or taken out. An {@code update} only
     * brings a list already open up to date, as after an undo or a save by anyone editing the structure.
     */
    public record Changes(ResourceLocation structure, BoundingBox shown, List<PlacedStructure.Listed> listed,
                          List<PlacedStructure.Listed> copies, List<PlacedStructure.ListedMob> mobs, boolean update) {
    }

    public static void write(FriendlyByteBuf buf, Changes changes) {
        buf.writeResourceLocation(changes.structure());
        BoundingBox box = changes.shown();
        buf.writeVarInt(box.minX());
        buf.writeVarInt(box.minY());
        buf.writeVarInt(box.minZ());
        buf.writeVarInt(box.maxX());
        buf.writeVarInt(box.maxY());
        buf.writeVarInt(box.maxZ());
        writeList(buf, changes.listed(), EditCodecs::writeChange);
        writeList(buf, changes.copies(), EditCodecs::writeChange);
        writeList(buf, changes.mobs(), EditCodecs::writeMob);
        buf.writeBoolean(changes.update());
    }

    public static Changes read(FriendlyByteBuf buf) {
        ResourceLocation structure = buf.readResourceLocation();
        BoundingBox shown = new BoundingBox(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        List<PlacedStructure.Listed> listed = readList(buf, EditCodecs::readChange);
        List<PlacedStructure.Listed> copies = readList(buf, EditCodecs::readChange);
        List<PlacedStructure.ListedMob> mobs = readList(buf, EditCodecs::readMob);
        return new Changes(structure, shown, listed, copies, mobs, buf.readBoolean());
    }

    /** A mob added or taken out; its data can be long, so it goes with no size limit. */
    private static void writeMob(FriendlyByteBuf buf, PlacedStructure.ListedMob mob) {
        buf.writeResourceLocation(mob.template());
        buf.writeVarInt(mob.palette());
        buf.writeResourceLocation(mob.type());
        buf.writeDouble(mob.local().x());
        buf.writeDouble(mob.local().y());
        buf.writeDouble(mob.local().z());
        writeNullableNbt(buf, mob.data());
        buf.writeBoolean(mob.added());
    }

    private static PlacedStructure.ListedMob readMob(FriendlyByteBuf buf) {
        return new PlacedStructure.ListedMob(buf.readResourceLocation(), buf.readVarInt(), buf.readResourceLocation(),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), readNullableNbt(buf), buf.readBoolean());
    }

    /** A change; its block entity data can be long, so it goes with no size limit. */
    private static void writeChange(FriendlyByteBuf buf, PlacedStructure.Listed change) {
        buf.writeBlockPos(change.world());
        buf.writeBoolean(change.spot() != null);
        if (change.spot() != null) {
            buf.writeResourceLocation(change.spot().template());
            buf.writeVarInt(change.spot().palette());
            buf.writeBlockPos(change.spot().local());
        }
        buf.writeEnum(change.kind());
        writeState(buf, change.before());
        writeNullableNbt(buf, change.beforeData());
        writeState(buf, change.after());
        writeNullableNbt(buf, change.afterData());
        writeState(buf, change.inPiece());
        writeState(buf, change.wasInPiece());
    }

    private static PlacedStructure.Listed readChange(FriendlyByteBuf buf) {
        return new PlacedStructure.Listed(buf.readBlockPos(),
                buf.readBoolean() ? new PlacedStructure.Spot(buf.readResourceLocation(), buf.readVarInt(), buf.readBlockPos()) : null,
                buf.readEnum(PlacedStructure.Kind.class), readState(buf), readNullableNbt(buf), readState(buf), readNullableNbt(buf), readState(buf), readState(buf));
    }
}
