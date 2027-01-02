package com.finndog.justenoughstructures.gametest.scripted;

import com.mojang.blaze3d.platform.InputConstants;
import static com.finndog.justenoughstructures.gametest.scripted.Director.click;
import static com.finndog.justenoughstructures.gametest.scripted.Director.dragBy;
import static com.finndog.justenoughstructures.gametest.scripted.Director.dragTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.moveTo;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pause;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressBrowserKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.pressKey;
import static com.finndog.justenoughstructures.gametest.scripted.Director.record;
import static com.finndog.justenoughstructures.gametest.scripted.Director.run;
import static com.finndog.justenoughstructures.gametest.scripted.Director.shoot;
import static com.finndog.justenoughstructures.gametest.scripted.Director.type;
import static com.finndog.justenoughstructures.gametest.scripted.Director.until;
import static com.finndog.justenoughstructures.gametest.scripted.Director.wheel;
import static com.finndog.justenoughstructures.gametest.scripted.Screens.browser;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.client.screen.JesScreen;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;

/** Builds the scripted scenario for each autoshot mode. The review, showcase and a few short recordings are defined here. */
public final class Scenarios {
    private static final String CHEST = "minecraft:chests/desert_pyramid";

    private Scenarios() {
    }

    /** Scenarios only some loaders can build, which their test mod adds with {@link #add}. */
    private static final Map<String, Function<Minecraft, Director>> EXTRA = new HashMap<>();

    public static void add(String mode, Function<Minecraft, Director> build) {
        EXTRA.put(mode, build);
    }

