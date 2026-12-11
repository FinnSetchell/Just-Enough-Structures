package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.JesLog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.RepositorySource;

/**
 * The names Pack tools gave structures on this game, offered to the game's resource packs as one
 * that's always on, above the mods' own, so mods that look a structure's name up themselves, like
 * Explorer's Compass, show it too. Like any resource pack it's read at start-up and on F3+T, and
 * it's only there once a name has been saved.
 */
public final class NamesPack implements RepositorySource {
    public static final String PACK_ID = "justenoughstructures/names";

    @Override
    public void loadPacks(Consumer<Pack> out) {
        Path root = JesPack.folder();
        if (!Files.isDirectory(StructureNameFiles.folder(root))) {
            return;
        }
        try {
            JesPack.ensurePack(root);
        } catch (IOException e) {
            JesLog.warnOnce("names-pack", "Couldn't set up the structure names pack in {}: {}", root, e.toString());
            return;
        }
        Pack pack = JesPack.alwaysOn(PACK_ID, Component.translatable("pack.justenoughstructures.names"), PackType.CLIENT_RESOURCES, JesPack.plain(root));
        if (pack != null) {
            out.accept(pack);
        }
    }
}
