package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.StructureFileList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Pack tools' first page, Your edits: every edit in a list, those that need a look first, then the
 * rest, each part grouped by mod, with chips for each kind and a search. The selected one is beside
 * the list, as in Loot tables: its status, what can be done with it, and what it changed, a change's
 * two sides in two slots with their own tooltips.
 */
final class ToolsOverview extends ToolsSection {
    /** What the chips over the list show. A structure that needs a look counts as each kind of change it holds. */
    private enum Kind {
        ALL("filter.all"), LOOT("kind.loot"), CHESTS("section.chests"), SPAWNERS("section.spawners"), PIECES("kind.pieces"), STRUCTURES("section.structures");

        private final String key;

        Kind(String key) {
            this.key = key;
        }

        String label() {
            return Component.translatable("screen.justenoughstructures.tools." + key).getString();
        }
    }

    /** The part of an edit beside the list, under its status and buttons. Returns its height. */
    private interface Details {
        int draw(GuiGraphics g, ToolsUi ui, int x, int y, int w);
    }

    /**
     * One edit: its key for selecting it, the mod it's grouped under, whether it needs a look, its kinds,
     * its row in the list, and beside the list its id, status, buttons and details. {@code words} are
     * what the search finds it by besides its name, line, id and mod.
     */
    private record Edit(String key, String mod, boolean look, Set<Kind> kinds, Icon icon, String name, Component mark, int markColour,
                        String line, String id, Component status, int statusKind, List<RowButton> buttons, Details details, List<String> words) {
    }

    private final Scroller list = new Scroller();
    private final Scroller detail = new Scroller();
    private final ToolsSearch search = new ToolsSearch("screen.justenoughstructures.tools.search_edits", list::reset);
    private Kind kind = Kind.ALL;
    private String selected;
    /** How many rows the list showed when last drawn. */
    private int listed;
    /** Whether the list and the selected edit were last shown one at a time instead of side by side. */
    private boolean single;
    /** Each slot drawn last frame, top to bottom: its middle and its tooltip. Test hook for the scripted scenarios. */
    private final List<Slot> slots = new ArrayList<>();

    private record Slot(int x, int y, List<Component> tip) {
    }

    ToolsOverview(PackToolsScreen screen) {
        super(screen);
    }

    @Override
    String count() {
        PackToolsState state = screen.state();
        int waiting = state == null ? 0 : state.waiting() + state.waitingToReopen();
        return waiting == 0 ? "" : String.valueOf(waiting);
    }

    @Override
    Object selection() {
        return selected;
    }

    @Override
    void select(Object selection) {
        selected = selection instanceof String key ? key : null;
        detail.reset();
    }

    @Override
    Object parse(String text) {
        return text == null || text.isEmpty() ? null : text;
    }

    @Override
    void init(int x, int y, int w, int h) {
        search.hide();
        if (!oneAtATime(w) || selected == null) {
            search.add(screen, font, x + 1, y + 1, idListWidth(w) - 2);
        }
    }

    @Override
    void tick() {
        search.tick();
    }

    @Override
    ToolsSearch search() {
        return search;
    }

    @Override
    int listed() {
        return listed;
    }

    @Override
    boolean scroll(double mouseX, double mouseY, double delta) {
        // Only the visible one scrolls; see oneAtATime.
        return (!single || selected == null) && list.scroll(mouseX, mouseY, delta)
                || (!single || selected != null) && detail.scroll(mouseX, mouseY, delta);
    }

    private void show(Kind k) {
        kind = k;
        list.reset();
    }

    private boolean shown(Edit edit) {
        if (kind != Kind.ALL && !edit.kinds().contains(kind)) {
            return false;
        }
        List<String> texts = new ArrayList<>(edit.words());
        texts.add(edit.name());
        texts.add(edit.line());
        texts.add(edit.id());
        texts.add(edit.mod());
        return search.matches(texts.toArray(String[]::new));
    }

