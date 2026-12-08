package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.capture.EditLayout;
import com.finndog.justenoughstructures.capture.SandboxTerrain;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.network.Codecs;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * A structure placed in an edit plot as its templates are, the way a structure block loads one: no
 * processors, so jigsaw and structure blocks stay, and every spot inside a template's box that the
 * template leaves empty shown as a structure void. Under it is a few layers of the ground the preview
 * built it on; around the templates is what the structure's code built itself, as the preview had it.
 * Laid out with the preview's own seed, so it's the same structure the preview shows, moved to the
 * middle of the plot.
 */
public final class PlacedStructure {
    /** How many layers of ground go under the structure, and how far past it they reach. */
    private static final int GROUND_DEPTH = 4;
    private static final int GROUND_MARGIN = 8;
    /** No shape updates: a block placed next to another must not change it, so each piece shows its template exactly, as real generation does. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** Outline colours for template pieces, bright and far apart; a template's id picks one. */
    private static final int[] COLOURS = {0xFF5555, 0x55FF55, 0x5599FF, 0xFFFF55, 0xFF55FF, 0x55FFFF, 0xFFAA00, 0xAA77FF};
    private static final int CODE_BUILT_COLOUR = 0x9A9A9A;

    private final EditLayout layout;
    private final int dx;
    private final int dz;
    private final List<Piece> pieces;
    private final List<BoundingBox> codeBuilt;
    private final BoundingBox area;
    /** What was placed outside the templates (ground, code-built pieces), to tell changes there. */
    private final Long2ObjectOpenHashMap<BlockState> outside = new Long2ObjectOpenHashMap<>();
    /** Spots whose changes have been saved: what they hold now counts as unchanged. */
    private final Long2ObjectOpenHashMap<BlockState> saved = new Long2ObjectOpenHashMap<>();

    /** One template as placed in the plot, with the palette it shows. */
    public record Piece(EditLayout.Template template, BlockPos offset, int palette, BoundingBox box) {
        public StructurePlaceSettings settings() {
            return template.settings();
        }
    }

    private PlacedStructure(EditLayout layout, int dx, int dz) {
        this.layout = layout;
        this.dx = dx;
        this.dz = dz;
        List<Piece> out = new ArrayList<>();
        for (EditLayout.Template template : layout.templates()) {
            BlockPos offset = template.offset().offset(dx, 0, dz);
            int palettes = ((StructureTemplateAccessor) template.template()).justenoughstructures$palettes().size();
            int palette = palettes <= 1 ? 0 : paletteRandom(template).nextInt(palettes);
            out.add(new Piece(template, offset, palette, template.box().moved(dx, 0, dz)));
        }
        this.pieces = List.copyOf(out);
        this.codeBuilt = layout.codeBuilt().stream().map(box -> box.moved(dx, 0, dz)).toList();
        StructureSnapshot snapshot = layout.snapshot();
        BlockPos min = snapshot.origin().offset(dx, 0, dz);
        BoundingBox all = new BoundingBox(min.getX(), min.getY(), min.getZ(),
                min.getX() + snapshot.size().getX() - 1, min.getY() + snapshot.size().getY() - 1, min.getZ() + snapshot.size().getZ() - 1);
        for (Piece piece : pieces) {
            all.encapsulate(piece.box());
        }
        this.area = all.inflatedBy(GROUND_MARGIN);
    }

    /** The layout moved so its middle is over the middle of plot {@code index}, a whole number of chunks from where it was laid out. */
    public static PlacedStructure in(int index, EditLayout layout) {
        StructureSnapshot snapshot = layout.snapshot();
        BlockPos middle = EditPlots.middle(index);
        int centreX = snapshot.origin().getX() + snapshot.size().getX() / 2;
        int centreZ = snapshot.origin().getZ() + snapshot.size().getZ() / 2;
        int dx = Math.round((middle.getX() - centreX) / 16.0F) * 16;
        int dz = Math.round((middle.getZ() - centreZ) / 16.0F) * 16;
        return new PlacedStructure(layout, dx, dz);
    }

