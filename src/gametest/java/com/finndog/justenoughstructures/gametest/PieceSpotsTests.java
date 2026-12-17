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
import com.finndog.justenoughstructures.server.PieceSpots;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        PieceSpots.Spots spots = PieceSpots.read(server, pieces);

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
        helper.succeed();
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
        List<PieceSpots.Spots> replies = new ArrayList<>();
        List<Integer> requests = new ArrayList<>();
        JesNetwork.ServerSender before = JesNetwork.serverSender();
        JesNetwork.setServerSender((target, to, buf) -> {
            if (target != player) {
                before.send(target, to, buf);
            } else if (to.equals(JesNetwork.TRANSFER)) {
                Blobs.Part part = Blobs.Part.read(buf);
                if (part.kind() == JesNetwork.KIND_SPOTS && part.count() == 1) {
                    requests.add(part.requestId());
                    replies.add(PackToolsCodecs.readSpots(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(part.data()))));
                }
            }
        });
        // As Pack tools' message reads, from a user, then from someone who can't use Pack tools.
        ServerConfig.set(packToolsFor(0));
        byte[] asked = Blobs.toBytes(server.registryAccess(), new Requests.Spots(61)::write);
        ServerPackets.handlers().get(JesNetwork.TOOLS_ACTION).handle(server, player, Blobs.fromBytes(server.registryAccess(), asked));
        boolean[] second = {false};
        helper.succeedWhen(() -> {
            if (replies.size() == 1 && !second[0]) {
                second[0] = true;
                ServerConfig.set(packToolsFor(4));
                ServerPackets.handlers().get(JesNetwork.TOOLS_ACTION).handle(server, player,
                        Blobs.fromBytes(server.registryAccess(), Blobs.toBytes(server.registryAccess(), new Requests.Spots(62)::write)));
            }
            helper.assertTrue(replies.size() == 2, "the server has answered " + replies.size() + " of the two requests for spots");
            JesNetwork.setServerSender(before);
            ServerConfig.set(settings);
            helper.assertTrue(requests.equals(List.of(61, 62)), "the spots were answered for the requests " + requests);
            PieceSpots.Spots user = replies.get(0);
            helper.assertTrue(user.ready() == (known != null), "a Pack tools user was told the spots are " + (user.ready() ? "" : "not ")
                    + "ready, with the scan " + (known == null ? "not there" : "there"));
            if (known != null) {
                helper.assertTrue(known.keySet().containsAll(user.structures().keySet()), "spots were sent for structures the scan doesn't know");
            }
            PieceSpots.Spots refused = replies.get(1);
            helper.assertTrue(refused.ready() && refused.structures().isEmpty() && refused.pieces().isEmpty(),
                    "someone who can't use Pack tools was sent spots: " + refused.structures().keySet());
        });
    }
}
