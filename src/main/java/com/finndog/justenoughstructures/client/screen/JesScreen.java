package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.catalog.Availability;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.Captures;
import com.finndog.justenoughstructures.client.ClientIndex;
import com.finndog.justenoughstructures.client.PackToolsRequests;
import com.finndog.justenoughstructures.client.FoundIn;
import com.finndog.justenoughstructures.client.ClientState;
import com.finndog.justenoughstructures.client.CompassLink;
import com.finndog.justenoughstructures.client.ConfigScreens;
import com.finndog.justenoughstructures.client.Thumbnails;
import com.finndog.justenoughstructures.client.render.Highlight;
import com.finndog.justenoughstructures.client.render.SnapshotView;
import com.finndog.justenoughstructures.client.render.StructureViewport;
import com.finndog.justenoughstructures.network.CaptureCodecs;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.InputConstants;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
//? if >=26.1 {
/*import net.minecraft.nbt.NbtOps;
*///?}

/** The structure browser: a list on the left, the 3D preview in the middle and details on the right. */
public class JesScreen extends BackdropScreen implements Nav.Page {
    private static final int PAD = 6;
    /** Where the panels start, below the Back and Forward bar. */
    private static final int TOP = NavBar.TOP;
    /** The settings button on the mod's row, and the gap after it, which the row's band gives up while it shows. */
    private static final int CONFIG_ROOM = ArrowButton.SIZE + 2;
    /** How far the details panel sits down to make room for its tabs, as JEI's recipe panel does. */
    private static final int TABS = 21;
    private static final ItemStack MARKERS_ICON = new ItemStack(Items.CHEST);
    private static final ItemStack MOB_MARKERS_ICON = new ItemStack(Items.SPAWNER);
    private static final ItemStack GROUND_ICON = new ItemStack(Items.GRASS_BLOCK);
    // The eye of ender, as the game's game mode switcher shows spectator mode.
    private static final ItemStack FLY_ICON = new ItemStack(Items.ENDER_EYE);
    /** Room left of the layer slider for the dark end that holds its icon. */
    private static final int LAYERS_ICON_ROOM = 14;
    private static final ResourceLocation MAXIMISE_ICON = JustEnoughStructures.id("textures/gui/maximise.png");
    private static final ResourceLocation RESTORE_ICON = JustEnoughStructures.id("textures/gui/restore.png");
    /** How long a locate that found nothing stays in the header. */
    private static final long LOCATE_FAILURE_MILLIS = 8000;
    // One frame of the recovery compass. The item itself spins forever when there's no death point.
    private static final ResourceLocation LOCATE_ICON = Ids.parse("textures/item/recovery_compass_20.png");
    private static ResourceLocation lastSelected;
    /** A loot table to pick in the Loot tab of the structure this browser starts on, or null. */
    private String startTable;
    /** A search this browser starts with, on the first structure it finds, or null. */
    private String startSearch;
    /** Whether this browser starts on the first structure its search finds, rather than the last one selected. */
    private boolean startOnFirstFound;

    private final Screen parent;
    private final StructureList list = new StructureList();
    private final StructureViewport viewport = new StructureViewport();
    private final ThumbnailQueue thumbnails = new ThumbnailQueue();
    private InfoPanel info;

    private EditBox search;
    private Button rerollButton;
    private IconButton markersButton;
    private IconButton groundButton;
    private IconButton resetButton;
    private IconButton flyButton;
    /** Whether the fly button's label was last set for flying. */
    private boolean flyLabelFor;
    /** Fly speed in steps of double from the usual, -2 (a quarter) to 3 (eight times), kept for the session. */
    private static int flySpeedStep;
    /** The wheel turned towards the next speed step, for wheels that turn in small amounts. */
    private double flyScroll;
    /** Until when the fly speed shows over the preview after it changes. */
    private long flySpeedUntil;
    /** Mouse buttons pressed while flying, one bit each: their releases are fly mode's too. */
    private int flyPresses;
    /** Set while opening what's at the crosshair, which needs no turning to. */
    private boolean fromCrosshair;
    private IconButton maximiseButton;
    private IconButton locateButton;
    private IconButton compassButton;
    private Boolean compassPointing;
    /** On the mod's row, just inside its right arrow: the settings of the mod that row names. */
    private ArrowButton configButton;
    /** The structure the settings button was last set up for, and the mod whose settings it opens, or null for none. */
    private StructureCatalog.Entry configFor;
    private String configMod;
    private LayerSlider slider;
    private Button chestReroll;
    private Button chestPrev;
    private Button chestNext;
    private Button chestClose;

    private List<StructureCatalog.Entry> catalog;
    private String catalogError;
    private StructureCatalog.Entry selected;
    private long seed;
    private CaptureResult result;
    private SnapshotView view;
    private ChestPopup popup;
    /**
     * A spawner's, mob's or block's popup, beside the preview, or null. A block's is from the Blocks
     * tab, for a kind of block the structure has only a few of. Opening one closes {@link #popup}.
     */
    private SidePopup sidePopup;
    private FoundInPopup foundIn;
    /** The player's personal notes on a structure, open over the browser, or null. */
    private NotesPopup notes;
    private String pendingTable;
    /** On Back or Forward, the camera to restore once that structure arrives, instead of fitting it to the view. */
    private StructureViewport.Camera pendingCamera;
    /** On Back or Forward, a popup to reopen once that structure arrives. */
    private Popup pendingPopup;
    /**
     * Picking something in the preview for Pack tools to change. For a chest, markers show and a
     * chest's popup offers Change; for a spawner, every spawner is ringed.
     */
    private Picking picking = Picking.NONE;
    private Button toolsButton;
    /** Joined to the end of {@link #toolsButton}: opens the structure in one of Pack tools' tabs. */
    private Button toolsArrow;
    /** The list that opens under {@link #toolsArrow}, or null. */
    private ToolsMenu toolsMenu;
    /** Where the Cancel button on the picking strip was last drawn. */
    private int[] pickCancel;
    private final NavBar navBar = new NavBar(this);
    /** The blocks the details panel's hovered row is about, tinted in the preview, and what they were found for. */
    private Highlight highlight;
    private String highlightKey;
    private StructureSnapshot highlightFor;
    private int highlightLeftOut;

    private Component locateText;
    private boolean locateFound;
    private boolean locating;
    private int locateAccess;
    private int seenReloads = ClientRequests.reloads();
    private int seenIndex = FoundIn.changes();
    private int seenStructureChanges = ClientRequests.structureChanges();
    private int captureRequest;
    private CompletableFuture<CaptureCodecs.CaptureReply> capturing;
    /** The camera before the popup's arrows turned it to a container, to go back to when the popup closes. */
    private StructureViewport.Camera tourFrom;
    /** The layers showing when the popup's arrows first turned the camera, to put back when it closes, or -1. */
    private int tourSlice = -1;
    /** Set when the preview changed size while a popup had the camera, so closing it fits the structure to the new size. */
    private boolean refitAfterTour;
    /** How far from a container the arrows bring the camera, the same for every one. */
    private static final float TOUR_DISTANCE = 10f;
    /** Zoom the player set while a popup had the camera, kept for the next one the arrows go to; 0 for none. */
    private float tourZoom;
    /** Set when the preview was dropped because another screen opened over this one. */
    private boolean dropped;
    /** The marker kind, and whether markers are secret, that the markers button's label was last built for. */
    private String markersFor;
    private long locateUntil = Long.MAX_VALUE;
    private int searchY;
    private int lastViewW;
    private int lastViewH;
    private boolean sides;
    private long lastFrame = System.nanoTime();

    private int listX, listY, listW, listH;
    private int centreX, centreW;
    private int viewX, viewY, viewW, viewH;
    private int infoX, infoW;

    private boolean pressedInViewport;
    private boolean dragged;
    /** The scroll bar being dragged, until the button is released. */
    private HeldBar heldBar;
    private final List<Marker> markerRects = new ArrayList<>();
    /** Positions given a separate marker (highlighted, or shown in a popup), as last drawn. */
    private final List<BlockPos> loneMarkers = new ArrayList<>();

    /** What the player is picking in the preview for Pack tools, if anything. */
    enum Picking {
        NONE, CHEST, SPAWNER
    }

    /**
     * What markers mark, depending on what the player is doing: mobs and spawners on the Mobs tab,
     * with a spawner, mob or block popup open, or while picking a spawner; containers otherwise.
     */
    private enum MarkerKind { CONTAINERS, MOBS }

    /** Something a marker stands for, and where: a container, a spawner, or a mob the structure places. */
    private record Spot(BlockPos pos, Object what) {
    }

    /**
     * A marker on screen, at an exact (not pixel-rounded) position so it keeps up with the preview
     * as it turns. Things close together share one marker, so {@code spots} can hold several.
     */
    private record Marker(float x, float y, int size, List<Spot> spots) {
        List<StructureSnapshot.Container> containers() {
            List<StructureSnapshot.Container> out = new ArrayList<>();
            spots.forEach(spot -> {
                if (spot.what() instanceof StructureSnapshot.Container c) {
                    out.add(c);
                }
            });
            return out;
        }

        /** The first container it stands for, or null. */
        StructureSnapshot.Container container() {
            return first(StructureSnapshot.Container.class);
        }

        StructureSnapshot.Spawner spawner() {
            return first(StructureSnapshot.Spawner.class);
        }

        Entity mob() {
            return first(Entity.class);
        }

        private <T> T first(Class<T> type) {
            for (Spot spot : spots) {
                if (type.isInstance(spot.what())) {
                    return type.cast(spot.what());
                }
            }
            return null;
        }

        boolean marks(BlockPos pos) {
            return spots.stream().anyMatch(spot -> spot.pos().equals(pos));
        }

        boolean marks(Entity mob) {
            return spots.stream().anyMatch(spot -> spot.what() == mob);
        }

