package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The form for the files that make up a structure: the structure, its set, a template pool, a processor
 * list and its biomes. The game's own settings get proper fields. Anything else, like a mod's kind of
 * piece or processor, gets a field for each setting its JSON has, by what that setting holds.
 */
final class StructureForm extends JsonForm<StructureForm.Host> {
    /** Callbacks from the form to the editor screen, beyond the form's own. */
    interface Host extends JsonForm.Host {
        StructureFiles.Kind kind();

        /** The file as the mod has it, or null if no mod has it. */
        JsonObject original();

        /** Shows a piece of the pool or a processor of the list, or with -1 the file itself. */
        void pickPart(int index);

        /** Shows another file, adding it to the list if it isn't there. */
        void openFile(StructureFiles.Kind kind, String id);
    }

    private static final int SHORT = 54;
    /** How deep settings inside a mod's settings get their own fields. Deeper ones are shown as JSON. */
    private static final int DEEPEST = 5;
    private static final List<String> ANCHORS = List.of("absolute", "above_bottom", "below_top");
    private static final List<String> SPREAD_HEIGHTS = List.of("minecraft:uniform", "minecraft:trapezoid", "minecraft:biased_to_bottom",
            "minecraft:very_biased_to_bottom");

    StructureForm(Font font, ToolsUi ui, Host host) {
        super(font, ui, host);
    }

    private static Component say(String key, Object... args) {
        return Component.translatable("screen.justenoughstructures.files." + key, args);
    }

    @Override
    Component label(String key) {
        return say("field." + key);
    }

    @Override
    String helpKey(String key) {
        return "screen.justenoughstructures.files.help." + key;
    }

    /** Draws the file's card, or with {@code part} from 0 the card of one piece or processor. Returns the y below it. */
    int render(GuiGraphics g, int x, int y, int w, int part) {
        labelW = Math.max(56, Math.min(110, w / 3));
        return switch (host.kind()) {
            case STRUCTURE -> structure(g, x, y, w);
            case SET -> set(g, x, y, w);
            case POOL -> part < 0 ? pool(g, x, y, w) : piece(g, x, y, w, part);
            case PROCESSORS -> part < 0 ? processors(g, x, y, w) : processor(g, x, y, w, part);
            case BIOMES -> biomes(g, x, y, w);
        };
    }

    /** Unlike a loot table's, a list left empty here stays, as the game wants most of them there. */
    @Override
    void remove(String path) {
        int index = JsonPaths.indexIn(draft(), path);
        if (index < 0) {
            super.remove(path);
            return;
        }
        JsonPaths.array(draft(), path.substring(0, path.lastIndexOf('.'))).remove(index);
        host.changed();
    }

    // ------------------------------------------------------------------ the structure

    private static final List<String> STRUCTURE_KEYS = List.of("type", "biomes", "step", "terrain_adaptation", "spawn_overrides", "start_pool", "size",
            "start_height", "project_start_to_heightmap", "max_distance_from_center", "use_expansion_hack", "start_jigsaw_name");