    @Override
    void render(GuiGraphics g, ToolsUi ui, int x, int y, int w, int h, int mouseX, int mouseY) {
        PackToolsState state = screen.state();
        slots.clear();
        List<Edit> all = edits(state);
        List<Edit> rows = new ArrayList<>(all.stream().filter(this::shown).toList());
        // Those needing a look first, then each part by mod, as the Structures tab groups structures.
        rows.sort(Comparator.comparing((Edit e) -> !e.look()).thenComparing(Edit::mod, String.CASE_INSENSITIVE_ORDER));
        listed = rows.size();
        Edit picked = all.stream().filter(e -> e.key().equals(selected)).findFirst().orElse(rows.isEmpty() ? null : rows.get(0));

        single = oneAtATime(w);
        if (single && selected != null && picked != null) {
            int cy = backToList(g, ui, x, y);
            int dTop = detail.begin(g, ui, x, cy, w, y + h - cy);
            int end = details(g, ui, x, dTop, detail.width(), picked);
            detail.end(g, ui, end - dTop);
            return;
        }
        int leftW = idListWidth(w);
        // The kinds under the search box, onto a second line when they don't fit on one.
        int cx = x;
        int cy = y + 19;
        for (Kind k : Kind.values()) {
            int chipW = Gui.fineWidth(font, k.label()) + 6;
            if (cx > x && cx + chipW > x + leftW) {
                cx = x;
                cy += ui.chipHeight() + 2;
            }
            cx += ui.tabChip(g, k.label(), cx, cy, kind == k, () -> show(k)) + 2;
        }
        int listTop = cy + ui.chipHeight() + 4;
        Gui.inset(g, x, listTop, leftW, y + h - listTop, Gui.Tone.PANEL);
        int top = list.begin(g, ui, x + 1, listTop + 1, leftW - 2, y + h - listTop - 2);
        int rw = list.width();
        int ry = top;
        Boolean look = null;
        String mod = null;
        for (Edit edit : rows) {
            // A part's heading, and a mod's, only over rows the search and chips leave.
            if (!Boolean.valueOf(edit.look()).equals(look)) {
                look = edit.look();
                ry += listHeading(g, x, ry, Component.translatable(look ? "screen.justenoughstructures.tools.needs_look"
                        : "screen.justenoughstructures.tools.recent").getString(), look ? ToolsUi.changed() : Gui.labelSoft());
                mod = null;
            }
            if (!edit.mod().equals(mod)) {
                mod = edit.mod();
                ry += modHeader(g, x + 1, ry, rw, mod, rw - 6);
            }
            ry += row(g, ui, x + 1, ry, rw, edit.icon(), edit.name(), edit.mark(), edit.markColour(), edit.line(), List.of(),
                    () -> screen.pick(edit.key()), 0, edit == picked);
        }
        if (rows.isEmpty()) {
            String none = all.isEmpty() ? "no_edits" : "no_match";
            Gui.fineWrapped(g, font, Component.translatable("screen.justenoughstructures.tools." + none), x + 4, ry + 3, rw - 8, Gui.labelSoft());
            ry += 20;
        }
        list.end(g, ui, ry - top);
        if (single || picked == null) {
            return;
        }
        int dx = x + leftW + DETAIL_GAP;
        int dTop = detail.begin(g, ui, dx, y, detailWidth(w, leftW), h);
        int end = details(g, ui, dx, dTop, detail.width(), picked);
        detail.end(g, ui, end - dTop);
    }

