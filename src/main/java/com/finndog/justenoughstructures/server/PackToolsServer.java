package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.LoadedPieces;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.catalog.StructureCatalog;
import com.finndog.justenoughstructures.catalog.StructureInfo;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.loot.LootRolls;
import com.finndog.justenoughstructures.loot.PoolLinks;
import com.finndog.justenoughstructures.mixin.StructureTemplateAccessor;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.LootCodecs;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Requests;
import com.finndog.justenoughstructures.overrides.BlockPatches;
import com.finndog.justenoughstructures.overrides.Choices;
import com.finndog.justenoughstructures.overrides.ContainerPatches;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.Misfits;
import com.finndog.justenoughstructures.overrides.MobPatches;
import com.finndog.justenoughstructures.overrides.Outcome;
import com.finndog.justenoughstructures.overrides.SpawnerPatches;
import com.finndog.justenoughstructures.overrides.Standing;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureInfoFiles;
import com.finndog.justenoughstructures.overrides.StructureNameFiles;
import com.finndog.justenoughstructures.overrides.TemplatePatches;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.loot.LootDataType;
//? if >=1.21.11 {
/*import com.finndog.justenoughstructures.Ids;
import net.minecraft.resources.ResourceKey;
*///?}

/**
 * Pack tools on the server: every request it makes, what it shows, and the changes it saves. Only for
 * players {@link PackToolsAccess} lets in. ServerPackets calls the requests on the server thread,
 * except {@link #onUploadPart}, which hands its work to it.
 */
public final class PackToolsServer {
    /** Changes saved since the last /reload, which only apply from the next one. */
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
    /** Structure files saved since the world was opened that the game only reads as one opens, so a /reload leaves them waiting. */
    private static final Set<String> REOPEN = ConcurrentHashMap.newKeySet();
    /** Biome tags saved since the world was opened, whether or not there's been a /reload since. */
    private static final Set<ResourceLocation> TAGS = ConcurrentHashMap.newKeySet();
    /** The last read of the pieces' spots and what it was for, kept until the scan changes or a /reload. Server thread only. */
    private static SpotsRead spotsRead;
    /** The last read of where a structure's pools lead, kept the same way. Server thread only. */
    private static LinksRead linksRead;
    /** Every piece's id, for the file editor's suggestions, kept until a /reload. Server thread only. */
    private static CompletableFuture<List<ResourceLocation>> pieceNames;
    /** Whether changed containers and spawners are used, as it was at the last /reload, while a change to it waits for the next; else null. */
    private static volatile Boolean containerChangesKept;
    /** Each player's newest loot editor draft being rolled, so ones the editor has already moved on from stop. */
    private static final Map<UUID, Object> LATEST_DRAFT = new ConcurrentHashMap<>();

    private PackToolsServer() {
    }

    /** Notes a change that applies from the next /reload. */
    public static void waiting(String key) {
        PENDING.add(key);
    }

    /** Notes a saved structure file, which is used from the next /reload or, for most kinds, once the world is opened again. */
    public static void waiting(StructureFiles.Kind kind, ResourceLocation id) {
        (kind.reloads() ? PENDING : REOPEN).add(PackToolsState.fileKey(kind, id));
        if (kind.reloads()) {
            TAGS.add(id);
        }
    }

    /** Whether a saved structure file waits for the world to be opened again. */
    public static boolean waitsForReopening(StructureFiles.Kind kind, ResourceLocation id) {
        return REOPEN.contains(PackToolsState.fileKey(kind, id));
    }

    /** Whether a structure file was saved or its edit removed since the game last read it. */
    public static boolean changed(StructureFiles.Kind kind, ResourceLocation id) {
        return (kind.reloads() ? PENDING : REOPEN).contains(PackToolsState.fileKey(kind, id));
    }

    /** The files of a kind saved, or whose edit was removed, since the world was opened. */
    public static Set<ResourceLocation> changed(StructureFiles.Kind kind) {
        if (kind.reloads()) {
            return Set.copyOf(TAGS);
        }
        String before = kind.key() + ":";
        Set<ResourceLocation> out = new TreeSet<>();
        REOPEN.stream().filter(key -> key.startsWith(before)).forEach(key -> out.add(Ids.parse(key.substring(before.length()))));
        return out;
    }

    /** Whether a biome tag was saved or its edit removed since the world was opened. */
    public static boolean changedSinceOpened(ResourceLocation tag) {
        return TAGS.contains(tag);
    }

    /** Whether anything saved, an edit or the container switch, is waiting for a /reload to take effect. */
    public static boolean anyWaiting() {
        return !PENDING.isEmpty() || containerChangesKept != null;
    }

    /** When a player leaves: their loot editor draft still rolling stops. */
    static void left(UUID player) {
        LATEST_DRAFT.remove(player);
    }

    /** When the server stops. */
    static void stopped() {
        forgetReopen();
        linksRead = null;
        pieceNames = null;
        LATEST_DRAFT.clear();
    }

    /** Nothing waits for the world to be opened again: it's closing, or a test saved what no world will use. */
    public static void forgetReopen() {
        REOPEN.clear();
        TAGS.clear();
    }

    /** After a /reload, or when the server starts, everything saved is in use. */
    public static void reloaded() {
        PENDING.clear();
        pieceNames = null;
        containerChangesKept = null;
    }

