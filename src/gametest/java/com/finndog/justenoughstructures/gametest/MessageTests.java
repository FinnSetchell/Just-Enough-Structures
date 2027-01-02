package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.key;
import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.client.screen.StructureNames;
import com.finndog.justenoughstructures.loot.LootIndex;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.network.LootCodecs;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.server.CompassSearch;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.Locating;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The small messages the server sends, each a packet of its own. For each one: it's written as the
 * bytes this version of the protocol sends, set out here by hand, what's written reads back as it
 * was, and what the server really sends a player reads as what it meant.
 */
public final class MessageTests {
    private MessageTests() {
    }

    /**
     * Whether the build failed is one byte after how far it got, where older clients stop reading, so
     * they still read the progress and leave that byte. The items chest loot can give follow it,
     * compressed, where clients from before them stop. An older server sends nothing after how far
     * it got, or after whether it failed, which reads as not failed and no items.
     */
    public static void indexProgressReadsBack(GameTestHelper helper) {
        Set<ResourceLocation> items = Set.of(Ids.parse("diamond"), Ids.parse("emerald"), Ids.of("test", "relic"));
        for (Set<ResourceLocation> chestItems : List.of(Set.<ResourceLocation>of(), items)) {
            byte[] packed = chestItems.isEmpty() ? new byte[0] : Blobs.deflate(bytes(helper, buf -> {
                buf.writeVarInt(chestItems.size());
                new TreeSet<>(chestItems).forEach(buf::writeResourceLocation);
            }));
            for (boolean failed : new boolean[]{false, true}) {
              for (boolean firstComing : new boolean[]{false, true}) {
                Messages.IndexProgress progress = new Messages.IndexProgress(3, 898, failed, chestItems, firstComing);
                byte[] written = bytes(helper, buf -> Messages.writeIndexProgress(buf, progress));
                same(helper, written, bytes(helper, buf -> {
                    buf.writeVarInt(3);
                    buf.writeVarInt(898);
                    buf.writeBoolean(failed);
                    buf.writeByteArray(packed);
                    buf.writeBoolean(firstComing);
                }), "the loot index's progress");
                Messages.IndexProgress back = read(helper, written, Messages::readIndexProgress);
                helper.assertTrue(back.equals(progress), "sent " + progress + " but read " + back);
                // Read as an older client reads it: how far, out of how many, and no further.
                FriendlyByteBuf old = Blobs.fromBytes(helper.getLevel().registryAccess(), written);
                int done = old.readVarInt();
                int total = old.readVarInt();
                helper.assertTrue(done == 3 && total == 898 && old.readableBytes() == written.length - 3,
                        "read as a version from before failed builds reads it, " + progress + " was " + done + " of " + total + " with " + old.readableBytes() + " bytes after");
                // Read as a client from before the items: how far, out of how many, whether it failed, and no further.
                FriendlyByteBuf before = Blobs.fromBytes(helper.getLevel().registryAccess(), written);
                done = before.readVarInt();
                total = before.readVarInt();
                boolean said = before.isReadable() && before.readBoolean();
                helper.assertTrue(done == 3 && total == 898 && said == failed,
                        "read as a version from before the items reads it, " + progress + " was " + done + " of " + total + (said ? ", failed" : ""));
              }
            }
        }
        byte[] fromBefore = bytes(helper, buf -> {
            buf.writeVarInt(3);
            buf.writeVarInt(898);
        });
        Messages.IndexProgress back = read(helper, fromBefore, Messages::readIndexProgress);
        helper.assertTrue(back.equals(new Messages.IndexProgress(3, 898, false, Set.of())), "progress from a server before builds said they failed read as " + back);
        byte[] beforeItems = bytes(helper, buf -> {
            buf.writeVarInt(3);
            buf.writeVarInt(898);
            buf.writeBoolean(true);
        });
        back = read(helper, beforeItems, Messages::readIndexProgress);
        helper.assertTrue(back.equals(new Messages.IndexProgress(3, 898, true, Set.of())), "progress from a server before the items read as " + back);
        byte[] beforeFirst = bytes(helper, buf -> {
            buf.writeVarInt(3);
            buf.writeVarInt(898);
            buf.writeBoolean(false);
            buf.writeByteArray(new byte[0]);
        });
        back = read(helper, beforeFirst, Messages::readIndexProgress);
        helper.assertTrue(back.equals(new Messages.IndexProgress(3, 898, false, Set.of(), false)),
                "progress from a server before it said the first index was on its way read as " + back);

        ServerPlayer player = TestPlayers.mock(helper);
        byte[] sent = only(helper, sent(player, JesNetwork.INDEX_PROGRESS, () -> JesServer.sendIndexProgress(player, 41, 1200, true, items, false)), "index progress");
        Messages.IndexProgress told = read(helper, sent, Messages::readIndexProgress);
        helper.assertTrue(told.equals(new Messages.IndexProgress(41, 1200, true, items, false)), "the server's build failed 41 of 1200 through but it said " + told);
        helper.succeed();
    }

