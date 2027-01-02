package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.JustEnoughStructures;
import static com.finndog.justenoughstructures.gametest.TestSupport.copy;
import static com.finndog.justenoughstructures.gametest.TestSupport.firstBlock;
import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.client.screen.NeedsLook;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplateManagerAccessor;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.network.Requests;
import com.finndog.justenoughstructures.network.ServerPackets;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.Choices;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.Outcome;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;

/**
 * Saved structure changes that no longer fit their piece are recorded with what the piece has there
 * now, for each kind of change, and a piece that's gone or that nothing has loaded yet is found when
 * every changed piece is checked. Tests write their files in a fresh temporary folder.
 */
public final class MisfitTests {
    private static final ResourceLocation WRECK = Ids.parse("shipwreck/upsidedown_backhalf");
    private static final int PALETTE = 2;
    private static final ResourceLocation TOWER = Ids.parse("pillager_outpost/watchtower");
    private static final ResourceLocation BASIN = Ids.parse("bastion/treasure/bases/lava_basin");
    private static final ResourceLocation GONE = Ids.of("justenoughstructures", "test/renamed_piece");

    private MisfitTests() {
    }

    private static Path freshFolder() {
        try {
            Path dir = Files.createTempDirectory("jes-misfits");
            LootOverrides.setFolder(dir);
            reloadAll();
            return dir;
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
    }

    private static void reloadAll() {
        BlockPatches.reloaded();
        ContainerPatches.reloaded();
        SpawnerPatches.reloaded();
        MobPatches.reloaded();
    }

    private static void leaveFolder() {
        LootOverrides.setFolder(null);
        reloadAll();
    }

    private static void write(Path dir, String file, String patches) throws IOException {
        Files.writeString(dir.resolve(file), "{\"patches\": [" + patches + "]}");
        reloadAll();
    }

    private static String pos(BlockPos pos) {
        return "[" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "]";
    }

    private static StructureTemplate loaded(GameTestHelper helper, ResourceLocation id) {
        StructureTemplate template = helper.getLevel().getServer().getStructureManager().get(id).orElse(null);
        helper.assertTrue(template != null, id + " didn't load");
        return template;
    }

    private static StructureTemplate.StructureBlockInfo at(StructureTemplate.Palette palette, BlockPos pos) {
        return palette.blocks().stream().filter(info -> info.pos().equals(pos)).findFirst().orElse(null);
    }

    /** The one misfit {@code template} was found with at {@code pos}, failing unless there's exactly one. */
    private static Misfits.Misfit only(GameTestHelper helper, StructureTemplate template, Misfits.Kind kind, BlockPos pos) {
        List<Misfits.Misfit> found = Misfits.of(template).stream().filter(misfit -> misfit.kind() == kind && misfit.pos().equals(pos)).toList();
        helper.assertTrue(found.size() == 1, "expected one " + kind + " change at " + pos.toShortString() + " recorded as not fitting, got " + Misfits.of(template));
        return found.get(0);
    }

    private static void expect(GameTestHelper helper, Misfits.Misfit misfit, Misfits.Reason reason, String made, String now) {
        helper.assertTrue(misfit.reason() == reason && misfit.made().equals(made) && misfit.now().equals(now),
                "expected " + reason + " made against \"" + made + "\" with \"" + now + "\" there now, got " + misfit);
    }

    /**
     * Block changes made against another block, for a palette the piece doesn't have and for a spot
     * outside it are each recorded once, however often the piece loads; one that fits isn't.
     */
    public static void blockChangesThatDontFitAreRecorded(GameTestHelper helper) {
        StructureTemplate wreck = loaded(helper, WRECK);
        List<StructureTemplate.StructureBlockInfo> plain = ((StructureTemplateAccessor) wreck).justenoughstructures$palettes().get(PALETTE).blocks().stream()
                .filter(info -> info.nbt() == null && !info.state().isAir() && !info.pos().equals(BlockPos.ZERO)).toList();
        // The fitting change names its block by id alone, so it needs one in its usual state.
        StructureTemplate.StructureBlockInfo fitting = plain.stream().filter(info -> info.state().equals(info.state().getBlock().defaultBlockState()))
                .reduce((first, second) -> second).orElse(null);
        StructureTemplate.StructureBlockInfo stale = plain.isEmpty() ? null : plain.get(0);
        helper.assertTrue(fitting != null && stale != null && fitting != stale, "the shipwreck piece lacks two plain blocks, one in its usual state, in palette " + PALETTE);
        BlockPos outside = new BlockPos(wreck.getSize().getX(), 0, 0);
        String fittingName = BuiltInRegistries.BLOCK.getKey(fitting.state().getBlock()).toString();
        Path dir = freshFolder();
        try {
            write(dir, "blocks.json", """
                    {"template": "%1$s", "palette": %2$d, "pos": %3$s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%1$s", "palette": 99, "pos": [0, 0, 0], "original": "void", "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%1$s", "palette": %2$d, "pos": %4$s, "original": "void", "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%1$s", "palette": %2$d, "pos": %5$s, "original": {"Name": "%6$s"}, "block": {"Name": "minecraft:gold_block"}}
                    """.formatted(WRECK, PALETTE, pos(stale.pos()), pos(outside), pos(fitting.pos()), fittingName));
            StructureTemplate edited = copy(wreck);
            BlockPatches.apply(WRECK, edited);
            BlockPatches.apply(WRECK, edited);
            List<Misfits.Misfit> found = Misfits.of(edited);
            helper.assertTrue(found.size() == 3, "expected three block changes recorded as not fitting, got " + found);
            Misfits.Misfit other = only(helper, edited, Misfits.Kind.BLOCK, stale.pos());
            expect(helper, other, Misfits.Reason.OTHER_BLOCK, BlockStateParser.serialize(Blocks.EMERALD_BLOCK.defaultBlockState()), BlockStateParser.serialize(stale.state()));
            helper.assertTrue(other.template().equals(WRECK) && other.palette() == PALETTE && !other.used(), "the stale change was recorded as " + other);
            expect(helper, only(helper, edited, Misfits.Kind.BLOCK, BlockPos.ZERO), Misfits.Reason.NO_PALETTE, "", "");
            expect(helper, only(helper, edited, Misfits.Kind.BLOCK, outside), Misfits.Reason.OUTSIDE, "", "");
            helper.assertTrue(Misfits.of(wreck).isEmpty(), "changing a copy recorded misfits for the loaded piece: " + Misfits.of(wreck));
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /** A block change made against data the mod has changed since is recorded with both. */
    public static void blockDataChangesThatDontFitAreRecorded(GameTestHelper helper) {
        StructureTemplate wreck = loaded(helper, WRECK);
        StructureTemplate.Palette palette = ((StructureTemplateAccessor) wreck).justenoughstructures$palettes().get(PALETTE);
        BlockPos spot = null;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(wreck.getSize().getX() - 1, wreck.getSize().getY() - 1, wreck.getSize().getZ() - 1))) {
            if (at(palette, pos) == null) {
                spot = pos.immutable();
            }
        }
        helper.assertTrue(spot != null, "the shipwreck piece has no empty spot in palette " + PALETTE);
        Path dir = freshFolder();
        try {
            // The mod's piece: a barrel with the igloo's loot, put there by a change first.
            write(dir, "blocks.json", """
                    {"template": "%s", "palette": %d, "pos": %s, "original": "void", "block": {"Name": "minecraft:barrel"}, "nbt": "{LootTable:\\"minecraft:chests/igloo_chest\\"}"}
                    """.formatted(WRECK, PALETTE, pos(spot)));
            StructureTemplate mods = copy(wreck);
            BlockPatches.apply(WRECK, mods);
            StructureTemplate.StructureBlockInfo barrel = at(((StructureTemplateAccessor) mods).justenoughstructures$palettes().get(PALETTE), spot);
            helper.assertTrue(barrel != null && barrel.state().is(Blocks.BARREL) && barrel.nbt() != null, "the mod's barrel wasn't made: " + barrel);
            helper.assertTrue(Misfits.of(mods).isEmpty(), "a change that fits was recorded: " + Misfits.of(mods));
            // A change made when the barrel had the dungeon's loot.
            write(dir, "blocks.json", """
                    {"template": "%s", "palette": %d, "pos": %s, "original": {"Name": "minecraft:barrel"}, "original_nbt": "{LootTable:\\"minecraft:chests/simple_dungeon\\"}",
                     "block": {"Name": "minecraft:barrel"}, "nbt": "{LootTable:\\"minecraft:chests/buried_treasure\\"}"}
                    """.formatted(WRECK, PALETTE, pos(spot)));
            BlockPatches.apply(WRECK, mods);
            Misfits.Misfit misfit = only(helper, mods, Misfits.Kind.BLOCK, spot);
            helper.assertTrue(misfit.reason() == Misfits.Reason.OTHER_DATA && misfit.made().contains("simple_dungeon") && misfit.now().contains("igloo_chest")
                    && misfit.made().startsWith(BlockStateParser.serialize(barrel.state())), "the changed data was recorded as " + misfit);

            // A change made against data at a block that holds none, as a hand-edited file can say.
            StructureTemplate.StructureBlockInfo plain = palette.blocks().stream()
                    .filter(info -> info.nbt() == null && !info.state().isAir() && !info.state().hasBlockEntity()
                            && info.state() == info.state().getBlock().defaultBlockState()).findFirst().orElse(null);
            helper.assertTrue(plain != null, "the shipwreck piece has no block without data in palette " + PALETTE);
            write(dir, "blocks.json", """
                    {"template": "%s", "palette": %d, "pos": %s, "original": {"Name": "%s"}, "original_nbt": "{Lock:\\"key\\"}", "block": {"Name": "minecraft:gold_block"}}
                    """.formatted(WRECK, PALETTE, pos(plain.pos()), BuiltInRegistries.BLOCK.getKey(plain.state().getBlock())));
            StructureTemplate dataless = copy(wreck);
            BlockPatches.apply(WRECK, dataless);
            Misfits.Misfit dataMisfit = only(helper, dataless, Misfits.Kind.BLOCK, plain.pos());
            helper.assertTrue(dataMisfit.reason() == Misfits.Reason.OTHER_DATA, "a change made against data at a block without any was recorded as " + dataMisfit);
            helper.assertTrue(at(((StructureTemplateAccessor) dataless).justenoughstructures$palettes().get(PALETTE), plain.pos()).state() == plain.state(),
                    "a change made against data the block can't hold was made");

            // Saving no changes at all is turned down.
            ServerConfig.Settings settings = ServerConfig.get();
            try {
                ServerConfig.set(settings.withContainerChanges(true));
                Outcome none = BlockPatches.save(helper.getLevel().getServer().getStructureManager(), WRECK, PALETTE, List.of());
                helper.assertTrue(!none.done() && none.message().getContents() instanceof TranslatableContents said && said.getKey().endsWith("block.nothing"),
                        "saving no block changes was answered with " + none);
            } finally {
                ServerConfig.set(settings);
            }
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /** Taking out a mob the piece no longer has is recorded; adding one never is. */
    public static void mobChangesThatDontFitAreRecorded(GameTestHelper helper) {
        StructureTemplate wreck = loaded(helper, WRECK);
        Path dir = freshFolder();
        try {
            write(dir, "mobs.json", """
                    {"template": "%1$s", "pos": [1, 1, 1], "type": "minecraft:zombie", "at": [1.5, 1.0, 1.5]},
                    {"template": "%1$s", "pos": [2, 1, 1], "type": "minecraft:pig", "at": [2.5, 1.0, 1.5], "nbt": "{}"},
                    {"template": "%1$s", "pos": [3, 1, 3], "type": "minecraft:zombie", "at": [3.5, 1.0, 3.5]}
                    """.formatted(WRECK));
            StructureTemplate changed = copy(wreck);
            // A zombie the piece has, which the third change takes out.
            CompoundTag zombie = new CompoundTag();
            zombie.putString("id", "minecraft:zombie");
            List<StructureTemplate.StructureEntityInfo> mobs = ((StructureTemplateAccessor) changed).justenoughstructures$entities();
            mobs.add(new StructureTemplate.StructureEntityInfo(new Vec3(3.5, 1.0, 3.5), new BlockPos(3, 1, 3), zombie));
            MobPatches.apply(WRECK, changed);
            helper.assertTrue(mobs.stream().noneMatch(info -> info.pos.equals(new Vec3(3.5, 1.0, 3.5))), "the zombie the piece has wasn't taken out");
            helper.assertTrue(Misfits.of(changed).size() == 1, "expected one mob change recorded as not fitting, got " + Misfits.of(changed));
            Misfits.Misfit misfit = only(helper, changed, Misfits.Kind.MOB, new BlockPos(1, 1, 1));
            expect(helper, misfit, Misfits.Reason.NO_MOB, "minecraft:zombie 1.50,1.00,1.50", "");
            helper.assertTrue(misfit.palette() == -1, "a mob change was recorded for palette " + misfit.palette());
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * A container change for a block the piece no longer has there is recorded and not used; one whose
     * loot table the mod changed is recorded and still used.
     */
    public static void containerChangesThatDontFitAreRecorded(GameTestHelper helper) {
        StructureTemplate tower = loaded(helper, TOWER);
        StructureTemplate.StructureBlockInfo chest = firstBlock(tower, ContainerPatches::hasTable);
        helper.assertTrue(chest != null, "the watchtower has no container with a loot table");
        String block = SpawnerPatches.blockOf(chest).toString();
        String table = ContainerPatches.tableOf(chest);
        Path dir = freshFolder();
        try {
            write(dir, "containers.json", """
                    {"template": "%s", "pos": %s, "block": "minecraft:dispenser", "original": "%s", "table": "minecraft:chests/igloo_chest"}
                    """.formatted(TOWER, pos(chest.pos()), table));
            StructureTemplate moved = copy(tower);
            ContainerPatches.apply(TOWER, moved);
            Misfits.Misfit gone = only(helper, moved, Misfits.Kind.CONTAINER, chest.pos());
            expect(helper, gone, Misfits.Reason.NO_CONTAINER, "minecraft:dispenser " + table, block + " " + table);
            helper.assertTrue(!gone.used(), "a container change that wasn't used was recorded as used");

            write(dir, "containers.json", """
                    {"template": "%s", "pos": %s, "block": "%s", "original": "minecraft:chests/simple_dungeon", "table": "minecraft:chests/igloo_chest"}
                    """.formatted(TOWER, pos(chest.pos()), block));
            StructureTemplate changed = copy(tower);
            ContainerPatches.apply(TOWER, changed);
            Misfits.Misfit kept = only(helper, changed, Misfits.Kind.CONTAINER, chest.pos());
            expect(helper, kept, Misfits.Reason.CHANGED, block + " minecraft:chests/simple_dungeon", block + " " + table);
            helper.assertTrue(kept.used(), "a container change used over the mod's was recorded as not used");
            helper.assertTrue("minecraft:chests/igloo_chest".equals(ContainerPatches.tableOf(firstBlock(changed, info -> info.pos().equals(chest.pos())))),
                    "the container change wasn't used over the mod's");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * A spawner change for a block the piece no longer has there, or into a block a spawner can't
     * become, is recorded and not used; one whose mob the mod changed is recorded and still used.
     */
    public static void spawnerChangesThatDontFitAreRecorded(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate basin = loaded(helper, BASIN);
        StructureTemplate.StructureBlockInfo spawner = firstBlock(basin, SpawnerPatches::isSpawner);
        helper.assertTrue(spawner != null, "the lava basin has no spawner");
        String block = SpawnerPatches.blockOf(spawner).toString();
        String mob = SpawnerPatches.mobOf(spawner.nbt());
        Path dir = freshFolder();
        try {
            write(dir, "spawners.json", """
                    {"template": "%s", "pos": %s, "block": "minecraft:chest", "original": "%s", "mob": "minecraft:husk"}
                    """.formatted(BASIN, pos(spawner.pos()), mob));
            StructureTemplate moved = copy(basin);
            SpawnerPatches.apply(BASIN, moved, server.getResourceManager());
            expect(helper, only(helper, moved, Misfits.Kind.SPAWNER, spawner.pos()), Misfits.Reason.NO_SPAWNER, "minecraft:chest " + mob, block + " " + mob);

            write(dir, "spawners.json", """
                    {"template": "%s", "pos": %s, "block": "%s", "original": "%s", "mob": "minecraft:husk", "to": "minecraft:stone"}
                    """.formatted(BASIN, pos(spawner.pos()), block, mob));
            StructureTemplate stone = copy(basin);
            SpawnerPatches.apply(BASIN, stone, server.getResourceManager());
            expect(helper, only(helper, stone, Misfits.Kind.SPAWNER, spawner.pos()), Misfits.Reason.CANT_BECOME, block + " " + mob, block + " " + mob);

            write(dir, "spawners.json", """
                    {"template": "%s", "pos": %s, "block": "%s", "original": "minecraft:zombie", "mob": "minecraft:husk"}
                    """.formatted(BASIN, pos(spawner.pos()), block));
            StructureTemplate changed = copy(basin);
            SpawnerPatches.apply(BASIN, changed, server.getResourceManager());
            Misfits.Misfit kept = only(helper, changed, Misfits.Kind.SPAWNER, spawner.pos());
            expect(helper, kept, Misfits.Reason.CHANGED, block + " minecraft:zombie", block + " " + mob);
            helper.assertTrue(kept.used(), "a spawner change used over the mod's was recorded as not used");
            helper.assertTrue("minecraft:husk".equals(SpawnerPatches.mobOf(firstBlock(changed, info -> info.pos().equals(spawner.pos())).nbt())),
                    "the spawner change wasn't used over the mod's");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * Checking every changed piece finds each change to a piece that's gone, as after its mod renamed
     * it, and loads a changed piece nothing has loaded yet to find its misfits. Once the changes are
     * taken away, the gone piece isn't reported any more.
     */
    public static void checkingFindsGoneAndUnusedPieces(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate wreck = loaded(helper, WRECK);
        StructureTemplate.StructureBlockInfo stale = ((StructureTemplateAccessor) wreck).justenoughstructures$palettes().get(PALETTE).blocks().stream()
                .filter(info -> info.nbt() == null && !info.state().isAir() && info.state() == info.state().getBlock().defaultBlockState()).findFirst().orElse(null);
        helper.assertTrue(stale != null, "the shipwreck piece has no plain block in palette " + PALETTE);
        Path dir = freshFolder();
        try {
            Files.writeString(dir.resolve("containers.json"), """
                    {"patches": [{"template": "%s", "pos": [1, 2, 3], "block": "minecraft:chest", "original": "minecraft:chests/simple_dungeon", "table": "minecraft:chests/igloo_chest"}]}
                    """.formatted(GONE));
            Files.writeString(dir.resolve("spawners.json"), """
                    {"patches": [{"template": "%s", "pos": [4, 5, 6], "block": "minecraft:spawner", "original": "minecraft:zombie", "mob": "minecraft:husk"}]}
                    """.formatted(GONE));
            Files.writeString(dir.resolve("mobs.json"), """
                    {"patches": [{"template": "%s", "pos": [7, 8, 9], "type": "minecraft:zombie", "at": [7.5, 8.0, 9.5]}]}
                    """.formatted(GONE));
            write(dir, "blocks.json", """
                    {"template": "%1$s", "palette": 0, "pos": [0, 1, 2], "original": {"Name": "minecraft:stone"}, "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%2$s", "palette": %3$d, "pos": %4$s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}}
                    """.formatted(GONE, WRECK, PALETTE, pos(stale.pos())));
            // As if nothing had loaded the shipwreck piece since the change was saved.
            ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(WRECK);
            List<Misfits.Misfit> found = Misfits.check(server.getStructureManager());

            List<Misfits.Misfit> gone = found.stream().filter(misfit -> misfit.template().equals(GONE)).toList();
            helper.assertTrue(gone.size() == 4 && gone.stream().allMatch(misfit -> misfit.reason() == Misfits.Reason.NO_PIECE && misfit.now().isEmpty()),
                    "expected the gone piece's four changes, got " + gone);
            for (Misfits.Kind kind : Misfits.Kind.values()) {
                helper.assertTrue(gone.stream().anyMatch(misfit -> misfit.kind() == kind), "the gone piece's " + kind + " change wasn't found: " + gone);
            }
            helper.assertTrue(gone.stream().anyMatch(misfit -> misfit.kind() == Misfits.Kind.BLOCK && misfit.palette() == 0
                            && misfit.made().equals(BlockStateParser.serialize(Blocks.STONE.defaultBlockState()))),
                    "the gone piece's block change wasn't recorded with its palette and block: " + gone);
            helper.assertTrue(gone.stream().anyMatch(misfit -> misfit.kind() == Misfits.Kind.CONTAINER && misfit.made().equals("minecraft:chest minecraft:chests/simple_dungeon")),
                    "the gone piece's container change wasn't recorded with what it was made against: " + gone);

            List<Misfits.Misfit> unused = found.stream().filter(misfit -> misfit.template().equals(WRECK)).toList();
            helper.assertTrue(unused.size() == 1 && unused.get(0).reason() == Misfits.Reason.OTHER_BLOCK && unused.get(0).pos().equals(stale.pos()),
                    "the piece nothing had loaded wasn't checked: " + unused);

            // The change replaced in Pack tools by one that fits: the piece keeps its record until /reload, the list doesn't.
            write(dir, "blocks.json", """
                    {"template": "%1$s", "palette": 0, "pos": [0, 1, 2], "original": {"Name": "minecraft:stone"}, "block": {"Name": "minecraft:gold_block"}},
                    {"template": "%2$s", "palette": %3$d, "pos": %4$s, "original": {"Name": "%5$s"}, "block": {"Name": "minecraft:gold_block"}}
                    """.formatted(GONE, WRECK, PALETTE, pos(stale.pos()), BuiltInRegistries.BLOCK.getKey(stale.state().getBlock())));
            helper.assertTrue(Misfits.check(server.getStructureManager()).stream().noneMatch(misfit -> misfit.template().equals(WRECK)),
                    "a change replaced since the piece loaded is still listed as not fitting: " + Misfits.check(server.getStructureManager()));

            for (String file : List.of("blocks.json", "containers.json", "spawners.json", "mobs.json")) {
                Files.delete(dir.resolve(file));
            }
            reloadAll();
            helper.assertTrue(Misfits.check(server.getStructureManager()).stream().noneMatch(misfit -> misfit.template().equals(GONE)),
                    "the gone piece was still reported after its changes were taken away");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
            // Loaded again without the test's changes when next used.
            ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(WRECK);
        }
        helper.succeed();
    }

    /** The one misfit checking every changed piece finds for {@code template} at {@code pos}, failing unless there's exactly one. */
    private static Misfits.Misfit checked(GameTestHelper helper, ResourceLocation template, Misfits.Kind kind, BlockPos pos) {
        MinecraftServer server = helper.getLevel().getServer();
        // Loaded again with the files as they are now.
        ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(template);
        List<Misfits.Misfit> found = Misfits.check(server.getStructureManager()).stream()
                .filter(misfit -> misfit.template().equals(template) && misfit.kind() == kind && misfit.pos().equals(pos)).toList();
        helper.assertTrue(found.size() <= 1, "expected at most one " + kind + " change at " + pos.toShortString() + " in " + template + " not fitting, got " + found);
        return found.isEmpty() ? null : found.get(0);
    }

    private static Choices.Pick pick(Misfits.Misfit misfit, Choices.Choice choice) {
        return new Choices.Pick(misfit.kind(), misfit.template(), misfit.palette(), misfit.pos(), choice);
    }

    /** How many entries a change file's removed list has. */
    private static int removedIn(Path dir, String file) throws IOException {
        com.google.gson.JsonObject json = com.google.gson.JsonParser.parseString(Files.readString(dir.resolve(file))).getAsJsonObject();
        return json.has("removed") ? json.getAsJsonArray("removed").size() : 0;
    }

    /**
     * Each choice after an update changes the files as it says, and the change fits again or is gone
     * afterwards. Mine on a block saves it again over the mod's block, the old entry going to the
     * removed list; The mod's moves it to the removed list. Mine on a chest's or spawner's table or mob
     * the mod changed makes it over the mod's. Remove them takes away a gone piece's changes. A choice
     * for a change that fits again, and Mine for one that can't be kept, are left out.
     */
    public static void choicesChangeTheSavedFiles(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate wreck = loaded(helper, WRECK);
        StructureTemplate.StructureBlockInfo stale = ((StructureTemplateAccessor) wreck).justenoughstructures$palettes().get(PALETTE).blocks().stream()
                .filter(info -> info.nbt() == null && !info.state().isAir() && info.state() == info.state().getBlock().defaultBlockState()).findFirst().orElse(null);
        helper.assertTrue(stale != null, "the shipwreck piece has no plain block in palette " + PALETTE);
        StructureTemplate tower = loaded(helper, TOWER);
        StructureTemplate.StructureBlockInfo chest = firstBlock(tower, ContainerPatches::hasTable);
        helper.assertTrue(chest != null, "the watchtower has no container with a loot table");
        StructureTemplate basin = loaded(helper, BASIN);
        StructureTemplate.StructureBlockInfo spawner = firstBlock(basin, SpawnerPatches::isSpawner);
        helper.assertTrue(spawner != null, "the lava basin has no spawner");
        String table = ContainerPatches.tableOf(chest);
        String mob = SpawnerPatches.mobOf(spawner.nbt());
        String staleBlock = """
                {"template": "%s", "palette": %d, "pos": %s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}}
                """.formatted(WRECK, PALETTE, pos(stale.pos()));
        ServerConfig.Settings settings = ServerConfig.get();
        Path configRoot = JustEnoughStructures.configDir().getParent();
        Path dir = freshFolder();
        try {
            JustEnoughStructures.setConfigDir(Files.createTempDirectory("jes-choices-rules"));
            ServerConfig.set(settings.withContainerChanges(true));
            PackToolsServer.reloaded();
            // Mine while changes are turned off, waiting for the /reload: refused, and the change is left as it was.
            write(dir, "blocks.json", staleBlock);
            Misfits.Misfit block = checked(helper, WRECK, Misfits.Kind.BLOCK, stale.pos());
            helper.assertTrue(block != null && block.reason() == Misfits.Reason.OTHER_BLOCK, "the block change wasn't found not fitting: " + block);
            PackToolsServer.saveRules(server, ServerConfig.get().withContainerChanges(false));
            helper.assertTrue(!ServerConfig.get().containerChanges() && PackToolsServer.containerChangesInUse(),
                    "turning changes off in the rules didn't wait for the /reload");
            Choices.Result off = Choices.apply(server.getStructureManager(), List.of(pick(block, Choices.Choice.MINE)));
            ServerConfig.set(settings.withContainerChanges(true));
            PackToolsServer.reloaded();
            helper.assertTrue(off.done() == 0 && off.problem() != null && BlockPatches.find(WRECK, PALETTE, stale.pos()) != null
                    && removedIn(dir, "blocks.json") == 0, "Mine with changes turned off lost the change or wasn't refused: " + off);

            // Mine on a block, picked three times, once The mod's first: the last pick is carried out, once.
            Choices.Result mine = Choices.apply(server.getStructureManager(), List.of(pick(block, Choices.Choice.MODS), pick(block, Choices.Choice.MINE),
                    pick(block, Choices.Choice.MINE)));
            BlockPatches.Patch kept = BlockPatches.find(WRECK, PALETTE, stale.pos());
            helper.assertTrue(mine.done() == 1 && mine.problem() == null, "Mine on a block wasn't carried out: " + mine);
            helper.assertTrue(kept != null && kept.original() == stale.state() && kept.block() == Blocks.GOLD_BLOCK.defaultBlockState(),
                    "Mine didn't save the block again over the mod's " + stale.state() + ": " + kept);
            helper.assertTrue(removedIn(dir, "blocks.json") == 1, "Mine didn't keep the old block change in the removed list");
            helper.assertTrue(checked(helper, WRECK, Misfits.Kind.BLOCK, stale.pos()) == null, "the block change kept with Mine still doesn't fit");

            // The mod's on a block, then a choice for a change that's gone already.
            write(dir, "blocks.json", staleBlock);
            block = checked(helper, WRECK, Misfits.Kind.BLOCK, stale.pos());
            Choices.Result mods = Choices.apply(server.getStructureManager(), List.of(pick(block, Choices.Choice.MODS)));
            helper.assertTrue(mods.done() == 1 && BlockPatches.find(WRECK, PALETTE, stale.pos()) == null && removedIn(dir, "blocks.json") == 1,
                    "The mod's didn't move the block change to the removed list: " + mods);
            Choices.Result again = Choices.apply(server.getStructureManager(), List.of(pick(block, Choices.Choice.MODS), pick(block, Choices.Choice.MINE)));
            helper.assertTrue(again.done() == 0 && again.problem() == null && removedIn(dir, "blocks.json") == 1,
                    "choices for a change that's gone were carried out: " + again);
            // Pack tools is told none were made, and nothing is reloaded for them.
            Component none = PackToolsServer.choose(server, List.of(pick(block, Choices.Choice.MODS)));
            helper.assertTrue(none.getContents() instanceof TranslatableContents said && said.getKey().endsWith("choices.none_made"),
                    "Pack tools was told " + none.getString() + " for choices with nothing left to do");

            // Mine on a chest whose table the mod changed.
            write(dir, "containers.json", """
                    {"template": "%s", "pos": %s, "block": "%s", "original": "minecraft:chests/simple_dungeon", "table": "minecraft:chests/igloo_chest"}
                    """.formatted(TOWER, pos(chest.pos()), SpawnerPatches.blockOf(chest)));
            Misfits.Misfit container = checked(helper, TOWER, Misfits.Kind.CONTAINER, chest.pos());
            helper.assertTrue(container != null && container.reason() == Misfits.Reason.CHANGED, "the chest change wasn't found not fitting: " + container);
            Choices.Result chestMine = Choices.apply(server.getStructureManager(), List.of(pick(container, Choices.Choice.MINE)));
            ContainerPatches.Patch chestKept = ContainerPatches.find(TOWER, chest.pos());
            helper.assertTrue(chestMine.done() == 1 && chestKept != null && table.equals(chestKept.original())
                            && chestKept.table().toString().equals("minecraft:chests/igloo_chest") && removedIn(dir, "containers.json") == 1,
                    "Mine didn't make the chest change over the mod's table " + table + ": " + chestKept);
            helper.assertTrue(checked(helper, TOWER, Misfits.Kind.CONTAINER, chest.pos()) == null, "the chest change kept with Mine still doesn't fit");

            // Mine on the chest's block, which a chest change also changes as the piece loads: made over the mod's own chest.
            write(dir, "blocks.json", """
                    {"template": "%s", "palette": 0, "pos": %s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:barrel"}}
                    """.formatted(TOWER, pos(chest.pos())));
            Misfits.Misfit chestBlock = checked(helper, TOWER, Misfits.Kind.BLOCK, chest.pos());
            helper.assertTrue(chestBlock != null && chestBlock.reason() == Misfits.Reason.OTHER_BLOCK, "the chest's block change wasn't found not fitting: " + chestBlock);
            Choices.Result chestBlockMine = Choices.apply(server.getStructureManager(), List.of(pick(chestBlock, Choices.Choice.MINE)));
            BlockPatches.Patch overChest = BlockPatches.find(TOWER, 0, chest.pos());
            helper.assertTrue(chestBlockMine.done() == 1 && overChest != null && overChest.original() == chest.state() && overChest.originalNbt() != null
                            && table.equals(Nbt.string(overChest.originalNbt(), "LootTable")),
                    "Mine on the chest's block wasn't made over the mod's own chest with " + table + ": " + overChest);
            helper.assertTrue(checked(helper, TOWER, Misfits.Kind.BLOCK, chest.pos()) == null, "the chest's block change kept with Mine still doesn't fit");

            // The mod's on a chest, whose change is for every palette.
            write(dir, "blocks.json", "");
            write(dir, "containers.json", """
                    {"template": "%s", "pos": %s, "block": "%s", "original": "minecraft:chests/simple_dungeon", "table": "minecraft:chests/igloo_chest"}
                    """.formatted(TOWER, pos(chest.pos()), SpawnerPatches.blockOf(chest)));
            container = checked(helper, TOWER, Misfits.Kind.CONTAINER, chest.pos());
            Choices.Result chestMods = Choices.apply(server.getStructureManager(), List.of(pick(container, Choices.Choice.MODS)));
            helper.assertTrue(chestMods.done() == 1 && ContainerPatches.find(TOWER, chest.pos()) == null && removedIn(dir, "containers.json") == 1,
                    "The mod's didn't move the chest change to the removed list: " + chestMods);

            // Mine on a spawner whose mob the mod changed.
            write(dir, "spawners.json", """
                    {"template": "%s", "pos": %s, "block": "%s", "original": "minecraft:zombie", "mob": "minecraft:husk"}
                    """.formatted(BASIN, pos(spawner.pos()), SpawnerPatches.blockOf(spawner)));
            Misfits.Misfit spawnerMisfit = checked(helper, BASIN, Misfits.Kind.SPAWNER, spawner.pos());
            helper.assertTrue(spawnerMisfit != null && spawnerMisfit.reason() == Misfits.Reason.CHANGED, "the spawner change wasn't found not fitting: " + spawnerMisfit);
            Choices.Result spawnerMine = Choices.apply(server.getStructureManager(), List.of(pick(spawnerMisfit, Choices.Choice.MINE)));
            SpawnerPatches.Patch spawnerKept = SpawnerPatches.find(BASIN, spawner.pos());
            helper.assertTrue(spawnerMine.done() == 1 && spawnerKept != null && mob.equals(spawnerKept.original()) && "minecraft:husk".equals(spawnerKept.mob())
                            && removedIn(dir, "spawners.json") == 1,
                    "Mine didn't make the spawner change over the mod's mob " + mob + ": " + spawnerKept);
            helper.assertTrue(checked(helper, BASIN, Misfits.Kind.SPAWNER, spawner.pos()) == null, "the spawner change kept with Mine still doesn't fit");

            // Remove them for a gone piece: Mine can't be kept, so only The mod's is carried out.
            write(dir, "blocks.json", """
                    {"template": "%s", "palette": 0, "pos": [0, 1, 2], "original": {"Name": "minecraft:stone"}, "block": {"Name": "minecraft:gold_block"}}
                    """.formatted(GONE));
            Misfits.Misfit gone = checked(helper, GONE, Misfits.Kind.BLOCK, new BlockPos(0, 1, 2));
            helper.assertTrue(gone != null && gone.reason() == Misfits.Reason.NO_PIECE, "the gone piece's change wasn't found: " + gone);
            Choices.Result goneMine = Choices.apply(server.getStructureManager(), List.of(pick(gone, Choices.Choice.MINE)));
            helper.assertTrue(goneMine.done() == 0 && BlockPatches.find(GONE, 0, new BlockPos(0, 1, 2)) != null, "Mine was carried out for a gone piece: " + goneMine);
            Choices.Result removed = Choices.apply(server.getStructureManager(), List.of(pick(gone, Choices.Choice.MODS)));
            helper.assertTrue(removed.done() == 1 && checked(helper, GONE, Misfits.Kind.BLOCK, new BlockPos(0, 1, 2)) == null,
                    "Remove them didn't take away the gone piece's change: " + removed);
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            JustEnoughStructures.setConfigDir(configRoot);
            ServerConfig.set(settings);
            PackToolsServer.reloaded();
            leaveFolder();
            for (ResourceLocation id : List.of(WRECK, TOWER, BASIN)) {
                ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(id);
            }
        }
        helper.succeed();
    }

    /** Choices that change a file are used at once: the server reloads, so the piece loads again without the change. */
    public static void madeChoicesReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate wreck = loaded(helper, WRECK);
        StructureTemplate.StructureBlockInfo stale = ((StructureTemplateAccessor) wreck).justenoughstructures$palettes().get(PALETTE).blocks().stream()
                .filter(info -> info.nbt() == null && !info.state().isAir() && info.state() == info.state().getBlock().defaultBlockState()).findFirst().orElse(null);
        helper.assertTrue(stale != null, "the shipwreck piece has no plain block in palette " + PALETTE);
        ServerConfig.Settings settings = ServerConfig.get();
        Map<ResourceLocation, ?> pieces = ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded();
        Runnable tidy = () -> {
            ServerConfig.set(settings);
            PackToolsServer.reloaded();
            leaveFolder();
            pieces.remove(WRECK);
        };
        Object before;
        try {
            Path dir = freshFolder();
            ServerConfig.set(settings.withContainerChanges(true));
            PackToolsServer.reloaded();
            write(dir, "blocks.json", """
                    {"template": "%s", "palette": %d, "pos": %s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}}
                    """.formatted(WRECK, PALETTE, pos(stale.pos())));
            Misfits.Misfit block = checked(helper, WRECK, Misfits.Kind.BLOCK, stale.pos());
            helper.assertTrue(block != null, "the block change wasn't found not fitting");
            // The reload can be over before choosing returns.
            loaded(helper, WRECK);
            before = pieces.get(WRECK);
            Component made = PackToolsServer.choose(server, List.of(pick(block, Choices.Choice.MODS)));
            helper.assertTrue(made.getContents() instanceof TranslatableContents said && said.getKey().endsWith("choices.done"),
                    "Pack tools was told " + made.getString() + " for a choice that was made");
        } catch (RuntimeException e) {
            tidy.run();
            throw e;
        } catch (IOException e) {
            tidy.run();
            throw new AssertionError("couldn't write the test's files", e);
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(pieces.get(WRECK) != before, "the server didn't reload after the choice was made");
            tidy.run();
        });
    }

    /**
     * The mod's on a mob change or a spawner change that no longer fits moves it to its file's removed
     * list, so it isn't made any more and doesn't need a look. Mine on a mob the piece hasn't got is left
     * out, as there's nothing to keep it against.
     */
    public static void choosingTheModsForMobsAndSpawners(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        loaded(helper, WRECK);
        StructureTemplate basin = loaded(helper, BASIN);
        StructureTemplate.StructureBlockInfo spawner = firstBlock(basin, SpawnerPatches::isSpawner);
        helper.assertTrue(spawner != null, "the lava basin has no spawner");
        String block = SpawnerPatches.blockOf(spawner).toString();
        String mob = SpawnerPatches.mobOf(spawner.nbt());
        BlockPos zombieAt = new BlockPos(1, 1, 1);
        ServerConfig.Settings settings = ServerConfig.get();
        Path configRoot = JustEnoughStructures.configDir().getParent();
        Path dir = freshFolder();
        try {
            ServerConfig.set(settings.withContainerChanges(true));
            PackToolsServer.reloaded();
            // A zombie taken out that the piece hasn't got.
            write(dir, "mobs.json", """
                    {"template": "%s", "pos": %s, "type": "minecraft:zombie", "at": [1.5, 1.0, 1.5]}
                    """.formatted(WRECK, pos(zombieAt)));
            Misfits.Misfit mobMisfit = checked(helper, WRECK, Misfits.Kind.MOB, zombieAt);
            helper.assertTrue(mobMisfit != null && mobMisfit.reason() == Misfits.Reason.NO_MOB, "the mob change wasn't found not fitting: " + mobMisfit);
            Choices.Result mobMine = Choices.apply(server.getStructureManager(), List.of(pick(mobMisfit, Choices.Choice.MINE)));
            helper.assertTrue(mobMine.done() == 0 && mobMine.problem() == null && MobPatches.all().size() == 1 && removedIn(dir, "mobs.json") == 0,
                    "Mine on a mob the piece hasn't got was carried out: " + mobMine + ", " + MobPatches.all());
            Choices.Result mobMods = Choices.apply(server.getStructureManager(), List.of(pick(mobMisfit, Choices.Choice.MODS)));
            helper.assertTrue(mobMods.done() == 1 && mobMods.problem() == null && MobPatches.all().isEmpty() && removedIn(dir, "mobs.json") == 1,
                    "The mod's didn't move the mob change to the removed list: " + mobMods + ", " + MobPatches.all());
            helper.assertTrue(checked(helper, WRECK, Misfits.Kind.MOB, zombieAt) == null, "the mob change taken away with The mod's still needs a look");

            // A spawner whose mob the mod changed.
            write(dir, "spawners.json", """
                    {"template": "%s", "pos": %s, "block": "%s", "original": "minecraft:zombie", "mob": "minecraft:husk"}
                    """.formatted(BASIN, pos(spawner.pos()), block));
            Misfits.Misfit changed = checked(helper, BASIN, Misfits.Kind.SPAWNER, spawner.pos());
            helper.assertTrue(changed != null && changed.reason() == Misfits.Reason.CHANGED, "the spawner change wasn't found not fitting: " + changed);
            Choices.Result spawnerMods = Choices.apply(server.getStructureManager(), List.of(pick(changed, Choices.Choice.MODS)));
            helper.assertTrue(spawnerMods.done() == 1 && spawnerMods.problem() == null && SpawnerPatches.find(BASIN, spawner.pos()) == null
                    && removedIn(dir, "spawners.json") == 1, "The mod's didn't move the spawner change to the removed list: " + spawnerMods);
            helper.assertTrue(checked(helper, BASIN, Misfits.Kind.SPAWNER, spawner.pos()) == null, "the spawner change taken away with The mod's still needs a look");

            // A spawner change made for a chest the piece no longer has there.
            write(dir, "spawners.json", """
                    {"template": "%s", "pos": %s, "block": "minecraft:chest", "original": "%s", "mob": "minecraft:husk"}
                    """.formatted(BASIN, pos(spawner.pos()), mob));
            Misfits.Misfit noSpawner = checked(helper, BASIN, Misfits.Kind.SPAWNER, spawner.pos());
            helper.assertTrue(noSpawner != null && noSpawner.reason() == Misfits.Reason.NO_SPAWNER, "the spawner change for a chest wasn't found not fitting: " + noSpawner);
            Choices.Result goneMods = Choices.apply(server.getStructureManager(), List.of(pick(noSpawner, Choices.Choice.MODS)));
            helper.assertTrue(goneMods.done() == 1 && SpawnerPatches.find(BASIN, spawner.pos()) == null && removedIn(dir, "spawners.json") == 1,
                    "The mod's didn't move the spawner change for a chest to the removed list: " + goneMods);

            // Mine on a chest's and a spawner's change once chest and spawner changes are turned off, while that
            // waits for the /reload: both refused, Pack tools is told the first problem, and nothing is changed.
            StructureTemplate.StructureBlockInfo chest = firstBlock(loaded(helper, TOWER), ContainerPatches::hasTable);
            helper.assertTrue(chest != null, "the watchtower has no container with a loot table");
            write(dir, "containers.json", """
                    {"template": "%s", "pos": %s, "block": "%s", "original": "minecraft:chests/simple_dungeon", "table": "minecraft:chests/igloo_chest"}
                    """.formatted(TOWER, pos(chest.pos()), SpawnerPatches.blockOf(chest)));
            write(dir, "spawners.json", """
                    {"template": "%s", "pos": %s, "block": "%s", "original": "minecraft:zombie", "mob": "minecraft:husk"}
                    """.formatted(BASIN, pos(spawner.pos()), block));
            Misfits.Misfit container = checked(helper, TOWER, Misfits.Kind.CONTAINER, chest.pos());
            changed = checked(helper, BASIN, Misfits.Kind.SPAWNER, spawner.pos());
            helper.assertTrue(container != null && changed != null, "the chest's and spawner's changes weren't found not fitting: " + container + ", " + changed);
            JustEnoughStructures.setConfigDir(Files.createTempDirectory("jes-choices-off"));
            PackToolsServer.saveRules(server, ServerConfig.get().withContainerChanges(false));
            helper.assertTrue(!ServerConfig.get().containerChanges() && PackToolsServer.containerChangesInUse(),
                    "turning changes off in the rules didn't wait for the /reload");
            Component off = PackToolsServer.choose(server, List.of(pick(container, Choices.Choice.MINE), pick(changed, Choices.Choice.MINE)));
            helper.assertTrue(off.getContents() instanceof TranslatableContents said && said.getKey().endsWith("container.turned_off"),
                    "Mine with chest and spawner changes turned off was answered with " + off.getString());
            Choices.Result spawnerOff = Choices.apply(server.getStructureManager(), List.of(pick(changed, Choices.Choice.MINE)));
            helper.assertTrue(spawnerOff.done() == 0 && spawnerOff.problem() != null && spawnerOff.problem().getContents() instanceof TranslatableContents key
                    && key.getKey().endsWith("spawner.turned_off"), "Mine on a spawner with changes turned off wasn't refused: " + spawnerOff);
            helper.assertTrue(ContainerPatches.find(TOWER, chest.pos()) != null && SpawnerPatches.find(BASIN, spawner.pos()) != null
                    && removedIn(dir, "containers.json") == 0 && removedIn(dir, "spawners.json") == 0, "Mine with changes turned off changed the saved files");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            JustEnoughStructures.setConfigDir(configRoot);
            ServerConfig.set(settings);
            PackToolsServer.reloaded();
            leaveFolder();
            for (ResourceLocation id : List.of(WRECK, BASIN, TOWER)) {
                ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(id);
            }
        }
        helper.succeed();
    }

    /**
     * Uploads of choices and of edits to undo that don't read are dropped without an answer; undo from a
     * player who isn't editing says so; and the piece for the choices' preview is sent as loaded to a
     * player who can use Pack tools, and with no blocks to anyone else.
     */
    public static void uploadsAndPiecesAreAnswered(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings settings = ServerConfig.get();
        try {
            ServerConfig.set(packToolsFor(0));
            byte[] junk = Blobs.deflate(new byte[]{1, 2, 3});
            for (int kind : new int[]{JesNetwork.KIND_CHOICES, JesNetwork.KIND_UNDO_EDITS}) {
                List<byte[]> replies = MessageTests.sent(player, JesNetwork.EDIT_REPLY,
                        () -> PackToolsServer.onUploadPart(server, player, new Blobs.Part(40 + kind, kind, 40 + kind, 0, 1, junk)));
                helper.assertTrue(replies.isEmpty(), "an upload of kind " + kind + " that doesn't read was answered");
            }

            byte[] undo = Blobs.deflate(Blobs.toBytes(server.registryAccess(), buf -> PackToolsCodecs.writePlaces(buf, List.of(BlockPos.ZERO))));
            String notEditing = upload(helper, server, player, JesNetwork.KIND_UNDO_EDITS, 51, undo);
            helper.assertTrue(notEditing.endsWith("not_editing"), "undo from a player who isn't editing was answered with " + notEditing);
            helper.assertTrue(EditSessions.changes(player).isEmpty(), "a player who isn't editing has changes listed");
            helper.assertTrue(!EditSessions.sendChanges(player).done(), "the changes of a player who isn't editing were sent");

            StructureTemplate wreck = loaded(helper, WRECK);
            PackToolsCodecs.Piece sent = pieceSent(helper, player, 52);
            helper.assertTrue(sent.template().equals(WRECK) && sent.palette() == PALETTE && sent.size().equals(wreck.getSize())
                    && sent.blocks().size() == ((StructureTemplateAccessor) wreck).justenoughstructures$palettes().get(PALETTE).blocks().size(),
                    "the piece sent has " + sent.blocks().size() + " blocks, " + sent.size() + " big");
            // The same request as Pack tools' message reads.
            byte[] asked = Blobs.toBytes(server.registryAccess(), new Requests.Piece(54, WRECK, PALETTE)::write);
            List<byte[]> handled = MessageTests.sent(player, JesNetwork.TRANSFER,
                    () -> ServerPackets.handlers().get(JesNetwork.TOOLS_ACTION).handle(server, player, Blobs.fromBytes(server.registryAccess(), asked)));
            helper.assertTrue(handled.size() == 1 && Blobs.Part.read(Blobs.fromBytes(server.registryAccess(), handled.get(0))).kind() == JesNetwork.KIND_PIECE,
                    "a message asking for the piece was answered with " + handled.size() + " messages");
            ServerConfig.set(packToolsFor(4));
            PackToolsCodecs.Piece refused = pieceSent(helper, player, 53);
            helper.assertTrue(refused.blocks().isEmpty(), "a player who can't use Pack tools was sent " + refused.blocks().size() + " blocks of a piece");
        } finally {
            ServerConfig.set(settings);
        }
        helper.succeed();
    }

    /** The piece {@link PackToolsServer#onRequestPiece} sends {@code player} for the shipwreck piece's palette. */
    private static PackToolsCodecs.Piece pieceSent(GameTestHelper helper, ServerPlayer player, int requestId) {
        List<byte[]> sent = MessageTests.sent(player, JesNetwork.TRANSFER, () -> PackToolsServer.onRequestPiece(player, requestId, WRECK, PALETTE));
        helper.assertTrue(sent.size() == 1, "the piece went in " + sent.size() + " messages");
        Blobs.Part part = Blobs.Part.read(Blobs.fromBytes(player.level().registryAccess(), sent.get(0)));
        helper.assertTrue(part.kind() == JesNetwork.KIND_PIECE && part.requestId() == requestId && part.count() == 1,
                "the piece went as kind " + part.kind() + " for request " + part.requestId() + " in " + part.count() + " parts");
        return PackToolsCodecs.readPiece(Blobs.fromBytes(player.level().registryAccess(), Blobs.inflate(part.data())));
    }

    /**
     * Choices sent by a player who can't use Pack tools are turned down with no change made; the same
     * upload from a player who can is carried out.
     */
    public static void choicesFromPlayersWithoutPackToolsAreRefused(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate wreck = loaded(helper, WRECK);
        StructureTemplate.StructureBlockInfo stale = ((StructureTemplateAccessor) wreck).justenoughstructures$palettes().get(PALETTE).blocks().stream()
                .filter(info -> info.nbt() == null && !info.state().isAir() && info.state() == info.state().getBlock().defaultBlockState()).findFirst().orElse(null);
        helper.assertTrue(stale != null, "the shipwreck piece has no plain block in palette " + PALETTE);
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings settings = ServerConfig.get();
        Path dir = freshFolder();
        try {
            write(dir, "blocks.json", """
                    {"template": "%s", "palette": %d, "pos": %s, "original": {"Name": "minecraft:emerald_block"}, "block": {"Name": "minecraft:gold_block"}}
                    """.formatted(WRECK, PALETTE, pos(stale.pos())));
            Misfits.Misfit block = checked(helper, WRECK, Misfits.Kind.BLOCK, stale.pos());
            helper.assertTrue(block != null && block.reason() == Misfits.Reason.OTHER_BLOCK, "the block change wasn't found not fitting: " + block);
            byte[] upload = Blobs.deflate(Blobs.toBytes(server.registryAccess(), buf -> PackToolsCodecs.writeChoices(buf, List.of(pick(block, Choices.Choice.MODS)))));

            ServerConfig.set(packToolsFor(4));
            String refused = uploaded(helper, server, player, 31, upload);
            helper.assertTrue(refused.endsWith("override.no_permission"), "choices from a player who can't use Pack tools were answered with " + refused);
            helper.assertTrue(BlockPatches.find(WRECK, PALETTE, stale.pos()) != null && removedIn(dir, "blocks.json") == 0,
                    "choices from a player who can't use Pack tools changed the saved files");

            // The same choice for a change that's gone already, from a player who can: answered, with nothing left to do.
            ServerConfig.set(packToolsFor(0));
            write(dir, "blocks.json", "");
            String allowed = uploaded(helper, server, player, 32, upload);
            helper.assertTrue(allowed.endsWith("choices.none_made"), "choices from a player who can use Pack tools were answered with " + allowed);
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            ServerConfig.set(settings);
            leaveFolder();
            ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(WRECK);
        }
        helper.succeed();
    }

    /** Sends {@code upload} as one part of a choices upload from {@code player}, and gives the key of the one reply. */
    private static String uploaded(GameTestHelper helper, MinecraftServer server, ServerPlayer player, int requestId, byte[] upload) {
        return upload(helper, server, player, JesNetwork.KIND_CHOICES, requestId, upload);
    }

    /** Sends {@code upload} as one part of an upload of {@code kind} from {@code player}, and gives the key of the one reply. */
    private static String upload(GameTestHelper helper, MinecraftServer server, ServerPlayer player, int kind, int requestId, byte[] upload) {
        List<byte[]> replies = MessageTests.sent(player, JesNetwork.EDIT_REPLY,
                () -> PackToolsServer.onUploadPart(server, player, new Blobs.Part(requestId, kind, requestId, 0, 1, upload)));
        helper.assertTrue(replies.size() == 1, "the upload was answered " + replies.size() + " times");
        Messages.EditReply reply = Messages.readEditReply(Blobs.fromBytes(server.registryAccess(), replies.get(0)));
        helper.assertTrue(reply.requestId() == requestId && reply.message() != null && reply.message().getContents() instanceof TranslatableContents,
                "the upload was answered with " + reply);
        return ((TranslatableContents) reply.message().getContents()).getKey();
    }

    /**
     * Pack tools' choices and the piece sent for their preview come through the network as they went in,
     * and the piece is one palette as loaded, or no blocks for a palette the piece doesn't have.
     */
    public static void choicesAndPieceRoundTrip(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        List<Choices.Pick> picks = List.of(new Choices.Pick(Misfits.Kind.BLOCK, WRECK, PALETTE, new BlockPos(1, 2, 3), Choices.Choice.MINE),
                new Choices.Pick(Misfits.Kind.MOB, GONE, -1, new BlockPos(-4, 0, 70000), Choices.Choice.MODS));
        byte[] written = Blobs.toBytes(helper.getLevel().registryAccess(), buf -> PackToolsCodecs.writeChoices(buf, picks));
        List<Choices.Pick> read = PackToolsCodecs.readChoices(Blobs.fromBytes(helper.getLevel().registryAccess(), written));
        helper.assertTrue(read.equals(picks), "the choices came back as " + read);

        StructureTemplate wreck = loaded(helper, WRECK);
        List<StructureTemplate.StructureBlockInfo> blocks = ((StructureTemplateAccessor) wreck).justenoughstructures$palettes().get(PALETTE).blocks();
        PackToolsCodecs.Piece piece = PackToolsServer.piece(server, WRECK, PALETTE);
        helper.assertTrue(piece.size().equals(wreck.getSize()) && piece.blocks().size() == blocks.size(),
                "the piece was sent with " + piece.blocks().size() + " blocks of " + blocks.size() + ", " + piece.size() + " big");
        byte[] pieceBytes = Blobs.toBytes(helper.getLevel().registryAccess(), buf -> PackToolsCodecs.writePiece(buf, piece));
        PackToolsCodecs.Piece back = PackToolsCodecs.readPiece(Blobs.fromBytes(helper.getLevel().registryAccess(), pieceBytes));
        helper.assertTrue(back.template().equals(WRECK) && back.palette() == PALETTE && back.size().equals(piece.size()) && back.blocks().equals(piece.blocks()),
                "the piece didn't come back as it went");
        helper.assertTrue(PackToolsServer.piece(server, WRECK, 99).blocks().isEmpty() && PackToolsServer.piece(server, GONE, 0).blocks().isEmpty(),
                "a piece was sent for a palette or piece there isn't");
        helper.succeed();
    }

    /** Pack tools gets every block and mob change and every change that no longer fits as the server has them, however long their text. */
    public static void packToolsGetsBlockMobAndMisfitChanges(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, 1, 4);
        CompoundTag loot = new CompoundTag();
        loot.putString("LootTable", "minecraft:chests/igloo_chest");
        CompoundTag pig = new CompoundTag();
        pig.putFloat("Health", 4.0F);
        List<BlockPatches.Patch> blocks = List.of(
                new BlockPatches.Patch(WRECK, PALETTE, pos, Blocks.CHEST.defaultBlockState(), loot, Blocks.GOLD_BLOCK.defaultBlockState(), null),
                new BlockPatches.Patch(WRECK, 0, pos.above(), null, null, Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST), loot),
                new BlockPatches.Patch(GONE, 7, pos.below(), Blocks.STONE.defaultBlockState(), null, null, null));
        List<MobPatches.Patch> mobs = List.of(
                new MobPatches.Patch(WRECK, pos, Ids.parse("zombie"), new Vec3(3.5, 1.0, 4.25), null),
                new MobPatches.Patch(GONE, pos.above(), Ids.parse("pig"), new Vec3(3.5, 2.0, 4.5), pig));
        List<Misfits.Misfit> misfits = new ArrayList<>();
        Misfits.Reason[] reasons = Misfits.Reason.values();
        for (int i = 0; i < reasons.length; i++) {
            misfits.add(new Misfits.Misfit(i % 2 == 0 ? WRECK : GONE, Misfits.Kind.values()[i % Misfits.Kind.values().length], i % 3 == 0 ? -1 : i,
                    pos.offset(i, 0, 0), i == 0 ? "x".repeat(40000) : "made " + i, i == 1 ? "" : "now " + i, reasons[i]));
        }
        PackToolsState state = new PackToolsState(ServerConfig.get(), Set.of(PackToolsState.blockKey(WRECK, PALETTE, pos)), Map.of(), List.of(), List.of(),
                blocks, mobs, misfits, Map.of(WRECK, List.of(Ids.parse("shipwreck"), Ids.parse("shipwreck_beached")), GONE, List.of()), Map.of(), List.of(), List.of(), Map.of(), List.of(), true);
        byte[] written = Blobs.toBytes(helper.getLevel().registryAccess(), buf -> PackToolsCodecs.writeTools(buf, state));
        FriendlyByteBuf buf = Blobs.fromBytes(helper.getLevel().registryAccess(), written);
        PackToolsState read = PackToolsCodecs.readTools(buf);
        helper.assertTrue(!buf.isReadable(), buf.readableBytes() + " bytes of Pack tools were left unread");
        helper.assertTrue(read.blocks().equals(blocks), "the block changes came back as " + read.blocks());
        helper.assertTrue(read.mobs().equals(mobs), "the mob changes came back as " + read.mobs());
        helper.assertTrue(read.misfits().equals(misfits), "the changes that don't fit came back as " + read.misfits().stream().map(m -> m.reason() + "/" + m.made().length()).toList());
        helper.assertTrue(read.pending().equals(state.pending()), "what's waiting came back as " + read.pending());
        helper.assertTrue(read.pieceStructures().equals(state.pieceStructures()), "the structures using each piece came back as " + read.pieceStructures());
        helper.succeed();
    }

    /**
     * Needs a look lists each structure with changes that don't fit once, with every one in its pieces in
     * piece order, a piece two structures share under both, and a piece no structure uses on its own. A
     * structure whose changes all fit isn't listed. It counts every kind of change in the structure's
     * pieces that still fits, and the loot tables the mod changed or that no longer load.
     */
    public static void needsLookGroupsByStructure(GameTestHelper helper) {
        ResourceLocation shared = Ids.parse("village/plains/houses/plains_small_house_1");
        ResourceLocation onlyPlains = Ids.parse("village/plains/houses/plains_big_house_1");
        ResourceLocation fits = Ids.parse("village/desert/houses/desert_small_house_1");
        ResourceLocation plains = Ids.parse("village_plains");
        ResourceLocation snowy = Ids.parse("village_snowy");
        ResourceLocation desert = Ids.parse("village_desert");
        BlockPos pos = new BlockPos(1, 1, 1);
        List<BlockPatches.Patch> blocks = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            blocks.add(new BlockPatches.Patch(shared, 0, pos.above(i), Blocks.STONE.defaultBlockState(), null, Blocks.GOLD_BLOCK.defaultBlockState(), null));
        }
        for (int i = 0; i < 3; i++) {
            blocks.add(new BlockPatches.Patch(onlyPlains, 0, pos.above(i), Blocks.STONE.defaultBlockState(), null, Blocks.GOLD_BLOCK.defaultBlockState(), null));
            blocks.add(new BlockPatches.Patch(fits, 0, pos.above(i), Blocks.STONE.defaultBlockState(), null, Blocks.GOLD_BLOCK.defaultBlockState(), null));
        }
        blocks.add(new BlockPatches.Patch(GONE, 0, pos, Blocks.STONE.defaultBlockState(), null, Blocks.GOLD_BLOCK.defaultBlockState(), null));
        List<MobPatches.Patch> mobs = List.of(new MobPatches.Patch(shared, pos, Ids.parse("zombie"), new Vec3(1.5, 1.0, 1.5), null));
        List<ContainerPatches.Patch> containers = List.of(new ContainerPatches.Patch(shared, pos.east(), Ids.parse("chest"), "minecraft:chests/village/village_plains_house",
                Ids.parse("chests/igloo_chest")));
        List<SpawnerPatches.Patch> spawners = List.of(new SpawnerPatches.Patch(shared, pos.west(), SpawnerPatches.SPAWNER, "minecraft:zombie", 0, "minecraft:husk"));
        List<Misfits.Misfit> misfits = List.of(
                new Misfits.Misfit(shared, Misfits.Kind.BLOCK, 0, pos, "minecraft:stone", "minecraft:oak_planks", Misfits.Reason.OTHER_BLOCK),
                new Misfits.Misfit(shared, Misfits.Kind.MOB, -1, pos, "minecraft:zombie", "", Misfits.Reason.NO_MOB),
                new Misfits.Misfit(onlyPlains, Misfits.Kind.BLOCK, 0, pos, "minecraft:stone", "minecraft:dirt", Misfits.Reason.OTHER_BLOCK),
                new Misfits.Misfit(GONE, Misfits.Kind.BLOCK, 0, pos, "minecraft:stone", "", Misfits.Reason.NO_PIECE));
        ResourceLocation changed = Ids.parse("chests/village/village_weaponsmith");
        ResourceLocation broken = Ids.parse("chests/village/village_toolsmith");
        PackToolsState state = new PackToolsState(ServerConfig.get(), Set.of(),
                Map.of(changed, LootOverrides.Status.ORIGINAL_CHANGED, broken, LootOverrides.Status.BROKEN, Ids.parse("chests/igloo_chest"), LootOverrides.Status.ACTIVE),
                containers, spawners, blocks, mobs, misfits,
                Map.of(shared, List.of(plains, snowy), onlyPlains, List.of(plains), fits, List.of(desert)), Map.of(), List.of(), List.of(), Map.of(), List.of(), true);

        List<NeedsLook.Entry> entries = NeedsLook.structures(state);
        // The big house sorts before the small one. The small house has 4 blocks, a mob, a chest and a spawner changed.
        List<NeedsLook.Entry> expected = List.of(
                new NeedsLook.Entry(plains, null, List.of(misfits.get(2), misfits.get(0), misfits.get(1)), 3 + 7 - 3),
                new NeedsLook.Entry(snowy, null, misfits.subList(0, 2), 7 - 2),
                new NeedsLook.Entry(null, GONE, misfits.subList(3, 4), 0));
        helper.assertTrue(entries.equals(expected), "Needs a look listed " + entries);
        helper.assertTrue(NeedsLook.tables(state).equals(List.of(changed, broken).stream().sorted().toList()), "Needs a look listed the loot tables " + NeedsLook.tables(state));
        helper.assertTrue(NeedsLook.count(state) == 5, "the top bar would say " + NeedsLook.count(state) + " need looking at");
        helper.succeed();
    }

    /**
     * The structures using each piece come from the scan, in id order, a piece shared by two structures
     * under both and a piece no structure uses with none.
     */
    public static void structuresUsingComeFromTheScan(GameTestHelper helper) {
        ResourceLocation shared = Ids.parse("village/common/well_bottom");
        ResourceLocation onlyPlains = Ids.parse("village/plains/houses/plains_small_house_1");
        StructureScan scan = StructureScan.of(Map.of(), Map.of(Ids.parse("village_snowy"), Set.of(shared), Ids.parse("village_plains"), Set.of(shared, onlyPlains)),
                Map.of(), Set.of(), Map.of(), Map.of(), "", Map.of());
        Map<ResourceLocation, List<ResourceLocation>> using = scan.structuresUsing(List.of(shared, onlyPlains, GONE));
        Map<ResourceLocation, List<ResourceLocation>> expected = Map.of(shared, List.of(Ids.parse("village_plains"), Ids.parse("village_snowy")),
                onlyPlains, List.of(Ids.parse("village_plains")), GONE, List.of());
        helper.assertTrue(using.equals(expected), "the structures using each piece came out as " + using);
        helper.succeed();
    }

    /**
     * What Pack tools is sent holds the block and mob changes saved and every change that no longer
     * fits, a gone piece's too. A player who can't use Pack tools is sent nothing.
     */
    public static void packToolsIsSentChangesThatDontFit(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings before = ServerConfig.get();
        Path dir = freshFolder();
        try {
            ServerConfig.set(packToolsFor(0));
            Files.writeString(dir.resolve("mobs.json"), """
                    {"patches": [{"template": "%s", "pos": [7, 8, 9], "type": "minecraft:zombie", "at": [7.5, 8.0, 9.5]}]}
                    """.formatted(GONE));
            write(dir, "blocks.json", """
                    {"template": "%s", "palette": 0, "pos": [0, 1, 2], "original": {"Name": "minecraft:stone"}, "block": {"Name": "minecraft:gold_block"}}
                    """.formatted(GONE));
            PackToolsState state = PackToolsServer.state(server);
            helper.assertTrue(state.blocks().size() == 1 && state.blocks().get(0).template().equals(GONE), "Pack tools has the block changes " + state.blocks());
            helper.assertTrue(state.mobs().size() == 1 && state.mobs().get(0).template().equals(GONE), "Pack tools has the mob changes " + state.mobs());
            helper.assertTrue(state.misfits().size() == 2 && state.misfits().stream().allMatch(misfit -> misfit.template().equals(GONE) && misfit.reason() == Misfits.Reason.NO_PIECE),
                    "Pack tools has the changes that don't fit " + state.misfits());
            helper.assertTrue(state.pieceStructures().equals(Map.of(GONE, List.of())), "Pack tools has the structures using each changed piece " + state.pieceStructures());

            ServerConfig.set(packToolsFor(4));
            helper.assertTrue(MessageTests.sent(player, JesNetwork.TRANSFER, () -> PackToolsServer.onRequestTools(player)).isEmpty(),
                    "a player who can't use Pack tools was sent its changes");
            ServerConfig.set(packToolsFor(0));
            helper.assertTrue(!MessageTests.sent(player, JesNetwork.TRANSFER, () -> PackToolsServer.onRequestTools(player)).isEmpty(),
                    "a player who can use Pack tools wasn't sent its changes");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            ServerConfig.set(before);
            leaveFolder();
        }
        helper.succeed();
    }
}