    /**
     * Whether changed containers and spawners are in use: the server's setting, or while a change to it
     * waits for a /reload, what it was before, as the templates loaded until then were loaded with that.
     */
    public static boolean containerChangesInUse() {
        Boolean kept = containerChangesKept;
        return kept != null ? kept : ServerConfig.get().containerChanges();
    }

    public static PackToolsState state(MinecraftServer server) {
        Map<ResourceLocation, PackToolsState.Written> structures = new HashMap<>();
        StructureInfo.all().forEach((id, info) -> structures.put(id, new PackToolsState.Written(info, StructureInfoFiles.written(id))));
        List<StructureCatalog.Entry> hidden = new ArrayList<>();
        for (StructureCatalog.Entry entry : StructureCatalog.build(server)) {
            if (ServerConfig.hides(entry.id())) {
                hidden.add(entry);
            }
        }
        //? if >=1.21.11 {
        /*List<ResourceLocation> tables = reloadable(server, Registries.LOOT_TABLE);
        *///?} else if >=1.21 {
        /*List<ResourceLocation> tables = new ArrayList<>(new TreeSet<>(server.reloadableRegistries().getKeys(Registries.LOOT_TABLE)));
        *///?} else {
        List<ResourceLocation> tables = new ArrayList<>(new TreeSet<>(server.getLootData().getKeys(LootDataType.TABLE)));
        //?}
        Map<String, List<ResourceLocation>> names = new HashMap<>();
        Registry<Structure> registry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        names.put(PackToolsState.STRUCTURES, new ArrayList<>(new TreeSet<>(registry.keySet())));
        names.put(PackToolsState.STRUCTURE_TAGS, new ArrayList<>(new TreeSet<>(Regs.tagIds(registry).map(TagKey::location).toList())));
        //? if >=26.1 {
        /*names.put(PackToolsState.CLOCKS, new ArrayList<>(new TreeSet<>(server.registryAccess().registryOrThrow(Registries.WORLD_CLOCK).keySet())));
        *///?}
        //? if >=1.21.11 {
        /*names.put(PackToolsState.PREDICATES, reloadable(server, Registries.PREDICATE));
        names.put(PackToolsState.ITEM_MODIFIERS, reloadable(server, Registries.ITEM_MODIFIER));
        *///?} else if >=1.21 {
        /*names.put(PackToolsState.PREDICATES, new ArrayList<>(new TreeSet<>(server.reloadableRegistries().getKeys(Registries.PREDICATE))));
        names.put(PackToolsState.ITEM_MODIFIERS, new ArrayList<>(new TreeSet<>(server.reloadableRegistries().getKeys(Registries.ITEM_MODIFIER))));
        *///?} else {
        names.put(PackToolsState.PREDICATES, new ArrayList<>(new TreeSet<>(server.getLootData().getKeys(LootDataType.PREDICATE))));
        names.put(PackToolsState.ITEM_MODIFIERS, new ArrayList<>(new TreeSet<>(server.getLootData().getKeys(LootDataType.MODIFIER))));
        //?}
        return new PackToolsState(ServerConfig.get(), Set.copyOf(PENDING), LootOverrides.statuses(server.getResourceManager()),
                ContainerPatches.all(), SpawnerPatches.all(), BlockPatches.all(), MobPatches.all(), Misfits.check(server.getStructureManager()),
                LootIndexStore.structuresUsing(TemplatePatches.changed()), structures, hidden, tables, names, StructureFileList.edited(server), LootIndexStore.scanned());
    }

    //? if >=1.21.11 {
    /*// Every id of this kind the server has loaded from datapacks, sorted.
    private static <T> List<ResourceLocation> reloadable(MinecraftServer server, ResourceKey<? extends Registry<? extends T>> type) {
        return new ArrayList<>(new TreeSet<>(server.reloadableRegistries().lookup().lookupOrThrow(type).listElementIds().map(Ids::of).toList()));
    }
    *///?}

    /**
     * Saves the server's settings to server.json5 and puts them in use. Using changed containers and
     * spawners only applies from the next /reload, as templates are only read then. A server.json5
     * with mistakes in it isn't saved over: the reply says so.
     */
    public static Component saveRules(MinecraftServer server, ServerConfig.Settings settings) {
        ServerConfig.Settings before = ServerConfig.get();
        try {
            ServerConfig.save(ServerConfig.file(), settings);
        } catch (IOException e) {
            return refused(e);
        }
        rulesRead(before, ServerConfig.load());
        JesServer.structuresChanged(server);
        return Component.translatable("screen.justenoughstructures.tools.rules_saved");
    }

    /**
     * What Pack tools' Structures tab saves: what's hidden. The request carries the client's copy of
     * every setting, but only its hidden lists are used, and only for what it changed from the
     * settings in use. Everything else, and anything hidden in server.json5 by hand since the last
     * /reload, comes from the file as it is.
     */
    public static Component saveHidden(MinecraftServer server, Set<ResourceLocation> structures, Set<String> mods) {
        for (String mod : mods) {
            if (!ServerConfig.isMod(mod)) {
                return Component.translatable("screen.justenoughstructures.override.save_failed", mod);
            }
        }
        ServerConfig.Settings inUse = ServerConfig.get();
        ServerConfig.Settings onDisk;
        try {
            onDisk = ServerConfig.read(ServerConfig.file());
        } catch (IOException e) {
            return refused(e);
        }
        return saveRules(server, onDisk.withHidden(changed(onDisk.hiddenStructures(), inUse.hiddenStructures(), structures),
                changed(onDisk.hiddenMods(), inUse.hiddenMods(), mods)));
    }

