package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * Looks through an edited file for what's wrong with it, to say so in plain words and show where. Some of
 * it the game reads without a word and then gets wrong: a block it doesn't know, which becomes air, and a
 * piece that isn't there, which leaves a gap. The rest, like an empty box, keeps the game from loading the
 * file, which it tells in words nobody can read.
 */
public final class FileChecks {
    private static final String PREFIX = "screen.justenoughstructures.files.";
    /** What the game doesn't mind, so it has to be refused here. */
    private static final Set<String> SILENT = Set.of("block_missing", "piece_missing", "no_piece");
    /** What's told with the place in the file after it, which the text doesn't show. */
    private static final Set<String> PLACED = Set.of("block_missing", "piece_missing", "no_piece", "field_empty", "bad_block", "bad_name", "not_a_number",
            "spacing_too_small", "missing", "tag_in_itself");
    //? if >=1.21 {
    /*private static final String PIECES = "structure/";
    *///?} else {
    private static final String PIECES = "structures/";
    //?}
    private static final Set<String> STATE_KEYS = Set.of("output_state", "block_state");
    private static final Set<String> BLOCK_TESTS = Set.of("minecraft:block_match", "minecraft:random_block_match");
    private static final Set<String> SINGLE_PIECES = Set.of("minecraft:single_pool_element", "minecraft:legacy_single_pool_element");

    /** Something wrong at a place in the file, written like {@code elements.0.weight}. {@code what} is the name that's wrong, or the field's. */
    record Found(String path, String key, Object what) {
        /** {@code game} is what the game says of it, or nothing. */
        Component said(String game) {
            return placed(key, what, path, game);
        }

        boolean silent() {
            return SILENT.contains(key);
        }

        boolean same(Found other) {
            return key.equals(other.key) && what.equals(other.what);
        }
    }

    /** Words for what's wrong, with the place and the game's own words after what the text shows. */
    static Component placed(String key, Object what, String path, String game) {
        return Component.translatable(PREFIX + key, what, path, game);
    }

    /** Where in the file the problem is that {@code said} tells, or null if it doesn't say. */
    public static String place(Component said) {
        String path = hidden(said, 1);
        return path.isEmpty() ? null : path;
    }

    /** What the game itself says of it, or nothing. */
    public static String game(Component said) {
        return hidden(said, 2);
    }

    private static String hidden(Component said, int at) {
        if (!(said.getContents() instanceof TranslatableContents words) || words.getArgs().length <= at || !words.getKey().startsWith(PREFIX)
                || !PLACED.contains(words.getKey().substring(PREFIX.length()))) {
            return "";
        }
        return words.getArgs()[at] instanceof Component text ? text.getString() : String.valueOf(words.getArgs()[at]);
    }

    /** Where a file names {@code id}, or an empty path if it doesn't say it in one place. */
    static String find(JsonElement at, String id, String path) {
        if (at instanceof JsonObject object) {
            for (String key : object.keySet()) {
                String found = find(object.get(key), id, join(path, key));
                if (!found.isEmpty()) {
                    return found;
                }
            }
        } else if (at instanceof JsonArray list) {
            for (int i = 0; i < list.size(); i++) {
                String found = find(list.get(i), id, join(path, String.valueOf(i)));
                if (!found.isEmpty()) {
                    return found;
                }
            }
        } else if (id.startsWith("#") ? string(at).startsWith("#") && full(string(at).substring(1)).equals(id.substring(1)) : full(string(at)).equals(id)) {
            return path;
        }
        return "";
    }

    private final MinecraftServer server;
    private final List<Found> found = new ArrayList<>();
    /**
     * Whether what's being looked at has to have each setting that's looked for, as the game's own types do.
     * A mod's type can do without some of them, or keep something else there, so for one only what's there and is plainly wrong counts.
     */
    private boolean needed = true;

    private FileChecks(MinecraftServer server) {
        this.server = server;
    }

