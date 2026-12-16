package com.finndog.justenoughstructures.gametest.scripted;

import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.dragBy;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.settle;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.skipIf;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Director.wheel;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.check;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.command;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.onServer;
import static com.finndog.justenoughstructures.gametest.scripted.EditReview.serverUntil;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.ready;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.tools;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.client.screen.ChoicesScreen;
import com.finndog.justenoughstructures.client.screen.NeedsLook;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.PackToolsState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Choosing between yours and the mod's after an update, with changes that no longer fit made on the
 * server in a folder of their own and reloaded: two shipwreck blocks made against other blocks, one for
 * a palette it doesn't have and one outside it, a zombie taken out that it doesn't have, a block of the
 * shipwreck's front made against another block, and two blocks of a piece no structure has now. Pack
 * tools' Overview lists them under Needs a look; the shipwreck's choices are looked at every way, picked
 * one by one and all at once, then cancelled; the gone piece's are removed and sent, which reloads. The
 * folder is let go and the game reloaded again at the end, so later scenarios see the mod's own pieces.
 */
final class ChoicesScenario {
    private static final ResourceLocation WRECK = Ids.parse("minecraft:shipwreck/upsidedown_backhalf");
    /** The palette the changes are made against, or the piece's last if it has fewer (Lithostitched's copy has one). */
    private static final int PALETTE = 2;
    private static final ResourceLocation FRONT = Ids.parse("minecraft:shipwreck/upsidedown_fronthalf");
    private static final ResourceLocation GONE = Ids.of("justenoughstructures", "test/renamed_piece");
    /** A change row's height: three lines and the gaps. */
    private static final int ROW = 36;

    private ChoicesScenario() {
    }

