package com.finndog.justenoughstructures.network;

import static com.finndog.justenoughstructures.network.Codecs.readComponent;
import static com.finndog.justenoughstructures.network.Codecs.readJson;
import static com.finndog.justenoughstructures.network.Codecs.readList;
import static com.finndog.justenoughstructures.network.Codecs.readMap;
import static com.finndog.justenoughstructures.network.Codecs.readNullableId;
import static com.finndog.justenoughstructures.network.Codecs.writeComponent;
import static com.finndog.justenoughstructures.network.Codecs.writeJson;
import static com.finndog.justenoughstructures.network.Codecs.writeList;
import static com.finndog.justenoughstructures.network.Codecs.writeMap;
import static com.finndog.justenoughstructures.network.Codecs.writeNullableId;

import com.finndog.justenoughstructures.catalog.Availability;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.overrides.StructureNameFiles;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** The structure list as it's sent: each structure, the names saved in Pack tools and the structure tags. */
public final class CatalogCodecs {
    private CatalogCodecs() {
    }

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

    static void writeInfo(FriendlyByteBuf buf, StructureInfo info) {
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

    static StructureInfo readInfo(FriendlyByteBuf buf) {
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
}
