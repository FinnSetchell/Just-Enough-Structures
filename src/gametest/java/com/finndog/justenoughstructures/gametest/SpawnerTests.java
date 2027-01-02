package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.capture;
import static com.finndog.justenoughstructures.gametest.TestSupport.copy;
import static com.finndog.justenoughstructures.gametest.TestSupport.expect;
import static com.finndog.justenoughstructures.gametest.TestSupport.firstBlock;
import static com.finndog.justenoughstructures.gametest.TestSupport.key;
import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;
import static com.finndog.justenoughstructures.gametest.TestSupport.reload;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.capture.SpawnerPools;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.client.screen.SpawnerKind;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
//? if >=1.21.11 {
/*import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
*///?}
//? if >=1.21 {
/*import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
*///?}
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Spawners in structure templates given other mobs from the browser. The bastion's treasure room
 * has the one vanilla spawner every layout of it has, a magma cube spawner in its lava basin. Tests
 * that write files use a fresh temporary folder.
 */
public final class SpawnerTests {
    private static final ResourceLocation BASIN = Ids.parse("bastion/treasure/bases/lava_basin");
    private static final ResourceLocation BASTION = Ids.parse("bastion_remnant");
    private static final String MAGMA_CUBE = "minecraft:magma_cube";
    private static final String HUSK = "minecraft:husk";
    private static final String ZOMBIE = "minecraft:zombie";
    private static final String PIGLIN = "minecraft:piglin";
    private static final ResourceLocation CHAMBERS = Ids.parse("trial_chambers");
    /** One of the trial chambers' zombie trial spawners, from 1.21. */
    private static final ResourceLocation ZOMBIE_TRIAL = Ids.parse("trial_chambers/spawner/melee/zombie");
    /** Bastion layouts to try for one with the treasure room, which about a quarter have. */
    private static final int TRIES = 16;
    private static volatile Long treasureSeed;

    private SpawnerTests() {
    }

