package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.screen.StructureEdit;
import com.finndog.justenoughstructures.client.screen.StructureEdits;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;

/** The structure files open in the file editor: what counts as unsaved, and the order they're saved in. */
public final class StructureEditTests {
    private static final String FILES = "screen.justenoughstructures.files.";
    private static final String MODS = "{\"size\": 7}";

    private StructureEditTests() {
    }

    private static StructureEdit.Key key(Kind kind, String path) {
        return new StructureEdit.Key(kind, Ids.parse("jes_test:" + path));
    }

    private static LootOverrides.View view(StructureEdit edit, String original, String current) {
        return new LootOverrides.View(edit.key().id(), current, original, null, original.equals(current) ? LootOverrides.Status.NONE : LootOverrides.Status.ACTIVE);
    }

    /** Going back to what's saved, by Undo, by hand or in the JSON, leaves nothing to save. JSON that doesn't read is unsaved, and never replaces the draft. */
    public static void whatsSavedIsntUnsaved(GameTestHelper helper) {
        StructureEdit edit = new StructureEdit(key(Kind.STRUCTURE, "tower"));
        edit.loaded(view(edit, MODS, MODS), false);
        helper.assertTrue(!edit.dirty() && edit.asOriginal(), "a file just opened counts as changed");
        edit.draft().addProperty("size", 3);
        edit.changed();
        helper.assertTrue(edit.dirty() && !edit.asOriginal(), "a change doesn't count");
        helper.assertTrue(edit.step(false) && !edit.dirty(), "undoing the only change leaves something to save");
        helper.assertTrue(edit.step(true) && edit.dirty() && edit.draft().get("size").getAsInt() == 3, "making the change again gave " + edit.json());

        edit.type("{\"size\": ");
        helper.assertTrue(edit.dirty() && !edit.settle() && edit.typing(), "JSON that doesn't read was taken in");
        edit.type("{\"size\":7}");
        helper.assertTrue(edit.settle() && !edit.dirty() && !edit.typing(), "the mod's file typed out again still counts as changed");

        edit.draft().addProperty("size", 4);
        edit.changed();
        edit.loaded(view(edit, MODS, "{\"size\": 5}"), false);
        helper.assertTrue(edit.dirty() && edit.draft().get("size").getAsInt() == 4, "a newer file from the server replaced what's unsaved");
        edit.loaded(view(edit, MODS, "{\"size\": 4}"), false);
        helper.assertTrue(!edit.dirty(), "what the server has now still counts as unsaved");
        edit.revert();
        helper.assertTrue(edit.asOriginal() && edit.dirty() && edit.canUndo(), "going back to the mod's file isn't a change of its own");

        StructureEdit made = new StructureEdit(key(Kind.POOL, "made"));
        made.loaded(new LootOverrides.View(made.key().id(), null, null, null, LootOverrides.Status.NONE), false);
        made.draft().addProperty("fallback", "jes_test:other");
        made.changed();
        helper.assertTrue(made.dirty() && made.step(false) && !made.dirty(), "a new file with its only change undone still counts as unsaved");
        helper.succeed();
    }

    /**
     * A newer file from the server, saved by someone else meanwhile, is taken in when nothing was changed
     * here, so it isn't left to be undone by the next save. The same file again changes nothing.
     */
    public static void newerFilesAreTakenIn(GameTestHelper helper) {
        Server server = new Server();
        server.files.put("tower", "{\"size\": 5}");
        StructureEdits edits = new StructureEdits(server);
        StructureEdit edit = edits.open(key(Kind.STRUCTURE, "tower"));
        server.files.put("tower", "{\"size\": 6}");
        server.fetch(edit);
        helper.assertTrue(!edit.dirty() && edit.draft().get("size").getAsInt() == 6 && !edit.canUndo(),
                "someone else's save came in as unsaved " + edit.dirty() + ", showing " + edit.json());

        edit.draft().addProperty("size", 8);
        edit.changed();
        helper.assertTrue(edits.save(new Told()) && server.saved.equals(List.of("tower")), "the change wasn't saved");
        helper.assertTrue(!edit.dirty() && edit.step(false) && edit.draft().get("size").getAsInt() == 6, "a save can't be undone once it's read back");
        helper.succeed();
    }

    /** What the server changes in a file itself goes under what's unsaved here, and both are saved next. */
    public static void changesStayOverTheServers(GameTestHelper helper) {
        StructureEdit edit = new StructureEdit(key(Kind.STRUCTURE, "tower"));
        edit.loaded(view(edit, "{\"size\": 5, \"start_pool\": \"a\"}", "{\"size\": 5, \"start_pool\": \"a\"}"), false);
        edit.draft().addProperty("size", 8);
        edit.changed();
        edit.rebase(view(edit, "{\"size\": 5, \"start_pool\": \"a\"}", "{\"size\": 5, \"start_pool\": \"copy\"}"));
        helper.assertTrue(edit.dirty() && edit.draft().get("size").getAsInt() == 8 && edit.draft().get("start_pool").getAsString().equals("copy"), "the file became " + edit.json());

        StructureEdit clean = new StructureEdit(key(Kind.STRUCTURE, "tower"));
        clean.loaded(view(clean, "{\"size\": 5}", "{\"size\": 5}"), false);
        clean.rebase(view(clean, "{\"size\": 5}", "{\"size\": 6}"));
        helper.assertTrue(!clean.dirty() && clean.draft().get("size").getAsInt() == 6, "with nothing unsaved it became " + clean.json());
        helper.succeed();
    }

