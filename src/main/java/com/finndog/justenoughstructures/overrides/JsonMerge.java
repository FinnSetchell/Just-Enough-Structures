package com.finndog.justenoughstructures.overrides;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * Merges a dev's edit of a loot table with the mod's newer version of it, for when a mod updates a
 * table that's been overridden. What only one side changed is taken from that side. Where both
 * changed the same thing, the dev's version is kept and it counts as a conflict to look at.
 *
 * <p>Lists of entries are matched up by what each entry is, its kind and the item, tag or table
 * it names, so a mod adding or moving an item doesn't make every entry after it look changed. The
 * second and later of the same thing are told apart by their order. Lists of things with no name of
 * their own, like pools, are lined up in order: a pool the mod added or removed is added or removed,
 * and one both sides changed, or one changed and the other removed, is a conflict of its own.
 */
public final class JsonMerge {
    private JsonMerge() {
    }

    /** The merged table, and how many places both sides changed, where the dev's version was kept. */
    public record Result(JsonElement merged, int conflicts) {
    }

    public static Result merge(JsonElement base, JsonElement mine, JsonElement theirs) {
        int[] conflicts = new int[1];
        JsonElement merged = merge(base, mine, theirs, conflicts);
        return new Result(merged, conflicts[0]);
    }

    /** Null stands for "not there". */
    private static JsonElement merge(JsonElement base, JsonElement mine, JsonElement theirs, int[] conflicts) {
        if (Objects.equals(mine, theirs)) {
            return copy(mine);
        }
        if (Objects.equals(base, mine)) {
            return copy(theirs);
        }
        if (Objects.equals(base, theirs)) {
            return copy(mine);
        }
        if (mine != null && theirs != null && mine.isJsonObject() && theirs.isJsonObject()) {
            JsonObject b = base != null && base.isJsonObject() ? base.getAsJsonObject() : new JsonObject();
            return mergeObjects(b, mine.getAsJsonObject(), theirs.getAsJsonObject(), conflicts);
        }
        if (mine != null && theirs != null && mine.isJsonArray() && theirs.isJsonArray()) {
            JsonArray b = base != null && base.isJsonArray() ? base.getAsJsonArray() : new JsonArray();
            return mergeArrays(b, mine.getAsJsonArray(), theirs.getAsJsonArray(), conflicts);
        }
        conflicts[0]++;
        return copy(mine);
    }

    private static JsonObject mergeObjects(JsonObject base, JsonObject mine, JsonObject theirs, int[] conflicts) {
        Set<String> keys = new LinkedHashSet<>(theirs.keySet());
        keys.addAll(mine.keySet());
        keys.addAll(base.keySet());
        JsonObject out = new JsonObject();
        for (String key : keys) {
            JsonElement merged = merge(base.get(key), mine.get(key), theirs.get(key), conflicts);
            if (merged != null) {
                out.add(key, merged);
            }
        }
        return out;
    }

    private static JsonArray mergeArrays(JsonArray base, JsonArray mine, JsonArray theirs, int[] conflicts) {
        Map<String, JsonElement> baseByName = byKey(base);
        Map<String, JsonElement> mineByName = byKey(mine);
        Map<String, JsonElement> theirsByName = byKey(theirs);
        JsonArray out = new JsonArray();
        if (baseByName != null && mineByName != null && theirsByName != null) {
            // Their order, then anything only the dev added, in the dev's order.
            List<String> names = new ArrayList<>(theirsByName.keySet());
            for (String name : mineByName.keySet()) {
                if (!theirsByName.containsKey(name)) {
                    names.add(name);
                }
            }
            for (String name : names) {
                JsonElement merged = merge(baseByName.get(name), mineByName.get(name), theirsByName.get(name), conflicts);
                if (merged != null) {
                    out.add(merged);
                }
            }
            return out;
        }
        // Items with no name of their own, like pools, are lined up by order: what each side kept, changed, removed or added.
        Aligned mineNow = align(base, mine);
        Aligned theirsNow = align(base, theirs);
        for (int i = 0; i <= base.size(); i++) {
            List<JsonElement> added = new ArrayList<>(theirsNow.added().get(i));
            for (JsonElement element : mineNow.added().get(i)) {
                if (!added.contains(element)) {
                    added.add(element);
                }
            }
            added.forEach(element -> out.add(element.deepCopy()));
            if (i < base.size()) {
                JsonElement merged = merge(base.get(i), mineNow.now()[i], theirsNow.now()[i], conflicts);
                if (merged != null) {
                    out.add(merged);
                }
            }
        }
        return out;
    }

    /** What each item of base became on one side, null where it's gone, and what that side added before each item and at the end. */
    private record Aligned(JsonElement[] now, List<List<JsonElement>> added) {
    }

