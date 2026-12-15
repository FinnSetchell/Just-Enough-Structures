package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplatePaletteAccessor;
import com.finndog.justenoughstructures.server.BlockData;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.WeakHashMap;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/**
 * Blocks changed in one palette of a structure template, saved in blocks.json beside the container
 * changes. Each patch names the template, the palette, the spot, the block the template had there and
 * the block to put there instead, where "void" means no block. It's applied as the template loads,
 * before container and spawner changes, so world generation, /place, structure blocks and previews
 * all get the changed piece, without the template's file being edited.
 *
 * <p>A patch whose spot no longer holds the block it was made against, or holds it with other block
 * entity data, because the structure's mod changed its template, is skipped and logged once, never
 * forced. Block entity data is saved with the game's data version and brought up to date by the game's own fixers when a newer game reads it.
 * Nothing here can stop a template loading.
 */
public final class BlockPatches {
    private static final String VOID = "void";
    static final PatchStore<Patch> STORE = new PatchStore<>(TemplatePatches.BLOCKS, Misfits.Kind.BLOCK, BlockPatches::parse, BlockPatches::toJson,
            spot -> PackToolsState.blockKey(spot.template(), spot.palette(), spot.pos()));

    /**
     * Puts {@code block} at {@code pos} in palette {@code palette} of {@code template}, with {@code nbt}
     * as its block entity's data. {@code original} is the block the template had there. A null block
     * means none: as {@code original} the spot was empty, as {@code block} the spot is taken out.
     * {@code originalNbt} is the data the template had for {@code original}: empty if it gave it none,
     * null if the block holds no data or the patch was saved before JES kept this.
     */
    public record Patch(ResourceLocation template, int palette, BlockPos pos, BlockState original, CompoundTag originalNbt, BlockState block,
                        CompoundTag nbt) implements PatchStore.Spot {
        @Override
        public String against() {
            return describe(original, originalNbt);
        }
    }

    /** A change to one spot of a piece: the block to put there, or null for none, and its block entity's data. */
    public record Edit(BlockPos pos, BlockState block, CompoundTag nbt) {
    }

    private BlockPatches() {
    }

    /** Reads the patches again. See {@link PatchStore#load}. */
    public static void load() {
        STORE.load();
    }

    /** Reads the patches again as the server starts or after a /reload, and forgets the ones undone before it. */
    public static void reloaded() {
        STORE.reloaded();
    }

    /** Each patched template and its patches in use, as a string that changes whenever they do. */
    public static Map<ResourceLocation, String> byTemplate() {
        Map<ResourceLocation, String> out = new TreeMap<>();
        STORE.patches().forEach((template, list) -> {
            List<String> lines = new ArrayList<>();
            list.forEach(patch -> lines.add(patch.palette() + " " + patch.pos().toShortString() + " " + patch.block() + " " + patch.nbt()));
            lines.sort(null);
            out.put(template, String.join("\n", lines));
        });
        return out;
    }

    /** Every patch saved, in the order they were saved, whether or not changes are in use. */
    public static List<Patch> all() {
        return STORE.all();
    }

    /**
     * What one palette of a template holds from the next /reload where the template loaded now may
     * not: each patch in use, and, where a patch was undone since the last /reload and none is in use,
     * the template's own block, as a patch putting it back. An edit plot places these over the loaded
     * templates, so a save shows there before the /reload.
     */
    public static List<Patch> pending(ResourceLocation template, int palette) {
        List<Patch> out = new ArrayList<>();
        Set<BlockPos> inUse = new HashSet<>();
        for (Patch patch : STORE.patches().getOrDefault(template, List.of())) {
            if (patch.palette() == palette) {
                out.add(patch);
                inUse.add(patch.pos());
            }
        }
        for (Patch undone : STORE.undone(template, palette)) {
            if (!inUse.contains(undone.pos())) {
                out.add(new Patch(template, palette, undone.pos(), undone.original(), undone.originalNbt(), undone.original(), undone.originalNbt()));
            }
        }
        return out;
    }

    public static Patch find(ResourceLocation template, int palette, BlockPos pos) {
        return STORE.find(template, palette, pos);
    }

