package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.SafeFiles;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
//? if >=26.1 {
/*import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueOutput;
*///?}

/**
 * A copy of a player's whole save, taken as they go into the structure edit dimension, so nothing can
 * be lost there: what {@link EditRecord} puts back, and also what other mods keep on the player. It is
 * never loaded by JES. It is written as the game writes a player's own file, so to give a player back
 * everything they had before editing, copy it over {@code playerdata/<uuid>.dat} in the world's folder
 * while they're offline; the game and other mods then load it as they load any player. Each player's
 * copy is kept until they next edit a structure, as a loss can show only after leaving.
 */
final class EditBackups {
    private EditBackups() {
    }

    /** Where the copy of this player's save is kept, in the world's folder. */
    static Path file(MinecraftServer server, UUID player) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(JustEnoughStructures.MOD_ID).resolve("edit_backups")
                .resolve(player + ".dat");
    }

    /** Writes the copy of the player's save now. Says whether it was written. */
    static boolean write(ServerPlayer player) {
        Path path = file(Players.server(player), player.getUUID());
        try {
            Files.createDirectories(path.getParent());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            NbtIo.writeCompressed(save(player), bytes);
            SafeFiles.write(path, bytes.toByteArray());
            return true;
        } catch (IOException | RuntimeException e) {
            JustEnoughStructures.LOGGER.error("Couldn't save a copy of what {} has to {}", player.getScoreboardName(), path, e);
            return false;
        }
    }

    /** The player's save as the game writes it to their own file. */
    private static CompoundTag save(ServerPlayer player) {
        //? if >=26.1 {
        /*try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(player.problemPath(), JustEnoughStructures.LOGGER)) {
            TagValueOutput output = TagValueOutput.createWithContext(reporter, Players.level(player).registryAccess());
            player.saveWithoutId(output);
            return output.buildResult();
        }
        *///?} else {
        return player.saveWithoutId(new CompoundTag());
        //?}
    }
}