    /**
     * What's wrong in a file, what's empty or misspelt first. Nothing if there's no file, or it isn't JSON.
     * Without a server there's no telling which pieces there are.
     */
    static List<Found> of(MinecraftServer server, Kind kind, String json) {
        try {
            return json == null ? List.of() : of(server, kind, JsonParser.parseString(json));
        } catch (JsonParseException e) {
            // That's told of where the file is checked as a whole.
            return List.of();
        }
    }

    static List<Found> of(MinecraftServer server, Kind kind, JsonElement file) {
        if (kind == Kind.PROCESSORS && file instanceof JsonArray list) {
            // It can be written as just the list, which the editor shows as the usual object.
            JsonObject whole = new JsonObject();
            whole.add("processors", list);
            file = whole;
        }
        if (!(file instanceof JsonObject whole)) {
            return List.of();
        }
        FileChecks checks = new FileChecks(server);
        switch (kind) {
            case STRUCTURE -> checks.structure(whole);
            case SET -> checks.set(whole);
            case POOL -> checks.pool(whole);
            case PROCESSORS -> {
                checks.each(whole, "", "processors", checks::processor);
                checks.blocks(whole, "");
            }
            case BIOMES -> checks.ids(whole.get("values"), "values", "biomes");
        }
        return checks.found;
    }

    // ------------------------------------------------------------------ what has to be filled in

    private void structure(JsonObject file) {
        name(file, "", "type", "type");
        String type = full(string(file.get("type")));
        needed = type.startsWith("minecraft:");
        ids(file.get("biomes"), "biomes", "biomes");
        filled(file, "", "step", "step");
        if (type.equals("minecraft:jigsaw") || !needed && file.has("start_pool")) {
            name(file, "", "start_pool", "start_pool");
            number(file, "", "size", "size");
            filled(file, "", "max_distance_from_center", "max_distance");
            filled(file, "", "start_height", "start_height");
        }
        if (file.get("spawn_overrides") instanceof JsonObject groups) {
            for (String group : groups.keySet()) {
                if (groups.get(group) instanceof JsonObject spawns) {
                    each(spawns, join("spawn_overrides", group), "spawns", (mob, path) -> {
                        name(mob, path, "type", "mob");
                        number(mob, path, "weight", "weight");
                    });
                }
            }
        }
    }

    private void set(JsonObject file) {
        each(file, "", "structures", (entry, path) -> {
            name(entry, path, "structure", "structure");
            number(entry, path, "weight", "weight");
        });
        if (!(file.get("placement") instanceof JsonObject placement)) {
            return;
        }
        name(placement, "placement", "type", "type");
        String type = full(string(placement.get("type")));
        needed = type.startsWith("minecraft:");
        if (type.equals("minecraft:random_spread")) {
            number(placement, "placement", "spacing", "spacing");
            number(placement, "placement", "separation", "separation");
            if (isNumber(placement.get("spacing")) && isNumber(placement.get("separation"))
                    && placement.get("spacing").getAsDouble() <= placement.get("separation").getAsDouble()) {
                found.add(new Found("placement.spacing", "spacing_too_small", ""));
            }
        } else if (type.equals("minecraft:concentric_rings")) {
            number(placement, "placement", "distance", "ring_distance");
            number(placement, "placement", "spread", "ring_spread");
            number(placement, "placement", "count", "ring_count");
            ids(placement.get("preferred_biomes"), "placement.preferred_biomes", "preferred_biomes");
        }
        number(placement, "placement", "salt", "salt");
        if (placement.get("exclusion_zone") instanceof JsonObject zone) {
            name(zone, "placement.exclusion_zone", "other_set", "other_set");
            number(zone, "placement.exclusion_zone", "chunk_count", "chunk_count");
        }
    }

    private void pool(JsonObject file) {
        name(file, "", "fallback", "fallback");
        each(file, "", "elements", (entry, path) -> {
            number(entry, path, "weight", "weight");
            piece(entry.get("element"), path + ".element");
        });
    }

