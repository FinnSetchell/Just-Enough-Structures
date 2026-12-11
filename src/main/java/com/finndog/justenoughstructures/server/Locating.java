package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.Levels;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.mojang.datafixers.util.Pair;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Finding structures for players, like /locate, taking them there, like /tp, and setting a structure
 * compass mod's compass searching for one. ServerPackets calls {@link #queueLocate} and {@link #queueCompass}
 * on the thread the packet arrives on, and they hand their work to the server thread.
 */
public final class Locating {
    /** Players with a locate waiting on the server thread. */
    private static final Set<UUID> LOCATING = ConcurrentHashMap.newKeySet();
    private static CompassSearch compassSearch;

    private Locating() {
    }

    /** When the server stops. */
    static void clear() {
        LOCATING.clear();
    }

    /** Whether a structure compass mod's compass can be set searching. */
    static boolean compassUsable() {
        return compassSearch != null;
    }

    /** Set by the loader when a structure compass mod is installed. */
    public static void setCompassSearch(CompassSearch search) {
        compassSearch = search;
    }

    /** The current compass search, so a test can restore it after replacing it. */
    public static CompassSearch compassSearch() {
        return compassSearch;
    }

    private static final String[] DIRECTIONS = {"north", "north_east", "east", "south_east", "south", "south_west", "west", "north_west"};

    /** How long a player below operator level waits between locates, as each is a full structure search. */
    private static final long LOCATE_COOLDOWN_MILLIS = 10_000L;
    /** The permission level operators have, who aren't kept waiting. */
    private static final int OPERATOR_LEVEL = 2;
    /** When each player below operator level last started a locate, while they still have to wait. Server thread only. */
    private static final Map<UUID, Long> LAST_LOCATE = new HashMap<>();

    /**
     * Queues a locate on the server thread, unless this player already has one waiting: each is a
     * full structure search, so repeated clicks mustn't pile them up. A player below operator level
     * also waits {@link #LOCATE_COOLDOWN_MILLIS} between them, so locating can't be used to slow the
     * server down.
     */
    public static void queueLocate(MinecraftServer server, ServerPlayer player, int requestId, ResourceLocation id, boolean teleport) {
        UUID uuid = player.getUUID();
        if (!LOCATING.add(uuid)) {
            FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
            Messages.writeLocateReply(buf, new Messages.LocateReply(requestId, Component.translatable("screen.justenoughstructures.locate_busy")));
            JesNetwork.send(player, JesNetwork.LOCATE, buf);
            return;
        }
        server.execute(() -> {
            try {
                Component wait = locateCooldown(player);
                if (wait != null) {
                    FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
                    Messages.writeLocateReply(buf, new Messages.LocateReply(requestId, wait));
                    JesNetwork.send(player, JesNetwork.LOCATE, buf);
                    return;
                }
                onRequestLocate(player, requestId, id, teleport);
            } finally {
                LOCATING.remove(uuid);
            }
        });
    }

    /**
     * What to tell a player below operator level who located less than {@link #LOCATE_COOLDOWN_MILLIS}
     * ago, or null when they can locate now, which starts their wait again. Players who can't locate
     * at all aren't counted, so they're told that instead. Server thread only.
     */
    private static Component locateCooldown(ServerPlayer player) {
        if (Players.hasPermission(player, OPERATOR_LEVEL) || !Players.hasPermission(player, ServerConfig.get().locatePermission())) {
            return null;
        }
        long now = Util.getMillis();
        // Waits that are over are dropped, so players who have left aren't kept.
        LAST_LOCATE.values().removeIf(started -> now - started >= LOCATE_COOLDOWN_MILLIS);
        Long last = LAST_LOCATE.get(player.getUUID());
        if (last != null && now - last < LOCATE_COOLDOWN_MILLIS) {
            long seconds = (LOCATE_COOLDOWN_MILLIS - (now - last) + 999) / 1000;
            // Newer than 1.2.0, whose players can join: their lang file hasn't the line, so it comes along.
            return Component.translatableWithFallback("screen.justenoughstructures.locate_cooldown", "You can find another structure in %s s", seconds);
        }
        LAST_LOCATE.put(player.getUUID(), now);
        return null;
    }

    /** Whether the player's wait between locates is kept. Test hook. */
    public static boolean keepsLocateWait(ServerPlayer player) {
        return LAST_LOCATE.containsKey(player.getUUID());
    }

    /** Moves the start of the player's wait between locates back by {@code millis}, as if it began that much earlier. Test hook. */
    public static void backdateLocateWait(ServerPlayer player, long millis) {
        LAST_LOCATE.computeIfPresent(player.getUUID(), (uuid, started) -> started - millis);
    }

