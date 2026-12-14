package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.EditDataTests.at;
import static com.finndog.justenoughstructures.gametest.EditDataTests.check;

import com.finndog.justenoughstructures.gametest.EditDataTests.Plot;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Using blocks in an edit plot doesn't change what's outside it, or what a save keeps. */
public final class EditUseTests {
    private EditUseTests() {
    }

    /**
     * A bed and a charged respawn anchor in an edit plot leave the player's respawn point where it was,
     * and neither explodes. /spawnpoint there still sets it.
     */
    public static void editBedsKeepTheRespawnPoint(GameTestHelper helper) {
        EditDataTests.play(helper, List.of(
                plot -> {
                    ServerPlayer player = plot.player();
                    BlockPos home = new BlockPos(1234, 70, -567);
                    setRespawn(player, home);
                    String before = respawn(player);
                    check(before.contains("1234") && before.contains("overworld"), "the respawn point couldn't be set in the overworld: " + before);
                    BlockPos bed = player.blockPosition().east();
                    BlockPos anchor = player.blockPosition().west();
                    List<String> moved = new ArrayList<>();
                    plot.command("setblock " + at(bed) + " minecraft:red_bed[part=foot,facing=east]");
                    plot.command("setblock " + at(bed.east()) + " minecraft:red_bed[part=head,facing=east]");
                    useEmptyHanded(plot, bed.east(), "minecraft:red_bed");
                    if (!respawn(player).equals(before)) {
                        moved.add("using a bed moved it to " + respawn(player));
                    }
                    player.stopSleepInBed(true, true);
                    setRespawn(player, home);
                    plot.command("setblock " + at(anchor) + " minecraft:respawn_anchor[charges=1]");
                    useEmptyHanded(plot, anchor, "minecraft:respawn_anchor");
                    if (!respawn(player).equals(before)) {
                        moved.add("using a respawn anchor moved it to " + respawn(player));
                    }
                    check(moved.isEmpty(), "the player's respawn point didn't stay: " + moved);
                    // Asked for by name, it's still set.
                    plot.server().getCommands().performPrefixedCommand(plot.server().createCommandSourceStack().withLevel(plot.level()).withEntity(player)
                            .withPosition(player.position()).withSuppressedOutput(), "spawnpoint");
                    check(respawn(player).contains("structure_edit"), "/spawnpoint in the plot left the respawn point at " + respawn(player));
                    return true;
                }), () -> { });
    }

    /** Uses the block with nothing in hand, and checks it's the block named before and after. */
    private static void useEmptyHanded(Plot plot, BlockPos pos, String block) {
        check(named(plot, pos).equals(block), "there's " + named(plot, pos) + " at " + at(pos) + ", not " + block);
        EditContainerTests.use(plot.player(), plot.level(), pos, ItemStack.EMPTY);
        check(named(plot, pos).equals(block), "using " + block + " left " + named(plot, pos));
    }

    private static String named(Plot plot, BlockPos pos) {
        return String.valueOf(BuiltInRegistries.BLOCK.getKey(plot.level().getBlockState(pos).getBlock()));
    }

    private static void setRespawn(ServerPlayer player, BlockPos pos) {
        //? if >=26.1 {
        /*player.setRespawnPosition(new ServerPlayer.RespawnConfig(net.minecraft.world.level.storage.LevelData.RespawnData.of(Level.OVERWORLD, pos, 0.0F, 0.0F), true), false);
        *///?} else {
        player.setRespawnPosition(Level.OVERWORLD, pos, 0.0F, true, false);
        //?}
    }

    private static String respawn(ServerPlayer player) {
        //? if >=26.1 {
        /*return String.valueOf(player.getRespawnConfig());
        *///?} else {
        return player.getRespawnDimension().location() + " " + player.getRespawnPosition();
        //?}
    }
}
