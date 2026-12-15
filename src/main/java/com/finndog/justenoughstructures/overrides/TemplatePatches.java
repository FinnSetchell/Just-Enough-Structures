package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.google.common.hash.Hasher;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Every kind of change Pack tools makes to structure templates, each kept in its own file in the JES
 * pack's folder: blocks, containers, spawners and mobs. A template gets them all as it loads.
 */
public final class TemplatePatches {
    static final String BLOCKS = "blocks.json";
    static final String CONTAINERS = "containers.json";
    static final String SPAWNERS = "spawners.json";
    static final String MOBS = "mobs.json";

    private interface Applier {
        void apply(ResourceLocation id, StructureTemplate template, ResourceManager resources);
    }

    /** {@code store} is a supplier, so the kinds' classes, whose stores check their file against this one's list, load after it. */
    private record Kind(String file, Supplier<PatchStore<?>> store, Applier applier) {
    }

    /**
     * In the order they're applied. Blocks go first, as changing them replaces a palette, which the
     * others then change in place.
     */
    private static final List<Kind> KINDS = List.of(
            new Kind(BLOCKS, () -> BlockPatches.STORE, (id, template, resources) -> BlockPatches.apply(id, template)),
            new Kind(CONTAINERS, () -> ContainerPatches.STORE, (id, template, resources) -> ContainerPatches.apply(id, template)),
            new Kind(SPAWNERS, () -> SpawnerPatches.STORE, SpawnerPatches::apply),
            new Kind(MOBS, () -> MobPatches.STORE, (id, template, resources) -> MobPatches.apply(id, template)));

    private TemplatePatches() {
    }

    /** Each kind's file. */
    public static List<String> fileNames() {
        return KINDS.stream().map(Kind::file).toList();
    }

    /** Reads every kind again as the server starts or after a /reload, and forgets the ones undone before it. */
    public static void reloadAll() {
        KINDS.forEach(kind -> kind.store().get().reloaded());
    }

    /** Every template with changes in use, in order. */
    public static Set<ResourceLocation> changed() {
        Set<ResourceLocation> out = new TreeSet<>();
        KINDS.forEach(kind -> out.addAll(kind.store().get().patches().keySet()));
        return out;
    }

    /** Where changes of this kind are kept. */
    static PatchStore<?> store(Misfits.Kind kind) {
        return KINDS.stream().map(each -> each.store().get()).filter(store -> store.kind == kind).findFirst().orElseThrow();
    }

    /** Gives {@code action} each change in use to the template {@code id}, with its kind. */
    static void forEachChange(ResourceLocation id, BiConsumer<Misfits.Kind, PatchStore.Spot> action) {
        for (Kind kind : KINDS) {
            PatchStore<?> store = kind.store().get();
            store.patches().getOrDefault(id, List.of()).forEach(change -> action.accept(store.kind, change));
        }
    }

    /** The block at {@code pos} in the first of {@code template}'s palettes that has one there, or null. */
    static StructureTemplate.StructureBlockInfo blockAt(StructureTemplate template, BlockPos pos) {
        for (StructureTemplate.Palette palette : ((StructureTemplateAccessor) template).justenoughstructures$palettes()) {
            for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
                if (info.pos().equals(pos)) {
                    return info;
                }
            }
        }
        return null;
    }

    /**
     * Changes a template that's just been loaded. {@code resources}, the server's, holds the trial
     * spawner configs that are named, not written inline, and may be null. Never throws for a patch.
     */
    public static void applyAll(ResourceLocation id, StructureTemplate template, ResourceManager resources) {
        KINDS.forEach(kind -> kind.applier().apply(id, template, resources));
    }

    /** Hashes the files as they are now, missing ones by name only: what templates are changed with from the next /reload. */
    public static void hashFiles(Hasher hasher) throws IOException {
        for (String name : fileNames()) {
            Path file = JesPack.folder().resolve(name);
            hasher.putString(name, StandardCharsets.UTF_8);
            if (Files.exists(file)) {
                hasher.putBytes(Files.readAllBytes(file));
            }
        }
    }
}
