package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.Thumbnails;
import com.finndog.justenoughstructures.client.screen.JesScreen;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.Outcome;
import com.finndog.justenoughstructures.server.LootIndexStore;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Pictures in the structure list after a GUI scale or resource pack change, a /reload and a block edit ({@code thumbnails}).
 * The igloo's picture is drawn again at the new size when the GUI scale goes from 2 to 3, the one for
 * scale 2 stays saved beside it and comes back from disk, without being drawn again, when the scale
 * goes back. Until a structure's picture is drawn again, the old one stays in the list rather than
 * none. Turning on a resource pack draws it again and saves that one beside the others too. The pack
 * is Programmer Art, which every version has. Both are set back at the end.
 *
 * <p>A /reload that changes nothing leaves the pictures as they are. One after the igloo's snow was
 * changed to gold draws the pictures in the list again, the old ones staying up until then, and the
 * igloo's shows the gold. Taking the edit back draws it in snow again.
 */
final class ThumbnailScenario {
    private static final ResourceLocation IGLOO = Ids.parse("igloo");
    private static final String PACK = "programmer_art";
    private static final int FIRST_SCALE = 2;
    private static final int SECOND_SCALE = 3;
    /** The igloo's piece above ground, which has one palette. */
    private static final ResourceLocation IGLOO_TOP = Ids.parse("igloo/top");

    private ThumbnailScenario() {
    }

    static Director build(Minecraft mc) {
        if (!mc.getResourcePackRepository().getAvailableIds().contains(PACK)) {
            throw new UnsupportedOperationException("needs the game's Programmer Art pack");
        }
        Path folder = Thumbnails.savedIn(IGLOO);
        // Pictures saved by an earlier run would be found instead of drawn, and one an earlier check drew
        // is still in memory, so it wouldn't be drawn or saved again.
        delete(folder);
        Thumbnails.forget(IGLOO);
        Map<Path, Long> firstSaved = new HashMap<>();
        Object[] before = {null};
        Set<ResourceLocation> pictured = new HashSet<>();
        CompletableFuture<?>[] reload = {null};
        JesScreen.startOn(IGLOO);
        Director d = new Director(mc);
        d.then(run(() -> setScale(mc, FIRST_SCALE)))
                .then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(until(() -> browser(mc).idle(), 600))
                .then(until(() -> Thumbnails.widthInMemory(IGLOO) > 0 && saved(folder).size() == 1, 600))
                .then(check(() -> Thumbnails.widthInMemory(IGLOO) == Thumbnails.widthNow(),
                        () -> "the igloo's picture is " + Thumbnails.widthInMemory(IGLOO) + " pixels wide, not " + Thumbnails.widthNow()))
                .then(check(() -> saved(folder).size() == 1, () -> "the igloo's picture wasn't saved: " + saved(folder)))
                .then(run(() -> {
                    firstSaved.putAll(saved(folder));
                    pictured.addAll(Thumbnails.inMemory());
                }))
                .then(shoot("t01_scale_2"))
                .then(run(() -> setScale(mc, SECOND_SCALE)))
                .then(pause(2))
                .then(check(() -> Thumbnails.inMemory().containsAll(pictured),
                        () -> "after the GUI scale changed, the list lost the pictures of " + missing(pictured)))
                .then(until(() -> browser(mc).idle() && Thumbnails.widthInMemory(IGLOO) == Thumbnails.widthNow(), 600))
                .then(pause(10))
                .then(shoot("t02_scale_3"))
                .then(check(() -> Thumbnails.widthInMemory(IGLOO) == Thumbnails.widthNow(),
                        () -> "after the GUI scale went from " + FIRST_SCALE + " to " + SECOND_SCALE + ", the igloo's picture is "
                                + Thumbnails.widthInMemory(IGLOO) + " pixels wide, not " + Thumbnails.widthNow()))
                .then(until(() -> saved(folder).size() == 2, 200))
                .then(check(() -> saved(folder).size() == 2,
                        () -> "the picture for GUI scale " + FIRST_SCALE + " wasn't kept beside the one for " + SECOND_SCALE + ": " + saved(folder)))
                .then(run(() -> setScale(mc, FIRST_SCALE)))
                .then(until(() -> Thumbnails.widthInMemory(IGLOO) == Thumbnails.widthNow(), 200))
                // A picture drawn again would be saved again, over the first one.
                .then(pause(40))
                .then(check(() -> Thumbnails.widthInMemory(IGLOO) == Thumbnails.widthNow(),
                        () -> "back at GUI scale " + FIRST_SCALE + ", the igloo's picture is " + Thumbnails.widthInMemory(IGLOO)
                                + " pixels wide, not " + Thumbnails.widthNow()))
                .then(check(() -> saved(folder).entrySet().containsAll(firstSaved.entrySet()),
                        () -> "back at GUI scale " + FIRST_SCALE + ", the saved picture was drawn again, not read: " + firstSaved + " then " + saved(folder)))
                .then(run(() -> {
                    before[0] = Thumbnails.inMemory(IGLOO);
                    reload[0] = setPack(mc, true);
                }))
                .then(until(() -> reload[0].isDone() && mc.getOverlay() == null, 1200))
                .then(until(() -> browser(mc) != null && browser(mc).idle() && saved(folder).size() == 3, 600))
                .then(pause(10))
                .then(shoot("t03_programmer_art"))
                .then(check(() -> Thumbnails.inMemory(IGLOO) != null && Thumbnails.inMemory(IGLOO) != before[0],
                        () -> "turning on Programmer Art didn't draw the igloo's picture again"))
                .then(check(() -> saved(folder).size() == 3,
                        () -> "the picture with Programmer Art wasn't saved beside the other two: " + saved(folder)))
                .then(run(() -> reload[0] = setPack(mc, false)))
                .then(until(() -> reload[0].isDone() && mc.getOverlay() == null, 1200))
                .then(until(() -> browser(mc) != null && browser(mc).idle() && Thumbnails.inMemory(IGLOO) != null, 600))
                .then(pause(10))
                .then(shoot("t04_packs_back"))
                .then(check(() -> saved(folder).size() == 3,
                        () -> "with Programmer Art off again, the saved pictures are " + saved(folder)));
        return edits(mc, d, folder);
    }