    /** Forgets when players last located, so a test starts with none waiting. */
    public static void forgetLocateTimes() {
        LAST_LOCATE.clear();
    }

    /** Sets the player's compass searching for a structure, on the server thread, and answers like a locate. */
    public static void queueCompass(MinecraftServer server, ServerPlayer player, int requestId, ResourceLocation id) {
        server.execute(() -> {
            FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
            Messages.writeLocateReply(buf, new Messages.LocateReply(requestId, compassFor(player, id)));
            JesNetwork.send(player, JesNetwork.LOCATE, buf);
        });
    }

    /** What to tell the player after trying to set their compass searching. */
    public static Component compassFor(ServerPlayer player, ResourceLocation id) {
        if (compassSearch == null) {
            return Component.translatable("screen.justenoughstructures.compass_unsupported");
        }
        if (ServerConfig.hides(id)) {
            return Component.translatable("screen.justenoughstructures.locate_hidden");
        }
        try {
            return compassSearch.search(player, id);
        } catch (LinkageError e) {
            // A compass build that's missing something the search calls. Turn the search off instead
            // of letting the error stop the server.
            JesLog.warnOnce("compass-linkage", "Explorer's Compass is missing something the browser calls, so it won't set the compass searching any more: {}",
                    e.toString());
            compassSearch = null;
            return Component.translatable("screen.justenoughstructures.compass_unsupported");
        }
    }

    public static void onRequestLocate(ServerPlayer player, int requestId, ResourceLocation id, boolean teleport) {
        Component reply = locateFor(player, id, teleport);
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        Messages.writeLocateReply(buf, new Messages.LocateReply(requestId, reply));
        JesNetwork.send(player, JesNetwork.LOCATE, buf);
    }