        /** The mobs it stands for. */
        List<Entity> mobs() {
            List<Entity> out = new ArrayList<>();
            spots.forEach(spot -> {
                if (spot.what() instanceof Entity mob) {
                    out.add(mob);
                }
            });
            return out;
        }

        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
        }
    }

    public JesScreen() {
        this(null);
    }

    /** Closing the browser goes back to {@code parent}, or to the game if it's null. */
    public JesScreen(Screen parent) {
        super(Component.translatable("screen.justenoughstructures.title"));
        this.parent = parent;
        ClientState.load();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // ------------------------------------------------------------------ setup

    @Override
    protected void init() {
        if (info == null) {
            info = new InfoPanel(font, new InfoPanel.Host() {
                @Override
                public void selectTable(String table) {
                    JesScreen.this.selectTable(table);
                }

                @Override
                public void openContainer(StructureSnapshot.Container container, boolean group) {
                    JesScreen.this.openContainer(container, group);
                }

                @Override
                public void openFoundIn(ItemStack stack) {
                    JesScreen.this.openFoundIn(stack);
                }

                @Override
                public void openTable(String table) {
                    JesScreen.this.openTable(table);
                }

                @Override
                public void openSpawner(StructureSnapshot.Spawner spawner, boolean group) {
                    openSpawnerPopup(spawner, group);
                }

                @Override
                public void openMobs(String type) {
                    JesScreen.this.openMobs(type);
                }

                @Override
                public void openBlocks(Block block) {
                    JesScreen.this.openBlocks(block);
                }

                @Override
                public void beforeMove() {
                    Nav.remember();
                }

                @Override
                public void editNotes(ResourceLocation id) {
                    openNotes(id);
                }

                @Override
                public void openSettings(String mod) {
                    JesScreen.this.openSettings(mod);
                }
            });
        }
        // Side panels need room; below that, or when maximised, the preview takes the whole width.
        sides = !ClientState.maximised && width >= 330;
        // Up to a set width each, a little wider on very big screens so their text isn't a thin column.
        // Given the room, the details are as wide as a popup, which then sits over them, beside the preview.
        int leftW = sides ? clamp(width / 4, 118, Math.max(175, width / 7)) : 0;
        int rightW = sides ? clamp(width >= 560 ? Math.max(width / 4, ChestPopup.WIDTH + 12) : width / 4, 138, Math.max(200, width / 6)) : 0;
        listX = PAD;
        listW = leftW;
        centreX = sides ? listX + leftW + PAD : PAD;
        infoW = rightW;
        infoX = width - PAD - infoW;
        centreW = sides ? infoX - PAD - centreX : width - PAD * 2;

        String query = search == null ? "" : search.getValue();
        if (search == null && startSearch != null) {
            query = startSearch;
            startSearch = null;
            startOnFirstFound = true;
            list.setQuery(query);
        }
        // At the bottom of the list, as JEI has it: a black box, the text drawn without a border.
        searchY = height - PAD - 6 - 20;
        search = new EditBox(font, listX + 10, searchY + 6, Math.max(10, listW - 24), 12, Component.translatable("screen.justenoughstructures.search"));
        search.setBordered(false);
        search.setHint(Component.translatable(listW >= 150 ? "screen.justenoughstructures.search_hint" : "screen.justenoughstructures.search_hint_short")
                .withStyle(ChatFormatting.DARK_GRAY));
        search.setValue(query);
        search.setResponder(value -> {
            list.setQuery(value);
            updateSearchHelp();
        });
        updateSearchHelp();
        search.visible = sides;
        addRenderableWidget(search);
        listY = TOP + 6;
        listH = searchY - 4 - listY;
        list.layout(listX + 6, listY, listW - 12, listH);

        // Two title rows: previous/next mod around the mod's name, and previous/next structure around the structure's name.
        addRenderableWidget(new ArrowButton(centreX + 6, TOP + 4, true,
                Component.translatable("screen.justenoughstructures.previous_mod"), b -> step(-1, true)));
        addRenderableWidget(new ArrowButton(centreX + centreW - 19, TOP + 4, false,
                Component.translatable("screen.justenoughstructures.next_mod"), b -> step(1, true)));
        addRenderableWidget(new ArrowButton(centreX + 6, TOP + 19, true,
                Component.translatable("screen.justenoughstructures.previous_structure"), b -> step(-1, false)));
        addRenderableWidget(new ArrowButton(centreX + centreW - 19, TOP + 19, false,
                Component.translatable("screen.justenoughstructures.next_structure"), b -> step(1, false)));
        // The settings of the mod the top row names, just inside its right arrow. The row's band gives
        // up the room while it shows.
        configButton = addRenderableWidget(new ArrowButton(centreX + centreW - 19 - CONFIG_ROOM, TOP + 4, Icons.SETTINGS,
                Component.empty(), b -> openSettings(configMod)));
        configFor = null;
        updateConfigButton();

        viewX = centreX + 6;
        viewY = TOP + 35;
        int toolbarY = height - PAD - 26;
        viewW = centreW - 12;
        // When the buttons leave the layer slider too little room for its label, the slider gets a
        // separate row under them, as wide as the preview, instead of spilling past the panel's edge.
        // "New layout" shrinks to just its die when that keeps the slider beside the buttons, or when
        // the row is too narrow for its label.
        Component rerollLabel = Component.translatable("screen.justenoughstructures.reroll");
        int rerollWide = LabelledIconButton.widthFor(font, rerollLabel, Icons.LARGE);
        int others = 22 + 22 + 22 + 24;
        int sliderRoom = LayerSlider.LABEL_WIDTH + LAYERS_ICON_ROOM;
        boolean sliderRow = viewW - (22 + others) < sliderRoom;
        boolean roomy = sliderRow ? viewW >= rerollWide + 2 + others - 4 : viewW - (rerollWide + 2 + others) >= sliderRoom;
        int buttonsY = sliderRow ? toolbarY - 22 : toolbarY;
        viewH = buttonsY - 4 - viewY;
        if (viewW != lastViewW || viewH != lastViewH) {
            // A bigger or smaller preview (maximised, or the window resized) gets zoomed to fit again,
            // though not while a popup has it turned to a container or spawner: that waits until it closes.
            if (tourFrom == null) {
                viewport.refit();
            } else {
                refitAfterTour = true;
            }
            lastViewW = viewW;
            lastViewH = viewH;
        }

        // Over the preview's top right corner, like a 3D viewer's controls.
        int overlayRight = viewX + viewW - 2;
        maximiseButton = addRenderableWidget(new IconButton(overlayRight - 20, viewY + 2, ClientState.maximised ? RESTORE_ICON : MAXIMISE_ICON,
                Component.translatable(ClientState.maximised ? "screen.justenoughstructures.restore" : "screen.justenoughstructures.maximise"), b -> {
            ClientState.maximised = !ClientState.maximised;
            ClientState.save();
            rebuildWidgets();
        }));
        locateButton = addRenderableWidget(IconButton.itemTexture(overlayRight - 42, viewY + 2, LOCATE_ICON, Component.empty(),
                b -> locate(hasControlDown() && ClientRequests.canTeleport())));
        locateAccess = -1;
        updateLocateButton();
        // With a structure compass mod installed, this hands the structure to the player's compass.
        CompassLink compass = CompassLink.get();
        compassButton = compass == null ? null : addRenderableWidget(IconButton.itemTexture(overlayRight - 64, viewY + 2, compass.icon(),
                Component.empty(), b -> {
            if (hasControlDown() && ClientRequests.canPointCompass()) {
                pointCompass();
            } else {
                openInCompass();
            }
        }));
        compassPointing = null;
        updateCompassButton();

        int bx = viewX;
        int rerollW = roomy ? rerollWide : 20;
        rerollButton = addRenderableWidget(new LabelledIconButton(bx, buttonsY, rerollW, 20, Icons.DIE, Icons.LARGE, rerollLabel, b -> reroll()));
        // Its tooltip shows the shortcut, plus the button's name when only the die shows.
        Component shortcut = Component.translatable("screen.justenoughstructures.reroll_tooltip");
        rerollButton.setTooltip(Tooltip.create(roomy ? shortcut : rerollLabel.copy().append("\n").append(shortcut)));
        bx += rerollW + 2;
        resetButton = addRenderableWidget(new IconButton(bx, buttonsY, Icons.HOUSE,
                Component.translatable("screen.justenoughstructures.reset"), b -> {
            stopFlying(true);
            viewport.resetCamera();
        }));
        bx += 22;
        flyButton = addRenderableWidget(new IconButton(bx, buttonsY, () -> FLY_ICON, viewport::flying, flyLabel(), b -> toggleFlying()));
        flyLabelFor = viewport.flying();
        bx += 22;
        markersButton = addRenderableWidget(new IconButton(bx, buttonsY, () -> markerKind() == MarkerKind.MOBS ? MOB_MARKERS_ICON : MARKERS_ICON,
                () -> ClientState.markers && !markersSecret(), markersLabel(), b -> {
            ClientState.markers = !ClientState.markers;
            ClientState.save();
            markersButton.setLabel(markersLabel());
        }));
        markersFor = markersSecret() + "|" + markerKind();
        markersButton.active = !markersSecret();
        bx += 22;
        groundButton = addRenderableWidget(new IconButton(bx, buttonsY, () -> GROUND_ICON, () -> ClientState.ground, groundLabel(), b -> {
            ClientState.ground = !ClientState.ground;
            ClientState.save();
            groundButton.setLabel(groundLabel());
            updateGround();
        }));
        bx += 24;
        // Its label is just the numbers, beside the layers icon drawn to its left.
        int sliderX = (sliderRow ? viewX : bx) + LAYERS_ICON_ROOM;
        slider = addRenderableWidget(new LayerSlider(sliderX, toolbarY, viewX + viewW - sliderX, 20, shown -> {
            if (view != null) {
                view.setSliceY(shown);
            }
        }));
        slider.setTooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.layers_tooltip")));
        updateSlider();

        // The details panel starts lower, so its tabs can sit on top of it the way JEI's do.
        info.layout(infoX + 6, TOP + TABS + 6, infoW - 12, height - TOP - PAD - TABS - 12, infoX + 2, TOP);
        // Pack tools, for those who can use it, at the end of the row of tabs.
        int toolsX = infoX + 2 + InfoPanel.Tab.values().length * 24 + 4;
        int toolsW = infoX + infoW - 2 - toolsX;
        int toolsMainW = Math.max(20, toolsW - ToolsArrow.WIDTH);
        toolsButton = addRenderableWidget(new ToolsButton(toolsX, TOP + 1, toolsMainW, b -> openTools(PackToolsScreen.Section.OVERVIEW, null)));
        toolsArrow = addRenderableWidget(new ToolsArrow(toolsX + toolsMainW, TOP + 1, b -> openToolsMenu()));
        // Its buttons went with the rest of the widgets.
        toolsMenu = null;
        updateToolsButton();

        chestReroll = addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.reroll_loot"), b -> rerollLoot())
                .bounds(0, 0, 70, 20).build());
        chestPrev = addRenderableWidget(stepButton(Icons.STEP_LEFT, "popup_previous", -1));
        chestNext = addRenderableWidget(stepButton(Icons.STEP_RIGHT, "popup_next", 1));
        chestClose = addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> closePopup())
                .bounds(0, 0, 44, 20).build());
        if (popup != null) {
            placePopup();
        }
        if (foundIn != null) {
            foundIn.place(width, height);
        }
        if (notes != null) {
            addNotesWidgets();
        }
        if (side() != null) {
            side().placeAt(besideX(SidePopup.WIDTH), height, font);
        }
        layoutPopupButtons();

        // Which tables have edits, so they can be marked. Asked each time the browser shows, such as after the editor.
        PackToolsRequests.requestOverrides();
        if (dropped && catalog != null && selected != null) {
            dropped = false;
            refetch();
        }
        if (catalog == null && catalogError == null) {
            if (!ClientRequests.serverSupported()) {
                catalogError = ClientRequests.serverOnOtherVersion() ? "screen.justenoughstructures.other_version" : "screen.justenoughstructures.no_server";
            } else {
                ClientRequests.catalog().thenAccept(this::onCatalog);
                // Start the loot index early so item search is usually ready by the time it's wanted.
                // The index can take minutes, so the callback finds whichever browser is open then
                // instead of holding on to this one after it's closed.
                ClientIndex.index().thenAccept(built -> {
                    if (Minecraft.getInstance().screen instanceof JesScreen open) {
                        open.list.refresh();
                    }
                });
            }
        }
    }

    private void updateToolsButton() {
        if (toolsButton != null) {
            boolean shown = sides && PackToolsRequests.showsPackTools() && toolsButton.getWidth() >= 20;
            toolsButton.visible = shown;
            toolsArrow.visible = shown;
            toolsArrow.active = selected != null;
            if (!shown || selected == null) {
                closeToolsMenu();
            }
        }
    }

    /** Opens Pack tools on a section, and on something in it if given. Ends any picking in progress. */
    void openTools(PackToolsScreen.Section section, Object selection) {
        openTools(section, selection, null);
    }

    /** The same, for a structure whose tables, chests and spawners its tabs then offer. */
    private void openTools(PackToolsScreen.Section section, Object selection, ToolsFocus focus) {
        Nav.remember();
        picking = Picking.NONE;
        minecraft.setScreen(new PackToolsScreen(this, section, selection, focus));
    }

    /** Opens the list of Pack tools' tabs that can show this structure. Its button is off while there's none. */
    private void openToolsMenu() {
        closePopup();
        foundIn = null;
        ToolsFocus focus = toolsFocus();
        toolsMenu = new ToolsMenu(font, focus.sections(), toolsArrow.getX() + toolsArrow.getWidth(), toolsArrow.getY() + toolsArrow.getHeight(), section -> {
            closeToolsMenu();
            String table = info.selectedTable();
            openTools(section, switch (section) {
                case STRUCTURES -> focus.structure();
                case LOOT -> table == null ? null : ResourceLocation.tryParse(table);
                default -> null;
            }, focus);
        });
        toolsMenu.entries.forEach(this::addWidget);
    }

    private void closeToolsMenu() {
        if (toolsMenu == null) {
            return;
        }
        if (toolsMenu.entries.contains(getFocused())) {
            setFocused(toolsArrow);
        }
        toolsMenu.entries.forEach(this::removeWidget);
        toolsMenu = null;
    }

    /**
     * What Pack tools can change of this structure, as far as it's known yet: the tables of this layout
     * and, once the loot index is here, of every layout, and this layout's chests and spawners that are
     * in templates. A template used several times counts once, as a change to it changes them all.
     */
    private ToolsFocus toolsFocus() {
        Set<ResourceLocation> tables = new HashSet<>();
        Map<Object, ToolsChests.ChestRef> chests = new LinkedHashMap<>();
        Map<Object, ToolsSpawners.SpawnerRef> spawners = new LinkedHashMap<>();
        Set<ResourceLocation> indexed = FoundIn.tablesIn(selected.id());
        if (indexed != null) {
            tables.addAll(indexed);
        }
        if (result != null && result.succeeded()) {
            for (StructureSnapshot.Container c : result.snapshot().containers()) {
                ResourceLocation table = c.lootTable() == null ? null : ResourceLocation.tryParse(c.lootTable());
                if (table == null) {
                    continue;
                }
                tables.add(table);
                if (c.source() != null) {
                    chests.computeIfAbsent(c.source(), s -> ToolsChests.ChestRef.of(selected.id(), seed, c, containerTitle(c), containerSize(c)));
                }
            }
            for (StructureSnapshot.Spawner spawner : result.snapshot().spawners()) {
                if (spawner.source() != null) {
                    spawners.computeIfAbsent(spawner.source(), s -> spawnerRef(spawner));
                }
            }
        }
        return new ToolsFocus(selected.id(), Set.copyOf(tables), List.copyOf(chests.values()), List.copyOf(spawners.values()));
    }

    @Override
    public void tick() {
        super.tick();
        //? if <1.21 {
        search.tick();
        //?}
        if (notes != null) {
            //? if <1.21 {
            notes.box.tick();
            //?}
        }
        updateToolsButton();
        updateLocateButton();
        updateMarkersButton();
        updateCompassButton();
        updateConfigButton();
        // Checked here as well as each frame, as a window can lose the focus and get it back between frames.
        if (viewport.flying() && !FlyInput.windowActive()) {
            stopFlying(false);
        }
        updateFlyButton();
        // The search looks through loot too, so it's run again whenever the loot index changes.
        if (FoundIn.changes() != seenIndex) {
            seenIndex = FoundIn.changes();
            list.refresh();
        }
        // After a /reload the structure may have changed, like a container pointed at another table, so it's generated again.
        if (ClientRequests.reloads() != seenReloads) {
            seenReloads = ClientRequests.reloads();
            PackToolsRequests.requestOverrides();
            if (selected != null) {
                select(selected, seed);
            }
        }
        // Structures hidden, shown or changed by Pack tools or a /reload.
        if (ClientRequests.structureChanges() != seenStructureChanges && catalog != null) {
            seenStructureChanges = ClientRequests.structureChanges();
            ClientRequests.catalog().thenAccept(entries -> {
                if (minecraft != null && minecraft.screen == this) {
                    onNewCatalog(entries);
                }
            });
        }
    }

    /**
     * Replaces the list after structures were hidden, shown or changed. The current structure stays
     * unless it's gone, and is generated again if what players see of it changed, like its loot
     * becoming secret.
     */
    private void onNewCatalog(List<StructureCatalog.Entry> entries) {
        List<StructureCatalog.Entry> before = catalog;
        catalog = entries;
        list.setEntries(entries);
        StructureCatalog.Entry now = selected == null ? null : find(selected.id());
        if (now == null) {
            // Gone, like a structure just hidden: select the next one that's still listed.
            StructureCatalog.Entry next = null;
            int at = before == null || selected == null ? -1 : before.indexOf(selected);
            for (int i = at + 1; at >= 0 && i < before.size() && next == null; i++) {
                next = find(before.get(i).id());
            }
            if (next == null && !entries.isEmpty()) {
                next = entries.get(0);
            }
            if (next != null) {
                select(next, defaultSeed(next.id()));
            }
            return;
        }
        boolean changed = !now.info().equals(selected.info());
        if (changed) {
            selected = null;
            select(now, seed);
        } else {
            selected = now;
            info.updateEntry(now);
        }
    }

    /**
     * Greys out locate for players the server doesn't let use it, and only mentions Ctrl-click to
     * those who can teleport. Checked every tick, as the server's settings arrive after the screen
     * opens and a player can be opped while it's open.
     */
    private void updateLocateButton() {
        int access = !ClientRequests.canLocate() ? 0 : ClientRequests.canTeleport() ? 2 : 1;
        if (access != locateAccess) {
            locateAccess = access;
            Component label = Component.translatable("screen.justenoughstructures.locate");
            String extra = access == 0 ? "locate_no_permission" : access == 2 ? "locate_teleport_hint" : null;
            if (extra != null) {
                label = label.copy().append("\n").append(Component.translatable("screen.justenoughstructures." + extra)
                        .withStyle(ChatFormatting.GRAY));
            }
            locateButton.setLabel(label);
        }
        locateButton.active = access > 0 && !locating;
        // Only offered to players allowed to locate. The compass button moves up to take its place.
        locateButton.visible = access > 0;
        if (compassButton != null) {
            compassButton.setX((locateButton.visible ? locateButton.getX() : maximiseButton.getX()) - 22);
        }
    }

    private void onCatalog(List<StructureCatalog.Entry> entries) {
        catalog = entries;
        list.setEntries(entries);
        StructureCatalog.Entry start = entries.stream().filter(e -> e.id().equals(lastSelected)).findFirst()
                .orElse(entries.isEmpty() ? null : entries.get(0));
        if (startOnFirstFound) {
            startOnFirstFound = false;
            start = list.firstShown().orElse(start);
        }
        String table = start != null && start.id().equals(lastSelected) ? startTable : null;
        startTable = null;
        if (start != null) {
            select(start, defaultSeed(start.id()));
        }
        if (table != null) {
            // Picked once the structure arrives, as a Found in list's row does.
            info.setTab(InfoPanel.Tab.LOOT);
            pendingTable = table;
        }
    }

    private static long defaultSeed(ResourceLocation id) {
        return StructureCapture.defaultSeed(id);
    }

    // ------------------------------------------------------------------ selection

    /** Selects a structure by id, for /jes open. Also a test hook for the scripted scenarios. */
    public boolean select(ResourceLocation id) {
        if (catalog == null) {
            return false;
        }
        for (StructureCatalog.Entry entry : catalog) {
            if (entry.id().equals(id)) {
                if (entry != selected) {
                    Nav.remember();
                }
                select(entry, defaultSeed(id));
                return true;
            }
        }
        return false;
    }

    private StructureCatalog.Entry find(ResourceLocation id) {
        if (catalog != null) {
            for (StructureCatalog.Entry entry : catalog) {
                if (entry.id().equals(id)) {
                    return entry;
                }
            }
        }
        return null;
    }

    private void select(StructureCatalog.Entry entry, long newSeed) {
        if (selected != entry) {
            locateText = null;
            locateUntil = Long.MAX_VALUE;
        }
        selected = entry;
        lastSelected = entry.id();
        seed = newSeed;
        pendingCamera = null;
        pendingTable = null;
        pendingPopup = null;
        list.setSelected(entry.id());
        list.revealSelected();
        info.setEntry(entry);
        closePopup();
        result = null;
        view = null;
        viewport.setView(null);
        updateSlider();
        requestCapture(entry.id(), newSeed);
    }

    /**
     * Asks again for the structure on show, after another screen was opened over this one and it
     * was let go. The server still has it, so it's quick, and the open chest and picked table stay.
     */
    private void refetch() {
        if (info.selectedTable() != null) {
            pendingTable = info.selectedTable();
        }
        requestCapture(selected.id(), seed);
    }

    /**
     * Only the newest request counts: an older one for the same structure can come back after it,
     * skipped by the server because this one replaced it. The older one is cancelled so it isn't
     * unpacked when it arrives. A big structure takes a while to lay out, so that's done off the
     * render thread.
     */
    private void requestCapture(ResourceLocation id, long wanted) {
        int request = ++captureRequest;
        if (capturing != null) {
            capturing.cancel(false);
        }
        capturing = Captures.capture(id, wanted, true);
        capturing.thenApplyAsync(reply -> request == captureRequest && reply.id().equals(id) ? Prepared.of(reply.result()) : null,
                        Util.backgroundExecutor())
                .whenCompleteAsync((prepared, error) -> {
                    if (request != captureRequest || selected == null || !selected.id().equals(id) || seed != wanted) {
                        return;
                    }
                    if (error != null) {
                        // Show an error instead of "Generating" forever.
                        JesLog.debug("Couldn't show {}", id, error);
                        onCaptured(CaptureResult.failure(Component.translatable("screen.justenoughstructures.unreadable"), List.of(), 0), null);
                    } else if (prepared != null) {
                        onCaptured(prepared.result(), prepared.view());
                    }
                }, Minecraft.getInstance());
    }

    /** A capture with its preview laid out, when it worked. */
    private record Prepared(CaptureResult result, SnapshotView view) {
        static Prepared of(CaptureResult result) {
            if (!result.succeeded()) {
                return new Prepared(result, null);
            }
            StructureSnapshot snapshot = result.snapshot();
            // The containers' icons look their blocks up by position, which needs a lookup built first.
            if (snapshot.containers().stream().anyMatch(c -> !c.entity())) {
                snapshot.prepareLookup();
            }
            return new Prepared(result, new SnapshotView(snapshot));
        }
    }

    private void onCaptured(CaptureResult captured, SnapshotView prepared) {
        if (minecraft == null || minecraft.screen != this) {
            // Arrived after another screen was opened over this one: it's asked for again on coming back.
            dropped = true;
            return;
        }
        result = captured;
        info.setResult(captured);
        if (pendingTable != null) {
            selectTable(pendingTable);
            pendingTable = null;
        }
        if (prepared != null && minecraft != null && minecraft.level != null) {
            view = prepared;
            view.createRenderables(minecraft.level);
            viewport.setView(view);
            if (pendingCamera != null) {
                viewport.setCamera(pendingCamera);
                pendingCamera = null;
            }
            updateGround();
        }
        updateSlider();
        if (pendingPopup != null) {
            showPopup(pendingPopup);
        }
    }

    /** Shows the flat ground the structure was generated on, as a local height, when ground is on and it's within the structure's height. */
    private void updateGround() {
        if (view == null) {
            return;
        }
        StructureSnapshot s = view.snapshot();
        int surface = s.terrain().surface();
        int local = surface - s.origin().getY();
        viewport.setGround(ClientState.ground && surface != Integer.MIN_VALUE && local >= 0 && local <= s.size().getY() ? local : -1);
    }

    /** Shows the search help only while the box is empty, so it never covers the results. */
    private void updateSearchHelp() {
        search.setTooltip(search.getValue().isEmpty() ? Tooltip.create(Component.translatable("screen.justenoughstructures.search_help")) : null);
    }

    /** Finds the nearest one, and with {@code teleport} (Ctrl-click) goes there too. */
    private void locate(boolean teleport) {
        if (selected == null || locating) {
            return;
        }
        ResourceLocation id = selected.id();
        locateText = Component.translatable("screen.justenoughstructures.locating");
        locateFound = false;
        locateUntil = Long.MAX_VALUE;
        // One search at a time: they can take a while, and each click would otherwise start another.
        locating = true;
        locateButton.active = false;
        ClientRequests.locate(id, teleport).thenAccept(reply -> {
            locating = false;
            updateLocateButton();
            if (reply.getContents() instanceof TranslatableContents t && t.getKey().endsWith("locate_teleported")) {
                // They've gone there, so get out of the way and say where they are.
                minecraft.gui.setOverlayMessage(reply, false);
                minecraft.setScreen(null);
                return;
            }
            if (selected != null && selected.id().equals(id)) {
                locateText = reply;
                // Where it is stays up; why it couldn't be found goes away after a while.
                locateFound = reply.getContents() instanceof TranslatableContents t && t.getKey().endsWith("locate_found");
                locateUntil = locateFound ? Long.MAX_VALUE : Util.getMillis() + LOCATE_FAILURE_MILLIS;
            }
        });
    }

    private void reroll() {
        if (selected != null) {
            select(selected, ThreadLocalRandom.current().nextLong());
        }
    }

    /** True once the current structure has been generated (or failed) and fully meshed. */
    public boolean idle() {
        return catalog != null && result != null && !viewport.meshing();
    }

    /**
     * Whether the preview tints what {@code key} is about, such as "block:minecraft:chest", found and
     * built for the current cut. Test hook for the scripted scenarios.
     */
    public boolean highlightReady(String key) {
        return key.equals(highlightKey) && highlight != null && view != null && highlight.ready(view.sliceY());
    }

    public CaptureResult result() {
        return result;
    }

    private void updateSlider() {
        if (slider == null) {
            return;
        }
        slider.active = view != null;
        if (view != null) {
            slider.setLayers(view.size().getY(), view.sliceY());
        } else {
            slider.setLayers(1, 1);
        }
        rerollButton.active = selected != null;
    }

    // ------------------------------------------------------------------ loot

    private void selectTable(String table) {
        info.setSelectedTable(table);
        if (table == null) {
            return;
        }
        ResourceLocation id = ResourceLocation.tryParse(table);
        if (id != null) {
            ClientRequests.odds(id).thenAccept(info::setOdds);
        }
    }

    /** Opens a container's popup. Public as a test hook for the scripted scenarios. */
    public void openContainer(StructureSnapshot.Container container) {
        openContainer(container, false);
    }

    /** Opens every container with {@code container}'s table, as a Loot tab row does. Test hook for the scripted scenarios. */
    public void openContainerGroup(StructureSnapshot.Container container) {
        openContainer(container, true);
    }

    /**
     * With {@code group}, it was opened from something that stands for several containers (a Loot tab
     * row or a shared marker), so it shows all of them until one is selected.
     */
    private void openContainer(StructureSnapshot.Container container, boolean group) {
        if (result == null || !result.succeeded()) {
            return;
        }
        Nav.remember();
        showContainer(container, group);
        if (!popup.overview()) {
            lookAt(container.pos());
        }
    }

    /** Shows a container, or with {@code all}, every container with its table, {@code container} representing them. */
    private void showContainer(StructureSnapshot.Container container, boolean all) {
        List<StructureSnapshot.Container> same = sameTable(container);
        sidePopup = null;
        ChestPopup previous = popup;
        ChestPopup.View keep = previous != null && previous.container != null ? previous.view : ChestPopup.View.ROLL;
        popup = ChestPopup.forContainer(container, containerTitle(container), containerSize(container),
                all && same.size() > 1 ? -1 : same.indexOf(container), same.size());
        popup.view = keep;
        popup.picking = picking == Picking.CHEST;
        popup.icon = InfoPanel.containerIcon(result.snapshot(), container);
        placePopup();
        layoutPopupButtons();
        if (container.lootTable() == null) {
            // Each was saved with its own items, so there's nothing to show until one is selected.
            popup.items = popup.overview() ? List.of() : prefilledItems(container);
            return;
        }
        if (previous != null && previous.container != null && same.contains(previous.container)) {
            // Another of the same: they share the table, so a new roll would only be another roll of it.
            popup.seed = previous.seed;
            popup.items = previous.items;
            popup.odds = previous.odds;
            if (popup.items == null) {
                rollPopup();
            }
            if (popup.odds == null) {
                fetchPopupOdds();
            }
            return;
        }
        popup.seed = container.lootSeed() != 0 ? container.lootSeed()
                : seed ^ (container.pos().asLong() * 0x9E3779B97F4A7C15L);
        rollPopup();
        fetchPopupOdds();
    }

    /**
     * Places a container popup beside the preview, over the details if they're showing, so its
     * containers stay in view. A table without a container has no place in the structure, so its
     * popup goes in the middle.
     */
    private void placePopup() {
        if (popup.container == null) {
            popup.place(width, height, font);
            return;
        }
        popup.placeAt(besideX(ChestPopup.WIDTH), height, font);
    }

    /** Where a popup {@code w} wide goes beside the preview: over the details if they're showing, or the preview's right edge. */
    private int besideX(int w) {
        return sides ? Math.min(width - 4 - w, infoX + Math.max(0, (infoW - w) / 2)) : viewX + viewW - w - 4;
    }

    /**
     * Turns the camera to the container or spawner the popup is showing, from the same distance every
     * time, so it's clear which one it is and dragging the preview turns around it.
     */
    private void lookAt(BlockPos pos) {
        lookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, pos, pos.getY() + 1);
    }

    /** The same for a mob, turning to its middle. */
    private void lookAt(Entity mob) {
        lookAt(mob.getX(), mob.getY() + mob.getBbHeight() / 2, mob.getZ(), null, (int) Math.ceil(mob.getY() + mob.getBbHeight()));
    }

    /**
     * Turns the camera to x, y, z, where {@code target} is when it's a block. {@code top} is the layer
     * just above it, which the layers are cut down to when, from where the camera ends up, something
     * solid is in the way: a shulker in an End City room is behind the roof. Otherwise the layers stay
     * as the player left them, or all show if they hid it.
     */
    private void lookAt(double x, double y, double z, BlockPos target, int top) {
        if (view == null) {
            return;
        }
        if (viewport.flying()) {
            // Flying, the camera stays where it is and only turns to face it, such as the next one the
            // popup's arrows go to. What the crosshair opened is in front of it already.
            if (!fromCrosshair) {
                viewport.face(x, y, z);
            }
            return;
        }
        StructureViewport.Camera now = viewport.camera();
        // The first one is seen from the same distance every time; going on to the next keeps a zoom the player chose.
        float distance = tourFrom != null && tourZoom > 0 ? tourZoom : TOUR_DISTANCE;
        if (tourFrom == null) {
            tourFrom = now;
            tourSlice = view.sliceY();
        }
        StructureViewport.Camera to = new StructureViewport.Camera(now.yaw(), now.pitch(), distance, (float) x, (float) y, (float) z, now.moved());
        int keep = top > tourSlice ? view.size().getY() : tourSlice;
        int slice = viewport.blocked(to, target, keep) ? top : keep;
        if (slice != view.sliceY()) {
            view.setSliceY(slice);
            updateSlider();
        }
        viewport.glideTo(to);
    }

    /** The block a mob's middle is in, which stands for where it is, as a block does for a container. */
    private static BlockPos mobBlock(Entity mob) {
        return BlockPos.containing(mob.getX(), mob.getY() + mob.getBbHeight() / 2, mob.getZ());
    }

    // ------------------------------------------------------------------ flying

    private void toggleFlying() {
        if (viewport.flying()) {
            stopFlying(true);
        } else {
            startFlying();
        }
    }

    /** Starts flying through the structure from where the camera is. The mouse is taken in the next frame. */
    private void startFlying() {
        if (view == null || picking != Picking.NONE) {
            return;
        }
        viewport.startFlying();
        setFocused(null);
        updateFlyButton();
    }

    /**
     * Stops flying, the camera staying where it is and turning from then on around what's at the
     * crosshair. With {@code warp} the cursor comes back at the crosshair; without, it stays where it
     * is, for a window that has lost the focus.
     */
    private void stopFlying(boolean warp) {
        if (viewport.flying()) {
            float ahead = -1f;
            Optional<StructureViewport.Hit> hit = viewport.pick(crosshairX(), crosshairY());
            if (hit.isPresent()) {
                Vector3f eye = viewport.eye();
                Entity mob = hit.get().entity();
                BlockPos pos = hit.get().pos();
                ahead = mob != null ? eye.distance((float) mob.getX(), (float) (mob.getY() + mob.getBbHeight() / 2), (float) mob.getZ())
                        : eye.distance(pos.getX() + 0.5f, pos.getY() + 0.5f, pos.getZ() + 0.5f);
            }
            viewport.stopFlying(ahead);
        }
        FlyInput.release(this, crosshairX(), crosshairY(), warp);
        flyPresses = 0;
        updateFlyButton();
    }

    /**
     * Fly mode's part of a frame. Takes the mouse while nothing else needs it and gives it back when
     * something does, like a popup, so nothing has to remember to give it back, then turns and moves
     * the camera for the mouse and the keys held.
     */
    private void flyFrame(float seconds) {
        if (viewport.flying() && !FlyInput.windowActive()) {
            stopFlying(false);
        }
        boolean want = viewport.flying() && view != null && popup == null && side() == null && foundIn == null && notes == null
                && picking == Picking.NONE && FlyInput.canGrab(this);
        int cx = crosshairX();
        int cy = crosshairY();
        if (want && !FlyInput.grabbed(this)) {
            // Space would press whichever button has the keyboard, such as the fly button just clicked.
            setFocused(null);
            pressedInViewport = false;
            flyPresses = 0;
            FlyInput.grab(this, cx, cy);
        } else if (!want && FlyInput.grabbed(this)) {
            FlyInput.release(this, cx, cy, true);
        }
        if (!FlyInput.grabbed(this)) {
            return;
        }
        float[] turn = FlyInput.turn();
        if (turn[0] != 0 || turn[1] != 0) {
            viewport.look(turn[0], turn[1]);
        }
        KeyMapping[] keys = FlyInput.movement();
        float forward = held(keys[0]) - held(keys[1]);
        float right = held(keys[3]) - held(keys[2]);
        float up = held(keys[4]) - held(keys[5]);
        if (forward != 0 || right != 0 || up != 0) {
            float step = flySpeed() * (FlyInput.down(keys[6]) ? 2f : 1f) * seconds;
            viewport.move(forward * step, right * step, up * step);
        }
    }

    private static float held(KeyMapping key) {
        return FlyInput.down(key) ? 1f : 0f;
    }

    /** How fast the camera flies, in blocks a second: quicker through bigger structures, then the speed the wheel set. */
    private float flySpeed() {
        float base = 4f;
        if (view != null) {
            float sx = view.size().getX(), sy = view.size().getY(), sz = view.size().getZ();
            base = Math.max(4f, (float) Math.sqrt(sx * sx + sy * sy + sz * sz) / 8f);
        }
        return base * flySpeedFactor();
    }

    /** The speed the wheel set, from a quarter to eight times the usual. Test hook for the scripted scenarios. */
    public float flySpeedFactor() {
        return (float) Math.pow(2, flySpeedStep);
    }

    /** Whether the preview is flying through the structure. Test hook for the scripted scenarios. */
    public boolean flying() {
        return viewport.flying();
    }

    /** A step of the wheel while flying: faster or slower, shown over the preview for a second. */
    private void stepFlySpeed(double delta) {
        flyScroll += delta;
        int steps = (int) flyScroll;
        if (steps == 0) {
            return;
        }
        flyScroll -= steps;
        flySpeedStep = Math.max(-2, Math.min(3, flySpeedStep + steps));
        flySpeedUntil = Util.getMillis() + 1000;
    }

    private Component flyLabel() {
        Component label = Component.translatable(viewport.flying() ? "screen.justenoughstructures.fly_on" : "screen.justenoughstructures.fly_off");
        return label.copy().append("\n").append(Component.translatable("screen.justenoughstructures.fly_shortcut"));
    }

    private void updateFlyButton() {
        if (flyButton == null) {
            return;
        }
        // Nothing to fly through until the structure shows, nor while picking something for Pack tools.
        flyButton.active = view != null && picking == Picking.NONE;
        if (flyLabelFor != viewport.flying()) {
            flyLabelFor = viewport.flying();
            flyButton.setLabel(flyLabel());
        }
    }

    /** The line along the bottom of the preview while flying, naming the keys the player has bound. */
    private Component flyHint() {
        Options options = minecraft.options;
        List<String> move = new ArrayList<>();
        for (KeyMapping key : new KeyMapping[]{options.keyUp, options.keyLeft, options.keyDown, options.keyRight}) {
            move.add(key.getTranslatedKeyMessage().getString());
        }
        // WASD reads best as one word; keys with longer names, like arrows, get a slash between them.
        boolean letters = move.stream().allMatch(name -> name.length() == 1);
        return Component.translatable("screen.justenoughstructures.fly_hint", String.join(letters ? "" : "/", move),
                options.keyJump.getTranslatedKeyMessage(), options.keyShift.getTranslatedKeyMessage());
    }

    /** Opens the container, spawner or mob at the crosshair, by its marker or by itself, as a click on it in the preview does. */
    private void openAtCrosshair() {
        int cx = crosshairX();
        int cy = crosshairY();
        fromCrosshair = true;
        try {
            for (Marker m : markerRects) {
                if (onMarker(m, cx, cy) && openMarker(m)) {
                    Gui.clickSound();
                    return;
                }
            }
            openPicked(viewport.pick(cx, cy));
        } finally {
            fromCrosshair = false;
        }
    }

    /**
     * The middle of the preview, where the crosshair is while flying. It stands in for the hidden
     * cursor, so what's under it is what the hover outlines and a click opens.
     */
    private int crosshairX() {
        return viewX + viewW / 2;
    }

    private int crosshairY() {
        return viewY + viewH / 2;
    }

    /** A plus at the middle of the preview, white with a dark edge so it shows on light blocks and dark ones. */
    private static void crosshair(GuiGraphics g, int cx, int cy) {
        g.fill(cx - 5, cy - 1, cx + 6, cy + 2, 0x90000000);
        g.fill(cx - 1, cy - 5, cx + 2, cy - 1, 0x90000000);
        g.fill(cx - 1, cy + 2, cx + 2, cy + 6, 0x90000000);
        g.fill(cx - 4, cy, cx + 5, cy + 1, 0xFFFFFFFF);
        g.fill(cx, cy - 4, cx + 1, cy + 5, 0xFFFFFFFF);
    }

    /** Opens a loot table that isn't in this layout, in a popup by itself: its chances and a roll of it. */
    public void openTable(String table) {
        if (ResourceLocation.tryParse(table) == null) {
            return;
        }
        Nav.remember();
        showTable(table);
    }

    private void showTable(String table) {
        foundIn = null;
        popup = ChestPopup.forTable(table, trialDrop(table) ? Component.translatable("screen.justenoughstructures.trial_drop_title") : null);
        popup.place(width, height, font);
        layoutPopupButtons();
        popup.seed = ThreadLocalRandom.current().nextLong();
        rollPopup();
        fetchPopupOdds();
    }

    /** Whether a trial spawner in the current layout drops from the table when it's beaten. */
    private boolean trialDrop(String table) {
        if (result == null || !result.succeeded()) {
            return false;
        }
        for (CompoundTag tag : result.snapshot().blockEntities()) {
            if (TrialSpawners.loot(tag).contains(table)) {
                return true;
            }
        }
        return false;
    }

    private void fetchPopupOdds() {
        ChestPopup current = popup;
        ResourceLocation table = current.table == null ? null : ResourceLocation.tryParse(current.table);
        if (table != null) {
            ClientRequests.odds(table).thenAccept(odds -> current.odds = odds);
        }
    }

    private void rollPopup() {
        ChestPopup current = popup;
        ResourceLocation table = current.table == null ? null : ResourceLocation.tryParse(current.table);
        if (table == null) {
            current.items = List.of();
            return;
        }
        current.items = null;
        ClientRequests.loot(table, current.seed, current.size).thenAccept(items -> current.items = items);
    }

    /** Rolls the table again, showing the roll. */
    private void rerollLoot() {
        if (popup != null && popup.table != null) {
            popup.switchTo(ChestPopup.View.ROLL);
            placePopup();
            popup.seed = ThreadLocalRandom.current().nextLong();
            rollPopup();
        }
    }

    /** The popup's arrows: on to the previous or next container, spawner, mob or block like the one it shows. */
    private void stepPopup(int direction) {
        if (sidePopup instanceof SpawnerPopup open) {
            StructureSnapshot.Spawner next = stepFrom(SpawnerKind.same(result.snapshot(), open.spawner), open.spawner, open.overview(), direction);
            if (next != null) {
                showSpawner(next, false);
                lookAt(next.pos());
            }
        } else if (sidePopup instanceof MobPopup open) {
            Entity next = view == null ? null : stepFrom(sameMobs(open.mob), open.mob, open.overview(), direction);
            if (next != null) {
                showMob(next, false);
                lookAt(next);
            }
        } else if (sidePopup instanceof BlockPopup open) {
            BlockPos next = view == null ? null : stepFrom(sameBlocks(open.state.getBlock()), open.pos, open.overview(), direction);
            if (next != null) {
                showBlock(next, false);
                lookAt(next);
            }
        } else if (popup != null && popup.container != null) {
            StructureSnapshot.Container next = stepFrom(sameTable(popup.container), popup.container, popup.overview(), direction);
            if (next != null) {
                showContainer(next, false);
                lookAt(next.pos());
            }
        }
    }

    /**
     * The one after {@code current} among {@code same}, or before it when {@code direction} is -1, going
     * round. From the overview the first step goes to the first or the last one. Null when there's no other.
     */
    private static <T> T stepFrom(List<T> same, T current, boolean overview, int direction) {
        if (same.size() <= 1) {
            return null;
        }
        int at = overview ? (direction > 0 ? -1 : same.size()) : same.indexOf(current);
        return same.get(Math.floorMod(at + direction, same.size()));
    }

    private List<StructureSnapshot.Container> sameTable(StructureSnapshot.Container container) {
        List<StructureSnapshot.Container> out = new ArrayList<>();
        for (StructureSnapshot.Container c : result.snapshot().containers()) {
            if (Objects.equals(c.lootTable(), container.lootTable()) && c.id().equals(container.id())) {
                out.add(c);
            }
        }
        return out;
    }

    /**
     * Opens a spawner's popup, from the preview or the Mobs tab. With {@code group}, it was opened from
     * a row that stands for every spawner of its kind, so it shows all of them until one is selected.
     */
    private void openSpawnerPopup(StructureSnapshot.Spawner spawner, boolean group) {
        if (result == null || !result.succeeded()) {
            return;
        }
        Nav.remember();
        showSpawner(spawner, group);
        if (!sidePopup.overview()) {
            lookAt(spawner.pos());
        }
    }

    /** Opens a spawner's popup, as clicking it in the preview does. Test hook for the scripted scenarios. */
    public void openSpawnerPopup(StructureSnapshot.Spawner spawner) {
        openSpawnerPopup(spawner, false);
    }

    /** Shows a spawner, or with {@code all}, every spawner of the same kind, {@code spawner} representing them. */
    private void showSpawner(StructureSnapshot.Spawner spawner, boolean all) {
        List<StructureSnapshot.Spawner> same = SpawnerKind.same(result.snapshot(), spawner);
        BlockPos pos = spawner.pos();
        Component title = view != null ? view.rawState(pos.getX(), pos.getY(), pos.getZ()).getBlock().getName()
                : Component.translatable("block.minecraft.spawner");
        SpawnerPopup open = new SpawnerPopup(spawner, SpawnerKind.tags(result.snapshot()).get(pos), title,
                all && same.size() > 1 ? -1 : same.indexOf(spawner), same.size());
        open.picking = picking == Picking.SPAWNER;
        showSide(open);
    }

    /** Opens a spawner's, mob's or block's popup beside the preview, in place of any other popup. */
    private void showSide(SidePopup open) {
        popup = null;
        sidePopup = open;
        open.placeAt(besideX(SidePopup.WIDTH), height, font);
        layoutPopupButtons();
    }

    private void spawnerAction(SpawnerPopup open, SpawnerPopup.Action action) {
        if (action == SpawnerPopup.Action.TOOLS) {
            Gui.clickSound();
            openSpawner(open.spawner);
        }
    }

    /**
     * Opens the popup for a mob the structure places, from the preview or the Mobs tab. With
     * {@code group}, it was opened from something that stands for every mob of its type, so it shows
     * all of them until one is selected.
     */
    private void openMobPopup(Entity mob, boolean group) {
        if (result == null || !result.succeeded() || view == null) {
            return;
        }
        Nav.remember();
        showMob(mob, group);
        if (!sidePopup.overview()) {
            lookAt(mob);
        }
    }

    /** A popup's previous or next arrow: icon only, with its label as the tooltip. */
    private LabelledIconButton stepButton(ResourceLocation icon, String key, int step) {
        Component label = Component.translatable("screen.justenoughstructures." + key);
        LabelledIconButton button = new LabelledIconButton(0, 0, 20, 20, icon, Icons.SMALL, label, b -> stepPopup(step));
        button.setTooltip(Tooltip.create(label));
        return button;
    }

    /** Opens a mob's popup, as clicking it in the preview does. Test hook for the scripted scenarios. */
    public void openMobPopup(Entity mob) {
        openMobPopup(mob, false);
    }

    /** Opens every mob of a kind, as clicking its row on the Mobs tab does. */
    private void openMobs(String type) {
        if (view == null) {
            return;
        }
        for (Entity mob : view.entities()) {
            if (BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString().equals(type)) {
                openMobPopup(mob, true);
                return;
            }
        }
    }

    /** Shows a mob, or with {@code all}, every mob of its type, {@code mob} representing them. */
    private void showMob(Entity mob, boolean all) {
        List<Entity> same = sameMobs(mob);
        showSide(new MobPopup(mob, all && same.size() > 1 ? -1 : same.indexOf(mob), same.size()));
    }

    /** The mobs in the layout of the same type as {@code mob}, including it. */
    private List<Entity> sameMobs(Entity mob) {
        List<Entity> out = new ArrayList<>();
        for (Entity other : view.entities()) {
            if (other.getType() == mob.getType()) {
                out.add(other);
            }
        }
        return out;
    }

    /**
     * Opens the popup for every block of a kind the structure has only a few of, as clicking its row
     * on the Blocks tab does, to step through them one at a time.
     */
    private void openBlocks(Block block) {
        if (result == null || !result.succeeded() || view == null) {
            return;
        }
        List<BlockPos> same = sameBlocks(block);
        if (same.isEmpty()) {
            return;
        }
        Nav.remember();
        showBlock(same.get(0), true);
        if (!sidePopup.overview()) {
            lookAt(same.get(0));
        }
    }

    /** Shows a block, or with {@code all}, every block of its kind, the one at {@code pos} representing them. */
    private void showBlock(BlockPos pos, boolean all) {
        BlockState state = view.rawState(pos.getX(), pos.getY(), pos.getZ());
        List<BlockPos> same = sameBlocks(state.getBlock());
        showSide(new BlockPopup(state, pos, all && same.size() > 1 ? -1 : same.indexOf(pos), same.size()));
    }

    /** Where the layout has blocks of a kind, bottom layer first, so the arrows go through them in an order that can be followed. */
    private List<BlockPos> sameBlocks(Block block) {
        List<BlockPos> out = new ArrayList<>();
        for (long packed : InfoPanel.positionsOf(result.snapshot(), block)) {
            out.add(BlockPos.of(packed));
        }
        out.sort(Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getX));
        return out;
    }

    /** The spawner's, mob's or block's popup that's open, or null. */
    private SidePopup side() {
        return sidePopup;
    }

    /** Shows the structures whose loot can give this item. */
    public void openFoundIn(ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        Nav.remember();
        showFoundIn(stack);
    }

    private void showFoundIn(ItemStack stack) {
        closePopup();
        foundIn = new FoundInPopup(stack);
        foundIn.place(width, height);
        ClientIndex.index();
    }

    private void pickFromFoundIn(FoundInPopup.Row row) {
        StructureCatalog.Entry entry = find(row.structure());
        if (entry != null) {
            // Remembered with the list still open, so Back comes back to it.
            Nav.remember();
            foundIn = null;
            select(entry, defaultSeed(entry.id()));
            // A structure that only places the item has no loot table to pick.
            if (!row.tables().isEmpty()) {
                info.setTab(InfoPanel.Tab.LOOT);
                pendingTable = row.tables().iterator().next().toString();
            }
        }
        foundIn = null;
    }

    // ------------------------------------------------------------------ back and forward

    /** A popup open over the browser, as history keeps it. */
    private sealed interface Popup {
        Object key();
    }

    /** A popup about one part of the structure, or all of a kind: history's label is the structure and its title. */
    private sealed interface Part extends Popup {
        Component title();
    }

    /** A container's popup, found again by the container's position, since a layout always generates the same way. */
    private record ContainerPopup(BlockPos pos, boolean entity, ChestPopup.View view, Component title, boolean all) implements Part {
        @Override
        public Object key() {
            return List.of("container", pos, entity);
        }
    }

    /** A spawner's popup, found again by the spawner's position. */
    private record SpawnerPlace(BlockPos pos, Component title, boolean all) implements Part {
        @Override
        public Object key() {
            return List.of("spawner", pos);
        }
    }

    /** A mob's popup, found again by the mob's type and position. */
    private record MobPlace(EntityType<?> type, BlockPos pos, Component title, boolean all) implements Part {
        @Override
        public Object key() {
            return List.of("mob", BuiltInRegistries.ENTITY_TYPE.getKey(type), pos);
        }
    }

    private record TablePopup(String table) implements Popup {
        @Override
        public Object key() {
            return List.of("table", table);
        }
    }

    /** A block's popup, found again by the block's kind and position. */
    private record BlockPlace(Block block, BlockPos pos, Component title, boolean all) implements Part {
        @Override
        public Object key() {
            return List.of("block", BuiltInRegistries.BLOCK.getKey(block), pos);
        }
    }

    private record FoundInList(ItemStack item) implements Popup {
        @Override
        public Object key() {
            return List.of("found_in", BuiltInRegistries.ITEM.getKey(item.getItem()));
        }
    }

    /** The player's notes on a structure. */
    private record NotesPlace(ResourceLocation id) implements Popup {
        @Override
        public Object key() {
            return List.of("notes", id);
        }
    }

    /** The browser as it was: the structure and layout, the tab, the selected table, the camera and any popup. */
    private record BrowserLayer(ResourceLocation id, long seed, InfoPanel.Tab tab, String table, StructureViewport.Camera camera,
                                Popup popup, Component label, Picking picking) implements Nav.Layer {
        @Override
        public Object key() {
            return Arrays.asList(id, seed, tab, popup == null ? null : popup.key(), picking);
        }

        @Override
        public Screen open(Screen below) {
            throw new UnsupportedOperationException("The browser is always under the other screens");
        }
    }

    @Override
    public Nav.Layer layer() {
        if (selected == null) {
            return null;
        }
        Popup open = currentPopup();
        String name = StructureNames.structure(selected.id());
        Component label;
        if (open instanceof NotesPlace) {
            label = Component.translatable("screen.justenoughstructures.nav.part", name, Component.translatable("screen.justenoughstructures.your_notes"));
        } else if (open instanceof FoundInList list) {
            label = Component.translatable("screen.justenoughstructures.nav.found_in", list.item().getHoverName());
        } else if (open instanceof Part part) {
            label = Component.translatable("screen.justenoughstructures.nav.part", name, part.title());
        } else if (open instanceof TablePopup table) {
            label = Component.translatable("screen.justenoughstructures.nav.part", name, StructureNames.lootTable(table.table()));
        } else if (info.tab() != InfoPanel.Tab.OVERVIEW) {
            label = Component.translatable("screen.justenoughstructures.nav.part", name, info.tab().label());
        } else {
            label = Component.literal(name);
        }
        if (picking != Picking.NONE && open == null) {
            label = Component.translatable(picking == Picking.CHEST ? "screen.justenoughstructures.nav.picking"
                    : "screen.justenoughstructures.nav.picking_spawner", name);
        }
        String table = info.selectedTable() != null ? info.selectedTable() : pendingTable;
        return new BrowserLayer(selected.id(), seed, info.tab(), table, view == null ? pendingCamera : viewport.camera(), open, label, picking);
    }

    @Override
    public Screen below() {
        return null;
    }

    /** The popup showing, or the one waiting for its structure. */
    private Popup currentPopup() {
        if (notes != null) {
            return new NotesPlace(notes.id);
        }
        if (foundIn != null) {
            return new FoundInList(foundIn.item);
        }
        if (sidePopup instanceof SpawnerPopup open) {
            return new SpawnerPlace(open.spawner.pos(), open.title, open.overview());
        }
        if (sidePopup instanceof MobPopup open) {
            return new MobPlace(open.mob.getType(), mobBlock(open.mob), open.title, open.overview());
        }
        if (sidePopup instanceof BlockPopup open) {
            return new BlockPlace(open.state.getBlock(), open.pos, open.title, open.overview());
        }
        if (popup != null) {
            return popup.container != null
                    ? new ContainerPopup(popup.container.pos(), popup.container.entity(), popup.view, popup.title, popup.overview())
                    : new TablePopup(popup.table);
        }
        return pendingPopup;
    }

    /** Whether history can come back to {@code layer}: its structure can be gone since, after a /reload. */
    boolean canRestore(Nav.Layer layer) {
        return layer instanceof BrowserLayer place && find(place.id()) != null;
    }

    /**
     * Returns to a place in history. If the browser is behind another screen, or about to be, it only
     * records the place, and the structure is generated once the browser shows.
     */
    void restorePlace(Nav.Layer layer, boolean shownAfter) {
        StructureCatalog.Entry entry = layer instanceof BrowserLayer place ? find(place.id()) : null;
        if (entry == null) {
            return;
        }
        BrowserLayer place = (BrowserLayer) layer;
        closePopup();
        foundIn = null;
        picking = place.picking();
        boolean showing = shownAfter && minecraft != null && minecraft.screen == this;
        if (!showing) {
            if (selected != entry) {
                locateText = null;
                locateUntil = Long.MAX_VALUE;
                info.setEntry(entry);
            }
            selected = entry;
            lastSelected = entry.id();
            seed = place.seed();
            list.setSelected(entry.id());
            list.revealSelected();
            // Any reply still on its way is for the previous place.
            captureRequest++;
            if (capturing != null) {
                capturing.cancel(false);
            }
            info.setTab(place.tab());
            info.setSelectedTable(place.table());
            pendingCamera = place.camera();
            pendingPopup = place.popup();
            dropped = true;
            return;
        }
        if (selected != entry || seed != place.seed()) {
            select(entry, place.seed());
            info.setTab(place.tab());
            pendingCamera = place.camera();
            pendingTable = place.table();
            pendingPopup = place.popup();
            return;
        }
        info.setTab(place.tab());
        if (place.table() != null && !place.table().equals(info.selectedTable())) {
            selectTable(place.table());
        }
        if (place.popup() != null) {
            showPopup(place.popup());
        }
    }

    /** Opens a popup history kept, once there's a structure to open it on. */
    private void showPopup(Popup open) {
        pendingPopup = null;
        if (open instanceof FoundInList list) {
            showFoundIn(list.item());
            return;
        }
        if (open instanceof NotesPlace place) {
            showNotes(place.id());
            return;
        }
        if (result == null) {
            pendingPopup = open;
            return;
        }
        if (open instanceof TablePopup table) {
            showTable(table.table());
        } else if (open instanceof ContainerPopup wanted && result.succeeded()) {
            for (StructureSnapshot.Container c : result.snapshot().containers()) {
                if (c.pos().equals(wanted.pos()) && c.entity() == wanted.entity()) {
                    showContainer(c, wanted.all());
                    popup.switchTo(wanted.view());
                    placePopup();
                    layoutPopupButtons();
                    return;
                }
            }
        } else if (open instanceof SpawnerPlace wanted && result.succeeded()) {
            for (StructureSnapshot.Spawner spawner : result.snapshot().spawners()) {
                if (spawner.pos().equals(wanted.pos())) {
                    showSpawner(spawner, wanted.all());
                    return;
                }
            }
        } else if (open instanceof MobPlace wanted && result.succeeded() && view != null) {
            for (Entity mob : view.entities()) {
                if (mob.getType() == wanted.type() && mobBlock(mob).equals(wanted.pos())) {
                    showMob(mob, wanted.all());
                    return;
                }
            }
        } else if (open instanceof BlockPlace wanted && result.succeeded() && view != null && sameBlocks(wanted.block()).contains(wanted.pos())) {
            showBlock(wanted.pos(), wanted.all());
        }
    }

    /**
     * The blocks to tint in the preview: those an open popup steps through, or those the hovered row
     * in the details panel is about, such as every block of a kind or a group of chests. Found once
     * and kept while the same thing stays shown. The hovered row is from the panel as last drawn, a
     * frame behind, which isn't noticeable.
     */
    private Highlight highlight() {
        StructureSnapshot shown = view == null ? null : view.snapshot();
        String key = null;
        Function<StructureSnapshot, LongSet> wanted = null;
        // Whether wanted reads nothing but the snapshot, which never changes, so it can run off the render thread.
        boolean snapshotOnly = false;
        // While a popup steps through several, every one its arrows go to shows beside it, except the
        // current one: its marker's white outline marks it, and the tint would hide it close up.
        BlockPos showing = shownPos();
        if (popup != null && popup.container != null && popup.count > 1 && foundIn == null) {
            StructureSnapshot.Container anchor = popup.container;
            key = "popup:" + anchor.lootTable() + "|" + anchor.id() + "|" + showing;
            wanted = allBut(s -> {
                LongSet out = new LongOpenHashSet();
                sameTable(anchor).forEach(c -> out.add(c.pos().asLong()));
                return out;
            }, showing);
        } else if (sidePopup instanceof SpawnerPopup open && open.count > 1 && foundIn == null) {
            StructureSnapshot.Spawner anchor = open.spawner;
            key = "spawner_popup:" + anchor.pos() + "|" + showing;
            wanted = allBut(s -> {
                LongSet out = new LongOpenHashSet();
                SpawnerKind.same(s, anchor).forEach(spawner -> out.add(spawner.pos().asLong()));
                return out;
            }, showing);
        } else if (sidePopup instanceof MobPopup open && open.count > 1 && foundIn == null && view != null) {
            key = "mob_popup:" + BuiltInRegistries.ENTITY_TYPE.getKey(open.mob.getType()) + "|" + showing;
            List<Entity> same = sameMobs(open.mob);
            wanted = allBut(s -> {
                LongSet out = new LongOpenHashSet();
                same.forEach(mob -> out.add(mobBlock(mob).asLong()));
                return out;
            }, showing);
        } else if (sidePopup instanceof BlockPopup open && open.count > 1 && foundIn == null) {
            Block block = open.state.getBlock();
            key = "block_popup:" + BuiltInRegistries.BLOCK.getKey(block) + "|" + showing;
            wanted = allBut(s -> new LongOpenHashSet(InfoPanel.positionsOf(s, block)), showing);
            snapshotOnly = true;
        } else if (sides && popup == null && side() == null && foundIn == null) {
            InfoPanel.Hovered hovered = info.hoveredBlocks();
            if (hovered != null) {
                key = hovered.key();
                wanted = hovered.positions();
                snapshotOnly = hovered.snapshotOnly();
            }
        }
        if (key == null && picking == Picking.SPAWNER && popup == null && side() == null && foundIn == null) {
            key = "picking:spawners";
            wanted = s -> {
                LongSet out = new LongOpenHashSet();
                for (StructureSnapshot.Spawner spawner : s.spawners()) {
                    out.add(spawner.pos().asLong());
                }
                return out;
            };
        }
        if (key == null || shown == null) {
            clearHighlight();
            return null;
        }
        if (!key.equals(highlightKey) || shown != highlightFor || viewport.leftOutCount() != highlightLeftOut) {
            clearHighlight();
            highlightKey = key;
            highlightFor = shown;
            highlightLeftOut = viewport.leftOutCount();
            if (snapshotOnly) {
                // Every block of a kind means going through every block in the structure, which for a
                // big one takes longer than a frame, so they're found off the render thread.
                Function<StructureSnapshot, LongSet> find = wanted;
                highlight = Highlight.finding(() -> find.apply(shown));
                return highlight;
            }
            LongSet positions = wanted.apply(shown);
            // Not where a chest minecart the preview left out stood: the tint and its marker would be over an empty spot.
            if (positions != null && (key.startsWith("popup:") || key.startsWith("loot:"))) {
                positions = withoutLeftOut(shown, positions);
            }
            // Mobs are found by their markers alone: a block-sized box over one hides it.
            boolean mobs = key.startsWith("mob_popup:") || key.startsWith("placed:");
            highlight = positions == null || positions.isEmpty() || positions.size() > Highlight.MAX_BLOCKS ? null : new Highlight(positions, !mobs);
        }
        return highlight;
    }

    /** Up to this many highlighted things each get a separate marker, since from far out they can be only a few pixels across. */
    private static final int MARKED_HIGHLIGHTS = 64;
    /** The edge of a marker lit up by the mouse or by a row about what it marks. */
    private static final int LIT = 0xFFFFFF55;
    /** The edge of the marker for what a popup is showing. */
    private static final int SHOWING = 0xFFFFFFFF;

    /**
     * A lit marker over each of a handful of highlighted things that have no marker showing, like
     * every bell while the Blocks tab's row for them is hovered, or spawners while markers are off,
     * so a lone one deep inside a big structure can still be found.
     */
    private void markHighlighted(GuiGraphics g) {
        if (highlight == null || highlight.positions().size() > MARKED_HIGHLIGHTS) {
            return;
        }
        Set<BlockPos> marked = new HashSet<>();
        markerRects.forEach(m -> m.spots().forEach(spot -> marked.add(spot.pos())));
        Map<BlockPos, Entity> mobs = new HashMap<>();
        view.entities().forEach(mob -> mobs.putIfAbsent(mobBlock(mob), mob));
        BlockPos shown = shownPos();
        int slice = view.sliceY();
        int size = markerSize();
        for (long packed : highlight.positions()) {
            BlockPos pos = BlockPos.of(packed);
            if (pos.getY() >= slice || marked.contains(pos) || pos.equals(shown)) {
                continue;
            }
            Entity mob = mobs.get(pos);
            ItemStack icon = mob != null ? mobIcon(mob) : new ItemStack(view.rawState(pos.getX(), pos.getY(), pos.getZ()).getBlock());
            Optional<float[]> at = mob != null ? viewport.project(mob.getX(), mob.getY() + mob.getBbHeight() + 0.2, mob.getZ())
                    : viewport.project(pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5);
            at.ifPresent(p -> {
                drawMarker(g, p[0] - size / 2f, p[1] - size, size, icon, LIT, 1);
                loneMarkers.add(pos);
            });
        }
    }

    /** Darkens the whole screen except one rectangle. */
    private void dimAround(GuiGraphics g, int x, int y, int w, int h) {
        int shade = 0x88000000;
        g.fill(0, 0, width, y, shade);
        g.fill(0, y + h, width, height, shade);
        g.fill(0, y, x, y + h, shade);
        g.fill(x + w, y, width, y + h, shade);
    }

    /** {@code all}'s positions, less {@code showing} when it isn't null. */
    private static Function<StructureSnapshot, LongSet> allBut(Function<StructureSnapshot, LongSet> all, BlockPos showing) {
        return s -> {
            LongSet out = all.apply(s);
            if (showing != null) {
                out.remove(showing.asLong());
            }
            return out;
        };
    }

    /** The position of the container, spawner, mob or block a popup is showing, or null. */
    private BlockPos shownPos() {
        if (sidePopup instanceof SpawnerPopup open && !open.overview()) {
            return open.spawner.pos();
        }
        if (sidePopup instanceof MobPopup open && !open.overview()) {
            return mobBlock(open.mob);
        }
        if (sidePopup instanceof BlockPopup open && !open.overview()) {
            return open.pos;
        }
        if (popup != null && popup.container != null && !popup.overview()) {
            return popup.container.pos();
        }
        return null;
    }

    /**
     * Draws a white-edged marker over the container, spawner, mob or block a popup is showing, when it
     * has no marker drawn (markers are off, or it has none), so it's clear which one it is.
     */
    private void markShown(GuiGraphics g, StructureSnapshot s) {
        BlockPos pos = shownPos();
        if (pos == null || pos.getY() >= view.sliceY()) {
            return;
        }
        int size = markerSize();
        ItemStack icon;
        Optional<float[]> at;
        if (sidePopup instanceof SpawnerPopup) {
            if (markerRects.stream().anyMatch(m -> m.spawner() != null && m.marks(pos))) {
                return;
            }
            icon = MOB_MARKERS_ICON;
            at = viewport.project(pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5);
        } else if (sidePopup instanceof MobPopup open) {
            Entity mob = open.mob;
            if (markerRects.stream().anyMatch(m -> m.marks(mob))) {
                return;
            }
            icon = mobIcon(mob);
            at = viewport.project(mob.getX(), mob.getY() + mob.getBbHeight() + 0.2, mob.getZ());
        } else if (sidePopup instanceof BlockPopup open) {
            icon = InfoPanel.blockIcon(open.state.getBlock());
            at = viewport.project(pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5);
        } else {
            StructureSnapshot.Container container = popup.container;
            // None for a chest minecart the preview left out, which isn't there to mark.
            if (leftOut(container) || markerRects.stream().anyMatch(m -> m.containers().contains(container))) {
                return;
            }
            icon = InfoPanel.containerIcon(s, container);
            at = viewport.project(pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5);
        }
        at.ifPresent(p -> {
            drawMarker(g, p[0] - size / 2f, p[1] - size, size, icon, SHOWING, 1);
            loneMarkers.add(pos);
        });
    }

    /** A marker: {@code icon} in a dark box with its top left at left, top, edged in {@code edge}, and how many it stands for when that's more than one. */
    private void drawMarker(GuiGraphics g, float left, float top, int size, ItemStack icon, int edge, int count) {
        Gui.push(g);
        // Moved by the exact amount, not rounded to a GUI pixel, so markers don't jitter against
        // the smoothly turning preview.
        Gui.translate(g, left, top);
        Gui.lift(g, 200);
        g.fill(-1, -1, size + 1, size + 1, edge);
        g.fill(0, 0, size, size, 0xFF2B2B2B);
        Gui.push(g);
        Gui.translate(g, 0.5f, 0.5f);
        float scale = (size - 1) / 16f;
        Gui.scale(g, scale);
        g.renderItem(icon, 0, 0);
        Gui.pop(g);
        if (count > 1) {
            String text = String.valueOf(count);
            Gui.lift(g, 200);
            Gui.small(g, font, text, size - Gui.smallWidth(font, text) + 1, size - 5, 0xFFFFFFFF);
        }
        Gui.pop(g);
    }

    /** How big markers are, which follows the zoom between limits. */
    private int markerSize() {
        float perBlock = Math.max(0.01f, viewport.pixelsPerBlock());
        return Math.round(Math.max(8f, Math.min(16f, perBlock * 0.8f)));
    }

    private void clearHighlight() {
        if (highlight != null) {
            highlight.close();
        }
        highlight = null;
        highlightKey = null;
        highlightFor = null;
    }

    /** Where text along the top of the preview starts. */
    private int headerTextX() {
        return viewX + 6;
    }

    public void closeContainer() {
        closePopup();
    }

    public void showLootTab() {
        info.setTab(InfoPanel.Tab.LOOT);
    }

    public void showInfoTab() {
        info.setTab(InfoPanel.Tab.OVERVIEW);
    }

    /** Ctrl-clicking the locate button, which a scripted click can't do: it reads the real keyboard. */
    public void locateAndTeleport() {
        locate(true);
    }

    /** The mod whose settings the settings button on the mod's row opens, or null while it isn't showing. Test hook for the scripted scenarios. */
    public String configShown() {
        return configButton != null && configButton.visible ? configMod : null;
    }

    /** Whether the structure on show generates in new worlds, and if not why and which mod, or null with none on show. Test hook for the scripted scenarios. */
    public Availability selectedAvailability() {
        return selected == null ? null : selected.availability();
    }

    /** The Info tab's Settings link, after "Replaced by" or "Turned off by", if it's showing. Test hook for the scripted scenarios. */
    public int[] settingsLink() {
        return info.settingsLinkSpot();
    }

    /** The mod the Info tab's Settings link opens, or null while it isn't showing. Test hook for the scripted scenarios. */
    public String settingsLinkMod() {
        return info.settingsLinkMod();
    }

    /** Ctrl-clicking the compass button, which a scripted click can't do either. */
    public void pointCompassNow() {
        pointCompass();
    }

    /** Handles the chest popup's tabs (one roll, or every item's chance) and its Pack tools links. */
    private void popupAction(ChestPopup open, ChestPopup.Action action) {
        // A tab clicks when it opens, as a vanilla tab does, and a link whenever it's used.
        if (open.changes(action)) {
            Gui.clickSound();
        }
        switch (action) {
            case ROLL, ODDS -> {
                open.switchTo(action == ChestPopup.Action.ODDS ? ChestPopup.View.ODDS : ChestPopup.View.ROLL);
                // Placed as before: beside the preview for a container, in the middle for a table by itself.
                placePopup();
                layoutPopupButtons();
            }
            case TOOLS_CONTAINER -> openTools(PackToolsScreen.Section.CHESTS, chestRef(open));
            case TOOLS_TABLE -> {
                ResourceLocation table = ResourceLocation.tryParse(open.table);
                if (table != null) {
                    openTools(PackToolsScreen.Section.LOOT, table);
                }
            }
        }
    }

    private ToolsChests.ChestRef chestRef(ChestPopup open) {
        return ToolsChests.ChestRef.of(selected.id(), seed, open.container, open.title, open.size);
    }

    /** Starts picking a chest or a spawner to change, from Pack tools. */
    void startPicking(Picking what) {
        stopFlying(true);
        picking = what;
        closePopup();
        foundIn = null;
    }

    /** Starts picking a chest, as Pack tools' button does. Test hook for the scripted scenarios. */
    public void pickForTools() {
        startPicking(Picking.CHEST);
    }

    /** The spawner at a spot in the preview, or null. */
    private StructureSnapshot.Spawner spawnerAt(StructureViewport.Hit hit) {
        if (result == null || !result.succeeded() || hit.entity() != null) {
            return null;
        }
        for (StructureSnapshot.Spawner spawner : result.snapshot().spawners()) {
            if (spawner.pos().equals(hit.pos())) {
                return spawner;
            }
        }
        return null;
    }

    /** Opens a spawner in Pack tools, where its mob can be changed. */
    private void openSpawner(StructureSnapshot.Spawner spawner) {
        if (selected == null) {
            return;
        }
        openTools(PackToolsScreen.Section.SPAWNERS, spawnerRef(spawner));
        picking = Picking.NONE;
    }

    private ToolsSpawners.SpawnerRef spawnerRef(StructureSnapshot.Spawner spawner) {
        CompoundTag tag = result == null || !result.succeeded() ? null : SpawnerKind.tags(result.snapshot()).get(spawner.pos());
        return ToolsSpawners.SpawnerRef.of(selected.id(), seed, spawner, tag != null && Nbt.hasList(tag, TrialSpawners.TAG));
    }

    /** The current structure, or null. */
    public ResourceLocation selectedStructure() {
        return selected == null ? null : selected.id();
    }

    /** Opens a structure from Pack tools, on a tab and with a table selected if given. */
    void showFromTools(ResourceLocation structure, InfoPanel.Tab tab, String table) {
        long layout = selected != null && selected.id().equals(structure) ? seed : defaultSeed(structure);
        restorePlace(new BrowserLayer(structure, layout, tab, table, null, null, Component.empty(), Picking.NONE), true);
    }

    /** Opens a container from Pack tools, in the layout it was picked from, with its popup open. */
    void showContainerFromTools(ToolsChests.ChestRef ref) {
        Popup open = ref.pos() == null ? null : new ContainerPopup(ref.pos(), ref.entity(), ChestPopup.View.ROLL, ref.title(), false);
        restorePlace(new BrowserLayer(ref.structure(), ref.seed(), InfoPanel.Tab.LOOT, ref.table(), null, open, Component.empty(), Picking.NONE), true);
    }

    /**
     * Where a tab or link on the open popup is, or null: "roll", "odds", "tools_container" or
     * "tools_table" on a chest's, "tools" on a spawner's. Test hook for the scripted scenarios.
     */
    public int[] popupLink(String name) {
        if (popup != null) {
            for (ChestPopup.Action action : ChestPopup.Action.values()) {
                if (action.name().equalsIgnoreCase(name)) {
                    return popup.linkCentre(action);
                }
            }
        }
        if (sidePopup instanceof SpawnerPopup open) {
            for (SpawnerPopup.Action action : SpawnerPopup.Action.values()) {
                if (action.name().equalsIgnoreCase(name)) {
                    return open.linkCentre(action);
                }
            }
        }
        return null;
    }

    /** Whether a reply from the server says it did what was asked, by the message's key. */
    static boolean replyIs(Component reply, String keyEnd) {
        return reply != null && reply.getContents() instanceof TranslatableContents t && t.getKey().endsWith(keyEnd);
    }

    /**
     * Opens the editor on a new table named after the current structure. The id can be changed before
     * saving; if a table with that id was already made, the editor opens that one instead.
     */
    public void openNewTable() {
        String path = selected == null ? "custom" : selected.id().getPath();
        ResourceLocation id = Ids.of(JustEnoughStructures.MOD_ID, "chests/" + path.substring(path.lastIndexOf('/') + 1));
        Nav.remember();
        minecraft.setScreen(new LootEditorScreen(this, id, StructureNames.lootTable(id.toString())));
    }

    /** Opens the player's notes on a structure in a popup over the browser, to write or change them. */
    private void openNotes(ResourceLocation id) {
        Nav.remember();
        showNotes(id);
    }

    private void showNotes(ResourceLocation id) {
        closePopup();
        foundIn = null;
        notes = new NotesPopup(id);
        addNotesWidgets();
    }

    /** Builds the notes popup's box and Done for the current screen size, and focuses the box. */
    private void addNotesWidgets() {
        notes.build(font, width, height, this::closeNotes);
        addWidget(notes.box);
        addWidget(notes.done);
        setFocused(notes.box);
        notes.box.setFocused(true);
    }

    /** Closes the notes popup, saving what's written. */
    private void closeNotes() {
        if (notes == null) {
            return;
        }
        notes.save();
        removeWidget(notes.box);
        removeWidget(notes.done);
        setFocused(null);
        notes = null;
    }

    /** Shows the Loot tab with {@code table} selected, as clicking its row would. */
    public void showLoot(String table) {
        info.setTab(InfoPanel.Tab.LOOT);
        selectTable(table);
    }

    public void showDetails(boolean shown) {
        info.setTab(InfoPanel.Tab.OVERVIEW);
        InfoPanel.showDetails(shown);
    }

    // ------------------------------------------------------------------ opening

    /**
     * Opens the browser on {@code structure}, or where it was last if that's null. Closing it goes back
     * to {@code parent}, or to the game if that's null.
     */
    public static void open(Screen parent, ResourceLocation structure) {
        if (structure != null) {
            startOn(structure);
        }
        Minecraft.getInstance().setScreen(new JesScreen(parent));
    }

    /** Opens the browser on {@code structure}, with {@code table} picked in its Loot tab. */
    public static void open(Screen parent, ResourceLocation structure, ResourceLocation table) {
        startOn(structure);
        JesScreen screen = new JesScreen(parent);
        screen.startTable = table.toString();
        Minecraft.getInstance().setScreen(screen);
    }

    /** Opens the browser with {@code search} typed in, on the first structure it finds. */
    public static void openSearching(Screen parent, String search) {
        JesScreen screen = new JesScreen(parent);
        screen.startSearch = search;
        Minecraft.getInstance().setScreen(screen);
    }

    // ------------------------------------------------------------------ test hooks for the scripted scenarios

    /** Makes the next opened browser start on this structure. */
    public static void startOn(ResourceLocation id) {
        lastSelected = id;
    }

    /** The loot table picked in the Loot tab, or about to be once the structure arrives, or null. */
    public String selectedTable() {
        return info.selectedTable() != null ? info.selectedTable() : pendingTable;
    }

    /** Which tab of the details panel is showing, such as "LOOT". */
    public String detailsTab() {
        return info.tab().name();
    }

    public void setSpin(boolean on) {
        ClientState.spin = on;
    }

    public Optional<int[]> structureRow(ResourceLocation id) {
        return list.rowCentre(id);
    }

    /**
     * Every row of the structure list drawn last frame, as left, top, right and bottom, by a structure's
     * id or "header:" and a mod's namespace. Test hook for the scripted scenarios.
     */
    public Map<String, int[]> listRowsDrawn() {
        return list.drawnRows();
    }

    /** What the last click on the structure list landed on, in the same names, or null. Test hook for the scripted scenarios. */
    public String listClicked() {
        return list.lastClicked();
    }

    /** The structure list's top and bottom on screen. Test hook for the scripted scenarios. */
    public int[] listBounds() {
        return list.bounds();
    }

    /** A point part of the way down the structure list's scroll bar, or the details' with {@code details}, or null without one. */
    public int[] scrollBar(boolean details, float along) {
        return details ? info.barPoint(along) : list.barPoint(along);
    }

    /** How far the structure list is scrolled, or the details with {@code details}. */
    public double scrolled(boolean details) {
        return details ? info.scrolled() : list.scrolled();
    }

    /** A point part of the way down the scroll bar of the open popup's list, or null without one. */
    public int[] popupBar(float along) {
        SidePopup side = side();
        return foundIn != null ? foundIn.barPoint(along) : side != null ? side.barPoint(along) : popup != null ? popup.barPoint(along) : null;
    }

    /** How far the open popup's list is scrolled, or -1 without one. */
    public double popupScrolled() {
        SidePopup side = side();
        return foundIn != null ? foundIn.scrolled() : side != null ? side.scrolled() : popup != null ? popup.scrolled() : -1;
    }

    /** The current structure, or null. */
    public ResourceLocation selectedId() {
        return selected == null ? null : selected.id();
    }

    /** What's typed in the search box. */
    public String searchText() {
        return search.getValue();
    }

    /** Where the details panel last drew a row that tints the preview, such as "block:minecraft:chest". */
    public Optional<int[]> highlightRow(String key) {
        return Optional.ofNullable(info.highlightRow(key));
    }

    public int[] backButton() {
        return navBar.backCentre();
    }

    public int[] forwardButton() {
        return navBar.forwardCentre();
    }

    public Optional<int[]> foundInRow(int index) {
        return foundIn == null ? Optional.empty() : foundIn.rowCentre(index);
    }

    public Optional<int[]> favouriteStar(ResourceLocation id) {
        return list.starCentre(id);
    }

    public int[] viewportCentre() {
        return new int[]{viewX + viewW / 2, viewY + viewH / 2};
    }

    public int[] searchBox() {
        return new int[]{search.getX() + search.getWidth() / 2, search.getY() + search.getHeight() / 2};
    }

    /** A point on the layer slider, {@code fraction} of the way along it. */
    public int[] sliderAt(float fraction) {
        return new int[]{slider.getX() + 4 + Math.round((slider.getWidth() - 8) * fraction), slider.getY() + slider.getHeight() / 2};
    }

    public int[] button(String name) {
        Button b = switch (name) {
            case "reroll" -> rerollButton;
            case "markers" -> markersButton;
            case "ground" -> groundButton;
            case "reset" -> resetButton;
            case "fly" -> flyButton;
            case "maximise" -> maximiseButton;
            case "locate" -> locateButton;
            case "compass" -> compassButton;
            case "config" -> configButton;
            case "reroll_loot" -> chestReroll;
            case "next" -> chestNext;
            case "done" -> chestClose;
            case "tools" -> toolsButton;
            default -> throw new IllegalArgumentException(name);
        };
        return new int[]{b.getX() + b.getWidth() / 2, b.getY() + b.getHeight() / 2};
    }

    /** The block popup's index and count, the index -1 while it shows all of them, or null without one. */
    public int[] blockPopupStep() {
        return sidePopup instanceof BlockPopup open ? new int[]{open.index, open.count} : null;
    }

    public int[] tab(String name) {
        return info.tabCentre(InfoPanel.Tab.valueOf(name.toUpperCase(Locale.ROOT)));
    }

    /** The player's notes on the Info tab, or the line asking for some, if it's showing. */
    public int[] notesSpot() {
        return info.notesSpot();
    }

    public boolean notesOpen() {
        return notes != null;
    }

    /** The notes popup's Done, or null while it isn't open. */
    public int[] notesDone() {
        return notes == null ? null : notes.doneCentre();
    }

    /** Where the marker for the first container using {@code table} is drawn, if it's on screen. */
    public Optional<int[]> marker(String table) {
        for (Marker m : markerRects) {
            if (m.container() != null && table.equals(m.container().lootTable())) {
                return Optional.of(new int[]{Math.round(m.x() + m.size() / 2f), Math.round(m.y() + m.size() / 2f)});
            }
        }
        return Optional.empty();
    }

    public Optional<int[]> oddsRow(Item item) {
        return Optional.ofNullable(info.oddsRow(item));
    }

    /** Where the open popup's list of chances drew the item's row, if it's on screen. Test hook for the scripted scenarios. */
    public Optional<int[]> popupOddsRow(Item item) {
        return popup == null ? Optional.empty() : Optional.ofNullable(popup.oddsRows.get(item));
    }

    public Optional<int[]> chestSlotWithItem() {
        if (popup == null || popup.items == null) {
            return Optional.empty();
        }
        for (int i = 0; i < popup.items.size(); i++) {
            if (!popup.items.get(i).isEmpty()) {
                return Optional.of(new int[]{popup.x + 8 + (i % 9) * 18 + 8, popup.y + 18 + (i / 9) * 18 + 8});
            }
        }
        return Optional.empty();
    }

    public boolean containerOpen() {
        return popup != null && popup.items != null;
    }

    /** The container the open popup shows, or null, as for a popup showing all of them. Test hook for the scripted scenarios. */
    public StructureSnapshot.Container shownContainer() {
        return popup == null || popup.overview() ? null : popup.container;
    }

    public boolean foundInOpen() {
        return foundIn != null;
    }

    /** The mobs the current layout places. */
    public List<Entity> placedMobs() {
        return view == null ? List.of() : List.copyOf(view.entities());
    }

    /** The mob at a point of the preview, or null. */
    public Entity mobAt(int x, int y) {
        return viewport.pick(x, y).map(StructureViewport.Hit::entity).orElse(null);
    }

    /** The preview's hover text at a point of it, or an empty list. */
    public List<Component> hoverTextAt(int x, int y) {
        return viewport.pick(x, y).map(this::hoverLines).orElse(List.of());
    }

    private StructureViewport.Hit lastHover;

    /**
     * What the preview answered the mouse with in the last frame drawn, which its tooltip is about: a
     * block or mob under the mouse, or what a marker under it stands for. Null for nothing.
     */
    public StructureViewport.Hit previewHover() {
        return lastHover;
    }

    /** Whether a marker in the preview, as last drawn, stands for {@code mob}. */
    public boolean marked(Entity mob) {
        return markerRects.stream().anyMatch(m -> m.marks(mob));
    }

    /**
     * Whether a marker in the preview, as last drawn, stands for {@code container}: one of the usual
     * markers, or a separate one while it's highlighted or a popup shows it.
     */
    public boolean marked(StructureSnapshot.Container container) {
        return markerRects.stream().anyMatch(m -> m.containers().contains(container)) || loneMarkers.contains(container.pos());
    }

    /** What the preview left out because drawing or querying it failed. */
    public List<Object> leftOut() {
        return viewport.leftOut();
    }

    /** Shows only the bottom {@code shown} layers, as dragging the slider there would. */
    public void setLayers(int shown) {
        if (view != null) {
            view.setSliceY(shown);
            updateSlider();
        }
    }

    // ------------------------------------------------------------------ popups

    private void closePopup() {
        closeNotes();
        closeToolsMenu();
        popup = null;
        sidePopup = null;
        layoutPopupButtons();
        if (tourFrom != null) {
            // Restore the earlier zoom and centre, but keep the angle the player turned to.
            StructureViewport.Camera now = viewport.camera();
            StructureViewport.Camera back = new StructureViewport.Camera(now.yaw(), now.pitch(), tourFrom.distance(),
                    tourFrom.focusX(), tourFrom.focusY(), tourFrom.focusZ(), now.moved());
            if (refitAfterTour) {
                // The zoom from before was for another size of preview: fit to this one instead.
                viewport.setCamera(back);
                viewport.refit();
            } else {
                viewport.glideTo(back);
            }
            tourFrom = null;
        }
        // Restore the layers too, if the tour cut the structure open to show something inside.
        if (tourSlice >= 0 && view != null && view.sliceY() != tourSlice) {
            view.setSliceY(tourSlice);
            updateSlider();
        }
        tourSlice = -1;
        refitAfterTour = false;
        tourZoom = 0;
    }

    private void layoutPopupButtons() {
        SidePopup side = side();
        boolean show = popup != null || side != null;
        for (Button b : new Button[]{chestReroll, chestPrev, chestNext, chestClose}) {
            if (b != null) {
                b.visible = show;
            }
        }
        if (!show || chestReroll == null) {
            return;
        }
        if (side != null) {
            // Nothing to roll: the arrows take Roll again's place.
            int rowY = side.buttonRowY(font);
            chestReroll.visible = false;
            chestPrev.setX(side.x + 6);
            chestPrev.setY(rowY);
            chestNext.setX(side.x + 28);
            chestNext.setY(rowY);
            chestPrev.active = chestNext.active = side.count > 1;
            chestClose.setX(side.x + SidePopup.WIDTH - 50);
            chestClose.setY(rowY);
            return;
        }
        int rowY = popup.buttonRowY(font);
        chestReroll.setX(popup.x + 6);
        chestReroll.setY(rowY);
        chestReroll.active = popup.table != null;
        // A table by itself has nothing to step through, so Roll again takes the arrows' space.
        boolean steps = popup.container != null;
        chestReroll.setWidth(steps ? 70 : ChestPopup.WIDTH - 12 - 48);
        chestPrev.visible = chestNext.visible = steps;
        chestPrev.setX(popup.x + 80);
        chestPrev.setY(rowY);
        chestNext.setX(popup.x + 102);
        chestNext.setY(rowY);
        chestPrev.active = chestNext.active = popup.count > 1;
        chestClose.setX(popup.x + ChestPopup.WIDTH - 50);
        chestClose.setY(rowY);
    }

    private Component containerTitle(StructureSnapshot.Container container) {
        if (container.entity()) {
            ResourceLocation id = ResourceLocation.tryParse(container.id());
            return id != null && BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                    ? Regs.value(BuiltInRegistries.ENTITY_TYPE, id).getDescription()
                    : Component.literal(container.id());
        }
        return view != null ? view.rawState(container.pos().getX(), container.pos().getY(), container.pos().getZ()).getBlock().getName()
                : Component.literal(container.id());
    }

    private int containerSize(StructureSnapshot.Container container) {
        if (view != null) {
            if (container.entity()) {
                for (Entity entity : view.entities()) {
                    if (entity instanceof Container c && entity.blockPosition().equals(container.pos())) {
                        return c.getContainerSize();
                    }
                }
            } else {
                BlockEntity be = view.blockEntities().get(container.pos());
                if (be instanceof Container c) {
                    return c.getContainerSize();
                }
                // Suspicious sand and gravel hold a single item.
                return 1;
            }
        }
        return 27;
    }

    private List<ItemStack> prefilledItems(StructureSnapshot.Container container) {
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < containerSize(container); i++) {
            items.add(ItemStack.EMPTY);
        }
        for (CompoundTag tag : result.snapshot().blockEntities()) {
            if (Nbt.getInt(tag, "x") == container.pos().getX() && Nbt.getInt(tag, "y") == container.pos().getY() && Nbt.getInt(tag, "z") == container.pos().getZ()) {
                ListTag list = Nbt.list(tag, "Items", Tag.TAG_COMPOUND);
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag item = Nbt.compound(list, i);
                    int slot = Nbt.getByte(item, "Slot") & 255;
                    if (slot < items.size()) {
                        //? if >=26.1 {
                        /*items.set(slot, ItemStack.OPTIONAL_CODEC.parse(minecraft.level.registryAccess().createSerializationContext(NbtOps.INSTANCE), item)
                                .result().orElse(ItemStack.EMPTY));
                        *///?} else if >=1.21 {
                        /*items.set(slot, ItemStack.parseOptional(minecraft.level.registryAccess(), item));
                        *///?} else {
                        items.set(slot, ItemStack.of(item));
                        //?}
                    }
                }
            }
        }
        return items;
    }

    // ------------------------------------------------------------------ rendering

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        float seconds = Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        flyFrame(seconds);
        if (FlyInput.centred()) {
            // The hidden cursor's position means nothing, so the crosshair stands in for it, and the
            // cursor just put back there is only heard of once it moves.
            mouseX = crosshairX();
            mouseY = crosshairY();
        }
        // Turns slowly while the mouse is away, and stops where it is once the mouse is over it. Only
        // the default view turns: once the player moves the camera, it stays until Reset view.
        boolean overPreview = mouseX >= viewX && mouseX < viewX + viewW && mouseY >= viewY && mouseY < viewY + viewH;
        if (ClientState.spin && view != null && !viewport.flying() && !overPreview && !(pressedInViewport && dragged)) {
            viewport.spin(seconds * 12f);
        }

        backdrop(g);
        if (sides) {
            Gui.panel(g, listX, TOP, listW, height - TOP - PAD);
            Gui.searchBox(g, listX + 6, searchY, listW - 12, 20);
            Gui.panel(g, infoX, TOP + TABS, infoW, height - TOP - PAD - TABS);
        }
        Gui.panel(g, centreX, TOP, centreW, height - TOP - PAD);

        SidePopup side = side();
        boolean popupOpen = popup != null || side != null;
        boolean anyPopup = popupOpen || foundIn != null || notes != null || toolsMenu != null;
        int mx = anyPopup ? -1 : mouseX;
        int my = anyPopup ? -1 : mouseY;
        if (sides) {
            list.render(g, font, mx, my);
            List<ResourceLocation> wanted = new ArrayList<>(list.visible());
            if (foundIn != null) {
                wanted.addAll(0, foundIn.visibleStructures());
            }
            thumbnails.tick(wanted, result == null || viewport.meshing());
        }
        renderHeader(g);
        // The preview still answers the mouse beside a container's popup, so another container can be clicked.
        boolean beside = foundIn == null && notes == null && (side != null ? !side.contains(mouseX, mouseY, font)
                : popup != null && popup.container != null && !popup.contains(mouseX, mouseY, font));
        StructureViewport.Hit hover = renderViewport(g, beside ? mouseX : mx, beside ? mouseY : my, partialTick);
        lastHover = hover;
        if (sides) {
            info.render(g, mx, my);
        }

        for (Button b : new Button[]{chestReroll, chestPrev, chestNext, chestClose}) {
            b.visible = false;
        }
        if (slider.visible) {
            // The icon sits on a dark end drawn with the slider's texture, white with a shadow like the
            // slider's numbers, so it reads the same on light panels and dark ones. The end is a pixel
            // wider than its room: the slider's left edge covers its right one, so they share a line.
            int endX = slider.getX() - LAYERS_ICON_ROOM;
            Gui.sliderTrack(g, endX, slider.getY(), LAYERS_ICON_ROOM + 1, slider.getHeight());
            Gui.icon(g, Icons.LAYERS, endX + 3, slider.getY() + 5, Icons.SMALL, Icons.SMALL,
                    slider.active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
        }
        super.render(g, mx, my, partialTick);

        ItemStack popupHover = ItemStack.EMPTY;
        if (popupOpen) {
            // Only what's cut short in the popup counts now: the rest is behind it.
            coverClipped();
            Gui.push(g);
            Gui.lift(g, 400);
            if ((side != null || popup.container != null) && view != null) {
                // The preview stays clear beside a container's, spawner's, mob's or block's popup: it's where they're shown.
                dimAround(g, viewX, viewY, viewW, viewH);
            } else {
                g.fill(0, 0, width, height, 0x88000000);
            }
            popupHover = side != null ? side.render(g, font, mouseX, mouseY) : popup.render(g, font, mouseX, mouseY);
            layoutPopupButtons();
            for (Button b : new Button[]{chestReroll, chestPrev, chestNext, chestClose}) {
                if (b.visible) {
                    Gui.render(g, b, mouseX, mouseY, partialTick);
                }
            }
            Gui.pop(g);
        }
        popupHovered = popupHover;
        if (foundIn != null) {
            coverClipped();
            Gui.push(g);
            Gui.lift(g, 400);
            g.fill(0, 0, width, height, 0x88000000);
            foundIn.render(g, font, mouseX, mouseY);
            Gui.pop(g);
        }
        if (notes != null) {
            coverClipped();
            Gui.push(g);
            Gui.lift(g, 400);
            g.fill(0, 0, width, height, 0x88000000);
            notes.render(g, font, mouseX, mouseY, partialTick);
            Gui.pop(g);
        }
        if (toolsMenu != null) {
            coverClipped();
            Gui.push(g);
            Gui.lift(g, 400);
            toolsMenu.render(g, mouseX, mouseY, partialTick);
            Gui.pop(g);
        }
        navBar.render(g, font, mouseX, mouseY, partialTick);

        if (foundIn != null || notes != null || toolsMenu != null) {
            Gui.push(g);
            Gui.lift(g, 600);
            clippedTooltip(g, mouseX, mouseY);
            Gui.pop(g);
            return;
        }
        // Above the popups, whose items are drawn a long way towards the viewer.
        Gui.push(g);
        Gui.lift(g, 600);
        renderTooltips(g, mouseX, mouseY, popupOpen, popupHover, hover);
        Gui.pop(g);
    }

    private void renderTooltips(GuiGraphics g, int mouseX, int mouseY, boolean popupOpen, ItemStack popupHover, StructureViewport.Hit hover) {
        if (popupOpen) {
            List<Component> tip = side() != null ? side().hoveredTip : popup.hoveredTip;
            if (!popupHover.isEmpty()) {
                g.renderComponentTooltip(font, itemTooltip(popupHover, popup != null ? popup.hoveredExtra : List.of()), mouseX, mouseY);
            } else if (tip != null) {
                List<FormattedCharSequence> lines = new ArrayList<>();
                tip.forEach(line -> lines.addAll(font.split(line, 220)));
                g.renderTooltip(font, lines, mouseX, mouseY);
            } else if (!clippedTooltip(g, mouseX, mouseY) && hover != null) {
                // The preview beside a container's popup, where another container can be clicked.
                g.renderComponentTooltip(font, hoverLines(hover), mouseX, mouseY);
            }
        } else if (clippedHeaderLine(mouseX, mouseY) != null) {
            g.renderTooltip(font, font.split(clippedHeaderLine(mouseX, mouseY), 240), mouseX, mouseY);
        } else if (!headerTooltip(mouseX, mouseY).isEmpty()) {
            g.renderComponentTooltip(font, headerTooltip(mouseX, mouseY), mouseX, mouseY);
        } else if (sides && !info.hoveredStack().isEmpty()) {
            g.renderComponentTooltip(font, itemTooltip(info.hoveredStack(), info.hoveredExtra()), mouseX, mouseY);
        } else if (sides && !info.hoveredText().isEmpty()) {
            g.renderComponentTooltip(font, info.hoveredText(), mouseX, mouseY);
        } else if (sides && !list.tooltip().isEmpty()) {
            g.renderComponentTooltip(font, list.tooltip(), mouseX, mouseY);
        } else if (!clippedTooltip(g, mouseX, mouseY) && hover != null) {
            g.renderComponentTooltip(font, hoverLines(hover), mouseX, mouseY);
        }
    }

    private ItemStack popupHovered = ItemStack.EMPTY;

    /** The normal item tooltip with a line saying how to find where else it turns up. */
    private List<Component> itemTooltip(ItemStack stack, List<Component> extra) {
        List<Component> lines = new ArrayList<>(getTooltipFromItem(minecraft, stack));
        lines.addAll(extra);
        lines.add(Component.translatable("screen.justenoughstructures.found_in_hint").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    /** The title rows: the mod's name, then the structure's, each in white on a dark band. */
    private void renderHeader(GuiGraphics g) {
        int bandX = centreX + 19;
        int bandW = centreW - 38;
        String top = selected == null ? title.getString() : StructureNames.mod(selected.id().getNamespace());
        String bottom = selected == null ? "" : StructureNames.structure(selected.id());
        Gui.band(g, font, top, bandX, TOP + 4, bandW - configRoom(), 13);
        Gui.band(g, font, bottom, bandX, TOP + 19, bandW, 13);
    }

    /** What the settings button takes from the end of the mod's row while it shows. */
    private int configRoom() {
        return configButton != null && configButton.visible ? CONFIG_ROOM : 0;
    }

    /** The full name when a title row had to cut it short, for its tooltip. */
    private List<Component> headerTooltip(int mouseX, int mouseY) {
        if (selected == null || mouseX < centreX + 19 || mouseX >= centreX + centreW - 19) {
            return List.of();
        }
        String name = StructureNames.structure(selected.id());
        String mod = StructureNames.mod(selected.id().getNamespace());
        int room = configRoom();
        if (mouseY >= TOP + 4 && mouseY < TOP + 17 && mouseX < centreX + centreW - 19 - room && font.width(mod) > centreW - 42 - room) {
            return List.of(Component.literal(mod));
        }
        if (mouseY >= TOP + 19 && mouseY < TOP + 32 && font.width(name) > centreW - 42) {
            return List.of(Component.literal(name));
        }
        return List.of();
    }

    /** Selects the previous or next structure in the list, or the first of the previous or next mod. */
    private void step(int dir, boolean byMod) {
        if (selected != null) {
            list.step(selected.id(), dir, byMod).ifPresent(e -> {
                Nav.remember();
                select(e, defaultSeed(e.id()));
            });
        }
    }

    private Component headerOverflow;
    private int headerRoom;
    private int headerLines = 1;

    /** The locate line under the mouse when it's cut short, to show in full as a tooltip. */
    private Component clippedHeaderLine(int mouseX, int mouseY) {
        boolean over = mouseX >= headerTextX() && mouseX < headerTextX() + headerRoom && mouseY >= viewY + 5
                && mouseY < viewY + 6 + headerLines * (font.lineHeight + 1);
        return over ? headerOverflow : null;
    }

    /** Where the buttons over the preview's top right corner start, counting only those showing. */
    private int overlayLeft() {
        int left = maximiseButton.getX();
        for (Button b : new Button[]{locateButton, compassButton}) {
            if (b != null && b.visible) {
                left = Math.min(left, b.getX());
            }
        }
        return left;
    }

    private StructureViewport.Hit renderViewport(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Gui.inset(g, viewX - 1, viewY - 1, viewW + 2, viewH + 2, Gui.Tone.SLOT_DARK);
        g.fillGradient(viewX, viewY, viewX + viewW, viewY + viewH, Gui.VIEW_TOP, Gui.VIEW_BOTTOM);
        markerRects.clear();
        loneMarkers.clear();

        if (catalogError != null) {
            centred(g, Component.translatable(catalogError));
            return null;
        }
        if (catalog == null) {
            centred(g, Component.translatable("screen.justenoughstructures.loading_list"));
            return null;
        }
        if (result == null) {
            centred(g, Component.translatable("screen.justenoughstructures.generating"));
            return null;
        }
        if (!result.succeeded()) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("screen.justenoughstructures.failed"));
            lines.add(result.reason().copy().withStyle(ChatFormatting.GRAY));
            for (Component attempt : result.attempts()) {
                lines.add(attempt.copy().withStyle(ChatFormatting.DARK_GRAY));
            }
            int cy = viewY + 10;
            for (Component line : lines) {
                cy = Gui.wrapped(g, font, line, viewX + 10, cy, viewW - 20, 0xFFE0E0E0);
            }
            return null;
        }

        // No block tooltip while the preview is being dragged around under the cursor.
        StructureViewport.Hit hover = pressedInViewport && dragged ? null : viewport.pick(mouseX, mouseY).orElse(null);
        List<BlockPos> outlines = new ArrayList<>();
        if (hover != null && hover.entity() == null) {
            outlines.add(hover.pos());
        }
        viewport.render(g, viewX, viewY, viewW, viewH, partialTick, outlines, highlight());
        // After a /reload the preview may show the structure as it was, until tick() asks for it again.
        if (!viewport.meshing() && ClientRequests.reloads() == seenReloads && !Thumbnails.has(selected.id())) {
            TextureTarget thumbnail = viewport.renderThumbnail(Thumbnails.renderSize());
            if (thumbnail != null) {
                Thumbnails.put(selected.id(), thumbnail);
            }
        }

        StructureSnapshot s = result.snapshot();
        Gui.scissor(g, viewX, viewY, viewX + viewW, viewY + viewH);
        if (markersShown()) {
            placeMarkers(s);
            for (Marker m : markerRects) {
                // Lit up like one under the mouse while a row about what it marks is hovered, as it hides the block.
                boolean over = onMarker(m, mouseX, mouseY) || highlight != null && m.spots().stream().anyMatch(spot -> highlight.contains(spot.pos()));
                boolean showing = popup != null && popup.container != null && !popup.overview() && m.containers().contains(popup.container)
                        || sidePopup instanceof SpawnerPopup open && !open.overview() && m.spawner() != null && m.marks(open.spawner.pos())
                        || sidePopup instanceof MobPopup open && !open.overview() && m.marks(open.mob);
                drawMarker(g, m.x(), m.y(), m.size(), markerIcon(s, m), showing ? SHOWING : over ? LIT : 0xFF000000, m.spots().size());
            }
        }

        markHighlighted(g);
        markShown(g, s);

        // What locate found, or why it couldn't. Failures fade after a while. It shares the top of
        // the preview with the corner buttons, so it stops short of them.
        if (locateText != null && Util.getMillis() > locateUntil) {
            locateText = null;
        }
        headerOverflow = null;
        headerLines = 1;
        if (viewport.flying() && Util.getMillis() < flySpeedUntil) {
            // 0.25, 0.5, 1, 2, 4 or 8.
            float factor = flySpeedFactor();
            String shown = factor >= 1 ? Integer.toString((int) factor) : Float.toString(factor);
            g.drawString(font, Component.translatable("screen.justenoughstructures.fly_speed", shown).getString(), headerTextX(), viewY + 6, 0xFFE0E0E0, true);
        } else if (locateText != null && picking == Picking.NONE) {
            int room = Math.max(0, overlayLeft() - 4 - headerTextX());
            headerRoom = room;
            int colour = locateFound ? 0xFF9CE89C : locateUntil == Long.MAX_VALUE ? 0xFFE0E0E0 : 0xFFFF9C9C;
            List<FormattedCharSequence> lines = room > 20 ? font.split(locateText, room) : List.of();
            int shown = Math.min(3, lines.size());
            for (int i = 0; i < shown; i++) {
                g.drawString(font, lines.get(i), headerTextX(), viewY + 6 + i * (font.lineHeight + 1), colour, true);
            }
            headerLines = Math.max(1, shown);
            headerOverflow = lines.size() > shown ? locateText : null;
        }
        if (viewport.meshing()) {
            int barW = Math.min(120, viewW - 20);
            int bx = viewX + (viewW - barW) / 2;
            int by = viewY + viewH - 12;
            String building = Component.translatable("screen.justenoughstructures.building").getString();
            Gui.small(g, font, building, viewX + (viewW - Gui.smallWidth(font, building)) / 2, by - 9, 0xFFE0E0E0);
            g.fill(bx - 1, by - 1, bx + barW + 1, by + 5, 0xFF000000);
            g.fill(bx, by, bx + (int) (barW * viewport.meshProgress()), by + 4, 0xFF7FD06A);
        } else if (picking != Picking.NONE) {
            pickingStrip(g, mouseX, mouseY);
        } else {
            Component controls = viewport.flying() ? flyHint() : Component.translatable("screen.justenoughstructures.controls");
            Gui.fineClipped(g, font, controls.getString(), viewX + 6, viewY + viewH - 3 - Gui.fineLine(font), viewW - 12, 0xFFE0E0E0);
        }
        if (FlyInput.grabbed(this)) {
            crosshair(g, crosshairX(), crosshairY());
        }
        Gui.endScissor(g);

        for (Marker m : markerRects) {
            if (onMarker(m, mouseX, mouseY)) {
                BlockPos pos = m.spots().get(0).pos();
                return new StructureViewport.Hit(pos, view.rawState(pos.getX(), pos.getY(), pos.getZ()), m.spawner() == null ? m.mob() : null);
            }
        }
        return hover;
    }

    /** Along the bottom of the preview while picking a chest or spawner: what to do, and a way out. */
    private void pickingStrip(GuiGraphics g, int mouseX, int mouseY) {
        int top = viewY + viewH - 18;
        g.fill(viewX, top, viewX + viewW, viewY + viewH, 0xFF6AB0E9);
        Component cancel = Component.translatable("gui.cancel");
        int cancelW = font.width(cancel) + 10;
        int cancelX = viewX + viewW - cancelW - 2;
        boolean over = mouseX >= cancelX && mouseX < cancelX + cancelW && mouseY >= top + 2 && mouseY < top + 16;
        Gui.buttonBackground(g, cancelX, top + 2, cancelW, 14, over ? 2 : 1);
        g.drawString(font, cancel, cancelX + 5, top + 5, 0xFFFFFFFF, true);
        pickCancel = new int[]{cancelX, top + 2, cancelW, 14};
        String text = Component.translatable(picking == Picking.CHEST ? "screen.justenoughstructures.tools.picking"
                : "screen.justenoughstructures.tools.picking_spawner").getString();
        Gui.drawClipped(g, font, text, viewX + 5, top + 5, cancelX - viewX - 10, 0xFF04263F, false);
    }

    /** Stops picking, back to Pack tools' chests or spawners. */
    private void cancelPicking() {
        Nav.remember();
        PackToolsScreen.Section section = picking == Picking.SPAWNER ? PackToolsScreen.Section.SPAWNERS : PackToolsScreen.Section.CHESTS;
        picking = Picking.NONE;
        minecraft.setScreen(new PackToolsScreen(this, section, null));
    }

    /**
     * Works out where each marker goes. Markers are all one size, set by the zoom and the preview's
     * size, and things close enough in the structure for their markers to overlap share one marker
     * with a count. Neither changes while the preview turns, only when it zooms or is resized, so
     * markers don't grow, shrink or split apart as it spins. The nearest are drawn last, on top.
     */
    private void placeMarkers(StructureSnapshot s) {
        float perBlock = Math.max(0.01f, viewport.pixelsPerBlock());
        int chestSize = markerSize();
        int smallSize = Math.round(Math.max(6f, Math.min(10f, perBlock * 0.8f)));
        double reach = chestSize * 1.5 / perBlock;
        List<List<Spot>> groups = markerGroups(s, markerKind(), reach);

        record Placed(Marker marker, float depth) {
        }
        List<Placed> placed = new ArrayList<>();
        for (List<Spot> members : groups) {
            double x = 0;
            double z = 0;
            double top = -Double.MAX_VALUE;
            boolean small = true;
            for (Spot spot : members) {
                if (spot.what() instanceof Entity mob) {
                    // Over its head, rather than at its feet.
                    x += mob.getX();
                    z += mob.getZ();
                    top = Math.max(top, mob.getY() + mob.getBbHeight() + 0.2);
                    small = false;
                } else {
                    x += spot.pos().getX() + 0.5;
                    z += spot.pos().getZ() + 0.5;
                    top = Math.max(top, spot.pos().getY() + 1.1);
                    // Suspicious sand and the like, which hold a single item, get the smaller marker.
                    small &= spot.what() instanceof StructureSnapshot.Container c && !c.entity() && !(view.blockEntities().get(c.pos()) instanceof Container);
                }
            }
            Optional<float[]> at = viewport.project(x / members.size(), top, z / members.size());
            if (at.isEmpty()) {
                continue;
            }
            int size = small ? smallSize : chestSize;
            placed.add(new Placed(new Marker(at.get()[0] - size / 2f, at.get()[1] - size, size, members), at.get()[2]));
        }
        placed.sort(Comparator.comparingDouble(pl -> -pl.depth()));
        // Only those at least partly inside the preview: the rest wouldn't show, and would take clicks
        // from the list, panels and buttons under them. None over the buttons in the preview's top
        // right corner either, which they'd hide and take clicks from.
        int cornerLeft = overlayLeft() - 1;
        int cornerBottom = viewY + 23;
        for (Placed pl : placed) {
            Marker m = pl.marker();
            boolean inside = m.x() < viewX + viewW && m.x() + m.size() > viewX && m.y() < viewY + viewH && m.y() + m.size() > viewY;
            if (inside && (m.x() + m.size() < cornerLeft || m.y() > cornerBottom)) {
                markerRects.add(m);
            }
        }
    }

    private StructureSnapshot groupedFor;
    private MarkerKind groupedKind;
    private int groupedSlice;
    private double groupedReach;
    private int groupedLeftOut;
    private List<List<Spot>> grouped = List.of();

    /** Everything a kind of marker marks in the layout on show. */
    private List<Spot> spots(StructureSnapshot s, MarkerKind kind) {
        List<Spot> out = new ArrayList<>();
        if (kind == MarkerKind.CONTAINERS) {
            for (StructureSnapshot.Container c : s.containers()) {
                // None for a chest minecart the preview left out, as for a mob.
                if (!leftOut(c)) {
                    out.add(new Spot(c.pos(), c));
                }
            }
        } else {
            s.spawners().forEach(spawner -> out.add(new Spot(spawner.pos(), spawner)));
            for (Entity entity : view.entities()) {
                // None for a mob the preview left out: its marker would stand over an empty spot.
                if (entity instanceof Mob && !viewport.leftOut(entity)) {
                    out.add(new Spot(mobBlock(entity), entity));
                }
            }
        }
        return out;
    }

    /**
     * Whether the preview left out the chest minecart or other entity a container is, which leaves
     * nothing where it stood. A container that's a block keeps its marker: the block is still drawn
     * when its block entity can't be, and from 26.1 the block alone doesn't say whether that leaves
     * anything to see, as a chest's model is empty.
     */
    private boolean leftOut(StructureSnapshot.Container container) {
        if (!container.entity() || view == null || viewport.leftOutCount() == 0) {
            return false;
        }
        for (Entity entity : view.entities()) {
            if (entity instanceof Container && entity.blockPosition().equals(container.pos())) {
                return viewport.leftOut(entity);
            }
        }
        return false;
    }

    /** {@code positions} less where containers the preview left out stood. */
    private LongSet withoutLeftOut(StructureSnapshot s, LongSet positions) {
        if (viewport.leftOutCount() == 0) {
            return positions;
        }
        LongSet out = new LongOpenHashSet(positions);
        for (StructureSnapshot.Container c : s.containers()) {
            if (leftOut(c)) {
                out.remove(c.pos().asLong());
            }
        }
        return out;
    }

    /**
     * Things close enough in the structure to share a marker. Only zooming, the preview's size, the layer
     * slider, another kind of marker or the preview leaving something out changes the answer, so it's
     * worked out again only then, not every frame.
     */
    private List<List<Spot>> markerGroups(StructureSnapshot s, MarkerKind kind, double reach) {
        if (s == groupedFor && kind == groupedKind && view.sliceY() == groupedSlice && reach == groupedReach
                && viewport.leftOutCount() == groupedLeftOut) {
            return grouped;
        }
        List<Spot> shown = new ArrayList<>();
        for (Spot spot : spots(s, kind)) {
            if (spot.pos().getY() < view.sliceY()) {
                shown.add(spot);
            }
        }
        // Sorted so a group always has the same thing first, whichever way it's facing.
        shown.sort(Comparator.comparing(Spot::pos));

        // Join things closer than about a marker and a half, and anything joined to those, so
        // markers that would touch or overlap from some angle share one.
        int[] group = new int[shown.size()];
        for (int i = 0; i < group.length; i++) {
            group[i] = i;
        }
        for (int i = 0; i < shown.size(); i++) {
            for (int j = i + 1; j < shown.size(); j++) {
                if (shown.get(i).pos().distSqr(shown.get(j).pos()) < reach * reach) {
                    int a = root(group, i);
                    int b = root(group, j);
                    group[Math.max(a, b)] = Math.min(a, b);
                }
            }
        }
        Map<Integer, List<Spot>> groups = new LinkedHashMap<>();
        for (int i = 0; i < shown.size(); i++) {
            groups.computeIfAbsent(root(group, i), k -> new ArrayList<>()).add(shown.get(i));
        }
        grouped = List.copyOf(groups.values());
        groupedFor = s;
        groupedKind = kind;
        groupedSlice = view.sliceY();
        groupedReach = reach;
        groupedLeftOut = viewport.leftOutCount();
        return grouped;
    }

    private static int root(int[] group, int i) {
        while (group[i] != i) {
            group[i] = group[group[i]];
            i = group[i];
        }
        return i;
    }

    private void centred(GuiGraphics g, Component text) {
        List<FormattedCharSequence> lines = font.split(text, viewW - 30);
        int y = viewY + (viewH - lines.size() * (font.lineHeight + 1)) / 2;
        for (FormattedCharSequence line : lines) {
            g.drawString(font, line, viewX + (viewW - font.width(line)) / 2, y, 0xFFE0E0E0, false);
            y += font.lineHeight + 1;
        }
    }

    /** Short by default; with advanced tooltips on (F3+H) it adds block states, ids and positions. */
    private List<Component> hoverLines(StructureViewport.Hit hit) {
        List<Component> lines = new ArrayList<>();
        StructureSnapshot.Container container = containerAt(hit);
        boolean details = Gui.advanced();
        if (hit.entity() != null) {
            lines.add(StructureNames.mobName(hit.entity()));
        } else {
            BlockState state = hit.state();
            lines.add(state.getBlock().getName());
            if (details) {
                for (Property<?> property : state.getProperties()) {
                    lines.add(Component.literal(property.getName() + ": " + state.getValue(property)).withStyle(ChatFormatting.GRAY));
                }
            }
        }
        int grouped = markerAt(hit.pos());
        if (container != null) {
            if (container.lootTable() != null) {
                lines.add(Component.translatable("screen.justenoughstructures.hover_loot", StructureNames.lootTable(container.lootTable())).withStyle(ChatFormatting.AQUA));
            }
            if (grouped > 1) {
                lines.add(Component.translatable("screen.justenoughstructures.hover_grouped", grouped).withStyle(ChatFormatting.GRAY));
            }
        }
        StructureSnapshot.Spawner spawner = container == null ? spawnerAt(hit) : null;
        if (spawner != null) {
            lines.add(spawns(spawner).withStyle(ChatFormatting.AQUA));
        }
        ResourceLocation id = hit.entity() != null ? BuiltInRegistries.ENTITY_TYPE.getKey(hit.entity().getType())
                : BuiltInRegistries.BLOCK.getKey(hit.state().getBlock());
        if (details) {
            if (container != null && container.lootTable() != null) {
                lines.add(Component.literal(container.lootTable()).withStyle(ChatFormatting.DARK_GRAY));
            }
            lines.add(Component.literal(id + "  " + hit.pos().toShortString()).withStyle(ChatFormatting.DARK_GRAY));
        }
        lines.add(Component.literal(StructureNames.mod(id.getNamespace())).withStyle(ChatFormatting.BLUE, ChatFormatting.ITALIC));
        return lines;
    }

    /** "Spawns Zombie", or what a spawner with no mob or a mix of them makes. */
    private static MutableComponent spawns(StructureSnapshot.Spawner spawner) {
        if (spawner.mob().isEmpty()) {
            return Component.translatable("screen.justenoughstructures.hover_spawns_nothing");
        }
        Component mob = StructureNames.mob(spawner.mob());
        return spawner.others() > 0 ? Component.translatable("screen.justenoughstructures.hover_spawns_mix", mob, spawner.others())
                : Component.translatable("screen.justenoughstructures.hover_spawns", mob);
    }

    /**
     * Opens what a marker stands for: its container, its spawner or its mob. One standing for several
     * containers or mobs opens all of them. Returns whether one opened.
     */
    private boolean openMarker(Marker m) {
        if (m.container() != null) {
            List<StructureSnapshot.Container> containers = m.containers();
            openContainer(containers.get(0), containers.size() > 1);
            return true;
        }
        if (m.spawner() != null) {
            openSpawnerPopup(m.spawner(), false);
            return true;
        }
        if (m.mob() != null) {
            List<Entity> mobs = m.mobs();
            openMobPopup(mobs.get(0), mobs.size() > 1);
            return true;
        }
        return false;
    }

    /** What a marker shows: its container's item, a spawner, or the mob's egg or item. */
    private ItemStack markerIcon(StructureSnapshot s, Marker m) {
        Spot first = m.spots().get(0);
        if (first.what() instanceof StructureSnapshot.Container c) {
            return InfoPanel.containerIcon(s, c);
        }
        if (first.what() instanceof Entity mob) {
            return mobIcon(mob);
        }
        return MOB_MARKERS_ICON;
    }

    /** A mob's spawn egg, or the item that stands for it. */
    private static ItemStack mobIcon(Entity mob) {
        ItemStack icon = InfoPanel.entityIcon(mob.getType());
        return icon.isEmpty() ? MOB_MARKERS_ICON : icon;
    }

    private MarkerKind markerKind() {
        if (picking != Picking.NONE) {
            return picking == Picking.SPAWNER ? MarkerKind.MOBS : MarkerKind.CONTAINERS;
        }
        if (side() != null) {
            return MarkerKind.MOBS;
        }
        if (popup != null && popup.container != null) {
            return MarkerKind.CONTAINERS;
        }
        return info != null && info.tab() == InfoPanel.Tab.ENTITIES ? MarkerKind.MOBS : MarkerKind.CONTAINERS;
    }

    /** Markers show when they're on, or always while picking something for Pack tools, but not for loot kept secret. */
    private boolean markersShown() {
        return picking != Picking.NONE || ClientState.markers && !markersSecret();
    }

    /** Container markers mean nothing for a structure whose loot is kept secret. */
    private boolean markersSecret() {
        return lootSecret() && markerKind() == MarkerKind.CONTAINERS;
    }

    /** How many containers the marker covering {@code pos} stands for, or 0. */
    private int markerAt(BlockPos pos) {
        for (Marker m : markerRects) {
            for (StructureSnapshot.Container c : m.containers()) {
                if (c.pos().equals(pos)) {
                    return m.containers().size();
                }
            }
        }
        return 0;
    }

    /** Whether the mouse is on a marker. Only its part inside the preview counts, as that's all that shows. */
    private boolean onMarker(Marker m, double mouseX, double mouseY) {
        return m.contains(mouseX, mouseY) && viewport.contains(mouseX, mouseY);
    }

    /**
     * With a container's, spawner's, mob's or block's popup open, opens the container, spawner or mob
     * under the mouse in the preview instead, by its marker or by itself. False if there's none.
     */
    private boolean openClicked(double mouseX, double mouseY) {
        boolean beside = side() != null || popup != null && popup.container != null;
        if (!beside || view == null || !viewport.contains(mouseX, mouseY)) {
            return false;
        }
        for (Marker m : markerRects) {
            if (m.contains(mouseX, mouseY) && openMarker(m)) {
                Gui.clickSound();
                return true;
            }
        }
        return openPicked(viewport.pick(mouseX, mouseY));
    }

    /** Opens the container, spawner or mob the mouse is on in the preview. False if it's on none of them. */
    private boolean openPicked(Optional<StructureViewport.Hit> hit) {
        StructureSnapshot.Container clicked = hit.map(this::containerAt).orElse(null);
        if (clicked != null) {
            openContainer(clicked);
            return true;
        }
        StructureSnapshot.Spawner spawner = hit.map(this::spawnerAt).orElse(null);
        if (spawner != null) {
            openSpawnerPopup(spawner, false);
            return true;
        }
        Entity mob = hit.map(StructureViewport.Hit::entity).orElse(null);
        if (mob != null) {
            openMobPopup(mob, false);
            return true;
        }
        return false;
    }

    private StructureSnapshot.Container containerAt(StructureViewport.Hit hit) {
        if (result == null || !result.succeeded()) {
            return null;
        }
        for (StructureSnapshot.Container c : result.snapshot().containers()) {
            if (c.pos().equals(hit.pos()) && c.entity() == (hit.entity() != null)) {
                return c;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ input

    // What takes a click at a point takes the narration there too, in the same order.
    @Override
    NarrationSupplier narrationAt(double mouseX, double mouseY) {
        if (FlyInput.grabbed(this)) {
            // The hidden cursor is over nothing in particular, so the narrator says how to fly instead.
            return Narration.row(Component.translatable("screen.justenoughstructures.fly_narration", flyHint()));
        }
        if (toolsMenu != null) {
            // Its buttons are widgets, and narrate themselves.
            return null;
        }
        NarrationSupplier bar = navBar.narrationAt(mouseX, mouseY);
        if (bar != null || notes != null) {
            return bar;
        }
        if (foundIn != null) {
            return foundIn.contains(mouseX, mouseY) ? foundIn.narrationAt(mouseX, mouseY) : null;
        }
        SidePopup side = side();
        if (picking != Picking.NONE && popup == null && side == null && pickCancel != null && mouseX >= pickCancel[0] && mouseX < pickCancel[0] + pickCancel[2]
                && mouseY >= pickCancel[1] && mouseY < pickCancel[1] + pickCancel[3]) {
            return Narration.button(Component.translatable("gui.cancel"));
        }
        if (side != null || popup != null) {
            NarrationSupplier link = side instanceof SpawnerPopup ? side.narrationAt(mouseX, mouseY) : popup != null ? popup.narrationAt(mouseX, mouseY) : null;
            if (link != null) {
                return link;
            }
            // Markers beside the popup only open something while it's about a thing in the preview;
            // beside a loot table's own popup, a click there closes it.
            boolean inside = side != null ? side.contains(mouseX, mouseY, font) : popup.contains(mouseX, mouseY, font);
            boolean beside = side != null || popup.container != null;
            return inside || !beside ? null : markerNarration(mouseX, mouseY);
        }
        NarrationSupplier marker = markerNarration(mouseX, mouseY);
        // The screen's widgets come next, and narrate themselves.
        if (marker != null || !sides || getChildAt(mouseX, mouseY).isPresent()) {
            return marker;
        }
        NarrationSupplier row = list.narrationAt(mouseX, mouseY);
        return row != null ? row : info.narrationAt(mouseX, mouseY);
    }

    /** What the narrator reads for the marker at a point, or null: what it stands for, and how many when it's several. */
    private NarrationSupplier markerNarration(double mouseX, double mouseY) {
        if (result == null || !result.succeeded() || view == null) {
            return null;
        }
        for (Marker m : markerRects) {
            if (onMarker(m, mouseX, mouseY)) {
                Component name = m.container() == null && m.spawner() == null && m.mob() != null ? m.mob().getName()
                        : markerIcon(result.snapshot(), m).getHoverName();
                int count = m.spots().size();
                return Narration.button(count > 1 ? Component.translatable("screen.justenoughstructures.name_times", name, count) : name);
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (FlyInput.grabbed(this)) {
            // Flying, with the cursor hidden where its position means nothing, every press is fly
            // mode's. Letting go of the left button opens what's at the crosshair.
            if (button >= 0 && button < 32) {
                flyPresses |= 1 << button;
            }
            return true;
        }
        // A click outside the search unfocuses it, as with any text box, so the next keys go to the
        // browser again (like R for a new layout) instead of typing.
        if (search.isFocused() && !search.isMouseOver(mouseX, mouseY)) {
            setFocused(null);
        }
        // The list of Pack tools' tabs takes every click while it's open: one anywhere else closes it.
        if (toolsMenu != null) {
            if (!toolsMenu.click(mouseX, mouseY, button)) {
                closeToolsMenu();
            }
            return true;
        }
        if (navBar.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        // The notes take every click while they're open: one outside closes them and saves what's written.
        if (notes != null) {
            if (!notes.contains(mouseX, mouseY)) {
                closeNotes();
            } else if (notes.done.isMouseOver(mouseX, mouseY)) {
                Gui.click(notes.done, mouseX, mouseY, button);
            } else if (notes.box.isMouseOver(mouseX, mouseY) && Gui.click(notes.box, mouseX, mouseY, button)) {
                setFocused(notes.box);
                setDragging(button == InputConstants.MOUSE_BUTTON_LEFT);
            }
            return true;
        }
        if (foundIn != null) {
            if (foundIn.contains(mouseX, mouseY)) {
                heldBar = button == InputConstants.MOUSE_BUTTON_LEFT ? foundIn.grabBar(mouseX, mouseY) : null;
                if (heldBar != null) {
                    return true;
                }
                foundIn.click(mouseX, mouseY).ifPresent(this::pickFromFoundIn);
            } else {
                foundIn = null;
            }
            return true;
        }
        SidePopup side = side();
        if (picking != Picking.NONE && popup == null && side == null && pickCancel != null && button == InputConstants.MOUSE_BUTTON_LEFT && mouseX >= pickCancel[0] && mouseX < pickCancel[0] + pickCancel[2]
                && mouseY >= pickCancel[1] && mouseY < pickCancel[1] + pickCancel[3]) {
            Gui.clickSound();
            cancelPicking();
            return true;
        }
        if (side != null) {
            for (Button b : new Button[]{chestPrev, chestNext, chestClose}) {
                if (b.visible && b.isMouseOver(mouseX, mouseY)) {
                    return Gui.click(b, mouseX, mouseY, button);
                }
            }
            heldBar = button == InputConstants.MOUSE_BUTTON_LEFT ? side.grabBar(mouseX, mouseY) : null;
            if (heldBar != null) {
                return true;
            }
            SpawnerPopup.Action action = side instanceof SpawnerPopup open ? open.actionAt(mouseX, mouseY) : null;
            if (action != null) {
                spawnerAction((SpawnerPopup) side, action);
                return true;
            }
            if (!side.contains(mouseX, mouseY, font)) {
                if (view != null && viewport.contains(mouseX, mouseY)) {
                    // As beside a container's popup: a drag turns around the spawner or mob, a click
                    // opens what's under it or closes the popup.
                    pressedInViewport = true;
                    viewport.pressed();
                    dragged = false;
                } else {
                    closePopup();
                }
            } else if (!popupHovered.isEmpty()) {
                openFoundIn(popupHovered);
            }
            return true;
        }
        if (popup != null) {
            for (Button b : new Button[]{chestReroll, chestPrev, chestNext, chestClose}) {
                if (b.visible && b.isMouseOver(mouseX, mouseY)) {
                    return Gui.click(b, mouseX, mouseY, button);
                }
            }
            heldBar = button == InputConstants.MOUSE_BUTTON_LEFT ? popup.grabBar(mouseX, mouseY) : null;
            if (heldBar != null) {
                return true;
            }
            ChestPopup.Action action = popup.actionAt(mouseX, mouseY);
            if (action != null) {
                popupAction(popup, action);
                return true;
            }
            if (!popup.contains(mouseX, mouseY, font)) {
                if (popup.container != null && view != null && viewport.contains(mouseX, mouseY)) {
                    // In the preview beside a container's popup: a drag turns the camera around the
                    // container, and a click opens the container under it or closes the popup.
                    pressedInViewport = true;
                    viewport.pressed();
                    dragged = false;
                } else {
                    closePopup();
                }
            } else if (!popupHovered.isEmpty()) {
                openFoundIn(popupHovered);
            }
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT) {
            for (Marker m : markerRects) {
                if (onMarker(m, mouseX, mouseY) && openMarker(m)) {
                    Gui.clickSound();
                    return true;
                }
            }
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == InputConstants.MOUSE_BUTTON_LEFT) {
            if (sides) {
                // Checked before the list's rows, which extend under its bar.
                HeldBar bar = list.grabBar(mouseX, mouseY);
                heldBar = bar != null ? bar : info.grabBar(mouseX, mouseY);
                if (heldBar != null) {
                    return true;
                }
            }
            Optional<StructureList.Pick> clicked = sides ? list.click(mouseX, mouseY) : Optional.empty();
            if (clicked.isPresent()) {
                StructureList.Pick pick = clicked.get();
                if (pick.entry() != null && pick.entry() != selected) {
                    Nav.remember();
                    select(pick.entry(), defaultSeed(pick.entry().id()));
                } else if (!pick.item().isEmpty()) {
                    openFoundIn(pick.item());
                }
                return true;
            }
            if (sides && info.click(mouseX, mouseY)) {
                return true;
            }
        }
        if (view != null && mouseX >= viewX && mouseX < viewX + viewW && mouseY >= viewY && mouseY < viewY + viewH) {
            pressedInViewport = true;
            viewport.pressed();
            dragged = false;
            setFocused(null);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (FlyInput.grabbed(this)) {
            // The camera turns with the mouse anyway, held button or not.
            return true;
        }
        if (notes != null) {
            return super.mouseDragged(mouseX, mouseY, button, dx, dy);
        }
        if (heldBar != null) {
            heldBar.dragTo(mouseY);
            return true;
        }
        if (pressedInViewport) {
            dragged |= Math.abs(dx) + Math.abs(dy) > 0.5;
            if (popup != null || side() != null) {
                // Only turning: moving would take the container out of the middle.
                viewport.rotate(dx, dy);
            } else if (button == InputConstants.MOUSE_BUTTON_RIGHT || button == InputConstants.MOUSE_BUTTON_MIDDLE || hasShiftDown()) {
                viewport.pan(dx, dy);
            } else {
                viewport.rotate(dx, dy);
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (FlyInput.grabbed(this)) {
            boolean ours = button >= 0 && button < 32 && (flyPresses & 1 << button) != 0;
            if (ours) {
                flyPresses &= ~(1 << button);
                if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                    openAtCrosshair();
                }
                return true;
            }
            // Pressed before flying, like the click on the fly button: let go of it as usual, though
            // at the crosshair, as the cursor's position means nothing now.
            mouseX = crosshairX();
            mouseY = crosshairY();
        }
        if (notes != null) {
            return super.mouseReleased(mouseX, mouseY, button);
        }
        if (heldBar != null) {
            heldBar.letGo();
            heldBar = null;
            return true;
        }
        if (pressedInViewport) {
            pressedInViewport = false;
            if (popup != null || side() != null) {
                if (!dragged && (button != InputConstants.MOUSE_BUTTON_LEFT || !openClicked(mouseX, mouseY))) {
                    closePopup();
                }
            } else if (!dragged && button == InputConstants.MOUSE_BUTTON_LEFT) {
                openPicked(viewport.pick(mouseX, mouseY));
            }
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    /** Zooms on what a popup has the camera turned to, and keeps the zoom for the next one the arrows go to. */
    private void zoomOnTour(double delta) {
        viewport.zoom(delta);
        if (tourFrom != null) {
            tourZoom = viewport.targetDistance();
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (FlyInput.grabbed(this)) {
            stepFlySpeed(delta);
            return true;
        }
        if (toolsMenu != null) {
            return true;
        }
        if (notes != null) {
            if (notes.contains(mouseX, mouseY)) {
                super.mouseScrolled(mouseX, mouseY, delta);
            }
            return true;
        }
        if (foundIn != null) {
            foundIn.scroll(delta);
            return true;
        }
        // With a popup open, the wheel over the preview zooms on what's being looked at, wherever a drag
        // would turn around it; anywhere else it scrolls the popup.
        if (side() != null) {
            if (!side().contains(mouseX, mouseY, font) && view != null && viewport.contains(mouseX, mouseY)) {
                zoomOnTour(delta);
            } else {
                side().scroll(mouseX, mouseY, delta);
            }
            return true;
        }
        if (popup != null) {
            if (popup.container != null && !popup.contains(mouseX, mouseY, font) && view != null && viewport.contains(mouseX, mouseY)) {
                zoomOnTour(delta);
            } else {
                popup.scroll(mouseX, mouseY, delta);
            }
            return true;
        }
        if (view != null && viewport.contains(mouseX, mouseY)) {
            viewport.zoom(delta);
            return true;
        }
        return (sides && (list.scroll(mouseX, mouseY, delta) || info.scroll(mouseX, mouseY, delta))) || super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        // The list of Pack tools' tabs takes every key while it's open: the arrows and Tab go through it.
        if (toolsMenu != null) {
            if (key == InputConstants.KEY_ESCAPE) {
                closeToolsMenu();
            } else if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN || key == InputConstants.KEY_TAB) {
                boolean up = key == InputConstants.KEY_UP || key == InputConstants.KEY_TAB && (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
                setFocused(toolsMenu.next(getFocused(), up ? -1 : 1));
            } else if (key == InputConstants.KEY_SPACE || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                super.keyPressed(key, scanCode, modifiers);
            }
            return true;
        }
        // While the notes are open, keys type into the box instead of working as the browser's shortcuts, and Escape closes them.
        if (notes != null) {
            if (key == InputConstants.KEY_ESCAPE) {
                closeNotes();
            } else if (key != InputConstants.KEY_TAB) {
                super.keyPressed(key, scanCode, modifiers);
            }
            return true;
        }
        if (key == InputConstants.KEY_ESCAPE && foundIn != null) {
            foundIn = null;
            return true;
        }
        if (key == InputConstants.KEY_ESCAPE && (popup != null || side() != null)) {
            closePopup();
            return true;
        }
        if (key == InputConstants.KEY_ESCAPE && picking != Picking.NONE) {
            picking = Picking.NONE;
            return true;
        }
        if (key == InputConstants.KEY_ESCAPE && viewport.flying()) {
            stopFlying(true);
            return true;
        }
        if (FlyInput.grabbed(this) && (FlyInput.movementKey(key) || key == InputConstants.KEY_SPACE || key == InputConstants.KEY_RETURN
                || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_TAB)) {
            // The movement keys are read each frame, and win over the browser's own shortcuts while
            // flying. Space, Return and Tab would work whichever button has the keyboard.
            return true;
        }
        if (key == InputConstants.KEY_F && !search.isFocused() && popup == null && side() == null && foundIn == null && picking == Picking.NONE) {
            toggleFlying();
            return true;
        }
        if (key == InputConstants.KEY_U && !search.isFocused()) {
            ItemStack hovered = popup != null || side() != null ? popupHovered : info.hoveredStack();
            if (!hovered.isEmpty()) {
                openFoundIn(hovered);
                return true;
            }
        }
        // Up and Down go through the list as it's shown now, while typing in the search too.
        if ((key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) && popup == null && side() == null && foundIn == null) {
            list.next(selected == null ? null : selected.id(), key == InputConstants.KEY_DOWN ? 1 : -1).ifPresent(e -> {
                if (e != selected) {
                    Nav.remember();
                    select(e, defaultSeed(e.id()));
                }
                list.revealKeyRow();
            });
            return true;
        }
        if (search.isFocused()) {
            if (key == InputConstants.KEY_RETURN) {
                list.firstShown().filter(e -> e != selected).ifPresent(e -> {
                    Nav.remember();
                    select(e, defaultSeed(e.id()));
                });
                return true;
            }
            return super.keyPressed(key, scanCode, modifiers);
        }
        if (key == InputConstants.KEY_R && popup == null && side() == null) {
            reroll();
            return true;
        }
        if (navBar.keyPressed(key, modifiers)) {
            return true;
        }
        boolean used = super.keyPressed(key, scanCode, modifiers);
        if (toolsMenu != null) {
            // Opened with the keyboard, so it starts on its first tab.
            setFocused(toolsMenu.next(null, 1));
        }
        return used;
    }

    @Override
    public boolean isPauseScreen() {
        // The integrated server has to keep running to send previews back.
        return false;
    }

    @Override
    public void removed() {
        // Another screen is opening, or the world is showing again: the mouse is given back now, as
        // nothing else would. If the game has taken it already, it's left to the game.
        stopFlying(true);
        if (notes != null) {
            notes.save();
        }
        viewport.close();
        thumbnails.close();
        clearHighlight();
        // A big preview can be hundreds of megabytes; don't keep it around once the screen's gone.
        // Coming back to it, from the loot editor say, fetches it again.
        dropped = dropped || result != null;
        view = null;
        result = null;
        groupedFor = null;
        grouped = List.of();
        super.removed();
    }


    private Component groundLabel() {
        return Component.translatable(ClientState.ground ? "screen.justenoughstructures.ground_on" : "screen.justenoughstructures.ground_off");
    }

    private Component markersLabel() {
        if (markersSecret()) {
            return Component.translatable("screen.justenoughstructures.markers_secret");
        }
        return Component.translatable(ClientState.markers ? "screen.justenoughstructures.markers_on" : "screen.justenoughstructures.markers_off");
    }

    /** Only there while the player holds a compass it can open. Ctrl-click is mentioned when the server can do it. */
    private void updateCompassButton() {
        if (compassButton == null) {
            return;
        }
        compassButton.visible = selected != null && CompassLink.get().holding(minecraft.player);
        boolean pointing = ClientRequests.canPointCompass();
        if (!Boolean.valueOf(pointing).equals(compassPointing)) {
            compassPointing = pointing;
            Component label = Component.translatable("screen.justenoughstructures.compass_open");
            if (pointing) {
                label = label.copy().append("\n").append(Component.translatable("screen.justenoughstructures.compass_point_hint")
                        .withStyle(ChatFormatting.GRAY));
            }
            compassButton.setLabel(label);
        }
    }

    /**
     * Only in single player, where a mod's settings are this world's, and only when the mod the row
     * names has a settings screen. Which mod that is is worked out once per structure.
     */
    private void updateConfigButton() {
        if (selected != configFor) {
            configFor = selected;
            configMod = selected == null || !minecraft.hasSingleplayerServer() ? null : ConfigScreens.modFor(selected);
            if (configMod != null) {
                configButton.setLabel(Component.translatable("screen.justenoughstructures.config", JustEnoughStructures.modName(configMod))
                        .append("\n").append(Component.translatable("screen.justenoughstructures.config_hint").withStyle(ChatFormatting.GRAY)));
            }
        }
        configButton.visible = configMod != null;
    }

    /**
     * Opens a mod's settings screen, from the mod's row or the Info tab. Closing it comes back here.
     * One that can't be opened says so over the preview.
     */
    private void openSettings(String mod) {
        ConfigScreens screens = ConfigScreens.get();
        if (mod == null || screens == null) {
            return;
        }
        try {
            Screen screen = screens.open(mod, this);
            if (screen != null) {
                picking = Picking.NONE;
                minecraft.setScreen(screen);
                return;
            }
        } catch (Throwable t) {
            JesLog.warnOnce("config_screen_" + mod, "Couldn't open the settings screen of {}", mod, t);
            // A screen that broke as it opened is replaced by this one again.
            if (minecraft.screen != this) {
                minecraft.setScreen(this);
            }
        }
        locateText = Component.translatable("screen.justenoughstructures.config_failed", JustEnoughStructures.modName(mod));
        locateFound = false;
        locateUntil = Util.getMillis() + LOCATE_FAILURE_MILLIS;
    }

    /** Ctrl-click: the compass starts searching straight away, and the browser gets out of the way. */
    private void pointCompass() {
        if (selected == null) {
            return;
        }
        ResourceLocation id = selected.id();
        ClientRequests.pointCompass(id).thenAccept(reply -> {
            if (reply.getContents() instanceof TranslatableContents t && t.getKey().endsWith("compass_now_searching")) {
                minecraft.gui.setOverlayMessage(reply, false);
                minecraft.setScreen(null);
                return;
            }
            if (selected != null && selected.id().equals(id)) {
                locateText = reply;
                locateFound = false;
                locateUntil = Util.getMillis() + LOCATE_FAILURE_MILLIS;
            }
        });
    }

    private void openInCompass() {
        if (selected != null && !CompassLink.get().open(minecraft.player, selected.id())) {
            locateText = Component.translatable("screen.justenoughstructures.compass_cant_open");
            locateFound = false;
            locateUntil = Util.getMillis() + LOCATE_FAILURE_MILLIS;
        }
    }

    /** Whether the selected structure keeps its loot locations secret, so its previews come without loot. */
    private boolean lootSecret() {
        return selected != null && selected.info().hideLootLocations();
    }

    /**
     * Updates the markers button's label when what markers mark changes, such as with the tab. For a
     * structure whose loot is secret, container markers mean nothing, so the label says that instead.
     */
    private void updateMarkersButton() {
        String now = markersSecret() + "|" + markerKind();
        if (!now.equals(markersFor)) {
            markersFor = now;
            markersButton.setLabel(markersLabel());
        }
        markersButton.active = !markersSecret();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Pack tools' button at the end of the tabs: a wrench, and its name when there's room. */
    private static final class ToolsButton extends JesButton {
        ToolsButton(int x, int y, int width, OnPress onPress) {
            super(x, y, width, 18, Component.translatable("screen.justenoughstructures.tools.title"), onPress);
            setTooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.tools.title")));
        }

        @Override
        public void renderString(GuiGraphics g, net.minecraft.client.gui.Font font, int colour) {
            int labelW = 12 + 3 + font.width(getMessage());
            boolean label = labelW + 4 <= getWidth();
            int contentW = label ? labelW : 12;
            int x = getX() + (getWidth() - contentW) / 2;
            Gui.blit(g, PackToolsScreen.WRENCH, x, getY() + 3, 0, 0, 12, 12, 12, 12);
            if (label) {
                g.drawString(font, getMessage(), x + 15, getY() + 5, colour, true);
            }
        }
    }

    /** The small button joined to the end of Pack tools' own: an arrow pointing down at the list it opens. */
    private static final class ToolsArrow extends JesButton {
        static final int WIDTH = 12;

        ToolsArrow(int x, int y, OnPress onPress) {
            super(x, y, WIDTH, 18, Component.translatable("screen.justenoughstructures.tools.open_structure"), onPress);
            setTooltip(Tooltip.create(getMessage()));
        }

        @Override
        public void renderString(GuiGraphics g, net.minecraft.client.gui.Font font, int colour) {
            Gui.icon(g, Icons.DROPDOWN, getX() + 2, getY() + 7, Icons.DROPDOWN_W, Icons.DROPDOWN_H, colour, true);
        }
    }
}