    private void processor(JsonObject processor, String path) {
        name(processor, path, "processor_type", "type");
        switch (full(string(processor.get("processor_type")))) {
            case "minecraft:rule" -> each(processor, path, "rules", (rule, at) -> {
                test(rule.get("input_predicate"), at + ".input_predicate");
                test(rule.get("location_predicate"), at + ".location_predicate");
                filled(rule, at, "output_state", "rule_output");
            });
            case "minecraft:block_rot" -> number(processor, path, "integrity", "integrity");
            case "minecraft:block_age" -> number(processor, path, "mossiness", "mossiness");
            case "minecraft:protected_blocks" -> name(processor, path, "value", "protected_blocks");
            case "minecraft:capped" -> {
                filled(processor, path, "limit", "capped_limit");
                if (processor.get("delegate") instanceof JsonObject inside) {
                    processor(inside, path + ".delegate");
                }
            }
            default -> {
            }
        }
    }

    /** What one of a rule's two checks looks for. */
    private void test(JsonElement test, String path) {
        if (!(test instanceof JsonObject looks)) {
            return;
        }
        name(looks, path, "predicate_type", "type");
        String type = full(string(looks.get("predicate_type")));
        switch (type) {
            case "minecraft:block_match", "minecraft:random_block_match" -> filled(looks, path, "block", "block");
            case "minecraft:blockstate_match", "minecraft:random_blockstate_match" -> filled(looks, path, "block_state", "block");
            case "minecraft:tag_match" -> name(looks, path, "tag", "tag");
            default -> {
            }
        }
        if (type.startsWith("minecraft:random_")) {
            number(looks, path, "probability", "probability");
        }
    }