    /** Stands in for the server: it refuses a file while one it names isn't saved yet, and keeps the order they were saved in. */
    private static final class Server implements StructureEdits.Store {
        final Map<String, String> needs = new HashMap<>();
        final Set<String> broken = new HashSet<>();
        final List<String> saved = new ArrayList<>();
        final Map<String, String> files = new HashMap<>();

        @Override
        public CompletableFuture<Component> save(StructureEdit edit, String json) {
            String path = edit.key().id().getPath();
            String needed = needs.get(path);
            String reply = broken.contains(path) ? "invalid" : needed != null && !saved.contains(needed) ? "missing" : "saved";
            if (reply.equals("saved")) {
                saved.add(path);
                files.put(path, json);
            }
            return CompletableFuture.completedFuture(Component.translatable(FILES + reply));
        }

        @Override
        public CompletableFuture<Void> fetch(StructureEdit edit) {
            edit.loaded(view(edit, MODS, files.getOrDefault(edit.key().id().getPath(), MODS)), false);
            return CompletableFuture.completedFuture(null);
        }
    }

    private static final class Told implements StructureEdits.Saved {
        int files;
        boolean reopen;
        String refused;
        List<String> before;

        @Override
        public void all(int files, Component reply, boolean reopen) {
            this.files = files;
            this.reopen = reopen;
        }

        @Override
        public void refused(StructureEdit edit, Component why, List<StructureEdit> saved) {
            before = saved.stream().map(done -> done.key().id().getPath()).toList();
            refused = edit.key().id().getPath() + " " + TestSupport.key(why).substring(FILES.length());
        }
    }

    private static StructureEdits changed(Server server, StructureEdit.Key... keys) {
        StructureEdits edits = new StructureEdits(server);
        for (StructureEdit.Key key : keys) {
            StructureEdit edit = edits.open(key);
            edit.draft().addProperty("size", 1);
            edit.changed();
        }
        return edits;
    }

    /** Files are saved after those they can name, whatever order they were changed in. One that has to wait for another goes behind all that are left. */
    public static void namedFilesAreSavedFirst(GameTestHelper helper) {
        Server server = new Server();
        server.needs.put("first", "second");
        server.needs.put("tower", "first");
        StructureEdits edits = changed(server, key(Kind.SET, "set"), key(Kind.STRUCTURE, "tower"), key(Kind.POOL, "first"), key(Kind.POOL, "second"),
                key(Kind.PROCESSORS, "rot"));
        edits.open(key(Kind.BIOMES, "untouched"));
        Told told = new Told();
        helper.assertTrue(edits.save(told), "nothing was saved");
        helper.assertTrue(server.saved.equals(List.of("rot", "second", "set", "first", "tower")), "saved in the order " + server.saved);
        helper.assertTrue(told.files == 5 && told.reopen && told.refused == null && edits.unsaved() == 0 && !edits.saving(),
                told.files + " files were said to be saved, " + edits.unsaved() + " aren't, and it refused " + told.refused);
        helper.assertTrue(!edits.save(told), "with nothing changed, something was saved");
        helper.succeed();
    }

    /** One that's refused stays unsaved with those after it, and so do two that each name the other, instead of being tried for ever. */
    public static void refusedFilesStayUnsaved(GameTestHelper helper) {
        Server server = new Server();
        server.broken.add("tower");
        StructureEdits edits = changed(server, key(Kind.POOL, "pool"), key(Kind.STRUCTURE, "tower"), key(Kind.SET, "set"));
        Told told = new Told();
        edits.save(told);
        helper.assertTrue("tower invalid".equals(told.refused) && List.of("pool").equals(told.before) && server.saved.equals(List.of("pool")) && edits.unsaved() == 2 && !edits.saving(),
                "it refused " + told.refused + " and told of " + told.before + " after saving " + server.saved + ", with " + edits.unsaved() + " left");

        Server round = new Server();
        round.needs.put("a", "b");
        round.needs.put("b", "a");
        edits = changed(round, key(Kind.POOL, "a"), key(Kind.POOL, "b"));
        told = new Told();
        edits.save(told);
        helper.assertTrue(told.refused != null && told.refused.endsWith("missing") && edits.unsaved() == 2 && !edits.saving(), "two pools that name each other gave " + told.refused);
        helper.succeed();
    }
}