    /** The selected edit: what it is, its status, its buttons, and what it changed. Returns the y below it. */
    private int details(GuiGraphics g, ToolsUi ui, int x, int y, int w, Edit edit) {
        int cy = y + row(g, ui, x, y, w, edit.icon(), edit.name(), edit.mark(), edit.markColour(), edit.id(), List.of(), null, 0, false) + 2;
        cy += ui.status(g, edit.status(), x, cy, w, edit.statusKind()) + 4;
        if (!edit.buttons().isEmpty()) {
            cy = buttonRow(g, ui, x + 2, cy, w - 2, edit.buttons()) + 6;
        }
        return edit.details() == null ? cy : cy + edit.details().draw(g, ui, x, cy, w);
    }

    /** Every edit, in the order they're listed within a part and a mod: structures, tables, chests, spawners, blocks, mobs. */
    private List<Edit> edits(PackToolsState state) {
        List<Edit> out = new ArrayList<>();
        for (NeedsLook.Entry entry : NeedsLook.structures(state)) {
            out.add(structureEdit(state, entry));
        }
        NeedsLook.files(state).forEach(file -> out.add(fileEdit(state, file)));
        Set<ResourceLocation> needLook = new HashSet<>(NeedsLook.tables(state));
        for (ResourceLocation table : NeedsLook.tables(state)) {
            out.add(tableEdit(table, state.overrides().get(table), true));
        }
        for (Map.Entry<ResourceLocation, LootOverrides.Status> e : state.overrides().entrySet()) {
            if (!needLook.contains(e.getKey())) {
                out.add(tableEdit(e.getKey(), e.getValue(), false));
            }
        }
        for (ContainerPatches.Patch patch : state.patches()) {
            out.add(chestEdit(state, patch));
        }
        for (SpawnerPatches.Patch patch : state.spawners()) {
            out.add(spawnerEdit(state, patch));
        }
        NeedsLook.edited(state).forEach((structure, files) -> out.add(filesEdit(state, structure, files)));
        Map<ResourceLocation, List<BlockPatches.Patch>> blocks = new TreeMap<>();
        state.blocks().forEach(patch -> blocks.computeIfAbsent(patch.template(), template -> new ArrayList<>()).add(patch));
        blocks.forEach((template, patches) -> out.add(blocksEdit(state, template, patches)));
        Map<ResourceLocation, List<MobPatches.Patch>> mobs = new TreeMap<>();
        state.mobs().forEach(patch -> mobs.computeIfAbsent(patch.template(), template -> new ArrayList<>()).add(patch));
        mobs.forEach((template, patches) -> out.add(mobsEdit(state, template, patches)));
        return out;
    }

    /** The mod of the structure that uses a piece, or of the piece itself when no structure is known to. */
    private static String modOfPiece(PackToolsState state, ResourceLocation template) {
        List<ResourceLocation> users = state.pieceStructures().getOrDefault(template, List.of());
        return StructureNames.mod((users.isEmpty() ? template : users.get(0)).getNamespace());
    }

    /** The mark after a row's name while its change waits for a /reload, or else {@code mark}. */
    private Component waitingMark(boolean waiting, Component mark) {
        return waiting ? Component.translatable("screen.justenoughstructures.tools.after_reload") : mark;
    }

