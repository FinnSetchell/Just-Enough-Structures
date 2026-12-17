package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.network.EditCodecs;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.server.PlacedStructure;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The changes made in an edit plot, to look over before saving: each kept or discarded. The preview
 * shows one piece's template at a time, before the changes or after them, so each change shows once,
 * unturned, whether or not the piece was placed in this layout; changes in no piece show as loose
 * blocks. Save puts back the blocks to discard, at every copy in the plot, then saves the rest.
 * Opened by {@code /jes edit changes}, from the button in the edit help.
 */
public final class ChangesScreen extends ReviewScreen<ChangesScreen.Item> {
    /** The piece key of the changes in no piece. */
    private static final String LOOSE = "loose";

    /** One change: a block, or a mob added or taken out. */
    record Item(PlacedStructure.Listed change, PlacedStructure.ListedMob mob) {
    }

    private EditCodecs.Changes changes;
    private final Map<String, CompletableFuture<PackToolsCodecs.Piece>> pieces = new HashMap<>();
    /** Where the loose blocks' preview starts in the plot. Set only as they're shown: a piece arriving late leaves it be. */
    private BlockPos looseOrigin = BlockPos.ZERO;
    private Button save;

    public ChangesScreen(EditCodecs.Changes changes) {
        super(Component.translatable("screen.justenoughstructures.changes.title", StructureNames.structure(changes.structure())));
        this.changes = changes;
    }

    /** The list as the server has it now, after an undo or a change someone made in the shared plot. */
    public void update(EditCodecs.Changes fresh) {
        changes = fresh;
        refresh();
    }

    // ------------------------------------------------------------------ the rows

    @Override
    protected List<Group<Item>> makeGroups() {
        List<Group<Item>> out = new ArrayList<>();
        for (ChangeRows.Group group : ChangeRows.groups(changes.listed(), changes.mobs())) {
            String piece = group.inPiece() ? group.template() + "#" + group.palette() : LOOSE;
            Component pieceName = group.inPiece() ? Component.literal(ToolsSection.templateName(group.template()))
                    : Component.translatable("screen.justenoughstructures.changes.no_piece_group");
            for (ChangeRows.Row row : group.rows()) {
                // Containers and spawners also split by what's in them, so a changed loot table reads as one.
                Map<String, List<Item>> split = new LinkedHashMap<>();
                Map<String, Component> names = new HashMap<>();
                Tab tab = tab(row);
                for (PlacedStructure.Listed change : row.changes()) {
                    String was = inside(tab, change.beforeData());
                    String now = inside(tab, change.afterData());
                    String key = was + ">" + now;
                    split.computeIfAbsent(key, k -> new ArrayList<>()).add(new Item(change, null));
                    names.computeIfAbsent(key, k -> name(tab, row, was, now));
                }
                split.forEach((key, items) -> out.add(Group.of(tab, piece, pieceName, names.get(key), items, row.kind() + ">" + key)));
            }
            for (ChangeRows.MobRow row : group.mobs()) {
                List<Item> items = row.mobs().stream().map(mob -> new Item(null, mob)).toList();
                Component name = Component.translatable(row.added() ? "screen.justenoughstructures.review.mob_added" : "screen.justenoughstructures.review.mob_taken_out",
                        StructureNames.mob(row.type().toString()));
                out.add(Group.of(Tab.MOBS, piece, pieceName, name, items, ""));
            }
        }
        return out;
    }

    private static Tab tab(ChangeRows.Row row) {
        if (spawner(row.before()) || spawner(row.after())) {
            return Tab.SPAWNERS;
        }
        boolean container = row.changes().stream().anyMatch(change -> holds(change.beforeData()) || holds(change.afterData()));
        return container ? Tab.CONTAINERS : Tab.BLOCKS;
    }

    /** A monster spawner, or from 1.21 a trial spawner. */
    private static boolean spawner(net.minecraft.world.level.block.Block block) {
        return block == Blocks.SPAWNER || TrialSpawners.is(block.defaultBlockState());
    }

    private static boolean holds(CompoundTag data) {
        return data != null && (Nbt.hasString(data, "LootTable") || Nbt.hasList(data, "Items"));
    }

    /** A container's loot table or a spawner's mob, or "" for none or another kind. */
    private static String inside(Tab tab, CompoundTag data) {
        if (data == null) {
            return "";
        }
        if (tab == Tab.CONTAINERS) {
            return Nbt.hasString(data, "LootTable") ? Nbt.string(data, "LootTable") : "";
        }
        return tab == Tab.SPAWNERS ? spawnerMob(data) : "";
    }

