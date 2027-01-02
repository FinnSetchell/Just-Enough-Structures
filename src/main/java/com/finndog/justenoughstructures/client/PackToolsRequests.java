package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.PackToolsCodecs;
import com.finndog.justenoughstructures.network.Requests;
import com.finndog.justenoughstructures.overrides.Choices;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureNameFiles;
import com.finndog.justenoughstructures.server.PackToolsState;
import com.finndog.justenoughstructures.server.PieceSpots;
import com.finndog.justenoughstructures.server.ServerConfig;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Pack tools' requests: its state, saving rules, notes and names, loot table edits and changed
 * containers and spawners. Client thread only, like {@link ClientRequests}.
 */
public final class PackToolsRequests {
    private static boolean packTools;
    private static int features;
    private static Map<ResourceLocation, LootOverrides.Status> overrides = Map.of();
    private static int nextUploadId = 1;
    private static final Map<Integer, CompletableFuture<PackToolsCodecs.TableReply>> TABLES = new HashMap<>();
    private static final Map<Integer, CompletableFuture<PackToolsCodecs.FileReply>> OPENED = new HashMap<>();
    private static final Map<Integer, CompletableFuture<PackToolsCodecs.Piece>> PIECES = new HashMap<>();
    private static final Map<Integer, CompletableFuture<EditReply>> EDITS = new HashMap<>();
    private static final Map<Integer, CompletableFuture<PieceSpots.Spots>> SPOTS = new HashMap<>();
    private static final Map<Integer, CompletableFuture<PackToolsCodecs.FilesReply>> FILES = new HashMap<>();
    /** The containers and spawners in the structures' pieces: asked for once, then kept until the loot index changes. */
    private static CompletableFuture<PieceSpots.Spots> spots;
    private static int spotsFor;
    /** Pending request for the Pack tools state, and the last state received. */
    private static CompletableFuture<PackToolsState> tools;
    private static PackToolsState lastTools;

    private PackToolsRequests() {
    }

    /** The server's reply to an edit: a message, and for a draft, the odds it would give. */
    public record EditReply(Component message, LootOdds odds) {
    }

    /** Forgets everything Pack tools had from the server, as on leaving it. */
    static void reset() {
        packTools = false;
        features = 0;
        overrides = Map.of();
        ClientRequests.cancelAll(TABLES);
        ClientRequests.cancelAll(OPENED);
        ClientRequests.cancelAll(EDITS);
        ClientRequests.cancelAll(PIECES);
        ClientRequests.cancelAll(FILES);
        fileNames = Map.of();
        ClientRequests.cancelAll(SPOTS);
        spots = null;
        if (tools != null) {
            tools.cancel(false);
        }
        tools = null;
        lastTools = null;
    }

    /** Asks for everything Pack tools shows: the server's rules, edited tables, changed containers and more. */
    public static CompletableFuture<PackToolsState> tools() {
        if (tools == null || tools.isDone()) {
            tools = new CompletableFuture<>();
            ClientRequests.send(JesNetwork.REQUEST_TOOLS, buf -> {
            });
        }
        return tools;
    }

    /** The last Pack tools state received, or null if none has arrived. */
    public static PackToolsState lastTools() {
        return lastTools;
    }

    /** Saves the server's rules to server.json5. They apply at once, except using changed containers and spawners, which waits for /reload. */
    public static CompletableFuture<EditReply> saveRules(ServerConfig.Settings settings) {
        return ClientRequests.ask(EDITS, id -> ClientRequests.send(new Requests.SaveRules(id, settings)));
    }

    /** Saves what players are told about a structure: its notes, and whether it's secret. Applies at once. */
    public static CompletableFuture<EditReply> saveStructure(ResourceLocation id, String notes, boolean secret) {
        return ClientRequests.ask(EDITS, requestId -> ClientRequests.send(new Requests.SaveStructure(requestId, id, notes, secret)));
    }