    /**
     * A structure with changes that no longer fit, or a piece no structure uses now: how many need a
     * choice, and beside the list each one that doesn't fit, with Look to choose.
     */
    private Edit structureEdit(PackToolsState state, NeedsLook.Entry entry) {
        ResourceLocation id = entry.structure() != null ? entry.structure() : entry.piece();
        String name = entry.structure() != null ? StructureNames.structure(id) : templateName(id);
        Icon icon = entry.structure() != null ? Icon.structure(id) : Icon.item(new ItemStack(Items.STRUCTURE_BLOCK));
        if (entry.structure() != null) {
            screen.wantThumbnail(id);
        }
        String mod = entry.structure() != null ? StructureNames.mod(id.getNamespace()) : modOfPiece(state, id);
        Set<Kind> kinds = EnumSet.noneOf(Kind.class);
        List<String> words = new ArrayList<>();
        for (Misfits.Misfit misfit : entry.misfits()) {
            kinds.add(switch (misfit.kind()) {
                case CONTAINER -> Kind.CHESTS;
                case SPAWNER -> Kind.SPAWNERS;
                case BLOCK, MOB -> Kind.PIECES;
            });
            words.add(misfitName(misfit));
            words.add(Component.translatable(reasonKey(misfit.reason())).getString());
            words.add(misfit.template().toString());
        }
        Details details = (g, ui, x, y, w) -> {
            int top = y;
            for (Misfits.Misfit misfit : entry.misfits()) {
                y += misfitRow(g, ui, x, y, w, misfit);
            }
            return y - top;
        };
        return new Edit("structure:" + id, mod, true, kinds, icon, name, null, 0,
                Component.translatable("screen.justenoughstructures.tools.need_choice", entry.misfits().size()).getString(), id.toString(),
                Component.translatable("screen.justenoughstructures.tools.needs_choice", entry.misfits().size(), entry.fit()), ToolsUi.STATUS_CHANGED,
                List.of(RowButton.of("tools.look", () -> Minecraft.getInstance().setScreen(new ChoicesScreen(screen, screen.state(), entry)))),
                details, words);
    }

    /** A structure's file whose edit the game leaves out: which structure's, and why. One no structure uses can only be deleted, once that's known. */
    private Edit fileEdit(PackToolsState state, StructureFileList.Row file) {
        ResourceLocation structure = file.users().isEmpty() ? null : file.users().get(0);
        String kindName = Component.translatable("screen.justenoughstructures.files.kind." + file.kind().key()).getString();
        String fileName = new StructureFileNames(structure != null ? structure : file.id(), List.of()).of(file.kind(), file.id());
        String name = structure != null ? StructureNames.structure(structure) : fileName;
        boolean unsure = state.mayBeUsed(file);
        List<RowButton> buttons = structure != null ? List.of(RowButton.of("files.open", () -> screen.editFile(structure, file.kind(), file.id())))
                : unsure ? List.of() : List.of(RowButton.of("files.delete_edit", () -> screen.removeFile(file)));
        return new Edit("file:" + file.kind().key() + ":" + file.id(), StructureNames.mod((structure != null ? structure : file.id()).getNamespace()), true,
                EnumSet.of(Kind.STRUCTURES), Icon.item(StructureFilePane.icon(file.kind())), name, null, 0,
                name.equals(fileName) ? kindName : kindName + ": " + fileName, file.id().toString(),
                StructureFilePane.status(file.status(), file.standing()), ToolsUi.STATUS_BAD, buttons, unsure ? ToolsOverview::stillReading : null, List.of());
    }

    /** Says that it isn't known yet whether a structure uses the file above. Returns its height. */
    private static int stillReading(GuiGraphics g, ToolsUi ui, int x, int y, int w) {
        return ui.status(g, Component.translatable("screen.justenoughstructures.files.users_not_scanned"), x, y, w, ToolsUi.STATUS_PLAIN);
    }

