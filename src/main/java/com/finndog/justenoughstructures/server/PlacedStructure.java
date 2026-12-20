package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.capture.EditLayout;
import com.finndog.justenoughstructures.capture.SandboxTerrain;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplatePaletteAccessor;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.MobPatches;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A structure placed in an edit plot as its templates are, the way a structure block loads one: no
 * processors, so jigsaw and structure blocks stay, and every spot inside a template's box that the
 * template leaves empty shown as a structure void. Under it is a floor of barrier blocks, one layer
 * where the top of the ground the preview built it on was; around the templates is what the structure's code built itself, as the preview had it.
 * Laid out with the preview's own seed, so it's the same structure the preview shows, moved to the
 * middle of the plot.
 *
 * <p>East of it is the grid: every template the structure can use, once for each palette, unturned, in
 * rows sorted by id. A grid cell is one more copy of its template, so an edit in it reaches the
 * structure's copies and the other way round.
 */
public final class PlacedStructure {
    /** How far past the structure its floor reaches. */
    private static final int GROUND_MARGIN = 8;
    /** How far east of the structure the grid starts, the space between its cells, and how long a row of it runs. */
    private static final int GRID_GAP = 16;
    private static final int CELL_GAP = 4;
    private static final int ROW_LENGTH = 256;
    /** No shape updates: a block placed next to another must not change it, so each piece shows its template exactly, as real generation does. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    public static final int CODE_BUILT_COLOUR = 0x9A9A9A;
    /** Turns of the colour wheel between one template's colour and the next: the golden ratio, so hues never line up. */
    private static final double HUE_STEP = 0.6180339887498949;
    /** Brightness and saturation steps, gone through slowly so templates next in line differ by hue first. */
    private static final float[] VALUES = {1.0F, 0.78F, 0.6F};
    private static final float[] SATURATIONS = {0.75F, 0.5F};

    private final EditLayout layout;
    private final int dx;
    /** How far it's lifted, a whole number of chunk sections, so nothing is below the dimension's floor. */
    private final int dy;
    private final int dz;
    /** The lowest and highest y a block can be at in the edit dimension. */
    private final int bottom;
    private final int top;
    private final List<Piece> pieces;
    private final List<BoundingBox> codeBuilt;
    private final BoundingBox area;
    /** Where the structure stands, without the grid beside it. */
    private final BoundingBox shown;
    /** What was placed outside the templates (ground, code-built pieces), to tell changes there. */
    private final Long2ObjectOpenHashMap<BlockState> outside = new Long2ObjectOpenHashMap<>();
    /** What the blocks in {@link #outside} that hold data were placed with. */
    private final Long2ObjectOpenHashMap<CompoundTag> outsideData = new Long2ObjectOpenHashMap<>();
    /** Spots whose changes have been saved: what they hold now counts as unchanged. */
    private final Long2ObjectOpenHashMap<BlockState> saved = new Long2ObjectOpenHashMap<>();
    /** What the blocks in {@link #saved} held then, for those that hold data. */
    private final Long2ObjectOpenHashMap<CompoundTag> savedData = new Long2ObjectOpenHashMap<>();
    /** Spots whose data was changed by hand to something other than it should be. */
    private final LongOpenHashSet editedData = new LongOpenHashSet();
    /** What spots held after they were last changed by hand, until they're saved. */
    private final Long2ObjectOpenHashMap<CompoundTag> changedData = new Long2ObjectOpenHashMap<>();
    /** Containers whose loot the game rolled, as when a player opened one, for as long as nobody changed what it rolled. */
    private final Long2ObjectOpenHashMap<Rolled> rolled = new Long2ObjectOpenHashMap<>();
    /** Furnaces the game lit or put out, and whether each was lit before it did. */
    private final Long2BooleanOpenHashMap litBefore = new Long2BooleanOpenHashMap();
    /** The mobs in the pieces as last placed or saved, by their ids, each as it would be taken out. */
    private final Map<UUID, MobChange> mobs = new HashMap<>();
    /** The piece that placed each of the structure's own mobs, by their ids, which overlapping boxes don't tell. */
    private final Map<UUID, Piece> placedBy = new HashMap<>();
    /** The data of those of them that were added to their template rather than its own, by their ids. */
    private final Map<UUID, CompoundTag> placedAdded = new HashMap<>();
    /** Those mobs themselves, which the level doesn't show while their chunk doesn't tick its entities yet. */
    private final Map<UUID, Mob> placedMobs = new HashMap<>();
    /** The templates' own mobs taken out of copies of their piece and saved. */
    private final List<Gone> savedGone = new ArrayList<>();
    /** Each template's outline colour. */
    private final Map<ResourceLocation, Integer> colours;
    /** Every spot inside a template's box, with the piece that owns it and what it held as placed. Worked out when first wanted. */
    private Long2ObjectOpenHashMap<Change> spots;
    /**
     * The spots in the pieces that hold something other than they should, kept up to date from each
     * change noted in the plot and found again by every full look ({@link #changes}).
     */
    private final LongOpenHashSet differing = new LongOpenHashSet();
    /** The templates the grid shows, by id, and the plot it has to fit in, to lay it out the same way again. */
    private final Map<ResourceLocation, StructureTemplate> gridTemplates;
    private final BoundingBox plot;
    private final List<Piece> grid;
    /** Grid cells left out as they'd reach past the plot. */
    private final int leftOut;
    /** The pieces of each template and palette, for copying a change into all of them. Worked out when first wanted. */
    private Map<String, List<Piece>> copies;

    /**
     * One template as placed in the plot, with the palette it shows, and the seed of the random that
     * picks that palette as the game picks one.
     */
    public record Piece(EditLayout.Template template, BlockPos offset, int palette, BoundingBox box, long seed) {
        public StructurePlaceSettings settings() {
            return template.settings();
        }
    }

    /** A template's own mob, and the copies of its piece it was taken out of: one change, however many those are. */
    private record Gone(MobChange mob, Set<Piece> from) {
    }

    /** A container's data with its loot table, and with the loot rolled from it. */
    private record Rolled(CompoundTag before, CompoundTag after) {
    }