    /** A spawner's mob, or a trial spawner's main one, as the server describes it. */
    private static String spawnerMob(CompoundTag data) {
        if (data != null && Nbt.hasList(data, TrialSpawners.TAG)) {
            return SpawnerKind.of(data).mobs().entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
        }
        if (data == null || !Nbt.hasCompound(data, "SpawnData")) {
            return "";
        }
        CompoundTag entity = Nbt.compound(Nbt.compound(data, "SpawnData"), "entity");
        return entity != null && Nbt.hasString(entity, "id") ? Nbt.string(entity, "id") : "";
    }

    /** "Stone → Gold", or for a container whose loot table changed "Loot: one → another", or a spawner's mobs. */
    private static Component name(Tab tab, ChangeRows.Row row, String was, String now) {
        if (!was.equals(now) && tab == Tab.CONTAINERS) {
            return Component.translatable("screen.justenoughstructures.review.loot_change", lootName(was), lootName(now));
        }
        if (!was.equals(now) && tab == Tab.SPAWNERS) {
            return Component.translatable("screen.justenoughstructures.review.spawner_change", mobName(was), mobName(now));
        }
        return row.before() == row.after() ? row.after().getName()
                : Component.translatable("screen.justenoughstructures.changes.row", row.before().getName(), row.after().getName());
    }

    private static Component lootName(String table) {
        return table.isEmpty() ? Component.translatable("screen.justenoughstructures.review.none") : Component.literal(StructureNames.lootTable(table));
    }

    private static Component mobName(String mob) {
        return mob.isEmpty() ? Component.translatable("screen.justenoughstructures.review.none") : StructureNames.mob(mob);
    }

    @Override
    protected Object key(Item item) {
        return item.change() != null ? item.change().world() : item.mob();
    }

    @Override
    protected Component sideName(boolean first) {
        return Component.translatable(first ? "screen.justenoughstructures.changes.keep" : "screen.justenoughstructures.changes.discard");
    }

    @Override
    protected Component allName(boolean first) {
        return Component.translatable(first ? "screen.justenoughstructures.changes.keep_all" : "screen.justenoughstructures.changes.discard_all");
    }

    @Override
    protected Boolean defaultSide(Item item) {
        return item.mob() != null || item.change().kind() == PlacedStructure.Kind.IN_PIECE ? Boolean.TRUE : null;
    }

    @Override
    protected Component refusal(Item item, boolean first) {
        if (item.mob() != null) {
            return first ? null : Component.translatable("screen.justenoughstructures.changes.mob_discard");
        }
        return first ? reason(item) : null;
    }

    @Override
    protected Component reason(Item item) {
        return item.change() == null ? null : switch (item.change().kind()) {
            case IN_PIECE -> null;
            case OUTSIDE -> Component.translatable("screen.justenoughstructures.changes.outside");
            case CODE_BUILT -> Component.translatable("screen.justenoughstructures.changes.code_built");
            case LOCKED_JIGSAW -> Component.translatable("screen.justenoughstructures.changes.jigsaw");
        };
    }

    @Override
    protected Component rowReason(Item item) {
        return reason(item) == null ? null : Component.translatable("screen.justenoughstructures.changes.wont_save");
    }

    @Override
    protected Side side(Item item, boolean after) {
        if (item.mob() != null) {
            if (item.mob().added() != after) {
                return Side.of(nothing(), nothingTip());
            }
            String type = item.mob().type().toString();
            return Side.of(ToolsSpawners.mobIcon(type), List.of(StructureNames.mob(type),
                    Component.literal(type).withStyle(net.minecraft.ChatFormatting.DARK_GRAY)));
        }
        BlockState state = after ? item.change().after() : item.change().before();
        CompoundTag data = after ? item.change().afterData() : item.change().beforeData();
        return block(state, data);
    }

