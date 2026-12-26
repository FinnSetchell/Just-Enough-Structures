package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.finndog.justenoughstructures.server.StructureFileList;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Short names for a structure's files: the last part of a file's id, with its mod where that isn't the
 * structure's own. One named like another in the list, like a zombie village's houses, has its folder's
 * name in front. They're worked out once for a list of files.
 */
final class StructureFileNames {
    private static final String EMPTY = "minecraft:empty";

    private final ResourceLocation structure;
    private final List<StructureFileList.Row> rows;
    private final Map<StructureEdit.Key, String> names = new HashMap<>();

    StructureFileNames(ResourceLocation structure, List<StructureFileList.Row> rows) {
        this.structure = structure;
        this.rows = List.copyOf(rows);
    }

    String of(Kind kind, ResourceLocation id) {
        return names.computeIfAbsent(new StructureEdit.Key(kind, id), key -> name(kind, id));
    }

    /** Whether the server lists the file, so it's there even if the game hasn't loaded it yet. One only opened here has no users. */
    boolean listed(Kind kind, ResourceLocation id) {
        return rows.stream().anyMatch(row -> row.kind() == kind && row.id().equals(id) && !row.users().isEmpty());
    }

    private String name(Kind kind, ResourceLocation id) {
        if (id.toString().equals(EMPTY)) {
            return text("piece_nothing").getString();
        }
        if (kind == Kind.STRUCTURE) {
            return StructureNames.structure(id);
        }
        String path = id.getPath();
        int own = path.indexOf(StructureFileList.OWN_COPY);
        if (own >= 0) {
            path = path.substring(own + StructureFileList.OWN_COPY.length());
        }
        int last = path.lastIndexOf('/');
        String name = path.substring(last + 1);
        String ending = "/" + name;
        if (last > 0 && own < 0 && rows.stream().anyMatch(other -> other.kind() == kind && !other.id().equals(id) && endsLike(other.id(), ending))) {
            name = path.substring(path.lastIndexOf('/', last - 1) + 1).replace('/', '_');
        }
        String shown = StructureNames.pretty(name);
        if (own >= 0) {
            shown = text("own_copy", shown).getString();
        }
        String mod = id.getNamespace();
        return mod.equals(structure.getNamespace()) ? shown : shown + " (" + StructureNames.mod(mod) + ")";
    }

    private static boolean endsLike(ResourceLocation id, String ending) {
        return id.getPath().endsWith(ending) && !id.getPath().contains(StructureFileList.OWN_COPY);
    }

    /** What a pool's piece is called: its template's name, a feature's, or nothing for the empty one. */
    static String piece(JsonElement element) {
        String type = StructureDefaults.full(JsonPaths.string(element, "element_type", ""));
        if (type.equals("minecraft:empty_pool_element")) {
            return text("piece_nothing").getString();
        }
        for (String key : List.of("location", "feature")) {
            String id = JsonPaths.string(element, key, "");
            if (!id.isEmpty()) {
                return StructureNames.pretty(id.substring(Math.max(id.lastIndexOf('/'), id.indexOf(':')) + 1));
            }
        }
        JsonArray inside = JsonPaths.array(element, "elements");
        if (inside != null && !inside.isEmpty()) {
            return inside.size() == 1 ? piece(inside.get(0)) : text("piece_and_more", piece(inside.get(0)), inside.size() - 1).getString();
        }
        return text("piece_new").getString();
    }

    static String processor(JsonElement processor) {
        String type = StructureDefaults.full(JsonPaths.string(processor, "processor_type", ""));
        String name = LootOptions.PROCESSOR_TYPES.name(type);
        return name != null ? name : type;
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("screen.justenoughstructures.files." + key, args);
    }
}