    public static Director build(String mode, Minecraft mc) {
        return switch (mode) {
            case "review" -> review(mc);
            case "open" -> open(mc);
            case "showcase" -> showcase(mc);
            case "spin" -> spin(mc);
            case "teleport" -> teleport(mc);
            case "compass" -> CompassScenario.build(mc);
            case "config" -> ConfigScenario.build(mc);
            case "config_link" -> ConfigScenario.link(mc);
            case "config_owner" -> ConfigScenario.owner(mc);
            case "config_msl" -> ConfigScenario.msl(mc);
            case "thumbnails" -> ThumbnailScenario.build(mc);
            case "command_only" -> CommandOnlyScenario.build(mc);
            case "blocks_snapshot" -> BlocksSnapshotScenario.build(mc);
            case "editor" -> EditorScenario.build(mc);
            case "containers" -> ContainerScenario.build(mc);
            case "details" -> DetailsScenario.build(mc);
            case "tabs" -> InfoTabsScenario.build(mc);
            case "lootfixes" -> LootFixesScenario.build(mc);
            case "markers" -> MarkersScenario.build(mc);
            case "favourites" -> FavouritesScenario.build(mc);
            case "notes" -> NotesScenario.build(mc);
            case "names" -> NamesScenario.build(mc);
            case "names_contested" -> NamesContestedScenario.build(mc);
            case "block_tour" -> BlockTourScenario.build(mc);
            case "list_keys" -> ListKeysScenario.build(mc);
            case "list_clicks" -> ListClicksScenario.build(mc);
            case "search_focus" -> SearchFocusScenario.build(mc);
            case "inspect_zoom" -> InspectZoomScenario.build(mc);
            case "json_scroll" -> JsonScrollScenario.build(mc);
            case "mouse_left_alone" -> MouseLeftAloneScenario.build(mc);
            case "fly" -> FlyCameraScenario.build(mc);
            case "faulty_renderer" -> FaultyRendererScenario.build(mc, FaultyRendererScenario.Fault.HALF_VERTEX);
            case "faulty_renderer_error" -> FaultyRendererScenario.build(mc, FaultyRendererScenario.Fault.OUT_OF_STACK);
            case "faulty_renderer_pose" -> FaultyRendererScenario.build(mc, FaultyRendererScenario.Fault.POSES);
            case "faulty_renderer_game_buffers" -> FaultyRendererScenario.build(mc, FaultyRendererScenario.Fault.GAME_BUFFERS);
            case "failed_frame_memory" -> FailedFrameMemoryScenario.build(mc);
            case "faulty_fluid" -> FaultyFluidScenario.build(mc);
            case "faulty_mob_name" -> MobNameScenario.build(mc);
            case "faulty_minecart" -> LeftOutMinecartScenario.build(mc);
            case "spawners" -> SpawnersScenario.build(mc);
            case "back" -> BackScenario.build(mc);
            case "hover_spin" -> SpinScenario.build(mc);
            case "spin_home" -> SpinHomeScenario.build(mc);
            case "spin_home_clip" -> SpinHomeScenario.clip(mc);
            case "tools_greyed" -> ToolsGreyedScenario.build(mc);
            case "tools_search" -> ToolsSearchScenario.build(mc);
            case "hover" -> HoverScenario.build(mc);
            case "marker_clicks" -> MarkerClicksScenario.build(mc);
            case "highlight" -> HighlightScenario.build(mc);
            case "stalls" -> StallScenario.build(mc);
            case "loot_tab" -> LootTabScenario.build(mc);
            case "kinds" -> KindsScenario.build(mc);
            case "pack_tools" -> PackToolsScenario.build(mc);
            case "pack_tools_edits" -> PackToolsEditsScenario.build(mc);
            case "network_paths" -> NetworkPathsScenario.build(mc);
            case "scroll" -> ScrollScenario.build(mc);
            case "update_before" -> UpdateFlowScenario.before(mc);
            case "update_after" -> UpdateFlowScenario.after(mc);
            case "update_after_mods" -> UpdateFlowScenario.afterUseMods(mc);
            case "pack_tour" -> PackTourScenario.build(mc);
            case "emi_once" -> EmiScenario.once(mc);
            case "emi_late" -> EmiScenario.late(mc);
            case "rolls_kept" -> RollsKeptScenario.build(mc);
            case "emi_same" -> EmiScenario.same(mc);
            case "emi_early" -> EmiScenario.early(mc);
            case "emi_quiet" -> EmiScenario.quiet(mc);
            case "emi_first" -> EmiScenario.first(mc);
            case "emi_hold" -> EmiHoldScenario.build(mc);
            case "jei_same" -> JeiIndexScenario.same(mc);
            case "jei_reload" -> JeiIndexScenario.reload(mc);
            case "index_filling" -> IndexFillingScenario.build(mc);
            case "early_mark" -> EarlyMarkScenario.build(mc);
            case "modifier_items" -> ModifierItemsScenario.build(mc);
            case "placed" -> PlacedScenario.build(mc);
            case "ui_clicks" -> UiClicksScenario.build(mc);
            case "edit_screens" -> EditScreensScenario.build(mc);
            case "original_changed" -> OriginalChangedScenario.build(mc);
            case "changes_list" -> ChangesListScenario.build(mc);
            case "choices" -> ChoicesScenario.build(mc);
            case "form_controls" -> FormControlsScenario.build(mc);
            case "structure_editor" -> StructureEditorScenario.build(mc);
            case "structure_files_check" -> StructureFilesCheckScenario.build(mc);
            case "structure_editor_reopen" -> StructureReopenScenario.build(mc);
            case "structure_status" -> StructureStatusScenario.build(mc);
            case "structure_mistakes" -> StructureMistakesScenario.build(mc);
            case "structure_clicks" -> StructureClicksScenario.fields(mc);
            case "structure_around" -> StructureClicksScenario.around(mc);
            //? if ftbquests {
            case "ftb_quests" -> FtbQuestsScenario.build(mc);
            //?}
            //? if cloth_config {
            case "settings_screen" -> SettingsScreenScenario.build(mc);
            //?}
            case "suite" -> suite(mc, System.getProperty("jes.autoshot.suite", "pack_tour,pack_tools"));
            default -> {
                Function<Minecraft, Director> extra = EXTRA.get(mode);
                if (extra == null) {
                    throw new IllegalArgumentException("Unknown autoshot mode " + mode);
                }
                yield extra.apply(mc);
            }
        };
    }

    /**
     * Several scenarios one after another in one game, so a big modpack only has to start once. Each
     * starts with nothing open, and one that fails is logged and left for the next. Before the first,
     * 2 s for the world to settle, as the hand and the light still are. Before the rest at least half
     * a second, and until a resource reload the last check made has finished and its loading screen
     * has gone, 2 s at most.
     */
    private static Director suite(Minecraft mc, String modes) {
        Director d = new Director(mc);
        d.showCursor = false;
        int gap = 40;
        for (String mode : modes.split(",")) {
            String name = mode.trim();
            d.then(Director.run(() -> mc.setScreen(null)))
                    .then(Director.settle(gap, 40))
                    .then(Director.play(name, () -> build(name, mc)));
            gap = 10;
        }
        return d;
    }

    private static boolean idle(Minecraft mc) {
        JesScreen s = browser(mc);
        return s != null && s.idle();
    }

    private static Supplier<int[]> at(Minecraft mc, Function<JesScreen, int[]> where) {
        return () -> where.apply(browser(mc));
    }

    private static Supplier<int[]> offset(Supplier<int[]> base, int dx, int dy) {
        return () -> {
            int[] p = base.get();
            return new int[]{p[0] + dx, p[1] + dy};
        };
    }

    private static void erase(Director d, int count) {
        for (int i = 0; i < count; i++) {
            d.key(InputConstants.KEY_BACKSPACE);
        }
    }

