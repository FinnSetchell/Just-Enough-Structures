package com.finndog.justenoughstructures.network;

import com.finndog.justenoughstructures.JustEnoughStructures;
import java.util.List;
import java.util.function.BiPredicate;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Channel ids and the hooks each loader fills in to actually send packets.
 *
 * <p>The client asks for things with small requests. Big replies (the structure list and captured
 * structures) come back as compressed blobs split into {@link #TRANSFER} parts, since a single
 * packet can't carry more than 1 MB.
 */
public final class JesNetwork {
    /**
     * Goes up when the wire format changes incompatibly. It's in every channel name except {@link #PRESENT},
     * so mismatched versions ignore each other instead of misreading.
     */
    public static final int PROTOCOL = 10;

    public static final ResourceLocation REQUEST_CATALOG = channel("request_catalog");
    public static final ResourceLocation REQUEST_CAPTURE = channel("request_capture");
    public static final ResourceLocation REQUEST_LOOT = channel("request_loot");
    public static final ResourceLocation REQUEST_ODDS = channel("request_odds");
    public static final ResourceLocation REQUEST_INDEX = channel("request_index");
    public static final ResourceLocation REQUEST_LOCATE = channel("request_locate");
    public static final ResourceLocation REQUEST_COMPASS = channel("request_compass");
    public static final ResourceLocation REQUEST_TABLE = channel("request_table");
    public static final ResourceLocation TABLE_ACTION = channel("table_action");
    public static final ResourceLocation CONTAINER_ACTION = channel("container_action");
    public static final ResourceLocation SPAWNER_ACTION = channel("spawner_action");
    /** Parts of a client payload too big for one packet, like an edited loot table. */
    public static final ResourceLocation UPLOAD = channel("upload");

    public static final ResourceLocation TRANSFER = channel("transfer");
    public static final ResourceLocation LOOT = channel("loot");
    public static final ResourceLocation ODDS = channel("odds");
    public static final ResourceLocation INDEX_PROGRESS = channel("index_progress");
    public static final ResourceLocation LOCATE = channel("locate");
    public static final ResourceLocation SETTINGS = channel("settings");
    public static final ResourceLocation EDIT_REPLY = channel("edit_reply");
    /** Asks which loot tables have an override, and the reply: each table and its status. */
    public static final ResourceLocation REQUEST_OVERRIDES = channel("request_overrides");
    public static final ResourceLocation OVERRIDES = channel("overrides");
    /** Asks for everything Pack tools shows, which comes back as a {@link #KIND_TOOLS} transfer. */
    public static final ResourceLocation REQUEST_TOOLS = channel("request_tools");
    /** Opens a player's browser, on a structure if one is given, for /jes open. */
    public static final ResourceLocation OPEN_BROWSER = channel("open_browser");
    /** Pack tools actions: saving the server's rules or a structure's notes or name, or running /reload. */
    public static final ResourceLocation TOOLS_ACTION = channel("tools_action");
    /** The outlines of the pieces in the edit plot a player is in, or none when they leave it. */
    public static final ResourceLocation EDIT_BOXES = channel("edit_boxes");
    /** Whether the structure voids in the edit plot a player is in are drawn, and whether clicks stop at them. */
    public static final ResourceLocation EDIT_VOIDS = channel("edit_voids");
    /** What the bar along the top shows while a player edits a structure, or nothing when they stop. */
    public static final ResourceLocation EDIT_BAR = channel("edit_bar");
    /** A loot container right-clicked in an edit plot, for the player's game to show instead of opening it. */
    public static final ResourceLocation EDIT_CONTAINER = channel("edit_container");
    /** A spawner or trial spawner right-clicked in an edit plot, for the player's game to show. */
    public static final ResourceLocation EDIT_SPAWNER = channel("edit_spawner");

    /**
     * Never used for sending. Its name has no protocol number, so every JES version shares it. NeoForge
     * only lists channels both sides have, so this one shows that the server runs some version of JES.
     */
    public static final ResourceLocation PRESENT = JustEnoughStructures.id("present");

    /** Every channel the server sends on, for loaders that register each one up front, on both sides. */
    public static final List<ResourceLocation> CLIENTBOUND = List.of(TRANSFER, LOOT, ODDS, INDEX_PROGRESS, LOCATE, SETTINGS, EDIT_REPLY,
            OVERRIDES, OPEN_BROWSER, EDIT_BOXES, EDIT_VOIDS, EDIT_BAR, EDIT_CONTAINER, EDIT_SPAWNER);

    public static final int KIND_CATALOG = 0;
    public static final int KIND_CAPTURE = 1;
    public static final int KIND_INDEX = 2;
    public static final int KIND_TABLE = 3;
    /** Uploads: an edited loot table to roll, and one to save. */
    public static final int KIND_DRAFT = 4;
    public static final int KIND_SAVE = 5;
    public static final int KIND_TOOLS = 6;
    /** An upload: an edited loot table to fill one container from, answered like {@link #LOOT}. */
    public static final int KIND_DRAFT_ROLL = 7;
    /** Reply to a capture request when the client's kept copy is still current. */
    public static final int KIND_SAME = 8;
    /** The changes in the edit plot a player is in, for the list they look over before saving. */
    public static final int KIND_EDIT_CHANGES = 9;
    /** An upload: Pack tools' choices for changes that no longer fit after an update, made all at once before a /reload. */
    public static final int KIND_CHOICES = 10;
    /** One palette of a structure piece as the server has it loaded, for the choices' preview. */
    public static final int KIND_PIECE = 11;
    /**
     * An upload: places in the player's edit plot whose changes are undone, from the Your changes list.
     * An upload, as a row can hold more places than one packet can.
     */
    public static final int KIND_UNDO_EDITS = 12;
    /** The containers and spawners in every structure's pieces, for Pack tools' Not edited lists. */
    public static final int KIND_SPOTS = 13;
    /** The files that make up a structure, for the file editor's list. */
    public static final int KIND_FILES = 14;
    /** One of a structure's files, as the mods have it and as it's edited. */
    public static final int KIND_FILE = 15;
    /** An upload: an edited structure file to save. */
    public static final int KIND_SAVE_FILE = 16;
    /** An upload: a structure file as it's being changed, for a structure to have as its own copy. */
    public static final int KIND_COPY_FILE = 18;

    /** Actions for {@link #TABLE_ACTION}. */
    public static final int ACTION_KEEP = 0;
    public static final int ACTION_REMOVE = 1;

    /** Actions for {@link #TOOLS_ACTION}. */
    public static final int TOOLS_RULES = 0;
    public static final int TOOLS_STRUCTURE = 1;
    public static final int TOOLS_RELOAD = 2;
    /** Sets a structure's name in one language, or removes it. */
    public static final int TOOLS_NAME = 3;
    /** Asks for one palette of a piece, which comes back as a {@link #KIND_PIECE} transfer. */
    public static final int TOOLS_PIECE = 4;
    /** Asks for the containers and spawners in every structure's pieces, which come back as a {@link #KIND_SPOTS} transfer. */
    public static final int TOOLS_SPOTS = 5;
    /** Asks for the files that make up a structure, which come back as a {@link #KIND_FILES} transfer. */
    public static final int TOOLS_FILES = 6;
    /** Asks for one of those files, which comes back as a {@link #KIND_FILE} transfer. */
    public static final int TOOLS_FILE = 7;
    /** Keeps an edited file or turns the edit off. */
    public static final int TOOLS_FILE_ACTION = 8;

    /** What a server can do that one of the same {@link #PROTOCOL} may not, in its settings. */
    public static final int FEATURE_FILE_EDITOR = 1;

    private static ServerSender serverSender = (player, channel, buf) -> {
    };
    private static BiPredicate<ServerPlayer, ResourceLocation> serverCanSend = (player, channel) -> false;

    private JesNetwork() {
    }

    private static ResourceLocation channel(String name) {
        return JustEnoughStructures.id("v" + PROTOCOL + "/" + name);
    }

    /** Whether a channel belongs to any JES version, to tell a server on another version from one without JES. */
    public static boolean isJesChannel(ResourceLocation channel) {
        return channel.getNamespace().equals(JustEnoughStructures.MOD_ID);
    }

    public static void setServerSender(ServerSender sender) {
        serverSender = sender;
    }

    /** The current sender, so a test can restore it after replacing it. */
    public static ServerSender serverSender() {
        return serverSender;
    }

    public static void setServerCanSend(BiPredicate<ServerPlayer, ResourceLocation> canSend) {
        serverCanSend = canSend;
    }

    /** The current check, so a test can restore it after replacing it. */
    public static BiPredicate<ServerPlayer, ResourceLocation> serverCanSend() {
        return serverCanSend;
    }

    /** Whether the player's client listens on this channel, which means it runs JES with the same protocol. */
    public static boolean canSend(ServerPlayer player, ResourceLocation channel) {
        try {
            return serverCanSend.test(player, channel);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static void send(ServerPlayer player, ResourceLocation channel, FriendlyByteBuf buf) {
        serverSender.send(player, channel, buf);
    }

    @FunctionalInterface
    public interface ServerSender {
        void send(ServerPlayer player, ResourceLocation channel, FriendlyByteBuf buf);
    }
}