    /**
     * The loot index is sent as one message: the index, whether it's early, then the items each
     * structure places itself. Older clients stop reading after the early mark, so they still read the
     * index and the mark as before. An older server sends nothing after the mark, or after the index,
     * which reads as nothing placed.
     */
    public static void placedItemsComeAfterTheEarlyMark(GameTestHelper helper) {
        ResourceLocation city = Ids.parse("end_city");
        ResourceLocation table = Ids.parse("chests/end_city_treasure");
        ResourceLocation diamond = Ids.parse("diamond");
        ResourceLocation elytra = Ids.parse("elytra");
        LootIndex index = new LootIndex(Map.of(city, Set.of(table)), Map.of(table, Set.of(diamond)), Map.of(city, Set.of(elytra)));
        for (boolean early : new boolean[]{false, true}) {
            byte[] written = bytes(helper, buf -> {
                LootCodecs.writeIndex(buf, index);
                LootCodecs.writeIndexEarly(buf, early);
                LootCodecs.writeIndexPlaced(buf, index.placedByStructure());
            });
            same(helper, written, bytes(helper, buf -> {
                // Each structure's tables, each table's items, the early mark, each structure's placed items.
                buf.writeVarInt(1);
                buf.writeResourceLocation(city);
                buf.writeVarInt(1);
                buf.writeResourceLocation(table);
                buf.writeVarInt(1);
                buf.writeResourceLocation(table);
                buf.writeVarInt(1);
                buf.writeResourceLocation(diamond);
                buf.writeBoolean(early);
                buf.writeVarInt(1);
                buf.writeResourceLocation(city);
                buf.writeVarInt(1);
                buf.writeResourceLocation(elytra);
            }), "the loot index with what structures place");
            LootIndex back = read(helper, written, buf -> {
                LootIndex read = LootCodecs.readIndex(buf);
                helper.assertTrue(LootCodecs.readIndexEarly(buf) == early, "an index sent as " + (early ? "early" : "finished") + " read as the other");
                return new LootIndex(read.tablesByStructure(), read.itemsByTable(), LootCodecs.readIndexPlaced(buf));
            });
            helper.assertTrue(back.equals(index), "sent " + index + " but read " + back);
            // Read as a client from before the placed items: the index and the early mark, and no further.
            FriendlyByteBuf old = Blobs.fromBytes(helper.getLevel().registryAccess(), written);
            LootIndex oldRead = LootCodecs.readIndex(old);
            boolean oldEarly = LootCodecs.readIndexEarly(old);
            helper.assertTrue(oldRead.equals(new LootIndex(index.tablesByStructure(), index.itemsByTable())) && oldEarly == early,
                    "read as a version from before the placed items reads it, " + index + " was " + oldRead + (oldEarly ? ", early" : ""));
        }
        // An older server sends the index and the early mark, and one older still only the index.
        for (boolean marked : new boolean[]{true, false}) {
            LootIndex back = read(helper, bytes(helper, buf -> {
                LootCodecs.writeIndex(buf, index);
                if (marked) {
                    LootCodecs.writeIndexEarly(buf, true);
                }
            }), buf -> {
                LootIndex read = LootCodecs.readIndex(buf);
                LootCodecs.readIndexEarly(buf);
                return new LootIndex(read.tablesByStructure(), read.itemsByTable(), LootCodecs.readIndexPlaced(buf));
            });
            helper.assertTrue(back.placedByStructure().isEmpty(), "an index from a server before the placed items read as placing " + back.placedByStructure());
        }
        helper.succeed();
    }