    private PlacedStructure(EditLayout layout, int dx, int dy, int dz, int bottom, int top, Map<ResourceLocation, StructureTemplate> gridTemplates, BoundingBox plot) {
        this.layout = layout;
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
        this.bottom = bottom;
        this.top = top;
        this.gridTemplates = gridTemplates;
        this.plot = plot;
        List<Piece> out = new ArrayList<>();
        for (EditLayout.Template template : layout.templates()) {
            BlockPos offset = template.offset().offset(dx, dy, dz);
            int palettes = ((StructureTemplateAccessor) template.template()).justenoughstructures$palettes().size();
            long seed = Mth.getSeed(template.offset());
            int palette = palettes <= 1 ? 0 : RandomSource.create(seed).nextInt(palettes);
            out.add(new Piece(template, offset, palette, template.box().moved(dx, dy, dz), seed));
        }
        this.codeBuilt = layout.codeBuilt().stream().map(box -> box.moved(dx, dy, dz)).toList();
        StructureSnapshot snapshot = layout.snapshot();
        BlockPos min = snapshot.origin().offset(dx, dy, dz);
        BoundingBox all = new BoundingBox(min.getX(), min.getY(), min.getZ(),
                min.getX() + snapshot.size().getX() - 1, min.getY() + snapshot.size().getY() - 1, min.getZ() + snapshot.size().getZ() - 1);
        for (Piece piece : out) {
            all.encapsulate(piece.box());
        }
        this.shown = new BoundingBox(all.minX(), all.minY(), all.minZ(), all.maxX(), all.maxY(), all.maxZ());
        int[] left = {0};
        this.grid = layOutGrid(all, left);
        this.leftOut = left[0];
        for (Piece cell : grid) {
            all.encapsulate(cell.box());
        }
        out.addAll(grid);
        this.pieces = List.copyOf(out);
        this.area = all.inflatedBy(GROUND_MARGIN);
        this.colours = colours(pieces.stream().map(piece -> piece.template().id()).toList());
    }

    /**
     * The layout moved so its middle is over the middle of plot {@code index}, a whole number of chunks
     * from where it was laid out, with a grid of {@code gridTemplates} beside it, in {@code level}. Lifted
     * by whole chunk sections where any of it, its floor included, would be below the level's floor.
     */
    public static PlacedStructure in(int index, EditLayout layout, Map<ResourceLocation, StructureTemplate> gridTemplates, ServerLevel level) {
        StructureSnapshot snapshot = layout.snapshot();
        BlockPos middle = EditPlots.middle(index);
        int centreX = snapshot.origin().getX() + snapshot.size().getX() / 2;
        int centreZ = snapshot.origin().getZ() + snapshot.size().getZ() / 2;
        int dx = Math.round((middle.getX() - centreX) / 16.0F) * 16;
        int dz = Math.round((middle.getZ() - centreZ) / 16.0F) * 16;
        int bottom = Levels.minY(level);
        int lowest = lowest(layout);
        int dy = lowest >= bottom ? 0 : Math.floorDiv(bottom - lowest + 15, 16) * 16;
        return new PlacedStructure(layout, dx, dy, dz, bottom, Levels.maxY(level), gridTemplates, EditPlots.bounds(index));
    }

    /** The lowest y anything of the layout is placed at as laid out: its templates, the preview's blocks, its floor. */
    private static int lowest(EditLayout layout) {
        StructureSnapshot snapshot = layout.snapshot();
        int lowest = snapshot.origin().getY();
        for (EditLayout.Template template : layout.templates()) {
            lowest = Math.min(lowest, template.box().minY());
        }
        for (BoundingBox box : layout.codeBuilt()) {
            lowest = Math.min(lowest, box.minY());
        }
        int surface = snapshot.terrain().surface();
        return surface == Integer.MIN_VALUE ? lowest : Math.min(lowest, surface - 1);
    }

    /** The same layout and grid, to place again as they were. */
    public PlacedStructure again() {
        return new PlacedStructure(layout, dx, dy, dz, bottom, top, gridTemplates, plot);
    }

    /** Every piece: the structure's own, in the order they were placed, then the grid's cells. */
    public List<Piece> pieces() {
        return pieces;
    }

    /** The grid's cells, in id order, each palette of a template after the one before. */
    public List<Piece> grid() {
        return grid;
    }

    /** How many grid cells were left out as they'd reach past the plot. */
    public int leftOut() {
        return leftOut;
    }