    /**
     * Saves changes to one palette of a template, each replacing any saved for the same spot; of two
     * for one spot, the last is kept. Each remembers the template's own block at its spot: the block
     * in the template as loaded now, or, when that block is a patch's, the one that patch was made
     * against. They apply from the next /reload. Refused while changes are turned off in the server's
     * settings, as container and spawner changes are.
     */
    public static Outcome save(StructureTemplateManager templates, ResourceLocation id, int palette, List<Edit> edits) {
        if (!ServerConfig.get().containerChanges()) {
            return refused("screen.justenoughstructures.block.turned_off");
        }
        Optional<StructureTemplate> loaded = templates.get(id);
        List<StructureTemplate.Palette> palettes = loaded.map(template -> ((StructureTemplateAccessor) template).justenoughstructures$palettes()).orElse(List.of());
        if (palette < 0 || palette >= palettes.size()) {
            return refused("screen.justenoughstructures.block.no_piece");
        }
        Vec3i size = loaded.get().getSize();
        Map<BlockPos, StructureTemplate.StructureBlockInfo> now = new HashMap<>();
        for (StructureTemplate.StructureBlockInfo info : palettes.get(palette).blocks()) {
            now.put(info.pos(), info);
        }
        Map<BlockPos, Patch> saved = new HashMap<>();
        for (Patch patch : all()) {
            if (patch.template().equals(id) && patch.palette() == palette) {
                saved.put(patch.pos(), patch);
            }
        }
        Map<BlockPos, Edit> last = new LinkedHashMap<>();
        for (Edit edit : edits) {
            if (!inside(size, edit.pos())) {
                return refused("screen.justenoughstructures.block.outside");
            }
            last.put(edit.pos().immutable(), edit);
        }
        List<Patch> patches = new ArrayList<>();
        last.forEach((pos, edit) -> {
            StructureTemplate.StructureBlockInfo info = now.get(pos);
            BlockState here = info == null ? null : info.state();
            // The loaded template has the patch in use at the last /reload, if it still fitted: the one saved
            // here, or one undone or replaced since. A patch saved since, or one that no longer fits, isn't in
            // it, so then the block there is the template's own.
            Patch applied = null;
            Patch earlier = saved.get(pos);
            if (earlier != null && holds(info, earlier)) {
                applied = earlier;
            } else {
                List<Patch> undone = STORE.undone(id, palette, pos);
                for (int i = undone.size() - 1; i >= 0 && applied == null; i--) {
                    if (holds(info, undone.get(i))) {
                        applied = undone.get(i);
                    }
                }
            }
            BlockState original = applied != null ? applied.original() : here;
            CompoundTag originalNbt = applied != null ? applied.originalNbt() : ownNbt(info);
            patches.add(new Patch(id, palette, pos, original, originalNbt, edit.block(), edit.nbt() == null ? null : edit.nbt().copy()));
        });
        return STORE.save(patches);
    }

    /** Whether the template's block {@code info}, null for none, is the one {@code patch} puts there, with its data. */
    private static boolean holds(StructureTemplate.StructureBlockInfo info, Patch patch) {
        return info == null ? patch.block() == null : Objects.equals(info.state(), patch.block()) && BlockData.same(info.nbt(), patch.nbt());
    }

    private static CompoundTag ownNbt(StructureTemplate.StructureBlockInfo info) {
        if (info == null || !info.state().hasBlockEntity()) {
            return null;
        }
        return info.nbt() == null ? new CompoundTag() : info.nbt().copy();
    }

    /**
     * Saves {@code patch}, which no longer fits, again over the block its piece has there now, so it fits.
     * That's the piece's own block as it last loaded, before any chest or spawner change to it. The patch
     * as it was moves to the removed list in the same write.
     */
    static Outcome keepOver(StructureTemplateManager templates, Patch patch) {
        if (!ServerConfig.get().containerChanges()) {
            return refused("screen.justenoughstructures.block.turned_off");
        }
        Optional<StructureTemplate> loaded = templates.get(patch.template());
        Map<TemplateSpot, Own> own = loaded.map(OWN::get).orElse(null);
        Own here = own == null ? null : own.get(patch.spot());
        if (here == null) {
            return refused("screen.justenoughstructures.block.none");
        }
        return STORE.replace(new Patch(patch.template(), patch.palette(), patch.pos(), here.state(), here.nbt() == null ? null : here.nbt().copy(),
                patch.block(), patch.nbt() == null ? null : patch.nbt().copy()));
    }

    /** A piece's own block at a spot, null for none, with its data if it's a block entity. */
    private record Own(BlockState state, CompoundTag nbt) {
    }