    public static void browserSettingsReadBack(GameTestHelper helper) {
        // The two levels, a byte for each switch, in the order the record has them, then the features.
        for (int on = 0; on < 4; on++) {
            Messages.BrowserSettings settings = new Messages.BrowserSettings(1, 3, on == 0, on == 1, on == 2, on == 3, on);
            byte[] written = bytes(helper, buf -> Messages.writeBrowserSettings(buf, settings));
            byte[] pinned = {1, 3, 0, 0, 0, 0, (byte) on};
            pinned[2 + on] = 1;
            same(helper, written, pinned, "the browser's settings");
            Messages.BrowserSettings back = read(helper, written, Messages::readBrowserSettings);
            helper.assertTrue(back.equals(settings), "sent " + settings + " but read " + back);
        }
        // A server from before the features leaves them off the end, and has none of them.
        Messages.BrowserSettings older = read(helper, new byte[]{1, 3, 0, 1, 1, 0}, Messages::readBrowserSettings);
        helper.assertTrue(older.equals(new Messages.BrowserSettings(1, 3, false, true, true, false, 0)), "an older server's settings read as " + older);

        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings before = ServerConfig.get();
        CompassSearch compass = Locating.compassSearch();
        try {
            // Anyone can locate and operators teleport, there's a compass to search with, and Pack tools is for operators.
            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 0, 3, true, ServerConfig.PackTools.level(4)));
            Locating.setCompassSearch((who, structure) -> Component.empty());
            Messages.BrowserSettings told = read(helper, only(helper, sent(player, JesNetwork.SETTINGS, () -> JesServer.onRequestCatalog(player)), "settings"),
                    Messages::readBrowserSettings);
            helper.assertTrue(told.equals(new Messages.BrowserSettings(0, 3, false, true, false, false, JesNetwork.FEATURE_FILE_EDITOR)), "a player who can't use Pack tools, with a compass, was told " + told);