    private void each(JsonObject in, String path, String key, BiConsumer<JsonObject, String> check) {
        if (in.get(key) instanceof JsonArray items) {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i) instanceof JsonObject item) {
                    check.accept(item, join(join(path, key), String.valueOf(i)));
                }
            }
        }
    }

    /** Notes a setting that's empty, or that isn't there and has to be. {@code label} is what the form calls it. True if there's something in it. */
    private boolean filled(JsonObject in, String path, String key, String label) {
        return filled(in.get(key), join(path, key), label);
    }

    private boolean filled(JsonElement value, String path, String label) {
        if (value == null && !needed) {
            return false;
        }
        if (value == null || value.isJsonNull() || value instanceof JsonPrimitive text && text.isString() && text.getAsString().isBlank()) {
            found.add(new Found(path, "field_empty", Component.translatable(PREFIX + "field." + label)));
            return false;
        }
        return true;
    }

    private void number(JsonObject in, String path, String key, String label) {
        if (filled(in, path, key, label) && !isNumber(in.get(key)) && (needed || !string(in.get(key)).isEmpty())) {
            found.add(new Found(join(path, key), "not_a_number", Component.translatable(PREFIX + "field." + label)));
        }
    }

    private void name(JsonObject in, String path, String key, String label) {
        if (filled(in, path, key, label)) {
            name(in.get(key), join(path, key));
        }
    }

    private void name(JsonElement value, String path) {
        String id = string(value);
        if (!id.isEmpty() && ResourceLocation.tryParse(id.startsWith("#") ? id.substring(1) : id) == null) {
            found.add(new Found(path, "bad_name", id));
        }
    }

    /** One id or a list of them, each of which can also be an object with its {@code id}. */
    private void ids(JsonElement value, String path, String label) {
        if (!(value instanceof JsonArray list)) {
            if (filled(value, path, label)) {
                name(value, path);
            }
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            boolean object = list.get(i) instanceof JsonObject;
            JsonElement id = list.get(i) instanceof JsonObject entry ? entry.get("id") : list.get(i);
            String at = join(path, String.valueOf(i)) + (object ? ".id" : "");
            if (filled(id, at, label)) {
                name(id, at);
            }
        }
    }

    private static boolean isNumber(JsonElement value) {
        return value instanceof JsonPrimitive number && number.isNumber();
    }

    // ------------------------------------------------------------------ what has to be there

    private void piece(JsonElement element, String path) {
        if (!(element instanceof JsonObject piece)) {
            return;
        }
        name(piece, path, "element_type", "type");
        String type = full(string(piece.get("element_type")));
        if (piece.get("elements") instanceof JsonArray inside) {
            for (int i = 0; i < inside.size(); i++) {
                piece(inside.get(i), path + ".elements." + i);
            }
        }
        String named = type.equals("minecraft:feature_pool_element") ? "feature" : SINGLE_PIECES.contains(type) ? "location" : null;
        if (piece.get("processors") instanceof JsonPrimitive) {
            name(piece, path, "processors", "processors");
        }
        if (named == null || !(piece.get(named) instanceof JsonPrimitive)) {
            return;
        }
        String id = string(piece.get(named));
        if (id.isEmpty()) {
            found.add(new Found(path + "." + named, "no_piece", ""));
        } else if (ResourceLocation.tryParse(id) == null) {
            name(piece.get(named), path + "." + named);
        } else if (server != null && named.equals("location") && !isPiece(ResourceLocation.tryParse(id))) {
            found.add(new Found(path + "." + named, "piece_missing", full(id)));
        }
    }

    /** Whether there's a piece with this name, in a mod or datapack or saved in the world with a structure block. */
    private boolean isPiece(ResourceLocation id) {
        return server.getResourceManager().getResource(Ids.of(id.getNamespace(), PIECES + id.getPath() + ".nbt")).isPresent()
                || server.getStructureManager().get(id).isPresent();
    }

    /** Looks for blocks where the game's own processors name them, and for block states anywhere outside a block's data. */
    private void blocks(JsonElement at, String path) {
        if (at instanceof JsonArray list) {
            for (int i = 0; i < list.size(); i++) {
                blocks(list.get(i), join(path, String.valueOf(i)));
            }
        } else if (at instanceof JsonObject object) {
            for (String key : object.keySet()) {
                JsonElement value = object.get(key);
                String inside = join(path, key);
                if (STATE_KEYS.contains(key)) {
                    state(value, inside);
                } else if (key.equals("block") && BLOCK_TESTS.contains(full(string(object.get("predicate_type"))))) {
                    block(value, inside);
                } else if (key.equals("blocks") && full(string(object.get("processor_type"))).equals("minecraft:block_ignore") && value instanceof JsonArray ignored) {
                    for (int i = 0; i < ignored.size(); i++) {
                        state(ignored.get(i), inside + "." + i);
                    }
                } else if (!key.contains("nbt")) {
                    blocks(value, inside);
                }
            }
        }
    }

    /** A block state: a name with what's set of it, or from 26.3 maybe just the name. */
    private void state(JsonElement state, String path) {
        if (state instanceof JsonObject object) {
            String key = object.has("Name") ? "Name" : "id";
            block(object.get(key), path + "." + key);
        } else {
            block(state, path);
        }
    }

    private void block(JsonElement name, String path) {
        String id = string(name);
        ResourceLocation block = ResourceLocation.tryParse(id);
        if (!id.isEmpty() && block == null) {
            found.add(new Found(path, "bad_block", id));
        } else if (!id.isEmpty() && !BuiltInRegistries.BLOCK.containsKey(block)) {
            found.add(new Found(path, "block_missing", block.toString()));
        }
    }

    private static String join(String path, String key) {
        String step = key.replace("\\", "\\\\").replace(".", "\\.");
        return path.isEmpty() ? step : path + "." + step;
    }

    private static String string(JsonElement value) {
        return value instanceof JsonPrimitive text && text.isString() ? text.getAsString() : "";
    }

    private static String full(String id) {
        return id.isEmpty() || id.contains(":") ? id : "minecraft:" + id;
    }
}