    /** The file's set, with what {@code asked} added to or took from {@code inUse} done to it too. */
    private static <T> Set<T> changed(Set<T> onDisk, Set<T> inUse, Set<T> asked) {
        Set<T> out = new HashSet<>(onDisk);
        asked.stream().filter(value -> !inUse.contains(value)).forEach(out::add);
        inUse.stream().filter(value -> !asked.contains(value)).forEach(out::remove);
        return Set.copyOf(out);
    }

    /** The reply for a save of server.json5 that didn't happen. */
    private static Component refused(IOException e) {
        JustEnoughStructures.LOGGER.warn("Didn't save {}: {}", ServerConfig.file(), e.getMessage());
        return e instanceof ServerConfig.Invalid
                ? Component.translatable("screen.justenoughstructures.tools.settings_broken", e.getMessage())
                : Component.translatable("screen.justenoughstructures.override.save_failed", String.valueOf(e.getMessage()));
    }

    /**
     * Rules newly read from server.json5: a change to using changed containers and spawners waits for
     * the next /reload, as templates are only read then. It isn't counted with the edits waiting for
     * one, as Your edits has no row for a setting: the settings screen says it's used after /reload.
     */
    static void rulesRead(ServerConfig.Settings before, ServerConfig.Settings now) {
        if (before.containerChanges() != now.containerChanges()) {
            // Switched back before a /reload, nothing's waiting any more.
            containerChangesKept = containerChangesKept != null ? null : before.containerChanges();
        }
    }

    /**
     * Saves the server settings from the settings screen. With a world open in this game, whose server
     * is {@code running}, they're put in use there as {@link #saveRules} puts Pack tools' rules in use,
     * on the server's thread, so changes waiting for a /reload still wait and undone patches are still
     * known. With none, null, they're only saved.
     */
    public static void saveFromSettingsScreen(MinecraftServer running, ServerConfig.Settings settings) {
        if (running != null) {
            running.execute(() -> {
                saveRules(running, settings);
                JesServer.warnUnknownHidden(running, ServerConfig.get());
            });
            return;
        }
        try {
            ServerConfig.save(ServerConfig.file(), settings);
        } catch (IOException e) {
            JustEnoughStructures.LOGGER.warn("Couldn't save {}: {}", ServerConfig.file(), e.toString());
            JesLog.debug("Couldn't save {}", ServerConfig.file(), e);
        }
    }

    /** Saves what players are told about a structure: its notes, and whether where its loot is stays a secret. */
    public static Component saveStructure(MinecraftServer server, ResourceLocation id, String notes, boolean secret) {
        if (!server.registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(id)) {
            return Component.translatable("screen.justenoughstructures.tools.no_structure", id.toString());
        }
        Component reply = StructureInfoFiles.save(server.getResourceManager(), id, notes, secret);
        JesServer.structuresChanged(server);
        return reply;
    }

    /** Gives a structure the name players see in one language, or takes it away, so its mod's own is used. */
    public static Component saveName(MinecraftServer server, ResourceLocation id, String language, String name) {
        if (!server.registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(id)) {
            return Component.translatable("screen.justenoughstructures.tools.no_structure", id.toString());
        }
        Component reply = StructureNameFiles.save(id, language, name);
        JesServer.structuresChanged(server);
        return reply;
    }