    /** Sets a structure's name in one language, or removes it when blank. Applies at once. */
    public static CompletableFuture<EditReply> saveName(ResourceLocation id, String language, String name) {
        if (!StructureNameFiles.isLanguage(language)) {
            return CompletableFuture.completedFuture(new EditReply(Component.translatable("screen.justenoughstructures.tools.no_language", language), null));
        }
        String kept = StructureNameFiles.tidy(name);
        return ClientRequests.ask(EDITS, requestId -> ClientRequests.send(new Requests.SaveName(requestId, id, language, kept)));
    }

    /** Runs /reload on the server, which Pack tools users can do even without the command. */
    public static CompletableFuture<EditReply> reloadServer() {
        return ClientRequests.ask(EDITS, id -> ClientRequests.send(new Requests.Reload(id)));
    }

    /** Asks which loot tables have an override, for players who can edit them. The answer marks them in the browser. */
    public static void requestOverrides() {
        if (ClientRequests.serverSupported() && canUsePackTools()) {
            ClientRequests.send(JesNetwork.REQUEST_OVERRIDES, buf -> {
            });
        }
    }

    public static void onOverrides(Map<ResourceLocation, LootOverrides.Status> statuses) {
        overrides = Map.copyOf(statuses);
    }

    /** The status of a loot table's override, or null if it isn't edited or this player can't edit loot. */
    public static LootOverrides.Status overrideStatus(String table) {
        ResourceLocation id = table == null ? null : ResourceLocation.tryParse(table);
        return id == null ? null : overrides.get(id);
    }

    /** Whether the server lets this player use Pack tools: edit loot tables and chests, hide structures and change its settings. */
    public static boolean canUsePackTools() {
        return packTools;
    }

    /** Whether the server's settings let this player use Pack tools. */
    static void allow(boolean allowed, int serverFeatures) {
        packTools = allowed;
        features = serverFeatures;
    }

    /** Whether the server can do something one with an older JES can't, like {@link JesNetwork#FEATURE_FILE_EDITOR}. */
    public static boolean serverHas(int feature) {
        return (features & feature) != 0;
    }

    /**
     * Whether the browser shows Pack tools: its button, the popup's icons and the marks on edited
     * tables. Not for players who can't use it, nor for those who've hidden it in the settings.
     */
    public static boolean showsPackTools() {
        return packTools && !ClientState.hidePackTools;
    }

    /** A loot table for the editor: as it is now, as the mods have it, and whether it's overridden. */
    public static CompletableFuture<PackToolsCodecs.TableReply> table(ResourceLocation id) {
        return ClientRequests.ask(TABLES, requestId -> ClientRequests.send(new Requests.Table(requestId, id)));
    }

    /**
     * Undoes the changes at these places in the player's edit plot; the list of changes comes again
     * after. The reply has no message when it's done, and says why not when it isn't.
     */
    public static CompletableFuture<EditReply> undoEdits(List<BlockPos> places) {
        return ClientRequests.ask(EDITS, requestId -> sendUpload(JesNetwork.KIND_UNDO_EDITS, requestId, buf -> PackToolsCodecs.writePlaces(buf, places)));
    }

    /**
     * The containers and spawners in every structure's pieces, or null while they're on their way. Asked
     * for the first time this is called, and again once the loot index has changed, as a /reload or an
     * update can change the pieces.
     */
    public static PieceSpots.Spots spots() {
        if (spots == null || spotsFor != FoundIn.changes()) {
            spotsFor = FoundIn.changes();
            spots = ClientRequests.ask(SPOTS, requestId -> ClientRequests.send(new Requests.Spots(requestId)));
        }
        return spots.getNow(null);
    }

    static void onSpots(int requestId, FriendlyByteBuf buf) {
        ClientRequests.answer(SPOTS, requestId, PackToolsCodecs.readSpots(buf));
    }