    static Director build(Minecraft mc) {
        Director d = new Director(mc);
        // A piece notes what doesn't fit as it loads, so the game reloads, as after an update.
        d.then(onServer(mc, ChoicesScenario::misfit))
                .then(command(mc, "reload"))
                .then(settle(40, 2400))
                .then(serverUntil(mc, server -> Misfits.check(server.getStructureManager()).stream().anyMatch(misfit -> misfit.template().equals(WRECK)),
                        2400, "the reload to find the shipwreck's changes not fitting"))
                .then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 100))
                .then(until(() -> ready(mc), 3600))
                // With the loot index in, Needs a look puts each piece under the structures using it.
                .then(until(FoundIn::ready, 3600))
                .then(moveTo(() -> browser(mc).button("tools"), 15))
                .then(click())
                .then(until(() -> tools(mc) != null && tools(mc).loaded(), 400))
                .then(check(() -> tools(mc) != null && tools(mc).loaded(), () -> "Pack tools didn't open"))
                // From another section, the top bar's count goes to the Overview.
                .then(run(() -> tools(mc).showSection("loot")))
                .then(pause(20))
                .then(skipIf(() -> topBarCount(mc) == null, Director.chain(moveTo(() -> topBarCount(mc), 10), click(), pause(20))))
                .then(run(() -> tools(mc).showSection("overview")))
                .then(pause(30))
                .then(check(() -> entries(mc).size() >= 2, () -> "Needs a look lists " + entries(mc)))
                .then(shoot("ch01_needs_look"))
                // The shipwreck's changes.
                .then(moveTo(() -> look(mc, WRECK), 12))
                .then(click())
                .then(until(() -> choices(mc) != null && previewShown(mc), 600))
                .then(check(() -> choices(mc) != null && previewShown(mc), () -> "the shipwreck's choices didn't open with a preview: " + mc.screen))
                .then(check(() -> rows(mc).size() == misfitRows(mc).size() && misfitRows(mc).stream().filter(misfit -> misfit.template().equals(WRECK)).count() == 5,
                        () -> "the shipwreck's choices have " + rows(mc).size() + " rows drawn for " + misfitRows(mc)))
                .then(pause(30))
                .then(shoot("ch02_choices"))
                .then(moveTo(() -> view(mc, 0), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> showing(mc).equals("BEFORE"), () -> "Before the update shows " + showing(mc)))
                .then(shoot("ch03_before_update"))
                .then(moveTo(() -> view(mc, 2), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> showing(mc).equals("MODS"), () -> "The mod's now shows " + showing(mc)))
                .then(moveTo(() -> previewMiddle(mc), 10))
                .then(dragBy(60, -15, 12))
                .then(wheel(2))
                .then(pause(10))
                .then(shoot("ch04_mods_now"))
                .then(moveTo(() -> view(mc, 1), 10))
                .then(click())
                .then(pause(6))
                // Each row picked, the mob's last, its spot tinted.
                .then(moveTo(() -> rows(mc).get(1).centre(), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> Reflect.getInt(choices(mc), "selected") == 1, () -> "the second row wasn't picked"))
                .then(moveTo(() -> rows(mc).get(row(mc, Misfits.Reason.NO_PALETTE, 0)).centre(), 10))
                .then(click())
                .then(pause(20))
                // The shipwreck's other piece, under the same structure where a pack doesn't replace it.
                .then(skipIf(() -> otherPieceRow(mc) < 0, Director.chain(
                        moveTo(() -> rows(mc).get(otherPieceRow(mc)).centre(), 10),
                        click(),
                        until(() -> previewShown(mc), 200),
                        pause(20),
                        shoot("ch05_other_piece"))))
                .then(moveTo(() -> rows(mc).get(row(mc, Misfits.Reason.OUTSIDE, 0)).centre(), 10))
                .then(click())
                .then(until(() -> previewShown(mc), 200))
                .then(pause(10))
                .then(moveTo(() -> rows(mc).get(mobRow(mc)).centre(), 10))
                .then(click())
                .then(pause(10))
                // Mine on the first block, The mod's on the second; the mob's Mine can't be had and says why.
                .then(moveTo(() -> chip(mc, firstBlockRow(mc), 0), 10))
                .then(click())
                .then(moveTo(() -> chip(mc, secondBlockRow(mc), 1), 10))
                .then(click())
                .then(pause(4))
                .then(check(() -> picked(mc).size() == 2 && doneActive(mc), () -> "two picks left " + picked(mc) + ", Done " + doneActive(mc)))
                .then(moveTo(() -> chip(mc, mobRow(mc), 0), 10))
                .then(pause(10))
                .then(shoot("ch06_picked"))
                // Picking the mod's again takes it back; then all at once.
                .then(moveTo(() -> chip(mc, secondBlockRow(mc), 1), 10))
                .then(click())
                .then(pause(4))
                .then(check(() -> picked(mc).size() == 1, () -> "picking The mod's again left " + picked(mc)))
                .then(moveTo(() -> EditReview.labelled(choices(mc), label("all_mine")), 10))
                .then(click())
                .then(pause(4))
                .then(check(() -> picked(mc).size() == keepable(mc), () -> "Keep all mine picked " + picked(mc) + ", not the " + keepable(mc) + " it can"))
                .then(moveTo(() -> EditReview.labelled(choices(mc), label("all_mods")), 10))
                .then(click())
                .then(pause(10))
                .then(check(() -> picked(mc).size() == misfitRows(mc).size() && picked(mc).values().stream().allMatch(choice -> choice.toString().equals("MODS")),
                        () -> "Take all the mod's picked " + picked(mc)))
                .then(moveTo(() -> rows(mc).get(0).centre(), 10))
                .then(wheel(-1))
                .then(pause(6))
                .then(shoot("ch07_all_mods"))
                .then(moveTo(() -> button(mc, Component.translatable("gui.cancel").getString()), 10))
                .then(click())
                .then(until(() -> tools(mc) != null, 100))
                .then(pause(20))
                .then(check(() -> tools(mc) != null && entries(mc).size() >= 2, () -> "Cancel didn't go back to Pack tools with nothing sent: " + mc.screen))
                // The gone piece's changes: removed and sent, which reloads.
                .then(moveTo(() -> look(mc, null), 12))
                .then(click())
                .then(until(() -> choices(mc) != null, 100))
                .then(pause(20))
                .then(check(() -> choices(mc) != null && rows(mc).isEmpty() && !doneActive(mc), () -> "the gone piece's choices opened as " + mc.screen))
                .then(moveTo(() -> removeChip(mc), 10))
                .then(click())
                .then(pause(4))
                .then(moveTo(() -> removeChip(mc), 2))
                .then(click())
                .then(pause(4))
                .then(check(() -> picked(mc).isEmpty(), () -> "Remove them twice left " + picked(mc)))
                .then(click())
                .then(pause(10))
                .then(check(() -> picked(mc).size() == 2 && doneActive(mc), () -> "Remove them picked " + picked(mc)))
                .then(shoot("ch08_remove_gone"))
                .then(moveTo(() -> button(mc, Component.translatable("gui.done").getString()), 10))
                .then(click())
                .then(until(() -> tools(mc) != null, 600))
                .then(settle(40, 2400))
                .then(until(() -> tools(mc) != null && entries(mc).stream().noneMatch(entry -> GONE.equals(entry.piece())), 1200))
                .then(check(() -> tools(mc) != null && entries(mc).stream().noneMatch(entry -> GONE.equals(entry.piece())),
                        () -> "the gone piece still needs a look after Done: " + (tools(mc) == null ? mc.screen : entries(mc))))
                .then(pause(20))
                .then(shoot("ch09_after_done"))
                // Back to the mod's own pieces for whatever runs next.
                .then(run(() -> mc.setScreen(null)))
                .then(onServer(mc, server -> leave()))
                .then(command(mc, "reload"))
                .then(settle(40, 2400))
                .then(run(() -> JustEnoughStructures.LOGGER.info("CHOICES done")));
        return d;
    }

    // ------------------------------------------------------------------ the changes, made on the server

    /** Writes changes that don't fit into a folder of their own, and uses it. */
    private static void misfit(MinecraftServer server) {
        StructureTemplate wreck = server.getStructureManager().get(WRECK)
                .orElseThrow(() -> new IllegalStateException(WRECK + " didn't load"));
        List<StructureTemplate.Palette> palettes = ((StructureTemplateAccessor) wreck).justenoughstructures$palettes();
        int palette = Math.min(PALETTE, palettes.size() - 1);
        List<StructureTemplate.StructureBlockInfo> plain = palettes.get(palette).blocks().stream()
                .filter(info -> info.nbt() == null && !info.state().isAir() && info.state() == info.state().getBlock().defaultBlockState()).toList();
        if (plain.size() < 2) {
            throw new IllegalStateException(WRECK + " has " + plain.size() + " plain blocks in palette " + palette);
        }
        StructureTemplate front = server.getStructureManager().get(FRONT).orElseThrow(() -> new IllegalStateException(FRONT + " didn't load"));
        StructureTemplate.StructureBlockInfo frontBlock = ((StructureTemplateAccessor) front).justenoughstructures$palettes().get(0).blocks().stream()
                .filter(info -> info.nbt() == null && !info.state().isAir()).findFirst().orElseThrow(() -> new IllegalStateException(FRONT + " has no plain block"));
        try {
            Path dir = Files.createTempDirectory("jes-choices-scenario");
            Files.writeString(dir.resolve("blocks.json"), "{\"patches\": [" + """
                    {"template": "%1$s", "palette": %2$d, "pos": %3$s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%1$s", "palette": %2$d, "pos": %4$s, "original": {"Name": "minecraft:diamond_block"}, "block": {"Name": "minecraft:glass"}},
                    {"template": "%1$s", "palette": 99, "pos": [0, 0, 0], "original": "void", "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%1$s", "palette": %2$d, "pos": [0, 300, 0], "original": "void", "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%6$s", "palette": 0, "pos": %7$s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%5$s", "palette": 0, "pos": [0, 1, 2], "original": {"Name": "minecraft:stone"}, "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%5$s", "palette": 0, "pos": [1, 1, 2], "original": {"Name": "minecraft:stone"}, "block": {"Name": "minecraft:glass"}}
                    """.formatted(WRECK, palette, pos(plain.get(0).pos()), pos(plain.get(plain.size() - 1).pos()), GONE, FRONT, pos(frontBlock.pos())) + "]}");
            Files.writeString(dir.resolve("mobs.json"), "{\"patches\": [" + """
                    {"template": "%s", "pos": [1, 1, 1], "type": "minecraft:zombie", "at": [1.5, 1.0, 1.5]}
                    """.formatted(WRECK) + "]}");
            LootOverrides.setFolder(dir);
        } catch (IOException e) {
            throw new IllegalStateException("Couldn't write the changes", e);
        }
        reloaded();
    }

    private static void leave() {
        LootOverrides.setFolder(null);
        reloaded();
    }

    private static void reloaded() {
        BlockPatches.reloaded();
        ContainerPatches.reloaded();
        SpawnerPatches.reloaded();
        MobPatches.reloaded();
    }

    private static String pos(BlockPos pos) {
        return "[" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "]";
    }

    // ------------------------------------------------------------------ reading the screens

    private static ChoicesScreen choices(Minecraft mc) {
        return mc.screen instanceof ChoicesScreen s ? s : null;
    }

    private static List<NeedsLook.Entry> entries(Minecraft mc) {
        PackToolsState state = (PackToolsState) Reflect.get(tools(mc), "state");
        return state == null ? List.of() : NeedsLook.structures(state);
    }

    /** The Look button of the entry for this piece, or for a gone piece with {@code piece} null. */
    private static int[] look(Minecraft mc, ResourceLocation piece) {
        List<NeedsLook.Entry> entries = entries(mc);
        String label = Component.translatable("screen.justenoughstructures.tools.look").getString();
        List<EditReview.Spot> looks = EditReview.spots(tools(mc)).stream().filter(spot -> spot.acts() && label.equals(spot.label())).toList();
        for (int i = 0; i < entries.size() && i < looks.size(); i++) {
            boolean gone = entries.get(i).misfits().stream().allMatch(misfit -> misfit.reason() == Misfits.Reason.NO_PIECE);
            if (piece == null ? gone : !gone && entries.get(i).misfits().stream().anyMatch(misfit -> misfit.template().equals(piece))) {
                return looks.get(i).centre();
            }
        }
        throw new IllegalStateException("No Look for " + (piece == null ? "the gone piece" : piece) + " among " + entries + " (" + looks.size() + " drawn)");
    }

    /** The top bar's count of what needs a look, a spot that only acts off the Overview, or null if none's drawn. */
    private static int[] topBarCount(Minecraft mc) {
        if (tools(mc) == null) {
            return null;
        }
        return EditReview.spots(tools(mc)).stream().filter(spot -> !spot.clicks() && spot.acts() && spot.h() == 10 && spot.y() < 40)
                .findFirst().map(EditReview.Spot::centre).orElse(null);
    }

    private static boolean previewShown(Minecraft mc) {
        Object preview = choices(mc) == null ? null : Reflect.get(choices(mc), "preview");
        return preview != null && Reflect.call(preview, "view") != null;
    }

    private static int[] previewMiddle(Minecraft mc) {
        Object preview = Reflect.get(choices(mc), "preview");
        return new int[]{Reflect.getInt(preview, "x") + Reflect.getInt(preview, "width") / 2,
                Reflect.getInt(preview, "y") + Reflect.getInt(preview, "height") / 2};
    }

    private static List<EditReview.Spot> rows(Minecraft mc) {
        return EditReview.rows(choices(mc), ROW);
    }

    @SuppressWarnings("unchecked")
    private static List<Misfits.Misfit> misfitRows(Minecraft mc) {
        return (List<Misfits.Misfit>) Reflect.get(choices(mc), "rows");
    }

    private static int mobRow(Minecraft mc) {
        return indexOf(mc, Misfits.Kind.MOB, 0);
    }

    /** The first and second block changes of the backhalf made against another block, which Mine can keep. */
    private static int firstBlockRow(Minecraft mc) {
        return row(mc, Misfits.Reason.OTHER_BLOCK, 0);
    }

    private static int secondBlockRow(Minecraft mc) {
        return row(mc, Misfits.Reason.OTHER_BLOCK, 1);
    }

    /** The row of the shipwreck's other piece, or -1 where Needs a look doesn't group it with the backhalf. */
    private static int otherPieceRow(Minecraft mc) {
        return misfitRows(mc).stream().map(Misfits.Misfit::template).toList().indexOf(FRONT);
    }

    private static int indexOf(Minecraft mc, Misfits.Kind kind, int nth) {
        return indexOf(mc, misfit -> misfit.kind() == kind, nth);
    }

    private static int row(Minecraft mc, Misfits.Reason reason, int nth) {
        return indexOf(mc, misfit -> misfit.template().equals(WRECK) && misfit.reason() == reason, nth);
    }

    private static int indexOf(Minecraft mc, java.util.function.Predicate<Misfits.Misfit> wanted, int nth) {
        List<Misfits.Misfit> rows = misfitRows(mc);
        int seen = 0;
        for (int i = 0; i < rows.size(); i++) {
            if (wanted.test(rows.get(i)) && seen++ == nth) {
                return i;
            }
        }
        throw new IllegalStateException("No row " + nth + " of that kind in " + rows);
    }

    /** How many rows Mine can be picked for. */
    private static int keepable(Minecraft mc) {
        return (int) misfitRows(mc).stream().filter(misfit -> com.finndog.justenoughstructures.overrides.Choices.canKeep(misfit.reason())).count();
    }

    /** A row's chip: 0 for Mine, 1 for The mod's. */
    private static int[] chip(Minecraft mc, int row, int which) {
        EditReview.Spot spot = rows(mc).get(row);
        List<EditReview.Spot> chips = EditReview.spots(choices(mc)).stream().filter(each -> each.clicks() && spot.holds(each)).toList();
        if (chips.size() != 2) {
            throw new IllegalStateException("Row " + row + " has " + chips.size() + " chips, not Mine and The mod's");
        }
        return chips.get(which).centre();
    }

    /** The gone piece's Remove them: the one chip in the list that acts without a label. */
    private static int[] removeChip(Minecraft mc) {
        return EditReview.spots(choices(mc)).stream().filter(spot -> spot.clicks() && spot.acts() && spot.label() == null).findFirst()
                .map(EditReview.Spot::centre).orElseThrow(() -> new IllegalStateException("No Remove them on the gone piece's choices"));
    }

    @SuppressWarnings("unchecked")
    private static Map<Misfits.Misfit, Object> picked(Minecraft mc) {
        return (Map<Misfits.Misfit, Object>) Reflect.get(choices(mc), "picked");
    }

    private static boolean doneActive(Minecraft mc) {
        Button done = (Button) Reflect.get(choices(mc), "done");
        return done != null && done.active;
    }

    private static String showing(Minecraft mc) {
        return String.valueOf(Reflect.get(choices(mc), "showing"));
    }

    /** One of the three view buttons: before the update, yours, the mod's now. */
    @SuppressWarnings("unchecked")
    private static int[] view(Minecraft mc, int index) {
        Button button = ((Map<Object, Button>) Reflect.get(choices(mc), "viewButtons")).values().stream().toList().get(index);
        return new int[]{button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2};
    }

    private static int[] button(Minecraft mc, String label) {
        return mc.screen.children().stream().filter(child -> child instanceof Button button && button.getMessage().getString().equals(label))
                .map(child -> (Button) child).findFirst().map(button -> new int[]{button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2})
                .orElseThrow(() -> new IllegalStateException("No " + label + " button on " + mc.screen));
    }

    private static String label(String key) {
        return Component.translatable("screen.justenoughstructures.choices." + key).getString();
    }
}
