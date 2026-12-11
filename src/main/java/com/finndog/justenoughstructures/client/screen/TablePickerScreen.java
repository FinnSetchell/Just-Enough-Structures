package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Picks the loot table for one container in a structure: any table the structures use, one typed
 * by id, or a new one made and saved in the editor first. The change is saved on the server as a
 * patch to the container's template and applies from the next /reload.
 */
public final class TablePickerScreen extends PickerScreen<ResourceLocation> {
    private final StructureSnapshot.Source source;
    private final String current;
    private final Component containerName;
    private ResourceLocation typed;
    /** Starts a new table as a copy of another. Null where there's no room for it. */
    private Button copy;
    private boolean indexed;
    private int indexSeen = FoundIn.changes();

    TablePickerScreen(Screen parent, StructureSnapshot.Source source, String current, Component containerName) {
        super(Component.translatable("screen.justenoughstructures.picker.title", containerName), parent, "picker");
        this.source = source;
        this.current = current;
        this.containerName = containerName;
        ClientIndex.index();
    }

    /** Where the picker is, for Back and Forward: which container it's picking for. */
    private record PickerLayer(StructureSnapshot.Source source, String current, Component containerName) implements Nav.Layer {
        @Override
        public Object key() {
            return List.of("picker", source.template(), source.pos());
        }

        @Override
        public Component label() {
            return Component.translatable("screen.justenoughstructures.nav.picker");
        }

        @Override
        public Screen open(Screen below) {
            return new TablePickerScreen(below, source, current, containerName);
        }
    }

    @Override
    public Nav.Layer layer() {
        return new PickerLayer(source, current, containerName);
    }

    /** Puts a table just saved in the editor into the search box, which selects it. */
    void useSaved(ResourceLocation id) {
        search.setValue(id.toString());
    }

    @Override
    protected void addButtons(int left, int y) {
        Component label = Component.translatable("screen.justenoughstructures.picker.new");
        int newWidth = font.width(label) + 12;
        addRenderableWidget(Button.builder(label, b -> newTable(null))
                .bounds(left, y, newWidth, 20).tooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.picker.new_hint"))).build());
        Component copyLabel = Component.translatable("screen.justenoughstructures.picker.copy");
        int copyWidth = font.width(copyLabel) + 12;
        copy = null;
        // Only where it fits beside the buttons on the right.
        if (left + newWidth + 4 + copyWidth + 4 <= buttonsRight()) {
            copy = addRenderableWidget(Button.builder(copyLabel, b -> newTable(copySource()))
                    .bounds(left + newWidth + 4, y, copyWidth, 20).tooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.picker.copy_hint"))).build());
        }
    }

    @Override
    protected void updateUse() {
        super.updateUse();
        if (copy != null) {
            copy.active = copySource() != null;
        }
    }

    /** Returns the table a copy would start from: the one selected in the list, otherwise the container's current table. */
    private ResourceLocation copySource() {
        if (picked != null && !picked.equals(typed)) {
            return picked;
        }
        return current == null || current.isEmpty() ? null : ResourceLocation.tryParse(current);
    }

    @Override
    protected List<ResourceLocation> matching(String query) {
        List<ResourceLocation> all = new ArrayList<>(FoundIn.allTables());
        all.sort(Comparator.comparing((ResourceLocation id) -> StructureNames.lootTable(id.toString())).thenComparing(ResourceLocation::toString));
        List<ResourceLocation> out = new ArrayList<>();
        for (ResourceLocation id : all) {
            if (query.isEmpty() || id.toString().contains(query) || StructureNames.lootTable(id.toString()).toLowerCase(Locale.ROOT).contains(query)) {
                out.add(id);
            }
        }
        // A full id, like a table just made in the editor, can be selected even if no structure uses
        // it yet. Typing a full id selects it, unless another row is already selected.
        ResourceLocation full = query.contains(":") ? ResourceLocation.tryParse(query) : null;
        boolean pickedTyped = picked != null && picked.equals(typed);
        typed = full != null && !all.contains(full) ? full : null;
        if (typed != null) {
            out.add(0, typed);
        }
        if (full != null && (picked == null || pickedTyped)) {
            picked = full;
        }
        return out;
    }

    @Override
    protected boolean inUseNow(ResourceLocation table) {
        return table.toString().equals(current);
    }

    @Override
    protected ResourceLocation template() {
        return source.template();
    }

    @Override
    protected CompletableFuture<PackToolsRequests.EditReply> save(ResourceLocation table) {
        return PackToolsRequests.containerAction(source.template(), source.pos(), table);
    }

    @Override
    protected String savedReply() {
        return "container.saved";
    }

    @Override
    protected String name(ResourceLocation table) {
        return StructureNames.lootTable(table.toString());
    }

    @Override
    protected Component nothingShown() {
        return FoundIn.ready() ? super.nothingShown() : Component.translatable(ClientIndex.indexFailed() ? "screen.justenoughstructures.index_failed"
                : "screen.justenoughstructures.indexing");
    }

    @Override
    protected void drawRow(GuiGraphics g, ResourceLocation id, int left, int y, int right) {
        String name = id.equals(typed) ? Component.translatable("screen.justenoughstructures.picker.typed", id.toString()).getString()
                : StructureNames.lootTable(id.toString());
        Gui.fitted(g, font, name, left + 6, y + 3, right - left - 14, Gui.label());
        Gui.fineClipped(g, font, id.toString(), left + 6, y + 13, right - left - 14, Gui.labelSoft());
    }

    /**
     * Opens the editor on a new table, named as typed, or after the table it starts as a copy of when
     * there is one, or after the container's template. Save it, then pick it here.
     */
    private void newTable(ResourceLocation copyOf) {
        ResourceLocation id = typed;
        if (id == null && copyOf != null) {
            id = TableCopy.id(copyOf, FoundIn.allTables());
        }
        if (id == null) {
            String path = source.template().getPath();
            id = Ids.of("justenoughstructures", "chests/" + path.substring(path.lastIndexOf('/') + 1));
        }
        search.setValue(id.toString());
        Nav.remember();
        // On save, useSaved puts the final id in the search box, which selects it.
        minecraft.setScreen(new LootEditorScreen(this, id, StructureNames.lootTable(id.toString()), this::useSaved, copyOf));
    }

    @Override
    public void tick() {
        super.tick();
        if (FoundIn.ready() && (!indexed || indexSeen != FoundIn.changes())) {
            indexed = true;
            indexSeen = FoundIn.changes();
            refilter();
        }
    }

    // ------------------------------------------------------------------ test hooks for the scripted scenarios

    /** Whether the list of tables is ready. */
    public boolean ready() {
        return indexed;
    }

    /** Selects a row of the list. */
    public void pick(int row) {
        if (row >= 0 && row < shown.size()) {
            picked = shown.get(row);
            updateUse();
        }
    }

    /** Presses Use it. */
    public void useIt() {
        apply(false);
    }
}
