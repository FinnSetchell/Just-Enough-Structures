package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.Choices;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.PackToolsState;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Choosing, for each of a structure's changes that no longer fit after an update, whether to keep
 * yours or take the mod's, with the piece shown as it was before the update, with yours, or as the
 * mod has it now. Changes to a piece the mod removed can only be removed. Done sends every choice at
 * once, and the server reloads once it has made them.
 */
public final class ChoicesScreen extends ReviewScreen<Misfits.Misfit> {
    private final PackToolsScreen parent;
    private final PackToolsState state;
    private final NeedsLook.Entry entry;
    private final Map<String, CompletableFuture<PackToolsCodecs.Piece>> pieces = new HashMap<>();
    private Button done;
    private boolean sent;

    public ChoicesScreen(PackToolsScreen parent, PackToolsState state, NeedsLook.Entry entry) {
        super(Component.translatable("screen.justenoughstructures.choices.title", entry.structure() != null
                ? StructureNames.structure(entry.structure()) : ToolsSection.templateName(entry.piece())));
        this.parent = parent;
        this.state = state;
        this.entry = entry;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // ------------------------------------------------------------------ the rows

    /** A mob, chest or spawner change is for every palette, so its preview shows the first. */
    private static String pieceKey(Misfits.Misfit misfit) {
        return misfit.template() + "#" + Math.max(0, misfit.palette());
    }

    @Override
    protected List<Group<Misfits.Misfit>> makeGroups() {
        Map<String, List<Misfits.Misfit>> rows = new LinkedHashMap<>();
        Map<String, Component> names = new HashMap<>();
        Map<String, Tab> tabs = new HashMap<>();
        for (Misfits.Misfit misfit : entry.misfits()) {
            boolean gone = misfit.reason() == Misfits.Reason.NO_PIECE;
            Tab tab = gone ? Tab.REMOVED : switch (misfit.kind()) {
                case BLOCK -> Tab.BLOCKS;
                case CONTAINER -> Tab.CONTAINERS;
                case SPAWNER -> Tab.SPAWNERS;
                case MOB -> Tab.MOBS;
            };
            Component name = gone ? Component.translatable("screen.justenoughstructures.review.piece_removed")
                    : Component.translatable("screen.justenoughstructures.review.or_row", yours(misfit), mods(misfit));
            String key = tab + "|" + pieceKey(misfit) + "|" + name.getString() + "|" + Choices.canKeep(misfit.reason());
            rows.computeIfAbsent(key, k -> new ArrayList<>()).add(misfit);
            names.putIfAbsent(key, name);
            tabs.putIfAbsent(key, tab);
        }
        List<Group<Misfits.Misfit>> out = new ArrayList<>();
        rows.forEach((key, misfits) -> out.add(Group.of(tabs.get(key), pieceKey(misfits.get(0)),
                Component.literal(ToolsSection.templateName(misfits.get(0).template())), names.get(key), misfits, key)));
        // In tab order, the rows of one piece together.
        out.sort(java.util.Comparator.comparing((Group<Misfits.Misfit> group) -> group.tab()).thenComparing(Group::piece));
        return out;
    }

    @Override
    protected Object key(Misfits.Misfit item) {
        return item;
    }

    @Override
    protected Component sideName(boolean first) {
        return Component.translatable(first ? "screen.justenoughstructures.choices.mine" : "screen.justenoughstructures.choices.theirs");
    }

    @Override
    protected Component allName(boolean first) {
        return Component.translatable(first ? "screen.justenoughstructures.choices.all_mine" : "screen.justenoughstructures.choices.all_mods");
    }

    @Override
    protected Boolean defaultSide(Misfits.Misfit item) {
        return null;
    }

    @Override
    protected Component refusal(Misfits.Misfit item, boolean first) {
        return first && !Choices.canKeep(item.reason()) ? Component.translatable(item.reason() == Misfits.Reason.NO_PIECE
                ? "screen.justenoughstructures.choices.gone_piece" : "screen.justenoughstructures.choices.cant_keep") : null;
    }

    @Override
    protected Component reason(Misfits.Misfit item) {
        return refusal(item, true);
    }

    /** A gone piece's row says how many changes go: its tab and name already say the piece is gone. */
    @Override
    protected Component rowReason(Misfits.Misfit item) {
        return item.reason() == Misfits.Reason.NO_PIECE || reason(item) == null ? null : Component.translatable("screen.justenoughstructures.choices.cant_place");
    }

    @Override
    protected String between() {
        return Component.translatable("screen.justenoughstructures.review.or").getString();
    }

    @Override
    protected Component[] lines(Misfits.Misfit misfit) {
        return new Component[]{where(misfit), Component.translatable("screen.justenoughstructures.choices.yours_line", yours(misfit)),
                Component.translatable("screen.justenoughstructures.choices.mods_line", mods(misfit))};
    }

    /** Where a change is: its kind and spot. */
    private static Component where(Misfits.Misfit misfit) {
        return Component.translatable(switch (misfit.kind()) {
            case BLOCK -> "screen.justenoughstructures.tools.misfit.block";
            case CONTAINER -> "screen.justenoughstructures.tools.misfit.container";
            case SPAWNER -> "screen.justenoughstructures.tools.misfit.spawner";
            case MOB -> "screen.justenoughstructures.tools.misfit.mob";
        }, misfit.pos().toShortString());
    }

    // ------------------------------------------------------------------ what each side is

    private BlockPatches.Patch blockPatch(Misfits.Misfit misfit) {
        return state.blocks().stream().filter(patch -> same(misfit, patch.template(), patch.palette(), patch.pos())).findFirst().orElse(null);
    }

    private ContainerPatches.Patch containerPatch(Misfits.Misfit misfit) {
        return state.patches().stream().filter(patch -> same(misfit, patch.template(), Misfits.Kind.CONTAINER, patch.pos())).findFirst().orElse(null);
    }

    private SpawnerPatches.Patch spawnerPatch(Misfits.Misfit misfit) {
        return state.spawners().stream().filter(patch -> same(misfit, patch.template(), Misfits.Kind.SPAWNER, patch.pos())).findFirst().orElse(null);
    }

    private MobPatches.Patch mobPatch(Misfits.Misfit misfit) {
        return state.mobs().stream().filter(patch -> patch.template().equals(misfit.template()) && patch.pos().equals(misfit.pos())).findFirst().orElse(null);
    }

    /** What your change makes the spot. */
    private Component yours(Misfits.Misfit misfit) {
        return switch (misfit.kind()) {
            case BLOCK -> {
                BlockPatches.Patch patch = blockPatch(misfit);
                yield patch == null || patch.block() == null || patch.block().isAir() ? nothingName() : patch.block().getBlock().getName();
            }
            case CONTAINER -> {
                ContainerPatches.Patch patch = containerPatch(misfit);
                yield patch == null ? nothingName() : Component.literal(StructureNames.lootTable(patch.table().toString()));
            }
            case SPAWNER -> {
                SpawnerPatches.Patch patch = spawnerPatch(misfit);
                yield patch == null ? nothingName() : StructureNames.mob(patch.mob());
            }
            case MOB -> {
                MobPatches.Patch patch = mobPatch(misfit);
                yield patch == null ? nothingName() : Component.translatable("screen.justenoughstructures.choices.taken_out", StructureNames.mob(patch.type().toString()));
            }
        };
    }

    private static boolean same(Misfits.Misfit misfit, ResourceLocation template, int palette, BlockPos pos) {
        return misfit.template().equals(template) && misfit.palette() == palette && misfit.pos().equals(pos);
    }

    private static boolean same(Misfits.Misfit misfit, ResourceLocation template, Misfits.Kind kind, BlockPos pos) {
        return misfit.kind() == kind && misfit.template().equals(template) && misfit.pos().equals(pos);
    }

    /** What the mod has at the spot now, as the server described it: "minecraft:oak_stairs[facing=east] {...}", then a chest's loot table or a spawner's mob. */
    private static Component mods(Misfits.Misfit misfit) {
        String now = misfit.now();
        if (now.isEmpty()) {
            return nothingName();
        }
        String rest = rest(now);
        return switch (misfit.kind()) {
            case CONTAINER -> rest.isEmpty() || rest.startsWith("{") ? blockOf(now).getName() : Component.literal(StructureNames.lootTable(rest));
            case SPAWNER -> rest.isEmpty() ? blockOf(now).getName() : StructureNames.mob(rest);
            default -> blockOf(now).getName();
        };
    }

    private static String rest(String described) {
        int space = described.indexOf(' ');
        return space < 0 ? "" : described.substring(space + 1);
    }

    private static String id(String described) {
        return described.split("[\\[ {]", 2)[0];
    }

    private static Block blockOf(String described) {
        ResourceLocation parsed = ResourceLocation.tryParse(id(described));
        return parsed == null ? Blocks.AIR : Regs.value(BuiltInRegistries.BLOCK, parsed);
    }

    private static Component nothingName() {
        return Component.translatable("screen.justenoughstructures.review.nothing");
    }

    @Override
    protected Side side(Misfits.Misfit misfit, boolean after) {
        return after ? modsSide(misfit) : yoursSide(misfit);
    }

    private Side yoursSide(Misfits.Misfit misfit) {
        switch (misfit.kind()) {
            case BLOCK -> {
                BlockPatches.Patch patch = blockPatch(misfit);
                return patch == null ? Side.of(nothing(), nothingTip()) : ChangesScreen.block(patch.block(), patch.nbt());
            }
            case CONTAINER -> {
                ContainerPatches.Patch patch = containerPatch(misfit);
                if (patch == null) {
                    return Side.of(nothing(), nothingTip());
                }
                Block block = Regs.value(BuiltInRegistries.BLOCK, patch.block());
                return Side.of(icon(block, Items.CHEST), blockTip(block.getName(), patch.block().toString(), null, patch.table().toString(), null));
            }
            case SPAWNER -> {
                SpawnerPatches.Patch patch = spawnerPatch(misfit);
                return patch == null ? Side.of(nothing(), nothingTip()) : spawner(patch.target().toString(), patch.mob());
            }
            default -> {
                // Yours took the mob out.
                return Side.of(nothing(), nothingTip());
            }
        }
    }

    private Side modsSide(Misfits.Misfit misfit) {
        if (misfit.kind() == Misfits.Kind.MOB) {
            MobPatches.Patch patch = mobPatch(misfit);
            if (patch != null) {
                return mob(patch.type().toString());
            }
        }
        return described(misfit.kind(), misfit.now());
    }

    /**
     * A spot as the server described it, as {@link Misfits.Misfit#made} and {@link Misfits.Misfit#now} do:
     * "minecraft:oak_stairs[facing=east] {...}", then a chest's loot table or a spawner's mob, or a mob's
     * type and where it stands. "" is nothing.
     */
    static Side described(Misfits.Kind kind, String described) {
        if (described.isEmpty()) {
            return Side.of(nothing(), nothingTip());
        }
        if (kind == Misfits.Kind.MOB) {
            return mob(id(described));
        }
        Block block = blockOf(described);
        String rest = rest(described);
        if (kind == Misfits.Kind.SPAWNER && !rest.isEmpty() && !rest.startsWith("{")) {
            return spawner(id(described), rest);
        }
        String loot = kind == Misfits.Kind.CONTAINER && !rest.isEmpty() && !rest.startsWith("{") ? rest : null;
        return Side.of(icon(block, Items.BARRIER), blockTip(block.getName(), id(described), described, loot, null));
    }

    /** A mob of this type: its egg, its name and its id. */
    static Side mob(String type) {
        if (type.isEmpty()) {
            return Side.of(nothing(), nothingTip());
        }
        return Side.of(ToolsSpawners.mobIcon(type), List.of(StructureNames.mob(type), Component.literal(type).withStyle(ChatFormatting.DARK_GRAY)));
    }

    /** A spawner block making this mob, its egg over the spawner's corner. */
    /** A spawner, or a trial spawner, by its block id, with its egg. */
    static Side spawner(String block, String mob) {
        ItemStack egg = ToolsSpawners.mobIcon(mob);
        ResourceLocation id = ResourceLocation.tryParse(block);
        Block shown = id != null && BuiltInRegistries.BLOCK.containsKey(id) ? Regs.value(BuiltInRegistries.BLOCK, id) : Blocks.SPAWNER;
        return new Side(icon(shown, Items.SPAWNER), egg.is(Items.SPAWNER) ? ItemStack.EMPTY : egg, blockTip(shown.getName(), block, null, null,
                Component.translatable("screen.justenoughstructures.review.spawns", StructureNames.mob(mob))));
    }

    private static ItemStack icon(Block block, net.minecraft.world.item.Item fallback) {
        return block == Blocks.AIR ? new ItemStack(fallback) : InfoPanel.blockIcon(block);
    }

    // ------------------------------------------------------------------ the preview

    @Override
    protected List<Component> viewNames() {
        return List.of(Component.translatable("screen.justenoughstructures.choices.before"), Component.translatable("screen.justenoughstructures.choices.yours"),
                Component.translatable("screen.justenoughstructures.choices.mods"));
    }

    @Override
    protected int defaultView() {
        return 1;
    }

    @Override
    protected void load(String piece, Consumer<List<SnapshotView>> done) {
        Misfits.Misfit first = entry.misfits().stream().filter(misfit -> pieceKey(misfit).equals(piece)).findFirst().orElse(null);
        if (first == null || minecraft == null || minecraft.level == null) {
            done.accept(List.of());
            return;
        }
        pieces.computeIfAbsent(piece, k -> PackToolsRequests.piece(first.template(), Math.max(0, first.palette())))
                .thenAccept(loaded -> minecraft.execute(() -> done.accept(build(loaded))));
    }

    /**
     * The piece as it was before the update, with your changes, and as the mod has it now. The server
     * sends it as loaded, with each change that fits in it and each that doesn't left out; a block
     * change's block from before is what it was made against, so before the update is right at the
     * changed spots.
     */
    private List<SnapshotView> build(PackToolsCodecs.Piece piece) {
        if (piece.blocks().isEmpty() || minecraft.level == null) {
            return List.of();
        }
        Long2ObjectMap<BlockState> states = new Long2ObjectLinkedOpenHashMap<>();
        Long2ObjectMap<CompoundTag> data = new Long2ObjectLinkedOpenHashMap<>();
        for (PackToolsCodecs.PieceBlock block : piece.blocks()) {
            // Air, and the jigsaws a placed piece never shows, are left out.
            if (block.state().isAir() || block.state().is(Blocks.JIGSAW) || block.state().is(Blocks.STRUCTURE_VOID)) {
                continue;
            }
            states.put(block.pos().asLong(), block.state());
            if (block.nbt() != null) {
                data.put(block.pos().asLong(), block.nbt());
            }
        }
        Set<BlockPos> misfitting = new HashSet<>();
        state.misfits().stream().filter(misfit -> misfit.kind() == Misfits.Kind.BLOCK && misfit.template().equals(piece.template())
                && misfit.palette() == piece.palette()).forEach(misfit -> misfitting.add(misfit.pos()));
        List<Long2ObjectMap<BlockState>> shownStates = new ArrayList<>();
        List<Long2ObjectMap<CompoundTag>> shownData = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            shownStates.add(new Long2ObjectLinkedOpenHashMap<>(states));
            shownData.add(new Long2ObjectLinkedOpenHashMap<>(data));
        }
        for (BlockPatches.Patch patch : state.blocks()) {
            if (!patch.template().equals(piece.template()) || patch.palette() != piece.palette() || !inside(patch.pos(), piece.size())) {
                continue;
            }
            long key = patch.pos().asLong();
            // The loaded piece has a change that fits, and the mod's block where one doesn't.
            put(shownStates.get(0), shownData.get(0), key, patch.original(), patch.originalNbt());
            put(shownStates.get(1), shownData.get(1), key, patch.block(), patch.nbt());
            if (!misfitting.contains(patch.pos())) {
                put(shownStates.get(2), shownData.get(2), key, patch.original(), patch.originalNbt());
            }
        }
        List<SnapshotView> views = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            views.add(PreviewBlocks.view(piece.template(), minecraft.level, BlockPos.ZERO, piece.size(), shownStates.get(i), shownData.get(i)));
        }
        return views;
    }

    private static boolean inside(BlockPos pos, Vec3i size) {
        return pos.getX() >= 0 && pos.getY() >= 0 && pos.getZ() >= 0 && pos.getX() < size.getX() && pos.getY() < size.getY() && pos.getZ() < size.getZ();
    }

    private static void put(Long2ObjectMap<BlockState> states, Long2ObjectMap<CompoundTag> data, long key, BlockState state, CompoundTag nbt) {
        if (state == null || state.isAir()) {
            states.remove(key);
        } else {
            states.put(key, state);
        }
        if (nbt == null) {
            data.remove(key);
        } else {
            data.put(key, nbt);
        }
    }

    /** A change's spot; a mob change's is where the mob stands. */
    @Override
    protected BlockPos at(Misfits.Misfit misfit, SnapshotView view) {
        BlockPos at = misfit.pos();
        if (misfit.kind() == Misfits.Kind.MOB) {
            MobPatches.Patch mob = mobPatch(misfit);
            at = mob == null ? null : BlockPos.containing(mob.at());
        }
        return at != null && inside(at, view.size()) ? at : null;
    }

    @Override
    protected ResourceLocation structure() {
        return entry.structure();
    }

    @Override
    protected Component summary() {
        return Component.translatable("screen.justenoughstructures.choices.summary", entry.fit(), entry.misfits().size());
    }

    @Override
    protected Component emptyText() {
        return Component.translatable("screen.justenoughstructures.choices.none_made");
    }

    @Override
    protected Component noPreview() {
        return Component.translatable("screen.justenoughstructures.choices.no_preview");
    }

    // ------------------------------------------------------------------ sending

    @Override
    protected int addFooter(int right, int y) {
        // Done and Cancel first, so on a narrow screen nothing is over them.
        Component doneLabel = Component.translatable("gui.done");
        int doneW = font.width(doneLabel) + 16;
        done = addRenderableWidget(Button.builder(doneLabel, b -> send()).bounds(right - doneW, y, doneW, 20).build());
        Component cancel = Component.translatable("gui.cancel");
        int cancelW = font.width(cancel) + 16;
        addRenderableWidget(Button.builder(cancel, b -> onClose()).bounds(right - doneW - 2 - cancelW, y, cancelW, 20).build());
        choicesChanged();
        return right - doneW - 2 - cancelW;
    }

    @Override
    protected void choicesChanged() {
        if (done != null) {
            done.active = !sent && items().stream().anyMatch(misfit -> choice(misfit) != null);
        }
    }

    /** Sends every choice at once; Pack tools says what came of it. */
    private void send() {
        List<Choices.Pick> picks = new ArrayList<>();
        for (Misfits.Misfit misfit : items()) {
            Boolean mine = choice(misfit);
            if (mine != null) {
                picks.add(new Choices.Pick(misfit.kind(), misfit.template(), misfit.palette(), misfit.pos(), mine ? Choices.Choice.MINE : Choices.Choice.MODS));
            }
        }
        sent = true;
        choicesChanged();
        PackToolsRequests.choose(picks).thenAccept(reply -> minecraft.execute(() -> {
            // Back to Pack tools only from here: the player may have gone on elsewhere meanwhile.
            if (minecraft.screen == this) {
                minecraft.setScreen(parent);
            }
            parent.repliedBeforeReload(reply, "choices.done");
        }));
    }
}