    /** Each loaded piece's own block where a block change didn't fit it, as it loaded. */
    private static final Map<StructureTemplate, Map<TemplateSpot, Own>> OWN = Collections.synchronizedMap(new WeakHashMap<>());

    /** Stops changing these spots of one palette of a template. The patches move to the file's removed list. */
    public static Outcome remove(ResourceLocation template, int palette, Collection<BlockPos> spots) {
        if (palette < 0) {
            return refused("screen.justenoughstructures.block.no_piece");
        }
        return STORE.remove(template, palette, spots);
    }

    private static Outcome refused(String key) {
        return new Outcome(false, Component.translatable(key));
    }

    /** Changes the blocks of a template that's just been loaded. */
    public static void apply(ResourceLocation id, StructureTemplate template) {
        List<Patch> patches = STORE.forTemplate(id);
        if (patches == null) {
            return;
        }
        Map<Integer, List<Patch>> byPalette = new TreeMap<>();
        patches.forEach(patch -> byPalette.computeIfAbsent(patch.palette(), index -> new ArrayList<>()).add(patch));
        List<StructureTemplate.Palette> palettes = ((StructureTemplateAccessor) template).justenoughstructures$palettes();
        byPalette.forEach((index, list) -> {
            try {
                applyTo(id, template, palettes, index, list);
            } catch (RuntimeException e) {
                JesLog.warnOnce("block-patch-error:" + id + "#" + index, "Couldn't change the blocks of palette {} in {}", index, id, e);
            }
        });
    }

    /** The key a skipped patch is logged under, once. Test hook for the game tests. */
    public static String skippedKey(ResourceLocation template, int palette, BlockPos pos) {
        return "block-patch:" + template + "#" + palette + "@" + pos.toShortString();
    }

    /** The key an entry that doesn't name a template, palette and spot is logged under, once. Test hook for the game tests. */
    public static String skippedKey(JsonElement entry) {
        return "block-patch-entry:" + entry;
    }

    private static void applyTo(ResourceLocation id, StructureTemplate template, List<StructureTemplate.Palette> palettes, int index, List<Patch> patches) {
        if (index < 0 || index >= palettes.size()) {
            patches.forEach(patch -> skipped(template, patch, Misfits.Reason.NO_PALETTE, "", "it has no palette " + index));
            return;
        }
        Vec3i size = template.getSize();
        Map<BlockPos, StructureTemplate.StructureBlockInfo> blocks = new LinkedHashMap<>();
        for (StructureTemplate.StructureBlockInfo info : palettes.get(index).blocks()) {
            blocks.put(info.pos(), info);
        }
        boolean changed = false;
        for (Patch patch : patches) {
            StructureTemplate.StructureBlockInfo info = blocks.get(patch.pos());
            BlockState here = info == null ? null : info.state();
            if (!inside(size, patch.pos())) {
                skipped(template, patch, Misfits.Reason.OUTSIDE, "", "the spot is outside the piece");
            } else if (Objects.equals(here, patch.block()) && Objects.equals(info == null ? null : info.nbt(), patch.nbt())) {
                // Already as the patch would make it, so there's nothing to do.
            } else if (!Objects.equals(here, patch.original())) {
                own(template, patch, here, info);
                skipped(template, patch, Misfits.Reason.OTHER_BLOCK, describe(here, ownNbt(info)), "the piece has " + name(here) + " there, not " + name(patch.original()));
            } else if (!fits(ownNbt(info), patch.originalNbt())) {
                own(template, patch, here, info);
                skipped(template, patch, Misfits.Reason.OTHER_DATA, describe(here, ownNbt(info)), "the piece's " + name(here) + " there holds " + ownNbt(info) + ", not " + patch.originalNbt());
            } else {
                if (patch.block() == null) {
                    blocks.remove(patch.pos());
                } else {
                    blocks.put(patch.pos(), new StructureTemplate.StructureBlockInfo(patch.pos(), patch.block(), patch.nbt() == null ? null : patch.nbt().copy()));
                }
                changed = true;
            }
        }
        if (changed) {
            palettes.set(index, rebuilt(blocks.values()));
            JesLog.debug("Changed blocks in palette {} of {}", index, id);
        }
    }

