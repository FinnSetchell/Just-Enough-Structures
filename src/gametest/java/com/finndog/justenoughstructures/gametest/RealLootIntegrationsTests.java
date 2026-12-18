package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.compat.foundin.FoundInRecipe;
import com.finndog.justenoughstructures.loot.LootIntegrations;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import com.finndog.justenoughstructures.loot.StructureScan;
import com.finndog.justenoughstructures.server.LootIndexStore;
import com.lootintegrations.LootintegrationsMod;
import com.lootintegrations.loot.LootModifierManager;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;

/**
 * Loot Integrations itself, in runs given it with -Plootintegrations (1.20.1 Fabric only), adding one
 * stack from {@link #SOURCE} to {@link #CHEST}, from the game tests' own file of its
 * (data/lootintegrations/loot). From 4.9 it keeps what it last rolled from a source and, within 5
 * ticks, after two rolls, hands that out again (LootIntegrations). Skipped in runs without it.
 */
public final class RealLootIntegrationsTests {
    private static final ResourceLocation STRUCTURE = Ids.of("justenoughstructures_gametest", "real_li_tower");
    /** A stick, and what Loot Integrations adds. */
    private static final ResourceLocation CHEST = Ids.of("justenoughstructures_gametest", "chests/real_li_chest");
    /** One of ten items, each 10% of the time; an eye of ender once in 50,001 rolls; a diamond never. */
    private static final ResourceLocation SOURCE = Ids.of("justenoughstructures_gametest", "chests/real_li_source");
    private static final List<String> COMMON = List.of("apple", "bread", "coal", "iron_ingot", "gold_ingot", "redstone", "lapis_lazuli", "emerald",
            "string", "feather");

    private RealLootIntegrationsTests() {
    }

    /** False, and the test passed, in a run without the mod; a failure if the run was given it but it isn't there. */
    private static boolean given(GameTestHelper helper) {
        if (!TestMods.lootIntegrations()) {
            helper.succeed();
            return false;
        }
        helper.assertTrue(LootIntegrations.read().sourcesOf(CHEST).contains(SOURCE),
                "the run was given Loot Integrations, but it doesn't add " + SOURCE + " to " + CHEST);
        return true;
    }

    /**
     * The loot list's chances for the chest, from as many rolls as players' get in one go, show each of
     * the ten items about 10% of the time, as a real chest gets them, not the one or two its kept rolls
     * give. After the loot index's rolls, Found in lists the structure for the stick and all ten, and
     * not for the eye, at most 0.1%, or the diamond, never given.
     */
    public static void rollsAfreshForChances(GameTestHelper helper) {
        if (!given(helper)) {
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        LootOdds odds = LootRolls.odds(LootRolls.level(server), CHEST, 2000, 1L);
        Map<String, Double> chances = new TreeMap<>();
        for (LootOdds.Row row : odds.rows()) {
            chances.put(BuiltInRegistries.ITEM.getKey(row.example().getItem()).getPath(), (double) row.hits() / odds.rolls());
        }
        helper.assertTrue(COMMON.stream().allMatch(item -> chances.getOrDefault(item, 0.0) > 0.07 && chances.getOrDefault(item, 0.0) < 0.13),
                "the chest's chances are " + chances + ", not each of " + COMMON + " about 10% of the time");

        StructureScan scan = StructureScan.of(Map.of(STRUCTURE, Set.of(CHEST)), Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), "", Map.of());
        AtomicReference<LootIndexStore.Rolls> done = new AtomicReference<>();
        LootIndexStore.rollAsTheIndexDoes(server, scan, done::set);
        helper.succeedWhen(() -> {
            LootIndexStore.Rolls rolls = done.get();
            helper.assertTrue(rolls != null, "the tables haven't all been rolled yet");
            Set<String> rows = new TreeSet<>();
            FoundInRecipe.fromIndex(rolls.index(), ResourceLocation::toString).stream().filter(r -> STRUCTURE.equals(r.structure()))
                    .forEach(r -> rows.add(BuiltInRegistries.ITEM.getKey(r.item().getItem()).getPath()));
            Set<String> wanted = new TreeSet<>(COMMON);
            wanted.add("stick");
            helper.assertTrue(rows.equals(wanted), "Found in lists the structure for " + rows + ", not for " + wanted);
        });
    }

    /**
     * A chest filled right after JES's rolls, in the same tick, gets what it would have got without
     * them: Loot Integrations keeps the same time, count and list after JES's rolls as before, and its
     * own random. Before JES's rolls it has rolled its source once, so its next roll is a new one, which
     * a JES roll it had counted would have turned into handing out what that JES roll got.
     */
    public static void chestsAfterJesRollsAreUnchanged(GameTestHelper helper) {
        if (!given(helper)) {
            return;
        }
        ServerLevel level = LootRolls.level(helper.getLevel().getServer());
        Object modifier = LootModifierManager.lootOptionsMap.get(CHEST).get(0);
        LootTable table = LootRolls.table(level.getServer(), CHEST);
        LootParams params = new LootParams.Builder(level).create(LootContextParamSets.EMPTY);
        table.getRandomItems(params);
        Object[] before = kept(modifier);
        Random random = LootintegrationsMod.rand;
        LootRolls.odds(level, CHEST, 50, 1L);
        LootRolls.fill(level, CHEST, 1L, 27);
        Object[] after = kept(modifier);
        helper.assertTrue(before[0].equals(after[0]) && before[1].equals(after[1]) && before[2] == after[2],
                "after JES's rolls Loot Integrations keeps " + List.of(after) + ", not " + List.of(before));
        helper.assertTrue(LootintegrationsMod.rand == random, "after JES's rolls Loot Integrations has another random");

        String withJes = filled(level, table, params);
        keep(modifier, before);
        String without = filled(level, table, params);
        helper.assertTrue(withJes.equals(without), "a chest filled after JES's rolls got " + withJes + ", not " + without + " as without them");
        helper.succeed();
    }

    /** A real chest's roll, with the level's random and Loot Integrations' set the same each time. */
    private static String filled(ServerLevel level, LootTable table, LootParams params) {
        level.getRandom().setSeed(7L);
        LootintegrationsMod.rand.setSeed(7L);
        return table.getRandomItems(params, 11L).stream().map(ItemStack::toString).toList().toString();
    }

    private static final String[] FIELDS = {"lastLootCreation", "lootCounter", "extraItems"};

    private static Object[] kept(Object modifier) {
        Object[] values = new Object[FIELDS.length];
        for (int i = 0; i < FIELDS.length; i++) {
            values[i] = get(modifier, FIELDS[i]);
        }
        return values;
    }

    private static Object get(Object modifier, String name) {
        try {
            return field(modifier, name).get(modifier);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void keep(Object modifier, Object[] values) {
        try {
            for (int i = 0; i < FIELDS.length; i++) {
                field(modifier, FIELDS[i]).set(modifier, values[i]);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Field field(Object modifier, String name) throws NoSuchFieldException {
        Field field = modifier.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
