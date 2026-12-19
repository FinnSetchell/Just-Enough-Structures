package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.EditDataTests.at;
import static com.finndog.justenoughstructures.gametest.EditDataTests.check;

import com.finndog.justenoughstructures.gametest.EditDataTests.Plot;
import com.finndog.justenoughstructures.gametest.EditDataTests.Target;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.mixin.StructureTemplateManagerAccessor;
import com.finndog.justenoughstructures.server.EditContainers;
import com.finndog.justenoughstructures.server.EditCopies;
import com.finndog.justenoughstructures.server.EditSessions;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.TripWireHookBlock;
import net.minecraft.world.level.block.entity.SculkShriekerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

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

    /** A block that switches itself on: how its state says so, whether it goes off again, and what sets it off, if it needs anything. */
    private record Switch(Block block, String on, boolean goesOff, BiConsumer<Plot, BlockPos> use) {
        boolean isOn(BlockState state) {
            return state.is(block) && state.toString().contains(on) && !state.toString().contains("power=0");
        }
    }

    private static List<Switch> switches() {
        List<Switch> switches = new ArrayList<>(List.of(
                new Switch(Blocks.STONE_BUTTON, "powered=true", true, (plot, pos) -> EditContainerTests.use(plot.player(), plot.level(), pos, ItemStack.EMPTY)),
                new Switch(Blocks.OAK_PRESSURE_PLATE, "powered=true", true, (plot, pos) -> plot.command("summon item " + middle(pos) + ITEM)),
                new Switch(Blocks.TRIPWIRE, "powered=true", true, (plot, pos) -> plot.command("summon item " + middle(pos) + ITEM)),
                new Switch(Blocks.DETECTOR_RAIL, "powered=true", true, (plot, pos) -> plot.command("summon minecart " + middle(pos))),
                new Switch(Blocks.LECTERN, "powered=true", true, (plot, pos) -> LecternBlock.signalPageChange(plot.level(), pos, plot.level().getBlockState(pos))),
                new Switch(Blocks.TARGET, "power=15", true, (plot, pos) -> {
                    plot.command("summon arrow " + middle(pos));
                    BlockState state = plot.level().getBlockState(pos);
                    state.onProjectileHit(plot.level(), state, new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false),
                            plot.level().getEntitiesOfClass(Projectile.class, new AABB(pos)).get(0));
                }),
                new Switch(Blocks.SCULK_SENSOR, "sculk_sensor_phase=active", true, (plot, pos) -> plot.level().gameEvent(plot.player(), GameEvent.BLOCK_PLACE, pos.above(2))),
                new Switch(Blocks.SCULK_SHRIEKER, "shrieking=true", false,
                        (plot, pos) -> ((SculkShriekerBlockEntity) plot.level().getBlockEntity(pos)).tryShriek(plot.level(), plot.player())),
                // As the wire between two hooks does.
                new Switch(Blocks.TRIPWIRE_HOOK, "powered=true", false,
                        (plot, pos) -> plot.level().setBlock(pos, plot.level().getBlockState(pos).setValue(TripWireHookBlock.POWERED, true), EditDataTests.FLAGS)),
                // Goes by the light, so it switches on by itself; turned over where it's dark.
                new Switch(Blocks.DAYLIGHT_DETECTOR, "power=", false, (plot, pos) -> { })));
        //? if >=1.21 {
        /*switches.add(new Switch(Blocks.VAULT, "vault_state=active", false, (plot, pos) -> plot.player().teleportTo(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5)));
        // It waits for players as soon as it has a mob to spawn, which it's given before it's saved.
        switches.add(new Switch(Blocks.TRIAL_SPAWNER, "trial_spawner_state=waiting_for_players", false, (plot, pos) -> { }));
        *///?}
        return switches;
    }

    /** An item that stays where it's put. */
    private static final String ITEM = " {Item:{id:\"minecraft:stone\",Count:1b},PickupDelay:32767,NoGravity:1b}";
    /** Longer than any of the blocks takes to switch on, or off again. */
    private static final int SWITCH_TICKS = 100;

    /** Spots with only air and full blocks beside them, and none beside another, so what's put in one changes nothing around it. */
    private static List<Target> apart(Plot plot, int count) {
        List<Target> apart = new ArrayList<>();
        List<BlockPos> taken = new ArrayList<>();
        for (Map.Entry<Target, List<BlockPos>> spot : EditDataTests.found(plot, owned -> EditDataTests.isSolid(plot, owned)).entrySet()) {
            BlockPos pos = spot.getValue().get(0);
            boolean plain = spot.getValue().size() > 1;
            for (Direction side : Direction.values()) {
                BlockState beside = plot.level().getBlockState(pos.relative(side));
                plain &= beside.isAir() || beside.isCollisionShapeFullBlock(plot.level(), pos.relative(side)) && !beside.hasBlockEntity();
            }
            if (plain && taken.stream().allMatch(other -> other.distManhattan(pos) > 2)) {
                apart.add(spot.getKey());
                taken.add(pos);
            }
        }
        check(apart.size() >= count, "the outpost has only " + apart.size() + " spots away from others");
        return apart.subList(0, count);
    }

    /**
     * A block that switches itself on, as a pressed button, a sculk sensor that hears something or a
     * vault a player comes near, isn't changed by the pack maker: it doesn't count as unsaved, isn't
     * switched on in the other copies, and a new one saved while it's on is saved switched off. Those
     * that go off by themselves in the game do so here, and so does a lamp one of them lit.
     */
    public static void editBlocksSwitchedOnAreNotChanges(GameTestHelper helper) {
        List<Switch> switches = switches();
        List<Target> spots = new ArrayList<>();
        Set<Block> wereOn = new HashSet<>();
        Set<String> counted = new TreeSet<>();
        long[] since = {0};
        EditDataTests.play(helper, List.of(
                plot -> {
                    spots.addAll(apart(plot, switches.size() + 1));
                    for (int i = 0; i < switches.size(); i++) {
                        plot.level().setBlock(plot.first(spots.get(i)), switches.get(i).block().defaultBlockState(), EditDataTests.FLAGS);
                    }
                    return true;
                },
                plot -> {
                    for (int i = 0; i < switches.size(); i++) {
                        BlockPos pos = plot.first(spots.get(i));
                        if (switches.get(i).block() == Blocks.DAYLIGHT_DETECTOR && plot.level().getBrightness(LightLayer.SKY, pos) == 0) {
                            plot.level().setBlock(pos, Blocks.DAYLIGHT_DETECTOR.defaultBlockState().setValue(DaylightDetectorBlock.INVERTED, true), EditDataTests.FLAGS);
                        }
                        //? if >=1.21 {
                        /*if (switches.get(i).block() == Blocks.TRIAL_SPAWNER) {
                            EditContainerTests.use(plot.player(), plot.level(), pos, new ItemStack(Items.ZOMBIE_SPAWN_EGG));
                        }
                        *///?}
                    }
                    return true;
                },
                plot -> {
                    plot.save(switches.size(), "the new blocks");
                    for (int i = 0; i < switches.size(); i++) {
                        check(!switches.get(i).isOn(spots.get(i).patch().block()), "a new block was saved switched on: " + spots.get(i).patch().block());
                        switches.get(i).use().accept(plot, plot.first(spots.get(i)));
                    }
                    // Some are only on for two ticks.
                    look(plot, switches, spots, wereOn, counted);
                    since[0] = plot.level().getGameTime();
                    return true;
                },
                plot -> {
                    look(plot, switches, spots, wereOn, counted);
                    if (wereOn.size() < switches.size() && plot.level().getGameTime() - since[0] < SWITCH_TICKS) {
                        return false;
                    }
                    check(counted.isEmpty(), "blocks switched on count as changed: " + counted);
                    check(wereOn.size() == switches.size(), "only these were ever on: " + wereOn);
                    check(plot.unsaved() == 0, "blocks switched on count as " + plot.unsaved() + " unsaved");
                    plot.save(0, "a save with blocks switched on");
                    for (Target spot : spots.subList(0, switches.size())) {
                        plot.level().getEntitiesOfClass(Entity.class, new AABB(plot.first(spot)).inflate(1), entity -> !(entity instanceof Player)).forEach(Entity::discard);
                    }
                    since[0] = plot.level().getGameTime();
                    return true;
                },
                plot -> {
                    List<BlockState> stillOn = new ArrayList<>();
                    for (int i = 0; i < switches.size(); i++) {
                        BlockState state = plot.level().getBlockState(plot.first(spots.get(i)));
                        if (switches.get(i).goesOff() && switches.get(i).isOn(state)) {
                            stillOn.add(state);
                        }
                    }
                    if (!stillOn.isEmpty() && plot.level().getGameTime() - since[0] < SWITCH_TICKS) {
                        return false;
                    }
                    check(stillOn.isEmpty(), "still on: " + stillOn);
                    // A new button with a lamp under it, saved while it's pressed.
                    BlockPos button = plot.first(spots.get(switches.size()));
                    plot.level().setBlock(button.below(), Blocks.REDSTONE_LAMP.defaultBlockState(), EditDataTests.FLAGS);
                    plot.level().setBlock(button, Blocks.OAK_BUTTON.defaultBlockState(), EditDataTests.FLAGS);
                    EditContainerTests.use(plot.player(), plot.level(), button, ItemStack.EMPTY);
                    check(plot.level().getBlockState(button).toString().contains("powered=true"), "the new button isn't pressed: " + plot.level().getBlockState(button));
                    check(plot.level().getBlockState(button.below()).toString().contains("lit=true"), "the lamp under the pressed button isn't lit");
                    check(EditSessions.save(plot.player()).done(), "saving was refused");
                    String kept = String.valueOf(spots.get(switches.size()).patch().block());
                    check(kept.contains("oak_button") && kept.contains("powered=false"), "a button saved while it's pressed is kept as " + kept);
                    since[0] = plot.level().getGameTime();
                    return true;
                },
                plot -> {
                    BlockPos lamp = plot.first(spots.get(switches.size())).below();
                    if (plot.level().getBlockState(lamp).toString().contains("lit=true") && plot.level().getGameTime() - since[0] < SWITCH_TICKS) {
                        return false;
                    }
                    check(plot.level().getBlockState(lamp).toString().contains("lit=false"), "the lamp is still lit after the button went off: " + plot.level().getBlockState(lamp.above()));
                    return true;
                }), () -> { });
    }

    /** Notes which blocks are on now, and what counts as changed. */
    private static void look(Plot plot, List<Switch> switches, List<Target> spots, Set<Block> on, Set<String> changed) {
        for (int i = 0; i < switches.size(); i++) {
            BlockState state = plot.level().getBlockState(plot.first(spots.get(i)));
            if (switches.get(i).isOn(state)) {
                on.add(state.getBlock());
            }
        }
        plot.placed().changes(plot.level(), false).inPieces().forEach(change -> changed.add(String.valueOf(change.block())));
    }

    /**
     * A chest a player puts where the template has a loot chest opens as any chest does, before and after
     * it's saved, in every copy. The template's own loot chest still shows its loot instead.
     */
    public static void editPlacedChestsOpen(GameTestHelper helper) {
        Target[] chest = {null};
        BlockState[] state = {null};
        EditDataTests.play(helper, List.of(
                plot -> {
                    chest[0] = EditDataTests.ownChest(plot);
                    BlockPos first = plot.first(chest[0]);
                    state[0] = plot.level().getBlockState(first);
                    check(EditContainers.at(plot.level(), first) != null, "the template's own loot chest doesn't show its loot");
                    plot.level().setBlock(first, Blocks.AIR.defaultBlockState(), EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    plot.level().setBlock(plot.first(chest[0]), state[0], EditDataTests.FLAGS);
                    return true;
                },
                plot -> {
                    for (BlockPos copy : plot.copies(chest[0])) {
                        opens(plot, copy, "put there by hand");
                    }
                    plot.save(1, "the chest put there by hand");
                    opens(plot, plot.first(chest[0]), "saved");
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    opens(plot, plot.first(chest[0]), "saved and placed again");
                    return true;
                }), () -> { });
    }

    private static void opens(Plot plot, BlockPos pos, String which) {
        String holds = EditDataTests.data(plot, pos);
        check(!holds.contains("LootTable"), "the chest " + which + " has loot: " + holds);
        check(EditContainers.at(plot.level(), pos) == null, "the chest " + which + " shows the template's loot instead of opening");
    }

    /**
     * Nothing falls out of the blocks JES replaces: a loot chest another piece is placed over, one a block
     * is copied over in the other copies of its piece or put back over after a discard, or a chest with
     * items in it. An item lying in a template is still placed, and what a player drops stays.
     */
    public static void editCopiedBlocksSpillNothing(GameTestHelper helper) {
        Target[] chest = {null};
        MinecraftServer server = helper.getLevel().getServer();
        EditDataTests.play(helper, List.of(
                plot -> {
                    chest[0] = EditDataTests.ownChest(plot);
                    check(spilled(plot).isEmpty(), "items lie about before anything was changed: " + spilled(plot));
                    StructureTemplate template = server.getStructureManager().get(chest[0].template()).orElseThrow();
                    CompoundTag lying = new CompoundTag();
                    lying.putString("id", "minecraft:item");
                    lying.putBoolean("NoGravity", true);
                    CompoundTag stick = new CompoundTag();
                    stick.putString("id", "minecraft:stick");
                    stick.putByte("Count", (byte) 1);
                    lying.put("Item", stick);
                    BlockPos above = chest[0].local().above();
                    ((StructureTemplateAccessor) template).justenoughstructures$entities()
                            .add(new StructureTemplate.StructureEntityInfo(Vec3.atCenterOf(above), above, lying));
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    long copies = plot.placed().pieces().stream().filter(piece -> piece.template().id().equals(chest[0].template())).count();
                    check(items(plot, true).size() == copies, "the template's stick lies in " + items(plot, true).size() + " of its " + copies + " copies");
                    check(spilled(plot).isEmpty(), "items fell out as the structure was placed again: " + spilled(plot));
                    Vec3 high = Vec3.atCenterOf(plot.first(chest[0]).above(3));
                    EditCopies.quietly(() -> ExperienceOrb.award(plot.level(), high, 5));
                    check(orbs(plot) == 0, "experience fell out of a block JES replaced");
                    ExperienceOrb.award(plot.level(), high, 5);
                    check(orbs(plot) > 0, "a player's experience doesn't drop in the plot");
                    replaceFirst(plot, chest[0], Blocks.STONE);
                    return true;
                },
                plot -> {
                    replaced(plot, chest[0], Blocks.STONE, "over loot chests");
                    plot.level().setBlock(plot.first(chest[0]), Blocks.BARREL.defaultBlockState(), EditDataTests.FLAGS);
                    ((Container) plot.level().getBlockEntity(plot.first(chest[0]))).setItem(0, new ItemStack(Items.DIAMOND, 5));
                    return true;
                },
                plot -> {
                    check(EditDataTests.data(plot, plot.copies(chest[0]).get(1)).contains("minecraft:diamond"), "the barrel's diamonds weren't copied");
                    replaceFirst(plot, chest[0], Blocks.GOLD_BLOCK);
                    return true;
                },
                plot -> {
                    replaced(plot, chest[0], Blocks.GOLD_BLOCK, "over barrels with diamonds");
                    plot.save(1, "the gold block");
                    check(EditSessions.discard(plot.player()).done(), "discarding was refused");
                    return true;
                },
                plot -> {
                    replaced(plot, chest[0], Blocks.GOLD_BLOCK, "after a discard");
                    return true;
                }), () -> {
                    if (chest[0] != null) {
                        ((StructureTemplateManagerAccessor) server.getStructureManager()).justenoughstructures$loaded().remove(chest[0].template());
                    }
                });
    }

    /** Changes the block in the first copy as a player would, but without what they'd spill there. */
    private static void replaceFirst(Plot plot, Target spot, Block block) {
        BlockPos first = plot.first(spot);
        plot.level().removeBlockEntity(first);
        plot.level().setBlock(first, block.defaultBlockState(), EditDataTests.FLAGS);
    }

    private static void replaced(Plot plot, Target spot, Block block, String when) {
        for (BlockPos copy : plot.copies(spot)) {
            check(plot.level().getBlockState(copy).is(block), "the copy at " + copy.toShortString() + " has " + plot.level().getBlockState(copy) + " " + when);
        }
        check(spilled(plot).isEmpty(), "items fell out " + when + ": " + spilled(plot));
    }

    private static List<String> spilled(Plot plot) {
        return items(plot, false);
    }

    private static int orbs(Plot plot) {
        return plot.level().getEntitiesOfClass(ExperienceOrb.class, AABB.of(plot.placed().area()).inflate(4)).size();
    }

    /** The items lying in the plot: the sticks the test puts in the template, or everything else. */
    private static List<String> items(Plot plot, boolean sticks) {
        return plot.level().getEntitiesOfClass(ItemEntity.class, AABB.of(plot.placed().area()).inflate(4)).stream()
                .filter(item -> item.getItem().is(Items.STICK) == sticks).map(item -> item.getItem() + " at " + item.blockPosition().toShortString()).toList();
    }

    private static String middle(BlockPos pos) {
        return pos.getX() + 0.5 + " " + (pos.getY() + 0.1) + " " + (pos.getZ() + 0.5);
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
        //? if >=1.21.11 {
        /*player.setRespawnPosition(new ServerPlayer.RespawnConfig(net.minecraft.world.level.storage.LevelData.RespawnData.of(Level.OVERWORLD, pos, 0.0F, 0.0F), true), false);
        *///?} else {
        player.setRespawnPosition(Level.OVERWORLD, pos, 0.0F, true, false);
        //?}
    }

    private static String respawn(ServerPlayer player) {
        //? if >=1.21.11 {
        /*return String.valueOf(player.getRespawnConfig());
        *///?} else {
        return player.getRespawnDimension().location() + " " + player.getRespawnPosition();
        //?}
    }
}