    /** A tour of every part of the screen, one screenshot per state, for reviewing the UI. */
    private static Director review(Minecraft mc) {
        JesScreen.startOn(Ids.parse("village_plains"));
        Director d = new Director(mc);
        Supplier<int[]> viewport = at(mc, JesScreen::viewportCentre);
        d.then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(run(() -> browser(mc).setSpin(false)))
                .then(until(() -> idle(mc), 400))
                .then(moveTo(offset(viewport, 150, 110), 10))
                .then(pause(10))
                .then(shoot("r01_open_village"))
                .then(moveTo(at(mc, s -> s.button("locate")), 10))
                .then(click())
                .then(pause(20))
                .then(shoot("r01b_locate"))
                .then(moveTo(viewport, 10))
                .then(pause(6))
                .then(shoot("r02_hover_block"))
                .then(moveTo(at(mc, s -> s.tab("entities")), 10))
                .then(click())
                .then(pause(4))
                .then(shoot("r03_mobs_tab"))
                .then(moveTo(at(mc, JesScreen::searchBox), 10))
                .then(click())
                .then(type("@mine ruin", 1))
                .then(pause(4))
                .then(shoot("r04_search_mod"))
                .then(run(() -> erase(d, 12)))
                .then(until(FoundIn::ready, 2400))
                .then(type("$diamond", 1))
                .then(pause(4))
                .then(shoot("r05_search_item"))
                .then(run(() -> erase(d, 12)))
                .then(pause(2))
                // The Mobs tab marks mobs, not containers, and the chest's marker is wanted next.
                .then(moveTo(at(mc, s -> s.tab("overview")), 10))
                .then(click())
                .then(moveTo(() -> browser(mc).structureRow(Ids.parse("desert_pyramid")).orElse(new int[]{0, 0}), 12))
                .then(click())
                .then(until(() -> idle(mc), 400))
                .then(moveTo(offset(viewport, 150, 110), 8))
                .then(pause(6))
                .then(shoot("r06_desert_pyramid"))
                .then(moveTo(() -> browser(mc).marker(CHEST).orElseThrow(() -> new IllegalStateException("No marker for " + CHEST)), 10))
                .then(pause(6))
                .then(shoot("r07_marker_hover"))
                .then(click())
                .then(until(() -> browser(mc).containerOpen(), 100))
                .then(moveTo(() -> browser(mc).chestSlotWithItem().orElse(browser(mc).viewportCentre()), 10))
                .then(pause(4))
                .then(shoot("r08_chest_item"))
                .then(click())
                .then(pause(6))
                .then(shoot("r09_found_in"))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(moveTo(at(mc, s -> s.tab("loot")), 10))
                .then(click())
                .then(until(() -> browser(mc).oddsRow(Items.DIAMOND).isPresent(), 100))
                .then(pause(4))
                .then(shoot("r10_loot_tab"))
                .then(moveTo(() -> browser(mc).oddsRow(Items.DIAMOND).orElse(new int[]{0, 0}), 10))
                .then(pause(4))
                .then(shoot("r11_odds_hover"))
                .then(moveTo(at(mc, s -> s.tab("blocks")), 10))
                .then(click())
                .then(moveTo(offset(at(mc, s -> s.tab("overview")), 0, 40), 8))
                .then(pause(4))
                .then(shoot("r12_blocks_tab"))
                .then(moveTo(at(mc, s -> s.tab("overview")), 8))
                .then(click())
                .then(pause(4))
                .then(shoot("r13_info_tab"))
                .then(moveTo(at(mc, s -> s.sliderAt(1f)), 10))
                .then(dragTo(at(mc, s -> s.sliderAt(0.3f)), 12, InputConstants.MOUSE_BUTTON_LEFT))
                .then(pause(8))
                .then(shoot("r14_layers"))
                .then(dragTo(at(mc, s -> s.sliderAt(1f)), 6, InputConstants.MOUSE_BUTTON_LEFT))
                .then(moveTo(viewport, 8))
                .then(wheel(3))
                .then(dragBy(-60, 20, 12))
                .then(pause(6))
                .then(shoot("r15_zoomed"))
                .then(moveTo(() -> browser(mc).structureRow(Ids.parse("ancient_city")).orElse(new int[]{0, 0}), 10))
                .then(click())
                .then(pause(3))
                .then(shoot("r16_generating"))
                .then(until(() -> idle(mc), 600))
                .then(moveTo(offset(viewport, 150, 110), 8))
                .then(pause(6))
                .then(shoot("r17_ancient_city"))
                .then(run(() -> browser(mc).showDetails(true)))
                .then(pause(4))
                .then(shoot("r17b_details"))
                .then(run(() -> browser(mc).showDetails(false)))
                .then(moveTo(at(mc, s -> s.button("maximise")), 10))
                .then(click())
                .then(pause(8))
                .then(moveTo(offset(viewport, 60, 60), 8))
                .then(pause(4))
                .then(shoot("r18_maximised"));
        return d;
    }

