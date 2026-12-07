package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * Previews of Integrated Villages' structures, with the real mod, in runs given it with -Pintegrated.
 * Skipped in runs without it.
 */
public final class IntegratedVillagesTests {
    private IntegratedVillagesTests() {
    }

    /** Card 381: its start looks for a land biome near the ocean one it stands in. */
    public static void pirateVillagePreviews(GameTestHelper helper) {
        previews(helper, "pirate_village");
    }

    /** Card 372: reported as starting nowhere, or only in part. */
    public static void airshipVillagePreviews(GameTestHelper helper) {
        previews(helper, "airship_village");
    }

    private static void previews(GameTestHelper helper, String name) {
        if (!TestMods.integrated()) {
            helper.succeed();
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        ResourceLocation id = Ids.of("integrated_villages", name);
        helper.assertTrue(server.registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(id),
                "the run was given Integrated Villages, but " + id + " isn't there");
        CaptureResult result = StructureCapture.capture(server, id, StructureCapture.defaultSeed(id));
        StructureSnapshot snapshot = result.snapshot();
        // What it made, for comparing runs.
        JustEnoughStructures.LOGGER.info("Integrated test {}: succeeded={} error={} attempts={} blocks={} pieces={} size={}", id,
                result.succeeded(), result.succeeded() ? "" : result.error(),
                result.attempts().stream().map(Component::getString).toList(),
                snapshot == null ? -1 : snapshot.blockCount(), snapshot == null ? -1 : snapshot.pieceCount(),
                snapshot == null ? null : snapshot.size());
        helper.assertTrue(result.succeeded(), id + " has no preview: " + (result.succeeded() ? "" : result.error()));
        helper.assertTrue(snapshot.blockCount() > 0, id + "'s preview is empty");
        helper.succeed();
    }
}