    /** Runs /reload for a Pack tools user, who may not be allowed the command itself. */
    public static Component reload(MinecraftServer server) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
        return Component.translatable("screen.justenoughstructures.tools.reloading");
    }

    // ------------------------------------------------------------------ requests

    /** What a player who can't use Pack tools is told. */
    private static Component noPermission() {
        return Component.translatable("screen.justenoughstructures.override.no_permission");
    }

    /** The answer to a request from a player Pack tools lets in, or for anyone else, that they can't use it. */
    private static Component allowed(ServerPlayer player, Supplier<Component> request) {
        return PackToolsAccess.allowed(player) ? request.get() : noPermission();
    }

    /** A loot table for the editor, as it is now and as the mods have it. */
    public static PackToolsCodecs.TableReply tableFor(ServerPlayer player, ResourceLocation id) {
        if (!PackToolsAccess.allowed(player)) {
            return new PackToolsCodecs.TableReply(null, noPermission());
        }
        return new PackToolsCodecs.TableReply(LootOverrides.view(Players.server(player).getResourceManager(), id), null);
    }

    public static void onRequestTable(ServerPlayer player, int requestId, ResourceLocation id) {
        PackToolsCodecs.TableReply reply = tableFor(player, id);
        JesServer.sendBlob(player, JesNetwork.KIND_TABLE, requestId, Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> PackToolsCodecs.writeTable(buf, reply))));
    }

    /** Which loot tables have an override, for players who can edit them, so the browser can mark them. */
    public static void onRequestOverrides(ServerPlayer player) {
        Map<ResourceLocation, LootOverrides.Status> statuses = PackToolsAccess.allowed(player)
                ? LootOverrides.statuses(Players.server(player).getResourceManager()) : Map.of();
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        Messages.writeOverrides(buf, statuses);
        JesNetwork.send(player, JesNetwork.OVERRIDES, buf);
    }

    /** Keeps an override whose original changed, or turns one off. */
    public static Component tableAction(ServerPlayer player, ResourceLocation id, int action) {
        return allowed(player, () -> action == JesNetwork.ACTION_KEEP
                ? LootOverrides.keep(Players.server(player).getResourceManager(), id).message()
                : LootOverrides.remove(id).message());
    }

    public static void onTableAction(ServerPlayer player, int requestId, ResourceLocation id, int action) {
        sendEditReply(player, requestId, tableAction(player, id, action), null);
    }

    /** What an unsaved edit would give, or what's wrong with it. */
    public record DraftOdds(Component problem, LootOdds odds) {
    }

    /**
     * Rolls an edit that isn't saved yet, so the editor can show what it would give. The editor only
     * shows its newest, so a player's earlier draft still rolling stops there, answered as skipped.
     */
    public static void draftOdds(ServerPlayer player, ResourceLocation id, String json, Consumer<DraftOdds> reply) {
        if (!PackToolsAccess.allowed(player)) {
            reply.accept(new DraftOdds(noPermission(), null));
            return;
        }
        Component problem = LootOverrides.check(id, json);
        if (problem != null) {
            reply.accept(new DraftOdds(problem, null));
            return;
        }
        LootRolls.Roller roller = new LootRolls.Roller(LootRolls.level(Players.server(player)), id, LootOverrides.parse(json), LootOdds.FULL_ROLLS, id.hashCode());
        UUID playerId = player.getUUID();
        Object draft = new Object();
        LATEST_DRAFT.put(playerId, draft);
        BooleanSupplier superseded = () -> LATEST_DRAFT.get(playerId) != draft;
        JesServer.rollInSlices(Players.server(player), roller, JesServer.ODDS_BUDGET_NANOS, superseded, (odds, keep) -> reply.accept(superseded.getAsBoolean()
                ? new DraftOdds(Component.translatable("screen.justenoughstructures.error.superseded"), null) : new DraftOdds(null, odds)));
    }

    /** One roll of an edit that isn't saved yet, or nothing if it can't be rolled. */
    public static List<ItemStack> draftRoll(ServerPlayer player, PackToolsCodecs.DraftRoll roll) {
        int size = Math.max(1, Math.min(roll.size(), JesServer.MAX_CONTAINER_SLOTS));
        if (!PackToolsAccess.allowed(player) || LootOverrides.check(roll.draft().id(), roll.draft().json()) != null) {
            return Collections.nCopies(size, ItemStack.EMPTY);
        }
        return LootRolls.fill(LootRolls.level(Players.server(player)), roll.draft().id(), LootOverrides.parse(roll.draft().json()), roll.seed(), size);
    }

    public static Component saveTable(ServerPlayer player, ResourceLocation id, String json) {
        return allowed(player, () -> LootOverrides.save(Players.server(player).getResourceManager(), id, json).message());
    }

    /**
     * Points one container in a template at another loot table, after checking the container is
     * really there and the table exists. It applies from the next /reload.
     */
    public static Component patchContainer(ServerPlayer player, ResourceLocation template, BlockPos pos, ResourceLocation table) {
        return allowed(player, () -> patchContainer(Players.server(player), template, pos, table));
    }

    private static Component patchContainer(MinecraftServer server, ResourceLocation template, BlockPos pos, ResourceLocation table) {
        Optional<StructureTemplate> loaded = server.getStructureManager().get(template);
        if (loaded.isEmpty()) {
            return Component.translatable("screen.justenoughstructures.container.no_template");
        }
        StructureTemplate.StructureBlockInfo container = null;
        for (StructureTemplate.Palette palette : ((StructureTemplateAccessor) loaded.get()).justenoughstructures$palettes()) {
            for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
                if (info.pos().equals(pos) && ContainerPatches.hasTable(info)) {
                    container = info;
                }
            }
        }
        if (container == null) {
            return Component.translatable("screen.justenoughstructures.container.not_there");
        }
        if (!LootOverrides.exists(server, table)) {
            return Component.translatable("screen.justenoughstructures.container.no_table", table.toString());
        }
        if (!ServerConfig.get().containerChanges()) {
            return Component.translatable("screen.justenoughstructures.container.turned_off");
        }
        // If the spot is already patched, keep the original that patch recorded.
        ContainerPatches.Patch existing = ContainerPatches.find(template, pos);
        String original = existing != null ? existing.original() : ContainerPatches.ownTable(template, pos, ContainerPatches.tableOf(container));
        return ContainerPatches.save(new ContainerPatches.Patch(template, pos, BuiltInRegistries.BLOCK.getKey(container.state().getBlock()), original, table)).message();
    }

    public static Component unpatchContainer(ServerPlayer player, ResourceLocation template, BlockPos pos) {
        return allowed(player, () -> ContainerPatches.remove(template, pos).message());
    }

    /**
     * Gives one spawner in a template another mob, or none when {@code mob} is empty, after checking
     * the spawner is really there and the mob is one a spawner can make. It applies from the next /reload.
     */
    public static Component patchSpawner(ServerPlayer player, ResourceLocation template, BlockPos pos, String mob) {
        return patchSpawner(player, template, pos, mob, null);
    }

    /**
     * The same, and makes the spawner {@code block}: a spawner or a trial spawner, or what it was in
     * its template. Null leaves it the block it's set to be now.
     */
    public static Component patchSpawner(ServerPlayer player, ResourceLocation template, BlockPos pos, String mob, ResourceLocation block) {
        return allowed(player, () -> patchSpawner(Players.server(player), template, pos, mob, block));
    }

    private static Component patchSpawner(MinecraftServer server, ResourceLocation template, BlockPos pos, String mob, ResourceLocation block) {
        Optional<StructureTemplate> loaded = server.getStructureManager().get(template);
        if (loaded.isEmpty()) {
            return Component.translatable("screen.justenoughstructures.container.no_template");
        }
        StructureTemplate.StructureBlockInfo spawner = null;
        for (StructureTemplate.Palette palette : ((StructureTemplateAccessor) loaded.get()).justenoughstructures$palettes()) {
            for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
                if (info.pos().equals(pos) && SpawnerPatches.isSpawner(info)) {
                    spawner = info;
                }
            }
        }
        if (spawner == null) {
            return Component.translatable("screen.justenoughstructures.spawner.not_there");
        }
        ResourceLocation id = mob.isEmpty() ? null : ResourceLocation.tryParse(mob);
        if (!mob.isEmpty() && (id == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(id) || !SpawnerPatches.spawnable(Regs.value(BuiltInRegistries.ENTITY_TYPE, id)))) {
            return Component.translatable("screen.justenoughstructures.spawner.not_a_mob", mob);
        }
        // If the spot is already patched, keep the original that patch recorded.
        SpawnerPatches.Patch existing = SpawnerPatches.find(template, pos);
        ResourceManager resources = server.getResourceManager();
        ResourceLocation own = existing != null ? existing.block() : SpawnerPatches.ownBlock(template, pos, spawner, resources);
        ResourceLocation target = block != null ? block : existing != null ? existing.target() : own;
        if (!target.equals(own) && !SpawnerPatches.canBecome(target)) {
            return Component.translatable("screen.justenoughstructures.spawner.cant_become", target.toString());
        }
        if (!ServerConfig.get().containerChanges()) {
            return Component.translatable("screen.justenoughstructures.spawner.turned_off");
        }
        String original = existing != null ? existing.original() : SpawnerPatches.ownMob(template, pos, spawner, resources);
        int others = existing != null ? existing.others() : SpawnerPatches.ownOthers(template, pos, spawner, resources);
        return SpawnerPatches.save(new SpawnerPatches.Patch(template, pos, own, original, others, id == null ? "" : id.toString(),
                target.equals(own) ? null : target)).message();
    }

    public static Component unpatchSpawner(ServerPlayer player, ResourceLocation template, BlockPos pos) {
        return allowed(player, () -> SpawnerPatches.remove(template, pos).message());
    }

    /** The files that make up a structure, for the file editor's list. */
    public static PackToolsCodecs.FilesReply filesFor(ServerPlayer player, ResourceLocation structure) {
        return PackToolsAccess.allowed(player) ? new PackToolsCodecs.FilesReply(StructureFileList.of(Players.server(player), structure), null)
                : new PackToolsCodecs.FilesReply(null, noPermission());
    }

    /**
     * With {@code links}, where each pool leads is sent too, and with {@code names}, what the files can
     * name. Both take reading that's done off the server thread, and the reply waits for it.
     */
    public static void onRequestFiles(ServerPlayer player, int requestId, ResourceLocation structure, boolean links, boolean names) {
        PackToolsCodecs.FilesReply reply = filesFor(player, structure);
        if (!links && !names || reply.files() == null) {
            sendFiles(player, requestId, reply);
            return;
        }
        MinecraftServer server = Players.server(player);
        CompletableFuture<List<PoolLinks.Link>> leads = links ? links(server, reply.files()) : CompletableFuture.completedFuture(List.of());
        CompletableFuture<List<ResourceLocation>> pieces = names ? pieceNames(server) : CompletableFuture.completedFuture(List.of());
        // One that can't be read leaves the map without lines or the fields without suggestions, not the list unsent.
        leads.handle((found, e) -> orNone(found, e, "where the pools lead")).thenCombine(pieces.handle((found, e) -> orNone(found, e, "the pieces' names")),
                (found, all) -> {
                    server.execute(() -> sendFiles(player, requestId, new PackToolsCodecs.FilesReply(
                            reply.files().with(names ? StructureFileList.names(server, all) : Map.of(), found), null)));
                    return null;
                });
    }

    private static <T> List<T> orNone(List<T> found, Throwable e, String what) {
        if (e != null) {
            JesLog.warnOnce("file-editor:" + what, "Couldn't read {} for the file editor", what, e);
        }
        return e == null ? found : List.of();
    }

    private static CompletableFuture<List<ResourceLocation>> pieceNames(MinecraftServer server) {
        if (pieceNames == null || pieceNames.isCompletedExceptionally()) {
            pieceNames = PieceSpots.pieces(server);
        }
        return pieceNames;
    }

    private static CompletableFuture<List<PoolLinks.Link>> links(MinecraftServer server, StructureFileList.Files files) {
        Set<ResourceLocation> pools = new TreeSet<>();
        files.rows().stream().filter(row -> row.kind() == StructureFiles.Kind.POOL).forEach(row -> pools.add(row.id()));
        int generation = LootIndexStore.generation();
        if (linksRead == null || linksRead.generation() != generation || !linksRead.pools().equals(pools) || linksRead.links().isCompletedExceptionally()) {
            linksRead = new LinksRead(generation, pools, PieceSpots.links(server, pools));
        }
        return linksRead.links();
    }

    private record LinksRead(int generation, Set<ResourceLocation> pools, CompletableFuture<List<PoolLinks.Link>> links) {
    }

    private static void sendFiles(ServerPlayer player, int requestId, PackToolsCodecs.FilesReply reply) {
        byte[] compressed = Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> PackToolsCodecs.writeFiles(buf, reply)));
        if (JesServer.maySend(player, compressed)) {
            JesServer.sendBlob(player, JesNetwork.KIND_FILES, requestId, compressed);
        }
    }

    /** One of a structure's files, as it is now and as the mods have it. */
    public static void onRequestFile(ServerPlayer player, int requestId, StructureFiles.Kind kind, ResourceLocation id) {
        ResourceManager resources = Players.server(player).getResourceManager();
        LootOverrides.View view = PackToolsAccess.allowed(player) ? StructureFiles.view(resources, kind, id) : null;
        PackToolsCodecs.FileReply reply = view != null
                ? new PackToolsCodecs.FileReply(new PackToolsCodecs.TableReply(view, null), StructureFiles.standing(resources, kind, id, view))
                : new PackToolsCodecs.FileReply(new PackToolsCodecs.TableReply(null, noPermission()), Standing.NONE);
        JesServer.sendBlob(player, JesNetwork.KIND_FILE, requestId, Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> PackToolsCodecs.writeFile(buf, reply))));
    }

    /** {@code was} is the {@link StructureFiles#fingerprint} of the file as the player opened it, so a newer save isn't lost. */
    public static Component saveFile(ServerPlayer player, StructureFiles.Kind kind, ResourceLocation id, String json, String was) {
        return allowed(player, () -> {
            if (!was.equals(StructureFiles.fingerprint(StructureFiles.view(Players.server(player).getResourceManager(), kind, id)))) {
                return Component.translatable("screen.justenoughstructures.files.changed_since");
            }
            Outcome saved = StructureFiles.save(Players.server(player).getResourceManager(), kind, id, json);
            if (!saved.done()) {
                return saved.message();
            }
            return Component.translatable("screen.justenoughstructures.files." + switch (StructureFiles.standing(Players.server(player).getResourceManager(), kind, id).use()) {
                case AFTER_RELOAD -> "saved_biomes";
                case AFTER_RELOAD_AND_REOPEN -> "saved_biomes_reopen";
                default -> "saved";
            });
        });
    }

    /** Gives a structure its own copy of a file it shares, as the player has changed it. The shared one stays as it's saved. */
    public static Component copyFile(ServerPlayer player, PackToolsCodecs.CopyDraft copy) {
        return allowed(player, () -> StructureFileList.copy(Players.server(player), copy.structure(), copy.kind(), copy.draft().id(), copy.draft().json()));
    }

    /** Keeps an edited file or turns its edit off. */
    public static Component fileAction(ServerPlayer player, Requests.FileAction asked) {
        return allowed(player, () -> {
            ResourceManager resources = Players.server(player).getResourceManager();
            if (!asked.was().equals(StructureFiles.fingerprint(StructureFiles.view(resources, asked.kind(), asked.id())))) {
                return Component.translatable("screen.justenoughstructures.files.changed_meanwhile");
            }
            return switch (asked.what()) {
                case JesNetwork.ACTION_KEEP -> StructureFiles.keep(resources, asked.kind(), asked.id()).message();
                case JesNetwork.ACTION_REMOVE -> {
                    Outcome removed = StructureFiles.remove(resources, asked.kind(), asked.id());
                    yield removed.done() && !asked.kind().reloads() ? Component.translatable("screen.justenoughstructures.files.removed") : removed.message();
                }
                default -> Component.translatable("screen.justenoughstructures.override.none");
            };
        });
    }

    public static void onFileAction(ServerPlayer player, Requests.FileAction asked) {
        sendEditReply(player, asked.requestId(), fileAction(player, asked), null);
    }

    /** Everything Pack tools shows, for a player allowed to use it. */
    public static void onRequestTools(ServerPlayer player) {
        if (!PackToolsAccess.allowed(player)) {
            return;
        }
        PackToolsState state = state(Players.server(player));
        JesServer.sendBlob(player, JesNetwork.KIND_TOOLS, 0, Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> PackToolsCodecs.writeTools(buf, state))));
    }

    public static void onSaveRules(ServerPlayer player, int requestId, ServerConfig.Settings settings) {
        sendEditReply(player, requestId, allowed(player, () -> saveHidden(Players.server(player), settings.hiddenStructures(), settings.hiddenMods())), null);
    }

    public static void onSaveStructure(ServerPlayer player, int requestId, ResourceLocation id, String notes, boolean secret) {
        sendEditReply(player, requestId, allowed(player, () -> saveStructure(Players.server(player), id, notes, secret)), null);
    }

    public static void onSaveName(ServerPlayer player, int requestId, ResourceLocation id, String language, String name) {
        sendEditReply(player, requestId, allowed(player, () -> saveName(Players.server(player), id, language, name)), null);
    }

    public static void onReload(ServerPlayer player, int requestId) {
        sendEditReply(player, requestId, allowed(player, () -> reload(Players.server(player))), null);
    }

    /**
     * Sends one palette of a piece as it's loaded now, for the choices' preview: with each change that fits
     * already in it, and each that doesn't left out. A change made for every palette shows the first.
     */
    public static void onRequestPiece(ServerPlayer player, int requestId, ResourceLocation template, int palette) {
        // Someone who can't use Pack tools gets no blocks, so their screen isn't left waiting.
        PackToolsCodecs.Piece piece = PackToolsAccess.allowed(player) ? piece(Players.server(player), template, palette)
                : new PackToolsCodecs.Piece(template, palette, Vec3i.ZERO, List.of());
        byte[] compressed = Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> PackToolsCodecs.writePiece(buf, piece)));
        // Within what may be sent to one player, as the browser's structures are.
        if (JesServer.maySend(player, compressed)) {
            JesServer.sendBlob(player, JesNetwork.KIND_PIECE, requestId, compressed);
        }
    }

    /**
     * Sends the containers and spawners in every structure's pieces, read off the server thread, or that
     * the loot index hasn't found the pieces yet. Someone who can't use Pack tools gets none.
     */
    public static void onRequestSpots(ServerPlayer player, int requestId) {
        MinecraftServer server = Players.server(player);
        if (!PackToolsAccess.allowed(player)) {
            sendSpots(player, requestId, PieceSpots.Spots.NONE);
            return;
        }
        Map<ResourceLocation, Set<ResourceLocation>> pieces = LootIndexStore.piecesByStructure();
        if (pieces == null) {
            sendSpots(player, requestId, PieceSpots.Spots.NOT_YET);
            return;
        }
        // Read once for everyone who asks, and again only when the pieces may have changed, or if it failed.
        int generation = LootIndexStore.generation();
        if (spotsRead == null || spotsRead.generation() != generation || !spotsRead.pieces().equals(pieces)
                || spotsRead.spots().isCompletedExceptionally()) {
            spotsRead = new SpotsRead(generation, pieces, PieceSpots.read(server, pieces));
        }
        spotsRead.spots().whenComplete((spots, e) -> server.execute(() -> {
            if (e != null) {
                JesLog.warnOnce("piece-spots", "Couldn't read the containers and spawners in the structures' pieces", e);
            }
            sendSpots(player, requestId, e != null ? PieceSpots.Spots.NONE : spots);
        }));
    }

    private record SpotsRead(int generation, Map<ResourceLocation, Set<ResourceLocation>> pieces, CompletableFuture<PieceSpots.Spots> spots) {
    }

    private static void sendSpots(ServerPlayer player, int requestId, PieceSpots.Spots spots) {
        byte[] compressed = Blobs.deflate(Blobs.toBytes(player.level().registryAccess(), buf -> PackToolsCodecs.writeSpots(buf, spots)));
        if (JesServer.maySend(player, compressed)) {
            JesServer.sendBlob(player, JesNetwork.KIND_SPOTS, requestId, compressed);
        }
    }

    /** One palette of a piece as it's loaded now, or no blocks if there's no such piece or palette, or it's too big to show. */
    public static PackToolsCodecs.Piece piece(MinecraftServer server, ResourceLocation template, int palette) {
        int index = Math.max(0, palette);
        Optional<StructureTemplate> loaded = LoadedPieces.during(server, () -> server.getStructureManager().get(template));
        List<StructureTemplate.Palette> palettes = loaded.map(each -> ((StructureTemplateAccessor) each).justenoughstructures$palettes()).orElse(List.of());
        Vec3i size = loaded.map(StructureTemplate::getSize).orElse(Vec3i.ZERO);
        if (index >= palettes.size() || size.getX() > StructureSnapshot.MAX_SIZE || size.getY() > StructureSnapshot.MAX_SIZE
                || size.getZ() > StructureSnapshot.MAX_SIZE) {
            return new PackToolsCodecs.Piece(template, palette, size, List.of());
        }
        List<PackToolsCodecs.PieceBlock> blocks = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info : palettes.get(index).blocks()) {
            blocks.add(new PackToolsCodecs.PieceBlock(info.pos(), info.state(), info.nbt() == null ? null : info.nbt().copy()));
        }
        return new PackToolsCodecs.Piece(template, palette, size, blocks);
    }

    /** Carries out Pack tools' choices for changes that no longer fit, then reloads so they're used at once. */
    public static Component choose(MinecraftServer server, List<Choices.Pick> picks) {
        Choices.Result result = Choices.apply(server.getStructureManager(), picks);
        if (result.done() > 0) {
            reload(server);
        }
        if (result.problem() != null) {
            return result.problem();
        }
        // None made, as each change was dealt with or changed since: nothing was reloaded.
        return result.done() > 0 ? Component.translatable("screen.justenoughstructures.choices.done", result.done())
                : Component.translatable("screen.justenoughstructures.choices.none_made");
    }

    public static void onContainerAction(ServerPlayer player, int requestId, ResourceLocation template, BlockPos pos, ResourceLocation table) {
        Component reply = table == null ? unpatchContainer(player, template, pos) : patchContainer(player, template, pos, table);
        sendEditReply(player, requestId, reply, null);
    }

    public static void onSpawnerAction(ServerPlayer player, int requestId, ResourceLocation template, BlockPos pos, String mob, ResourceLocation block) {
        Component reply = mob == null ? unpatchSpawner(player, template, pos) : patchSpawner(player, template, pos, mob, block);
        sendEditReply(player, requestId, reply, null);
    }

    /**
     * A part of an upload. Once it's all in, it's dealt with on the server thread. Every upload is a
     * Pack tools edit, so one from a player who can't use Pack tools is turned down before anything
     * is unpacked, and unpacking stops well short of filling the memory.
     */
    public static void onUploadPart(MinecraftServer server, ServerPlayer player, Blobs.Part part) {
        Uploads.Done done = Uploads.accept(player.getUUID(), part);
        if (done == null) {
            return;
        }
        server.execute(() -> {
            if (!PackToolsAccess.allowed(player)) {
                JesLog.warnOnce("upload-refused:" + player.getUUID(), "Ignoring an upload from {}, who can't use Pack tools", player.getName().getString());
                if (done.kind() == JesNetwork.KIND_DRAFT_ROLL) {
                    FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
                    buf.writeVarInt(done.requestId());
                    LootCodecs.writeItems(buf, List.of());
                    JesNetwork.send(player, JesNetwork.LOOT, buf);
                } else {
                    sendEditReply(player, done.requestId(), noPermission(), null);
                }
                return;
            }
            if (done.kind() == JesNetwork.KIND_DRAFT_ROLL) {
                PackToolsCodecs.DraftRoll roll;
                try {
                    roll = PackToolsCodecs.readDraftRoll(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(done.bytes(), Uploads.MOST_UNPACKED)));
                } catch (RuntimeException e) {
                    JesLog.warnOnce("upload:" + player.getUUID(), "Ignoring an upload from {} that didn't read: {}", player.getName().getString(), e.getMessage());
                    return;
                }
                FriendlyByteBuf buf = Blobs.buffer(server.registryAccess());
                buf.writeVarInt(done.requestId());
                LootCodecs.writeItems(buf, draftRoll(player, roll));
                JesNetwork.send(player, JesNetwork.LOOT, buf);
                return;
            }
            if (done.kind() == JesNetwork.KIND_UNDO_EDITS) {
                List<BlockPos> places;
                try {
                    places = PackToolsCodecs.readPlaces(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(done.bytes(), Uploads.MOST_UNPACKED)));
                } catch (RuntimeException e) {
                    JesLog.warnOnce("upload:" + player.getUUID(), "Ignoring an upload from {} that didn't read: {}", player.getName().getString(), e.getMessage());
                    return;
                }
                // The list is sent again after, so the screen shows what's left.
                EditSessions.Result undone = EditSessions.undo(player, places);
                sendEditReply(player, done.requestId(), undone.done() ? null : undone.message(), null);
                return;
            }
            if (done.kind() == JesNetwork.KIND_CHOICES) {
                List<Choices.Pick> picks;
                try {
                    picks = PackToolsCodecs.readChoices(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(done.bytes(), Uploads.MOST_UNPACKED)));
                } catch (RuntimeException e) {
                    JesLog.warnOnce("upload:" + player.getUUID(), "Ignoring an upload from {} that didn't read: {}", player.getName().getString(), e.getMessage());
                    return;
                }
                sendEditReply(player, done.requestId(), choose(server, picks), null);
                return;
            }
            if (done.kind() == JesNetwork.KIND_SAVE_FILE) {
                PackToolsCodecs.FileDraft file;
                try {
                    file = PackToolsCodecs.readFileDraft(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(done.bytes(), Uploads.MOST_UNPACKED)));
                } catch (RuntimeException e) {
                    JesLog.warnOnce("upload:" + player.getUUID(), "Ignoring an upload from {} that didn't read: {}", player.getName().getString(), e.getMessage());
                    sendEditReply(player, done.requestId(), Component.translatable("screen.justenoughstructures.files.invalid", String.valueOf(e.getMessage())), null);
                    return;
                }
                sendEditReply(player, done.requestId(), saveFile(player, file.kind(), file.draft().id(), file.draft().json(), file.was()), null);
                return;
            }
            if (done.kind() == JesNetwork.KIND_COPY_FILE) {
                PackToolsCodecs.CopyDraft copy;
                try {
                    copy = PackToolsCodecs.readCopyDraft(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(done.bytes(), Uploads.MOST_UNPACKED)));
                } catch (RuntimeException e) {
                    JesLog.warnOnce("upload:" + player.getUUID(), "Ignoring an upload from {} that didn't read: {}", player.getName().getString(), e.getMessage());
                    sendEditReply(player, done.requestId(), Component.translatable("screen.justenoughstructures.files.invalid", String.valueOf(e.getMessage())), null);
                    return;
                }
                sendEditReply(player, done.requestId(), copyFile(player, copy), null);
                return;
            }
            PackToolsCodecs.Draft draft;
            try {
                draft = PackToolsCodecs.readDraft(Blobs.fromBytes(server.registryAccess(), Blobs.inflate(done.bytes(), Uploads.MOST_UNPACKED)));
            } catch (RuntimeException e) {
                JesLog.warnOnce("upload:" + player.getUUID(), "Ignoring an upload from {} that didn't read: {}", player.getName().getString(), e.getMessage());
                return;
            }
            if (done.kind() == JesNetwork.KIND_DRAFT) {
                draftOdds(player, draft.id(), draft.json(), result -> sendEditReply(player, done.requestId(), result.problem(), result.odds()));
            } else if (done.kind() == JesNetwork.KIND_SAVE) {
                sendEditReply(player, done.requestId(), saveTable(player, draft.id(), draft.json()), null);
            }
        });
    }

    private static void sendEditReply(ServerPlayer player, int requestId, Component message, LootOdds odds) {
        FriendlyByteBuf buf = Blobs.buffer(player.level().registryAccess());
        Messages.writeEditReply(buf, new Messages.EditReply(requestId, message, odds));
        JesNetwork.send(player, JesNetwork.EDIT_REPLY, buf);
    }
}