    /**
     * Whether the template's data {@code own} is what a patch was made against. A patch saved before JES
     * kept that data has none, and fits. The block entity's id is left out: the block already says what it
     * is, and a template can leave it out.
     */
    private static boolean fits(CompoundTag own, CompoundTag original) {
        if (original == null) {
            return true;
        }
        if (own == null) {
            return false;
        }
        CompoundTag one = own.copy();
        CompoundTag other = original.copy();
        one.remove("id");
        other.remove("id");
        return BlockData.same(one, other);
    }

    /**
     * A palette of these blocks, sorted as the game sorts a template's blocks as it loads them: full
     * blocks, then other blocks, then block entities. A new palette rather than the old one changed,
     * so the caches it fills as it's used start empty.
     */
    private static StructureTemplate.Palette rebuilt(Collection<StructureTemplate.StructureBlockInfo> blocks) {
        List<StructureTemplate.StructureBlockInfo> full = new ArrayList<>();
        List<StructureTemplate.StructureBlockInfo> entities = new ArrayList<>();
        List<StructureTemplate.StructureBlockInfo> other = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info : blocks) {
            StructureTemplateAccessor.justenoughstructures$addToLists(info, full, entities, other);
        }
        return StructureTemplatePaletteAccessor.justenoughstructures$create(StructureTemplateAccessor.justenoughstructures$buildInfoList(full, entities, other));
    }

    private static boolean inside(Vec3i size, BlockPos pos) {
        return pos.getX() >= 0 && pos.getY() >= 0 && pos.getZ() >= 0 && pos.getX() < size.getX() && pos.getY() < size.getY() && pos.getZ() < size.getZ();
    }

    /** Keeps the piece's own block where {@code patch} doesn't fit, copied, as chest and spawner changes later change it in place. */
    private static void own(StructureTemplate template, Patch patch, BlockState here, StructureTemplate.StructureBlockInfo info) {
        Own own = new Own(here, ownNbt(info));
        OWN.compute(template, (key, before) -> {
            Map<TemplateSpot, Own> out = before == null ? new HashMap<>() : new HashMap<>(before);
            out.put(patch.spot(), own);
            return out;
        });
    }

    /** Notes a patch that doesn't fit {@code template}, which has {@code now} at its spot. */
    private static void skipped(StructureTemplate template, Patch patch, Misfits.Reason reason, String now, String why) {
        STORE.misfit(template, patch, now, reason);
        // Logged once per patch, since templates load again on every /reload.
        JesLog.warnOnce(skippedKey(patch.template(), patch.palette(), patch.pos()), "Not changing the block at {} in palette {} of {}: {}",
                patch.pos(), patch.palette(), patch.template(), why);
    }

    private static String name(BlockState state) {
        return state == null ? "no block" : state.toString();
    }

    /** A block and its data, as {@link Misfits.Misfit} gives them: "" for no block. */
    private static String describe(BlockState state, CompoundTag nbt) {
        return state == null ? "" : nbt == null ? BlockStateParser.serialize(state) : BlockStateParser.serialize(state) + " " + nbt;
    }

    private static JsonObject toJson(Patch patch) {
        JsonObject entry = PatchFile.key(patch.spot());
        entry.add("original", state(patch.original()));
        if (patch.originalNbt() != null) {
            PatchNbt.write(entry, "original_nbt", patch.originalNbt());
        }
        entry.add("block", state(patch.block()));
        if (patch.nbt() != null) {
            PatchNbt.write(entry, patch.nbt());
        }
        return entry;
    }

    /**
     * A block as {"Name": id, "Properties": {name: value}}, or "void" for none. Written here rather than
     * with the game's codec, which names the fields differently from 26.3 on, so the file reads the same
     * on every version.
     */
    private static JsonElement state(BlockState state) {
        if (state == null) {
            return new JsonPrimitive(VOID);
        }
        JsonObject json = new JsonObject();
        json.addProperty("Name", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        if (!state.getProperties().isEmpty()) {
            JsonObject properties = new JsonObject();
            for (Property<?> property : state.getProperties()) {
                properties.addProperty(property.getName(), valueName(state, property));
            }
            json.add("Properties", properties);
        }
        return json;
    }

    private static <T extends Comparable<T>> String valueName(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private static Patch parse(JsonElement element) {
        ResourceLocation template;
        BlockPos pos;
        int palette;
        try {
            JsonObject entry = element.getAsJsonObject();
            String name = entry.get("template").getAsString();
            template = ResourceLocation.tryParse(name);
            pos = PatchFile.pos(entry);
            palette = PatchFile.palette(entry);
            if (template == null) {
                throw new IllegalArgumentException(name + " isn't a template id");
            }
            if (pos == null) {
                throw new IllegalArgumentException("it names no spot");
            }
            if (palette < 0) {
                throw new IllegalArgumentException(palette == TemplateSpot.EVERY_PALETTE ? "it names no palette" : palette + " isn't a palette");
            }
        } catch (RuntimeException e) {
            // An entry broken by hand.
            JesLog.warnOnce(skippedKey(element), "Skipping an entry in blocks.json, {}: {}", element, e.getMessage());
            return null;
        }
        try {
            JsonObject entry = element.getAsJsonObject();
            BlockState block = state(entry.get("block"));
            CompoundTag nbt = PatchNbt.read(entry, (saved, savedWith) -> upToDate(saved, block, savedWith));
            BlockState original = state(entry.get("original"));
            return new Patch(template, palette, pos, original, originalNbt(entry, original), block, nbt);
        } catch (RuntimeException | CommandSyntaxException e) {
            // A block from a mod that's gone, data that can't be brought up to date, or an entry broken by hand.
            JesLog.warnOnce(skippedKey(template, palette, pos), "Not changing the block at {} in palette {} of {}: {}", pos, palette, template, e.getMessage());
            return null;
        }
    }

    /** The data the template had, or null if the entry doesn't say or it can't be read, which the change itself doesn't need. */
    private static CompoundTag originalNbt(JsonObject entry, BlockState original) {
        try {
            return PatchNbt.read(entry, "original_nbt", (saved, savedWith) -> upToDate(saved, original, savedWith));
        } catch (RuntimeException | CommandSyntaxException e) {
            JesLog.debug("Couldn't read what a template's block held before a change in blocks.json: {}", entry, e);
            return null;
        }
    }

    /**
     * Block entity data saved by an older game, brought up to date. The fixers go by the data's block
     * entity id, taken from the block when the data doesn't name it. Throws if that can't be done.
     */
    private static CompoundTag upToDate(CompoundTag nbt, BlockState block, int from) {
        CompoundTag tag = nbt.copy();
        boolean named = Nbt.hasString(tag, "id");
        if (!named) {
            ResourceLocation type = blockEntityType(block);
            if (type == null) {
                throw new IllegalArgumentException("its block entity data is from an older game and its block has no block entity, so it can't be brought up to date");
            }
            tag.putString("id", type.toString());
        }
        CompoundTag out = PatchNbt.fixed(References.BLOCK_ENTITY, tag, from, "its block entity data from an older game couldn't be brought up to date");
        if (!named) {
            out.remove("id");
        }
        return out;
    }

    private static ResourceLocation blockEntityType(BlockState block) {
        if (block == null) {
            return null;
        }
        for (BlockEntityType<?> type : BuiltInRegistries.BLOCK_ENTITY_TYPE) {
            if (type.isValid(block)) {
                return BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);
            }
        }
        return null;
    }

    /** The block written by {@link #state(BlockState)}, or a block's id alone for its usual state. Throws if it isn't a block in this game. */
    private static BlockState state(JsonElement json) {
        if (json.isJsonPrimitive() && VOID.equals(json.getAsString())) {
            return null;
        }
        JsonObject object = json.isJsonObject() ? json.getAsJsonObject() : null;
        String name = object != null ? object.get("Name").getAsString() : json.getAsString();
        ResourceLocation id = ResourceLocation.tryParse(name);
        if (id == null || Regs.holder(BuiltInRegistries.BLOCK, id).isEmpty()) {
            throw new IllegalArgumentException(name + " isn't a block in this game");
        }
        Block block = Regs.value(BuiltInRegistries.BLOCK, id);
        BlockState state = block.defaultBlockState();
        if (object != null && object.has("Properties")) {
            for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject("Properties").entrySet()) {
                Property<?> property = block.getStateDefinition().getProperty(entry.getKey());
                if (property == null) {
                    throw new IllegalArgumentException(name + " has no property " + entry.getKey());
                }
                state = withValue(state, property, entry.getValue().getAsString());
            }
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState withValue(BlockState state, Property<T> property, String value) {
        T parsed = property.getValue(value).orElseThrow(() -> new IllegalArgumentException(property.getName() + " can't be " + value));
        return state.setValue(property, parsed);
    }
}