    public List<Piece> pieces() {
        return pieces;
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

    /**
     * The outlines players see: each template piece in a colour of its own, the same colour for every
     * piece of one template, and pieces built by code in grey, as saves leave those out.
     */
    public List<Codecs.EditBox> outlines() {
        List<Codecs.EditBox> outlines = new ArrayList<>();
        for (Piece piece : pieces) {
            outlines.add(outline(piece.box(), COLOURS[Math.floorMod(piece.template().id().hashCode(), COLOURS.length)]));
        }
        for (BoundingBox box : codeBuilt) {
            outlines.add(outline(box, CODE_BUILT_COLOUR));
        }
        return outlines;
    }

    private static Codecs.EditBox outline(BoundingBox box, int colour) {
        return new Codecs.EditBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ(), colour);
    }

    /** Where a player arrives: just outside the structure's north side, halfway along, facing it. */
    public BlockPos arrival() {
        BlockPos min = layout.snapshot().origin().offset(dx, 0, dz);
        int surface = layout.snapshot().terrain().surface();
        int y = Math.max(min.getY(), surface == Integer.MIN_VALUE ? min.getY() : surface) + 1;
        return new BlockPos(min.getX() + layout.snapshot().size().getX() / 2, y, area.minZ() + GROUND_MARGIN / 2);
    }

    /** Places the structure. Server thread only; the plot's chunks are already held. */
    public void place(ServerLevel level) {
        ground(level);
        built(level);
        LongOpenHashSet covered = new LongOpenHashSet();
        for (Piece piece : pieces) {
            //? if >=1.21 {
            /*StructurePlaceSettings settings = piece.settings()
                    .setLiquidSettings(net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings.IGNORE_WATERLOGGING)
                    .setKnownShape(true).setRandom(paletteRandom(piece.template()));
            *///?} else {
            StructurePlaceSettings settings = piece.settings().setKeepLiquids(false).setKnownShape(true).setRandom(paletteRandom(piece.template()));
            //?}
            piece.template().template().placeInWorld(level, piece.offset(), piece.offset(), settings, paletteRandom(piece.template()), FLAGS);
            for (StructureTemplate.StructureBlockInfo info : blocks(piece)) {
                covered.add(StructureTemplate.calculateRelativePosition(piece.settings(), info.pos()).offset(piece.offset()).asLong());
            }
        }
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

    /** One changed spot of a piece: where in the world, where in the template, and what it holds now in the template's turn. */
    public record Change(Piece piece, BlockPos world, BlockPos local, BlockState block, CompoundTag nbt) {
    }

    /** The changes in the plot: those in the pieces, and how many are refused, by why. */
    public record Changes(List<Change> inPieces, int outside, int codeBuilt, int jigsaws) {
    }

    /**
     * Compares the plot with what was placed. A spot belongs to the last template whose box holds it;
     * a structure void there means the template leaves it empty. Changes outside every template's box,
     * in a piece built by code, or to a jigsaw block while they're locked are only counted.
     */
    public Changes changes(ServerLevel level, boolean jigsawsUnlocked) {
        Long2ObjectOpenHashMap<Change> owned = new Long2ObjectOpenHashMap<>();
        BlockState voidBlock = Blocks.STRUCTURE_VOID.defaultBlockState();
        int jigsaws = 0;
        for (Piece piece : pieces) {
            StructurePlaceSettings settings = piece.settings();
            java.util.Map<BlockPos, BlockState> palette = new java.util.HashMap<>();
            for (StructureTemplate.StructureBlockInfo info : blocks(piece)) {
                palette.put(info.pos(), info.state());
            }
            net.minecraft.core.Vec3i size = piece.template().template().getSize();
            for (BlockPos local : BlockPos.betweenClosed(0, 0, 0, size.getX() - 1, size.getY() - 1, size.getZ() - 1)) {
                BlockPos world = StructureTemplate.calculateRelativePosition(settings, local).offset(piece.offset());
                if (inCodeBuilt(world)) {
                    continue;
                }
                BlockState template = palette.get(local);
                BlockState expected = template == null ? voidBlock : template.mirror(settings.getMirror()).rotate(settings.getRotation());
                // An entry for every spot, changed or not, so a later piece's unchanged spot hides an earlier one's.
                owned.put(world.asLong(), new Change(piece, world.immutable(), local.immutable(), expected, null));
            }
        }
        List<Change> out = new ArrayList<>();
        for (Change spot : owned.values()) {
            BlockState here = level.getBlockState(spot.world());
            BlockState expected = saved.getOrDefault(spot.world().asLong(), spot.block());
            if (here.equals(expected)) {
                continue;
            }
            if (!jigsawsUnlocked && (here.is(Blocks.JIGSAW) || expected.is(Blocks.JIGSAW))) {
                jigsaws++;
                continue;
            }
            StructurePlaceSettings settings = spot.piece().settings();
            BlockState block = here.is(Blocks.STRUCTURE_VOID) ? null : here.rotate(inverse(settings.getRotation())).mirror(settings.getMirror());
            out.add(new Change(spot.piece(), spot.world(), spot.local(), block, block == null ? null : blockEntity(level, spot.world())));
        }
        int outsideChanges = 0;
        int codeBuiltChanges = 0;
        BlockState air = Blocks.AIR.defaultBlockState();
        for (BlockPos pos : BlockPos.betweenClosed(area.minX(), area.minY(), area.minZ(), area.maxX(), area.maxY(), area.maxZ())) {
            long key = pos.asLong();
            if (owned.containsKey(key) || !level.isInWorldBounds(pos)) {
                continue;
            }
            if (!level.getBlockState(pos).equals(outside.getOrDefault(key, air))) {
                if (inCodeBuilt(pos)) {
                    codeBuiltChanges++;
                } else {
                    outsideChanges++;
                }
            }
        }
        return new Changes(out, outsideChanges, codeBuiltChanges, jigsaws);
    }

    /** Remembers that these changes are saved, so they no longer count as changes. */
    public void saved(ServerLevel level, List<Change> changes) {
        for (Change change : changes) {
            saved.put(change.world().asLong(), level.getBlockState(change.world()));
        }
    }

    private static Rotation inverse(Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> rotation;
        };
    }

