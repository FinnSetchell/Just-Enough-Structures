package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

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

        StructureFileNames names();

        /** Whether any of what's {@code h} high at {@code y} is in view. What isn't is left undrawn, as some files are very long. */
        boolean inView(int y, int h);
    }

    private static final int SHORT = 54;
    /** How deep settings inside a mod's settings get their own fields. Deeper ones are shown as JSON. */
    private static final int DEEPEST = 5;
    private static final List<String> SPREAD_HEIGHTS = List.of("minecraft:uniform", "minecraft:trapezoid", "minecraft:biased_to_bottom",
            "minecraft:very_biased_to_bottom");
    /** A longer list than this starts with its cards folded. */
    private static final int MOST_OPEN = 3;
    private static final int CARD_HEAD = 14;
    /** Text on a card's heading, which is the same light grey whatever the panel's colour. */
    private static final int ON_HEAD = 0xFF202020;
    private static final int LINE = 0xFF8B8B8B;
    /** What the numbers of these fields count. */
    private static final Map<String, String> UNITS = Map.of("spacing", "chunks", "separation", "chunks", "chunk_count", "chunks",
            "max_distance", "blocks", "gravity_offset", "blocks", "size", "pieces");
    /** Fields from 0 to 1 that read better as a percentage, shown beside them. */
    private static final Set<String> FRACTIONS = Set.of("frequency", "integrity", "mossiness", "probability");
    private static final Pattern IN_LIST = Pattern.compile("\\.\\d+(\\.|$)");

    /** The cards that were folded or opened by hand, by their paths. */
    private final Map<String, Boolean> open = new HashMap<>();
    private int removals;
    private static final int MOST_SOUGHT = 3;
    private int soughtFor;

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
        boolean sought = seeking;
        int bottom = switch (host.kind()) {
            case STRUCTURE -> structure(g, x, y, w);
            case SET -> set(g, x, y, w);
            case POOL -> part < 0 ? pool(g, x, y, w) : piece(g, x, y, w, part);
            case PROCESSORS -> part < 0 ? processors(g, x, y, w) : processor(g, x, y, w, part);
            case BIOMES -> biomes(g, x, y, w);
        };
        // Scrolling takes until the next frame. A place the form has no field for is never found.
        if (sought && seeking && ++soughtFor > MOST_SOUGHT) {
            seeking = false;
        }
        if (!seeking) {
            soughtFor = 0;
        }
        return bottom;
    }

    /** Unlike a loot table's, a list left empty here stays, as the game wants most of them there. */
    @Override
    void remove(String path) {
        int index = JsonPaths.indexIn(draft(), path);
        if (index < 0) {
            super.remove(path);
            return;
        }
        String list = path.substring(0, path.lastIndexOf('.'));
        JsonPaths.array(draft(), list).remove(index);
        // What was at a place in the list isn't any more.
        open.keySet().removeIf(card -> card.startsWith(list + "."));
        removals++;
        host.changed();
    }

    /** How many things have been taken out of lists, so the editor can tell when a click's place holds something else. */
    int removals() {
        return removals;
    }

    /** Another file is shown, so nothing's folded or about to be typed in. */
    void reset() {
        open.clear();
        pendingEdit = null;
        mark(null);
    }

    /** Opens the cards what's wrong is in, too. */
    @Override
    void mark(String path) {
        super.mark(path);
        for (int dot = path == null ? -1 : path.indexOf('.'); dot >= 0; dot = path.indexOf('.', dot + 1)) {
            open.put(path.substring(0, dot), true);
        }
    }

    private boolean hidden(int y, int h) {
        // A field just added has to be found to be typed in, and one with something wrong to be scrolled to.
        return pendingEdit == null && !seeking && !host.inView(y, h);
    }

    @Override
    int labelled(GuiGraphics g, int x, int y, int w, String label, Control control) {
        return hidden(y, FIELD) ? y + FIELD + GAP : super.labelled(g, x, y, w, label, control);
    }

    /** Another of the structure's files goes by its short name, and a piece by the end of its id. The whole id is in the tooltip. */
    @Override
    String shownName(LootOptions.Source options, String id) {
        String name = options.name(id);
        StructureFiles.Kind kind = options == LootOptions.POOLS ? StructureFiles.Kind.POOL : options == LootOptions.PROCESSOR_LISTS ? StructureFiles.Kind.PROCESSORS
                : options == LootOptions.SETS ? StructureFiles.Kind.SET : null;
        ResourceLocation parsed = kind == null ? null : ResourceLocation.tryParse(id);
        // One saved since the world opened isn't among the game's own yet.
        if (parsed != null && (name != null || full(id).equals("minecraft:empty") || host.names().listed(kind, parsed))) {
            return host.names().of(kind, parsed);
        }
        ResourceLocation tag = name == null && options == LootOptions.BIOMES_OR_TAGS && id.startsWith("#") ? ResourceLocation.tryParse(id.substring(1)) : null;
        if (tag != null && host.names().listed(StructureFiles.Kind.BIOMES, tag)) {
            return "#" + host.names().of(StructureFiles.Kind.BIOMES, tag);
        }
        return name != null && (options == LootOptions.PIECES || options == LootOptions.FEATURES)
                ? StructureNames.pretty(id.substring(Math.max(id.lastIndexOf('/'), id.indexOf(':')) + 1)) : name;
    }

    // ------------------------------------------------------------------ the structure

    private int structure(GuiGraphics g, int x, int y, int w) {
        int top = y;
        y = head(g, x, y, w, say("card.structure"), null, null);
        y = kindRow(g, x, y, w, "type", LootOptions.STRUCTURE_TYPES, null);
        y = biomeRows(g, x, y, w);
        y = row(g, x, y, w, "step", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), "step", LootOptions.STEPS, false));
        y = row(g, x, y, w, "terrain_adaptation", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), "terrain_adaptation", LootOptions.TERRAIN, true));
        y = end(g, x, top, y, w) + 4;
        List<String> shown = new ArrayList<>(List.of("type", "biomes", "step", "terrain_adaptation", "spawn_overrides"));
        if (draft().has("start_pool")) {
            shown.addAll(List.of("start_pool", "size", "max_distance_from_center", "start_height", "project_start_to_heightmap", "start_jigsaw_name", "use_expansion_hack"));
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
            y = height(g, x, y, w, "start_height", "start_height", SPREAD_HEIGHTS);
            y = row(g, x, y, w, "heightmap", (cx, cw) -> choice(g, cx, y(), Math.min(cw, 170), "project_start_to_heightmap", LootOptions.HEIGHTMAPS, true));
            y = row(g, x, y, w, "start_jigsaw", (cx, cw) -> text(g, cx, y(), cw, "start_jigsaw_name", true));
            y = row(g, x, y, w, "expansion_hack", (cx, cw) -> check(g, cx, y(), "use_expansion_hack", false));
            y = end(g, x, top, y, w) + 4;
        }
        y = spawns(g, x, y, w) + 4;
        return others(g, x, y, w, "", shown);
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
        Component add = say("add_group");
        int linkX = x + w - 4 - Gui.fineWidth(font, add.getString());
        int linkY = y;
        y = head(g, x, y, w, say("card.spawns"), left.isEmpty() ? null : add, () -> host.choose(new int[]{linkX - 80, linkY, 100, FIELD}, left,
                id -> nameOf(LootOptions.SPAWN_GROUPS, id), "", id -> {
                    JsonObject fresh = object("bounding_box", "full");
                    fresh.add("spawns", new JsonArray());
                    set(at("spawn_overrides", id), fresh);
                }));
        if (groups == null || groups.size() == 0) {
            Gui.fine(g, font, say("spawns_none").getString(), x + 4, y + 2, Gui.labelSoftSmall());
            return end(g, x, top, y + Gui.fineLine(font) + 4, w);
        }
        for (String group : List.copyOf(groups.keySet())) {
            String path = at("spawn_overrides", JsonPaths.key(group));
            y = labelled(g, x, y, w, nameOf(LootOptions.SPAWN_GROUPS, group), (cx, cw) -> {
                choice(g, cx, y(), Math.min(cw - 14, 130), at(path, "bounding_box"), LootOptions.SPAWN_BOXES, false);
                removeX(g, cx + cw - 8, y(), () -> remove(path));
            });
            String list = at(path, "spawns");
            float[] shares = shares(JsonPaths.array(draft(), list));
            y = cards(g, x + INDENT, y, w - INDENT * 2, label("spawns"), list, say("add_mob"), StructureDefaults::spawn,
                    (cx, cy, right, mob, i) -> {
                        String type = JsonPaths.string(mob, "type", "");
                        summary(g, summary(g, cx, cy, right, LootOptions.ENTITY_TYPES, type), cy, right, ItemStack.EMPTY, percent(shares[i]));
                    }, (cx, cy, cw, itemPath) -> {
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

    /** A height: a number from the world's bottom, top or zero, or a random one between two of those in one of the {@code spreads}. */
    private int height(GuiGraphics g, int x, int y, int w, String key, String path, List<String> spreads) {
        JsonObject height = JsonPaths.object(draft(), path);
        String anchor = StructureDefaults.anchor(height);
        String type = height == null ? "" : full(JsonPaths.string(height, "type", ""));
        if (anchor == null && !spreads.contains(type)) {
            return row(g, x, y, w, key, (cx, cw) -> raw(g, cx, y(), cw, path));
        }
        List<String> options = new ArrayList<>(StructureDefaults.ANCHORS);
        options.addAll(spreads);
        y = row(g, x, y, w, key, (cx, cw) -> {
            int boxW = anchor == null ? Math.min(cw, 170) : Math.min(cw - SHORT - 4, 130);
            dropdown(g, cx, y(), boxW, path, options, id -> say("height." + id.substring(id.indexOf(':') + 1)).getString(), anchor == null ? type : anchor,
                    picked -> set(path, StructureDefaults.height(height, picked)));
            if (anchor != null) {
                number(g, cx + boxW + 4, y(), SHORT, at(path, anchor), Kind.INT, "0");
            }
        });
        if (anchor != null) {
            return y;
        }
        y = height(g, x + INDENT, y, w - INDENT, "height_least", at(path, "min_inclusive"), List.of());
        y = height(g, x + INDENT, y, w - INDENT, "height_most", at(path, "max_inclusive"), List.of());
        return settings(g, x + INDENT, y, w - INDENT, path, Set.of("type", "min_inclusive", "max_inclusive"), 1);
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
        float[] shares = shares(JsonPaths.array(draft(), "structures"));
        y = weightedHead(g, x, y, w, shares.length);
        for (int i = 0; i < shares.length; i++) {
            String path = at("structures", i);
            y = weighted(g, x, y, w, path, shares[i], (cx, cw) -> pick(g, cx, y(), cw, at(path, "structure"), LootOptions.STRUCTURES, false));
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
            append("elements", StructureDefaults.piece());
            host.pickPart(size("elements") - 1);
        });
        JsonArray elements = JsonPaths.array(draft(), "elements");
        float[] shares = shares(elements);
        y = weightedHead(g, x, y, w, shares.length);
        for (int i = 0; i < shares.length; i++) {
            int index = i;
            JsonElement element = JsonPaths.get(elements.get(i), "element");
            y = weighted(g, x, y, w, at("elements", i), shares[i], (cx, cw) -> partLink(g, cx, cw, StructureFileNames.piece(element), index));
        }
        return end(g, x, top, y, w);
    }

    private int piece(GuiGraphics g, int x, int y, int w, int index) {
        String path = at("elements", index);
        if (JsonPaths.object(draft(), path) == null) {
            return pool(g, x, y, w);
        }
        int top = y;
        y = head(g, x, y, w, Component.literal(StructureFileNames.piece(JsonPaths.get(draft(), at(path, "element")))), say("all_pieces"), () -> host.pickPart(-1));
        float share = shares(JsonPaths.array(draft(), "elements"))[index];
        y = row(g, x, y, w, "weight", (cx, cw) -> {
            number(g, cx, y(), SHORT, at(path, "weight"), Kind.INT, "1");
            soft(g, cx + SHORT + 6, percent(share));
        });
        y = element(g, x, y, w, at(path, "element"), 0);
        y = end(g, x, top, y, w) + 4;
        return others(g, x, y, w, path, List.of("weight", "element"));
    }

    private int element(GuiGraphics g, int x, int y, int w, String path, int depth) {
        String typePath = at(path, "element_type");
        String type = full(JsonPaths.string(draft(), typePath, ""));
        y = kindRow(g, x, y, w, typePath, LootOptions.ELEMENT_TYPES, picked -> StructureDefaults.element(JsonPaths.object(draft(), path), picked));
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
            y = cards(g, x, y, w, label("pieces"), at(path, "elements"), text("add"), () -> StructureDefaults.piece().getAsJsonObject("element"),
                    (cx, cy, right, inner, i) -> summary(g, cx, cy, right, ItemStack.EMPTY, StructureFileNames.piece(inner)), (cx, cy, cw, itemPath) -> element(g, cx, cy, cw, itemPath, depth + 1));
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

    // ------------------------------------------------------------------ processors

    private int processors(GuiGraphics g, int x, int y, int w) {
        int top = y;
        y = head(g, x, y, w, say("card.processors"), text("add"), () -> {
            append("processors", StructureDefaults.processor("minecraft:rule"));
            host.pickPart(size("processors") - 1);
        });
        JsonArray list = JsonPaths.array(draft(), "processors");
        if (list == null || list.isEmpty()) {
            Gui.fine(g, font, say("processors_none").getString(), x + 4, y + 2, Gui.labelSoftSmall());
            y += Gui.fineLine(font) + 4;
        }
        for (int i = 0; list != null && i < list.size(); i++) {
            int index = i;
            JsonElement processor = list.get(i);
            y = labelled(g, x, y, w, String.valueOf(i + 1), (cx, cw) -> {
                partLink(g, cx, cw - 12, StructureFileNames.processor(processor), index);
                removeX(g, cx + cw - 8, y(), () -> remove(at("processors", index)));
            });
        }
        y = end(g, x, top, y, w) + 4;
        return others(g, x, y, w, "", List.of("processors"));
    }

    private int processor(GuiGraphics g, int x, int y, int w, int index) {
        String path = at("processors", index);
        if (JsonPaths.object(draft(), path) == null) {
            return processors(g, x, y, w);
        }
        int top = y;
        y = head(g, x, y, w, Component.literal(StructureFileNames.processor(JsonPaths.get(draft(), path))), say("all_processors"), () -> host.pickPart(-1));
        y = processorFields(g, x, y, w, path, 0);
        return end(g, x, top, y, w);
    }

    private int processorFields(GuiGraphics g, int x, int y, int w, String path, int depth) {
        String typePath = at(path, "processor_type");
        String type = full(JsonPaths.string(draft(), typePath, ""));
        y = kindRow(g, x, y, w, typePath, LootOptions.PROCESSOR_TYPES, StructureDefaults::processor);
        List<String> shown = new ArrayList<>(List.of("processor_type"));
        switch (type) {
            case "minecraft:rule" -> {
                shown.add("rules");
                y = cards(g, x, y, w, label("rules"), at(path, "rules"), text("add"), StructureDefaults::rule,
                        (cx, cy, right, rule, i) -> ruleSummary(g, cx, cy, right, rule), (cx, cy, cw, rule) -> {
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
                y = cards(g, x, y, w, label("ignored_blocks"), at(path, "blocks"), text("add"), () -> object(StructureDefaults.STATE_ID, "minecraft:stone"),
                        (cx, cy, right, block, i) -> summary(g, cx, cy, right, LootOptions.BLOCKS_AND_AIR, StructureDefaults.blockOf(block)), (cx, cy, cw, block) -> state(g, cx, cy, cw, "block", block));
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

    /** A check on a block in a processor's rule: what kind it is, then what that kind looks for. */
    private int test(GuiGraphics g, int x, int y, int w, String key, String path, LootOptions.Source types) {
        if (JsonPaths.object(draft(), path) == null) {
            return row(g, x, y, w, key, (cx, cw) -> raw(g, cx, y(), cw, path));
        }
        String type = full(JsonPaths.string(draft(), at(path, "predicate_type"), ""));
        y = row(g, x, y, w, key, (cx, cw) -> choiceBox(g, cx, y(), Math.min(cw, 170), at(path, "predicate_type"), types, type, false, picked -> {
            if (!picked.equals(type)) {
                set(path, StructureDefaults.test(JsonPaths.object(draft(), path), picked));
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

    /** What a rule does, for its card's heading: the block it's for, what that becomes, and how often. */
    private void ruleSummary(GuiGraphics g, int x, int y, int right, JsonElement rule) {
        JsonElement test = JsonPaths.get(rule, "input_predicate");
        String type = full(JsonPaths.string(test, "predicate_type", ""));
        String block = JsonPaths.string(test, "block", StructureDefaults.blockOf(JsonPaths.get(test, "block_state")));
        String tag = JsonPaths.string(test, "tag", "");
        if (!block.isEmpty()) {
            x = summary(g, x, y, right, LootOptions.BLOCKS_AND_AIR, block);
        } else {
            x = summary(g, x, y, right, ItemStack.EMPTY, !tag.isEmpty() ? "#" + nameOf(LootOptions.BLOCK_TAG_IDS, tag) : nameOf(LootOptions.RULE_TESTS, type));
        }
        if (x + Icons.SMALL < right) {
            Gui.icon(g, Icons.CHEVRON_RIGHT, x, y + 3, Icons.SMALL, Icons.SMALL, ON_HEAD, false);
            x = summary(g, x + Icons.SMALL + 3, y, right, LootOptions.BLOCKS_AND_AIR, StructureDefaults.blockOf(JsonPaths.get(rule, "output_state")));
        }
        if (JsonPaths.get(test, "probability") instanceof JsonPrimitive chance && chance.isNumber()) {
            summary(g, x, y, right, ItemStack.EMPTY, percent(chance.getAsFloat()));
        }
    }

    /** A block and its properties, like which way it faces. */
    private int state(GuiGraphics g, int x, int y, int w, String key, String path) {
        JsonElement state = JsonPaths.get(draft(), path);
        String block = StructureDefaults.blockOf(state);
        if (state != null && block.isEmpty()) {
            return row(g, x, y, w, key, (cx, cw) -> raw(g, cx, y(), cw, path));
        }
        y = row(g, x, y, w, key, (cx, cw) -> pickBox(g, cx, y(), cw, path, block, LootOptions.BLOCKS_AND_AIR, picked -> {
            // Another block starts without properties, as this one's would be refused.
            if (!picked.isBlank() && !picked.trim().equals(block)) {
                set(path, StructureDefaults.blockState(picked.trim(), null));
            }
        }));
        JsonObject properties = StructureDefaults.properties(state);
        for (LootOptions.Option property : properties(block)) {
            String current = JsonPaths.string(properties, property.id(), "");
            y = labelled(g, x, y, w, StructureNames.pretty(property.id()), (cx, cw) -> choiceBox(g, cx, y(), Math.min(cw, 110), at(path, "#" + property.id()),
                    LootOptions.values(block, property.id()), current, true, picked -> setProperty(path, property.id(), picked)));
        }
        return y;
    }

    /** The block can have been changed by what was being typed when the list of values was opened, and not have this property. */
    private void setProperty(String path, String property, String value) {
        JsonElement state = JsonPaths.get(draft(), path);
        String block = StructureDefaults.blockOf(state);
        if (properties(block).stream().noneMatch(there -> there.id().equals(property))) {
            return;
        }
        JsonObject properties = StructureDefaults.properties(state);
        JsonObject changed = properties == null ? new JsonObject() : properties.deepCopy();
        if (value.isEmpty()) {
            changed.remove(property);
        } else {
            changed.addProperty(property, value);
        }
        set(path, StructureDefaults.blockState(block, changed));
    }

    private final Map<String, List<LootOptions.Option>> properties = new HashMap<>();

    private List<LootOptions.Option> properties(String block) {
        return properties.computeIfAbsent(block, id -> LootOptions.properties(id).list());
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
            if (hidden(y, FIELD)) {
                y += FIELD + 1;
                continue;
            }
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
        y = end(g, x, top, y + 1, w) + 4;
        return others(g, x, y, w, "", List.of("replace", "values"));
    }

    private boolean inOriginal(JsonElement value) {
        JsonArray before = host.original() == null ? null : JsonPaths.array(host.original(), "values");
        return before == null || before.contains(value);
    }

    // ------------------------------------------------------------------ shared rows

    /** A number and what it counts, with what the mod has beside it when that's different. */
    private int numberRow(GuiGraphics g, int x, int y, int w, String key, String path, Kind kind) {
        // A salt can have ten digits.
        int box = key.equals("salt") ? SHORT + 20 : SHORT;
        return row(g, x, y, w, key, (cx, cw) -> {
            number(g, cx, y(), box, path, kind, "");
            JsonElement now = JsonPaths.get(draft(), path);
            int after = cx + box + 6;
            String unit = UNITS.containsKey(key) ? say("unit." + UNITS.get(key)).getString()
                    : FRACTIONS.contains(key) && now instanceof JsonPrimitive p && p.isNumber() ? percent(p.getAsFloat()) : "";
            if (!unit.isEmpty()) {
                Gui.fineClipped(g, font, unit, after, y() + 4, cx + cw - after, Gui.labelSoftSmall());
                after += Gui.fineWidth(font, unit) + 8;
            }
            putBack(g, after, cx + cw, path, now);
        });
    }

    /** What the mod's file has for a changed number, and a link to go back to it, where there's room. */
    private void putBack(GuiGraphics g, int x, int right, String path, JsonElement now) {
        JsonElement before = host.original() == null ? null : JsonPaths.get(host.original(), path);
        // A list's items may have moved, so what was at a place in one says nothing.
        if (before == null || !before.isJsonPrimitive() || before.equals(now) || IN_LIST.matcher(path).find()) {
            return;
        }
        String was = say("was", shown(before)).getString();
        Component back = say("put_back");
        int linkX = x + Gui.fineWidth(font, was) + 6;
        if (linkX + Gui.fineWidth(font, back.getString()) <= right) {
            Gui.fine(g, font, was, x, y() + 4, ToolsUi.changed());
            ui.link(g, back, linkX, y() + 4, true, () -> set(path, before.deepCopy()));
        }
    }

    /** What kind a structure, placement, piece or processor is, and which mod adds that kind. */
    private int kindRow(GuiGraphics g, int x, int y, int w, String path, LootOptions.Source types, Function<String, JsonObject> fresh) {
        String current = full(JsonPaths.string(draft(), path, ""));
        String shown = types.name(current);
        // Mods' own kinds can have long names, so it grows to fit.
        int boxW = Math.max(210, font.width(shown == null ? current : shown) + 20);
        y = row(g, x, y, w, "type", (cx, cw) -> choiceBox(g, cx, y(), Math.min(cw, boxW), path, types, current, false, picked -> {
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
            Gui.fine(g, font, name, markX + 6, y - 1, Gui.labelSoftSmall());
            y += Gui.fineLine(font) + 2;
        }
        return y;
    }

    private static final int[] MOD_COLOURS = {0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x169C9C, 0x8932B8, 0x3C44AA, 0x5E7C16, 0xB02E26};

    /** A mod's colour, the same every time: one of the dyes. */
    private static int modColour(String mod) {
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

    private static final int WEIGHT_W = 34;

    private int chanceW() {
        return Math.max(Gui.fineWidth(font, "100%"), Gui.fineWidth(font, say("chance").getString())) + 8;
    }

    /** What the columns of the rows below are, above the first of them. */
    private int weightedHead(GuiGraphics g, int x, int y, int w, int rows) {
        if (rows == 0) {
            return y;
        }
        int right = x + w - 14;
        String chance = say("chance").getString();
        String weight = label("weight").getString();
        Gui.fine(g, font, weight, right - chanceW() - WEIGHT_W, y + 1, Gui.labelSoftSmall());
        Gui.fine(g, font, chance, right - Gui.fineWidth(font, chance) - 2, y + 1, Gui.labelSoftSmall());
        return y + Gui.fineLine(font) + 3;
    }

    /** One of a list that's picked from by weight: what it is over a bar as long as its chance, its weight, the chance and a button to remove it. */
    private int weighted(GuiGraphics g, int x, int y, int w, String path, float share, Control what) {
        int below = y + FIELD + 6;
        if (hidden(y, below - y)) {
            return below;
        }
        int right = x + w - 14;
        int whatW = right - WEIGHT_W - chanceW() - x - 10;
        rowY = y;
        what.draw(x + 4, whatW);
        g.fill(x + 4, y + FIELD + 1, x + 4 + whatW, y + FIELD + 3, 0xFFA0A0A0);
        g.fill(x + 4, y + FIELD + 1, x + 4 + Math.round(whatW * share), y + FIELD + 3, Gui.BAR);
        number(g, right - WEIGHT_W - chanceW(), y, WEIGHT_W, at(path, "weight"), Kind.INT, "1");
        String percent = percent(share);
        Gui.fine(g, font, percent, right - Gui.fineWidth(font, percent) - 2, y + 4, Gui.label());
        removeX(g, x + w - 12, y, () -> remove(path));
        return below;
    }

    /** What an item of a list is, on its card's heading. */
    private interface Heading {
        void draw(int x, int y, int right, JsonElement item, int index);
    }

    /**
     * A list of things with several settings each, like a processor's rules: a card for each, whose
     * heading says what it is and folds it, and a link to add another. A long list starts folded.
     */
    private int cards(GuiGraphics g, int x, int y, int w, Component label, String path, Component add, Supplier<JsonObject> fresh, Heading heading, ObjectFields fields) {
        JsonArray items = JsonPaths.array(draft(), path);
        int count = items == null ? 0 : items.size();
        y += 2;
        int addW = Gui.fineWidth(font, add.getString());
        Gui.fineClipped(g, font, label.getString(), x + 4, y + 1, w - addW - 12, Gui.labelSoftSmall());
        ui.link(g, add, x + w - 4 - addW, y + 1, true, () -> {
            append(path, fresh.get());
            open.put(at(path, count), true);
        });
        y += Gui.fineLine(font) + 4;
        int cx = x + INDENT;
        int cw = w - INDENT * 2;
        for (int i = 0; i < count; i++) {
            String item = at(path, i);
            boolean opened = open.getOrDefault(item, count <= MOST_OPEN);
            int top = y;
            if (!hidden(y, CARD_HEAD)) {
                boolean over = ui.hovered(cx, y, cw - 14, CARD_HEAD);
                g.fill(cx, y, cx + cw, y + CARD_HEAD, over ? 0xFFC8C8C8 : 0xFFB0B0B0);
                Component fold = say(opened ? "fold" : "unfold", i + 1);
                ui.press(cx, y, cw - 14, CARD_HEAD, () -> open.put(item, !opened), Narration.button(fold));
                Gui.icon(g, opened ? Icons.FOLD_OPEN : Icons.FOLD_CLOSED, cx + 3, y + 3, Icons.SMALL, Icons.SMALL, ON_HEAD, false);
                heading.draw(cx + 15, y, cx + cw - 16, items.get(i), i);
                removeX(g, cx + cw - 10, y, () -> remove(item));
            }
            y += CARD_HEAD;
            if (opened) {
                y = fields.draw(cx, y + 2, cw, item);
            }
            y = end(g, cx, top, y, cw) + 2;
        }
        return y + 1;
    }

    /** Something named on a card's heading, with its picture. Returns the x after it. */
    private int summary(GuiGraphics g, int x, int y, int right, LootOptions.Source source, String id) {
        return summary(g, x, y, right, source.icon(id), nameOf(source, id));
    }

    private int summary(GuiGraphics g, int x, int y, int right, ItemStack icon, String text) {
        if (!icon.isEmpty() && x + 12 <= right) {
            Gui.smallItem(g, icon, x, y + 1);
            x += 14;
        }
        if (x + 6 > right) {
            return right;
        }
        Gui.fineClipped(g, font, text, x, y + 4, right - x, ON_HEAD);
        return Math.min(right, x + Gui.fineWidth(font, text) + 5);
    }

    /** A piece's or processor's name, as a link to its own card. */
    private void partLink(GuiGraphics g, int x, int w, String name, int index) {
        String shown = Gui.clip(font, name, w);
        ui.link(g, Component.literal(shown), x, y() + 3, false, () -> host.pickPart(index));
    }

    /** How likely each of a list picked from by weight is. */
    static float[] shares(JsonArray items) {
        float[] out = new float[items == null ? 0 : items.size()];
        double total = 0;
        for (int i = 0; i < out.length; i++) {
            total += weight(items.get(i));
        }
        for (int i = 0; i < out.length; i++) {
            out[i] = total <= 0 ? 0 : (float) (weight(items.get(i)) / total);
        }
        return out;
    }

    private static double weight(JsonElement item) {
        return JsonPaths.get(item, "weight") instanceof JsonPrimitive p && p.isNumber() ? Math.max(0, p.getAsDouble()) : 1;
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
        if (depth < DEEPEST && value instanceof JsonObject object && object.size() > 0) {
            Gui.fineClipped(g, font, label, x + 4, y + 3, w - 8, Gui.labelSoftSmall());
            y += Gui.fineLine(font) + 5;
            int from = y;
            y = settings(g, x + INDENT, y, w - INDENT, path, Set.of(), depth + 1);
            g.fill(x + 4, from, x + 5, y - 3, LINE);
            return y;
        }
        if (depth < DEEPEST && value instanceof JsonArray items && !items.isEmpty() && allObjects(items)) {
            boolean weighed = JsonPaths.get(items.get(0), "weight") != null;
            float[] shares = shares(items);
            // Another like the last: a mod's settings can't be guessed.
            return cards(g, x, y, w, Component.literal(label), path, text("add"), () -> items.get(items.size() - 1).getAsJsonObject().deepCopy(),
                    (cx, cy, right, item, i) -> {
                        cx = firstNamed(g, cx, cy, right, item.getAsJsonObject(), i);
                        if (weighed) {
                            summary(g, cx, cy, right, ItemStack.EMPTY, percent(shares[i]));
                        }
                    }, (cx, cy, cw, item) -> settings(g, cx, cy, cw, item, Set.of(), depth + 1));
        }
        return labelled(g, x, y, w, label, (cx, cw) -> raw(g, cx, y(), cw, path));
    }

    /** The first thing from the game that a mod's settings name, or their place in the list. */
    private int firstNamed(GuiGraphics g, int x, int y, int right, JsonObject settings, int index) {
        for (Map.Entry<String, JsonElement> e : settings.entrySet()) {
            if (e.getValue() instanceof JsonPrimitive p && p.isString()) {
                LootOptions.Source options = options(e.getKey(), p.getAsString());
                if (options != null) {
                    return summary(g, x, y, right, options.icon(p.getAsString()), String.valueOf(shownName(options, p.getAsString())));
                }
            }
        }
        return summary(g, x, y, right, ItemStack.EMPTY, String.valueOf(index + 1));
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

    private static String nameOf(LootOptions.Source source, String id) {
        String name = source.name(id);
        return name != null ? name : id;
    }

    private static String full(String id) {
        return StructureDefaults.full(id);
    }

    static String percent(float share) {
        return share <= 0 ? "0%" : OddsList.percent(share);
    }
}
