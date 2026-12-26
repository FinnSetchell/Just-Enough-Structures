package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
//? if >=1.21 {
/*import java.util.Optional;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackSelectionConfig;
*///?}
//? if >=26.3 {
/*import java.util.stream.Stream;
import net.minecraft.server.packs.PackMetadataResources;
*///?}

/**
 * The folder in the config folder where Pack tools keeps what it saves: loot overrides, template
 * changes, structure names and notes. It's a datapack, so it travels with a modpack, and the game
 * is offered it as packs that are always on, above all others.
 */
public final class JesPack {
    /** The datapack's id, as the game lists it. */
    public static final String ID = "justenoughstructures/loot_overrides";
    /** The datapack format for 1.20.1. */
    private static final int PACK_FORMAT = 15;

    private static Path folder;

    private JesPack() {
    }

    public static Path folder() {
        return folder != null ? folder : JustEnoughStructures.configDir().resolve("loot_overrides");
    }

    /** Points the pack somewhere else, for tests. Null goes back to the config folder. */
    public static void setFolder(Path dir) {
        folder = dir;
    }

    /** Writes pack.mcmeta, which makes the folder a datapack, if it isn't there yet. */
    static void ensurePack(Path root) throws IOException {
        Path mcmeta = root.resolve("pack.mcmeta");
        if (Files.exists(mcmeta)) {
            return;
        }
        Files.createDirectories(root);
        JsonObject pack = new JsonObject();
        pack.addProperty("pack_format", PACK_FORMAT);
        pack.addProperty("description", "Loot tables edited in Just Enough Structures");
        JsonObject json = new JsonObject();
        json.add("pack", pack);
        JsonFiles.write(mcmeta, json);
    }

    /**
     * Returns {@code file} after checking it is inside {@code root}. Ids come from player requests, and
     * one that isn't {@link com.finndog.justenoughstructures.Ids#fileSafe} could otherwise point at any
     * file on the server.
     */
    static Path inside(Path root, Path file) {
        if (!file.normalize().startsWith(root.normalize())) {
            throw new IllegalArgumentException(file + " isn't in " + root);
        }
        return file;
    }

    /**
     * The rest of a file's path after a kind's folder, for a path from the pack's data folder
     * ({@code <namespace>/<folder>/<path>.json}), or null if it's in another folder.
     */
    static String under(Path relative, String folder) {
        String path = relative.toString().replace('\\', '/');
        int slash = path.indexOf('/');
        return slash > 0 && path.startsWith(folder + "/", slash + 1) ? path.substring(slash + folder.length() + 2) : null;
    }

    /** Opens the pack's folder as resources, given the name the game knows the pack by. */
    interface Opener {
        //? if >=1.21 {
        /*PathPackResources open(PackLocationInfo location);
        *///?} else {
        PathPackResources open(String id);
        //?}
    }

    /** Opens {@code root} as it is. */
    static Opener plain(Path root) {
        //? if >=1.21 {
        /*return location -> new PathPackResources(location, root);
        *///?} else {
        return id -> new PathPackResources(id, root, true);
        //?}
    }

    /** The pack as one the game always has on, above all others, or null if the game won't take it. */
    static Pack alwaysOn(String id, Component title, PackType type, Opener opener) {
        //? if >=26.3 {
        /*PackLocationInfo info = new PackLocationInfo(id, title, PackSource.BUILT_IN, Optional.empty());
        return Pack.readMetaAndCreate(info, new Pack.ResourcesSupplier() {
            @Override
            public PackMetadataResources openMetadata(PackLocationInfo location) {
                return opener.open(location);
            }

            @Override
            public Stream<PackResources> openResources(PackLocationInfo location, Pack.Metadata metadata) {
                return Stream.of(opener.open(location));
            }
        }, type, new PackSelectionConfig(true, Pack.Position.TOP, false));
        *///?} else if >=1.21 {
        /*PackLocationInfo info = new PackLocationInfo(id, title, PackSource.BUILT_IN, Optional.empty());
        return Pack.readMetaAndCreate(info, new Pack.ResourcesSupplier() {
            @Override
            public PackResources openPrimary(PackLocationInfo location) {
                return opener.open(location);
            }

            @Override
            public PackResources openFull(PackLocationInfo location, Pack.Metadata metadata) {
                return openPrimary(location);
            }
        }, type, new PackSelectionConfig(true, Pack.Position.TOP, false));
        *///?} else {
        return Pack.readMetaAndCreate(id, title, true, opener::open, type, Pack.Position.TOP, PackSource.BUILT_IN);
        //?}
    }
}