    /**
     * Finds the nearest structure of this kind, like /locate, and with {@code teleport} takes the
     * player there, like /tp. It looks in the player's dimension, or for one that can't generate
     * there, in the dimension where it does, from where a portal would take them, and teleports them
     * across. Each needs the permission level the server settings give it; a player who can locate
     * but not teleport just gets told where it is. Returns what to tell the player. Runs on the
     * server thread because structure lookups load chunk data.
     */
    public static Component locateFor(ServerPlayer player, ResourceLocation id, boolean teleport) {
        ServerConfig.Settings settings = ServerConfig.get();
        if (!Players.hasPermission(player, settings.locatePermission())) {
            return Component.translatable("screen.justenoughstructures.locate_no_permission");
        }
        if (settings.hides(id)) {
            return Component.translatable("screen.justenoughstructures.locate_hidden");
        }
        ServerLevel level = Players.level(player);
        BlockPos from = player.blockPosition();
        ServerLevel searched = searchedIn(level, id);
        ServerLevel elsewhere = searched != null && searched != level ? searched : null;
        if (elsewhere != null) {
            double scale = DimensionType.getTeleportationScale(level.dimensionType(), elsewhere.dimensionType());
            from = BlockPos.containing(from.getX() * scale, from.getY(), from.getZ() * scale);
            level = elsewhere;
        }
        Located found = find(level, from, id, elsewhere == null ? null : dimensionName(elsewhere));
        if (!teleport || !Players.hasPermission(player, settings.teleportPermission()) || found.pos() == null) {
            return found.message();
        }
        Optional<BlockPos> spot = standingSpot(level, found.pos().getX(), found.pos().getZ());
        if (spot.isEmpty()) {
            return Component.translatable("screen.justenoughstructures.locate_no_ground", found.pos().getX(), found.pos().getZ());
        }
        BlockPos to = spot.get();
        Players.teleport(player, level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
        return elsewhere == null ? Component.translatable("screen.justenoughstructures.locate_teleported", to.getX(), to.getY(), to.getZ())
                : Component.translatable("screen.justenoughstructures.locate_teleported_to", dimensionName(elsewhere), to.getX(), to.getY(), to.getZ());
    }

    /** Whether this structure can generate in this dimension at all. */
    private static boolean canGenerate(ServerLevel level, ResourceLocation id) {
        Optional<Holder.Reference<Structure>> holder = Regs.holder(level.registryAccess().registryOrThrow(Registries.STRUCTURE),
                ResourceKey.create(Registries.STRUCTURE, id));
        return holder.isPresent() && !level.getChunkSource().getGeneratorState().getPlacementsForStructure(holder.get()).isEmpty();
    }

    /**
     * The dimension a structure is looked for in from {@code level}: that one if it can generate
     * there, otherwise the first where it can, the Overworld, the Nether and the End first, or null
     * if it can't generate anywhere.
     */
    public static ServerLevel searchedIn(ServerLevel level, ResourceLocation id) {
        if (canGenerate(level, id)) {
            return level;
        }
        for (ServerLevel other : level.getServer().getAllLevels()) {
            if (canGenerate(other, id)) {
                return other;
            }
        }
        return null;
    }

    /** "The End", or for a mod's dimension, its name if the mod gives one, otherwise its id tidied up. */
    private static Component dimensionName(ServerLevel level) {
        ResourceLocation id = Ids.of(level.dimension());
        String vanilla = switch (id.toString()) {
            case "minecraft:overworld" -> "overworld";
            case "minecraft:the_nether" -> "nether";
            case "minecraft:the_end" -> "end";
            default -> null;
        };
        return vanilla != null ? Component.translatable("screen.justenoughstructures.dimension." + vanilla)
                : Component.translatableWithFallback("dimension." + id.getNamespace() + "." + id.getPath().replace('/', '.'), Ids.pretty(id.getPath()));
    }

    /** Where a locate ended up, or a null position and the reason why not. */
    private record Located(BlockPos pos, Component message) {
    }

    /** The nearest structure of this kind to {@code from}, as a sentence for the player. */
    public static Component locate(ServerLevel level, BlockPos from, ResourceLocation id) {
        return find(level, from, id, null).message();
    }

    /** {@code elsewhere} names the dimension searched when it isn't the player's dimension, to say where it is. */
    private static Located find(ServerLevel level, BlockPos from, ResourceLocation id, Component elsewhere) {
        Optional<Holder.Reference<Structure>> holder = Regs.holder(level.registryAccess().registryOrThrow(Registries.STRUCTURE),
                ResourceKey.create(Registries.STRUCTURE, id));
        // Searching for something that can't generate here makes the game generate chunk after
        // chunk looking for it, which can stall the server for minutes, so rule that out first.
        //? if >=26.1 {
        /*boolean structures = level.getServer().getWorldGenSettings().options().generateStructures();
        *///?} else {
        boolean structures = level.getServer().getWorldData().worldGenOptions().generateStructures();
        //?}
        if (!structures) {
            return new Located(null, Component.translatable("screen.justenoughstructures.locate_structures_off"));
        }
        if (holder.isEmpty() || level.getChunkSource().getGeneratorState().getPlacementsForStructure(holder.get()).isEmpty()) {
            return new Located(null, Component.translatable("screen.justenoughstructures.locate_wrong_dimension"));
        }
        Pair<BlockPos, Holder<Structure>> found = level.getChunkSource().getGenerator()
                .findNearestMapStructure(level, HolderSet.direct(holder.get()), from, 100, false);
        if (found == null) {
            return new Located(null, Component.translatable("screen.justenoughstructures.locate_none"));
        }
        BlockPos at = found.getFirst();
        int dx = at.getX() - from.getX();
        int dz = at.getZ() - from.getZ();
        double angle = Math.toDegrees(Math.atan2(dx, -dz));
        String direction = DIRECTIONS[Math.floorMod((int) Math.round(angle / 45.0), 8)];
        String distance = String.format(Locale.ROOT, "%,d", (int) Math.sqrt((double) dx * dx + (double) dz * dz));
        Component way = Component.translatable("screen.justenoughstructures.direction." + direction);
        return new Located(at, elsewhere == null ? Component.translatable("screen.justenoughstructures.locate_found", distance, way, at.getX(), at.getZ())
                : Component.translatable("screen.justenoughstructures.locate_found_in", elsewhere, distance, way, at.getX(), at.getZ()));
    }

    /**
     * Somewhere safe to stand at this x and z: on the top block (water counts), or in
     * a dimension with a roof like the Nether, on the highest floor beneath it. Empty if there's
     * only lava or nothing at all, like over the End's void. Loads or generates the chunk, as /tp would.
     */
    public static Optional<BlockPos> standingSpot(ServerLevel level, int x, int z) {
        level.getChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        int bottom = Levels.minY(level);
        if (!level.dimensionType().hasCeiling()) {
            BlockPos feet = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
            boolean safe = feet.getY() > bottom && !level.getFluidState(feet.below()).is(FluidTags.LAVA);
            return safe ? Optional.of(feet) : Optional.empty();
        }
        int top = bottom + level.dimensionType().logicalHeight() - 1;
        for (int y = top - 2; y > bottom; y--) {
            BlockPos feet = new BlockPos(x, y, z);
            if (solid(level, feet.below()) && open(level, feet) && open(level, feet.above())) {
                return Optional.of(feet);
            }
        }
        return Optional.empty();
    }

    private static boolean solid(ServerLevel level, BlockPos pos) {
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        return !solid(level, pos) && !level.getFluidState(pos).is(FluidTags.LAVA);
    }
}
