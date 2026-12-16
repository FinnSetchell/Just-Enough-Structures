package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.key;
import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;
import static com.finndog.justenoughstructures.gametest.TestSupport.readSettings;
import static com.finndog.justenoughstructures.gametest.TestSupport.settings;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.capture.CaptureResult;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.client.ClientState;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.CatalogCodecs;
import com.finndog.justenoughstructures.server.Captures;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.Locating;
import com.finndog.justenoughstructures.server.PackToolsAccess;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
//? if >=1.21 {
/*import net.minecraft.server.level.ClientInformation;
*///?}

/** Tests for the server settings file and the browser remembering how it was left. */
public final class SettingsTests {
    private SettingsTests() {
    }

    public static void browserStateSurvivesARestart(GameTestHelper helper) {
        boolean[] before = {ClientState.spin, ClientState.markers, ClientState.ground, ClientState.maximised, ClientState.details, ClientState.rarestFirst};
        Set<String> favouritesBefore = new LinkedHashSet<>(ClientState.favourites);
        try {
            Path file = Files.createTempDirectory("jes-state").resolve("state.json");
            ClientState.spin = false;
            ClientState.markers = false;
            ClientState.ground = true;
            ClientState.maximised = true;
            ClientState.details = true;
            ClientState.rarestFirst = true;
            ClientState.favourites.clear();
            ClientState.favourites.add("minecraft:igloo");
            ClientState.favourites.add("test:tower");
            ClientState.write(file);

            ClientState.spin = true;
            ClientState.markers = true;
            ClientState.ground = false;
            ClientState.maximised = false;
            ClientState.details = false;
            ClientState.rarestFirst = false;
            ClientState.favourites.clear();
            ClientState.read(file);
            helper.assertTrue(!ClientState.spin && !ClientState.markers && ClientState.ground && ClientState.maximised
                    && ClientState.details && ClientState.rarestFirst, "the saved state didn't come back as it was");
            helper.assertTrue(ClientState.favourites.equals(Set.of("minecraft:igloo", "test:tower")),
                    "the favourites came back as " + ClientState.favourites);

            // A file with a mistake isn't used: every setting has its default, the mistake is named,
            // and the file is never written over.
            Map<String, String> mistakes = new LinkedHashMap<>();
            mistakes.put("{ this isn't json", "isn't valid JSON");
            mistakes.put("{\"spin\": false, \"markers\": \"no\"}", "markers");
            mistakes.put("[1, 2]", "one { } section");
            mistakes.put("{\"favourites\": [\"minecraft:igloo\", 5]}", "5 in favourites");
            mistakes.put("{\"favourites\": \"minecraft:igloo\"}", "favourites should be a list");
            for (Map.Entry<String, String> mistake : mistakes.entrySet()) {
                String broken = mistake.getKey();
                Files.writeString(file, broken);
                ClientState.read(file);
                helper.assertTrue(ClientState.spin && !ClientState.maximised && ClientState.favourites.isEmpty(),
                        "a file with a mistake wasn't left for the defaults: " + broken);
                helper.assertTrue(ClientState.broken() != null && ClientState.broken().contains(mistake.getValue()),
                        "what's wrong with " + broken + " wasn't said: " + ClientState.broken());
                ClientState.write(file);
                helper.assertTrue(Files.readString(file).equals(broken), "a file with a mistake was written over: " + broken);
            }

            // One a newer version saved is left as it is: not read, and not written over.
            ClientState.spin = false;
            String newer = "{\"format\": 99, \"spin\": true, \"favourites\": [\"minecraft:mansion\"]}";
            Files.writeString(file, newer);
            ClientState.read(file);
            helper.assertTrue(!ClientState.spin && ClientState.favourites.isEmpty(), "a newer version's file was read");
            ClientState.write(file);
            helper.assertTrue(Files.readString(file).equals(newer), "a newer version's file was written over");
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary file", e);
        } finally {
            ClientState.favourites.clear();
            ClientState.favourites.addAll(favouritesBefore);
            ClientState.spin = before[0];
            ClientState.markers = before[1];
            ClientState.ground = before[2];
            ClientState.maximised = before[3];
            ClientState.details = before[4];
            ClientState.rarestFirst = before[5];
        }
        helper.succeed();
    }