    private static Director edits(Minecraft mc, Director d, Path folder) {
        Map<ResourceLocation, Object> shown = new HashMap<>();
        Map<Path, Long> savedBefore = new HashMap<>();
        List<BlockPos> snow = new ArrayList<>();
        int[] reloads = {0};
        boolean[] lost = {false};
        CompletableFuture<?>[] edit = {null};
        Runnable note = () -> {
            shown.clear();
            onScreen(mc).forEach(id -> shown.put(id, Thumbnails.inMemory(id)));
            savedBefore.clear();
            savedBefore.putAll(saved(folder));
        };
        // The list comes again without the server's fingerprint first, then with it.
        BooleanSupplier reloaded = () -> {
            lost[0] |= !Thumbnails.inMemory().containsAll(shown.keySet());
            return ClientRequests.reloads() > reloads[0] && LootIndexStore.knownFingerprint() != null;
        };
        BooleanSupplier redrawn = () -> {
            lost[0] |= !Thumbnails.inMemory().containsAll(shown.keySet());
            return kept(shown).isEmpty() && !saved(folder).isEmpty() && savedBefore.keySet().stream().noneMatch(saved(folder)::containsKey);
        };
        Runnable reload = () -> {
            reloads[0] = ClientRequests.reloads();
            JustEnoughStructures.LOGGER.info("THUMBNAILS reloading, the server's fingerprint was {}", LootIndexStore.knownFingerprint());
            MinecraftServer server = mc.getSingleplayerServer();
            server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload"));
        };
        Runnable noteReloaded = () -> JustEnoughStructures.LOGGER.info("THUMBNAILS reloaded, the server's fingerprint is {}", LootIndexStore.knownFingerprint());

        // Every picture in the list has to be there, and drawn for the packs just put back.
        d.then(until(() -> onScreen(mc).stream().allMatch(Thumbnails::has), 1200))
                .then(pause(10))
                .then(run(note))
                .then(check(() -> shown.containsKey(IGLOO) && shown.size() > 1 && !shown.containsValue(null),
                        () -> "the list doesn't have the igloo's picture and others to watch: " + shown))
                .then(run(reload))
                .then(until(reloaded, 1200))
                .then(run(noteReloaded))
                .then(pause(60))
                .then(check(() -> kept(shown).equals(shown.keySet()) && saved(folder).equals(savedBefore),
                        () -> "a /reload that changed nothing drew pictures again: only " + kept(shown) + " were kept of " + shown.keySet()))
                .then(run(() -> edit[0] = onServer(mc, server -> {
                    StructureTemplate top = server.getStructureManager().get(IGLOO_TOP).orElseThrow();
                    top.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), Blocks.SNOW_BLOCK).forEach(block -> snow.add(block.pos()));
                    return BlockPatches.save(server.getStructureManager(), IGLOO_TOP, 0,
                            snow.stream().map(pos -> new BlockPatches.Edit(pos, Blocks.GOLD_BLOCK.defaultBlockState(), null)).toList());
                })))
                .then(until(() -> edit[0].isDone(), 200))
                .then(run(() -> edit[0].join()))
                .then(run(reload))
                .then(until(reloaded, 1200))
                .then(run(noteReloaded))
                .then(until(redrawn, 600))
                .then(pause(10))
                .then(shoot("t05_edited"))
                .then(check(() -> !kept(shown).contains(IGLOO), () -> "after its blocks were edited, the igloo still has its old picture"))
                .then(check(redrawn, () -> "after the edit, the old pictures of " + kept(shown) + " are still shown, and the igloo's saved ones are "
                        + saved(folder).keySet() + ", before " + savedBefore.keySet()))
                .then(check(() -> !lost[0], () -> "the old pictures weren't kept until the new ones were ready"))
                .then(check(() -> gold(folder) > 0.1, () -> "the edited igloo's picture doesn't show its gold: " + gold(folder)))
                .then(run(note))
                .then(run(() -> edit[0] = onServer(mc, server -> BlockPatches.remove(IGLOO_TOP, 0, snow))))
                .then(until(() -> edit[0].isDone(), 200))
                .then(run(() -> edit[0].join()))
                .then(run(reload))
                .then(until(reloaded, 1200))
                .then(until(redrawn, 600))
                .then(pause(10))
                .then(shoot("t06_edit_undone"))
                .then(check(redrawn, () -> "after the edit was taken back, the old pictures of " + kept(shown) + " are still shown"))
                .then(check(() -> gold(folder) < 0.02, () -> "the igloo's picture still shows gold after the edit was taken back: " + gold(folder)));
        return d;
    }

    /** The structures with a row in the list as last drawn, without scrolling it as structureRow does. */
    private static Set<ResourceLocation> onScreen(Minecraft mc) {
        Set<ResourceLocation> out = new HashSet<>();
        browser(mc).listRowsDrawn().keySet().stream().filter(row -> !row.startsWith("header:")).forEach(row -> out.add(Ids.parse(row)));
        return out;
    }

    /** The structures whose picture in memory is still the one noted. */
    private static Set<ResourceLocation> kept(Map<ResourceLocation, Object> shown) {
        Set<ResourceLocation> out = new HashSet<>();
        shown.forEach((id, picture) -> {
            if (Thumbnails.inMemory(id) == picture) {
                out.add(id);
            }
        });
        return out;
    }

    /** How much of the structure's one saved picture is the yellow of gold blocks, from 0 to 1. */
    private static double gold(Path folder) {
        BufferedImage picture;
        try {
            picture = ImageIO.read(folder.resolve(saved(folder).keySet().iterator().next()).toFile());
        } catch (IOException e) {
            throw new IllegalStateException("couldn't read the picture in " + folder, e);
        }
        int drawn = 0;
        int gold = 0;
        for (int y = 0; y < picture.getHeight(); y++) {
            for (int x = 0; x < picture.getWidth(); x++) {
                int pixel = picture.getRGB(x, y);
                int red = pixel >> 16 & 0xFF;
                int green = pixel >> 8 & 0xFF;
                int blue = pixel & 0xFF;
                if (pixel >>> 24 > 128) {
                    drawn++;
                    gold += red > 100 && green * 10 > red * 6 && red > blue * 2 ? 1 : 0;
                }
            }
        }
        return drawn == 0 ? 0 : (double) gold / drawn;
    }

    /** Saves or takes back an edit on the server's thread, failing if it was refused. */
    private static CompletableFuture<?> onServer(Minecraft mc, Function<MinecraftServer, Outcome> work) {
        MinecraftServer server = mc.getSingleplayerServer();
        return server.submit(() -> {
            Outcome outcome = work.apply(server);
            if (!outcome.done()) {
                throw new IllegalStateException("the edit was refused: " + outcome.message().getString());
            }
        });
    }

    private static Set<ResourceLocation> missing(Set<ResourceLocation> pictured) {
        Set<ResourceLocation> out = new HashSet<>(pictured);
        out.removeAll(Thumbnails.inMemory());
        return out;
    }

    private static void setScale(Minecraft mc, int scale) {
        mc.options.guiScale().set(scale);
        //? if >=1.21.11 {
        /*mc.resizeGui();
        *///?} else {
        mc.resizeDisplay();
        //?}
    }

    private static CompletableFuture<?> setPack(Minecraft mc, boolean on) {
        PackRepository packs = mc.getResourcePackRepository();
        List<String> ids = new ArrayList<>(packs.getSelectedIds());
        ids.remove(PACK);
        if (on) {
            ids.add(PACK);
        }
        packs.setSelected(ids);
        return mc.reloadResourcePacks();
    }

    /** The pictures saved for the structure, each with when it was written. */
    private static Map<Path, Long> saved(Path folder) {
        Map<Path, Long> out = new HashMap<>();
        if (!Files.isDirectory(folder)) {
            return out;
        }
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".png")).toList()) {
                out.put(file.getFileName(), Files.getLastModifiedTime(file).toMillis());
            }
        } catch (IOException e) {
            throw new IllegalStateException("couldn't list " + folder, e);
        }
        return out;
    }

    private static void delete(Path folder) {
        if (!Files.exists(folder)) {
            return;
        }
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        } catch (IOException e) {
            throw new IllegalStateException("couldn't clear " + folder, e);
        }
    }

    private static Director.Action check(BooleanSupplier holds, Supplier<String> failure) {
        return run(() -> {
            if (!holds.getAsBoolean()) {
                throw new IllegalStateException(failure.get());
            }
        });
    }
}
