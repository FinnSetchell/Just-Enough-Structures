package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.overrides.Outcome;
import com.finndog.justenoughstructures.overrides.StructureFiles.Kind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.chat.Component;

/** The files opened in the file editor, each with its own unsaved changes, and the saving of them all together. */
public final class StructureEdits {
    /** Each file is saved after those it can name, as the server refuses one that names something missing. */
    private static final List<Kind> SAVE_ORDER = List.of(Kind.PROCESSORS, Kind.POOL, Kind.BIOMES, Kind.STRUCTURE, Kind.SET);

    /** Where files are saved to and come from: the server, or in a test, something standing in for it. */
    public interface Store {
        /** Saves a file as {@code json}, and gives what the server says. */
        CompletableFuture<Component> save(StructureEdit edit, String json);

        /** Gets the file as it's saved now into {@code edit}, which keeps what's unsaved. */
        CompletableFuture<Void> fetch(StructureEdit edit);
    }

    /** What's told once saving ends. */
    public interface Saved {
        /** All of them are saved: how many, the server's reply to the last, and whether any waits for the world to be opened again. */
        void all(int files, Component reply, boolean reopen);

        /** The server refused this one, so it and those after it are still unsaved. {@code saved} are those before it. */
        void refused(StructureEdit edit, Component why, List<StructureEdit> saved);
    }

    private final Store store;
    private final Map<StructureEdit.Key, StructureEdit> edits = new LinkedHashMap<>();
    private boolean saving;

    public StructureEdits(Store store) {
        this.store = store;
    }

    /** The file, or null if it hasn't been opened. */
    public StructureEdit get(StructureEdit.Key key) {
        return edits.get(key);
    }

    /** Opens a file, getting it from the server unless that's been done. */
    public StructureEdit open(StructureEdit.Key key) {
        StructureEdit edit = edits.computeIfAbsent(key, StructureEdit::new);
        if (edit.view() == null && edit.problem() == null) {
            store.fetch(edit);
        }
        return edit;
    }

    public int unsaved() {
        return (int) edits.values().stream().filter(StructureEdit::dirty).count();
    }

    public boolean saving() {
        return saving;
    }

    /** Lets files be saved again after no reply came. */
    public void giveUp() {
        saving = false;
    }

    /** Closes every file, so each is as the server has it when it's opened again. */
    public void clear() {
        edits.clear();
    }

    /** Closes a file, so it's as the server has it when it's opened again. */
    public void close(StructureEdit.Key key) {
        edits.remove(key);
    }

    /** Every file that's been opened. */
    public List<StructureEdit> opened() {
        return List.copyOf(edits.values());
    }

    public void discard() {
        edits.values().forEach(StructureEdit::discard);
    }

    /** Saves every changed file, one after another, and stops at the first the game can't use. False if none has changed. */
    public boolean save(Saved then) {
        List<StructureEdit> changed = new ArrayList<>(edits.values().stream().filter(StructureEdit::dirty).toList());
        if (changed.isEmpty()) {
            return false;
        }
        changed.sort(Comparator.comparingInt(edit -> SAVE_ORDER.indexOf(edit.key().kind())));
        saving = true;
        saveNext(changed, new ArrayList<>(), 0, changed.stream().anyMatch(edit -> !edit.key().kind().reloads()), then);
        return true;
    }

    /**
     * Saves the first of the files left. One that names a file still to be saved goes to the back of the
     * queue; {@code putBack} counts those since the last that saved, so it ends when none left can be.
     */
    private void saveNext(List<StructureEdit> left, List<StructureEdit> done, int putBack, boolean reopen, Saved then) {
        StructureEdit edit = left.get(0);
        String json = edit.json();
        store.save(edit, json).thenAccept(reply -> {
            boolean newPlace = Outcome.says(reply, "files.saved_biomes_reopen");
            if (newPlace || Outcome.says(reply, "files.saved") || Outcome.says(reply, "files.saved_biomes")) {
                edit.saved(json);
                done.add(edit);
                CompletableFuture<Void> fetched = store.fetch(edit);
                left.remove(0);
                if (left.isEmpty()) {
                    // Not before the file is back, as the next save says which version it was made from.
                    fetched.thenRun(() -> saving = false);
                    then.all(done.size(), reply, reopen || newPlace);
                } else {
                    saveNext(left, done, 0, reopen || newPlace, then);
                }
            } else if (Outcome.says(reply, "files.missing") && putBack + 1 < left.size()) {
                left.add(left.remove(0));
                saveNext(left, done, putBack + 1, reopen, then);
            } else {
                if (Outcome.says(reply, "files.changed_since")) {
                    // Saving again replaces the newer one, now the player knows of it.
                    store.fetch(edit).thenRun(() -> saving = false);
                } else {
                    saving = false;
                }
                then.refused(edit, reply, done);
            }
        });
    }
}