    /** Gets one palette of a piece as the server has it loaded, for the choices' preview. */
    public static CompletableFuture<PackToolsCodecs.Piece> piece(ResourceLocation template, int palette) {
        return ClientRequests.ask(PIECES, requestId -> ClientRequests.send(new Requests.Piece(requestId, template, palette)));
    }

    /** Sends the choices for changes that no longer fit, all at once; the server reloads once it has made them. */
    public static CompletableFuture<EditReply> choose(List<Choices.Pick> picks) {
        return ClientRequests.ask(EDITS, requestId -> sendUpload(JesNetwork.KIND_CHOICES, requestId, buf -> PackToolsCodecs.writeChoices(buf, picks)));
    }

    /** What a structure's files can name that only the server knows, from the last list of files it sent. */
    private static Map<String, List<ResourceLocation>> fileNames = Map.of();

    /** After a /reload there may be other pieces, so the next list asks for them again. */
    static void forgetFileNames() {
        fileNames = Map.of();
    }

    public static List<ResourceLocation> fileNames(String key) {
        return fileNames.getOrDefault(key, List.of());
    }

    /** The files that make up a structure, for the file editor's list, and with {@code links} which pools lead where, for its map. */
    public static CompletableFuture<PackToolsCodecs.FilesReply> files(ResourceLocation structure, boolean links) {
        return ClientRequests.ask(FILES, requestId -> ClientRequests.send(new Requests.Files(requestId, structure, links, fileNames.isEmpty())));
    }

    static void onFiles(int requestId, FriendlyByteBuf buf) {
        PackToolsCodecs.FilesReply reply = PackToolsCodecs.readFiles(buf);
        if (reply.files() != null) {
            if (!reply.files().names().isEmpty()) {
                fileNames = reply.files().names();
            }
        }
        ClientRequests.answer(FILES, requestId, reply);
    }

    /** One of a structure's files, as {@link #table} gets a loot table. */
    public static CompletableFuture<PackToolsCodecs.FileReply> file(StructureFiles.Kind kind, ResourceLocation id) {
        return ClientRequests.ask(OPENED, requestId -> ClientRequests.send(new Requests.File(requestId, kind, id)));
    }

    /** Saves an edited structure file, opened as {@code was}. The reply says when it's used. */
    public static CompletableFuture<EditReply> saveFile(StructureFiles.Kind kind, ResourceLocation id, String json, LootOverrides.View was) {
        return ClientRequests.ask(EDITS, requestId -> sendUpload(JesNetwork.KIND_SAVE_FILE, requestId, buf -> PackToolsCodecs.writeFileDraft(buf, kind, StructureFiles.fingerprint(was), id, json)));
    }

    /** Gives {@code structure} its own copy of a file it shares, holding {@code json}. */
    public static CompletableFuture<EditReply> copyFile(StructureFiles.Kind kind, ResourceLocation id, ResourceLocation structure, String json) {
        return ClientRequests.ask(EDITS, requestId -> sendUpload(JesNetwork.KIND_COPY_FILE, requestId, buf -> PackToolsCodecs.writeCopyDraft(buf, kind, structure, id, json)));
    }

    /** Keeps an edited file or turns its edit off, unless it's been saved again since it was {@code seen}. */
    public static CompletableFuture<EditReply> fileAction(StructureFiles.Kind kind, ResourceLocation id, LootOverrides.View seen, int action) {
        return ClientRequests.ask(EDITS, requestId -> ClientRequests.send(new Requests.FileAction(requestId, kind, id, StructureFiles.fingerprint(seen), action)));
    }

    /** Gets the odds of an edit that isn't saved yet. */
    public static CompletableFuture<EditReply> draftOdds(ResourceLocation id, String json) {
        return upload(JesNetwork.KIND_DRAFT, id, json);
    }

    /** Saves an edit as an override. It applies after /reload. */
    public static CompletableFuture<EditReply> saveTable(ResourceLocation id, String json) {
        return upload(JesNetwork.KIND_SAVE, id, json);
    }

