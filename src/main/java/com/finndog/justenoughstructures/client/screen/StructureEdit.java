package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.overrides.JsonMerge;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Standing;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * One of a structure's files open in the file editor: how the server has it, and what's been done to it
 * since. It's changed through the form as {@link #draft}, or typed as JSON, which is read back into the
 * draft by {@link #settle}.
 */
public final class StructureEdit {
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** A file, by its kind and id. */
    public record Key(Kind kind, ResourceLocation id) {
    }

    private final Key key;
    private final EditHistory history = new EditHistory();
    private LootOverrides.View view;
    private Component problem;
    private Standing standing = Standing.NONE;
    private JsonObject original;
    private JsonObject draft;
    /** What was typed as JSON, while it hasn't been read back into {@link #draft}. */
    private String typed;
    private boolean dirty;
    private int part = -1;

    public StructureEdit(Key key) {
        this.key = key;
    }

    public Key key() {
        return key;
    }

    /** The file as the server last sent it, or null before it has. */
    public LootOverrides.View view() {
        return view;
    }

    /** How the file's edit stood with the game when the server last sent it. */
    public Standing standing() {
        return standing;
    }

    void stands(Standing with) {
        standing = with;
    }

    /** Why the server wouldn't send the file, or null. */
    public Component problem() {
        return problem;
    }

    /** The file as the mod has it, or null if no mod has it or it can't be read. */
    public JsonObject original() {
        return original;
    }

    /** The file as it's being changed, or null while it can only be shown as JSON. */
    public JsonObject draft() {
        return draft;
    }

    /** The piece or processor being shown, or -1 for the file itself. */
    public int part() {
        return part;
    }

    public void show(int part) {
        this.part = part;
    }

    /** Whether there's anything to save. */
    public boolean dirty() {
        return dirty;
    }

    /** Whether JSON was typed that hasn't been read back. */
    public boolean typing() {
        return typed != null;
    }

    public String json() {
        return typed != null ? typed : draft == null ? "" : PRETTY.toJson(draft);
    }

    /** The mod's file laid out like {@link #json}, to compare the two. */
    public String originalJson() {
        return original == null ? view.original() : PRETTY.toJson(original);
    }

    /** Whether it's the same as the mod's file, so there's nothing to put back. */
    public boolean asOriginal() {
        return typed == null && draft != null && draft.equals(original);
    }

    /** Whether the server's file is another than the one shown, with nothing changed here that should stay. */
    public boolean outdated(LootOverrides.View from) {
        if (dirty || draft == null && typed == null) {
            return false;
        }
        JsonObject saved = saved(from);
        if (saved == null) {
            return !json().equals(from.current() != null ? from.current() : from.original());
        }
        return !saved.equals(typed != null ? parse(key.kind(), typed) : draft);
    }

    /**
     * Takes in the file from the server. What's been changed here stays, unless {@code afresh}. If nothing
     * was, a newer file is shown as it is: kept as it was here, the next save would undo it.
     */
    public void loaded(LootOverrides.View from, boolean afresh) {
        boolean newer = outdated(from);
        view = from;
        problem = null;
        original = parse(key.kind(), from.original());
        if (!afresh && !newer && (draft != null || typed != null)) {
            touched();
            return;
        }
        if (newer) {
            // The piece that was shown may not be in it.
            part = -1;
        }
        String json = from.current() != null ? from.current() : from.original();
        draft = saved(from);
        typed = draft == null ? json : null;
        dirty = false;
        history.start(draft == null ? null : draft.toString());
    }

    /**
     * Takes in what the server itself has just changed in the file, like a structure's file naming its own
     * copy of a pool, under what's unsaved here: where both changed the same, what's here stays.
     */
    public void rebase(LootOverrides.View from) {
        JsonObject before = dirty && view != null ? saved(view) : null;
        JsonObject now = saved(from);
        if (before == null || now == null || !settle()) {
            loaded(from, false);
            return;
        }
        draft = JsonMerge.merge(before, draft, now).merged().getAsJsonObject();
        loaded(from, false);
        history.changed(draft.toString(), part, -1);
    }

    public void failed(Component why) {
        problem = why;
    }

    /** Takes in the whole file as it reads while it's typed as JSON. */
    public void type(String json) {
        if (!json.equals(json())) {
            typed = json;
            dirty = true;
        }
    }

    /** Reads typed JSON back into the draft. False when it can't be read. */
    public boolean settle() {
        if (typed == null) {
            return draft != null;
        }
        JsonObject parsed = parse(key.kind(), typed);
        if (parsed == null) {
            return false;
        }
        draft = parsed;
        typed = null;
        changed();
        return true;
    }

    /** Notes a change made to the draft, so it can be undone. */
    public void changed() {
        history.changed(draft.toString(), part, -1);
        touched();
    }

    /** Works out whether there's anything to save: going back to what's saved, by hand or with Undo, leaves nothing. */
    private void touched() {
        JsonObject saved = view == null ? null : saved(view);
        dirty = saved == null || !saved.equals(typed != null ? parse(key.kind(), typed) : draft);
    }

    /** The file as it is on the server, or null if it can't be read. One that isn't there yet starts as an empty one. */
    private JsonObject saved(LootOverrides.View from) {
        String json = from.current() != null ? from.current() : from.original();
        return json == null ? blank(key.kind()) : parse(key.kind(), json);
    }

    public boolean canUndo() {
        return history.canUndo();
    }

    public boolean canRedo() {
        return history.canRedo();
    }

    /** Takes back the last change, or with {@code redo} makes it again. False if there's none. */
    public boolean step(boolean redo) {
        EditHistory.Step step = redo ? history.redo() : history.undo();
        if (step == null) {
            return false;
        }
        draft = JsonParser.parseString(step.table()).getAsJsonObject();
        part = step.pool();
        touched();
        return true;
    }

    /** Goes back to the mod's file, which counts as a change of its own. */
    public void revert() {
        draft = parse(key.kind(), view.original());
        typed = draft == null ? view.original() : null;
        part = -1;
        if (draft != null) {
            changed();
        } else {
            touched();
        }
    }

    /**
     * Puts what the mod has changed since the edit was made into the draft. Returns how many settings
     * both changed, which keep the player's, or -1 when the file the edit was made from isn't known.
     */
    public int merge() {
        JsonObject base = parse(key.kind(), view.base());
        if (base == null || original == null) {
            return -1;
        }
        JsonMerge.Result result = JsonMerge.merge(base, draft, original);
        draft = result.merged().getAsJsonObject();
        changed();
        return result.conflicts();
    }

    /** Notes that {@code json} was saved. Something typed while it was being saved is still unsaved. */
    void saved(String json) {
        dirty = !json.equals(json());
    }

    /** Leaves nothing to save, for a screen that's closing. */
    void discard() {
        dirty = false;
    }

    /** What a file that doesn't exist yet starts as. */
    private static JsonObject blank(Kind kind) {
        return JsonParser.parseString(switch (kind) {
            case POOL -> "{\"fallback\": \"minecraft:empty\", \"elements\": []}";
            case PROCESSORS -> "{\"processors\": []}";
            case BIOMES -> "{\"replace\": true, \"values\": []}";
            default -> "{}";
        }).getAsJsonObject();
    }

    /** A processor list can be written as just the list, which the form shows as the usual object. */
    private static JsonObject parse(Kind kind, String json) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (parsed.isJsonArray() && kind == Kind.PROCESSORS) {
                JsonObject list = new JsonObject();
                list.add("processors", parsed);
                return list;
            }
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (JsonParseException e) {
            return null;
        }
    }
}