    private static Path freshFolder() {
        try {
            Path dir = Files.createTempDirectory("jes-spawners");
            LootOverrides.setFolder(dir);
            ContainerPatches.load();
            SpawnerPatches.load();
            return dir;
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
    }

    private static void leaveFolder() {
        LootOverrides.setFolder(null);
        ContainerPatches.load();
        SpawnerPatches.load();
    }

    /**
     * A patch gives its spawner just the new mob, or none, as the template loads, and drops the list
     * the spawner would go back to the old mob from. One that no longer fits, or a broken file,
     * changes nothing.
     */
    public static void patchesFollowTheirSpawner(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        // Loaded before any patch exists, so the copy the game shares is never patched by this test.
        StructureTemplate basin = server.getStructureManager().get(BASIN).orElse(null);
        helper.assertTrue(basin != null, "the lava basin template didn't load");
        StructureTemplate.StructureBlockInfo spawner = firstSpawner(basin);
        helper.assertTrue(spawner != null, "the lava basin has no spawner");
        String original = SpawnerPatches.mobOf(spawner.nbt());
        helper.assertTrue(MAGMA_CUBE.equals(original), "the lava basin's spawner makes " + original);
        ResourceLocation block = BuiltInRegistries.BLOCK.getKey(spawner.state().getBlock());
        Path dir = freshFolder();
        try {
            expect(helper, SpawnerPatches.save(new SpawnerPatches.Patch(BASIN, spawner.pos(), block, original, 0, HUSK)).message(), "spawner.saved");
            StructureTemplate patched = copy(basin);
            // A rule about light, which belongs to the spot rather than the mob, is kept.
            CompoundTag rules = new CompoundTag();
            rules.putInt("block_light_limit", 7);
            Nbt.compound(spawnerAt(patched, spawner.pos()).nbt(), "SpawnData").put("custom_spawn_rules", rules);
            SpawnerPatches.apply(BASIN, patched, server.getResourceManager());
            CompoundTag now = spawnerAt(patched, spawner.pos()).nbt();
            CompoundTag entity = Nbt.compound(Nbt.compound(now, "SpawnData"), "entity");
            helper.assertTrue(entity.size() == 1 && HUSK.equals(Nbt.string(entity, "id")), "the spawner's mob is " + entity + ", not just a husk");
            helper.assertFalse(now.contains("SpawnPotentials"), "the spawner still has a list to go back to the old mob from");
            helper.assertTrue(rules.equals(Nbt.compound(Nbt.compound(now, "SpawnData"), "custom_spawn_rules")), "the spawner's rule about light went");
            helper.assertTrue(MAGMA_CUBE.equals(SpawnerPatches.mobOf(spawnerAt(basin, spawner.pos()).nbt())), "patching a copy changed the loaded template");
            helper.assertTrue(ContainerPatches.byTemplate().isEmpty(), "a changed spawner made the loot index think a container changed");

            // No mob at all: an empty spawner.
            expect(helper, SpawnerPatches.save(new SpawnerPatches.Patch(BASIN, spawner.pos(), block, original, 0, "")).message(), "spawner.saved");
            StructureTemplate emptied = copy(basin);
            SpawnerPatches.apply(BASIN, emptied, server.getResourceManager());
            helper.assertTrue(Nbt.compound(Nbt.compound(spawnerAt(emptied, spawner.pos()).nbt(), "SpawnData"), "entity").isEmpty(),
                    "the spawner wasn't emptied");

            // The spawner's block changed, the spot is empty, and one entry is nonsense: none of them apply, and nothing throws.
            Path file = dir.resolve("spawners.json");
            Files.writeString(file, """
                    {"patches": [
                      {"template": "%1$s", "pos": [%2$d, %3$d, %4$d], "block": "minecraft:chest", "original": "%5$s", "mob": "%6$s"},
                      {"template": "%1$s", "pos": [0, -40, 0], "block": "%7$s", "original": "%5$s", "mob": "%6$s"},
                      {"template": "%1$s", "pos": "here"},
                      7
                    ]}
                    """.formatted(BASIN, spawner.pos().getX(), spawner.pos().getY(), spawner.pos().getZ(), original, HUSK, block));
            SpawnerPatches.load();
            StructureTemplate mismatched = copy(basin);
            SpawnerPatches.apply(BASIN, mismatched, server.getResourceManager());
            helper.assertTrue(MAGMA_CUBE.equals(SpawnerPatches.mobOf(spawnerAt(mismatched, spawner.pos()).nbt())), "a patch for a block that isn't there was applied");

            // A file broken by hand patches nothing, and saving refuses rather than writing over it.
            Files.writeString(file, "{ not json");
            SpawnerPatches.load();
            helper.assertTrue(SpawnerPatches.find(BASIN, spawner.pos()) == null, "a broken file still had patches");
            StructureTemplate untouched = copy(basin);
            SpawnerPatches.apply(BASIN, untouched, server.getResourceManager());
            helper.assertTrue(MAGMA_CUBE.equals(SpawnerPatches.mobOf(spawnerAt(untouched, spawner.pos()).nbt())), "a broken file changed a spawner");
            Component refused = SpawnerPatches.save(new SpawnerPatches.Patch(BASIN, spawner.pos(), block, original, 0, HUSK)).message();
            helper.assertTrue(key(refused).endsWith("override.save_failed"), "saving over a broken file got " + refused.getString());
            helper.assertTrue(Files.readString(file).equals("{ not json"), "saving wrote over a file it couldn't read");

            // Undoing keeps the patch in the file's list of removed ones.
            Files.delete(file);
            SpawnerPatches.save(new SpawnerPatches.Patch(BASIN, spawner.pos(), block, original, 0, HUSK));
            expect(helper, SpawnerPatches.remove(BASIN, spawner.pos()).message(), "spawner.removed");
            helper.assertTrue(SpawnerPatches.find(BASIN, spawner.pos()) == null, "an undone patch is still used");
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            helper.assertTrue(json.getAsJsonArray("removed").size() == 1 && json.getAsJsonArray("patches").isEmpty(),
                    "the undone patch wasn't kept aside: " + json);
            expect(helper, SpawnerPatches.remove(BASIN, spawner.pos()).message(), "spawner.none");
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * A spawner made from a patched template keeps the new mob after it spawns: every mob it can go
     * on to is the new one. Changing only its mob and keeping its list would bring the old one back.
     */
    public static void patchedSpawnersKeepTheirMob(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate basin = server.getStructureManager().get(BASIN).orElse(null);
        StructureTemplate.StructureBlockInfo spawner = basin == null ? null : firstSpawner(basin);
        helper.assertTrue(spawner != null, "the lava basin has no spawner");
        freshFolder();
        StructureTemplate patched = copy(basin);
        try {
            SpawnerPatches.save(new SpawnerPatches.Patch(BASIN, spawner.pos(), BuiltInRegistries.BLOCK.getKey(spawner.state().getBlock()),
                    MAGMA_CUBE, 0, HUSK));
            SpawnerPatches.apply(BASIN, patched, server.getResourceManager());
        } finally {
            leaveFolder();
        }
        List<String> next = nextMobs(spawnerAt(patched, spawner.pos()).nbt(), server.registryAccess());
        helper.assertTrue(!next.isEmpty() && next.stream().allMatch(HUSK::equals), "the patched spawner can go on to " + next);

        CompoundTag onlyMob = spawner.nbt().copy();
        CompoundTag husk = new CompoundTag();
        husk.putString("id", HUSK);
        Nbt.compound(onlyMob, "SpawnData").put("entity", husk);
        helper.assertTrue(nextMobs(onlyMob, server.registryAccess()).contains(MAGMA_CUBE), "keeping the list didn't bring the magma cube back, so this test proves nothing");
        helper.succeed();
    }

    /** The server only saves a patch for a spawner that's there and a mob a spawner can make, from a player allowed to edit. */
    public static void patchesAreChecked(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate basin = server.getStructureManager().get(BASIN).orElse(null);
        StructureTemplate.StructureBlockInfo spawner = basin == null ? null : firstSpawner(basin);
        helper.assertTrue(spawner != null, "the lava basin has no spawner");
        BlockPos pos = spawner.pos();
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings before = ServerConfig.get();
        freshFolder();
        try {
            ServerConfig.set(packToolsFor(4));
            expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, HUSK), "no_permission");

            ServerConfig.set(packToolsFor(0));
            PackToolsServer.reloaded();
            expect(helper, PackToolsServer.patchSpawner(player, Ids.of("justenoughstructures", "no/such/template"), pos, HUSK), "no_template");
            expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos.above(60), HUSK), "spawner.not_there");
            for (String notMob : List.of("minecraft:no_such_mob", "minecraft:armor_stand", "minecraft:item", "minecraft:player", "Not An Id!")) {
                expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, notMob), "spawner.not_a_mob");
            }
            helper.assertTrue(SpawnerPatches.find(BASIN, pos) == null, "a refused patch was saved");
            helper.assertTrue(!PackToolsServer.anyWaiting(), "a refused patch waits for a /reload");

            // No mob at all is allowed, and changing it again still remembers the mob it had first.
            expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, ""), "spawner.saved");
            expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, HUSK), "spawner.saved");
            SpawnerPatches.Patch patch = SpawnerPatches.find(BASIN, pos);
            helper.assertTrue(patch != null && HUSK.equals(patch.mob()) && MAGMA_CUBE.equals(patch.original()),
                    "the second change lost the first mob, got " + patch);
            String waiting = PackToolsState.spawnerKey(BASIN, pos);
            helper.assertTrue(PackToolsServer.state(server).pending().contains(waiting), "a changed spawner isn't waiting for a /reload");

            ServerConfig.set(packToolsFor(0, false));
            expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, HUSK), "spawner.turned_off");
            ServerConfig.set(packToolsFor(0));

            PackToolsServer.reloaded();
            expect(helper, PackToolsServer.unpatchSpawner(player, BASIN, pos), "spawner.removed");
            helper.assertTrue(PackToolsServer.state(server).pending().contains(waiting), "a spawner put back isn't waiting for a /reload");
            expect(helper, PackToolsServer.unpatchSpawner(player, BASIN, pos), "spawner.none");
        } finally {
            PackToolsServer.reloaded();
            ServerConfig.set(before);
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * The server only switches a spawner to a spawner or a trial spawner, and to a trial spawner only
     * where the game has them. Changing only its mob keeps the switch, and switching it back to a
     * spawner removes it.
     */
    public static void switchesAreChecked(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate basin = server.getStructureManager().get(BASIN).orElse(null);
        StructureTemplate.StructureBlockInfo spawner = basin == null ? null : firstSpawner(basin);
        helper.assertTrue(spawner != null, "the lava basin has no spawner");
        BlockPos pos = spawner.pos();
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings before = ServerConfig.get();
        freshFolder();
        try {
            ServerConfig.set(packToolsFor(0));
            expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, HUSK, Ids.parse("chest")), "spawner.cant_become");
            if (!TrialSpawners.exist()) {
                expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, HUSK, TrialSpawners.BLOCK), "spawner.cant_become");
                helper.assertTrue(SpawnerPatches.find(BASIN, pos) == null, "a refused switch was saved");
            } else {
                expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, HUSK, TrialSpawners.BLOCK), "spawner.saved");
                SpawnerPatches.Patch patch = SpawnerPatches.find(BASIN, pos);
                helper.assertTrue(patch != null && SpawnerPatches.SPAWNER.equals(patch.block()) && TrialSpawners.BLOCK.equals(patch.to())
                        && MAGMA_CUBE.equals(patch.original()) && HUSK.equals(patch.mob()), "the switch was saved as " + patch);
                expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, ZOMBIE), "spawner.saved");
                patch = SpawnerPatches.find(BASIN, pos);
                helper.assertTrue(patch != null && TrialSpawners.BLOCK.equals(patch.to()) && ZOMBIE.equals(patch.mob()), "changing the mob undid the switch: " + patch);
                expect(helper, PackToolsServer.patchSpawner(player, BASIN, pos, ZOMBIE, SpawnerPatches.SPAWNER), "spawner.saved");
                patch = SpawnerPatches.find(BASIN, pos);
                helper.assertTrue(patch != null && patch.to() == null && ZOMBIE.equals(patch.mob()), "making it a spawner again still switches it: " + patch);
            }
        } finally {
            ServerConfig.set(before);
            leaveFolder();
        }
        helper.succeed();
    }

    /** Pack tools gets every changed spawner as it was saved. */
    public static void spawnerPatchesSurviveTheWire(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, 1, 4);
        List<SpawnerPatches.Patch> patches = List.of(
                new SpawnerPatches.Patch(BASIN, pos, Ids.parse("spawner"), MAGMA_CUBE, 0, HUSK),
                new SpawnerPatches.Patch(Ids.of("mod", "rooms/crypt"), pos.above(), Ids.parse("spawner"), "", 2, ""),
                new SpawnerPatches.Patch(Ids.of("mod", "rooms/vault"), pos.below(), Ids.parse("spawner"), MAGMA_CUBE, 0, HUSK, Ids.parse("trial_spawner")));
        PackToolsState state = new PackToolsState(ServerConfig.get(), Set.of(PackToolsState.spawnerKey(BASIN, pos)), Map.of(), List.of(), patches,
                List.of(), List.of(), List.of(), Map.of(), Map.of(), List.of(), List.of(), Map.of(PackToolsState.STRUCTURE_TAGS, List.of(Ids.parse("on_treasure_maps"))), List.of(), true);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        PackToolsCodecs.writeTools(buf, state);
        PackToolsState read = PackToolsCodecs.readTools(buf);
        helper.assertTrue(read.spawners().equals(patches), "the spawners came back as " + read.spawners());
        helper.assertTrue(read.pending().equals(state.pending()), "what's waiting came back as " + read.pending());
        helper.assertTrue(read.names().equals(state.names()), "the server's names came back as " + read.names());
        helper.succeed();
    }

    /**
     * A spawner placed from a template knows where in it it came from. One structure code places,
     * like the stronghold's silverfish spawner, doesn't.
     */
    public static void spawnersKnowTheirTemplate(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureSnapshot bastion = treasureBastion(server);
        helper.assertTrue(bastion != null, "none of " + TRIES + " bastion layouts had the treasure room");
        List<StructureSnapshot.Spawner> sourced = bastion.spawners().stream().filter(s -> s.source() != null).toList();
        helper.assertFalse(sourced.isEmpty(), "no spawner in the bastion knew its template");
        for (StructureSnapshot.Spawner spawner : sourced) {
            StructureSnapshot.Source source = spawner.source();
            StructureTemplate template = server.getStructureManager().get(source.template()).orElse(null);
            helper.assertTrue(template != null, "the spawner's template " + source.template() + " doesn't load");
            StructureTemplate.StructureBlockInfo info = spawnerAt(template, source.pos());
            helper.assertTrue(info != null, "there's no spawner at " + source.pos() + " in " + source.template());
            helper.assertTrue(SpawnerPatches.mobOf(info.nbt()).equals(spawner.mob()) && BuiltInRegistries.BLOCK.getKey(info.state().getBlock()).equals(source.block()),
                    "the spawner at " + spawner.pos() + " doesn't match its spot in " + source.template());
            helper.assertTrue(source.patchedFrom() == null, "a spawner nobody changed says it was changed");
        }
        List<StructureSnapshot.Spawner> stronghold = capture(server, Ids.parse("stronghold"), CaptureTests.SEED).spawners();
        helper.assertFalse(stronghold.isEmpty(), "the stronghold had no spawner");
        helper.assertTrue(stronghold.stream().allMatch(s -> s.source() == null), "the stronghold's spawner, placed by structure code, claimed a template");

        // Moog's Structure Lib's processor picks these spawners' mobs as they generate, so the
        // template's mob isn't what players find. Only checked when that mod is installed.
        ResourceLocation arena = Ids.of("mns", "small_arena");
        if (server.registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(arena)) {
            int picked = 0;
            for (int i = 0; i < 4; i++) {
                StructureSnapshot snapshot = capture(server, arena, CaptureTests.SEED + i);
                for (CompoundTag tag : snapshot.blockEntities()) {
                    if (Nbt.list(tag, SpawnerPools.TAG, Tag.TAG_COMPOUND).isEmpty()) {
                        continue;
                    }
                    picked++;
                    BlockPos pos = new BlockPos(Nbt.getInt(tag, "x"), Nbt.getInt(tag, "y"), Nbt.getInt(tag, "z"));
                    helper.assertTrue(snapshot.spawners().stream().noneMatch(s -> s.pos().equals(pos) && s.source() != null),
                            "a spawner whose mob a processor picked, at " + pos + " in " + arena + ", claimed its template");
                }
            }
            helper.assertTrue(picked > 0, "no spawner in " + arena + " had its mob picked from a list");
        }
        helper.succeed();
    }

    /**
     * A spawner's popup steps through the spawners that make the same as it: each is in its own
     * group, the groups share nothing, and together they're every spawner.
     */
    public static void spawnersGroupByWhatTheyMake(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureSnapshot bastion = treasureBastion(server);
        helper.assertTrue(bastion != null, "none of " + TRIES + " bastion layouts had the treasure room");
        Map<BlockPos, CompoundTag> tags = SpawnerKind.tags(bastion);
        Set<BlockPos> grouped = new HashSet<>();
        int groups = 0;
        for (StructureSnapshot.Spawner spawner : bastion.spawners()) {
            List<StructureSnapshot.Spawner> same = SpawnerKind.same(bastion, spawner);
            helper.assertTrue(same.contains(spawner), "the spawner at " + spawner.pos() + " isn't in its own group");
            SpawnerKind kind = SpawnerKind.of(tags.get(spawner.pos()));
            for (StructureSnapshot.Spawner other : same) {
                helper.assertTrue(SpawnerKind.of(tags.get(other.pos())).equals(kind), "the spawner at " + other.pos()
                        + " is grouped with " + spawner.pos() + " but makes something else");
            }
            if (same.get(0).equals(spawner)) {
                groups++;
                for (StructureSnapshot.Spawner other : same) {
                    helper.assertTrue(grouped.add(other.pos()), "the spawner at " + other.pos() + " is in two groups");
                }
            }
        }
        helper.assertTrue(grouped.size() == bastion.spawners().size(), grouped.size() + " of " + bastion.spawners().size()
                + " spawners ended up in a group");
        helper.assertTrue(groups > 0, "the bastion had no spawners");
        helper.succeed();
    }

    /** After /reload the structure really has the new mob, and after undoing it and another /reload, its own mob again. */
    public static void patchesApplyOnReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        freshFolder();
        StructureSnapshot bastion = treasureBastion(server);
        StructureSnapshot.Spawner before = bastion == null ? null
                : bastion.spawners().stream().filter(s -> s.source() != null && s.source().template().equals(BASIN)).findFirst().orElse(null);
        if (before == null) {
            leaveFolder();
            helper.fail("no bastion layout had a spawner that knew its template");
            return;
        }
        long seed = treasureSeed;
        StructureSnapshot.Source source = before.source();
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings settings = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        Component saved = PackToolsServer.patchSpawner(player, source.template(), source.pos(), HUSK);
        ServerConfig.set(settings);
        if (!key(saved).endsWith("spawner.saved")) {
            leaveFolder();
            helper.fail("saving the patch got " + saved.getString());
            return;
        }
        CompletableFuture<Void> first = reload(server);
        AtomicReference<CompletableFuture<Void>> second = new AtomicReference<>();
        StructureSnapshot.Spawner[] seen = new StructureSnapshot.Spawner[2];
        SpawnerPatches.Patch[] again = new SpawnerPatches.Patch[1];
        String[] ownAfter = new String[1];
        helper.succeedWhen(() -> {
            helper.assertTrue(first.isDone(), "still reloading");
            if (second.get() == null) {
                seen[0] = at(capture(server, BASTION, seed), source);
                SpawnerPatches.remove(source.template(), source.pos());
                // Changed again before the /reload that undoes it, while the loaded template still has the husk.
                ServerConfig.set(packToolsFor(0));
                PackToolsServer.patchSpawner(player, source.template(), source.pos(), "minecraft:zombie");
                ServerConfig.set(settings);
                again[0] = SpawnerPatches.find(source.template(), source.pos());
                SpawnerPatches.remove(source.template(), source.pos());
                second.set(reload(server));
            }
            helper.assertTrue(second.get().isDone(), "still reloading");
            if (seen[1] == null) {
                seen[1] = at(capture(server, BASTION, seed), source);
                // After the reload the undone change is forgotten, so a spawner that now holds the mob it set has that mob as its own.
                CompoundTag entity = new CompoundTag();
                entity.putString("id", "minecraft:zombie");
                CompoundTag data = new CompoundTag();
                data.put("entity", entity);
                CompoundTag zombie = new CompoundTag();
                zombie.put("SpawnData", data);
                ownAfter[0] = SpawnerPatches.ownMob(source.template(), source.pos(),
                        new StructureTemplate.StructureBlockInfo(source.pos(), Blocks.SPAWNER.defaultBlockState(), zombie), server.getResourceManager());
                leaveFolder();
            }
            helper.assertTrue(seen[0] != null && HUSK.equals(seen[0].mob()) && seen[0].others() == 0 && MAGMA_CUBE.equals(seen[0].source().patchedFrom()),
                    "the changed spawner wasn't used after /reload: " + seen[0]);
            helper.assertTrue(again[0] != null && MAGMA_CUBE.equals(again[0].original()),
                    "changing it again after undoing took the undone mob as its own: " + again[0]);
            helper.assertTrue("minecraft:zombie".equals(ownAfter[0]),
                    "the undone change was still remembered after /reload: a spawner with the mob it had set was said to have " + ownAfter[0] + " as its own");
            helper.assertTrue(seen[1] != null && MAGMA_CUBE.equals(seen[1].mob()) && seen[1].source().patchedFrom() == null,
                    "the spawner's own mob wasn't back after undoing the change: " + seen[1]);
        });
    }

    //? if >=1.21 {
    /*// A trial spawner given another mob makes just that, normal and ominous, and keeps the rest of its
    // settings: how fast it spawns, what it drops, and the gear its ominous mobs get. Read back through
    // a trial spawner itself, which drops whatever it can't read.
    public static void trialPatchesKeepTheirSettings(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        StructureTemplate zombie = server.getStructureManager().get(ZOMBIE_TRIAL).orElse(null);
        StructureTemplate.StructureBlockInfo trial = zombie == null ? null : firstSpawner(zombie);
        helper.assertTrue(trial != null && TrialSpawners.is(trial.state()), "the trial chambers' zombie spawner has no trial spawner");
        String own = SpawnerPatches.mobOf(trial, resources);
        helper.assertTrue(ZOMBIE.equals(own), "the zombie trial spawner makes " + own);
        freshFolder();
        StructureTemplate patched = copy(zombie);
        try {
            SpawnerPatches.save(new SpawnerPatches.Patch(ZOMBIE_TRIAL, trial.pos(), TrialSpawners.BLOCK, ZOMBIE, 0, HUSK));
            SpawnerPatches.apply(ZOMBIE_TRIAL, patched, resources);
        } finally {
            leaveFolder();
        }
        StructureTemplate.StructureBlockInfo now = spawnerAt(patched, trial.pos());
        helper.assertFalse(now.nbt().contains("spawn_data"), "the trial spawner would still make a zombie first");
        CompoundTag read = roundTrip(now, server.registryAccess());
        CompoundTag normal = Nbt.compound(read, "normal_config");
        CompoundTag ominous = Nbt.compound(read, "ominous_config");
        helper.assertTrue(List.of(HUSK).equals(mobs(normal)) && List.of(HUSK).equals(mobs(ominous)),
                "the trial spawner makes " + mobs(normal) + ", and once ominous " + mobs(ominous));
        helper.assertTrue(Nbt.getInt(normal, "ticks_between_spawn") == 20, "the trial spawner lost how fast it spawns: " + normal);
        helper.assertTrue("minecraft:equipment/trial_chamber_melee".equals(gear(ominous)), "its ominous husks lost their gear: " + ominous);
        helper.assertTrue(Nbt.list(ominous, "loot_tables_to_eject", Tag.TAG_COMPOUND).stream()
                        .anyMatch(t -> Nbt.string((CompoundTag) t, "data").equals("minecraft:spawners/ominous/trial_chamber/key")),
                "it no longer drops ominous keys: " + ominous);
        helper.assertTrue(ZOMBIE.equals(SpawnerPatches.mobOf(spawnerAt(zombie, trial.pos()), resources)), "patching a copy changed the loaded template");
        helper.succeed();
    }

    // A spawner made a trial spawner, and a trial spawner made a spawner: each is the new block with just
    // the mob, the trial spawner set up like the trial chambers' own.
    public static void spawnersSwitchKind(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceManager resources = server.getResourceManager();
        StructureTemplate basin = server.getStructureManager().get(BASIN).orElse(null);
        StructureTemplate zombie = server.getStructureManager().get(ZOMBIE_TRIAL).orElse(null);
        StructureTemplate.StructureBlockInfo spawner = basin == null ? null : firstSpawner(basin);
        StructureTemplate.StructureBlockInfo trial = zombie == null ? null : firstSpawner(zombie);
        helper.assertTrue(spawner != null && trial != null, "the lava basin's spawner or the zombie trial spawner didn't load");
        freshFolder();
        StructureTemplate madeTrial = copy(basin);
        StructureTemplate madeSpawner = copy(zombie);
        try {
            SpawnerPatches.save(new SpawnerPatches.Patch(BASIN, spawner.pos(), SpawnerPatches.SPAWNER, MAGMA_CUBE, 0, HUSK, TrialSpawners.BLOCK));
            SpawnerPatches.save(new SpawnerPatches.Patch(ZOMBIE_TRIAL, trial.pos(), TrialSpawners.BLOCK, ZOMBIE, 0, ZOMBIE, SpawnerPatches.SPAWNER));
            SpawnerPatches.apply(BASIN, madeTrial, resources);
            SpawnerPatches.apply(ZOMBIE_TRIAL, madeSpawner, resources);
        } finally {
            leaveFolder();
        }
        StructureTemplate.StructureBlockInfo nowTrial = spawnerAt(madeTrial, spawner.pos());
        helper.assertTrue(nowTrial != null && nowTrial.state().equals(TrialSpawners.waiting()), "the spawner didn't become a waiting trial spawner: " + nowTrial);
        CompoundTag read = roundTrip(nowTrial, server.registryAccess());
        CompoundTag ominous = Nbt.compound(read, "ominous_config");
        helper.assertTrue(List.of(HUSK).equals(mobs(Nbt.compound(read, "normal_config"))) && List.of(HUSK).equals(mobs(ominous)),
                "the new trial spawner makes " + read);
        helper.assertTrue("minecraft:equipment/trial_chamber".equals(gear(ominous)), "the new trial spawner's ominous husks wear no armour: " + ominous);
        helper.assertTrue(Nbt.list(ominous, "loot_tables_to_eject", Tag.TAG_COMPOUND).size() == 2, "the new trial spawner drops no ominous loot: " + ominous);

        StructureTemplate.StructureBlockInfo nowSpawner = spawnerAt(madeSpawner, trial.pos());
        helper.assertTrue(nowSpawner != null && nowSpawner.state().is(Blocks.SPAWNER), "the trial spawner didn't become a spawner: " + nowSpawner);
        List<String> next = nextMobs(nowSpawner.nbt(), server.registryAccess());
        helper.assertTrue(ZOMBIE.equals(SpawnerPatches.mobOf(nowSpawner.nbt())) && !next.isEmpty() && next.stream().allMatch(ZOMBIE::equals),
                "the new spawner makes " + nowSpawner.nbt());
        helper.succeed();
    }

    // After /reload a spawner made a trial spawner is one in the structure, and still knows its template,
    // the block it was there and the mob it made. Loading the template again stands in for the /reload.
    public static void switchedSpawnersAreCaptured(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureSnapshot bastion = treasureBastion(server);
        StructureSnapshot.Spawner before = bastion == null ? null
                : bastion.spawners().stream().filter(s -> s.source() != null && s.source().template().equals(BASIN)).findFirst().orElse(null);
        helper.assertTrue(before != null, "no bastion layout had a spawner that knew its template");
        StructureSnapshot.Source source = before.source();
        freshFolder();
        StructureSnapshot after;
        try {
            SpawnerPatches.save(new SpawnerPatches.Patch(BASIN, source.pos(), SpawnerPatches.SPAWNER, MAGMA_CUBE, 0, HUSK, TrialSpawners.BLOCK));
            server.getStructureManager().remove(BASIN);
            after = capture(server, BASTION, treasureSeed);
        } finally {
            leaveFolder();
            server.getStructureManager().remove(BASIN);
        }
        StructureSnapshot.Spawner switched = at(after, source);
        helper.assertTrue(switched != null && HUSK.equals(switched.mob()), "the switched spawner lost its template, or doesn't make husks: " + switched);
        helper.assertTrue(SpawnerPatches.SPAWNER.equals(switched.source().block()) && MAGMA_CUBE.equals(switched.source().patchedFrom()),
                "the switched spawner forgot what it was: " + switched.source());
        CompoundTag tag = SpawnerKind.tags(after).get(switched.pos());
        SpawnerKind kind = tag == null ? null : SpawnerKind.of(tag);
        helper.assertTrue(kind != null && kind.trial() && kind.gear().contains(HUSK), "the switched spawner isn't a trial spawner arming its ominous husks: " + kind);
        helper.succeed();
    }

    // Trial spawners placed from a template, like the trial chambers', know where in it they came from,
    // so they can be changed, and what they make once ominous.
    public static void trialSpawnersKnowTheirTemplate(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureSnapshot chambers = capture(server, Ids.parse("trial_chambers"), CaptureTests.SEED);
        Map<BlockPos, CompoundTag> tags = SpawnerKind.tags(chambers);
        int trials = 0;
        int armed = 0;
        for (StructureSnapshot.Spawner spawner : chambers.spawners()) {
            CompoundTag tag = tags.get(spawner.pos());
            if (tag == null || !Nbt.hasList(tag, TrialSpawners.TAG)) {
                continue;
            }
            trials++;
            SpawnerKind kind = SpawnerKind.of(tag);
            helper.assertFalse(kind.ominous().isEmpty(), "the trial spawner at " + spawner.pos() + " makes nothing once ominous");
            if (!kind.gear().isEmpty()) {
                armed++;
            }
            StructureSnapshot.Source source = spawner.source();
            helper.assertTrue(source != null, "the trial spawner at " + spawner.pos() + " doesn't know its template");
            StructureTemplate template = server.getStructureManager().get(source.template()).orElse(null);
            StructureTemplate.StructureBlockInfo info = template == null ? null : spawnerAt(template, source.pos());
            helper.assertTrue(info != null && TrialSpawners.is(info.state()) && spawner.mob().equals(SpawnerPatches.mobOf(info, server.getResourceManager())),
                    "the trial spawner at " + spawner.pos() + " doesn't match its spot in " + source.template());
        }
        helper.assertTrue(trials > 0, "the trial chambers had no trial spawners");
        helper.assertTrue(armed > 0, "no trial spawner gave its ominous mobs gear");
        helper.succeed();
    }

    // Changing one spawner changes its spot in its piece, so every spawner placed from that spot
    // changes with it. The trial chambers place each trial spawner from a small piece of its own, one
    // per kind (trial_chambers/spawner/ranged/skeleton and so on), so changing one changes every
    // spawner of that kind, in this chamber and every other. A spawner from any other piece keeps its
    // mob, even one making the same mob, like the slow skeleton spawners beside the quick ones. The
    // change goes through the server call that both the preview's spawner popup and Pack tools use.
    public static void spawnerChangesReachEveryCopyOfTheirPiece(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        freshFolder();
        long seed = 0;
        StructureSnapshot before = null;
        StructureSnapshot.Spawner chosen = null;
        StructureSnapshot.Spawner twin = null;
        // A layout where one spawner piece is used more than once, and another piece makes the same mob.
        for (int i = 0; i < TRIES && twin == null; i++) {
            seed = CaptureTests.SEED + i;
            before = capture(server, CHAMBERS, seed);
            for (StructureSnapshot.Spawner spawner : before.spawners()) {
                if (spawner.source() == null || copies(before, spawner.source()) < 2) {
                    continue;
                }
                twin = before.spawners().stream().filter(o -> o.source() != null && o.mob().equals(spawner.mob()) && !sameSpot(o.source(), spawner.source()))
                        .findFirst().orElse(null);
                if (twin != null) {
                    chosen = spawner;
                    break;
                }
            }
        }
        if (twin == null) {
            leaveFolder();
            helper.fail("none of " + TRIES + " trial chamber layouts used a spawner piece twice beside another piece making the same mob");
            return;
        }
        StructureSnapshot.Source source = chosen.source();
        StructureSnapshot.Source other = twin.source();
        String original = chosen.mob();
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings settings = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        Component saved = PackToolsServer.patchSpawner(player, source.template(), source.pos(), PIGLIN);
        ServerConfig.set(settings);
        if (!key(saved).endsWith("spawner.saved")) {
            leaveFolder();
            helper.fail("saving the change got " + saved.getString());
            return;
        }
        long layout = seed;
        StructureSnapshot was = before;
        BlockPos at = helper.absolutePos(new BlockPos(0, 1, 0));
        CompletableFuture<Void> first = reload(server);
        AtomicReference<CompletableFuture<Void>> second = new AtomicReference<>();
        String[] problem = new String[2];
        helper.succeedWhen(() -> {
            helper.assertTrue(first.isDone(), "still reloading");
            if (second.get() == null) {
                problem[0] = spreadOfOneChange(helper.getLevel(), at, was, capture(server, CHAMBERS, layout), source, other, original);
                SpawnerPatches.remove(source.template(), source.pos());
                second.set(reload(server));
            }
            helper.assertTrue(second.get().isDone(), "still reloading");
            if (problem[1] == null) {
                problem[1] = "";
                leaveFolder();
            }
            helper.assertTrue(problem[0].isEmpty(), problem[0]);
        });
    }

    // What changed after one spawner's change: "" when exactly the spawners from its piece's spot
    // did, in the preview and in the piece placed in the world, or what went otherwise.
    private static String spreadOfOneChange(ServerLevel level, BlockPos at, StructureSnapshot was, StructureSnapshot now,
                                            StructureSnapshot.Source changed, StructureSnapshot.Source other, String original) {
        Map<BlockPos, String> after = new HashMap<>();
        now.spawners().forEach(s -> after.put(s.pos(), s.mob()));
        int changedCopies = 0;
        int kept = 0;
        int keptSameMob = 0;
        List<String> wrong = new ArrayList<>();
        for (StructureSnapshot.Spawner spawner : was.spawners()) {
            boolean fromIt = spawner.source() != null && sameSpot(spawner.source(), changed);
            String expected = fromIt ? PIGLIN : spawner.mob();
            String mob = after.get(spawner.pos());
            if (!expected.equals(mob)) {
                wrong.add(spawner.pos().toShortString() + " from " + (spawner.source() == null ? "code" : spawner.source().template()) + " makes " + mob + ", not " + expected);
            } else if (fromIt) {
                changedCopies++;
            } else {
                kept++;
                if (spawner.mob().equals(original)) {
                    keptSameMob++;
                }
            }
        }
        String inWorld = placedMob(level, at, changed.template());
        String otherInWorld = placedMob(level, at.east(4), other.template());
        JustEnoughStructures.LOGGER.info("In the test of one spawner's change: changing {}'s {} spawner to {} changed {} of {} spawners in the layout, all placed from that piece;"
                        + " {} kept their mob, {} of them {} spawners from other pieces such as {}. Placed in the world, the piece makes {} and {} makes {}",
                changed.template(), original, PIGLIN, changedCopies, was.spawners().size(), kept, keptSameMob, original, other.template(), inWorld, other.template(), otherInWorld);
        if (!wrong.isEmpty()) {
            return "in the preview after /reload: " + wrong;
        }
        if (changedCopies < 2 || keptSameMob < 1) {
            return "the layout had " + changedCopies + " spawners from the changed piece and " + keptSameMob + " making its mob from others, so this test proves nothing";
        }
        if (!PIGLIN.equals(inWorld)) {
            return "the changed piece placed in the world makes " + inWorld;
        }
        if (!original.equals(otherInWorld)) {
            return other.template() + " placed in the world makes " + otherInWorld + ", not its own " + original;
        }
        return "";
    }

    // The mob of the spawner in a piece placed at {@code at} as /place template does, which is cleared away after.
    private static String placedMob(ServerLevel level, BlockPos at, ResourceLocation id) {
        StructureTemplate piece = level.getServer().getStructureManager().get(id).orElse(null);
        if (piece == null) {
            return "nothing, as " + id + " didn't load";
        }
        BlockPos far = at.offset(piece.getSize()).offset(-1, -1, -1);
        try {
            if (!piece.placeInWorld(level, at, at, new StructurePlaceSettings(), RandomSource.create(0), Block.UPDATE_CLIENTS)) {
                return "nothing, as " + id + " couldn't be placed";
            }
            for (BlockPos pos : BlockPos.betweenClosed(at, far)) {
                BlockState state = level.getBlockState(pos);
                BlockEntity entity = level.getBlockEntity(pos);
                if (entity != null && (TrialSpawners.is(state) || state.is(Blocks.SPAWNER))) {
                    return String.valueOf(SpawnerPatches.mobOf(new StructureTemplate.StructureBlockInfo(pos.immutable(), state,
                            entity.saveWithoutMetadata(level.registryAccess())), level.getServer().getResourceManager()));
                }
            }
            return "nothing, as " + id + " placed no spawner";
        } finally {
            for (BlockPos pos : BlockPos.betweenClosed(at, far)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    private static boolean sameSpot(StructureSnapshot.Source a, StructureSnapshot.Source b) {
        return a.template().equals(b.template()) && a.pos().equals(b.pos());
    }

    private static int copies(StructureSnapshot snapshot, StructureSnapshot.Source source) {
        return (int) snapshot.spawners().stream().filter(s -> s.source() != null && sameSpot(s.source(), source)).count();
    }

    private static List<String> mobs(CompoundTag config) {
        return Nbt.list(config, "spawn_potentials", Tag.TAG_COMPOUND).stream()
                .map(t -> Nbt.string(Nbt.compound(Nbt.compound((CompoundTag) t, "data"), "entity"), "id")).toList();
    }

    // The equipment table a config's first mob is given, or "".
    private static String gear(CompoundTag config) {
        ListTag potentials = Nbt.list(config, "spawn_potentials", Tag.TAG_COMPOUND);
        return potentials.isEmpty() ? "" : Nbt.string(Nbt.compound(Nbt.compound(Nbt.compound(potentials, 0), "data"), "equipment"), "loot_table");
    }
    *///?}

    //? if >=1.21.11 {
    /*// A trial spawner's data as the game itself reads it and saves it again, dropping what it can't read.
    private static CompoundTag roundTrip(StructureTemplate.StructureBlockInfo info, RegistryAccess registries) {
        TrialSpawnerBlockEntity spawner = new TrialSpawnerBlockEntity(BlockPos.ZERO, info.state());
        spawner.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, registries, info.nbt().copy()));
        return spawner.saveWithoutMetadata(registries);
    }
    *///?} else if >=1.21 {
    /*// A trial spawner's data as the game itself reads it and saves it again, dropping what it can't read.
    private static CompoundTag roundTrip(StructureTemplate.StructureBlockInfo info, RegistryAccess registries) {
        TrialSpawnerBlockEntity spawner = new TrialSpawnerBlockEntity(BlockPos.ZERO, info.state());
        spawner.loadWithComponents(info.nbt().copy(), registries);
        return spawner.saveWithoutMetadata(registries);
    }
    *///?}

    /**
     * A processor that changes a spawner as its piece is placed (Moog's Structure Lib does, to pick
     * the mob) leaves it unlike its template, so the spawner must not claim the template. JES sees
     * this through an optional hook on the game's processor call, which differs per loader. So a
     * processor that marks every spawner, keeping its mob, is added beside the bastion's processors:
     * without it the spawners claim their templates, and with it none may.
     */
    public static void changedSpawnersDontClaimTheirTemplate(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureSnapshot usual = treasureBastion(server);
        helper.assertTrue(usual != null, "none of " + TRIES + " bastion layouts had the treasure room");
        int before = ChangedSpawners.changed();
        StructureSnapshot changed;
        ChangedSpawners.join(true);
        try {
            changed = capture(server, BASTION, treasureSeed);
        } finally {
            ChangedSpawners.join(false);
        }
        helper.assertTrue(ChangedSpawners.changed() > before, "the test's processor was never asked about a spawner");
        helper.assertFalse(changed.spawners().isEmpty(), "the bastion had no spawner");
        long claiming = changed.spawners().stream().filter(s -> s.source() != null).count();
        helper.assertTrue(claiming == 0, claiming + " of " + changed.spawners().size()
                + " spawners that a processor had changed still claimed their templates");
        helper.succeed();
    }

    /** A bastion layout with the treasure room, found once and then remembered. */
    private static StructureSnapshot treasureBastion(MinecraftServer server) {
        if (treasureSeed != null) {
            return capture(server, BASTION, treasureSeed);
        }
        for (int i = 0; i < TRIES; i++) {
            StructureSnapshot snapshot = capture(server, BASTION, CaptureTests.SEED + i);
            if (snapshot.spawners().stream().anyMatch(s -> s.source() != null && s.source().template().equals(BASIN))) {
                treasureSeed = CaptureTests.SEED + i;
                return snapshot;
            }
        }
        return null;
    }

    /** The mobs a spawner made from this data can go on to after it spawns. */
    private static List<String> nextMobs(CompoundTag data, RegistryAccess registries) {
        CompoundTag tag = data.copy();
        SpawnerBlockEntity spawner = new SpawnerBlockEntity(BlockPos.ZERO, Blocks.SPAWNER.defaultBlockState());
        //? if >=1.21.11 {
        /*spawner.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, registries, tag));
        ListTag potentials = Nbt.list(spawner.saveWithoutMetadata(registries), "SpawnPotentials", Tag.TAG_COMPOUND);
        *///?} else if >=1.21 {
        /*spawner.loadWithComponents(tag, registries);
        ListTag potentials = Nbt.list(spawner.saveWithoutMetadata(registries), "SpawnPotentials", Tag.TAG_COMPOUND);
        *///?} else {
        spawner.load(tag);
        ListTag potentials = Nbt.list(spawner.saveWithoutMetadata(), "SpawnPotentials", Tag.TAG_COMPOUND);
        //?}
        return potentials.stream().map(t -> Nbt.string(Nbt.compound(Nbt.compound((CompoundTag) t, "data"), "entity"), "id")).toList();
    }

    private static StructureSnapshot.Spawner at(StructureSnapshot snapshot, StructureSnapshot.Source source) {
        return snapshot.spawners().stream()
                .filter(s -> s.source() != null && s.source().template().equals(source.template()) && s.source().pos().equals(source.pos()))
                .findFirst().orElse(null);
    }

    private static StructureTemplate.StructureBlockInfo firstSpawner(StructureTemplate template) {
        return firstBlock(template, SpawnerPatches::isSpawner);
    }

    private static StructureTemplate.StructureBlockInfo spawnerAt(StructureTemplate template, BlockPos pos) {
        return firstBlock(template, info -> info.pos().equals(pos) && SpawnerPatches.isSpawner(info));
    }
}
