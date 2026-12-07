package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplatePaletteAccessor;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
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
 * <p>A patch whose spot no longer holds the block it was made against, because the structure's mod
 * changed its template, is skipped and logged once, never forced. Nothing here can stop a template
 * loading.
 */
public final class BlockPatches {
    private static final String VOID = "void";
    private static final PatchStore<Patch> STORE = new PatchStore<>("blocks.json", "block", BlockPatches::parse, BlockPatches::toJson);

    /**
     * Puts {@code block} at {@code pos} in palette {@code palette} of {@code template}, with {@code nbt}
     * as its block entity's data. {@code original} is the block the template had there. A null block
     * means none: as {@code original} the spot was empty, as {@code block} the spot is taken out.
     */
    public record Patch(ResourceLocation template, int palette, BlockPos pos, BlockState original, BlockState block,
                        CompoundTag nbt) implements PatchStore.Spot {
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

    public static Patch find(ResourceLocation template, int palette, BlockPos pos) {
        return STORE.find(template, palette, pos);
    }

    /**
     * Saves changes to one palette of a template, each replacing any saved for the same spot. Each
     * remembers the template's own block at its spot: the one an earlier patch there was made
     * against, or else the one in the template as loaded now, unless that's from a patch undone since
     * the last /reload. They apply from the next /reload.
     */
    public static Component save(StructureTemplateManager templates, ResourceLocation id, int palette, List<Edit> edits) {
        Optional<StructureTemplate> loaded = templates.get(id);
        List<StructureTemplate.Palette> palettes = loaded.map(template -> ((StructureTemplateAccessor) template).justenoughstructures$palettes()).orElse(List.of());
        if (palette < 0 || palette >= palettes.size()) {
            return Component.translatable("screen.justenoughstructures.block.no_piece");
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
        List<Patch> patches = new ArrayList<>();
        for (Edit edit : edits) {
            if (!inside(size, edit.pos())) {
                return Component.translatable("screen.justenoughstructures.block.outside");
            }
            StructureTemplate.StructureBlockInfo info = now.get(edit.pos());
            BlockState here = info == null ? null : info.state();
            Patch earlier = saved.get(edit.pos());
            Patch undone = STORE.undone(id, palette, edit.pos());
            BlockState original = earlier != null ? earlier.original()
                    : undone != null && Objects.equals(here, undone.block()) ? undone.original() : here;
            patches.add(new Patch(id, palette, edit.pos().immutable(), original, edit.block(), edit.nbt() == null ? null : edit.nbt().copy()));
        }
        return STORE.save(patches);
    }

    /** Stops changing these spots of one palette of a template. The patches move to the file's removed list. */
    public static Component remove(ResourceLocation template, int palette, Collection<BlockPos> spots) {
        return STORE.remove(template, palette, spots);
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

    private static void applyTo(ResourceLocation id, StructureTemplate template, List<StructureTemplate.Palette> palettes, int index, List<Patch> patches) {
        if (index < 0 || index >= palettes.size()) {
            patches.forEach(patch -> skipped(patch, "it has no palette " + index));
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
                skipped(patch, "the spot is outside the piece");
            } else if (Objects.equals(here, patch.block()) && Objects.equals(info == null ? null : info.nbt(), patch.nbt())) {
                // Already as the patch would make it, so there's nothing to do.
            } else if (!Objects.equals(here, patch.original())) {
                skipped(patch, "the piece has " + name(here) + " there, not " + name(patch.original()));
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

    private static void skipped(Patch patch, String why) {
        // Logged once per patch, since templates load again on every /reload.
        JesLog.warnOnce(skippedKey(patch.template(), patch.palette(), patch.pos()), "Not changing the block at {} in palette {} of {}: {}",
                patch.pos(), patch.palette(), patch.template(), why);
    }

    private static String name(BlockState state) {
        return state == null ? "no block" : state.toString();
    }

    private static JsonObject toJson(Patch patch) {
        JsonObject entry = PatchFile.key(patch.template(), patch.palette(), patch.pos());
        entry.add("original", state(patch.original()));
        entry.add("block", state(patch.block()));
        if (patch.nbt() != null) {
            // As SNBT, which keeps the kind of every number, where JSON numbers wouldn't.
            entry.addProperty("nbt", patch.nbt().toString());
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
        ResourceLocation template = null;
        BlockPos pos = null;
        int palette = -1;
        try {
            JsonObject entry = element.getAsJsonObject();
            template = ResourceLocation.tryParse(entry.get("template").getAsString());
            pos = PatchFile.pos(entry);
            palette = PatchFile.palette(entry);
            if (template == null || pos == null || palette < 0) {
                return null;
            }
            CompoundTag nbt = entry.has("nbt") ? parseNbt(entry.get("nbt").getAsString()) : null;
            return new Patch(template, palette, pos, state(entry.get("original")), state(entry.get("block")), nbt);
        } catch (RuntimeException | CommandSyntaxException e) {
            if (template != null && pos != null) {
                // A block from a mod that's gone, or an entry broken by hand.
                JesLog.warnOnce(skippedKey(template, palette, pos), "Not changing the block at {} in palette {} of {}: {}", pos, palette, template, e.getMessage());
            }
            return null;
        }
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

    private static CompoundTag parseNbt(String snbt) throws CommandSyntaxException {
        //? if >=1.21.5 {
        /*return TagParser.parseCompoundFully(snbt);
        *///?} else {
        return TagParser.parseTag(snbt);
        //?}
    }
}
