package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.DIAMONDS_ONLY;
import static com.finndog.justenoughstructures.gametest.TestSupport.copy;
import static com.finndog.justenoughstructures.gametest.TestSupport.expect;
import static com.finndog.justenoughstructures.gametest.TestSupport.firstBlock;
import static com.finndog.justenoughstructures.gametest.TestSupport.key;
import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;
import static com.finndog.justenoughstructures.gametest.TestSupport.reload;
import static com.finndog.justenoughstructures.gametest.TestSupport.settings;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.loot.StructureScanner;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Containers in structure templates pointed at other loot tables from the browser. Tests that write files use a fresh temporary folder. */
public final class ContainerTests {
    private static final ResourceLocation TOWER = Ids.parse("pillager_outpost/watchtower");
    private static final ResourceLocation IGLOO = Ids.parse("chests/igloo_chest");
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    private static final ResourceLocation VILLAGE = Ids.parse("village_plains");
    private static final ResourceLocation MARKER = Ids.of("justenoughstructures", "test/marker");

    private ContainerTests() {
    }

    private static Path freshFolder() {
        try {
            Path dir = Files.createTempDirectory("jes-containers");
            LootOverrides.setFolder(dir);
            ContainerPatches.load();
            return dir;
        } catch (IOException e) {
            throw new AssertionError("couldn't make a temporary folder", e);
        }
    }

    private static void leaveFolder() {
        LootOverrides.setFolder(null);
        ContainerPatches.load();
    }

    /** A file a newer version saved is neither read nor written over. */
    public static void newerFilesAreLeftAlone(GameTestHelper helper) {
        Path dir = freshFolder();
        try {
            Path file = dir.resolve("containers.json");
            String newer = """
                    {"format": 99, "patches": [{"template": "minecraft:pillager_outpost/feature_cage1", "pos": [1, 2, 3],
                      "block": "minecraft:chest", "original": "", "table": "minecraft:chests/igloo_chest"}], "removed": []}
                    """;
            Files.writeString(file, newer);
            ContainerPatches.load();
            helper.assertTrue(ContainerPatches.all().isEmpty(), "read a file a newer version saved");
            Component saved = ContainerPatches.save(new ContainerPatches.Patch(Ids.parse("pillager_outpost/feature_cage1"),
                    new BlockPos(1, 2, 3), Ids.parse("chest"), "", IGLOO)).message();
            helper.assertTrue(key(saved).endsWith("override.save_failed"), "saved over a file a newer version saved: " + saved.getString());
            helper.assertTrue(newer.equals(Files.readString(file)), "a file a newer version saved was changed");
            helper.succeed();
        } catch (IOException e) {
            helper.fail("couldn't write the test file: " + e);
        } finally {
            leaveFolder();
        }
    }