    /** Opening the browser and watching a mansion generate and build up. */
    private static Director open(Minecraft mc) {
        // Open and close it once first, so the recording isn't of a cold server.
        JesScreen.startOn(Ids.parse("igloo"));
        Director d = new Director(mc);
        Supplier<int[]> viewport = at(mc, JesScreen::viewportCentre);
        d.then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(until(() -> idle(mc), 400))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(until(() -> browser(mc) == null, 40))
                .then(run(() -> JesScreen.startOn(Ids.parse("mansion"))))
                .then(pause(20))
                .then(record("open"))
                .then(pause(12))
                .then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(run(() -> browser(mc).setSpin(false)))
                .then(moveTo(offset(viewport, 120, -120), 24))
                .then(until(() -> idle(mc), 400))
                .then(pause(12))
                .then(dragBy(-150, 18, 60))
                .then(moveTo(offset(viewport, 170, 150), 16))
                .then(pause(10));
        return d;
    }

    /**
     * Ctrl-click locate on a plains village, in a world where structures generate (superflat makes
     * villages), then a screenshot and a log line of where the player ended up.
     */
    private static Director teleport(Minecraft mc) {
        JesScreen.startOn(Ids.parse("village_plains"));
        Director d = new Director(mc);
        d.then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(until(() -> idle(mc), 400))
                .then(run(() -> JustEnoughStructures.LOGGER.info("Autoshot teleport from {}", mc.player.blockPosition())))
                .then(run(() -> browser(mc).locateAndTeleport()))
                .then(until(() -> browser(mc) == null, 2400))
                .then(pause(60))
                .then(run(() -> {
                    BlockPos at = mc.player.blockPosition();
                    JustEnoughStructures.LOGGER.info("Autoshot teleport to {} standing on {}, feet in {}, head in {}", at,
                            mc.level.getBlockState(at.below()), mc.level.getBlockState(at), mc.level.getBlockState(at.above()));
                }))
                .then(shoot("t01_arrived"));
        return d;
    }

    /** A few seconds of a desert pyramid turning on its own, to check the loot markers keep up with it. */
    private static Director spin(Minecraft mc) {
        JesScreen.startOn(Ids.parse("desert_pyramid"));
        Director d = new Director(mc);
        Supplier<int[]> viewport = at(mc, JesScreen::viewportCentre);
        d.then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(until(() -> idle(mc), 400))
                .then(moveTo(offset(viewport, 150, 130), 2))
                .then(record("spin"))
                .then(pause(100));
        return d;
    }

    /** About ten seconds showing off the main features on a desert pyramid. */
    private static Director showcase(Minecraft mc) {
        JesScreen.startOn(Ids.parse("desert_pyramid"));
        Director d = new Director(mc);
        Supplier<int[]> viewport = at(mc, JesScreen::viewportCentre);
        // Get everything loaded before recording, so it opens on a finished preview.
        d.then(pressBrowserKey())
                .then(until(() -> browser(mc) != null, 40))
                .then(run(() -> browser(mc).setSpin(false)))
                .then(until(() -> idle(mc), 400))
                .then(until(FoundIn::ready, 2400))
                .then(moveTo(offset(viewport, 90, 70), 2))
                .then(pause(10))
                .then(record("showcase"))
                .then(pause(4))
                .then(moveTo(viewport, 14))
                .then(dragBy(110, -10, 24))
                .then(moveTo(at(mc, s -> s.sliderAt(1f)), 14))
                .then(dragTo(at(mc, s -> s.sliderAt(0.5f)), 18, InputConstants.MOUSE_BUTTON_LEFT))
                .then(pause(6))
                .then(moveTo(() -> browser(mc).marker(CHEST).orElse(browser(mc).viewportCentre()), 14))
                .then(pause(4))
                .then(click())
                .then(pause(12))
                .then(moveTo(at(mc, s -> s.button("reroll_loot")), 12))
                .then(click())
                .then(pause(12))
                .then(pressKey(InputConstants.KEY_ESCAPE))
                .then(moveTo(at(mc, s -> s.tab("loot")), 14))
                .then(click())
                .then(pause(6))
                .then(moveTo(() -> browser(mc).oddsRow(Items.DIAMOND).orElse(new int[]{0, 0}), 16))
                .then(pause(4))
                .then(click())
                .then(pause(14));
        return d;
    }
}
