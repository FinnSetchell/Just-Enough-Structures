package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.loot.StructureScanner;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.network.Requests;
import com.finndog.justenoughstructures.network.ServerPackets;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.finndog.justenoughstructures.server.PackToolsServer;
import com.finndog.justenoughstructures.server.PieceSpots;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The containers and spawners in every structure's pieces, which Pack tools lists under Not edited
 * while searching: read from the pieces on the server, and sent to Pack tools users.
 */
public final class PieceSpotsTests {
    private static final ResourceLocation BASTION = Ids.parse("bastion_remnant");
    private static final ResourceLocation CHAMBERS = Ids.parse("trial_chambers");

    private PieceSpotsTests() {
    }

    /**
     * The bastion's pieces hold its magma cube spawner and chests with its loot tables, and from 1.21
     * the trial chambers' hold a trial spawner in each of the fourteen spawner rooms and vaults with
     * their reward tables. A piece that can't be read has none. They come through the message as sent.
     */
    public static void spotsAreReadFromThePieces(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        List<ResourceLocation> ids = TrialSpawners.exist() ? List.of(BASTION, CHAMBERS) : List.of(BASTION);
        StructureScan scan = StructureScanner.scan(server, ids, done -> {
        }, () -> false, new AtomicInteger());
        helper.assertTrue(scan != null, "the scan was cancelled");
        Map<ResourceLocation, Set<ResourceLocation>> pieces = new java.util.TreeMap<>(scan.templates());
        pieces.put(Ids.of("justenoughstructures_gametest", "nothing_here"), Set.of(Ids.of("justenoughstructures_gametest", "no/such/piece")));
        CompletableFuture<PieceSpots.Spots> reading = PieceSpots.read(server, pieces);
        helper.succeedWhen(() -> {
            helper.assertTrue(reading.isDone(), "the pieces are still being read");
            PieceSpots.Spots spots = reading.join();
            helper.assertTrue(spots.ready(), "the spots read say they aren't ready");
            helper.assertTrue(!spots.structures().containsKey(Ids.of("justenoughstructures_gametest", "nothing_here")),
                    "a structure whose only piece can't be read has spots: " + spots.structures().get(Ids.of("justenoughstructures_gametest", "nothing_here")));
            for (Map.Entry<ResourceLocation, List<ResourceLocation>> structure : spots.structures().entrySet()) {
                for (ResourceLocation piece : structure.getValue()) {
                    helper.assertTrue(!spots.pieces().getOrDefault(piece, List.of()).isEmpty(), structure.getKey() + " lists " + piece + ", which has no spots");
                }
            }
            List<PieceSpots.Spot> bastion = in(spots, BASTION);
            helper.assertTrue(bastion.stream().anyMatch(spot -> spot.spawner() && spot.what().equals("minecraft:magma_cube")),
                    "the bastion's pieces have no magma cube spawner: " + bastion);
            helper.assertTrue(bastion.stream().anyMatch(spot -> !spot.spawner() && spot.what().startsWith("minecraft:chests/bastion_")),
                    "the bastion's pieces have no chest with a bastion loot table: " + bastion);
            if (TrialSpawners.exist()) {
                List<PieceSpots.Spot> chambers = in(spots, CHAMBERS);
                long trial = chambers.stream().filter(spot -> spot.spawner() && TrialSpawners.isBlock(spot.block())).count();
                helper.assertTrue(trial >= 14, "the trial chambers' pieces have " + trial + " trial spawners, not one in each of the fourteen rooms at least");
                helper.assertTrue(chambers.stream().anyMatch(spot -> !spot.spawner() && spot.what().contains("trial_chambers/reward")),
                        "the trial chambers' pieces have no vault with a reward table");
            }

            FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
            PackToolsCodecs.writeSpots(buf, spots);
            PieceSpots.Spots read = PackToolsCodecs.readSpots(buf);
            helper.assertTrue(read.equals(spots), "the spots came through the message changed");
        });
    }

    /** Every spot in the pieces of one structure. */
    private static List<PieceSpots.Spot> in(PieceSpots.Spots spots, ResourceLocation structure) {
        List<PieceSpots.Spot> out = new ArrayList<>();
        for (ResourceLocation piece : spots.structures().getOrDefault(structure, List.of())) {
            out.addAll(spots.pieces().get(piece));
        }
        return out;
    }

