package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.network.chat.Component;

/**
 * What a structure's definition and its sets say, as label and value rows: the browser's details
 * and the structure's page in Pack tools.
 */
final class StructureDetails {
    /** Rows under a heading, by its key: "structure", "placement" or "layout". Each row is its label and value. */
    record Section(String title, List<String[]> rows) {
        Component heading() {
            return Component.translatable("screen.justenoughstructures.detail." + title);
        }
    }

    private static final List<String> PLACEMENT_KEYS = List.of("spacing", "separation", "salt", "frequency", "distance", "count");

    private StructureDetails() {
    }

    /**
     * The structure's definition, then how each of its sets places it. {@code text} writes a value
     * from the JSON as it's shown.
     */
    static List<Section> sections(StructureCatalog.Entry entry, Function<JsonElement, String> text) {
        List<Section> sections = new ArrayList<>();
        List<String[]> definition = new ArrayList<>();
        definition.add(row("id", entry.id().toString()));
        definition.add(row("type", entry.type() == null ? "?" : entry.type().toString()));
        JsonObject def = entry.definition();
        if (def != null) {
            definition.add(row("step", text.apply(def.get("step"))));
            definition.add(row("biomes", text.apply(def.get("biomes"))));
            if (def.has("start_pool")) {
                definition.add(row("start_pool", text.apply(def.get("start_pool"))));
            }
            if (def.has("size")) {
                definition.add(row("depth", text.apply(def.get("size"))));
            }
            definition.add(row("terrain", def.has("terrain_adaptation") ? text.apply(def.get("terrain_adaptation")) : "none"));
        }
        sections.add(new Section("structure", definition));
        for (StructureCatalog.SetInfo set : entry.sets()) {
            List<String[]> placement = new ArrayList<>();
            placement.add(row("set", set.setId().toString()));
            JsonObject p = set.placement();
            if (p != null) {
                placement.add(row("type", text.apply(p.get("type"))));
                for (String key : PLACEMENT_KEYS) {
                    if (p.has(key)) {
                        placement.add(row(key, text.apply(p.get(key))));
                    }
                }
            }
            sections.add(new Section("placement", placement));
        }
        return sections;
    }

    /** A row: the label for {@code key}, and the value. */
    static String[] row(String key, String value) {
        return new String[]{Component.translatable("screen.justenoughstructures.detail." + key).getString(), value};
    }
}