            // No compass, and Pack tools for everyone.
            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 2, 4, true, ServerConfig.PackTools.level(0)));
            Locating.setCompassSearch(null);
            told = read(helper, only(helper, sent(player, JesNetwork.SETTINGS, () -> JesServer.onRequestCatalog(player)), "settings"), Messages::readBrowserSettings);
            helper.assertTrue(told.equals(new Messages.BrowserSettings(2, 4, false, false, true, false, JesNetwork.FEATURE_FILE_EDITOR)), "a player who can use Pack tools, with no compass, was told " + told);
        } finally {
            Locating.setCompassSearch(compass);
            ServerConfig.set(before);
            JesServer.left(player);
        }
        helper.succeed();
    }

    public static void overridesReadBack(GameTestHelper helper) {
        ResourceLocation igloo = Ids.parse("chests/igloo_chest");
        ResourceLocation tower = Ids.of("test", "chests/tower");
        ResourceLocation gone = Ids.of("test", "chests/gone");
        Map<ResourceLocation, LootOverrides.Status> statuses = new LinkedHashMap<>();
        statuses.put(igloo, LootOverrides.Status.ACTIVE);
        statuses.put(tower, LootOverrides.Status.ORIGINAL_CHANGED);
        statuses.put(gone, LootOverrides.Status.BROKEN);
        byte[] written = bytes(helper, buf -> Messages.writeOverrides(buf, statuses));
        // Each status is sent as its number, so the numbers are pinned here too: the enum's order must not change.
        same(helper, written, bytes(helper, buf -> {
            buf.writeVarInt(3);
            buf.writeResourceLocation(igloo);
            buf.writeVarInt(1);
            buf.writeResourceLocation(tower);
            buf.writeVarInt(2);
            buf.writeResourceLocation(gone);
            buf.writeVarInt(4);
        }), "the overridden tables");
        Map<ResourceLocation, LootOverrides.Status> back = read(helper, written, Messages::readOverrides);
        helper.assertTrue(back.equals(statuses), "sent " + statuses + " but read " + back);

        // A status only a newer version knows is skipped, and the rest still read.
        Map<ResourceLocation, LootOverrides.Status> known = read(helper, bytes(helper, buf -> {
            buf.writeVarInt(2);
            buf.writeResourceLocation(igloo);
            buf.writeVarInt(99);
            buf.writeResourceLocation(tower);
            buf.writeVarInt(1);
        }), Messages::readOverrides);
        helper.assertTrue(known.equals(Map.of(tower, LootOverrides.Status.ACTIVE)), "with one that isn't known, read " + known);

        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings before = ServerConfig.get();
        try {
            ServerConfig.set(packToolsFor(0));
            Map<ResourceLocation, LootOverrides.Status> there = LootOverrides.statuses(helper.getLevel().getServer().getResourceManager());
            Map<ResourceLocation, LootOverrides.Status> told = read(helper, only(helper, sent(player, JesNetwork.OVERRIDES, () -> PackToolsServer.onRequestOverrides(player)), "overrides"),
                    Messages::readOverrides);
            helper.assertTrue(told.equals(there), "the server has " + there + " but told a player who can use Pack tools " + told);

            ServerConfig.set(packToolsFor(4));
            told = read(helper, only(helper, sent(player, JesNetwork.OVERRIDES, () -> PackToolsServer.onRequestOverrides(player)), "overrides"), Messages::readOverrides);
            helper.assertTrue(told.isEmpty(), "a player who can't use Pack tools was told " + told);
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    public static void editRepliesReadBack(GameTestHelper helper) {
        ResourceLocation igloo = Ids.parse("chests/igloo_chest");
        Component saved = Component.translatable("screen.justenoughstructures.override.saved");
        LootOdds odds = new LootOdds(igloo, 2000, 12, List.of(
                new LootOdds.Row(new ItemStack(Items.DIAMOND), 40, 55, 1, 3, new TreeMap<>(Map.of("enchantment:minecraft:sharpness", 4)))));
        for (int with = 0; with < 4; with++) {
            Component message = (with & 1) != 0 ? saved : null;
            LootOdds given = (with & 2) != 0 ? odds : null;
            Messages.EditReply reply = new Messages.EditReply(7, message, given);
            byte[] written = bytes(helper, buf -> Messages.writeEditReply(buf, reply));
            same(helper, written, bytes(helper, buf -> {
                buf.writeVarInt(7);
                buf.writeBoolean(message != null);
                if (message != null) {
                    Codecs.writeComponent(buf, message);
                }
                buf.writeBoolean(given != null);
                if (given != null) {
                    LootCodecs.writeOdds(buf, given);
                }
            }), "an edit's reply");
            Messages.EditReply back = read(helper, written, Messages::readEditReply);
            helper.assertTrue(back.requestId() == 7 && (back.message() == null) == (message == null) && (back.odds() == null) == (given == null),
                    "sent " + reply + " but read " + back);
            if (message != null) {
                helper.assertTrue(key(back.message()).equals(key(saved)), "the message read back as " + back.message());
            }
            if (given != null) {
                LootOdds.Row row = back.odds().rows().size() == 1 ? back.odds().rows().get(0) : null;
                helper.assertTrue(back.odds().tableId().equals(igloo) && back.odds().rolls() == 2000 && back.odds().emptyRolls() == 12 && row != null
                                && row.example().is(Items.DIAMOND) && row.hits() == 40 && row.total() == 55 && row.min() == 1 && row.max() == 3
                                && row.variants().equals(Map.of("enchantment:minecraft:sharpness", 4)),
                        "the chances read back as " + back.odds());
            }
            same(helper, bytes(helper, buf -> Messages.writeEditReply(buf, back)), written, "an edit's reply, read and written again,");
        }

        // A player who can't use Pack tools is told so, in answer to the request they made.
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings before = ServerConfig.get();
        try {
            ServerConfig.set(packToolsFor(4));
            Messages.EditReply told = read(helper,
                    only(helper, sent(player, JesNetwork.EDIT_REPLY, () -> PackToolsServer.onTableAction(player, 9, igloo, JesNetwork.ACTION_KEEP)), "edit reply"),
                    Messages::readEditReply);
            helper.assertTrue(told.requestId() == 9 && key(told.message()).endsWith("override.no_permission") && told.odds() == null,
                    "a player who can't use Pack tools was answered with " + told);
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /**
     * Pack tools' requests that save something each answer the request they came with: turned down for
     * a player who can't use Pack tools, and for one who can, with how a change to a container or a
     * spawner went, or putting one back. Tools and a table are only sent to a player allowed them.
     */
    public static void packToolsRequestsAnswerThemselves(GameTestHelper helper) {
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings before = ServerConfig.get();
        ResourceLocation none = Ids.of("justenoughstructures", "no/such/template");
        ResourceLocation igloo = Ids.parse("chests/igloo_chest");
        try {
            ServerConfig.set(packToolsFor(4));
            answers(helper, player, 1, "override.no_permission", () -> PackToolsServer.onSaveRules(player, 1, before));
            answers(helper, player, 2, "override.no_permission", () -> PackToolsServer.onSaveStructure(player, 2, Ids.parse("igloo"), "", false));
            answers(helper, player, 3, "override.no_permission", () -> PackToolsServer.onSaveName(player, 3, Ids.parse("igloo"), "en_us", "Igloo"));
            answers(helper, player, 4, "override.no_permission", () -> PackToolsServer.onReload(player, 4));
            answers(helper, player, 5, "override.no_permission", () -> PackToolsServer.onContainerAction(player, 5, none, BlockPos.ZERO, igloo));
            answers(helper, player, 6, "override.no_permission", () -> PackToolsServer.onSpawnerAction(player, 6, none, BlockPos.ZERO, "minecraft:husk", null));
            helper.assertTrue(sent(player, JesNetwork.TRANSFER, () -> PackToolsServer.onRequestTools(player)).isEmpty(),
                    "a player who can't use Pack tools was sent its tools");

            ServerConfig.set(packToolsFor(0));
            answers(helper, player, 7, "no_template", () -> PackToolsServer.onContainerAction(player, 7, none, BlockPos.ZERO, igloo));
            answers(helper, player, 8, "container.none", () -> PackToolsServer.onContainerAction(player, 8, none, BlockPos.ZERO, null));
            answers(helper, player, 9, "no_template", () -> PackToolsServer.onSpawnerAction(player, 9, none, BlockPos.ZERO, "minecraft:husk", null));
            answers(helper, player, 10, "spawner.none", () -> PackToolsServer.onSpawnerAction(player, 10, none, BlockPos.ZERO, null, null));
            helper.assertTrue(!sent(player, JesNetwork.TRANSFER, () -> PackToolsServer.onRequestTools(player)).isEmpty(),
                    "a player who can use Pack tools wasn't sent its tools");
            helper.assertTrue(!sent(player, JesNetwork.TRANSFER, () -> PackToolsServer.onRequestTable(player, 11, igloo)).isEmpty(),
                    "a player who can use Pack tools wasn't sent the table they asked for");
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    private static void answers(GameTestHelper helper, ServerPlayer player, int requestId, String keyEnd, Runnable request) {
        Messages.EditReply told = read(helper, only(helper, sent(player, JesNetwork.EDIT_REPLY, request), "edit reply"), Messages::readEditReply);
        helper.assertTrue(told.requestId() == requestId && key(told.message()).endsWith(keyEnd) && told.odds() == null,
                "request " + requestId + " was answered with " + told.requestId() + " " + key(told.message()) + ", not " + keyEnd);
    }

    public static void locateRepliesReadBack(GameTestHelper helper) {
        Component found = Component.translatable("screen.justenoughstructures.locate_busy");
        Messages.LocateReply reply = new Messages.LocateReply(5, found);
        byte[] written = bytes(helper, buf -> Messages.writeLocateReply(buf, reply));
        same(helper, written, bytes(helper, buf -> {
            buf.writeVarInt(5);
            Codecs.writeComponent(buf, found);
        }), "a locate's reply");
        Messages.LocateReply back = read(helper, written, Messages::readLocateReply);
        helper.assertTrue(back.requestId() == 5 && key(back.reply()).equals(key(found)), "sent " + reply + " but read " + back);

        // A hidden structure can't be located, and the player is told so in answer to the request they made.
        ServerPlayer player = TestPlayers.mock(helper);
        ResourceLocation igloo = Ids.parse("igloo");
        ServerConfig.Settings before = ServerConfig.get();
        try {
            ServerConfig.set(new ServerConfig.Settings(Set.of(igloo), Set.of(), 0, 2, true, ServerConfig.PackTools.level(4)));
            Messages.LocateReply told = read(helper, only(helper, sent(player, JesNetwork.LOCATE, () -> Locating.onRequestLocate(player, 11, igloo, false)), "locate"),
                    Messages::readLocateReply);
            helper.assertTrue(told.requestId() == 11 && key(told.reply()).endsWith("locate_hidden"), "locating a hidden structure was answered with " + told);
        } finally {
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /**
     * A player below operator level who can locate waits between locates, and is told so in answer to
     * the request; once made an operator they don't wait.
     */
    public static void locatesWaitBelowOperatorLevel(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        ServerPlayer player = TestPlayers.mock(helper);
        ResourceLocation igloo = Ids.parse("igloo");
        ServerConfig.Settings before = ServerConfig.get();
        Locating.forgetLocateTimes();
        try {
            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 0, 2, true, ServerConfig.PackTools.level(4)));
            Messages.LocateReply first = locate(helper, player, 21, igloo);
            helper.assertFalse(key(first.reply()).endsWith("locate_cooldown"), "the first locate had to wait: " + first);
            Messages.LocateReply second = locate(helper, player, 22, igloo);
            helper.assertTrue(second.requestId() == 22 && key(second.reply()).endsWith("locate_cooldown"),
                    "a locate straight after another wasn't told to wait: " + second);
            setOperator(player, true);
            Messages.LocateReply operator = locate(helper, player, 23, igloo);
            helper.assertFalse(key(operator.reply()).endsWith("locate_cooldown"), "an operator had to wait: " + operator);
        } finally {
            setOperator(player, false);
            ServerConfig.set(before);
            Locating.forgetLocateTimes();
        }
        helper.succeed();
    }

    /** A player's wait between locates is forgotten once it's over, so players who have left aren't kept for ever. */
    public static void locateWaitsAreForgottenOnceOver(GameTestHelper helper) {
        ServerPlayer first = TestPlayers.mock(helper);
        ServerPlayer second = TestPlayers.mock(helper);
        ResourceLocation igloo = Ids.parse("igloo");
        ServerConfig.Settings before = ServerConfig.get();
        try {
            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 0, 2, true, ServerConfig.PackTools.level(4)));
            locate(helper, first, 41, igloo);
            helper.assertTrue(Locating.keepsLocateWait(first), "a locate didn't start the player's wait");
            // As if the first player had located 11 s ago, and the wait of 10 s were over.
            Locating.backdateLocateWait(first, 11_000);
            locate(helper, second, 42, igloo);
            helper.assertFalse(Locating.keepsLocateWait(first), "a player's wait was kept after it was over");
        } finally {
            ServerConfig.set(before);
            Locating.forgetLocateTimes();
        }
        helper.succeed();
    }

    /**
     * The wait between locates is newer than JES 1.2.0, whose players can join a server with this
     * version. Their lang file has no line for it, so the reply brings its English text along, and
     * reads as that rather than as its key.
     */
    public static void locateWaitReadsWithoutItsLangLine(GameTestHelper helper) {
        String line = "screen.justenoughstructures.locate_cooldown";
        ServerPlayer player = TestPlayers.mock(helper);
        ResourceLocation igloo = Ids.parse("igloo");
        ServerConfig.Settings before = ServerConfig.get();
        Language language = Language.getInstance();
        Locating.forgetLocateTimes();
        try {
            ServerConfig.set(new ServerConfig.Settings(Set.of(), Set.of(), 0, 2, true, ServerConfig.PackTools.level(4)));
            locate(helper, player, 31, igloo);
            Messages.LocateReply waiting = locate(helper, player, 32, igloo);
            helper.assertTrue(key(waiting.reply()).equals(line), "a locate straight after another wasn't told to wait: " + waiting);
            Object[] args = Arrays.stream(((TranslatableContents) waiting.reply().getContents()).getArgs())
                    .map(arg -> arg instanceof Component text ? text.getString() : arg).toArray();
            String english = String.format(Locale.ROOT, ChanceTextTests.english(line), args);
            // As a game with JES 1.2.0 shows it: the same lines, but none for the wait.
            Language.inject(without(language, line));
            String shown = waiting.reply().getString();
            Language.inject(language);
            helper.assertTrue(shown.equals(english), "a game without the line for it shows the wait as \"" + shown + "\", not \"" + english + "\"");
        } finally {
            Language.inject(language);
            ServerConfig.set(before);
            Locating.forgetLocateTimes();
        }
        helper.succeed();
    }

    /** The game's lines, but none for {@code missing}. */
    private static Language without(Language language, String missing) {
        return new Language() {
            @Override
            public String getOrDefault(String key, String fallback) {
                return key.equals(missing) ? fallback : language.getOrDefault(key, fallback);
            }

            @Override
            public boolean has(String key) {
                return !key.equals(missing) && language.has(key);
            }

            @Override
            public boolean isDefaultRightToLeft() {
                return language.isDefaultRightToLeft();
            }

            @Override
            public FormattedCharSequence getVisualOrder(FormattedText text) {
                return language.getVisualOrder(text);
            }
        };
    }

    /** Item search knows an item by its name in the game's language now, not the one it was first looked up in. */
    public static void itemSearchFollowsTheLanguage(GameTestHelper helper) {
        Language language = Language.getInstance();
        ResourceLocation diamond = Ids.parse("diamond");
        try {
            StructureNames.searchName(diamond);
            Language.inject(renaming(language, "item.minecraft.diamond", "Zafiro"));
            String name = StructureNames.searchName(diamond);
            helper.assertTrue(name.equals("zafiro"), "item search still knows the diamond as \"" + name + "\" after the language changed");
        } finally {
            Language.inject(language);
        }
        helper.succeed();
    }

    /** The game's lines, with {@code key} reading {@code name}. */
    private static Language renaming(Language language, String key, String name) {
        return new Language() {
            @Override
            public String getOrDefault(String line, String fallback) {
                return line.equals(key) ? name : language.getOrDefault(line, fallback);
            }

            @Override
            public boolean has(String line) {
                return line.equals(key) || language.has(line);
            }

            @Override
            public boolean isDefaultRightToLeft() {
                return language.isDefaultRightToLeft();
            }

            @Override
            public FormattedCharSequence getVisualOrder(FormattedText text) {
                return language.getVisualOrder(text);
            }
        };
    }

    /**
     * Makes the player an operator at level 4, or not. The op command is only on dedicated servers, and
     * gives the server's operator level, which on the test server is too low to count.
     */
    private static void setOperator(ServerPlayer player, boolean on) {
        var players = com.finndog.justenoughstructures.Players.level(player).getServer().getPlayerList();
        //? if >=1.21.11 {
        /*var who = new net.minecraft.server.players.NameAndId(player.getGameProfile());
        if (on) {
            players.op(who, java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER), java.util.Optional.empty());
        } else {
            players.deop(who);
        }
        *///?} else {
        if (on) {
            players.getOps().add(new net.minecraft.server.players.ServerOpListEntry(player.getGameProfile(), 4, false));
            players.sendPlayerPermissionLevel(player);
        } else {
            players.deop(player.getGameProfile());
        }
        //?}
    }

    /** A locate asked for the way the browser asks for one, and the server's answer to it. */
    private static Messages.LocateReply locate(GameTestHelper helper, ServerPlayer player, int requestId, ResourceLocation id) {
        var server = helper.getLevel().getServer();
        return read(helper, only(helper, sent(player, JesNetwork.LOCATE, () -> Locating.queueLocate(server, player, requestId, id, false)), "locate"),
                Messages::readLocateReply);
    }

    public static void openBrowserReadsBack(GameTestHelper helper) {
        ResourceLocation igloo = Ids.parse("igloo");
        byte[] onOne = bytes(helper, buf -> Messages.writeOpenBrowser(buf, igloo));
        same(helper, onOne, bytes(helper, buf -> {
            buf.writeBoolean(true);
            buf.writeResourceLocation(igloo);
        }), "opening the browser on a structure");
        helper.assertTrue(igloo.equals(read(helper, onOne, Messages::readOpenBrowser)), "the igloo didn't read back");

        byte[] asLeft = bytes(helper, buf -> Messages.writeOpenBrowser(buf, null));
        same(helper, asLeft, new byte[]{0}, "opening the browser as it was left");
        helper.assertTrue(read(helper, asLeft, Messages::readOpenBrowser) == null, "opening the browser on nothing read back as a structure");
        helper.succeed();
    }

    // ------------------------------------------------------------------ helpers

    private static byte[] bytes(GameTestHelper helper, Consumer<FriendlyByteBuf> writer) {
        return Blobs.toBytes(helper.getLevel().registryAccess(), writer);
    }

    /** Reads a whole message, which has to use up every byte of it. */
    private static <T> T read(GameTestHelper helper, byte[] message, Function<FriendlyByteBuf, T> reader) {
        FriendlyByteBuf buf = Blobs.fromBytes(helper.getLevel().registryAccess(), message);
        T value = reader.apply(buf);
        helper.assertTrue(!buf.isReadable(), buf.readableBytes() + " bytes of a message were left unread");
        return value;
    }

    private static void same(GameTestHelper helper, byte[] written, byte[] expected, String what) {
        helper.assertTrue(Arrays.equals(written, expected), what + " was written as " + hex(written) + ", not " + hex(expected)
                + ". If that's meant, JesNetwork.PROTOCOL has to go up");
    }

    private static String hex(byte[] bytes) {
        String all = HexFormat.of().formatHex(bytes);
        return all.length() > 160 ? all.substring(0, 160) + "..." : all;
    }

    /** Every message the server sends {@code player} on {@code channel} while {@code action} runs. Anyone else's go on as usual. */
    static List<byte[]> sent(ServerPlayer player, ResourceLocation channel, Runnable action) {
        List<byte[]> messages = new ArrayList<>();
        JesNetwork.ServerSender before = JesNetwork.serverSender();
        JesNetwork.setServerSender((target, to, buf) -> {
            if (target != player) {
                before.send(target, to, buf);
            } else if (to.equals(channel)) {
                messages.add(Blobs.bytes(buf));
            }
        });
        try {
            action.run();
        } finally {
            JesNetwork.setServerSender(before);
        }
        return messages;
    }

    static byte[] only(GameTestHelper helper, List<byte[]> messages, String what) {
        helper.assertTrue(messages.size() == 1, "the server sent " + messages.size() + " " + what + " messages, not one");
        return messages.get(0);
    }
}