    /** The player's own notes on structures come back after a restart, from a file of their own. */
    public static void playerNotesSurviveARestart(GameTestHelper helper) {
        Map<String, String> before = new LinkedHashMap<>(ClientState.notes);
        try {
            Path file = Files.createTempDirectory("jes-notes").resolve("notes.json");
            String igloo = "Found one past the village.\nThe basement has the potion.";
            String tower = "Quotes \" and <brackets> & signs";
            ClientState.notes.clear();
            ClientState.notes.put("minecraft:igloo", igloo);
            ClientState.notes.put("test:tower", tower);
            ClientState.writeNotes(file);
            ClientState.notes.clear();
            ClientState.readNotes(file);
            helper.assertTrue(ClientState.notes.equals(Map.of("minecraft:igloo", igloo, "test:tower", tower)),
                    "the notes came back as " + ClientState.notes);
            helper.assertTrue(Files.readString(file).contains("<brackets> & signs"), "the notes file isn't written as typed");

            // Notes on something that isn't an id, or with nothing in them, aren't kept.
            Files.writeString(file, "{\"format\": 1, \"notes\": {\"Not an id!\": \"lost\", \"minecraft:mansion\": \" \\n \", \"minecraft:igloo\": \"kept\"}}");
            ClientState.readNotes(file);
            helper.assertTrue(ClientState.notes.equals(Map.of("minecraft:igloo", "kept")), "these notes were read: " + ClientState.notes);

            // A broken file changes nothing, so no note is lost.
            Files.writeString(file, "{ this isn't json");
            ClientState.readNotes(file);
            helper.assertTrue(ClientState.notes.equals(Map.of("minecraft:igloo", "kept")), "a broken file changed the notes");

            // One a newer version saved is left as it is: not read, and not written over.
            String newer = "{\"format\": 99, \"notes\": {\"minecraft:mansion\": \"from later\"}}";
            Files.writeString(file, newer);
            ClientState.readNotes(file);
            helper.assertTrue(!ClientState.notes.containsKey("minecraft:mansion"), "a newer version's notes were read");
            ClientState.writeNotes(file);
            helper.assertTrue(Files.readString(file).equals(newer), "a newer version's notes were written over");

            // Notes aren't in the state file, so an older version that rewrites that file can't drop them.
            Path state = file.resolveSibling("state.json");
            ClientState.write(state);
            helper.assertTrue(!Files.readString(state).contains("kept"), "the notes went into the state file");

            // What's typed is kept without the spaces and empty lines after it, and only up to the limit.
            helper.assertTrue(ClientState.kept(" \n \n").isEmpty(), "blank notes were kept");
            helper.assertTrue(ClientState.kept("  Indented.\n\n ").equals("  Indented."), "the notes' ends weren't tidied");
            helper.assertTrue(ClientState.kept("x".repeat(ClientState.NOTE_LIMIT + 5)).length() == ClientState.NOTE_LIMIT, "notes past the limit were kept");
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary file", e);
        } finally {
            ClientState.notes.clear();
            ClientState.notes.putAll(before);
        }
        helper.succeed();
    }

