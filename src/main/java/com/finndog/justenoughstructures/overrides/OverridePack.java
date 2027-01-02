package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.Folders;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.server.StructureFileList;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.RepositorySource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
//? if >=1.21 {
/*import java.util.Optional;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.repository.KnownPack;
*///?}

/**
 * Offers the loot override folder to every world as a datapack that's always on, above all others.
 * It only appears once something has been saved in it. Each time it's opened, which happens on
 * every /reload, it checks every override and leaves out any the game couldn't load.
 */
public final class OverridePack implements RepositorySource {
    @Override
    public void loadPacks(Consumer<Pack> out) {
        Path root = JesPack.folder();
        if (!Files.isDirectory(root.resolve("data"))) {
            return;
        }
        try {
            JesPack.ensurePack(root);
        } catch (IOException e) {
            JesLog.warnOnce("override-pack", "Couldn't set up the loot override pack in {}: {}", root, e.toString());
            JesLog.debug("Couldn't set up the loot override pack in {}", root, e);
            return;
        }
        // The game opens the pack once to read its details and again to load it, so check once for both.
        Map<ResourceLocation, Component> broken = CheckedResources.findBroken(root);
        Pack pack = JesPack.alwaysOn(JesPack.ID, Component.translatable("pack.justenoughstructures.loot_overrides"), PackType.SERVER_DATA,
                location -> new CheckedResources(location, root, broken));
        if (pack != null) {
            out.accept(pack);
        }
    }

    /** Once a world's datapacks are all known, leaves out the edits that need something the game wouldn't find in {@code world}. */
    public static void stacked(ResourceManager world, List<PackResources> packs) {
        for (PackResources pack : packs) {
            if (pack instanceof CheckedResources checked) {
                checked.leaveOutUnmet(world, packs);
            }
        }
    }

    /** The edited structure files the game doesn't use with these packs, by where they are, and why: words that go in a sentence. */
    static Map<ResourceLocation, LeftOut> leftOut(ResourceManager world) {
        Map<ResourceLocation, LeftOut> out = new HashMap<>();
        world.listPacks().forEach(pack -> {
            if (pack instanceof CheckedResources checked) {
                checked.broken.forEach((file, why) -> out.put(file, new LeftOut(why, true)));
                checked.unmet.forEach((file, why) -> out.put(file, new LeftOut(why, true)));
                checked.off.forEach(file -> out.put(file, new LeftOut(text("conditions"), false)));
            }
        });
        return out;
    }

    /** {@code original} is whether the game uses the file as the mods have it instead. */
    record LeftOut(Component why, boolean original) {
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("screen.justenoughstructures.files.left_out." + key, args);
    }

    /** What a file is, with its name, as in "the pool minecraft:village/common/cats". */
    private static Component what(ResourceLocation file) {
        String path = file.getPath();
        for (StructureFiles.Kind kind : StructureFiles.Kind.values()) {
            if (path.startsWith(kind.folder() + "/")) {
                String id = path.substring(kind.folder().length() + 1, path.length() - ".json".length());
                int own = id.indexOf(StructureFileList.OWN_COPY);
                return own < 0 ? text("what." + kind.key(), file.getNamespace() + ":" + id)
                        : text("what.copy", text("what." + kind.key(), file.getNamespace() + ":" + id.substring(own + StructureFileList.OWN_COPY.length())));
            }
        }
        String id = file.getNamespace() + ":" + path.substring(path.indexOf('/', path.indexOf('/') + 1) + 1, path.length() - ".json".length());
        return text(path.startsWith("worldgen/biome/") ? "what.biome" : "what.feature", id);
    }

    /** The folder as a datapack, less any loot table that doesn't load. */
    static final class CheckedResources extends PathPackResources {
        //? if >=1.21 {
        /*private static final Optional<KnownPack> KNOWN = Optional.of(new KnownPack("justenoughstructures", "edits", "1"));
        *///?}
        private final Map<ResourceLocation, Component> broken;
        /** Structure files that name something no pack has, and why each is left out: see {@link #leaveOutUnmet}. */
        private volatile Map<ResourceLocation, Component> unmet = Map.of();
        /** Structure files whose own conditions aren't met, which the game passes over by itself. */
        private volatile Set<ResourceLocation> off = Set.of();

