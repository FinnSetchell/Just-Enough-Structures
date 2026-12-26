package com.finndog.justenoughstructures.loot;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/** Which pools and processor lists each of some template pools leads to, for the map of a structure's files. */
public final class PoolLinks {
    private PoolLinks() {
    }

    /**
     * For each pool, the pools its pieces' jigsaw blocks and its fallback name, and the processor lists its
     * pieces use. Reads every piece of those pools, as the loot scan does, so not on the server thread.
     */
    public static List<Link> of(MinecraftServer server, Collection<ResourceLocation> pools) {
        PoolScan scan = new PoolScan(server);
        List<Link> out = new ArrayList<>();
        for (ResourceLocation pool : pools) {
            scan.poolsFrom(pool).stream().sorted().forEach(to -> out.add(new Link(pool, to, false)));
            scan.processorsOf(pool).stream().sorted().forEach(to -> out.add(new Link(pool, to, true)));
        }
        return out;
    }

    /** One pool leading to another, or to a processor list. */
    public record Link(ResourceLocation from, ResourceLocation to, boolean processors) {
    }
}
