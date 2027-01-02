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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * Looks through an edited pool or processor list for what the game reads without a word and then gets
 * wrong: a block it doesn't know, which becomes air, and a piece that isn't there, which leaves a gap.
 */
final class FileChecks {
    //? if >=1.21 {
    /*private static final String PIECES = "structure/";
    *///?} else {
    private static final String PIECES = "structures/";
    //?}
    private static final Set<String> STATE_KEYS = Set.of("output_state", "block_state");
    private static final Set<String> BLOCK_TESTS = Set.of("minecraft:block_match", "minecraft:random_block_match");
    private static final Set<String> SINGLE_PIECES = Set.of("minecraft:single_pool_element", "minecraft:legacy_single_pool_element");

    /** Something wrong at a place in the file, written like {@code elements.0.weight}. {@code what} is the name that's wrong. */
    record Found(String path, String key, String what) {
        /** The place goes last, where the text doesn't show it. */
        Component said() {
            return Component.translatable("screen.justenoughstructures.files." + key, what, path);
        }

        boolean same(Found other) {
            return key.equals(other.key) && what.equals(other.what);
        }
    }

    private final MinecraftServer server;
    private final List<Found> found = new ArrayList<>();

    private FileChecks(MinecraftServer server) {
        this.server = server;
    }

    /** What's wrong in a file, in the order it's written. Nothing if there's no file, or it isn't JSON. */
    static List<Found> of(MinecraftServer server, Kind kind, String json) {
        JsonElement file;
        try {
            file = json == null ? null : JsonParser.parseString(json);
        } catch (JsonParseException e) {
            // That's told of where the file is checked as a whole.
            return List.of();
        }
        FileChecks checks = new FileChecks(server);
        if (kind == Kind.POOL && file instanceof JsonObject pool && pool.get("elements") instanceof JsonArray elements) {
            for (int i = 0; i < elements.size(); i++) {
                if (elements.get(i) instanceof JsonObject entry) {
                    checks.piece(entry.get("element"), "elements." + i + ".element");
                }
            }
        } else if (kind == Kind.PROCESSORS) {
            checks.blocks(file, "");
        }
        return checks.found;
    }

    private void piece(JsonElement element, String path) {
        if (!(element instanceof JsonObject piece)) {
            return;
        }
        String type = full(string(piece.get("element_type")));
        if (piece.get("elements") instanceof JsonArray inside) {
            for (int i = 0; i < inside.size(); i++) {
                piece(inside.get(i), path + ".elements." + i);
            }
        }
        String named = type.equals("minecraft:feature_pool_element") ? "feature" : SINGLE_PIECES.contains(type) ? "location" : null;
        if (named == null || !(piece.get(named) instanceof JsonPrimitive)) {
            return;
        }
        String id = string(piece.get(named));
        if (id.isEmpty()) {
            found.add(new Found(path + "." + named, "no_piece", ""));
        } else if (named.equals("location") && ResourceLocation.tryParse(id) != null && !isPiece(ResourceLocation.tryParse(id))) {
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
        if (!id.isEmpty() && block != null && !BuiltInRegistries.BLOCK.containsKey(block)) {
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