    /**
     * Lines one side up with base, keeping both in order. Items the same on both are matched first, as many as can
     * be. Between two matches, items are taken as changed one for one when both have as many, or else those alike
     * are; base's left over were removed and the side's added.
     */
    private static Aligned align(JsonArray base, JsonArray side) {
        Aligned aligned = new Aligned(new JsonElement[base.size()], new ArrayList<>());
        for (int i = 0; i <= base.size(); i++) {
            aligned.added().add(new ArrayList<>());
        }
        int i = 0;
        int j = 0;
        for (int[] same : lineUp(base, 0, base.size(), side, 0, side.size(), JsonElement::equals)) {
            fillGap(aligned, base, side, i, same[0], j, same[1]);
            aligned.now()[same[0]] = side.get(same[1]);
            i = same[0] + 1;
            j = same[1] + 1;
        }
        fillGap(aligned, base, side, i, base.size(), j, side.size());
        return aligned;
    }

    /** Base's items i to toI and the side's j to toJ, which lie between two matches. What the side adds goes before what it removes. */
    private static void fillGap(Aligned aligned, JsonArray base, JsonArray side, int i, int toI, int j, int toJ) {
        List<int[]> changed = new ArrayList<>();
        if (toI - i == toJ - j) {
            for (int k = 0; k < toI - i; k++) {
                changed.add(new int[] {i + k, j + k});
            }
        } else {
            changed = lineUp(base, i, toI, side, j, toJ, JsonMerge::alike);
        }
        for (int[] pair : changed) {
            while (j < pair[1]) {
                aligned.added().get(i).add(side.get(j++));
            }
            aligned.now()[pair[0]] = side.get(pair[1]);
            i = pair[0] + 1;
            j = pair[1] + 1;
        }
        while (j < toJ) {
            aligned.added().get(i).add(side.get(j++));
        }
    }

    /** The most pairs of base's items i to toI and the side's j to toJ that match, in order on both (a longest common subsequence). */
    private static List<int[]> lineUp(JsonArray base, int fromI, int toI, JsonArray side, int fromJ, int toJ, BiPredicate<JsonElement, JsonElement> match) {
        int[][] best = new int[toI - fromI + 1][toJ - fromJ + 1];
        for (int i = toI - 1; i >= fromI; i--) {
            for (int j = toJ - 1; j >= fromJ; j--) {
                int a = i - fromI;
                int b = j - fromJ;
                best[a][b] = match.test(base.get(i), side.get(j)) ? best[a + 1][b + 1] + 1 : Math.max(best[a + 1][b], best[a][b + 1]);
            }
        }
        List<int[]> pairs = new ArrayList<>();
        int i = fromI;
        int j = fromJ;
        while (i < toI && j < toJ) {
            if (match.test(base.get(i), side.get(j)) && best[i - fromI][j - fromJ] == best[i - fromI + 1][j - fromJ + 1] + 1) {
                pairs.add(new int[] {i++, j++});
            } else if (best[i - fromI + 1][j - fromJ] >= best[i - fromI][j - fromJ + 1]) {
                i++;
            } else {
                j++;
            }
        }
        return pairs;
    }

    /** Whether two items share at least half their values, each counted with where it sits, so one is likely the other changed. */
    private static boolean alike(JsonElement a, JsonElement b) {
        Set<String> inA = values(a, "", new HashSet<>());
        Set<String> inB = values(b, "", new HashSet<>());
        Set<String> both = new HashSet<>(inA);
        both.retainAll(inB);
        return 2 * both.size() >= inA.size() + inB.size() - both.size();
    }

    /** Every plain value in an element, as the path of names to it (lists' positions left out) and the value. */
    private static Set<String> values(JsonElement element, String path, Set<String> out) {
        if (element.isJsonObject()) {
            element.getAsJsonObject().entrySet().forEach(member -> values(member.getValue(), path + "." + member.getKey(), out));
        } else if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(item -> values(item, path, out));
        } else {
            out.add(path + "=" + element);
        }
        return out;
    }

    /**
     * Keys each object in the array, or returns null if they can't all be told apart. An object with a
     * type is keyed by its type and what it names, and repeats get " #2", " #3" and so on, so an empty
     * entry, or an item listed twice, still has a unique key. Other objects are keyed by a name field,
     * which must be unique.
     */
    private static Map<String, JsonElement> byKey(JsonArray array) {
        Map<String, JsonElement> out = new LinkedHashMap<>();
        Map<String, Integer> seen = new HashMap<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                return null;
            }
            JsonObject object = element.getAsJsonObject();
            String key;
            if (object.get("type") instanceof JsonPrimitive kind) {
                key = kind.getAsString() + " " + named(object);
            } else if (object.get("name") instanceof JsonPrimitive name && !seen.containsKey(name.getAsString())) {
                key = name.getAsString();
            } else {
                return null;
            }
            int count = seen.merge(key, 1, Integer::sum);
            out.put(count == 1 ? key : key + " #" + count, element);
        }
        return out;
    }

    /** What an entry names: its item, or its table or tag under whichever key this version of the game has for those. */
    private static String named(JsonObject entry) {
        for (String key : List.of("name", "value", "items")) {
            if (entry.get(key) instanceof JsonPrimitive named) {
                return named.getAsString();
            }
        }
        return "";
    }

    private static JsonElement copy(JsonElement element) {
        return element == null ? null : element.deepCopy();
    }
}
