package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.client.FoundIn;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * The structure Pack tools was opened for from the browser, and what of it can be changed, as the
 * browser knew it then.
 *
 * @param tables   the loot tables it uses
 * @param chests   its containers that are in templates and have a loot table
 * @param spawners its spawners that are in templates
 */
record ToolsFocus(ResourceLocation structure, Set<ResourceLocation> tables, List<ToolsChests.ChestRef> chests, List<ToolsSpawners.SpawnerRef> spawners) {
    /** The tabs that have something of it to show. */
    List<PackToolsScreen.Section> sections() {
        List<PackToolsScreen.Section> out = new ArrayList<>();
        if (!tables.isEmpty()) {
            out.add(PackToolsScreen.Section.LOOT);
        }
        if (!chests.isEmpty()) {
            out.add(PackToolsScreen.Section.CHESTS);
        }
        if (!spawners.isEmpty()) {
            out.add(PackToolsScreen.Section.SPAWNERS);
        }
        out.add(PackToolsScreen.Section.STRUCTURES);
        return out;
    }

    /** Whether the structure uses a loot table, in this layout or, once the loot index is here, any other. */
    boolean uses(ResourceLocation table) {
        return tables.contains(table) || FoundIn.structuresUsing(table).contains(structure);
    }
}