    /** A patch changes its container as the template loads, and one that no longer fits, or a broken file, changes nothing. */
    public static void patchesFollowTheirContainer(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        // Loaded before any patch exists, so the copy the game shares is never patched by this test.
        StructureTemplate tower = server.getStructureManager().get(TOWER).orElse(null);
        helper.assertTrue(tower != null, "the watchtower template didn't load");
        StructureTemplate.StructureBlockInfo chest = firstContainer(tower);
        helper.assertTrue(chest != null, "the watchtower has no container with a loot table");
        String original = Nbt.string(chest.nbt(), "LootTable");
        ResourceLocation block = BuiltInRegistries.BLOCK.getKey(chest.state().getBlock());
        Path dir = freshFolder();
        try {
            Component saved = ContainerPatches.save(new ContainerPatches.Patch(TOWER, chest.pos(), block, original, IGLOO)).message();
            helper.assertTrue(key(saved).endsWith("container.saved"), "saving got " + saved.getString());
            StructureTemplate patched = copy(tower);
            ContainerPatches.apply(TOWER, patched);
            helper.assertTrue(IGLOO.toString().equals(tableAt(patched, chest.pos())), "the patch didn't change the container");
            helper.assertTrue(original.equals(tableAt(tower, chest.pos())), "patching a copy changed the loaded template");

            // The container's block changed, the spot is empty, and one entry is nonsense: none of them apply, and nothing throws.
            Path file = dir.resolve("containers.json");
            Files.writeString(file, """
                    {"patches": [
                      {"template": "%1$s", "pos": [%2$d, %3$d, %4$d], "block": "minecraft:dispenser", "original": "%5$s", "table": "%6$s"},
                      {"template": "%1$s", "pos": [0, -40, 0], "block": "%7$s", "original": "%5$s", "table": "%6$s"},
                      {"template": "%1$s", "pos": "here"},
                      7
                    ]}
                    """.formatted(TOWER, chest.pos().getX(), chest.pos().getY(), chest.pos().getZ(), original, IGLOO, block));
            ContainerPatches.load();
            StructureTemplate mismatched = copy(tower);
            ContainerPatches.apply(TOWER, mismatched);
            helper.assertTrue(original.equals(tableAt(mismatched, chest.pos())), "a patch for a block that isn't there was applied");

            // A file broken by hand patches nothing, and saving refuses rather than writing over it.
            Files.writeString(file, "{ not json");
            ContainerPatches.load();
            helper.assertTrue(ContainerPatches.byTemplate().isEmpty(), "a broken file still had patches");
            StructureTemplate untouched = copy(tower);
            ContainerPatches.apply(TOWER, untouched);
            helper.assertTrue(original.equals(tableAt(untouched, chest.pos())), "a broken file changed a container");
            Component refused = ContainerPatches.save(new ContainerPatches.Patch(TOWER, chest.pos(), block, original, IGLOO)).message();
            helper.assertTrue(key(refused).endsWith("override.save_failed"), "saving over a broken file got " + refused.getString());
            helper.assertTrue(Files.readString(file).equals("{ not json"), "saving wrote over a file it couldn't read");

            // Undoing keeps the patch in the file's list of removed ones.
            Files.delete(file);
            ContainerPatches.save(new ContainerPatches.Patch(TOWER, chest.pos(), block, original, IGLOO));
            Component removed = ContainerPatches.remove(TOWER, chest.pos()).message();
            helper.assertTrue(key(removed).endsWith("container.removed"), "undoing got " + removed.getString());
            helper.assertTrue(ContainerPatches.find(TOWER, chest.pos()) == null, "an undone patch is still used");
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            helper.assertTrue(json.getAsJsonArray("removed").size() == 1 && json.getAsJsonArray("patches").isEmpty(),
                    "the undone patch wasn't kept aside: " + json);
            Component again = ContainerPatches.remove(TOWER, chest.pos()).message();
            helper.assertTrue(key(again).endsWith("container.none"), "undoing twice got " + again.getString());
        } catch (IOException e) {
            throw new AssertionError("couldn't write the test's files", e);
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /** The server only saves a patch for a container that's there and a table that exists, from a player allowed to edit. */
    public static void patchesAreChecked(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate tower = server.getStructureManager().get(TOWER).orElse(null);
        helper.assertTrue(tower != null, "the watchtower template didn't load");
        StructureTemplate.StructureBlockInfo chest = firstContainer(tower);
        helper.assertTrue(chest != null, "the watchtower has no container with a loot table");
        String original = Nbt.string(chest.nbt(), "LootTable");
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings before = ServerConfig.get();
        freshFolder();
        try {
            ServerConfig.set(packToolsFor(4));
            expect(helper, PackToolsServer.patchContainer(player, TOWER, chest.pos(), IGLOO), "no_permission");

            ServerConfig.set(packToolsFor(0));
            expect(helper, PackToolsServer.patchContainer(player, Ids.of("justenoughstructures", "no/such/template"), chest.pos(), IGLOO), "no_template");
            expect(helper, PackToolsServer.patchContainer(player, TOWER, chest.pos().above(60), IGLOO), "not_there");
            ResourceLocation fresh = Ids.of("justenoughstructures", "chests/made_in_a_test");
            expect(helper, PackToolsServer.patchContainer(player, TOWER, chest.pos(), fresh), "no_table");
            helper.assertTrue(ContainerPatches.find(TOWER, chest.pos()) == null, "a refused patch was saved");

            // A table just made in the editor can be selected before the /reload that loads it.
            Component made = LootOverrides.save(server.getResourceManager(), fresh, DIAMONDS_ONLY).message();
            helper.assertTrue(key(made).endsWith("override.saved"), "saving a new table got " + made.getString());
            expect(helper, PackToolsServer.patchContainer(player, TOWER, chest.pos(), fresh), "container.saved");

            // Changing it again still remembers the table the container had first.
            expect(helper, PackToolsServer.patchContainer(player, TOWER, chest.pos(), IGLOO), "container.saved");
            ContainerPatches.Patch patch = ContainerPatches.find(TOWER, chest.pos());
            helper.assertTrue(patch != null && patch.table().equals(IGLOO) && patch.original().equals(original),
                    "the second change lost the first table, got " + patch);
            expect(helper, PackToolsServer.unpatchContainer(player, TOWER, chest.pos()), "container.removed");
        } finally {
            ServerConfig.set(before);
            leaveFolder();
        }
        helper.succeed();
    }

    /** Turning container changes off in the settings leaves templates alone, keeps the saved changes, and uses them again once it's back on. */
    public static void patchesCanBeTurnedOff(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate tower = server.getStructureManager().get(TOWER).orElse(null);
        helper.assertTrue(tower != null, "the watchtower template didn't load");
        StructureTemplate.StructureBlockInfo chest = firstContainer(tower);
        helper.assertTrue(chest != null, "the watchtower has no container with a loot table");
        String original = Nbt.string(chest.nbt(), "LootTable");
        ResourceLocation block = BuiltInRegistries.BLOCK.getKey(chest.state().getBlock());
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings before = ServerConfig.get();
        freshFolder();
        try {
            ContainerPatches.save(new ContainerPatches.Patch(TOWER, chest.pos(), block, original, IGLOO));
            ServerConfig.set(packToolsFor(0, false));
            StructureTemplate off = copy(tower);
            ContainerPatches.apply(TOWER, off);
            helper.assertTrue(original.equals(tableAt(off, chest.pos())), "a change was used with changes turned off");
            helper.assertTrue(ContainerPatches.byTemplate().isEmpty(), "the loot index still counts changes that are turned off");
            expect(helper, PackToolsServer.patchContainer(player, TOWER, chest.pos(), IGLOO), "container.turned_off");
            ServerConfig.Settings reread = settings(ServerConfig.render(ServerConfig.get()));
            helper.assertFalse(reread.containerChanges(), "the switch didn't survive being written to the file and read back");

            ServerConfig.set(packToolsFor(0, true));
            StructureTemplate on = copy(tower);
            ContainerPatches.apply(TOWER, on);
            helper.assertTrue(IGLOO.toString().equals(tableAt(on, chest.pos())), "the kept change wasn't used once turned back on");
        } finally {
            ServerConfig.set(before);
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * Turning container changes off from Pack tools' Rules waits for a /reload, as the screen says:
     * until then templates still load with the changes, as those loaded before did, and from it, without.
     */
    public static void turningChangesOffWaitsForTheReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate tower = server.getStructureManager().get(TOWER).orElse(null);
        helper.assertTrue(tower != null, "the watchtower template didn't load");
        StructureTemplate.StructureBlockInfo chest = firstContainer(tower);
        helper.assertTrue(chest != null, "the watchtower has no container with a loot table");
        String original = Nbt.string(chest.nbt(), "LootTable");
        ResourceLocation block = BuiltInRegistries.BLOCK.getKey(chest.state().getBlock());
        ServerConfig.Settings before = ServerConfig.get();
        Path configRoot = JustEnoughStructures.configDir().getParent();
        PackToolsServer.reloaded();
        freshFolder();
        try {
            JustEnoughStructures.setConfigDir(Files.createTempDirectory("jes-rules-wait"));
            ServerConfig.set(packToolsFor(0, true));
            ContainerPatches.save(new ContainerPatches.Patch(TOWER, chest.pos(), block, original, IGLOO));
            PackToolsServer.saveRules(server, packToolsFor(0, false));
            helper.assertFalse(ServerConfig.get().containerChanges(), "the Rules screen's change wasn't saved");
            StructureTemplate waiting = copy(tower);
            ContainerPatches.apply(TOWER, waiting);
            helper.assertTrue(IGLOO.toString().equals(tableAt(waiting, chest.pos())),
                    "a template loaded before the /reload went without the changes the earlier ones loaded with");

            PackToolsServer.reloaded();
            StructureTemplate reloaded = copy(tower);
            ContainerPatches.apply(TOWER, reloaded);
            helper.assertTrue(original.equals(tableAt(reloaded, chest.pos())), "a change was still used after the /reload that turned them off");
        } catch (IOException e) {
            throw new AssertionError("couldn't make the test's folder", e);
        } finally {
            JustEnoughStructures.setConfigDir(configRoot);
            ServerConfig.set(before);
            PackToolsServer.reloaded();
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * Changing a container only sends the structures that place its template through the loot index
     * again. A marker table added to every structure shows which ones were regenerated.
     */
    public static void lootIndexUpdatesOnlyWhatChanged(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        StructureTemplate tower = server.getStructureManager().get(TOWER).orElse(null);
        helper.assertTrue(tower != null, "the watchtower template didn't load");
        StructureTemplate.StructureBlockInfo chest = firstContainer(tower);
        helper.assertTrue(chest != null, "the watchtower has no container with a loot table");
        freshFolder();
        try {
            StructureScan full = StructureScanner.scan(server, List.of(OUTPOST, VILLAGE), done -> {
            }, () -> false, new AtomicInteger());
            helper.assertTrue(full.templates().getOrDefault(OUTPOST, Set.of()).contains(TOWER),
                    "the outpost's templates don't include the watchtower: " + full.templates().get(OUTPOST));
            StructureScan marked = withMarker(full);
            helper.assertTrue(StructureScanner.update(server, marked, () -> false) == marked, "nothing changed, but the scan did");

            ContainerPatches.save(new ContainerPatches.Patch(TOWER, chest.pos(), BuiltInRegistries.BLOCK.getKey(chest.state().getBlock()),
                    Nbt.string(chest.nbt(), "LootTable"), IGLOO));
            StructureScan updated = StructureScanner.update(server, marked, () -> false);
            helper.assertFalse(updated.tables().getOrDefault(OUTPOST, Set.of()).contains(MARKER), "the outpost wasn't generated again for its changed container");
            helper.assertTrue(updated.tables().getOrDefault(VILLAGE, Set.of()).contains(MARKER), "the village was generated again, though nothing in it changed");
            helper.assertTrue(updated.patches().equals(ContainerPatches.byTemplate()), "the scan doesn't remember the changes it was made with");
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /**
     * A structure that couldn't be generated for a reason that may pass, like the server running short
     * on memory, is generated again the next time the index is brought up to date.
     */
    public static void lootIndexTriesTemporaryFailuresAgain(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        freshFolder();
        try {
            StructureScan full = StructureScanner.scan(server, List.of(OUTPOST), done -> {
            }, () -> false, new AtomicInteger());
            helper.assertTrue(full.retry().isEmpty(), "the outpost was kept to try again, though it generated: " + full.retry());
            // As if the outpost couldn't be generated the first time round.
            StructureScan failed = StructureScan.of(Map.of(), Map.of(), full.patches(), Set.of(OUTPOST), Map.of(), Map.of(), "", Map.of());
            StructureScan updated = StructureScanner.update(server, failed, () -> false);
            helper.assertTrue(updated.tables().equals(full.tables()), "the outpost's tables weren't found again: " + updated.tables());
            helper.assertTrue(updated.templates().equals(full.templates()), "the outpost's templates weren't found again: " + updated.templates());
            helper.assertTrue(updated.retry().isEmpty(), "the outpost is still kept to try again: " + updated.retry());
        } finally {
            leaveFolder();
        }
        helper.succeed();
    }

    /** After /reload, bringing the loot index up to date finds the table a container was changed to. */
    public static void lootIndexFollowsContainerChanges(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        freshFolder();
        StructureScan before = withMarker(StructureScanner.scan(server, List.of(OUTPOST, VILLAGE), done -> {
        }, () -> false, new AtomicInteger()));
        StructureTemplate tower = server.getStructureManager().get(TOWER).orElse(null);
        StructureTemplate.StructureBlockInfo chest = tower == null ? null : firstContainer(tower);
        if (chest == null) {
            leaveFolder();
            helper.fail("the watchtower has no container with a loot table");
            return;
        }
        ContainerPatches.save(new ContainerPatches.Patch(TOWER, chest.pos(), BuiltInRegistries.BLOCK.getKey(chest.state().getBlock()),
                Nbt.string(chest.nbt(), "LootTable"), IGLOO));
        CompletableFuture<Void> first = reload(server);
        AtomicReference<CompletableFuture<Void>> second = new AtomicReference<>();
        StructureScan[] after = new StructureScan[1];
        helper.succeedWhen(() -> {
            helper.assertTrue(first.isDone(), "still reloading");
            if (second.get() == null) {
                after[0] = StructureScanner.update(server, before, () -> false);
                ContainerPatches.remove(TOWER, chest.pos());
                second.set(reload(server));
            }
            helper.assertTrue(second.get().isDone(), "still reloading");
            leaveFolder();
            helper.assertTrue(after[0].tables().getOrDefault(OUTPOST, Set.of()).contains(IGLOO),
                    "the outpost's tables don't include the one its chest was changed to: " + after[0].tables().get(OUTPOST));
            helper.assertTrue(after[0].tables().getOrDefault(VILLAGE, Set.of()).contains(MARKER), "the village was generated again, though nothing in it changed");
        });
    }

    /** Returns the scan with a marker table added to every structure; regenerating a structure drops it. */
    private static StructureScan withMarker(StructureScan scan) {
        Map<ResourceLocation, Set<ResourceLocation>> tables = new TreeMap<>();
        scan.tables().forEach((id, found) -> {
            Set<ResourceLocation> marked = new TreeSet<>(found);
            marked.add(MARKER);
            tables.put(id, marked);
        });
        return StructureScan.of(tables, scan.templates(), scan.patches(), Set.of(), Map.of(), Map.of(), "", Map.of());
    }

    /** Containers placed from a template know where in it they came from. Ones structure code places don't. */
    public static void containersKnowTheirTemplate(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        List<StructureSnapshot.Container> sourced = capture(server, "pillager_outpost").containers().stream()
                .filter(c -> c.source() != null).toList();
        helper.assertFalse(sourced.isEmpty(), "no container in the pillager outpost knew its template");
        for (StructureSnapshot.Container container : sourced) {
            StructureSnapshot.Source source = container.source();
            StructureTemplate template = server.getStructureManager().get(source.template()).orElse(null);
            helper.assertTrue(template != null, "the container's template " + source.template() + " doesn't load");
            StructureTemplate.StructureBlockInfo info = containerAt(template, source.pos());
            helper.assertTrue(info != null, "there's no container at " + source.pos() + " in " + source.template());
            helper.assertTrue(Nbt.string(info.nbt(), "LootTable").equals(container.lootTable())
                            && BuiltInRegistries.BLOCK.getKey(info.state().getBlock()).equals(source.block()),
                    "the container at " + container.pos() + " doesn't match its spot in " + source.template());
            helper.assertTrue(source.patchedFrom() == null, "a container nobody changed says it was changed");
        }
        boolean codePlaced = capture(server, "jungle_pyramid").containers().stream()
                .filter(c -> c.lootTable() != null).allMatch(c -> c.source() == null);
        helper.assertTrue(codePlaced, "a jungle pyramid chest, placed by structure code, claimed a template");
        helper.succeed();
    }

    /**
     * After /reload the structure really has the changed container, and after undoing it and another
     * /reload, its own table again, with the undone change forgotten.
     */
    public static void patchesApplyOnReload(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        freshFolder();
        StructureSnapshot.Container before = capture(server, "pillager_outpost").containers().stream()
                .filter(c -> c.source() != null).findFirst().orElse(null);
        if (before == null) {
            leaveFolder();
            helper.fail("no container in the pillager outpost knew its template");
            return;
        }
        StructureSnapshot.Source source = before.source();
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings settings = ServerConfig.get();
        ServerConfig.Settings open = packToolsFor(0);
        ServerConfig.set(open);
        Component saved = PackToolsServer.patchContainer(player, source.template(), source.pos(), IGLOO);
        ServerConfig.set(settings);
        if (!key(saved).endsWith("container.saved")) {
            leaveFolder();
            helper.fail("saving the patch got " + saved.getString());
            return;
        }
        CompletableFuture<Void> first = reload(server);
        AtomicReference<CompletableFuture<Void>> second = new AtomicReference<>();
        StructureSnapshot.Container[] seen = new StructureSnapshot.Container[2];
        String[] rechanged = new String[1];
        String[] ownAfter = new String[1];
        helper.succeedWhen(() -> {
            helper.assertTrue(first.isDone(), "still reloading");
            if (second.get() == null) {
                seen[0] = at(capture(server, "pillager_outpost"), source);
                ContainerPatches.remove(source.template(), source.pos());
                // Changed again before the next /reload, the loaded template still has the undone
                // table, and the new patch has to remember the container's own one.
                ServerConfig.set(open);
                PackToolsServer.patchContainer(player, source.template(), source.pos(), Ids.parse("chests/desert_pyramid"));
                ServerConfig.set(settings);
                rechanged[0] = ContainerPatches.all().stream()
                        .filter(p -> p.template().equals(source.template()) && p.pos().equals(source.pos()))
                        .map(ContainerPatches.Patch::original).findFirst().orElse(null);
                ContainerPatches.remove(source.template(), source.pos());
                second.set(reload(server));
            }
            helper.assertTrue(second.get().isDone(), "still reloading");
            if (seen[1] == null) {
                seen[1] = at(capture(server, "pillager_outpost"), source);
                // After the reload the undone change is forgotten, so a container that now holds the table it set has that table as its own.
                ownAfter[0] = ContainerPatches.ownTable(source.template(), source.pos(), "minecraft:chests/desert_pyramid");
                leaveFolder();
            }
            helper.assertTrue(seen[0] != null && IGLOO.toString().equals(seen[0].lootTable())
                    && before.lootTable().equals(seen[0].source().patchedFrom()), "the changed container wasn't used after /reload");
            helper.assertTrue(seen[1] != null && before.lootTable().equals(seen[1].lootTable()) && seen[1].source().patchedFrom() == null,
                    "the container's own table wasn't back after undoing the change");
            helper.assertTrue(before.lootTable().equals(rechanged[0]),
                    "changing it again before /reload remembered " + rechanged[0] + " as its own table, not " + before.lootTable());
            helper.assertTrue("minecraft:chests/desert_pyramid".equals(ownAfter[0]),
                    "the undone change was still remembered after /reload: a container with the table it had set was said to have " + ownAfter[0] + " as its own");
        });
    }

    private static StructureSnapshot capture(MinecraftServer server, String structure) {
        return TestSupport.capture(server, Ids.parse(structure), CaptureTests.SEED);
    }

    private static StructureSnapshot.Container at(StructureSnapshot snapshot, StructureSnapshot.Source source) {
        return snapshot.containers().stream()
                .filter(c -> c.source() != null && c.source().template().equals(source.template()) && c.source().pos().equals(source.pos()))
                .findFirst().orElse(null);
    }

    private static StructureTemplate.StructureBlockInfo firstContainer(StructureTemplate template) {
        return firstBlock(template, info -> info.nbt() != null && Nbt.hasString(info.nbt(), "LootTable"));
    }

    private static StructureTemplate.StructureBlockInfo containerAt(StructureTemplate template, BlockPos pos) {
        return firstBlock(template, info -> info.pos().equals(pos) && info.nbt() != null && Nbt.hasString(info.nbt(), "LootTable"));
    }

    private static String tableAt(StructureTemplate template, BlockPos pos) {
        StructureTemplate.StructureBlockInfo info = containerAt(template, pos);
        return info == null ? null : Nbt.string(info.nbt(), "LootTable");
    }
}
