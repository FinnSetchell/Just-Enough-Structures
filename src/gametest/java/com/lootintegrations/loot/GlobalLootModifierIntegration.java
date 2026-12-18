package com.lootintegrations.loot;

import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * A stand-in for one of Loot Integrations' data files, with the real one's public fields (see
 * LootModifierManager): the table it rolls, and how many of its stacks it picks into each table it
 * adds to. The real one is made only from its file. From 4.9 the real one also keeps its last roll of
 * its source in these private fields, by these names and types (javap, 18 December 2026), which JES
 * saves and puts back around its own rolls; tests set and read them with keep and the getters.
 */
public class GlobalLootModifierIntegration {
    public ResourceLocation lootTableId;
    public Map<ResourceLocation, Integer> integratedTables;
    private long lastLootCreation;
    private int lootCounter;
    private List<ItemStack> extraItems;

    public GlobalLootModifierIntegration(ResourceLocation lootTableId, Map<ResourceLocation, Integer> integratedTables) {
        this.lootTableId = lootTableId;
        this.integratedTables = integratedTables;
    }

    public void keep(long lastLootCreation, int lootCounter, List<ItemStack> extraItems) {
        this.lastLootCreation = lastLootCreation;
        this.lootCounter = lootCounter;
        this.extraItems = extraItems;
    }

    public long lastLootCreation() {
        return lastLootCreation;
    }

    public int lootCounter() {
        return lootCounter;
    }

    public List<ItemStack> extraItems() {
        return extraItems;
    }
}
