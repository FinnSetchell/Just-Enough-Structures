package com.finndog.justenoughstructures.network;

import com.finndog.justenoughstructures.overrides.StructureFiles;
import com.finndog.justenoughstructures.overrides.StructureNameFiles;
import com.finndog.justenoughstructures.server.ServerConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/**
 * The requests a client sends that carry more than their channel, each written and read in one
 * place: the client writes one with {@link Request#write}, and the server reads it back with the
 * record's {@code read}. Changing a field or the order needs a {@link JesNetwork#PROTOCOL} bump.
 */
public final class Requests {
    private Requests() {
    }

    /** A request with its channel and its bytes, the request id first. */
    public interface Request {
        ResourceLocation channel();

        void write(FriendlyByteBuf buf);
    }

    /** A structure, with the client's kept copy's version so an unchanged one needn't come again. */
    public record Capture(int requestId, ResourceLocation structure, long seed, boolean preview, long kept) implements Request {
        public static Capture read(FriendlyByteBuf buf) {
            return new Capture(buf.readVarInt(), buf.readResourceLocation(), buf.readLong(), buf.readBoolean(), buf.readLong());
        }

        @Override
        public ResourceLocation channel() {
            return JesNetwork.REQUEST_CAPTURE;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId);
            buf.writeResourceLocation(structure);
            buf.writeLong(seed);
            buf.writeBoolean(preview);
            buf.writeLong(kept);
        }
    }

    /** A container of {@code size} slots filled from a loot table with a seed. */
    public record Loot(int requestId, ResourceLocation table, long seed, int size) implements Request {
        public static Loot read(FriendlyByteBuf buf) {
            return new Loot(buf.readVarInt(), buf.readResourceLocation(), buf.readLong(), buf.readVarInt());
        }

        @Override
        public ResourceLocation channel() {
            return JesNetwork.REQUEST_LOOT;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId);
            buf.writeResourceLocation(table);
            buf.writeLong(seed);
            buf.writeVarInt(size);
        }
    }

    /** A loot table's odds. */
    public record Odds(int requestId, ResourceLocation table) implements Request {
        public static Odds read(FriendlyByteBuf buf) {
            return new Odds(buf.readVarInt(), buf.readResourceLocation());
        }

        @Override
        public ResourceLocation channel() {
            return JesNetwork.REQUEST_ODDS;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId);
            buf.writeResourceLocation(table);
        }
    }

    /** A loot table for the editor. */
    public record Table(int requestId, ResourceLocation table) implements Request {
        public static Table read(FriendlyByteBuf buf) {
            return new Table(buf.readVarInt(), buf.readResourceLocation());
        }

        @Override
        public ResourceLocation channel() {
            return JesNetwork.REQUEST_TABLE;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId);
            buf.writeResourceLocation(table);
        }
    }

    /** Keeps a table's override or turns it off: {@link JesNetwork#ACTION_KEEP} or {@link JesNetwork#ACTION_REMOVE}. */
    public record TableAction(int requestId, ResourceLocation table, int action) implements Request {
        public static TableAction read(FriendlyByteBuf buf) {
            return new TableAction(buf.readVarInt(), buf.readResourceLocation(), buf.readVarInt());
        }

        @Override
        public ResourceLocation channel() {
            return JesNetwork.TABLE_ACTION;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId);
            buf.writeResourceLocation(table);
            buf.writeVarInt(action);
        }
    }

    /** Points a container in a template at another loot table, or back at its own with a null {@code table}. */
    public record ContainerAction(int requestId, ResourceLocation template, BlockPos pos, ResourceLocation table) implements Request {
        public static ContainerAction read(FriendlyByteBuf buf) {
            int requestId = buf.readVarInt();
            ResourceLocation template = buf.readResourceLocation();
            BlockPos pos = buf.readBlockPos();
            return new ContainerAction(requestId, template, pos, buf.readBoolean() ? buf.readResourceLocation() : null);
        }

        @Override
        public ResourceLocation channel() {
            return JesNetwork.CONTAINER_ACTION;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId);
            buf.writeResourceLocation(template);
            buf.writeBlockPos(pos);
            buf.writeBoolean(table != null);
            if (table != null) {
                buf.writeResourceLocation(table);
            }
        }
    }

    /** Sets a spawner in a template to a mob ("" for none) and a {@code block}, or with a null mob undoes its change. */
    public record SpawnerAction(int requestId, ResourceLocation template, BlockPos pos, String mob, ResourceLocation block) implements Request {
        private static final int MAX_MOB = 256;

        public static SpawnerAction read(FriendlyByteBuf buf) {
            int requestId = buf.readVarInt();
            ResourceLocation template = buf.readResourceLocation();
            BlockPos pos = buf.readBlockPos();
            if (!buf.readBoolean()) {
                return new SpawnerAction(requestId, template, pos, null, null);
            }
            String mob = buf.readUtf(MAX_MOB);
            return new SpawnerAction(requestId, template, pos, mob, buf.readResourceLocation());
        }

        @Override
        public ResourceLocation channel() {
            return JesNetwork.SPAWNER_ACTION;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId);
            buf.writeResourceLocation(template);
            buf.writeBlockPos(pos);
            buf.writeBoolean(mob != null);
            if (mob != null) {
                buf.writeUtf(mob, MAX_MOB);
                buf.writeResourceLocation(block);
            }
        }
    }

    /** Sets the held compass searching for a structure. */
    public record Compass(int requestId, ResourceLocation structure) implements Request {
        public static Compass read(FriendlyByteBuf buf) {
            return new Compass(buf.readVarInt(), buf.readResourceLocation());
        }

        @Override
        public ResourceLocation channel() {
            return JesNetwork.REQUEST_COMPASS;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId);
            buf.writeResourceLocation(structure);
        }
    }

    /** Locates the nearest such structure, and with {@code teleport} moves the player there. */
    public record Locate(int requestId, ResourceLocation structure, boolean teleport) implements Request {
        public static Locate read(FriendlyByteBuf buf) {
            return new Locate(buf.readVarInt(), buf.readResourceLocation(), buf.readBoolean());
        }

        @Override
        public ResourceLocation channel() {
            return JesNetwork.REQUEST_LOCATE;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId);
            buf.writeResourceLocation(structure);
            buf.writeBoolean(teleport);
        }
    }

    /**
     * A Pack tools action on {@link JesNetwork#TOOLS_ACTION}: the request id, which action, then its
     * fields. {@link #read} gives null for an action this version doesn't know, which gets no reply.
     */
    public sealed interface ToolsAction extends Request permits SaveRules, SaveStructure, Reload, SaveName, Piece, Spots, Files, File, FileAction {
        int requestId();

        int action();

        void writeFields(FriendlyByteBuf buf);

        @Override
        default ResourceLocation channel() {
            return JesNetwork.TOOLS_ACTION;
        }

        @Override
        default void write(FriendlyByteBuf buf) {
            buf.writeVarInt(requestId());
            buf.writeVarInt(action());
            writeFields(buf);
        }

        static ToolsAction read(FriendlyByteBuf buf) {
            int requestId = buf.readVarInt();
            int action = buf.readVarInt();
            if (action == JesNetwork.TOOLS_RULES) {
                return new SaveRules(requestId, PackToolsCodecs.readSettings(buf));
            } else if (action == JesNetwork.TOOLS_STRUCTURE) {
                return new SaveStructure(requestId, buf.readResourceLocation(), buf.readUtf(PackToolsCodecs.MAX_NOTES), buf.readBoolean());
            } else if (action == JesNetwork.TOOLS_RELOAD) {
                return new Reload(requestId);
            } else if (action == JesNetwork.TOOLS_NAME) {
                return new SaveName(requestId, buf.readResourceLocation(), buf.readUtf(StructureNameFiles.MAX_LANGUAGE),
                        buf.readUtf(StructureNameFiles.MAX_NAME));
            } else if (action == JesNetwork.TOOLS_PIECE) {
                return new Piece(requestId, buf.readResourceLocation(), buf.readVarInt());
            } else if (action == JesNetwork.TOOLS_SPOTS) {
                return new Spots(requestId);
            } else if (action == JesNetwork.TOOLS_FILES) {
                return new Files(requestId, buf.readResourceLocation(), buf.readBoolean(), buf.readBoolean());
            } else if (action == JesNetwork.TOOLS_FILE) {
                return new File(requestId, buf.readEnum(StructureFiles.Kind.class), buf.readResourceLocation());
            } else if (action == JesNetwork.TOOLS_FILE_ACTION) {
                return new FileAction(requestId, buf.readEnum(StructureFiles.Kind.class), buf.readResourceLocation(), buf.readResourceLocation(), buf.readVarInt());
            }
            return null;
        }
    }

    /** Saves the server's rules. */
    public record SaveRules(int requestId, ServerConfig.Settings settings) implements ToolsAction {
        @Override
        public int action() {
            return JesNetwork.TOOLS_RULES;
        }

        @Override
        public void writeFields(FriendlyByteBuf buf) {
            PackToolsCodecs.writeSettings(buf, settings);
        }
    }

    /** Saves a structure's notes, cut to {@link PackToolsCodecs#MAX_NOTES}, and whether it's secret. */
    public record SaveStructure(int requestId, ResourceLocation id, String notes, boolean secret) implements ToolsAction {
        @Override
        public int action() {
            return JesNetwork.TOOLS_STRUCTURE;
        }

        @Override
        public void writeFields(FriendlyByteBuf buf) {
            buf.writeResourceLocation(id);
            buf.writeUtf(notes.length() > PackToolsCodecs.MAX_NOTES ? notes.substring(0, PackToolsCodecs.MAX_NOTES) : notes, PackToolsCodecs.MAX_NOTES);
            buf.writeBoolean(secret);
        }
    }

    /** Runs /reload. */
    public record Reload(int requestId) implements ToolsAction {
        @Override
        public int action() {
            return JesNetwork.TOOLS_RELOAD;
        }

        @Override
        public void writeFields(FriendlyByteBuf buf) {
        }
    }

    /** Sets a structure's name in one language, or removes it when blank. */
    public record SaveName(int requestId, ResourceLocation id, String language, String name) implements ToolsAction {
        @Override
        public int action() {
            return JesNetwork.TOOLS_NAME;
        }

        @Override
        public void writeFields(FriendlyByteBuf buf) {
            buf.writeResourceLocation(id);
            buf.writeUtf(language, StructureNameFiles.MAX_LANGUAGE);
            buf.writeUtf(name, StructureNameFiles.MAX_NAME);
        }
    }

    /** Asks for one palette of a piece as the server has it loaded; a change made for every palette shows the first. */
    public record Piece(int requestId, ResourceLocation template, int palette) implements ToolsAction {
        @Override
        public int action() {
            return JesNetwork.TOOLS_PIECE;
        }

        @Override
        public void writeFields(FriendlyByteBuf buf) {
            buf.writeResourceLocation(template);
            buf.writeVarInt(palette);
        }
    }

    /** Asks for the containers and spawners in every structure's pieces. */
    public record Spots(int requestId) implements ToolsAction {
        @Override
        public int action() {
            return JesNetwork.TOOLS_SPOTS;
        }

        @Override
        public void writeFields(FriendlyByteBuf buf) {
        }
    }

    /** Asks for the files that make up a structure, with {@code links} which of its pools lead where, and with {@code names} what they can name. */
    public record Files(int requestId, ResourceLocation structure, boolean links, boolean names) implements ToolsAction {
        @Override
        public int action() {
            return JesNetwork.TOOLS_FILES;
        }

        @Override
        public void writeFields(FriendlyByteBuf buf) {
            buf.writeResourceLocation(structure);
            buf.writeBoolean(links);
            buf.writeBoolean(names);
        }
    }

    /** Asks for one of a structure's files. */
    public record File(int requestId, StructureFiles.Kind kind, ResourceLocation id) implements ToolsAction {
        @Override
        public int action() {
            return JesNetwork.TOOLS_FILE;
        }

        @Override
        public void writeFields(FriendlyByteBuf buf) {
            buf.writeEnum(kind);
            buf.writeResourceLocation(id);
        }
    }

    /**
     * Keeps an edited file or turns its edit off, as {@link TableAction} does a loot table's, or with
     * {@link JesNetwork#ACTION_COPY} gives {@code structure} its own copy of it.
     */
    public record FileAction(int requestId, StructureFiles.Kind kind, ResourceLocation id, ResourceLocation structure, int what) implements ToolsAction {
        @Override
        public int action() {
            return JesNetwork.TOOLS_FILE_ACTION;
        }

        @Override
        public void writeFields(FriendlyByteBuf buf) {
            buf.writeEnum(kind);
            buf.writeResourceLocation(id);
            buf.writeResourceLocation(structure);
            buf.writeVarInt(what);
        }
    }
}