    /** A block entity's data as a template keeps it: with its id, without its place. */
    private static CompoundTag blockEntity(ServerLevel level, BlockPos pos) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null) {
            return null;
        }
        //? if >=1.21 {
        /*CompoundTag tag = blockEntity.saveWithFullMetadata(level.registryAccess());
        *///?} else {
        CompoundTag tag = blockEntity.saveWithFullMetadata();
        //?}
        tag.remove("x");
        tag.remove("y");
        tag.remove("z");
        return tag;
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

    /** The solid top layers of the preview's ground, under and around the structure. Water and lava are left out, as they'd pour off the edge. */
    private void ground(ServerLevel level) {
        SandboxTerrain terrain = layout.snapshot().terrain();
        int surface = terrain.surface();
        if (surface == Integer.MIN_VALUE) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = surface - GROUND_DEPTH; y < surface; y++) {
            BlockState state = terrain.stateAt(y);
            if (state.isAir() || !state.getFluidState().isEmpty()) {
                continue;
            }
            for (int x = area.minX(); x <= area.maxX(); x++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    pos.set(x, y, z);
                    if (level.isInWorldBounds(pos)) {
                        level.setBlock(pos, state, FLAGS);
                        outside.put(pos.asLong(), state);
                    }
                }
            }
        }
    }

    /** What the preview built outside every template's box: the pieces the structure's code built. */
    private void built(ServerLevel level) {
        StructureSnapshot snapshot = layout.snapshot();
        BlockPos origin = snapshot.origin().offset(dx, 0, dz);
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
            CompoundTag data = tag.copy();
            data.putInt("x", at.getX());
            data.putInt("y", at.getY());
            data.putInt("z", at.getZ());
            try {
                //? if >=1.21 {
                /*BlockEntity blockEntity = BlockEntity.loadStatic(at, level.getBlockState(at), data, level.registryAccess());
                *///?} else {
                BlockEntity blockEntity = BlockEntity.loadStatic(at, level.getBlockState(at), data);
                //?}
                if (blockEntity != null) {
                    level.setBlockEntity(blockEntity);
                }
            } catch (RuntimeException e) {
                JesLog.debug("Couldn't put back the block entity at {} in a structure edit plot", at, e);
            }
        }
    }

    /** The palette a template shows: chosen as the game chooses it where the preview placed the template. */
    private static RandomSource paletteRandom(EditLayout.Template template) {
        return RandomSource.create(Mth.getSeed(template.offset()));
    }
}