    /**
     * Lays out the grid in rows running east from {@link #GRID_GAP} blocks past {@code assembled}, each
     * row south of the last, on the ground the structure stands on. {@code left} gets how many cells
     * were left out as they'd reach past the plot.
     */
    private List<Piece> layOutGrid(BoundingBox assembled, int[] left) {
        List<Piece> cells = new ArrayList<>();
        int startX = assembled.maxX() + 1 + GRID_GAP;
        int x = startX;
        int z = assembled.minZ();
        int rowDepth = 0;
        int y = groundY();
        for (Map.Entry<ResourceLocation, StructureTemplate> entry : gridTemplates.entrySet()) {
            StructureTemplate template = entry.getValue();
            net.minecraft.core.Vec3i size = template.getSize();
            int palettes = ((StructureTemplateAccessor) template).justenoughstructures$palettes().size();
            if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0 || palettes == 0) {
                continue;
            }
            for (int palette = 0; palette < palettes; palette++) {
                if (x > startX && x + size.getX() > startX + ROW_LENGTH) {
                    x = startX;
                    z += rowDepth + CELL_GAP;
                    rowDepth = 0;
                }
                BlockPos at = new BlockPos(x, y, z);
                x += size.getX() + CELL_GAP;
                rowDepth = Math.max(rowDepth, size.getZ());
                EditLayout.Template cell = new EditLayout.Template(entry.getKey(), template, at.offset(-dx, -dy, -dz), Rotation.NONE, Mirror.NONE, BlockPos.ZERO);
                BoundingBox box = cell.box().moved(dx, dy, dz);
                if (box.minX() < plot.minX() || box.maxX() > plot.maxX() || box.minZ() < plot.minZ() || box.maxZ() > plot.maxZ()) {
                    left[0]++;
                    continue;
                }
                cells.add(new Piece(cell, at, palette, box, paletteSeed(palette, palettes)));
            }
        }
        return List.copyOf(cells);
    }

    /**
     * Puts changes made in an earlier placing of the structure into this one's grid cells, one for each
     * template spot, as a save would keep them. Not quietly: live copy takes each on to the structure's
     * copies. A change to a template the grid hasn't got is dropped. Returns how many were put back.
     */
    public int carry(ServerLevel level, List<Change> changes) {
        Map<String, Piece> cells = new HashMap<>();
        for (Piece cell : grid) {
            cells.put(copyKey(cell), cell);
        }
        int carried = 0;
        for (Change change : changes) {
            Piece cell = cells.get(copyKey(change.piece()));
            if (cell == null) {
                continue;
            }
            // A grid cell is unturned, so the block goes in as the template has it.
            BlockPos at = cell.offset().offset(change.local());
            BlockData.place(level, at, change.block() == null ? Blocks.STRUCTURE_VOID.defaultBlockState() : change.block(), change.nbt(), FLAGS);
            // Where only the data is different, setting the block noted nothing.
            EditCopies.changed(level, at);
            carried++;
        }
        return carried;
    }

    /** A seed whose random picks {@code palette} of {@code palettes} first, as placing a template picks its palette. */
    private static long paletteSeed(int palette, int palettes) {
        long seed = 0;
        while (palettes > 1 && RandomSource.create(seed).nextInt(palettes) != palette) {
            seed++;
        }
        return seed;
    }

    public List<BoundingBox> codeBuilt() {
        return codeBuilt;
    }

    /** The layout it was placed from, to place it again. */
    public EditLayout layout() {
        return layout;
    }

    /** Everything placed, ground included. */
    public BoundingBox area() {
        return area;
    }

    /** Where the structure stands in the plot: its pieces and what its code built, without the grid beside it or the ground. */
    public BoundingBox shown() {
        return shown;
    }

    /**
     * The outlines players see: each template in a colour no other template here has, shared by every
     * piece of that template, and pieces built by code in grey, as saves leave those out.
     */
    public List<Messages.EditBox> outlines() {
        List<Messages.EditBox> outlines = new ArrayList<>();
        for (Piece piece : pieces) {
            outlines.add(outline(piece.box(), colours.get(piece.template().id())));
        }
        for (BoundingBox box : codeBuilt) {
            outlines.add(outline(box, CODE_BUILT_COLOUR));
        }
        return outlines;
    }

    /**
     * A colour for each template, 0xRRGGBB, all different and none grey. Worked out from the templates
     * alone, in id order, so a structure's templates get the same colours every time it's placed.
     */
    public static Map<ResourceLocation, Integer> colours(Collection<ResourceLocation> templates) {
        Map<ResourceLocation, Integer> colours = new LinkedHashMap<>();
        Set<Integer> used = new HashSet<>();
        used.add(CODE_BUILT_COLOUR);
        int step = 0;
        for (ResourceLocation id : new TreeSet<>(templates)) {
            int colour;
            do {
                // Many templates could round two of them to one colour: the next step along is taken instead.
                colour = Mth.hsvToRgb((float) (step * HUE_STEP % 1.0), SATURATIONS[step / (VALUES.length * 6) % SATURATIONS.length], VALUES[step / 6 % VALUES.length]);
                step++;
            } while (!used.add(colour));
            colours.put(id, colour);
        }
        return colours;
    }

    /** The outline colour of a piece's template, 0xRRGGBB. */
    public int colour(Piece piece) {
        return colours.get(piece.template().id());
    }

    /**
     * The piece a spot belongs to, as saves see it: the last template whose box holds it, unless it's in
     * a piece built by code. Null for a spot in a code-built piece or outside every piece.
     */
    public Piece pieceAt(BlockPos pos) {
        if (inCodeBuilt(pos)) {
            return null;
        }
        for (int i = pieces.size() - 1; i >= 0; i--) {
            if (pieces.get(i).box().isInside(pos)) {
                return pieces.get(i);
            }
        }
        return null;
    }

    private static Messages.EditBox outline(BoundingBox box, int colour) {
        return new Messages.EditBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ(), colour);
    }

    /** Where a player arrives: just outside the structure's north side, halfway along, facing it. */
    public BlockPos arrival() {
        BlockPos min = layout.snapshot().origin().offset(dx, dy, dz);
        return new BlockPos(min.getX() + layout.snapshot().size().getX() / 2, groundY() + 1, area.minZ() + GROUND_MARGIN / 2);
    }

    /** The height the structure stands at: the top of the preview's ground, or the structure's bottom if it's higher or there's none. */
    private int groundY() {
        int base = layout.snapshot().origin().getY();
        int surface = layout.snapshot().terrain().surface();
        return Math.max(base, surface == Integer.MIN_VALUE ? base : surface) + dy;
    }

    /**
     * Places the structure, without noting its blocks as changes, and inertly, as world generation
     * leaves a structure until its chunk loads (see EditCopies.asTemplates). Server thread only; the
     * plot's chunks are already held.
     */
    public void place(ServerLevel level) {
        EditCopies.asTemplates(() -> {
            ground(level);
            built(level);
        });
        LongOpenHashSet covered = new LongOpenHashSet();
        for (Piece piece : pieces) {
            //? if >=1.21 {
            /*StructurePlaceSettings settings = piece.settings()
                    .setLiquidSettings(net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings.IGNORE_WATERLOGGING)
                    .setKnownShape(true).setRandom(RandomSource.create(piece.seed()));
            *///?} else {
            StructurePlaceSettings settings = piece.settings().setKeepLiquids(false).setKnownShape(true).setRandom(RandomSource.create(piece.seed()));
            //?}
            StructureTemplate template = piece.template().template();
            EditCopies.asTemplates(() -> placeBlocks(level, piece));
            // The template's own mobs, then each one added to it.
            List<StructureTemplate.StructureEntityInfo> own = new ArrayList<>();
            List<StructureTemplate.StructureEntityInfo> added = new ArrayList<>();
            for (StructureTemplate.StructureEntityInfo mob : MobPatches.pending(piece.template().id(), template)) {
                (MobPatches.isAdded(piece.template().id(), mob) ? added : own).add(mob);
            }
            if (!own.isEmpty()) {
                placeMobs(level, piece, settings, own);
            }
            for (StructureTemplate.StructureEntityInfo mob : added) {
                placeMobs(level, piece, settings, List.of(mob)).forEach(id -> placedAdded.put(id, mob.nbt));
            }
            for (StructureTemplate.StructureBlockInfo info : blocks(piece)) {
                covered.add(StructureTemplate.calculateRelativePosition(piece.settings(), info.pos()).offset(piece.offset()).asLong());
            }
        }
        EditCopies.asTemplates(() -> voids(level, covered));
    }

    /**
     * Puts a piece's blocks in the world as its template has them, turned as the piece is, in the order
     * the template keeps them, which is what placing a template does with no processors, no liquids and
     * no shape updates. A block's data is read into its block entity before that joins the world, as a
     * chunk loading from disk does, so nothing hooked to a block entity in the world taking data (as
     * Lootr on NeoForge is to a loot table) mistakes the template for something new there.
     */
    private static void placeBlocks(ServerLevel level, Piece piece) {
        StructurePlaceSettings settings = piece.settings();
        for (StructureTemplate.StructureBlockInfo info : blocks(piece)) {
            BlockPos at = StructureTemplate.calculateRelativePosition(settings, info.pos()).offset(piece.offset());
            if (!level.isInWorldBounds(at)) {
                continue;
            }
            BlockData.place(level, at, info.state().mirror(settings.getMirror()).rotate(settings.getRotation()), info.nbt(), FLAGS);
        }
    }

    /**
     * Places mobs of a piece as the game places a template's, and gives back their ids. They're known as
     * the level takes them, not looked for in it after, as the level doesn't show a mob in a chunk that
     * doesn't tick its entities yet, which a plot that stopped waiting for its chunks can place in.
     */
    private Set<UUID> placeMobs(ServerLevel level, Piece piece, StructurePlaceSettings settings, List<StructureTemplate.StructureEntityInfo> mobs) {
        // Not quietly: it places no blocks, and an item lying in a template is one of its entities.
        List<Mob> joined = EditMobs.joinedDuring(() -> only(mobs).placeInWorld(level, piece.offset(), piece.offset(), settings.setIgnoreEntities(false),
                RandomSource.create(piece.seed()), FLAGS));
        Set<UUID> placed = new HashSet<>();
        for (Mob mob : joined) {
            placedBy.put(mob.getUUID(), piece);
            placedMobs.put(mob.getUUID(), mob);
            placed.add(mob.getUUID());
        }
        return placed;
    }

    /** Fills what no template covers inside a piece's box with structure voids. */
    private void voids(ServerLevel level, LongOpenHashSet covered) {
        BlockState voidBlock = Blocks.STRUCTURE_VOID.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Piece piece : pieces) {
            BoundingBox box = piece.box();
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    for (int z = box.minZ(); z <= box.maxZ(); z++) {
                        pos.set(x, y, z);
                        if (!covered.contains(pos.asLong()) && !inCodeBuilt(pos) && level.isInWorldBounds(pos)) {
                            level.setBlock(pos, voidBlock, FLAGS);
                        }
                    }
                }
            }
        }
    }

    /** A template with no blocks and these mobs, to place the mobs a template has from the next /reload as the game places its own. */
    private static StructureTemplate only(List<StructureTemplate.StructureEntityInfo> mobs) {
        StructureTemplate template = StructureTemplateAccessor.justenoughstructures$create();
        StructureTemplateAccessor parts = (StructureTemplateAccessor) template;
        parts.justenoughstructures$size(new Vec3i(1, 1, 1));
        parts.justenoughstructures$palettes().add(StructureTemplatePaletteAccessor.justenoughstructures$create(new ArrayList<>()));
        parts.justenoughstructures$entities().addAll(mobs);
        return template;
    }

    /** One changed spot of a piece: where in the world, where in the template, and what it holds now in the template's turn. */
    public record Change(Piece piece, BlockPos world, BlockPos local, BlockState block, CompoundTag nbt) {
    }

    /**
     * A mob of {@code type} added to a piece, with its data, or taken out of it; {@code local} is where it
     * stands in the template. One taken out has the data it was added with, or null if it's the template's own.
     */
    public record MobChange(Piece piece, ResourceLocation type, Vec3 local, CompoundTag nbt, boolean added) {
    }

    /**
     * A mob added to a piece or taken out of it, as the list of changes shows it: its piece's template and
     * palette, its type, where it stands in the template, the data it has or was added with (null for one
     * of the template's own taken out), and whether it was added.
     */
    public record ListedMob(ResourceLocation template, int palette, ResourceLocation type, Vec3 local, CompoundTag data, boolean added) {
    }

    /** The mobs added to the pieces or taken out of them, as the list of changes shows them: each as a save keeps it. */
    public List<ListedMob> listedMobs(ServerLevel level) {
        return mobChanges(level).stream().map(change -> new ListedMob(change.piece().template().id(), change.piece().palette(), change.type(),
                change.local(), change.nbt(), change.added())).toList();
    }

    /** Where a change in the plot is, which says whether a save keeps it: only those in a piece are kept. */
    public enum Kind {
        IN_PIECE, OUTSIDE, CODE_BUILT, LOCKED_JIGSAW
    }

    /**
     * One of the player's changes, as a list of them shows it: where it is, the template spot it's in
     * (null outside every template piece), what was there before it and what's there now, both turned as
     * the plot shows them, each with its data or null for none. Before is what Undo puts back: what the
     * mod placed, or for a spot saved since, what was saved. A change in a piece, kept or a locked jigsaw,
     * is listed once for its template spot, however many copies show it; the rest once for each block.
     */
    public record Listed(BlockPos world, Spot spot, Kind kind, BlockState before, CompoundTag beforeData, BlockState after, CompoundTag afterData,
                         BlockState inPiece, BlockState wasInPiece) {
        /**
         * {@code inPiece} is what's there now as the piece's template has it, unturned, and {@code wasInPiece}
         * what was there before: null outside every piece, or for a structure void.
         */
        public Listed {
        }

        /** One with nothing said of how its piece's template has it. */
        public Listed(BlockPos world, Spot spot, Kind kind, BlockState before, CompoundTag beforeData, BlockState after, CompoundTag afterData) {
            this(world, spot, kind, before, beforeData, after, afterData, null, null);
        }
    }

    /**
     * The changes in the plot: those in the pieces, every copy of each, and the list of all of them,
     * refused ones too. {@code copies} has the kept ones as the list shows them, but once for every place
     * they show, each with what the mod placed at that place, as copies can be turned differently.
     */
    public record Changes(List<Change> inPieces, List<Listed> listed, List<Listed> copies) {
        public int outside() {
            return count(Kind.OUTSIDE);
        }

        public int codeBuilt() {
            return count(Kind.CODE_BUILT);
        }

        public int jigsaws() {
            return count(Kind.LOCKED_JIGSAW);
        }

        private int count(Kind kind) {
            return (int) listed.stream().filter(change -> change.kind() == kind).count();
        }
    }

    /**
     * Compares the plot with what was placed. A spot belongs to the last template that fills it, as
     * placing leaves it, or else to the last whose box holds it, with a structure void there for the
     * template leaving it empty. Changes outside every template's box,
     * in a piece built by code, or to a jigsaw block while they're locked are only counted.
     */
    public Changes changes(ServerLevel level, boolean jigsawsUnlocked) {
        Long2ObjectOpenHashMap<Change> owned = spots();
        List<Change> out = new ArrayList<>();
        // The first copy of each template spot, as distinct() keeps it.
        Map<Spot, Listed> inPieces = new LinkedHashMap<>();
        // A locked jigsaw too, as the list shows each template spot once.
        Map<Spot, Listed> jigsaws = new LinkedHashMap<>();
        List<Listed> copies = new ArrayList<>();
        List<Listed> refused = new ArrayList<>();
        // A full look: what differs is found again here, in case a change went unnoted.
        differing.clear();
        for (Change spot : owned.values()) {
            BlockState here = byHand(level, spot.world());
            BlockState expected = expected(spot);
            if (!differs(spot, here)) {
                continue;
            }
            differing.add(spot.world().asLong());
            if (lockedJigsaw(here, expected, jigsawsUnlocked)) {
                jigsaws.putIfAbsent(Spot.of(spot), listed(level, spot, Kind.LOCKED_JIGSAW, here));
                continue;
            }
            // A furnace still burning what it holds is kept lit, as that's kept too.
            BlockState now = settled(spot, isLit(level.getBlockState(spot.world())) ? level.getBlockState(spot.world()) : here);
            BlockState block = inTemplate(spot.piece(), now);
            Change change = new Change(spot.piece(), spot.world(), spot.local(), block, block == null ? null : data(level, spot.world()));
            out.add(change);
            Listed copy = listed(level, spot, Kind.IN_PIECE, now);
            copies.add(copy);
            inPieces.putIfAbsent(Spot.of(change), copy);
        }
        BlockState air = Blocks.AIR.defaultBlockState();
        for (BlockPos pos : BlockPos.betweenClosed(area.minX(), area.minY(), area.minZ(), area.maxX(), area.maxY(), area.maxZ())) {
            long key = pos.asLong();
            if (owned.containsKey(key) || !level.isInWorldBounds(pos)) {
                continue;
            }
            BlockState here = byHand(level, pos);
            BlockState placed = outside.getOrDefault(key, air);
            if (!EditSwitches.same(here, placed)) {
                refused.add(new Listed(pos.immutable(), null, inCodeBuilt(pos) ? Kind.CODE_BUILT : Kind.OUTSIDE, placed, outsideData.get(key),
                        here, data(level, pos)));
            }
        }
        List<Listed> listed = new ArrayList<>(inPieces.values());
        listed.addAll(jigsaws.values());
        listed.addAll(refused);
        return new Changes(out, listed, copies);
    }

    /** A changed spot in a piece, now holding {@code now}, as the list of changes shows it: before it, what Undo puts back. */
    private Listed listed(ServerLevel level, Change spot, Kind kind, BlockState now) {
        BlockState before = expected(spot);
        return new Listed(spot.world(), Spot.of(spot), kind, before, expectedData(level, spot), now, data(level, spot.world()),
                inTemplate(spot.piece(), now), inTemplate(spot.piece(), before));
    }

    /**
     * Puts back what changed spots should hold, as they were placed or last saved: at every copy of its
     * piece for a spot in a piece, a locked jigsaw too, or the one block for a spot outside every piece.
     * A copy, or a place, that holds no change is left as it is. Each place is written at most once, however often
     * it's named. Gives back how many blocks were written. Server thread only.
     */
    public int undo(ServerLevel level, Collection<BlockPos> places) {
        LongSet written = new LongOpenHashSet();
        for (BlockPos world : places) {
            if (!area.isInside(world) || !level.isInWorldBounds(world) || written.contains(world.asLong())) {
                continue;
            }
            Change spot = spotAt(world);
            if (spot == null) {
                long key = world.asLong();
                BlockState placed = outside.getOrDefault(key, Blocks.AIR.defaultBlockState());
                if (EditSwitches.same(byHand(level, world), placed)) {
                    continue;
                }
                CompoundTag data = outsideData.get(key);
                EditCopies.asTemplates(() -> BlockData.place(level, world, placed, data, FLAGS));
                forget(world);
                written.add(key);
            } else {
                for (Piece copy : copies().get(copyKey(spot.piece()))) {
                    BlockPos at = StructureTemplate.calculateRelativePosition(copy.settings(), spot.local()).offset(copy.offset());
                    Change there = spotAt(at);
                    if (there != null && there.piece() == copy && !written.contains(at.asLong())) {
                        putBack(level, there, written);
                    }
                }
            }
        }
        return written.size();
    }

    /** Puts back what one spot in a piece should hold, if it holds something else, and notes it as written. */
    private void putBack(ServerLevel level, Change spot, LongSet written) {
        BlockPos at = spot.world();
        if (!level.isInWorldBounds(at) || !differs(spot, byHand(level, at))) {
            return;
        }
        BlockState state = expected(spot);
        CompoundTag data = expectedData(level, spot);
        EditCopies.asTemplates(() -> BlockData.place(level, at, state, data, FLAGS));
        forget(at);
        changedData.remove(at.asLong());
        editedData.remove(at.asLong());
        note(spot, state);
        written.add(at.asLong());
    }

    /**
     * How many changes a save would keep, for the bar shown while editing: each template spot changed
     * counts once, however many copies show it. Read from the spots noted as differing, so it doesn't
     * look at every spot in the plot.
     */
    public int unsaved(ServerLevel level, boolean jigsawsUnlocked) {
        Set<Spot> changed = new HashSet<>();
        Long2ObjectOpenHashMap<Change> owned = spots();
        for (long key : differing) {
            Change spot = owned.get(key);
            BlockState here = byHand(level, spot.world());
            if (differs(spot, here) && !lockedJigsaw(here, expected(spot), jigsawsUnlocked)) {
                changed.add(Spot.of(spot));
            }
        }
        return changed.size() + mobChanges(level).size();
    }

    /** A spot of a template, by template, palette and place in it: what a save keeps one change for. */
    public record Spot(ResourceLocation template, int palette, BlockPos local) {
        public static Spot of(Change change) {
            return new Spot(change.piece().template().id(), change.piece().palette(), change.local());
        }
    }

    /**
     * The changes a save keeps: one for each template spot, the first found, as live copy makes every
     * copy of a spot hold the same.
     */
    public static List<Change> distinct(List<Change> changes) {
        Map<Spot, Change> first = new LinkedHashMap<>();
        for (Change change : changes) {
            first.putIfAbsent(Spot.of(change), change);
        }
        return new ArrayList<>(first.values());
    }

    /**
     * A block at {@code world} was changed, or what it holds: copies it into every other copy of the
     * piece that owns the spot (same template and palette), turned and mirrored as that copy is, with
     * its block entity's data, and notes which spots now differ. Data alone counts only when it was
     * changed {@code byHand}. A copy where another piece owns the spot, or the structure's code built
     * it, is left alone, as is a change to a jigsaw block while they're locked, which a save leaves out
     * too. Gives back how many blocks were written. Server thread only.
     */
    public int changed(ServerLevel level, BlockPos world, boolean byHand, boolean jigsawsUnlocked) {
        Change spot = spotAt(world);
        if (spot == null) {
            return 0;
        }
        BlockState here = byHand(level, world);
        CompoundTag data = data(level, world);
        if (byHand) {
            noteData(level, spot, data);
        }
        note(spot, here);
        if (lockedJigsaw(here, expected(spot), jigsawsUnlocked)) {
            return 0;
        }
        BlockState template = inTemplate(spot.piece(), settled(spot, here));
        BlockState shown = level.getBlockState(world);
        int written = 0;
        for (Piece copy : copies().get(copyKey(spot.piece()))) {
            if (copy == spot.piece()) {
                continue;
            }
            BlockPos at = StructureTemplate.calculateRelativePosition(copy.settings(), spot.local()).offset(copy.offset());
            Change there = spots().get(at.asLong());
            if (there == null || there.piece() != copy) {
                continue;
            }
            BlockState state = template == null ? Blocks.STRUCTURE_VOID.defaultBlockState()
                    : template.mirror(copy.settings().getMirror()).rotate(copy.settings().getRotation());
            if (!EditSwitches.same(byHand(level, at), state) || byHand && !BlockData.same(data, data(level, at))) {
                EditCopies.quietly(() -> BlockData.place(level, at, isFurnace(state) ? state.setValue(AbstractFurnaceBlock.LIT, isLit(shown)) : state, data, FLAGS));
                forget(at);
                if (litBefore.containsKey(world.asLong())) {
                    litBefore.put(at.asLong(), litBefore.get(world.asLong()));
                }
                written++;
            }
            if (byHand) {
                noteData(level, there, data);
            }
            note(there, byHand(level, at));
        }
        return written;
    }

    /**
     * The block at {@code pos} was set, by the dimension's own tick when {@code ticking}. Returns whether
     * that was only the game lighting a furnace or putting it out, which isn't the pack maker's change.
     */
    boolean blockChanged(BlockPos pos, BlockState before, BlockState now, boolean ticking) {
        if (!now.is(before.getBlock())) {
            forget(pos);
        } else if (isFurnace(now) && isLit(now) != isLit(before)) {
            if (ticking) {
                litBefore.putIfAbsent(pos.asLong(), isLit(before));
                return true;
            }
            litBefore.remove(pos.asLong());
        }
        return false;
    }

    /** Forgets what the game did to the block at {@code pos}, as another block is there now. */
    private void forget(BlockPos pos) {
        rolled.remove(pos.asLong());
        litBefore.remove(pos.asLong());
    }

    /** The block at {@code pos}, with a furnace the game lit or put out as it was before. */
    private BlockState byHand(ServerLevel level, BlockPos pos) {
        BlockState here = level.getBlockState(pos);
        return litBefore.containsKey(pos.asLong()) && isFurnace(here) ? here.setValue(AbstractFurnaceBlock.LIT, litBefore.get(pos.asLong())) : here;
    }

    private static boolean isFurnace(BlockState state) {
        return state.getBlock() instanceof AbstractFurnaceBlock;
    }

    private static boolean isLit(BlockState state) {
        return isFurnace(state) && state.getValue(AbstractFurnaceBlock.LIT);
    }

    /** Notes whether a spot now holds something other than it should. */
    private void note(Change spot, BlockState here) {
        if (differs(spot, here)) {
            differing.add(spot.world().asLong());
        } else {
            differing.remove(spot.world().asLong());
        }
    }

    /** The block a spot holds, as it is with whatever switched itself on in it off again: as placed if only that is different. */
    private static BlockState settled(Change spot, BlockState here) {
        return EditSwitches.same(here, spot.block()) ? spot.block() : EditSwitches.off(here);
    }

    private boolean differs(Change spot, BlockState here) {
        return !EditSwitches.same(here, expected(spot)) || editedData.contains(spot.world().asLong());
    }

    /** Notes whether the data a spot was just given by hand is something other than it should hold. */
    private void noteData(ServerLevel level, Change spot, CompoundTag data) {
        long key = spot.world().asLong();
        if (data == null) {
            changedData.remove(key);
        } else {
            changedData.put(key, data);
        }
        if (BlockData.same(data, expectedData(level, spot))) {
            editedData.remove(key);
        } else {
            editedData.add(key);
        }
    }

    /** What the block in a spot holds, or null for none: for a container whose loot was only rolled, its loot table still. */
    CompoundTag data(ServerLevel level, BlockPos world) {
        CompoundTag here = BlockData.read(level, world);
        Rolled roll = rolled.get(world.asLong());
        return roll != null && BlockData.same(here, roll.after()) ? roll.before() : here;
    }

    /** What the block in a spot should hold: what it was last saved with, or else what its template placed. Null for none. */
    private CompoundTag expectedData(ServerLevel level, Change spot) {
        long key = spot.world().asLong();
        return saved.containsKey(key) ? savedData.get(key) : BlockData.asPlaced(level, spot.world(), spot.block(), spot.nbt());
    }

    /** The game just rolled the loot of the container at {@code world}: until someone changes it, it still counts as holding its loot table. */
    void rolled(ServerLevel level, BlockPos world) {
        Change spot = spotAt(world);
        if (spot == null) {
            return;
        }
        CompoundTag before = changedData.get(world.asLong());
        if (before == null) {
            before = expectedData(level, spot);
        }
        CompoundTag after = BlockData.read(level, world);
        if (before != null && Nbt.hasString(before, "LootTable") && after != null && !Nbt.hasString(after, "LootTable")) {
            rolled.put(world.asLong(), new Rolled(before, after));
        }
    }

    /** The dimension's own tick changed what the container at {@code world} holds, as a hopper does: if that was only its rolled loot, it still is. */
    void dataTicked(ServerLevel level, BlockPos world) {
        Rolled roll = rolled.get(world.asLong());
        if (roll != null && !editedSince(world, roll)) {
            rolled.put(world.asLong(), new Rolled(roll.before(), BlockData.read(level, world)));
        }
    }

    /** Whether someone changed what a container holds after its loot was rolled. */
    private boolean editedSince(BlockPos world, Rolled roll) {
        CompoundTag changed = changedData.get(world.asLong());
        return changed != null && !BlockData.same(changed, roll.before());
    }

    /** What a spot should hold: what was last saved there, or else what it was placed with. */
    private BlockState expected(Change spot) {
        return saved.getOrDefault(spot.world().asLong(), spot.block());
    }

    /** A block in the world turned back to the way its piece's template has it, or null for a structure void. */
    private static BlockState inTemplate(Piece piece, BlockState here) {
        StructurePlaceSettings settings = piece.settings();
        return here.is(Blocks.STRUCTURE_VOID) ? null : here.rotate(inverse(settings.getRotation())).mirror(settings.getMirror());
    }

    private Map<String, List<Piece>> copies() {
        if (copies == null) {
            Map<String, List<Piece>> out = new HashMap<>();
            for (Piece piece : pieces) {
                out.computeIfAbsent(copyKey(piece), key -> new ArrayList<>()).add(piece);
            }
            copies = out;
        }
        return copies;
    }

    private static String copyKey(Piece piece) {
        return piece.template().id() + "#" + piece.palette();
    }

    private static boolean lockedJigsaw(BlockState here, BlockState expected, boolean jigsawsUnlocked) {
        return !jigsawsUnlocked && (here.is(Blocks.JIGSAW) || expected.is(Blocks.JIGSAW));
    }

    /** The template spot that owns a spot in the plot, with the block it holds as placed and the data its template has for it, or null for one outside every template piece. */
    public Change spotAt(BlockPos world) {
        return spots().get(world.asLong());
    }

    /**
     * Every spot in the pieces: the template that fills it last owns it, and holds what that template
     * has there, a structure void where it leaves the spot empty. Spots in code-built pieces are left out.
     */
    private Long2ObjectOpenHashMap<Change> spots() {
        if (spots != null) {
            return spots;
        }
        Long2ObjectOpenHashMap<Change> owned = new Long2ObjectOpenHashMap<>();
        LongOpenHashSet filled = new LongOpenHashSet();
        BlockState voidBlock = Blocks.STRUCTURE_VOID.defaultBlockState();
        for (Piece piece : pieces) {
            StructurePlaceSettings settings = piece.settings();
            Map<BlockPos, StructureTemplate.StructureBlockInfo> palette = new HashMap<>();
            for (StructureTemplate.StructureBlockInfo info : blocks(piece)) {
                palette.put(info.pos(), info);
            }
            net.minecraft.core.Vec3i size = piece.template().template().getSize();
            for (BlockPos local : BlockPos.betweenClosed(0, 0, 0, size.getX() - 1, size.getY() - 1, size.getZ() - 1)) {
                BlockPos world = StructureTemplate.calculateRelativePosition(settings, local).offset(piece.offset());
                // Nothing can be placed outside the world, so nothing there can change either.
                if (world.getY() < bottom || world.getY() > top || inCodeBuilt(world)) {
                    continue;
                }
                StructureTemplate.StructureBlockInfo template = palette.get(local);
                long key = world.asLong();
                // As placed: a later template leaving a spot empty doesn't take it from an earlier one that fills it.
                if (template == null && filled.contains(key)) {
                    continue;
                }
                if (template != null) {
                    filled.add(key);
                }
                BlockState expected = template == null ? voidBlock : template.state().mirror(settings.getMirror()).rotate(settings.getRotation());
                // An entry for every spot, changed or not, so a later piece's unchanged spot hides an earlier one's.
                owned.put(key, new Change(piece, world.immutable(), local.immutable(), expected, template == null ? null : template.nbt()));
            }
        }
        spots = owned;
        return owned;
    }

    /**
     * Puts the block changes saved since the templates were loaded, which they only get at the next
     * /reload, into every copy of their piece, and counts them as unchanged. Without it, a structure
     * placed again before the /reload would show the mod's own blocks where changes were saved.
     */
    public void putSaved(ServerLevel level) {
        Map<String, List<BlockPatches.Patch>> pending = new HashMap<>();
        for (Piece piece : pieces) {
            List<BlockPatches.Patch> patches = pending.computeIfAbsent(copyKey(piece), key -> BlockPatches.pending(piece.template().id(), piece.palette()));
            StructurePlaceSettings settings = piece.settings();
            for (BlockPatches.Patch patch : patches) {
                BlockPos at = StructureTemplate.calculateRelativePosition(settings, patch.pos()).offset(piece.offset());
                Change there = spots().get(at.asLong());
                if (there == null || there.piece() != piece) {
                    continue;
                }
                BlockState state = patch.block() == null ? Blocks.STRUCTURE_VOID.defaultBlockState()
                        : patch.block().mirror(settings.getMirror()).rotate(settings.getRotation());
                if (state.equals(there.block()) && patch.nbt() == null) {
                    continue;
                }
                EditCopies.asTemplates(() -> BlockData.place(level, at, state, patch.nbt(), FLAGS));
                saved.put(at.asLong(), state);
                savedData.put(at.asLong(), BlockData.read(level, at));
            }
        }
    }

    /** Remembers the mobs standing in the pieces now, as placed or {@code justSaved}, to compare later ones with. One known already stays as it was placed or saved, wherever it is now. */
    public void mobsSettled(ServerLevel level, boolean justSaved) {
        List<Mob> here = mobs(level);
        List<Gone> gone = gone(here);
        savedGone.clear();
        savedGone.addAll(gone);
        Map<UUID, MobChange> known = new HashMap<>(mobs);
        mobs.clear();
        for (Mob mob : here) {
            UUID id = mob.getUUID();
            MobChange spot = known.get(id);
            if (spot == null) {
                MobChange now = mobSpot(mob, justSaved);
                spot = now == null ? null : new MobChange(now.piece(), now.type(), now.local(), justSaved ? now.nbt() : placedAdded.get(id), false);
            }
            if (spot != null) {
                mobs.put(id, spot);
            }
        }
    }

    /**
     * The mobs added to the pieces or taken out of them since they were placed or last saved. A mob
     * belongs to the piece holding the block it stands in; one outside every piece, or in a piece built
     * by code, is left out. A mob is known by its id, so one that only moved isn't a change. One of the
     * template's own is one change, in however many copies of the piece it's taken out.
     */
    public List<MobChange> mobChanges(ServerLevel level) {
        List<MobChange> out = new ArrayList<>();
        List<Mob> here = mobs(level);
        for (Mob mob : here) {
            if (!mobs.containsKey(mob.getUUID())) {
                MobChange added = mobSpot(mob, true);
                if (added != null) {
                    out.add(added);
                }
            }
        }
        List<Gone> gone = gone(here);
        gone.subList(savedGone.size(), gone.size()).forEach(one -> out.add(one.mob()));
        return out;
    }

    /** The mobs taken out of the pieces, given which ones are still there: the saved ones first, then the others. */
    private List<Gone> gone(List<Mob> here) {
        Set<UUID> left = new HashSet<>();
        here.forEach(mob -> left.add(mob.getUUID()));
        List<Gone> out = new ArrayList<>();
        savedGone.forEach(one -> out.add(new Gone(one.mob(), new HashSet<>(one.from()))));
        mobs.forEach((id, spot) -> {
            if (left.contains(id)) {
                return;
            }
            // Only the template's own mobs are in every copy. One a player added is in the copy it was added to.
            boolean own = placedBy.containsKey(id);
            for (Gone one : out) {
                if (own && one.mob().type().equals(spot.type()) && one.mob().piece().template().id().equals(spot.piece().template().id()) && Objects.equals(one.mob().nbt(), spot.nbt())
                        && one.mob().local().distanceToSqr(spot.local()) <= MobPatches.NEAR * MobPatches.NEAR && !one.from().isEmpty() && one.from().add(spot.piece())) {
                    return;
                }
            }
            out.add(new Gone(spot, own ? new HashSet<>(Set.of(spot.piece())) : Set.of()));
        });
        return out;
    }

    /** The mobs in the area: those the level shows, and those placed with the structure it doesn't show yet. */
    private List<Mob> mobs(ServerLevel level) {
        List<Mob> here = new ArrayList<>(level.getEntitiesOfClass(Mob.class, AABB.of(area), Mob::isAlive));
        Set<UUID> shown = new HashSet<>();
        here.forEach(mob -> shown.add(mob.getUUID()));
        for (Mob mob : placedMobs.values()) {
            // One unloaded with its chunk is removed, and comes back as another, which the level shows.
            if (!mob.isRemoved() && mob.isAlive() && !shown.contains(mob.getUUID())) {
                here.add(mob);
            }
        }
        return here;
    }

    /** Where a mob stands in its piece's template: the piece that placed it, or for one added since, the last piece whose box holds it. */
    private MobChange mobSpot(Mob mob, boolean withData) {
        Piece piece = placedBy.get(mob.getUUID());
        if (piece == null) {
            piece = pieceAt(mob.blockPosition());
        }
        if (piece == null) {
            return null;
        }
        StructurePlaceSettings settings = piece.settings();
        Vec3 moved = mob.position().subtract(piece.offset().getX(), piece.offset().getY(), piece.offset().getZ());
        Vec3 unrotated = StructureTemplate.transform(moved, Mirror.NONE, inverse(settings.getRotation()), settings.getRotationPivot());
        Vec3 local = StructureTemplate.transform(unrotated, settings.getMirror(), Rotation.NONE, settings.getRotationPivot());
        ResourceLocation type = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        return new MobChange(piece, type, local, withData ? mobData(mob, settings) : null, withData);
    }

    /**
     * The mob's data as a template keeps it: facing as in the template, and without what's only true of
     * this one mob or put on it in the plot (its id, place, movement, riders, leash, memories, timers and
     * the freezing, in place of which it gets back its own flags).
     */
    private static CompoundTag mobData(Mob mob, StructurePlaceSettings settings) {
        //? if >=1.21.11 {
        /*net.minecraft.world.level.storage.TagValueOutput output = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                net.minecraft.util.ProblemReporter.DISCARDING, mob.level().registryAccess());
        mob.saveWithoutId(output);
        CompoundTag tag = output.buildResult();
        *///?} else {
        CompoundTag tag = mob.saveWithoutId(new CompoundTag());
        //?}
        for (String key : List.of("UUID", "Pos", "Motion", "Passengers", "Leash", "leash", "Brain", "FallDistance", "fall_distance", "Fire", "Air",
                "HurtTime", "HurtByTimestamp", "DeathTime", "PortalCooldown", "OnGround")) {
            tag.remove(key);
        }
        EditMobs.ownFlags(mob, tag);
        // Back through the piece's rotation, then its mirror, as placing turns the mob the other way.
        float yaw = mob.getYRot() + switch (settings.getRotation()) {
            case CLOCKWISE_90 -> 270;
            case COUNTERCLOCKWISE_90 -> 90;
            case CLOCKWISE_180 -> 180;
            default -> 0;
        };
        yaw = switch (settings.getMirror()) {
            case LEFT_RIGHT -> 180 - yaw;
            case FRONT_BACK -> -yaw;
            default -> yaw;
        };
        ListTag rotation = new ListTag();
        rotation.add(FloatTag.valueOf(Mth.wrapDegrees(yaw)));
        rotation.add(FloatTag.valueOf(mob.getXRot()));
        tag.put("Rotation", rotation);
        return tag;
    }

    /**
     * Whether two copies of a spot were given the same, so that saving one saves both. What they hold is
     * compared as it was when last changed by hand, as each burns its own fuel after that.
     */
    boolean alike(ServerLevel level, Change one, Change other) {
        return Objects.equals(given(level, one.world()), given(level, other.world()))
                && BlockData.same(changedData.get(one.world().asLong()), changedData.get(other.world().asLong()));
    }

    /** The block someone put in a spot, as its template would have it, or null for a structure void. */
    private BlockState given(ServerLevel level, BlockPos world) {
        Change spot = spotAt(world);
        return inTemplate(spot.piece(), settled(spot, byHand(level, world)));
    }

    /** Remembers that these changes are saved, so they no longer count as changes. */
    public void saved(ServerLevel level, List<Change> changes) {
        for (Change change : changes) {
            long key = change.world().asLong();
            Rolled roll = rolled.get(key);
            if (roll != null && editedSince(change.world(), roll)) {
                rolled.remove(key);
            }
            savedData.put(key, data(level, change.world()));
            saved.put(key, byHand(level, change.world()));
            changedData.remove(key);
            editedData.remove(key);
            differing.remove(key);
        }
    }

    private static Rotation inverse(Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> rotation;
        };
    }

    /** The blocks of the palette a piece shows. */
    public static List<StructureTemplate.StructureBlockInfo> blocks(Piece piece) {
        return ((StructureTemplateAccessor) piece.template().template()).justenoughstructures$palettes().get(piece.palette()).blocks();
    }

    public boolean inCodeBuilt(BlockPos pos) {
        for (BoundingBox box : codeBuilt) {
            if (box.isInside(pos)) {
                return true;
            }
        }
        return false;
    }

    public boolean inAnyPiece(BlockPos pos) {
        for (Piece piece : pieces) {
            if (piece.box().isInside(pos)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A layer of barrier blocks under and around the structure, where the top of the preview's ground
     * was, so it stands as it did there without hiding its underside. None where that top was water or
     * lava, or for a structure with no ground.
     */
    private void ground(ServerLevel level) {
        SandboxTerrain terrain = layout.snapshot().terrain();
        int surface = terrain.surface();
        if (surface == Integer.MIN_VALUE) {
            return;
        }
        BlockState surfaceTop = terrain.stateAt(surface - 1);
        if (surfaceTop.isAir() || !surfaceTop.getFluidState().isEmpty()) {
            return;
        }
        int y = surface - 1 + dy;
        BlockState floor = Blocks.BARRIER.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                pos.set(x, y, z);
                if (level.isInWorldBounds(pos)) {
                    level.setBlock(pos, floor, FLAGS);
                    outside.put(pos.asLong(), floor);
                }
            }
        }
    }

    /** What the preview built outside every template's box: the pieces the structure's code built. */
    private void built(ServerLevel level) {
        StructureSnapshot snapshot = layout.snapshot();
        BlockPos origin = snapshot.origin().offset(dx, dy, dz);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < snapshot.blockCount(); i++) {
            int packed = snapshot.packedPosition(i);
            pos.set(origin.getX() + StructureSnapshot.unpackX(packed), origin.getY() + StructureSnapshot.unpackY(packed),
                    origin.getZ() + StructureSnapshot.unpackZ(packed));
            if (!inAnyPiece(pos) && level.isInWorldBounds(pos)) {
                level.setBlock(pos, snapshot.state(i), FLAGS);
                outside.put(pos.asLong(), snapshot.state(i));
            }
        }
        for (CompoundTag tag : snapshot.blockEntities()) {
            BlockPos at = origin.offset(Nbt.getInt(tag, "x"), Nbt.getInt(tag, "y"), Nbt.getInt(tag, "z"));
            if (inAnyPiece(at) || !level.isInWorldBounds(at)) {
                continue;
            }
            BlockData.put(level, at, tag);
            outsideData.put(at.asLong(), BlockData.read(level, at));
        }
    }
}