    /** The edited files of a structure, or one file no structure uses: how many, and beside the list each with how it stands. */
    private Edit filesEdit(PackToolsState state, ResourceLocation id, List<StructureFileList.Row> files) {
        boolean used = !files.get(0).users().isEmpty();
        boolean unsure = files.stream().anyMatch(state::mayBeUsed);
        if (used) {
            screen.wantThumbnail(id);
        }
        StructureFileNames names = new StructureFileNames(id, files);
        String count = Component.translatable("screen.justenoughstructures.tools.files_changed", files.size()).getString();
        List<String> words = new ArrayList<>();
        files.forEach(file -> words.addAll(List.of(file.id().toString(), StructureFilePane.label(files, names, StructureFilePane.key(file)))));
        Details details = (g, ui, x, y, w) -> {
            int top = y;
            for (StructureFileList.Row file : files) {
                Component status = StructureFilePane.status(file.status(), file.standing());
                List<RowButton> buttons = used ? List.of(RowButton.of("tools.edit", () -> screen.editFile(id, file.kind(), file.id())))
                        : state.mayBeUsed(file) ? List.of() : List.of(RowButton.of("files.delete_edit", () -> screen.removeFile(file)));
                y += row(g, ui, x, y, w, Icon.item(StructureFilePane.icon(file.kind())), StructureFilePane.label(files, names, StructureFilePane.key(file)),
                        fileMark(file), ToolsUi.changed(), status.getString(), buttons, null, 0, false);
            }
            return y - top + (unsure ? stillReading(g, ui, x, y, w) : 0);
        };
        Component mark = files.stream().map(ToolsOverview::fileMark).filter(Objects::nonNull).findFirst().orElse(null);
        return new Edit("files:" + id, StructureNames.mod(id.getNamespace()), false, EnumSet.of(Kind.STRUCTURES),
                used ? Icon.structure(id) : Icon.item(StructureFilePane.icon(files.get(0).kind())),
                used ? StructureNames.structure(id) : names.of(files.get(0).kind(), id), mark, ToolsUi.changed(), count, id.toString(),
                Component.literal(count), ToolsUi.STATUS_GOOD, List.of(), details, words);
    }

    /** The mark after a file's name while it waits, or null. */
    private static Component fileMark(StructureFileList.Row file) {
        return !file.standing().use().waits() ? null : Component.translatable("screen.justenoughstructures.tools."
                + (file.standing().use().needsReload() ? "after_reload" : "after_reopen"));
    }

    /** An edited table: where it's used, its status, and what can be done with it. */
    private Edit tableEdit(ResourceLocation table, LootOverrides.Status status, boolean look) {
        List<RowButton> buttons = new ArrayList<>();
        if (!look || status == LootOverrides.Status.BROKEN) {
            buttons.add(RowButton.of("tools.edit", () -> screen.openEditor(table, false)));
        }
        for (OverrideChoices choice : OverrideChoices.of(status)) {
            // Out of Needs a look, Remove after them does what Use the mod's does.
            if (look || choice != OverrideChoices.USE_MODS) {
                buttons.add(new RowButton(choice.label(), screen.choose(choice, table), choice.hint()));
            }
        }
        if (!look) {
            buttons.add(new RowButton(Component.translatable("screen.justenoughstructures.editor.remove"), () -> screen.removeEdit(table),
                    Component.translatable("screen.justenoughstructures.editor.remove_hint")));
        }
        boolean waiting = screen.waiting(PackToolsState.tableKey(table));
        String name = StructureNames.lootTable(table.toString());
        Details details = (g, ui, x, y, w) -> {
            Gui.fineClipped(g, font, usedBy(table), x + 2, y, w - 4, Gui.labelSoft(), false);
            return Gui.fineLine(font) + 4;
        };
        return new Edit("table:" + table, StructureNames.mod(table.getNamespace()), look, EnumSet.of(Kind.LOOT), Icon.item(CHEST), name,
                waitingMark(waiting, editedMark(status)), waiting ? ToolsUi.changed() : markColour(status), usedBy(table), table.toString(),
                withWaiting(statusText(status), waiting), statusKind(status), buttons, details, List.of());
    }