        //? if >=1.21 {
        /*CheckedResources(PackLocationInfo location, Path root, Map<ResourceLocation, Component> broken) {
            super(location, root);
            this.broken = broken;
        }
        *///?} else {
        CheckedResources(String id, Path root, Map<ResourceLocation, Component> broken) {
            super(id, root, true);
            this.broken = broken;
        }
        //?}

        //? if >=1.21 {
        /*// The game takes what's from a pack it doesn't know as experimental, and warns of it each time the world is
        // opened. Only the files say it's known, not the pack's location, which is what's compared with a joining
        // player's packs: theirs has other edits under the same name, so they have to be sent all of it.
        @Override
        public Optional<KnownPack> knownPackInfo() {
            return KNOWN;
        }
        *///?}

        @Override
        public IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
            return broken.containsKey(location) || unmet.containsKey(location) ? null : super.getResource(type, location);
        }

        @Override
        public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
            super.listResources(type, namespace, path, (location, supplier) -> {
                if (!broken.containsKey(location) && !unmet.containsKey(location)) {
                    output.accept(location, supplier);
                }
            });
        }

        /**
         * Leaves out each edited structure file that names something neither the other packs nor the edits
         * left have, as no world opens with one: it was in a datapack only another world has, its mod
         * dropped it or has it switched off, or a datapack hides it. Leaving one out can leave another
         * without what it names, so it looks until none is.
         * A structure also goes with its own copy of its biomes or of a pool: a world opens without those,
         * but the structure would have no biomes, or lack pieces.
         */
        void leaveOutUnmet(ResourceManager world, List<PackResources> packs) {
            Map<ResourceLocation, Set<ResourceLocation>> kept = new HashMap<>();
            Map<ResourceLocation, Set<ResourceLocation>> named = new HashMap<>();
            // Edits of files that are switched off, which the game passes over like the files themselves.
            Set<ResourceLocation> off = new HashSet<>();
            unmet = Map.of();
            for (String namespace : getNamespaces(PackType.SERVER_DATA)) {
                for (StructureFiles.Kind kind : StructureFiles.Kind.values()) {
                    listResources(PackType.SERVER_DATA, namespace, kind.folder(), (location, supplier) -> {
                        try (InputStream in = supplier.get()) {
                            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                            kept.put(location, StructureFileCheck.needs(kind, json));
                            named.put(location, StructureFileCheck.names(kind, json));
                            if (!LoadConditions.met(location, json)) {
                                off.add(location);
                            }
                        } catch (IOException e) {
                            JesLog.debug("Couldn't read the edited structure file {}", location, e);
                        }
                    });
                }
            }
            Map<ResourceLocation, Boolean> elsewhere = new HashMap<>();
            Map<ResourceLocation, Component> out = new HashMap<>();
            boolean again = true;
            while (again) {
                again = false;
                for (ResourceLocation location : List.copyOf(kept.keySet())) {
                    Set<ResourceLocation> needs = new LinkedHashSet<>(kept.get(location));
                    named.get(location).stream().filter(file -> broken.containsKey(file) || out.containsKey(file) || off.contains(file)).forEach(needs::add);
                    for (ResourceLocation needed : needs) {
                        boolean there = kept.containsKey(needed) ? !off.contains(needed) : elsewhere.computeIfAbsent(needed, file -> loads(world, file));
                        if (!there) {
                            kept.remove(location);
                            boolean left = broken.containsKey(needed) || out.containsKey(needed);
                            out.put(location, text(left ? "left_too" : why(world, packs, needed), what(needed)));
                            again = true;
                            JesLog.warnOnce("override-unmet:" + location + "|" + needed, "Leaving out the edited structure file {}, as it needs {}, which isn't there", location, needed);
                            break;
                        }
                    }
                }
            }
            unmet = Map.copyOf(out);
            this.off = Set.copyOf(off);
        }

        /** Why the game finds no such file: nothing has it, it's switched off, or a datapack's filter hides it. */
        private String why(ResourceManager world, List<PackResources> packs, ResourceLocation file) {
            if (!world.getResourceStack(file).isEmpty()) {
                return "switched_off";
            }
            return packs.stream().anyMatch(pack -> pack != this && pack.getResource(PackType.SERVER_DATA, file) != null) ? "hidden" : "missing";
        }

        /** Whether the game loads a file from the packs below the edits. It reads only the one on top, so that's the one whose conditions count. */
        private static boolean loads(ResourceManager world, ResourceLocation file) {
            List<Resource> stack = world.getResourceStack(file);
            for (int i = stack.size() - 1; i >= 0; i--) {
                if (!JesPack.ID.equals(stack.get(i).sourcePackId())) {
                    String json = JsonFiles.textOf(stack.get(i));
                    return json == null || LoadConditions.met(file, json);
                }
            }
            return false;
        }

        /** Leaves out a structure's file the game couldn't load, or whose mods are gone, as with it no world would open. */
        private static void findBrokenStructureFile(Path root, Path file, Path relative, String namespace, Map<ResourceLocation, Component> out) {
            for (StructureFiles.Kind kind : StructureFiles.Kind.values()) {
                String path = JesPack.under(relative, kind.folder());
                ResourceLocation id = path == null ? null : ResourceLocation.tryBuild(namespace, path.substring(0, path.length() - ".json".length()));
                if (id == null) {
                    continue;
                }
                String reason;
                Component why;
                try {
                    Component problem = StructureFileCheck.checkBeforeWorld(kind, id, Files.readString(file));
                    List<String> gone = StructureFiles.gone(root, kind, id);
                    reason = problem != null ? problem.getString() : gone.isEmpty() ? null : "it was made with " + String.join(", ", gone) + ", which isn't installed";
                    why = problem != null ? text("broken", detail(problem)) : text(gone.size() == 1 ? "mod_gone" : "mods_gone", String.join(", ", gone));
                } catch (IOException e) {
                    reason = String.valueOf(e.getMessage());
                    why = text("broken", reason);
                }
                if (reason != null) {
                    out.put(ResourceLocation.tryBuild(namespace, kind.folder() + "/" + path), why);
                    JesLog.warnOnce("override:" + file + "|" + reason, "Leaving out the edited structure file {}, the game can't load it: {}", file, reason);
                }
            }
        }

        /** What's wrong without the words around it, which the sentence it goes in has too. */
        private static Object detail(Component problem) {
            return Outcome.says(problem, "files.invalid") && problem.getContents() instanceof TranslatableContents words && words.getArgs().length == 1
                    ? words.getArgs()[0] : problem;
        }

        static Map<ResourceLocation, Component> findBroken(Path root) {
            Map<ResourceLocation, Component> out = new HashMap<>();
            Path data = root.resolve("data");
            if (!Files.isDirectory(data)) {
                return out;
            }
            try (Stream<Path> files = Files.walk(data)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                    Path relative = data.relativize(file);
                    if (relative.getNameCount() < 3) {
                        continue;
                    }
                    String namespace = relative.getName(0).toString();
                    if (JesPack.under(relative, Folders.LOOT_TABLES) == null) {
                        findBrokenStructureFile(root, file, relative, namespace, out);
                        continue;
                    }
                    String path = relative.subpath(1, relative.getNameCount()).toString().replace('\\', '/');
                    ResourceLocation location = ResourceLocation.tryBuild(namespace, path);
                    String tablePath = path.substring(Folders.LOOT_TABLES.length() + 1, path.length() - ".json".length());
                    ResourceLocation table = ResourceLocation.tryBuild(namespace, tablePath);
                    Component problem;
                    try {
                        problem = table == null ? Component.literal(path) : LootTableCheck.check(table, Files.readString(file));
                    } catch (IOException e) {
                        problem = Component.literal(String.valueOf(e.getMessage()));
                    }
                    if (problem != null && location != null) {
                        out.put(location, problem);
                        String reason = problem.getString();
                        JesLog.warnOnce("override:" + file + "|" + reason, "Leaving out the loot override {}, the game can't load it: {}", file, reason);
                    }
                }
            } catch (IOException e) {
                JesLog.warnOnce("override-check", "Couldn't check the loot overrides in {}: {}", data, e.toString());
                JesLog.debug("Couldn't check the loot overrides in {}", data, e);
            }
            return out;
        }
    }
}