    /** A block as its slot shows it: its item, a spawner's mob's egg over its corner, and its own tooltip. */
    static Side block(BlockState state, CompoundTag data) {
        if (state == null || state.isAir()) {
            return Side.of(nothing(), nothingTip());
        }
        String mob = spawnerMob(data);
        String loot = data != null && Nbt.hasString(data, "LootTable") ? Nbt.string(data, "LootTable") : null;
        ItemStack icon = InfoPanel.blockIcon(state.getBlock());
        ItemStack badge = mob.isEmpty() ? ItemStack.EMPTY : ToolsSpawners.mobIcon(mob);
        Component spawns = mob.isEmpty() ? null : Component.translatable("screen.justenoughstructures.review.spawns", StructureNames.mob(mob));
        return new Side(icon, badge.is(Items.SPAWNER) ? ItemStack.EMPTY : badge,
                blockTip(state.getBlock().getName(), BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), state.toString(), loot, spawns));
    }

    @Override
    protected String between() {
        return "→";
    }

    @Override
    protected Component[] lines(Item item) {
        if (item.mob() != null) {
            BlockPos at = BlockPos.containing(item.mob().local());
            Component name = StructureNames.mob(item.mob().type().toString());
            return new Component[]{Component.translatable("screen.justenoughstructures.tools.misfit.mob", at.toShortString()),
                    Component.translatable(item.mob().added() ? "screen.justenoughstructures.review.mob_added" : "screen.justenoughstructures.review.mob_taken_out", name),
                    Component.empty()};
        }
        PlacedStructure.Listed change = item.change();
        BlockPos at = change.spot() != null ? change.spot().local() : change.world();
        return new Component[]{Component.translatable("screen.justenoughstructures.tools.misfit.block", at.toShortString()),
                Component.translatable("screen.justenoughstructures.review.before_line", blockName(change.before())),
                Component.translatable("screen.justenoughstructures.review.now_line", blockName(change.after()))};
    }

    private static Component blockName(BlockState state) {
        return state == null || state.isAir() ? Component.translatable("screen.justenoughstructures.review.nothing") : state.getBlock().getName();
    }

    // ------------------------------------------------------------------ the preview

    @Override
    protected List<Component> viewNames() {
        return List.of(Component.translatable("screen.justenoughstructures.changes.before"), Component.translatable("screen.justenoughstructures.changes.after"));
    }

    @Override
    protected Component viewCaption(int index) {
        return Component.translatable(index == 0 ? "screen.justenoughstructures.changes.showing_before" : "screen.justenoughstructures.changes.showing_after");
    }

    @Override
    protected int defaultView() {
        return 1;
    }

    @Override
    protected int viewOf(Item item) {
        // A mob stands only in the piece as it was, if taken out, or as it is, if added.
        return item.mob() == null ? -1 : item.mob().added() ? 1 : 0;
    }

    @Override
    protected void load(String piece, Consumer<List<SnapshotView>> done) {
        if (minecraft == null || minecraft.level == null) {
            done.accept(List.of());
            return;
        }
        if (piece.equals(LOOSE)) {
            done.accept(buildLoose());
            return;
        }
        Group<Item> first = groups.stream().filter(group -> group.piece().equals(piece)).findFirst().orElse(null);
        if (first == null) {
            done.accept(List.of());
            return;
        }
        PlacedStructure.Listed change = first.items().stream().map(Item::change).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        ResourceLocation template = change != null ? change.spot().template() : first.items().get(0).mob().template();
        int palette = change != null ? change.spot().palette() : first.items().get(0).mob().palette();
        pieces.computeIfAbsent(piece, key -> PackToolsRequests.piece(template, Math.max(0, palette)))
                .thenAccept(loaded -> minecraft.execute(() -> done.accept(buildPiece(loaded, piece))));
    }

    /** The piece's template as it's loaded before the changes, and with them put in at their spots. */
    private List<SnapshotView> buildPiece(PackToolsCodecs.Piece piece, String key) {
        if (piece.blocks().isEmpty() || minecraft.level == null) {
            return List.of();
        }
        List<PlacedStructure.Listed> listed = new ArrayList<>();
        List<PlacedStructure.ListedMob> mobs = new ArrayList<>();
        groups.stream().filter(group -> group.piece().equals(key)).forEach(group -> group.items().forEach(item -> {
            if (item.change() != null) {
                listed.add(item.change());
            } else {
                mobs.add(item.mob());
            }
        }));
        LongSet changedSpots = new LongOpenHashSet();
        listed.forEach(change -> changedSpots.add(change.spot().local().asLong()));
        Long2ObjectMap<BlockState> states = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<CompoundTag> data = new Long2ObjectLinkedOpenHashMap<>();
        for (PackToolsCodecs.PieceBlock block : piece.blocks()) {
            // Air, and the jigsaws and voids a placed piece never shows, are left out, unless one was changed.
            boolean hidden = block.state().is(Blocks.JIGSAW) || block.state().is(Blocks.STRUCTURE_VOID);
            if (block.state().isAir() || hidden && !changedSpots.contains(block.pos().asLong())) {
                continue;
            }
            states.put(block.pos().asLong(), block.state());
            if (block.nbt() != null) {
                data.put(block.pos().asLong(), block.nbt());
            }
        }
        Vec3i size = piece.size();
        // A spot saved since the piece was loaded was something else before the change: what Discard puts back.
        Long2ObjectMap<BlockState> loaded = new Long2ObjectLinkedOpenHashMap<>();
        piece.blocks().forEach(block -> loaded.put(block.pos().asLong(), block.state()));
        for (PlacedStructure.Listed change : listed) {
            BlockPos at = change.spot().local();
            BlockState was = change.wasInPiece() == null ? Blocks.STRUCTURE_VOID.defaultBlockState() : change.wasInPiece();
            BlockState had = loaded.getOrDefault(at.asLong(), Blocks.STRUCTURE_VOID.defaultBlockState());
            if (inside(at, size) && !was.equals(had)) {
                put(states, data, at.asLong(), was, change.beforeData());
            }
        }
        Long2ObjectMap<BlockState> changed = new Long2ObjectLinkedOpenHashMap<>(states);
        Long2ObjectMap<CompoundTag> changedData = new Long2ObjectLinkedOpenHashMap<>(data);
        for (PlacedStructure.Listed change : listed) {
            BlockPos at = change.spot().local();
            if (inside(at, size)) {
                put(changed, changedData, at.asLong(), change.inPiece(), change.afterData());
            }
        }
        // Mobs taken out stand in the piece as it was, those added in the piece as it is now.
        List<CompoundTag> gone = new ArrayList<>();
        List<CompoundTag> added = new ArrayList<>();
        for (PlacedStructure.ListedMob mob : mobs) {
            (mob.added() ? added : gone).add(mobTag(mob));
        }
        return List.of(PreviewBlocks.view(piece.template(), minecraft.level, BlockPos.ZERO, size, states, data, gone),
                PreviewBlocks.view(piece.template(), minecraft.level, BlockPos.ZERO, size, changed, changedData, added));
    }

    /** A mob as the preview loads it: its data, with its type and its place in the piece's template. */
    private static CompoundTag mobTag(PlacedStructure.ListedMob mob) {
        CompoundTag tag = mob.data() == null ? new CompoundTag() : mob.data().copy();
        tag.putString("id", mob.type().toString());
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(mob.local().x()));
        pos.add(DoubleTag.valueOf(mob.local().y()));
        pos.add(DoubleTag.valueOf(mob.local().z()));
        tag.put("Pos", pos);
        return tag;
    }

    /** The changes in no piece, each block by itself, as it was and as it is now. */
    private List<SnapshotView> buildLoose() {
        List<PlacedStructure.Listed> all = new ArrayList<>();
        groups.stream().filter(group -> group.piece().equals(LOOSE)).forEach(group -> group.items().forEach(item -> all.add(item.change())));
        if (all.isEmpty()) {
            return List.of();
        }
        BlockPos first = all.get(0).world();
        int minX = first.getX(), minY = first.getY(), minZ = first.getZ(), maxX = minX, maxY = minY, maxZ = minZ;
        List<PlacedStructure.Listed> shown = new ArrayList<>();
        for (PlacedStructure.Listed change : all) {
            BlockPos pos = change.world();
            int x0 = Math.min(minX, pos.getX()), y0 = Math.min(minY, pos.getY()), z0 = Math.min(minZ, pos.getZ());
            int x1 = Math.max(maxX, pos.getX()), y1 = Math.max(maxY, pos.getY()), z1 = Math.max(maxZ, pos.getZ());
            // One far off would make the preview too big to show; it's still listed.
            if (x1 - x0 < StructureSnapshot.MAX_SIZE && y1 - y0 < StructureSnapshot.MAX_SIZE && z1 - z0 < StructureSnapshot.MAX_SIZE) {
                minX = x0;
                minY = y0;
                minZ = z0;
                maxX = x1;
                maxY = y1;
                maxZ = z1;
                shown.add(change);
            }
        }
        looseOrigin = new BlockPos(minX, minY, minZ);
        Vec3i size = new Vec3i(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        Long2ObjectMap<BlockState> was = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<CompoundTag> wasData = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<BlockState> now = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<CompoundTag> nowData = new Long2ObjectLinkedOpenHashMap<>();
        for (PlacedStructure.Listed change : shown) {
            long key = change.world().subtract(looseOrigin).asLong();
            put(was, wasData, key, change.before(), change.beforeData());
            put(now, nowData, key, change.after(), change.afterData());
        }
        return List.of(PreviewBlocks.view(changes.structure(), minecraft.level, BlockPos.ZERO, size, was, wasData),
                PreviewBlocks.view(changes.structure(), minecraft.level, BlockPos.ZERO, size, now, nowData));
    }

    private static boolean inside(BlockPos pos, Vec3i size) {
        return pos.getX() >= 0 && pos.getY() >= 0 && pos.getZ() >= 0 && pos.getX() < size.getX() && pos.getY() < size.getY() && pos.getZ() < size.getZ();
    }

    private static void put(Long2ObjectMap<BlockState> states, Long2ObjectMap<CompoundTag> data, long key, BlockState state, CompoundTag tag) {
        if (state == null || state.isAir() || state.is(Blocks.STRUCTURE_VOID)) {
            states.remove(key);
        } else {
            states.put(key, state);
        }
        if (tag == null) {
            data.remove(key);
        } else {
            data.put(key, tag);
        }
    }

    @Override
    protected BlockPos at(Item item, SnapshotView view) {
        BlockPos at;
        if (item.mob() != null) {
            at = BlockPos.containing(item.mob().local());
        } else {
            PlacedStructure.Listed change = item.change();
            at = change.spot() != null ? change.spot().local() : change.world().subtract(looseOrigin);
        }
        return inside(at, view.size()) ? at : null;
    }

    @Override
    protected ResourceLocation structure() {
        return changes.structure();
    }

    @Override
    protected Component emptyText() {
        return Component.translatable("screen.justenoughstructures.changes.none");
    }

    @Override
    protected Component noPreview() {
        return Component.translatable("screen.justenoughstructures.changes.no_piece");
    }

    // ------------------------------------------------------------------ saving

    /** How many changes a save keeps: those in a piece, and the mobs, that are kept. */
    private int kept() {
        return (int) items().stream().filter(item -> Boolean.TRUE.equals(choice(item))
                && (item.mob() != null || item.change().kind() == PlacedStructure.Kind.IN_PIECE)).count();
    }

    @Override
    protected int addFooter(int right, int y) {
        Component label = Component.translatable("screen.justenoughstructures.changes.save", kept());
        int w = font.width(label) + 16;
        // On with nothing listed too, as a save is still what ends the editing.
        save = addRenderableWidget(Button.builder(label, b -> save()).bounds(right - w, y, w, 20).build());
        Component startOver = Component.translatable("screen.justenoughstructures.changes.start_over");
        int sw = font.width(startOver) + 12;
        int sx = right - w - 2 - sw;
        addRenderableWidget(Button.builder(startOver, b -> startOver()).bounds(sx, y, sw, 20).build());
        return sx;
    }

    /** The edit's own discard, once confirmed: every change thrown away, mobs too, and the structure placed again. */
    private void startOver() {
        minecraft.setScreen(new ConfirmScreen(yes -> {
            minecraft.setScreen(this);
            if (yes) {
                run("jes edit discard");
            }
        }, Component.translatable("screen.justenoughstructures.changes.start_over_title"),
                Component.translatable("screen.justenoughstructures.changes.start_over_text")));
    }

    @Override
    protected void choicesChanged() {
        if (save != null) {
            Component label = Component.translatable("screen.justenoughstructures.changes.save", kept());
            int right = save.getX() + save.getWidth();
            save.setMessage(label);
            save.setWidth(font.width(label) + 16);
            save.setX(right - save.getWidth());
        }
    }

    /** Puts back the blocks to discard, at every copy in the plot, then saves. When the server won't, it says why and nothing is saved. */
    private void save() {
        List<BlockPos> discarded = items().stream().filter(item -> item.change() != null && Boolean.FALSE.equals(choice(item)))
                .map(item -> item.change().world()).toList();
        if (discarded.isEmpty()) {
            run("jes edit save");
            return;
        }
        notice = null;
        save.active = false;
        PackToolsRequests.undoEdits(discarded).thenAccept(reply -> minecraft.execute(() -> {
            if (reply.message() != null) {
                notice = reply.message();
                save.active = true;
            } else if (minecraft.screen == this) {
                run("jes edit save");
            }
        }));
    }

    /** Runs an edit command as if typed, and closes the list: the chat says what came of it. */
    private void run(String command) {
        ClientPacketListener connection = minecraft.getConnection();
        onClose();
        if (connection != null) {
            connection.sendCommand(command);
        }
    }
}