    /** A changed container: what it held and holds now, and a way to open or undo it. */
    private Edit chestEdit(PackToolsState state, ContainerPatches.Patch patch) {
        Block block = Regs.value(BuiltInRegistries.BLOCK, patch.block());
        String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(patch.template()), block.getName()).getString();
        boolean waiting = screen.waiting(PackToolsState.chestKey(patch.template(), patch.pos()));
        String changed = Component.translatable("screen.justenoughstructures.tools.changed", tableName(patch.original()),
                StructureNames.lootTable(patch.table().toString())).getString();
        ItemStack icon = InfoPanel.blockIcon(block);
        List<ReviewScreen.Side> sides = List.of(
                ReviewScreen.Side.of(icon, ReviewScreen.blockTip(block.getName(), patch.block().toString(), null, patch.original(), null)),
                ReviewScreen.Side.of(icon, ReviewScreen.blockTip(block.getName(), patch.block().toString(), null, patch.table().toString(), null)));
        List<RowButton> buttons = List.of(
                RowButton.of("tools.open", () -> screen.go(PackToolsScreen.Section.CHESTS, ToolsChests.ChestRef.of(patch))),
                new RowButton(Component.translatable("screen.justenoughstructures.container.undo"), () -> screen.undoChest(patch.template(), patch.pos()),
                        Component.translatable("screen.justenoughstructures.container.undo_hint")));
        String place = Component.translatable("screen.justenoughstructures.tools.misfit.container", patch.pos().toShortString()).getString();
        return new Edit("chest:" + patch.template() + "@" + patch.pos().toShortString(), modOfPiece(state, patch.template()), false, EnumSet.of(Kind.CHESTS),
                Icon.item(icon), name, waitingMark(waiting, null), ToolsUi.changed(), changed, patch.template().toString(),
                withWaiting(Component.literal(changed), waiting), ToolsUi.STATUS_GOOD, buttons,
                (g, ui, x, y, w) -> change(g, ui, x, y, w, sides, place, null, 0, changed, Gui.labelSoft(), List.of()),
                List.of(String.valueOf(patch.original()), patch.table().toString()));
    }

    /** A changed spawner: what it made and makes now, and a way to open or undo it. */
    private Edit spawnerEdit(PackToolsState state, SpawnerPatches.Patch patch) {
        Block block = Regs.value(BuiltInRegistries.BLOCK, patch.target());
        String name = Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(patch.template()), block.getName()).getString();
        boolean waiting = screen.waiting(PackToolsState.spawnerKey(patch.template(), patch.pos()));
        String changed = ToolsSpawners.changed(patch);
        List<ReviewScreen.Side> sides = List.of(ChoicesScreen.spawner(patch.block().toString(), patch.original()),
                ChoicesScreen.spawner(patch.target().toString(), patch.mob()));
        List<RowButton> buttons = List.of(
                RowButton.of("tools.open", () -> screen.go(PackToolsScreen.Section.SPAWNERS, ToolsSpawners.SpawnerRef.of(patch))),
                new RowButton(Component.translatable("screen.justenoughstructures.container.undo"), () -> screen.undoSpawner(patch.template(), patch.pos()),
                        Component.translatable("screen.justenoughstructures.container.undo_hint")));
        String place = Component.translatable("screen.justenoughstructures.tools.misfit.spawner", patch.pos().toShortString()).getString();
        return new Edit("spawner:" + patch.template() + "@" + patch.pos().toShortString(), modOfPiece(state, patch.template()), false,
                EnumSet.of(Kind.SPAWNERS), Icon.item(InfoPanel.blockIcon(block)), name, waitingMark(waiting, null), ToolsUi.changed(), changed,
                patch.template().toString(), withWaiting(Component.literal(changed), waiting), ToolsUi.STATUS_GOOD, buttons,
                (g, ui, x, y, w) -> change(g, ui, x, y, w, sides, place, null, 0, changed, Gui.labelSoft(), List.of()),
                List.of(String.valueOf(patch.original()), String.valueOf(patch.mob())));
    }

    /** A piece's changed blocks: how many, and beside the list each one, what it was and is now. */
    private Edit blocksEdit(PackToolsState state, ResourceLocation template, List<BlockPatches.Patch> patches) {
        boolean waiting = patches.stream().anyMatch(patch -> screen.waiting(PackToolsState.blockKey(template, patch.palette(), patch.pos())));
        BlockState shown = patches.stream().map(BlockPatches.Patch::block).filter(state1 -> state1 != null && !state1.isAir()).findFirst().orElse(null);
        String count = Component.translatable("screen.justenoughstructures.tools.blocks_changed", patches.size()).getString();
        // Found by what each block was and is now, as their slots' tooltips name them.
        List<String> words = new ArrayList<>();
        patches.forEach(patch -> {
            ChangesScreen.block(patch.original(), patch.originalNbt()).tip().forEach(line -> words.add(line.getString()));
            ChangesScreen.block(patch.block(), patch.nbt()).tip().forEach(line -> words.add(line.getString()));
        });
        Details details = (g, ui, x, y, w) -> {
            int top = y;
            for (BlockPatches.Patch patch : patches) {
                ReviewScreen.Side now = ChangesScreen.block(patch.block(), patch.nbt());
                y += change(g, ui, x, y, w, List.of(ChangesScreen.block(patch.original(), patch.originalNbt()), now),
                        Component.translatable("screen.justenoughstructures.tools.misfit.block", patch.pos().toShortString()).getString(), null, 0,
                        now.tip().isEmpty() ? "" : now.tip().get(0).getString(), Gui.labelSoft(), List.of());
            }
            return y - top;
        };
        return new Edit("blocks:" + template, modOfPiece(state, template), false, EnumSet.of(Kind.PIECES),
                Icon.item(shown == null ? new ItemStack(Items.BARRIER) : InfoPanel.blockIcon(shown.getBlock())), templateName(template),
                waitingMark(waiting, null), ToolsUi.changed(), count, template.toString(), withWaiting(Component.literal(count), waiting), ToolsUi.STATUS_GOOD,
                List.of(), details, words);
    }

    /** A piece's added and taken out mobs: how many, and beside the list each one. */
    private Edit mobsEdit(PackToolsState state, ResourceLocation template, List<MobPatches.Patch> patches) {
        boolean waiting = patches.stream().anyMatch(patch -> screen.waiting(PackToolsState.mobKey(template, patch.type(), patch.at().x, patch.at().y, patch.at().z)));
        String count = Component.translatable("screen.justenoughstructures.tools.mobs_changed", patches.size()).getString();
        List<String> words = new ArrayList<>();
        patches.forEach(patch -> words.add(patch.type().toString()));
        Details details = (g, ui, x, y, w) -> {
            int top = y;
            for (MobPatches.Patch patch : patches) {
                y += change(g, ui, x, y, w, List.of(ChoicesScreen.mob(patch.type().toString())),
                        Component.translatable("screen.justenoughstructures.tools.misfit.mob", patch.pos().toShortString()).getString(), null, 0,
                        patch.type().toString(), Gui.labelSoft(), List.of());
            }
            return y - top;
        };
        return new Edit("mobs:" + template, modOfPiece(state, template), false, EnumSet.of(Kind.PIECES),
                Icon.item(ChoicesScreen.mob(patches.get(0).type().toString()).icon()), templateName(template), waitingMark(waiting, null),
                ToolsUi.changed(), count, template.toString(), withWaiting(Component.literal(count), waiting), ToolsUi.STATUS_GOOD, List.of(), details, words);
    }

    private static String misfitName(Misfits.Misfit misfit) {
        return Component.translatable("screen.justenoughstructures.tools.chest_name", templateName(misfit.template()),
                Component.translatable(kindKey(misfit.kind()), misfit.pos().toShortString())).getString();
    }

    /**
     * A change that no longer fits its piece: where it is and why, with what it was made against and
     * what the piece has there now in two slots, their ids in the slots' tooltips.
     */
    private int misfitRow(GuiGraphics g, ToolsUi ui, int x, int y, int w, Misfits.Misfit misfit) {
        List<ReviewScreen.Side> sides = List.of(ChoicesScreen.described(misfit.kind(), misfit.made()), ChoicesScreen.described(misfit.kind(), misfit.now()));
        return change(g, ui, x, y, w, sides, misfitName(misfit), misfit.used() ? Component.translatable("screen.justenoughstructures.tools.misfit.used") : null,
                ToolsUi.changed(), Component.translatable(reasonKey(misfit.reason())).getString(), ToolsUi.changed(), List.of());
    }

    /**
     * A row as the review screens draw one: one slot, or a change's two with an arrow
     * between, then its name with a mark after it in words, a line under it in {@code detailColour}, and buttons
     * on the right, or under the name when beside it they'd leave it too little room. Returns its height.
     */
    private int change(GuiGraphics g, ToolsUi ui, int x, int y, int w, List<ReviewScreen.Side> sides, String name, Component mark, int markColour,
                       String detail, int detailColour, List<RowButton> buttons) {
        int sx = x + 2;
        for (int i = 0; i < sides.size(); i++) {
            if (i > 0) {
                g.drawString(font, "→", sx + 2, y + 7, ToolsUi.TEXT, false);
                sx += font.width("→") + 4;
            }
            slots.add(new Slot(sx + 9, y + 2 + 9, sides.get(i).tip()));
            sx = sides.get(i).drawSlot(g, ui, sx, y + 2);
        }
        int textX = sx + 3;
        int markW = mark == null ? 0 : badgeWidth(font, mark) + 4;
        int lines = buttonLines(ui, x, w, textX, font.width(name) + markW, buttons);
        int right = drawButtons(g, ui, x, y, w, textX, lines > 0, buttons);
        int room = Math.max(0, right - 2 - textX);
        String shown = Gui.clip(font, name, Math.max(0, room - markW));
        Gui.drawClipped(g, font, name, textX, y + 3, Math.max(0, room - markW), ToolsUi.TEXT, false);
        if (mark != null) {
            int markX = textX + font.width(shown) + 4;
            Gui.fineClipped(g, font, mark.getString(), markX, y + 4, Gui.fineWidth(font, mark.getString()), markColour, false);
            ui.tooltip(markX, y + 3, badgeWidth(font, mark), Icons.SMALL, mark);
        }
        Gui.fineClipped(g, font, detail, textX, y + 13, room, detailColour, false);
        return lines > 0 ? ROW + lines * (ToolsUi.BUTTON + 2) + 1 : ROW;
    }

    private static String kindKey(Misfits.Kind kind) {
        return switch (kind) {
            case BLOCK -> "screen.justenoughstructures.tools.misfit.block";
            case CONTAINER -> "screen.justenoughstructures.tools.misfit.container";
            case SPAWNER -> "screen.justenoughstructures.tools.misfit.spawner";
            case MOB -> "screen.justenoughstructures.tools.misfit.mob";
        };
    }

    private static String reasonKey(Misfits.Reason reason) {
        return switch (reason) {
            case NO_PIECE -> "screen.justenoughstructures.tools.misfit.no_piece";
            case NO_PALETTE -> "screen.justenoughstructures.tools.misfit.no_palette";
            case OUTSIDE -> "screen.justenoughstructures.tools.misfit.outside";
            case OTHER_BLOCK -> "screen.justenoughstructures.tools.misfit.other_block";
            case OTHER_DATA -> "screen.justenoughstructures.tools.misfit.other_data";
            case NO_MOB -> "screen.justenoughstructures.tools.misfit.no_mob";
            case NO_CONTAINER -> "screen.justenoughstructures.tools.misfit.no_container";
            case NO_SPAWNER -> "screen.justenoughstructures.tools.misfit.no_spawner";
            case CANT_BECOME -> "screen.justenoughstructures.tools.misfit.cant_become";
            case CHANGED -> "screen.justenoughstructures.tools.misfit.changed";
        };
    }

    static String tableName(String table) {
        return table == null || table.isEmpty() ? Component.translatable("screen.justenoughstructures.tools.no_table").getString()
                : StructureNames.lootTable(table);
    }
}
