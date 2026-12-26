package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;

import com.finndog.justenoughstructures.gametest.StructureFileTests;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;

/** Checks that every structure file a modpack loads could be saved in the file editor as it is. The log lists those that couldn't. */
final class StructureFilesCheckScenario {
    private StructureFilesCheckScenario() {
    }

    static Director build(Minecraft mc) {
        AtomicReference<List<String>> refused = new AtomicReference<>();
        return new Director(mc)
                .then(run(() -> {
                    MinecraftServer server = mc.getSingleplayerServer();
                    server.execute(() -> refused.set(StructureFileTests.refusedAsLoaded(server)));
                }))
                .then(until(() -> refused.get() != null, 4000))
                .then(check(() -> refused.get() != null, () -> "the files were never checked"))
                .then(check(() -> refused.get().isEmpty(), () -> refused.get().size() + " files can't be saved as they are"));
    }
}