    public static void serverSettingsReadTheirFile(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        try {
            // The file written for a new server has to read back as the defaults, comments and all.
            Path file = Files.createTempDirectory("jes-config").resolve("server.json5");
            ServerConfig.Settings fresh = ServerConfig.load(file);
            helper.assertTrue(Files.exists(file), "no settings file was written");
            helper.assertTrue(fresh.equals(ServerConfig.DEFAULTS), "a new settings file didn't read as the defaults: " + fresh);

            ServerConfig.Settings settings = settings("""
                    // a comment
                    {
                      "hidden": ["minecraft:igloo", "somemod:*"],
                      "locate_permission": 0
                    }
                    """);
            helper.assertTrue(settings.hides(Ids.parse("igloo")), "a hidden structure isn't hidden");
            helper.assertTrue(settings.hides(Ids.of("somemod", "tower")), "a hidden mod's structure isn't hidden");
            helper.assertFalse(settings.hides(Ids.parse("village_plains")), "a structure nobody hid is hidden");
            helper.assertTrue(settings.locatePermission() == 0, "locate_permission wasn't read");
            helper.assertTrue(settings.teleportPermission() == ServerConfig.DEFAULTS.teleportPermission(), "a setting left out didn't get its default");

            // Every mistake is named, and none of the file is used.
            try {
                ServerConfig.parse("{\"hidden\": [\"minecraft:igloo\", \"Not an id!\", 5], \"teleport_permission\": 9, "
                        + "\"pack_tools\": {\"permission_level\": 1.5}, \"show_loot_locations\": \"no\"}", "test");
                throw new AssertionError("a file with mistakes was read");
            } catch (ServerConfig.Invalid e) {
                List<String> problems = e.problems();
                helper.assertTrue(problems.size() == 5 && problems.stream().anyMatch(p -> p.startsWith("\"Not an id!\" in hidden"))
                        && problems.stream().anyMatch(p -> p.startsWith("teleport_permission")) && problems.stream().anyMatch(p -> p.startsWith("pack_tools.permission_level"))
                        && problems.stream().anyMatch(p -> p.startsWith("show_loot_locations")), "the mistakes weren't each named: " + problems);
            }
            Map<String, String> others = new LinkedHashMap<>();
            others.put("{\"hidden\": \"minecraft:igloo\", \"pack_tools\": 3}", "hidden should be a list|pack_tools should be a section");
            others.put("{\"pack_tools\": {\"players\": [\"Steve\", \"not a name!\"]}}", "in pack_tools.players isn't a player's name");
            others.put("{\"pack_tools\": {\"players\": \"Steve\"}}", "pack_tools.players should be a list");
            for (Map.Entry<String, String> other : others.entrySet()) {
                try {
                    ServerConfig.parse(other.getKey(), "test");
                    throw new AssertionError("a file with mistakes was read: " + other.getKey());
                } catch (ServerConfig.Invalid e) {
                    for (String expected : other.getValue().split("\\|")) {
                        helper.assertTrue(e.problems().stream().anyMatch(p -> p.contains(expected)), "\"" + expected + "\" wasn't said: " + e.problems());
                    }
                }
            }
            try {
                ServerConfig.parse("[1, 2]", "test");
                throw new AssertionError("a file that isn't settings was read");
            } catch (ServerConfig.Invalid e) {
                // As it should.
            }
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary file", e);
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /**
     * Files people edit by hand take a comma after the last setting, the last item in a list or the
     * last setting in a section, as JSON5 does. Such a comma threw the whole settings file away, which
     * showed hidden structures again. Commas inside quotes are left as they are.
     */
    public static void handEditedFilesTakeTrailingCommas(GameTestHelper helper) {
        ServerConfig.Settings settings = settings("""
                {
                  // Comments can sit between the comma and the bracket, and quotes in them start nothing: "a,}" ,] it's
                  "hidden": ["minecraft:igloo", 'somemod:*',],
                  "locate_permission": 0,
                  "pack_tools": {
                    "players": ["Steve", /* ,] */ "Alex",],
                    "permission_level": 3, // the last one
                  },
                  "teleport_permission": 3,
                  /* nothing after this, } */
                }
                """);
        helper.assertTrue(settings.hides(Ids.parse("igloo")) && settings.hides(Ids.of("somemod", "tower")) && settings.hiddenStructures().size() == 1,
                "hidden wasn't read from a file with trailing commas: " + settings);
        helper.assertTrue(settings.locatePermission() == 0 && settings.teleportPermission() == 3, "the permission levels weren't read: " + settings);
        helper.assertTrue(settings.packTools().equals(new ServerConfig.PackTools(List.of("Steve", "Alex"), 3)), "pack_tools wasn't read: " + settings);

        Map<String, String> notesBefore = new LinkedHashMap<>(ClientState.notes);
        boolean spinBefore = ClientState.spin;
        try {
            Path folder = Files.createTempDirectory("jes-commas");
            Path notes = folder.resolve("notes.json");
            Files.writeString(notes, "{\"format\": 1, \"notes\": {\"minecraft:igloo\": \"Commas, then brackets: ,} ,] \\\",}\", "
                    + "'test:tower': 'Single quotes, too: \\',] ',},}");
            ClientState.notes.clear();
            ClientState.readNotes(notes);
            helper.assertTrue(ClientState.notes.equals(Map.of("minecraft:igloo", "Commas, then brackets: ,} ,] \",}", "test:tower", "Single quotes, too: ',]")),
                    "notes with trailing commas came back as " + ClientState.notes);
            Path state = folder.resolve("state.json");
            Files.writeString(state, "{\"format\": 1, \"spin\": " + !spinBefore + ",}");
            ClientState.read(state);
            helper.assertTrue(ClientState.spin == !spinBefore, "the browser's state file with a trailing comma wasn't read");
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary file", e);
        } finally {
            ClientState.notes.clear();
            ClientState.notes.putAll(notesBefore);
            ClientState.spin = spinBefore;
        }
        helper.succeed();
    }

    /**
     * A settings file with a mistake in it isn't used: the log names the file and the mistake, the
     * default settings are used, not the ones in use before, and the file is never written over, by a
     * /reload, a Pack tools hide or the settings screen. Its old players-by-name list is still there
     * once it's fixed.
     */
    public static void brokenSettingsAreLeftAlone(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Path configRoot = JustEnoughStructures.configDir().getParent();
        ServerConfig.Settings before = ServerConfig.get();
        PackToolsAccess.PermissionCheck permissions = PackToolsAccess.permissions();
        UUID steve = UUID.randomUUID();
        try {
            JustEnoughStructures.setConfigDir(Files.createTempDirectory("jes-broken"));
            PackToolsAccess.forget();
            PackToolsAccess.setPermissions(null);
            Path file = ServerConfig.file();
            Files.createDirectories(file.getParent());
            String good = "{\"hidden\": [\"minecraft:igloo\"], \"pack_tools\": {\"players\": [\"Steve\"], \"permission_level\": -1}}";
            Files.writeString(file, good);
            helper.assertTrue(ServerConfig.load(file).hides(Ids.parse("igloo")), "the settings file wasn't read");

            // A setting that's wrong, and a missing quote that stops the file reading at all.
            for (String broken : List.of(
                    "{\"hidden\": [\"minecraft:igloo\"], \"locate_permission\": 7, \"pack_tools\": {\"players\": [\"Steve\"], \"permission_level\": -1}}",
                    "{\"hidden\": [\"minecraft:igloo], \"pack_tools\": {\"players\": [\"Steve\"], \"permission_level\": -1}}")) {
                Files.writeString(file, good);
                ServerConfig.load(file);
                Files.writeString(file, broken);
                String problem;
                try {
                    ServerConfig.parse(broken, file.toString());
                    throw new AssertionError("a file with a mistake was read: " + broken);
                } catch (ServerConfig.Invalid e) {
                    problem = e.getMessage();
                }
                ServerConfig.Settings reloaded = ServerConfig.load(file);
                helper.assertTrue(reloaded.equals(ServerConfig.DEFAULTS) && ServerConfig.get().equals(ServerConfig.DEFAULTS),
                        "a settings file with a mistake gave " + reloaded + ", not the defaults");
                helper.assertTrue(JesLog.reportedToGameLog(ServerConfig.brokenKey(file.toString(), problem)), "the game's log didn't say what's wrong: " + problem);
                helper.assertTrue(problem.contains(file.toString()) && (problem.contains("locate_permission") || problem.contains("JSON")),
                        "the error doesn't name the file and the mistake: " + problem);

                Component hide = PackToolsServer.saveHidden(server, Set.of(Ids.parse("igloo"), Ids.parse("desert_pyramid")), Set.of());
                helper.assertTrue(key(hide).endsWith("tools.settings_broken"), "hiding over a broken file got " + hide.getString());
                PackToolsServer.saveFromSettingsScreen(null, ServerConfig.DEFAULTS);
                Component rules = PackToolsServer.saveRules(server, ServerConfig.DEFAULTS);
                helper.assertTrue(key(rules).endsWith("tools.settings_broken"), "saving the settings over a broken file got " + rules.getString());
                helper.assertTrue(Files.readString(file).equals(broken), "the broken file, and the names in it, were written over: " + broken);
            }

            // Fixed by its owner: the names it listed are still there.
            Files.writeString(file, good);
            ServerConfig.load(file);
            helper.assertTrue(PackToolsAccess.allowed(player(helper, steve, "Steve")), "Steve, listed in the file, lost Pack tools");
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary config folder", e);
        } finally {
            JustEnoughStructures.setConfigDir(configRoot);
            PackToolsAccess.setPermissions(permissions);
            PackToolsAccess.forget();
            ServerConfig.set(before);
            JesServer.structuresChanged(server);
        }
        helper.succeed();
    }

    /**
     * Pack tools' hide toggle sends the client's copy of every setting. Only what it changes in the
     * hidden lists is used: anything edited in server.json5 by hand and not yet /reloaded, hidden
     * structures too, stays as it was written.
     */
    public static void handEditsSurviveAHide(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Path configRoot = JustEnoughStructures.configDir().getParent();
        ServerConfig.Settings before = ServerConfig.get();
        try {
            JustEnoughStructures.setConfigDir(Files.createTempDirectory("jes-hand-edit"));
            Path file = ServerConfig.file();
            ServerConfig.Settings inUse = ServerConfig.load(file);
            // The owner hides the igloo and opens locating to everyone, but doesn't /reload yet.
            Files.writeString(file, ServerConfig.render(inUse.withHidden(Set.of(Ids.parse("igloo")), Set.of()).withLocatePermission(0)));
            // A client with the settings in use hides the pyramid, and a modified one asks for more.
            ServerConfig.Settings sent = inUse.withHidden(Set.of(Ids.parse("desert_pyramid")), Set.of("somemod")).withTeleportPermission(0);
            Component reply = PackToolsServer.saveHidden(server, sent.hiddenStructures(), sent.hiddenMods());
            helper.assertTrue(key(reply).endsWith("tools.rules_saved"), "the hide got " + reply.getString());
            ServerConfig.Settings saved = readSettings(file);
            helper.assertTrue(saved.hiddenStructures().equals(Set.of(Ids.parse("igloo"), Ids.parse("desert_pyramid"))) && saved.hiddenMods().equals(Set.of("somemod")),
                    "the hide didn't add to the file's hidden lists: " + saved);
            helper.assertTrue(saved.locatePermission() == 0, "the hand-edited locate_permission was undone");
            helper.assertTrue(saved.teleportPermission() == inUse.teleportPermission(), "the client's teleport_permission was saved");

            // Showing the pyramid again takes only it off.
            PackToolsServer.saveHidden(server, Set.of(Ids.parse("igloo")), Set.of("somemod"));
            helper.assertTrue(readSettings(file).hiddenStructures().equals(Set.of(Ids.parse("igloo"))), "showing the pyramid again got " + readSettings(file));
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary config folder", e);
        } finally {
            JustEnoughStructures.setConfigDir(configRoot);
            ServerConfig.set(before);
            JesServer.structuresChanged(server);
        }
        helper.succeed();
    }

    /** A file from before newer settings existed gains them, keeps its owner's values, and the old one is kept. */
    public static void oldSettingsFilesGainNewSettings(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        try {
            Path file = Files.createTempDirectory("jes-config").resolve("server.json5");
            String old = """
                    {
                      "hidden": ["minecraft:igloo"],
                      "locate_permission": 0,
                      "teleport_permission": 3
                    }
                    """;
            Files.writeString(file, old);
            ServerConfig.Settings loaded = ServerConfig.load(file);
            String now = Files.readString(file);
            helper.assertTrue(now.contains("\"pack_tools\"") && now.contains("\"container_changes\"") && now.contains("\"show_loot_locations\""),
                    "the new settings weren't added to the file");
            helper.assertTrue(now.contains("// Who can use the locate button"), "the file wasn't given the template's comments");
            ServerConfig.Settings reread = settings(now);
            helper.assertTrue(reread.equals(loaded) && loaded.locatePermission() == 0 && loaded.teleportPermission() == 3
                    && loaded.hides(Ids.parse("igloo")), "the owner's values changed: " + reread);
            Path kept = file.resolveSibling("server.json5.old");
            helper.assertTrue(Files.exists(kept) && Files.readString(kept).equals(old), "the old file wasn't kept as it was");

            // A complete file is left exactly as it is, and a broken one isn't touched.
            String complete = now;
            ServerConfig.load(file);
            helper.assertTrue(Files.readString(file).equals(complete), "a complete file was written again");
            Files.writeString(file, "{ not json");
            ServerConfig.load(file);
            helper.assertTrue(Files.readString(file).equals("{ not json"), "a broken file was written over");
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary file", e);
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /**
     * Who gets Pack tools on a server: a listed name goes to the first player to join with it and
     * stays with them after a rename, someone else taking the name doesn't get it, and a permission
     * level or a permissions mod's node lets players in too.
     */
    public static void packToolsFollowTheRules(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerConfig.Settings before = ServerConfig.get();
        PackToolsAccess.PermissionCheck permissions = PackToolsAccess.permissions();
        UUID steve = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        try {
            PackToolsAccess.forget();
            PackToolsAccess.setPermissions(null);
            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 2, 2, true, new ServerConfig.PackTools(List.of("Steve"), -1)));
            helper.assertTrue(PackToolsAccess.allowed(player(helper, steve, "Steve")), "Steve, listed by name, wasn't let in");
            helper.assertFalse(PackToolsAccess.allowed(player(helper, other, "steve")), "someone else using Steve's name was let in");
            helper.assertTrue(PackToolsAccess.allowed(player(helper, steve, "Steve_Renamed")), "Steve lost access after a rename");
            helper.assertFalse(PackToolsAccess.allowed(player(helper, other, "Alex")), "a player who isn't listed was let in");

            ServerConfig.set(packToolsFor(0));
            helper.assertTrue(PackToolsAccess.allowed(player(helper, other, "Alex")), "permission level 0 didn't let everyone in");

            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 2, 2, true, ServerConfig.PackTools.NONE));
            helper.assertFalse(PackToolsAccess.allowed(player(helper, other, "Alex")), "nobody's listed, yet Alex was let in");
            PackToolsAccess.setPermissions((player, node) -> player.getUUID().equals(other) && node.equals(PackToolsAccess.NODE));
            helper.assertTrue(PackToolsAccess.allowed(player(helper, other, "Alex")), "the permissions mod's node didn't let Alex in");
            helper.assertFalse(PackToolsAccess.allowed(player(helper, steve, "Steve")), "the node let in someone it wasn't given to");
        } finally {
            PackToolsAccess.setPermissions(permissions);
            PackToolsAccess.forget();
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /**
     * Pack tools no longer offers a list of players by name, but a server.json5 written before 1.4.0
     * can still have one. Those players keep access, the log says once what to use instead, and saving
     * the settings from Pack tools or the settings screen keeps the file's names, whatever was sent.
     * A new file doesn't offer the list.
     */
    public static void oldFileWithNamesKeepsAccess(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Path configRoot = JustEnoughStructures.configDir().getParent();
        ServerConfig.Settings before = ServerConfig.get();
        PackToolsAccess.PermissionCheck permissions = PackToolsAccess.permissions();
        UUID steve = UUID.randomUUID();
        try {
            Path folder = Files.createTempDirectory("jes-old-names");
            JustEnoughStructures.setConfigDir(folder);
            PackToolsAccess.forget();
            PackToolsAccess.setPermissions(null);
            Path file = ServerConfig.file();
            Files.createDirectories(file.getParent());
            // As 1.3 wrote it, with a name added by its owner.
            Files.writeString(file, """
                    {
                      "format": 1,
                      "hidden": [],
                      "locate_permission": 2,
                      "teleport_permission": 2,
                      "show_loot_locations": true,
                      "pack_tools": {
                        // By name. Matched by UUID once they have joined, so a rename doesn't lock anyone out.
                        "players": ["Steve"],
                        "permission_level": -1
                      },
                      "container_changes": true
                    }
                    """);
            ServerConfig.Settings loaded = ServerConfig.load(file);
            helper.assertTrue(loaded.packTools().players().equals(List.of("Steve")), "the old file's names weren't read: " + loaded);
            helper.assertTrue(PackToolsAccess.allowed(player(helper, steve, "Steve")), "Steve, listed in the old file, lost Pack tools");
            helper.assertFalse(PackToolsAccess.allowed(player(helper, UUID.randomUUID(), "Alex")), "a player who isn't listed was let in");
            helper.assertTrue(JesLog.reportedToGameLog(ServerConfig.listedKey(file.toString())), "the log didn't say to use a permission level instead");

            // A new client sends the names it was given back; an older one could send others. Neither changes the file's.
            PackToolsServer.saveRules(server, loaded.withShowLootLocations(false).withPackTools(new ServerConfig.PackTools(List.of("Alex"), 3)));
            ServerConfig.Settings saved = readSettings(file);
            helper.assertTrue(saved.packTools().equals(new ServerConfig.PackTools(List.of("Steve"), 3)) && !saved.showLootLocations(),
                    "saving the rules changed the listed names or lost the rest: " + saved);
            helper.assertTrue(Files.readString(file).contains("No longer offered"), "the kept names have no note on what to use instead");
            PackToolsServer.saveFromSettingsScreen(null, settings("{\"pack_tools\": {\"permission_level\": 2}}"));
            helper.assertTrue(readSettings(file).packTools().equals(new ServerConfig.PackTools(List.of("Steve"), 2)),
                    "the settings screen took the names out of the file: " + readSettings(file));
            helper.assertTrue(PackToolsAccess.allowed(player(helper, steve, "Steve_Renamed")), "Steve lost access after a rename");

            Path fresh = folder.resolve("fresh").resolve(ServerConfig.FILE_NAME);
            ServerConfig.load(fresh);
            helper.assertFalse(Files.readString(fresh).contains("\"players\""), "a new file still offers the list of names");
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary config folder", e);
        } finally {
            JustEnoughStructures.setConfigDir(configRoot);
            PackToolsAccess.setPermissions(permissions);
            PackToolsAccess.forget();
            ServerConfig.set(before);
            JesServer.structuresChanged(server);
        }
        helper.succeed();
    }

    private static ServerPlayer player(GameTestHelper helper, UUID id, String name) {
        //? if >=1.21 {
        /*return new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(id, name), ClientInformation.createDefault());
        *///?} else {
        return new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(id, name));
        //?}
    }

    /** Settings saved from the config screen read back the same, and the file keeps its comments. */
    public static void serverSettingsWriteBack(GameTestHelper helper) {
        ServerConfig.Settings settings = new ServerConfig.Settings(Set.of(Ids.parse("igloo"), Ids.of("somemod", "tower")),
                Set.of("othermod"), 0, 4, false, new ServerConfig.PackTools(List.of("Steve", "Alex_2"), 3));
        String written = ServerConfig.render(settings);
        helper.assertTrue(written.contains("// Who can use the locate button"), "the saved file lost its comments");
        ServerConfig.Settings read = settings(written);
        helper.assertTrue(read.equals(settings), "saved " + settings + " but read back " + read);
        helper.succeed();
    }

    /** Each wither changes its own setting and keeps the rest. */
    public static void settingsChangeOneAtATime(GameTestHelper helper) {
        ServerConfig.PackTools tools = new ServerConfig.PackTools(List.of("Steve"), 2);
        ServerConfig.Settings s = new ServerConfig.Settings(Set.of(Ids.parse("igloo")), Set.of("somemod"), 1, 3, true, tools, false);
        ServerConfig.PackTools others = new ServerConfig.PackTools(List.of("Alex"), -1);
        Map<String, ServerConfig.Settings[]> pairs = new LinkedHashMap<>();
        pairs.put("hidden", new ServerConfig.Settings[] {s.withHidden(Set.of(), Set.of("other")),
                new ServerConfig.Settings(Set.of(), Set.of("other"), 1, 3, true, tools, false)});
        pairs.put("locate", new ServerConfig.Settings[] {s.withLocatePermission(4), new ServerConfig.Settings(s.hiddenStructures(), s.hiddenMods(), 4, 3, true, tools, false)});
        pairs.put("teleport", new ServerConfig.Settings[] {s.withTeleportPermission(0), new ServerConfig.Settings(s.hiddenStructures(), s.hiddenMods(), 1, 0, true, tools, false)});
        pairs.put("loot", new ServerConfig.Settings[] {s.withShowLootLocations(false), new ServerConfig.Settings(s.hiddenStructures(), s.hiddenMods(), 1, 3, false, tools, false)});
        pairs.put("tools", new ServerConfig.Settings[] {s.withPackTools(others), new ServerConfig.Settings(s.hiddenStructures(), s.hiddenMods(), 1, 3, true, others, false)});
        pairs.put("containers", new ServerConfig.Settings[] {s.withContainerChanges(true), new ServerConfig.Settings(s.hiddenStructures(), s.hiddenMods(), 1, 3, true, tools, true)});
        pairs.forEach((what, pair) -> helper.assertTrue(pair[0].equals(pair[1]), what + ": got " + pair[0] + ", wanted " + pair[1]));

        helper.succeed();
    }

    /** Hidden structures are left out of the list and can't be located. */
    public static void hiddenStructuresStayHidden(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        try {
            ServerConfig.set(new ServerConfig.Settings(Set.of(Ids.parse("igloo")), Set.of(), 0, 2, true, ServerConfig.PackTools.level(4)));
            List<ResourceLocation> ids = JesServer.visibleCatalog(helper.getLevel().getServer()).stream().map(StructureCatalog.Entry::id).toList();
            helper.assertFalse(ids.contains(Ids.parse("igloo")), "a hidden structure is in the list");
            helper.assertTrue(ids.contains(Ids.parse("desert_pyramid")), "a structure that isn't hidden is missing");

            ServerPlayer player = TestPlayers.mock(helper);
            Component reply = Locating.locateFor(player, Ids.parse("igloo"), false);
            helper.assertTrue(key(reply).endsWith("locate_hidden"), "locating a hidden structure got " + reply.getString());

            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of("minecraft"), 2, 2, true, ServerConfig.PackTools.level(4)));
            helper.assertTrue(JesServer.visibleCatalog(helper.getLevel().getServer()).stream().noneMatch(e -> e.id().getNamespace().equals("minecraft")),
                    "hiding a whole mod left some of its structures in the list");
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /** The server can let everyone locate while keeping teleporting to operators. */
    public static void locateLevelsComeFromTheSettings(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        try {
            ServerPlayer player = TestPlayers.mock(helper);
            Vec3 start = player.position();
            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 0, 2, true, ServerConfig.PackTools.level(4)));
            Component reply = Locating.locateFor(player, Ids.parse("village_plains"), true);
            helper.assertFalse(key(reply).endsWith("locate_no_permission"), "locating was refused with locate_permission at 0");
            helper.assertTrue(player.position().equals(start), "a player who isn't an operator was moved");

            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 3, 3, true, ServerConfig.PackTools.level(4)));
            reply = Locating.locateFor(player, Ids.parse("village_plains"), false);
            helper.assertTrue(key(reply).endsWith("locate_no_permission"), "locating wasn't refused at level 3, got " + reply.getString());
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /** A structure's datapack file is read, and bad ones are refused rather than half read. */
    public static void structureInfoFilesAreRead(GameTestHelper helper) {
        StructureInfo pyramid = StructureInfo.forStructure(Ids.parse("jungle_pyramid"));
        helper.assertTrue(pyramid.notes() != null && pyramid.notes().getString().startsWith("A note from the game tests"),
                "the jungle pyramid's notes from the test datapack weren't loaded, got " + pyramid);
        helper.assertTrue("the game tests".equals(pyramid.author()) && pyramid.hideLootLocations(), "the rest of the test file wasn't read: " + pyramid);
        helper.assertTrue(StructureInfo.forStructure(Ids.parse("igloo")).equals(StructureInfo.NONE), "a structure without a file got info");

        StructureInfo styled = StructureInfo.parse(JsonParser.parseString("{\"notes\": {\"text\": \"Bold\", \"bold\": true}}"));
        helper.assertTrue(styled.notes().getString().equals("Bold") && styled.notes().getStyle().isBold() && !styled.hideLootLocations(),
                "a text component in notes wasn't read as one: " + styled);
        for (String bad : List.of("[]", "{\"author\": 5}", "{\"hide_loot_locations\": \"yes\"}")) {
            try {
                StructureInfo.parse(JsonParser.parseString(bad));
                helper.fail("this should have been refused: " + bad);
                return;
            } catch (JsonParseException expected) {
            }
        }
        helper.succeed();
    }

    /** Players get previews of a structure that hides its loot without anything saying where the loot is. */
    public static void hiddenLootLeavesThePreview(GameTestHelper helper) {
        ResourceLocation id = Ids.parse("jungle_pyramid");
        CaptureResult raw = StructureCapture.capture(helper.getLevel().getServer(), id, CaptureTests.SEED);
        helper.assertTrue(raw.succeeded() && !raw.snapshot().containers().isEmpty(), "the jungle pyramid has no loot to hide: " + raw.error());
        CaptureResult sent = Captures.forPlayers(id, raw);
        helper.assertTrue(sent.snapshot().containers().isEmpty(), "the preview players get still has " + sent.snapshot().containers().size() + " containers");
        helper.assertTrue(sent.snapshot().blockCount() == raw.snapshot().blockCount(), "hiding the loot took blocks away");
        helper.assertTrue(Captures.forPlayers(Ids.parse("desert_pyramid"), raw) == raw, "a structure that doesn't hide its loot lost it");

        // The catalog tells the client, and survives the trip.
        List<StructureCatalog.Entry> decoded = CatalogCodecs.readCatalog(Blobs.fromBytes(helper.getLevel().registryAccess(),
                Blobs.toBytes(helper.getLevel().registryAccess(), buf -> CatalogCodecs.writeCatalog(buf, JesServer.visibleCatalog(helper.getLevel().getServer())))));
        StructureCatalog.Entry pyramid = decoded.stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
        helper.assertTrue(pyramid.info().hideLootLocations() && pyramid.info().notes() != null && "the game tests".equals(pyramid.info().author()),
                "the jungle pyramid's info didn't reach the client: " + pyramid.info());

        // Turning show_loot_locations off hides every structure's loot locations.
        ServerConfig.Settings before = ServerConfig.get();
        try {
            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 2, 2, false, ServerConfig.PackTools.level(4)));
            helper.assertTrue(Captures.hidesLootLocations(Ids.parse("desert_pyramid")), "show_loot_locations false didn't hide the desert pyramid's");
            helper.assertTrue(JesServer.visibleCatalog(helper.getLevel().getServer()).stream().allMatch(e -> e.info().hideLootLocations()),
                    "show_loot_locations false left some structures' loot locations showing");
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    //? if >=1.21 {
    /*// Trial spawners don't say what they drop either, when a structure hides its loot.
    public static void hiddenLootLeavesTrialSpawners(GameTestHelper helper) {
        CaptureResult raw = StructureCapture.capture(helper.getLevel().getServer(), Ids.parse("trial_chambers"), CaptureTests.SEED);
        helper.assertTrue(raw.succeeded(), "the trial chambers didn't capture: " + raw.error());
        Set<String> drops = new HashSet<>();
        raw.snapshot().blockEntities().forEach(tag -> drops.addAll(TrialSpawners.loot(tag)));
        helper.assertFalse(drops.isEmpty(), "the trial chambers' trial spawners drop nothing to hide");
        for (CompoundTag tag : raw.snapshot().withoutLoot().blockEntities()) {
            String text = tag.toString();
            helper.assertTrue(drops.stream().noneMatch(text::contains), "a trial spawner still says what it drops: " + text);
        }
        helper.succeed();
    }
    *///?}
}