    private int structure(GuiGraphics g, int x, int y, int w) {
        int top = y;
        y = head(g, x, y, w, say("card.structure"), null, null);
        y = kindRow(g, x, y, w, "type", LootOptions.STRUCTURE_TYPES, null);
        y = biomeRows(g, x, y, w);
        y = row(g, x, y, w, "step", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), "step", LootOptions.STEPS, false));
        y = row(g, x, y, w, "terrain_adaptation", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), "terrain_adaptation", LootOptions.TERRAIN, true));
        y = end(g, x, top, y, w) + 4;
        if (draft().has("start_pool")) {
            top = y;
            y = head(g, x, y, w, say("card.pieces"), null, null);
            y = row(g, x, y, w, "start_pool", (cx, cw) -> fileField(g, cx, cw, "start_pool", LootOptions.POOLS, StructureFiles.Kind.POOL));
            y = numberRow(g, x, y, w, "size", "size", Kind.INT);
            // Before 1.21.11 the distance is always one number; from then it can be one for each direction.
            if (JsonPaths.object(draft(), "max_distance_from_center") == null) {
                y = numberRow(g, x, y, w, "max_distance", "max_distance_from_center", Kind.INT);
            } else {
                y = labelled(g, x, y, w, label("max_distance").getString(), (cx, cw) -> raw(g, cx, y(), cw, "max_distance_from_center"));
            }
            y = height(g, x, y, w, "start_height", "start_height");
            y = row(g, x, y, w, "heightmap", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), "project_start_to_heightmap", LootOptions.HEIGHTMAPS, true));
            y = row(g, x, y, w, "start_jigsaw", (cx, cw) -> text(g, cx, y(), cw, "start_jigsaw_name", true));
            y = row(g, x, y, w, "expansion_hack", (cx, cw) -> check(g, cx, y(), "use_expansion_hack", false));
            y = end(g, x, top, y, w) + 4;
        }
        y = spawns(g, x, y, w) + 4;
        return others(g, x, y, w, "", STRUCTURE_KEYS);
    }

    /** The biomes: a tag with a link to its file, one biome, or a list of them. */
    private int biomeRows(GuiGraphics g, int x, int y, int w) {
        if (draft().get("biomes") instanceof JsonArray) {
            return idList(g, x, y, w, "biomes", "biomes", LootOptions.BIOMES, null);
        }
        return row(g, x, y, w, "biomes", (cx, cw) -> {
            String current = JsonPaths.string(draft(), "biomes", "");
            boolean tag = current.startsWith("#");
            Component open = Component.translatable("screen.justenoughstructures.editor.open_table");
            int linkW = tag ? Gui.fineWidth(font, open.getString()) + 6 : 0;
            pick(g, cx, y(), cw - linkW, "biomes", LootOptions.BIOMES_OR_TAGS, false);
            if (tag) {
                ui.link(g, open, cx + cw - linkW + 6, y() + 3, true, () -> host.openFile(StructureFiles.Kind.BIOMES, current.substring(1)));
            }
        });
    }

    /** The mobs that spawn in the structure in place of its biome's, by group. */
    private int spawns(GuiGraphics g, int x, int y, int w) {
        JsonObject groups = JsonPaths.object(draft(), "spawn_overrides");
        int top = y;
        List<String> left = new ArrayList<>();
        LootOptions.SPAWN_GROUPS.list().forEach(o -> {
            if (groups == null || !groups.has(o.id())) {
                left.add(o.id());
            }
        });
        int linkX = x + w - 4 - Gui.fineWidth(font, text("add").getString());
        y = head(g, x, y, w, say("card.spawns"), left.isEmpty() ? null : text("add"), () -> host.choose(new int[]{linkX - 80, headY(), 100, FIELD}, left,
                id -> nameOf(LootOptions.SPAWN_GROUPS, id), "", id -> {
                    JsonObject fresh = object("bounding_box", "full");
                    fresh.add("spawns", new JsonArray());
                    set(at("spawn_overrides", id), fresh);
                }));
        if (groups == null || groups.size() == 0) {
            Gui.fine(g, font, say("spawns_none").getString(), x + 4, y + 2, Gui.labelSoft());
            return end(g, x, top, y + Gui.fineLine(font) + 4, w);
        }
        for (String group : List.copyOf(groups.keySet())) {
            String path = at("spawn_overrides", JsonPaths.key(group));
            y = labelled(g, x, y, w, nameOf(LootOptions.SPAWN_GROUPS, group), (cx, cw) -> {
                choice(g, cx, y(), Math.min(cw - 14, 130), at(path, "bounding_box"), LootOptions.SPAWN_BOXES, false);
                removeX(g, cx + cw - 8, y(), () -> remove(path));
            });
            String list = at(path, "spawns");
            y = objectList(g, x + INDENT, y, w - INDENT * 2, "spawns", list, StructureForm::freshSpawn,
                    (cx, cy, cw, itemPath) -> {
                        cy = row(g, cx, cy, cw, "mob", (fx, fw) -> pick(g, fx, y(), fw, at(itemPath, "type"), LootOptions.ENTITY_TYPES, false));
                        cy = numberRow(g, cx, cy, cw, "weight", at(itemPath, "weight"), Kind.INT);
                        // From 26.3 it's one count, a number or a range.
                        if (JsonPaths.get(draft(), at(itemPath, "minCount")) != null) {
                            cy = numberRow(g, cx, cy, cw, "spawn_least", at(itemPath, "minCount"), Kind.INT);
                            cy = numberRow(g, cx, cy, cw, "spawn_most", at(itemPath, "maxCount"), Kind.INT);
                        }
                        return settings(g, cx, cy, cw, itemPath, Set.of("type", "weight", "minCount", "maxCount"), 1);
                    });
        }
        return end(g, x, top, y, w);
    }

    private static JsonObject freshSpawn() {
        //? if >=26.3 {
        /*return object("type", "minecraft:zombie", "weight", 1, "count", 1);
        *///?} else {
        return object("type", "minecraft:zombie", "weight", 1, "minCount", 1, "maxCount", 1);
        //?}
    }

    /** Where the card title being drawn is, for a list opened from it. */
    private int headY;

    private int headY() {
        return headY;
    }

    @Override
    int head(GuiGraphics g, int x, int y, int w, Component title, Component action, Runnable onAction) {
        if (action == null) {
            return super.head(g, x, y, w, title, null, null);
        }
        return super.head(g, x, y, w, title, action, () -> {
            headY = y;
            onAction.run();
        });
    }

    /** A height: a number from the world's bottom, top or zero, or a random one between two of those. */
    private int height(GuiGraphics g, int x, int y, int w, String key, String path) {
        JsonObject height = JsonPaths.object(draft(), path);
        String anchor = anchor(height);
        String type = height == null ? "" : full(JsonPaths.string(height, "type", ""));
        if (anchor == null && !SPREAD_HEIGHTS.contains(type)) {
            return row(g, x, y, w, key, (cx, cw) -> raw(g, cx, y(), cw, path));
        }
        List<String> options = new ArrayList<>(ANCHORS);
        options.addAll(SPREAD_HEIGHTS);
        y = row(g, x, y, w, key, (cx, cw) -> {
            int boxW = anchor == null ? Math.min(cw, 170) : Math.min(cw - SHORT - 4, 130);
            dropdown(g, cx, y(), boxW, path, options, id -> say("height." + id.substring(id.indexOf(':') + 1)).getString(), anchor == null ? type : anchor,
                    picked -> set(path, freshHeight(height, picked)));
            if (anchor != null) {
                number(g, cx + boxW + 4, y(), SHORT, at(path, anchor), Kind.INT, "0");
            }
        });
        if (anchor != null) {
            return y;
        }
        y = height(g, x + INDENT, y, w - INDENT, "height_least", at(path, "min_inclusive"));
        y = height(g, x + INDENT, y, w - INDENT, "height_most", at(path, "max_inclusive"));
        return settings(g, x + INDENT, y, w - INDENT, path, Set.of("type", "min_inclusive", "max_inclusive"), 1);
    }

    private static String anchor(JsonObject height) {
        return height == null || height.size() != 1 ? null : ANCHORS.stream().filter(height::has).findFirst().orElse(null);
    }

    private static JsonObject freshHeight(JsonObject from, String picked) {
        String anchor = anchor(from);
        if (ANCHORS.contains(picked)) {
            return object(picked, anchor == null ? 0 : from.get(anchor).getAsInt());
        }
        JsonObject out = object("type", picked);
        boolean range = from.has("min_inclusive") && from.has("max_inclusive");
        out.add("min_inclusive", range ? from.get("min_inclusive") : from.deepCopy());
        out.add("max_inclusive", range ? from.get("max_inclusive") : from.deepCopy());
        return out;
    }

    // ------------------------------------------------------------------ the set

    private int set(GuiGraphics g, int x, int y, int w) {
        int top = y;
        y = head(g, x, y, w, say("card.placement"), null, null);
        String type = full(JsonPaths.string(draft(), "placement.type", ""));
        y = kindRow(g, x, y, w, "placement.type", LootOptions.PLACEMENT_TYPES, null);
        List<String> shown = new ArrayList<>(List.of("type", "salt", "frequency", "frequency_reduction_method", "exclusion_zone", "locate_offset"));
        if (type.equals("minecraft:concentric_rings")) {
            y = numberRow(g, x, y, w, "ring_distance", "placement.distance", Kind.INT);
            y = numberRow(g, x, y, w, "ring_spread", "placement.spread", Kind.INT);
            y = numberRow(g, x, y, w, "ring_count", "placement.count", Kind.INT);
            y = row(g, x, y, w, "preferred_biomes", (cx, cw) -> pick(g, cx, y(), cw, "placement.preferred_biomes", LootOptions.BIOMES_OR_TAGS, false));
            shown.addAll(List.of("distance", "spread", "count", "preferred_biomes"));
        }
        // Most mods' kinds of placement are this one with more settings.
        if (type.equals("minecraft:random_spread") || JsonPaths.get(draft(), "placement.spacing") != null) {
            y = numberRow(g, x, y, w, "spacing", "placement.spacing", Kind.INT);
            y = numberRow(g, x, y, w, "separation", "placement.separation", Kind.INT);
            y = row(g, x, y, w, "spread_type", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), "placement.spread_type", LootOptions.SPREADS, true));
            shown.addAll(List.of("spacing", "separation", "spread_type"));
        }
        y = numberRow(g, x, y, w, "frequency", "placement.frequency", Kind.NUMBER);
        y = row(g, x, y, w, "frequency_method", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), "placement.frequency_reduction_method", LootOptions.REDUCTIONS, true));
        y = numberRow(g, x, y, w, "salt", "placement.salt", Kind.INT);
        y = settings(g, x, y, w, "placement", Set.copyOf(shown), 0);
        y = end(g, x, top, y, w) + 4;

        top = y;
        boolean zone = JsonPaths.object(draft(), "placement.exclusion_zone") != null;
        y = head(g, x, y, w, say("card.exclusion"), text(zone ? "remove" : "add"), () -> set("placement.exclusion_zone",
                zone ? null : object("other_set", "minecraft:villages", "chunk_count", 10)));
        if (zone) {
            y = row(g, x, y, w, "other_set", (cx, cw) -> pick(g, cx, y(), cw, "placement.exclusion_zone.other_set", LootOptions.SETS, false));
            y = numberRow(g, x, y, w, "chunk_count", "placement.exclusion_zone.chunk_count", Kind.INT);
        }
        y = end(g, x, top, y, w) + 4;

        top = y;
        y = head(g, x, y, w, say("card.set_structures"), text("add"), () -> append("structures", object("structure", "", "weight", 1)));
        JsonArray structures = JsonPaths.array(draft(), "structures");
        for (int i = 0; structures != null && i < structures.size(); i++) {
            String path = at("structures", i);
            y = weighted(g, x, y, w, path, at(path, "weight"), share(structures, i), (cx, cw) -> pick(g, cx, y(), cw, at(path, "structure"), LootOptions.STRUCTURES, false));
        }
        y = end(g, x, top, y, w) + 4;
        return others(g, x, y, w, "", List.of("placement", "structures"));
    }

    // ------------------------------------------------------------------ pools

    private int pool(GuiGraphics g, int x, int y, int w) {
        int top = y;
        y = head(g, x, y, w, say("card.pool"), null, null);
        y = row(g, x, y, w, "fallback", (cx, cw) -> fileField(g, cx, cw, "fallback", LootOptions.POOLS, StructureFiles.Kind.POOL));
        y = settings(g, x, y, w, "", Set.of("name", "fallback", "elements"), 0);
        y = end(g, x, top, y, w) + 4;
        top = y;
        y = head(g, x, y, w, say("card.pool_pieces"), text("add"), () -> {
            append("elements", freshPiece());
            host.pickPart(size("elements") - 1);
        });
        JsonArray elements = JsonPaths.array(draft(), "elements");
        for (int i = 0; elements != null && i < elements.size(); i++) {
            int index = i;
            JsonElement element = JsonPaths.get(elements.get(i), "element");
            y = weighted(g, x, y, w, at("elements", i), at(at("elements", i), "weight"), share(elements, i), (cx, cw) -> partLink(g, cx, cw, pieceName(element), index));
        }
        return end(g, x, top, y, w);
    }

    static JsonObject freshPiece() {
        JsonObject element = object("element_type", "minecraft:single_pool_element", "location", "", "processors", "minecraft:empty", "projection", "rigid");
        JsonObject out = object("weight", 1);
        out.add("element", element);
        return out;
    }

    private int piece(GuiGraphics g, int x, int y, int w, int index) {
        String path = at("elements", index);
        if (JsonPaths.object(draft(), path) == null) {
            return pool(g, x, y, w);
        }
        int top = y;
        y = head(g, x, y, w, Component.literal(pieceName(JsonPaths.get(draft(), at(path, "element")))), say("all_pieces"), () -> host.pickPart(-1));
        JsonArray elements = JsonPaths.array(draft(), "elements");
        y = row(g, x, y, w, "weight", (cx, cw) -> {
            number(g, cx, y(), SHORT, at(path, "weight"), Kind.INT, "1");
            soft(g, cx + SHORT + 6, percent(share(elements, index)));
        });
        y = element(g, x, y, w, at(path, "element"), 0);
        y = end(g, x, top, y, w) + 4;
        return others(g, x, y, w, path, List.of("weight", "element"));
    }

    private int element(GuiGraphics g, int x, int y, int w, String path, int depth) {
        String typePath = at(path, "element_type");
        String type = full(JsonPaths.string(draft(), typePath, ""));
        y = kindRow(g, x, y, w, typePath, LootOptions.ELEMENT_TYPES, picked -> freshElement(JsonPaths.object(draft(), path), picked));
        if (type.equals("minecraft:empty_pool_element")) {
            return y;
        }
        List<String> shown = new ArrayList<>(List.of("element_type"));
        if (type.equals("minecraft:feature_pool_element")) {
            shown.add("feature");
            y = row(g, x, y, w, "feature", (cx, cw) -> pick(g, cx, y(), cw, at(path, "feature"), LootOptions.FEATURES, false));
        }
        if (type.equals("minecraft:list_pool_element") && depth < DEEPEST) {
            shown.add("elements");
            y = objectList(g, x, y, w, "pieces", at(path, "elements"), () -> freshPiece().getAsJsonObject("element"),
                    (cx, cy, cw, itemPath) -> element(g, cx, cy, cw, itemPath, depth + 1));
        }
        // Mods' kinds of piece mostly keep the game's names for these.
        if (JsonPaths.get(draft(), at(path, "location")) instanceof JsonPrimitive) {
            shown.add("location");
            y = row(g, x, y, w, "location", (cx, cw) -> pick(g, cx, y(), cw, at(path, "location"), LootOptions.PIECES, false));
        }
        JsonElement processors = JsonPaths.get(draft(), at(path, "processors"));
        if (processors instanceof JsonPrimitive) {
            shown.add("processors");
            y = row(g, x, y, w, "processors", (cx, cw) -> fileField(g, cx, cw, at(path, "processors"), LootOptions.PROCESSOR_LISTS, StructureFiles.Kind.PROCESSORS));
        } else if (JsonPaths.get(processors, "processors") instanceof JsonArray none && none.isEmpty()) {
            // The game writes no processors as an empty list in place of a file's id.
            shown.add("processors");
            y = row(g, x, y, w, "processors", (cx, cw) -> pickBox(g, cx, y(), cw, at(path, "processors"), "minecraft:empty", LootOptions.PROCESSOR_LISTS, picked -> {
                if (!picked.isBlank() && !full(picked.trim()).equals("minecraft:empty")) {
                    set(at(path, "processors"), new JsonPrimitive(picked.trim()));
                }
            }));
        }
        if (JsonPaths.get(draft(), at(path, "projection")) != null) {
            shown.add("projection");
            y = row(g, x, y, w, "projection", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), at(path, "projection"), LootOptions.PROJECTIONS, false));
        }
        return settings(g, x, y, w, path, Set.copyOf(shown), 0);
    }

    /** A piece of another kind, keeping what the two kinds share. */
    private static JsonObject freshElement(JsonObject from, String type) {
        List<String> singles = List.of("minecraft:single_pool_element", "minecraft:legacy_single_pool_element");
        if (singles.contains(type) && singles.contains(full(JsonPaths.string(from, "element_type", "")))) {
            // The same settings, so all of them stay.
            JsonObject same = from.deepCopy();
            same.addProperty("element_type", type);
            return same;
        }
        JsonObject out = object("element_type", type);
        String projection = JsonPaths.string(from, "projection", "rigid");
        switch (type) {
            case "minecraft:empty_pool_element" -> {
                return out;
            }
            case "minecraft:feature_pool_element" -> out.addProperty("feature", JsonPaths.string(from, "feature", ""));
            case "minecraft:list_pool_element" -> {
                JsonArray elements = new JsonArray();
                if (from.has("location")) {
                    elements.add(from.deepCopy());
                }
                out.add("elements", elements);
            }
            case "minecraft:single_pool_element", "minecraft:legacy_single_pool_element" -> {
                out.addProperty("location", JsonPaths.string(from, "location", ""));
                out.add("processors", from.has("processors") ? from.get("processors") : new JsonPrimitive("minecraft:empty"));
            }
            default -> {
                // A mod's kind: everything stays, for the mod to say what it wants.
                from.entrySet().forEach(e -> {
                    if (!e.getKey().equals("element_type")) {
                        out.add(e.getKey(), e.getValue().deepCopy());
                    }
                });
                return out;
            }
        }
        out.addProperty("projection", projection);
        return out;
    }

    /** What a pool's piece is called: its template's name, a feature's, or nothing for the empty one. */
    static String pieceName(JsonElement element) {
        String type = full(JsonPaths.string(element, "element_type", ""));
        if (type.equals("minecraft:empty_pool_element")) {
            return say("piece_nothing").getString();
        }
        for (String key : List.of("location", "feature")) {
            String id = JsonPaths.string(element, key, "");
            if (!id.isEmpty()) {
                return StructureNames.pretty(id.substring(Math.max(id.lastIndexOf('/'), id.indexOf(':')) + 1));
            }
        }
        JsonArray inside = JsonPaths.array(element, "elements");
        if (inside != null && !inside.isEmpty()) {
            return inside.size() == 1 ? pieceName(inside.get(0)) : say("piece_and_more", pieceName(inside.get(0)), inside.size() - 1).getString();
        }
        return say("piece_new").getString();
    }

    // ------------------------------------------------------------------ processors

    private int processors(GuiGraphics g, int x, int y, int w) {
        int top = y;
        y = head(g, x, y, w, say("card.processors"), text("add"), () -> {
            append("processors", freshProcessor("minecraft:rule"));
            host.pickPart(size("processors") - 1);
        });
        JsonArray list = JsonPaths.array(draft(), "processors");
        if (list == null || list.isEmpty()) {
            Gui.fine(g, font, say("processors_none").getString(), x + 4, y + 2, Gui.labelSoft());
            y += Gui.fineLine(font) + 4;
        }
        for (int i = 0; list != null && i < list.size(); i++) {
            int index = i;
            JsonElement processor = list.get(i);
            y = labelled(g, x, y, w, String.valueOf(i + 1), (cx, cw) -> {
                partLink(g, cx, cw - 12, processorName(processor), index);
                removeX(g, cx + cw - 8, y(), () -> remove(at("processors", index)));
            });
        }
        y = end(g, x, top, y, w) + 4;
        return others(g, x, y, w, "", List.of("processors"));
    }

    static String processorName(JsonElement processor) {
        return nameOf(LootOptions.PROCESSOR_TYPES, full(JsonPaths.string(processor, "processor_type", "")));
    }

    private int processor(GuiGraphics g, int x, int y, int w, int index) {
        String path = at("processors", index);
        if (JsonPaths.object(draft(), path) == null) {
            return processors(g, x, y, w);
        }
        int top = y;
        y = head(g, x, y, w, Component.literal(processorName(JsonPaths.get(draft(), path))), say("all_processors"), () -> host.pickPart(-1));
        y = processorFields(g, x, y, w, path, 0);
        return end(g, x, top, y, w);
    }

    private int processorFields(GuiGraphics g, int x, int y, int w, String path, int depth) {
        String typePath = at(path, "processor_type");
        String type = full(JsonPaths.string(draft(), typePath, ""));
        y = kindRow(g, x, y, w, typePath, LootOptions.PROCESSOR_TYPES, StructureForm::freshProcessor);
        List<String> shown = new ArrayList<>(List.of("processor_type"));
        switch (type) {
            case "minecraft:rule" -> {
                shown.add("rules");
                y = objectList(g, x, y, w, "rules", at(path, "rules"), StructureForm::freshRule, (cx, cy, cw, rule) -> {
                    cy = test(g, cx, cy, cw, "rule_input", at(rule, "input_predicate"), LootOptions.RULE_TESTS);
                    cy = test(g, cx, cy, cw, "rule_location", at(rule, "location_predicate"), LootOptions.RULE_TESTS);
                    cy = state(g, cx, cy, cw, "rule_output", at(rule, "output_state"));
                    return settings(g, cx, cy, cw, rule, Set.of("input_predicate", "location_predicate", "output_state"), 1);
                });
            }
            case "minecraft:block_rot" -> {
                shown.addAll(List.of("integrity", "rottable_blocks"));
                y = numberRow(g, x, y, w, "integrity", at(path, "integrity"), Kind.NUMBER);
                String blocks = at(path, "rottable_blocks");
                if (JsonPaths.get(draft(), blocks) instanceof JsonArray) {
                    y = idList(g, x, y, w, "rottable_blocks", blocks, LootOptions.BLOCKS, null);
                } else {
                    y = row(g, x, y, w, "rottable_blocks", (cx, cw) -> pick(g, cx, y(), cw, blocks, LootOptions.BLOCK_TAGS, true));
                }
            }
            case "minecraft:block_age" -> {
                shown.add("mossiness");
                y = numberRow(g, x, y, w, "mossiness", at(path, "mossiness"), Kind.NUMBER);
            }
            case "minecraft:block_ignore" -> {
                shown.add("blocks");
                y = objectList(g, x, y, w, "ignored_blocks", at(path, "blocks"), () -> object(STATE_ID, "minecraft:stone"),
                        (cx, cy, cw, block) -> state(g, cx, cy, cw, "block", block));
            }
            case "minecraft:gravity" -> {
                shown.addAll(List.of("heightmap", "offset"));
                y = row(g, x, y, w, "gravity_heightmap", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), at(path, "heightmap"), LootOptions.HEIGHTMAPS, false));
                y = numberRow(g, x, y, w, "gravity_offset", at(path, "offset"), Kind.INT);
            }
            case "minecraft:protected_blocks" -> {
                shown.add("value");
                y = row(g, x, y, w, "protected_blocks", (cx, cw) -> pick(g, cx, y(), cw, at(path, "value"), LootOptions.BLOCK_TAGS, false));
            }
            case "minecraft:capped" -> {
                shown.addAll(List.of("limit", "delegate"));
                y = row(g, x, y, w, "capped_limit", (cx, cw) -> raw(g, cx, y(), Math.min(cw, JsonPaths.object(draft(), at(path, "limit")) == null ? SHORT : cw), at(path, "limit")));
                if (depth < DEEPEST && JsonPaths.object(draft(), at(path, "delegate")) != null) {
                    int top = y;
                    int cx = x + INDENT;
                    y = head(g, cx, y, w - INDENT * 2, say("card.capped"), null, null);
                    y = end(g, cx, top, processorFields(g, cx, y, w - INDENT * 2, at(path, "delegate"), depth + 1), w - INDENT * 2) + 3;
                }
            }
            default -> {
            }
        }
        return settings(g, x, y, w, path, Set.copyOf(shown), 0);
    }

    static JsonObject freshProcessor(String type) {
        JsonObject out = object("processor_type", type);
        switch (type) {
            case "minecraft:rule" -> {
                JsonArray rules = new JsonArray();
                rules.add(freshRule());
                out.add("rules", rules);
            }
            case "minecraft:block_rot" -> out.addProperty("integrity", 0.9);
            case "minecraft:block_age" -> out.addProperty("mossiness", 0.1);
            case "minecraft:block_ignore" -> out.add("blocks", new JsonArray());
            case "minecraft:gravity" -> {
                out.addProperty("heightmap", "WORLD_SURFACE_WG");
                out.addProperty("offset", 0);
            }
            case "minecraft:protected_blocks" -> out.addProperty("value", "#minecraft:features_cannot_replace");
            case "minecraft:capped" -> {
                out.addProperty("limit", 1);
                out.add("delegate", freshProcessor("minecraft:rule"));
            }
            default -> {
            }
        }
        return out;
    }

    private static JsonObject freshRule() {
        JsonObject rule = new JsonObject();
        rule.add("input_predicate", object("predicate_type", "minecraft:block_match", "block", "minecraft:stone"));
        rule.add("location_predicate", object("predicate_type", "minecraft:always_true"));
        rule.add("output_state", blockState("minecraft:cobblestone", null));
        return rule;
    }

    /** A check on a block in a processor's rule: what kind it is, then what that kind looks for. */
    private int test(GuiGraphics g, int x, int y, int w, String key, String path, LootOptions.Source types) {
        if (JsonPaths.object(draft(), path) == null) {
            return row(g, x, y, w, key, (cx, cw) -> raw(g, cx, y(), cw, path));
        }
        String type = full(JsonPaths.string(draft(), at(path, "predicate_type"), ""));
        y = row(g, x, y, w, key, (cx, cw) -> choiceBox(g, cx, y(), Math.min(cw, 170), at(path, "predicate_type"), types, type, false, picked -> {
            if (!picked.equals(type)) {
                set(path, freshTest(JsonPaths.object(draft(), path), picked));
            }
        }));
        List<String> shown = new ArrayList<>(List.of("predicate_type"));
        if (JsonPaths.get(draft(), at(path, "block")) instanceof JsonPrimitive) {
            shown.add("block");
            y = row(g, x, y, w, "block", (cx, cw) -> pick(g, cx, y(), cw, at(path, "block"), LootOptions.BLOCKS_AND_AIR, false));
        }
        if (JsonPaths.get(draft(), at(path, "tag")) instanceof JsonPrimitive) {
            shown.add("tag");
            y = row(g, x, y, w, "tag", (cx, cw) -> pick(g, cx, y(), cw, at(path, "tag"), LootOptions.BLOCK_TAG_IDS, false));
        }
        if (JsonPaths.get(draft(), at(path, "block_state")) != null) {
            shown.add("block_state");
            y = state(g, x, y, w, "block", at(path, "block_state"));
        }
        if (JsonPaths.get(draft(), at(path, "probability")) != null) {
            shown.add("probability");
            y = numberRow(g, x, y, w, "probability", at(path, "probability"), Kind.NUMBER);
        }
        return settings(g, x, y, w, path, Set.copyOf(shown), 1);
    }

    private static JsonObject freshTest(JsonObject from, String type) {
        JsonObject out = object("predicate_type", type);
        String state = blockOf(from.get("block_state"));
        String block = JsonPaths.string(from, "block", state.isEmpty() ? "minecraft:stone" : state);
        String kind = type.substring(type.indexOf(':') + 1);
        switch (type.startsWith("minecraft:") ? kind : "") {
            case "block_match", "random_block_match" -> out.addProperty("block", block);
            case "blockstate_match", "random_blockstate_match" -> out.add("block_state", blockState(block, null));
            case "tag_match" -> out.addProperty("tag", JsonPaths.string(from, "tag", "minecraft:logs"));
            default -> {
            }
        }
        if (kind.startsWith("random_") && type.startsWith("minecraft:")) {
            out.add("probability", from.has("probability") ? from.get("probability") : new JsonPrimitive(0.5));
        }
        return out;
    }

    // A block as this version of the game writes it: from 26.3 just its id when it has no properties set.
    //? if >=26.3 {
    /*private static final String STATE_ID = "id";
    private static final String STATE_PROPERTIES = "properties";
    private static final boolean SHORT_STATES = true;
    *///?} else {
    private static final String STATE_ID = "Name";
    private static final String STATE_PROPERTIES = "Properties";
    private static final boolean SHORT_STATES = false;
    //?}

    /** The block a written block state is of, in either way of writing one, or nothing. */
    private static String blockOf(JsonElement state) {
        return state instanceof JsonPrimitive p && p.isString() ? p.getAsString()
                : JsonPaths.string(state, STATE_ID, "");
    }

    private static JsonElement blockState(String block, JsonObject properties) {
        boolean plain = properties == null || properties.size() == 0;
        if (plain && SHORT_STATES) {
            return new JsonPrimitive(block);
        }
        JsonObject out = object(STATE_ID, block);
        if (!plain) {
            out.add(STATE_PROPERTIES, properties);
        }
        return out;
    }

    /** A block and its properties, like which way it faces. */
    private int state(GuiGraphics g, int x, int y, int w, String key, String path) {
        JsonElement state = JsonPaths.get(draft(), path);
        String block = blockOf(state);
        if (state != null && block.isEmpty()) {
            return row(g, x, y, w, key, (cx, cw) -> raw(g, cx, y(), cw, path));
        }
        y = row(g, x, y, w, key, (cx, cw) -> pickBox(g, cx, y(), cw, path, block, LootOptions.BLOCKS_AND_AIR, picked -> {
            // Another block starts without properties, as this one's would be refused.
            if (!picked.isBlank() && !picked.trim().equals(block)) {
                set(path, blockState(picked.trim(), null));
            }
        }));
        JsonObject properties = JsonPaths.object(state, STATE_PROPERTIES);
        for (LootOptions.Option property : LootOptions.properties(block).list()) {
            String current = JsonPaths.string(properties, property.id(), "");
            y = labelled(g, x, y, w, StructureNames.pretty(property.id()), (cx, cw) -> choiceBox(g, cx, y(), Math.min(cw, 110), at(path, "#" + property.id()),
                    LootOptions.values(block, property.id()), current, true, picked -> {
                        JsonObject changed = properties == null ? new JsonObject() : properties.deepCopy();
                        if (picked.isEmpty()) {
                            changed.remove(property.id());
                        } else {
                            changed.addProperty(property.id(), picked);
                        }
                        set(path, blockState(block, changed));
                    }));
        }
        return y;
    }

    // ------------------------------------------------------------------ biomes

    private int biomes(GuiGraphics g, int x, int y, int w) {
        int top = y;
        y = head(g, x, y, w, say("card.biomes"), text("add"), () -> {
            pendingEdit = at("values", size("values"));
            append("values", new JsonPrimitive(""));
        });
        JsonArray values = JsonPaths.array(draft(), "values");
        for (int i = 0; values != null && i < values.size(); i++) {
            // An entry that may be missing is written as an object with its id.
            String entry = at("values", i);
            String path = values.get(i).isJsonObject() ? at(entry, "id") : entry;
            boolean optional = values.get(i).isJsonObject() && !JsonPaths.bool(values.get(i), "required");
            boolean fresh = !inOriginal(values.get(i));
            g.fill(x + 3, y + 2, x + 5, y + FIELD - 2, fresh ? ToolsUi.changed() : 0);
            rowY = y;
            pickBox(g, x + 8, y, w - 24, path, JsonPaths.string(draft(), path, ""), LootOptions.BIOMES_OR_TAGS, typed -> {
                if (typed.isBlank()) {
                    remove(entry);
                } else {
                    commit(path, Kind.TEXT, typed);
                }
            });
            if (optional) {
                ui.tooltip(x + 8, y, w - 24, FIELD, Component.literal(JsonPaths.string(draft(), path, "")), say("biome_optional"));
            }
            removeX(g, x + w - 12, y, () -> remove(entry));
            y += FIELD + 1;
        }
        return end(g, x, top, y + 1, w);
    }

    private boolean inOriginal(JsonElement value) {
        JsonArray before = host.original() == null ? null : JsonPaths.array(host.original(), "values");
        return before == null || before.contains(value);
    }

    // ------------------------------------------------------------------ shared rows

    /** A number, with what the mod has beside it when that's different. */
    private int numberRow(GuiGraphics g, int x, int y, int w, String key, String path, Kind kind) {
        // A salt can have ten digits.
        int box = key.equals("salt") ? SHORT + 20 : SHORT;
        return row(g, x, y, w, key, (cx, cw) -> {
            number(g, cx, y(), box, path, kind, "");
            JsonElement now = JsonPaths.get(draft(), path);
            JsonElement before = host.original() == null ? null : JsonPaths.get(host.original(), path);
            // A list's items may have moved, so what was at a place in one says nothing.
            if (before != null && before.isJsonPrimitive() && !before.equals(now) && !path.contains("elements") && !path.contains("processors.")) {
                Component was = say("was", shown(before));
                Gui.fine(g, font, was.getString(), cx + box + 6, y() + 4, ToolsUi.changed());
                Component back = say("put_back");
                ui.link(g, back, cx + box + 12 + Gui.fineWidth(font, was.getString()), y() + 4, true, () -> set(path, before.deepCopy()));
            }
        });
    }

    /** What kind a structure, placement, piece or processor is, and which mod adds that kind. */
    private int kindRow(GuiGraphics g, int x, int y, int w, String path, LootOptions.Source types, java.util.function.Function<String, JsonObject> fresh) {
        String current = full(JsonPaths.string(draft(), path, ""));
        y = row(g, x, y, w, "type", (cx, cw) -> choiceBox(g, cx, y(), Math.min(cw, 210), path, types, current, false, picked -> {
            if (picked.equals(current)) {
                return;
            }
            if (fresh == null) {
                set(path, new JsonPrimitive(picked));
            } else {
                set(path.substring(0, path.lastIndexOf('.')), fresh.apply(picked));
            }
        }));
        String mod = current.contains(":") ? current.substring(0, current.indexOf(':')) : "";
        if (!mod.isEmpty() && !mod.equals("minecraft")) {
            int markX = x + labelW;
            String name = say("added_by", StructureNames.mod(mod)).getString();
            g.fill(markX, y - 1, markX + 3, y + Gui.fineLine(font) - 1, modColour(mod));
            Gui.fine(g, font, name, markX + 6, y - 1, Gui.labelSoft());
            y += Gui.fineLine(font) + 2;
        }
        return y;
    }

    private static final int[] MOD_COLOURS = {0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x169C9C, 0x8932B8, 0x3C44AA, 0x5E7C16, 0xB02E26};

    /** A mod's colour, the same every time: one of the dyes. */
    static int modColour(String mod) {
        return 0xFF000000 | MOD_COLOURS[Math.floorMod(mod.hashCode(), MOD_COLOURS.length)];
    }

    /** A box naming another of the structure's files, with a link to it. */
    private void fileField(GuiGraphics g, int x, int w, String path, LootOptions.Source options, StructureFiles.Kind kind) {
        String id = JsonPaths.string(draft(), path, "");
        boolean open = !id.isBlank() && !full(id).equals("minecraft:empty");
        Component label = Component.translatable("screen.justenoughstructures.editor.open_table");
        int linkW = open ? Gui.fineWidth(font, label.getString()) + 6 : 0;
        pick(g, x, y(), w - linkW, path, options, false);
        if (open) {
            ui.link(g, label, x + w - linkW + 6, y() + 3, true, () -> host.openFile(kind, full(id)));
        }
    }

    /** One of a list that's picked from by weight: what it is, its weight, its chance and a button to remove it. */
    private int weighted(GuiGraphics g, int x, int y, int w, String path, String weightPath, float share, Control what) {
        int weightW = 34;
        int percentW = Gui.fineWidth(font, "100%") + 6;
        int right = x + w - 14;
        rowY = y;
        what.draw(x + 4, right - weightW - percentW - x - 10);
        number(g, right - weightW - percentW, y, weightW, weightPath, Kind.INT, "1");
        String percent = percent(share);
        Gui.fine(g, font, percent, right - Gui.fineWidth(font, percent) - 2, y + 4, Gui.labelSoft());
        removeX(g, x + w - 12, y, () -> remove(path));
        return y + FIELD + 2;
    }

    /** A piece's or processor's name, as a link to its own card. */
    private void partLink(GuiGraphics g, int x, int w, String name, int index) {
        String shown = Gui.clip(font, name, w);
        ui.link(g, Component.literal(shown), x, y() + 3, false, () -> host.pickPart(index));
    }

    static float share(JsonArray items, int index) {
        double total = 0;
        for (JsonElement item : items) {
            total += weight(item);
        }
        return total <= 0 ? 0 : (float) (weight(items.get(index)) / total);
    }

    private static double weight(JsonElement item) {
        return JsonPaths.get(item, "weight") instanceof JsonPrimitive p && p.isNumber() ? Math.max(0, p.getAsDouble()) : 1;
    }

    static String percent(float share) {
        float percent = share * 100;
        return percent >= 10 || percent == Math.rint(percent) ? Math.round(percent) + "%" : String.format(Locale.ROOT, "%.1f%%", percent);
    }

    /** The settings the form has no fields of its own for, on a card, when there are any. */
    private int others(GuiGraphics g, int x, int y, int w, String path, List<String> skip) {
        JsonObject object = JsonPaths.object(draft(), path);
        if (object == null || skip.containsAll(object.keySet())) {
            return y;
        }
        int top = y;
        y = head(g, x, y, w, say("card.others"), null, null);
        y = settings(g, x, y, w, path, Set.copyOf(skip), 0);
        return end(g, x, top, y, w);
    }

    /**
     * A field for each setting of an object the form doesn't know, by what the setting holds: a tick box
     * for yes or no, a number, an id with suggestions, a card for each thing in a list, and settings
     * inside settings. An empty or odd one is shown as JSON.
     */
    private int settings(GuiGraphics g, int x, int y, int w, String path, Set<String> skip, int depth) {
        JsonObject object = JsonPaths.object(draft(), path);
        if (object == null) {
            return y;
        }
        for (Map.Entry<String, JsonElement> e : List.copyOf(object.entrySet())) {
            if (!skip.contains(e.getKey())) {
                y = setting(g, x, y, w, e.getKey(), at(path, JsonPaths.key(e.getKey())), e.getValue(), depth);
            }
        }
        return y;
    }

    private int setting(GuiGraphics g, int x, int y, int w, String key, String path, JsonElement value, int depth) {
        String label = StructureNames.pretty(key);
        if (value instanceof JsonPrimitive p) {
            return labelled(g, x, y, w, label, (cx, cw) -> {
                if (p.isBoolean()) {
                    check(g, cx, y(), path, false);
                } else if (p.isNumber()) {
                    number(g, cx, y(), Math.min(cw, SHORT + 20), path, Kind.NUMBER, "");
                } else {
                    LootOptions.Source options = options(key, p.getAsString());
                    if (options == null) {
                        text(g, cx, y(), cw, path, false);
                    } else {
                        pick(g, cx, y(), cw, path, options, false);
                    }
                }
            });
        }
        boolean object = value.isJsonObject() && value.getAsJsonObject().size() > 0;
        boolean cards = value.isJsonArray() && !value.getAsJsonArray().isEmpty() && allObjects(value.getAsJsonArray());
        if (depth >= DEEPEST || !object && !cards) {
            return labelled(g, x, y, w, label, (cx, cw) -> raw(g, cx, y(), cw, path));
        }
        if (object) {
            Gui.fineClipped(g, font, label, x + 4, y + 3, w - 8, Gui.labelSoft());
            y += Gui.fineLine(font) + 5;
            int from = y;
            y = settings(g, x + INDENT, y, w - INDENT, path, Set.of(), depth + 1);
            g.fill(x + 4, from, x + 5, y - 3, 0xFF8B8B8B);
            return y;
        }
        Gui.fineClipped(g, font, label, x + 4, y + 3, w - 60, Gui.labelSoft());
        JsonArray items = value.getAsJsonArray();
        Component add = text("add");
        // Another like the last: a mod's settings can't be guessed.
        ui.link(g, add, x + w - 4 - Gui.fineWidth(font, add.getString()), y + 3, true, () -> append(path, items.get(items.size() - 1).deepCopy()));
        y += Gui.fineLine(font) + 6;
        for (int i = 0; i < items.size(); i++) {
            String item = at(path, i);
            int top = y;
            int cx = x + INDENT;
            int cw = w - INDENT * 2;
            g.fill(cx, y, cx + cw, y + 12, 0xFFB0B0B0);
            Gui.fine(g, font, String.valueOf(i + 1), cx + 4, y + 2, Gui.labelSoft());
            removeX(g, cx + cw - 9, y, () -> remove(item));
            y = end(g, cx, top, settings(g, cx, y + 14, cw, item, Set.of(), depth + 1), cw) + 3;
        }
        return y;
    }

    private static boolean allObjects(JsonArray items) {
        for (JsonElement item : items) {
            if (!item.isJsonObject()) {
                return false;
            }
        }
        return true;
    }

    /** What to suggest for a mod's setting: whichever list its value is in, going by the setting's name first. */
    private static LootOptions.Source options(String key, String value) {
        String name = key.toLowerCase(Locale.ROOT);
        ResourceLocation id = ResourceLocation.tryParse(value.startsWith("#") ? value.substring(1) : value);
        if (id == null || !value.contains(":") && !name.contains("block") && !name.contains("entity")) {
            return null;
        }
        if (value.startsWith("#")) {
            return name.contains("biome") ? LootOptions.BIOMES_OR_TAGS : name.contains("block") ? LootOptions.BLOCK_TAGS : null;
        }
        List<LootOptions.Source> named = new ArrayList<>();
        if (name.contains("biome")) {
            named.add(LootOptions.BIOMES);
        }
        if (name.contains("loot")) {
            named.add(LootOptions.LOOT_TABLES);
        }
        if (name.contains("mob") || name.contains("entity")) {
            named.add(LootOptions.ENTITY_TYPES);
        }
        named.addAll(List.of(LootOptions.BLOCKS, LootOptions.ENTITY_TYPES, LootOptions.ITEMS, LootOptions.POOLS, LootOptions.PROCESSOR_LISTS,
                LootOptions.STRUCTURES, LootOptions.LOOT_TABLES, LootOptions.PIECES));
        return named.stream().filter(source -> source.name(value) != null).findFirst().orElse(null);
    }

    static String nameOf(LootOptions.Source source, String id) {
        String name = source.name(id);
        return name != null ? name : id;
    }

    /** An id with its namespace, as the game reads one without. */
    static String full(String id) {
        return id.isEmpty() || id.contains(":") ? id : "minecraft:" + id;
    }
}