    /** Keeps an override whose original changed, or turns one off. */
    public static CompletableFuture<EditReply> tableAction(ResourceLocation id, int action) {
        return ClientRequests.ask(EDITS, requestId -> ClientRequests.send(new Requests.TableAction(requestId, id, action)));
    }

    /** Points a container in a template at another loot table, or back at its original one when {@code table} is null. */
    public static CompletableFuture<EditReply> containerAction(ResourceLocation template, BlockPos pos, ResourceLocation table) {
        return ClientRequests.ask(EDITS, id -> ClientRequests.send(new Requests.ContainerAction(id, template, pos, table)));
    }

    /** Undoes the change to a spawner in a template. */
    public static CompletableFuture<EditReply> undoSpawner(ResourceLocation template, BlockPos pos) {
        return spawnerAction(template, pos, null, null);
    }

    /**
     * Sets the mob of a spawner in a template ("" for none) and its {@code block}, a spawner or a
     * trial spawner. A null mob undoes the change.
     */
    public static CompletableFuture<EditReply> spawnerAction(ResourceLocation template, BlockPos pos, String mob, ResourceLocation block) {
        return ClientRequests.ask(EDITS, id -> ClientRequests.send(new Requests.SpawnerAction(id, template, pos, mob, block)));
    }

    /** Fills a container of {@code size} slots from an edit that isn't saved yet, as {@link ClientRequests#loot} does from a saved table. */
    public static CompletableFuture<List<ItemStack>> draftRoll(ResourceLocation id, String json, long seed, int size) {
        return ClientRequests.askLoot(requestId -> sendUpload(JesNetwork.KIND_DRAFT_ROLL, requestId, buf -> PackToolsCodecs.writeDraftRoll(buf, id, json, seed, size)));
    }

    private static CompletableFuture<EditReply> upload(int kind, ResourceLocation id, String json) {
        return ClientRequests.ask(EDITS, requestId -> sendUpload(kind, requestId, buf -> PackToolsCodecs.writeDraft(buf, id, json)));
    }

    /** Sends a payload that may not fit in one packet, compressed and split into parts. */
    private static void sendUpload(int kind, int requestId, Consumer<FriendlyByteBuf> writer) {
        byte[] compressed = Blobs.deflate(Blobs.toBytes(ClientRequests.registries(), writer::accept));
        List<byte[]> parts = Blobs.split(compressed, Blobs.UPLOAD_PART_SIZE);
        int transferId = nextUploadId++;
        for (int i = 0; i < parts.size(); i++) {
            Blobs.Part part = new Blobs.Part(transferId, kind, requestId, i, parts.size(), parts.get(i));
            ClientRequests.send(JesNetwork.UPLOAD, part::write);
        }
    }

    public static void onEditReply(int requestId, Component message, LootOdds odds) {
        ClientRequests.answer(EDITS, requestId, new EditReply(message, odds == null ? null : odds.shown()));
    }

    /** Everything Pack tools shows, as the server sent it. */
    static void onTools(FriendlyByteBuf buf) {
        lastTools = PackToolsCodecs.readTools(buf);
        if (tools != null) {
            tools.complete(lastTools);
        }
    }

    /** A loot table for the editor, for the request with this id. */
    static void onPiece(int requestId, FriendlyByteBuf buf) {
        CompletableFuture<PackToolsCodecs.Piece> future = PIECES.remove(requestId);
        if (future != null) {
            future.complete(PackToolsCodecs.readPiece(buf));
        }
    }

    static void onTable(int requestId, FriendlyByteBuf buf) {
        CompletableFuture<PackToolsCodecs.TableReply> future = TABLES.remove(requestId);
        if (future != null) {
            future.complete(PackToolsCodecs.readTable(buf));
        }
    }

    static void onFile(int requestId, FriendlyByteBuf buf) {
        CompletableFuture<PackToolsCodecs.FileReply> future = OPENED.remove(requestId);
        if (future != null) {
            future.complete(PackToolsCodecs.readFile(buf));
        }
    }
}