    /**
     * Pack tools' message asking for the spots is answered: to a Pack tools user with every structure's
     * as the loot index's scan knows them, or that the index isn't ready; to anyone else with none.
     */
    public static void spotsAreSentToPackToolsUsers(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = TestPlayers.mock(helper);
        ServerConfig.Settings settings = ServerConfig.get();
        Map<ResourceLocation, Set<ResourceLocation>> known = LootIndexStore.piecesByStructure();
        Map<Integer, PieceSpots.Spots> replies = new ConcurrentHashMap<>();
        JesNetwork.ServerSender before = JesNetwork.serverSender();
        JesNetwork.setServerSender((target, to, buf) -> {
            if (target != player) {
                before.send(target, to, buf);
            } else if (to.equals(JesNetwork.TRANSFER)) {
                Blobs.Part part = Blobs.Part.read(buf);
                if (part.kind() == JesNetwork.KIND_SPOTS && part.count() == 1) {
                    replies.put(part.requestId(), PackToolsCodecs.readSpots(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(part.data()))));
                }
            }
        });
        // Someone who can't use Pack tools, as the server's settings are, sends the message as it comes.
        byte[] asked = Blobs.toBytes(server.registryAccess(), new Requests.Spots(62)::write);
        ServerPackets.handlers().get(JesNetwork.TOOLS_ACTION).handle(server, player, Blobs.fromBytes(server.registryAccess(), asked));
        // A Pack tools user, and one before there's a scan. Those are handed the request straight, so
        // the setting and the scan are put back before any other test runs.
        asUser(settings, () -> PackToolsServer.onRequestSpots(player, 61));
        asUser(settings, () -> withoutScan(() -> PackToolsServer.onRequestSpots(player, 63)));
        boolean[] again = {false};
        boolean[] sameScan = {false};
        helper.succeedWhen(() -> {
            if (replies.containsKey(61) && !again[0]) {
                // Asked again: answered with what was read, unless an index build an earlier test left going has
                // finished since, as the spots are read again from its scan.
                again[0] = true;
                sameScan[0] = java.util.Objects.equals(known, LootIndexStore.piecesByStructure());
                asUser(settings, () -> PackToolsServer.onRequestSpots(player, 64));
            }
            helper.assertTrue(replies.keySet().equals(Set.of(61, 62, 63, 64)), "the spots were answered for the requests " + replies.keySet());
            JesNetwork.setServerSender(before);
            PieceSpots.Spots user = replies.get(61);
            helper.assertTrue(user.ready() == (known != null), "a Pack tools user was told the spots are " + (user.ready() ? "" : "not ")
                    + "ready, with the scan " + (known == null ? "not there" : "there"));
            if (known != null) {
                helper.assertTrue(!user.pieces().isEmpty(), "a Pack tools user was sent no spots");
                helper.assertTrue(known.keySet().containsAll(user.structures().keySet()), "spots were sent for structures the scan doesn't know");
            }
            helper.assertTrue(!sameScan[0] || replies.get(64).equals(user), "asking again brought different spots");
            PieceSpots.Spots refused = replies.get(62);
            helper.assertTrue(refused.ready() && refused.structures().isEmpty() && refused.pieces().isEmpty(),
                    "someone who can't use Pack tools was sent spots: " + refused.structures().keySet());
            PieceSpots.Spots early = replies.get(63);
            helper.assertTrue(!early.ready() && early.pieces().isEmpty(), "with no scan yet, the spots weren't sent as not ready");
        });
    }

    /** Runs {@code action} with everyone let into Pack tools, then puts {@code settings} back. */
    private static void asUser(ServerConfig.Settings settings, Runnable action) {
        ServerConfig.set(packToolsFor(0));
        try {
            action.run();
        } finally {
            ServerConfig.set(settings);
        }
    }

    /** Runs {@code action} with the loot index store knowing no scan, then puts its scans back. */
    private static void withoutScan(Runnable action) {
        try {
            Field scan = LootIndexStore.class.getDeclaredField("scan");
            Field last = LootIndexStore.class.getDeclaredField("lastScan");
            scan.setAccessible(true);
            last.setAccessible(true);
            Object kept = scan.get(null);
            Object keptLast = last.get(null);
            scan.set(null, null);
            last.set(null, null);
            try {
                action.run();
            } finally {
                scan.set(null, kept);
                last.set(null, keptLast);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("the loot index store has no scan fields to clear", e);
        }
    }
}
