package com.finndog.justenoughstructures.server;

import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.Messages;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /jes open [structure]}: opens the browser, on a structure if one is named. Anyone can use
 * it, so guidebooks and chat links can point players at a structure.
 *
 * <p>{@code /jes reload [loot]}: builds again what JES keeps on the server, or with {@code loot} only
 * the loot index and loot chances, kept on disk too, for when they don't show a change. For those who
 * can use Pack tools, and the server console. Not while Pack tools has changes waiting for a /reload,
 * as changed containers and spawners only take effect with one, and the index would be built from
 * changes the structures don't have yet.
 *
 * <p>{@code /jes edit load <structure>} and {@code /jes edit leave}: edit a structure in the edit
 * dimension, and go back. {@code /jes edit save}, {@code discard}, {@code status} and
 * {@code jigsaws unlock|lock}, {@code reroll [seed]}, {@code boxes on|off} and {@code voids show|hide|hitbox on|off} work on the structure
 * being edited, and {@code help} shows them all as chat buttons ({@link EditHelp}). For those who can
 * use Pack tools. See {@link EditSessions}.
 */
public final class JesCommands {
    private JesCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("jes")
                .then(Commands.literal("open")
                        .executes(context -> open(context.getSource(), null))
                        .then(Commands.argument("structure", ResourceLocationArgument.id())
                                //? if >=26.4 {
                                /*// From 26.4 a suggestion must be one of the game's kinds: this one asks the server.
                                .suggests(net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, context, builder) ->
                                        SuggestionContext.suggestResource(visible(server), builder)))
                                *///?} else {
                                .suggests((context, builder) -> SharedSuggestionProvider.suggestResource(
                                        visible(context.getSource().getServer()), builder))
                                //?}
                                .executes(context -> open(context.getSource(), ResourceLocationArgument.getId(context, "structure")))))
                .then(Commands.literal("reload")
                        //? if <26.4 {
                        .requires(JesCommands::mayReload)
                        //?}
                        .executes(context -> reload(context.getSource(), true))
                        .then(Commands.literal("loot")
                                .executes(context -> reload(context.getSource(), false))))
                .then(Commands.literal("edit")
                        //? if <26.4 {
                        .requires(source -> source.getPlayer() != null)
                        //?}
                        // Open to anyone editing, so someone who's lost Pack tools can still leave.
                        .then(Commands.literal("leave")
                                .executes(context -> reply(context.getSource(), EditSessions.leave(context.getSource().getPlayerOrException()))))
                        .then(Commands.literal("status")
                                .executes(context -> reply(context.getSource(), EditSessions.status(context.getSource().getPlayerOrException()))))
                        .then(Commands.literal("save")
                                //? if <26.4 {
                                .requires(JesCommands::mayEdit)
                                //?}
                                .executes(gated(context -> save(context.getSource()))))
                        .then(Commands.literal("discard")
                                //? if <26.4 {
                                .requires(JesCommands::mayEdit)
                                //?}
                                .executes(gated(context -> reply(context.getSource(), EditSessions.discard(context.getSource().getPlayerOrException())))))
                        .then(Commands.literal("help")
                                //? if <26.4 {
                                .requires(JesCommands::mayEdit)
                                //?}
                                .executes(gated(context -> help(context.getSource()))))
                        .then(Commands.literal("reroll")
                                //? if <26.4 {
                                .requires(JesCommands::mayEdit)
                                //?}
                                .executes(gated(context -> reply(context.getSource(), EditSessions.reroll(context.getSource().getPlayerOrException(), null))))
                                //? if >=26.4 {
                                /*// From 26.4 an argument must be one of the game's own kinds.
                                .then(Commands.argument("seed", net.minecraft.commands.arguments.LongArgument.longArg())
                                *///?} else {
                                .then(Commands.argument("seed", LongArgumentType.longArg())
                                //?}
                                        .executes(gated(context -> reply(context.getSource(),
                                                EditSessions.reroll(context.getSource().getPlayerOrException(), LongArgumentType.getLong(context, "seed")))))))
                        .then(Commands.literal("boxes")
                                //? if <26.4 {
                                .requires(JesCommands::mayEdit)
                                //?}
                                .then(Commands.literal("on")
                                        .executes(gated(context -> reply(context.getSource(), EditSessions.boxes(context.getSource().getPlayerOrException(), true)))))
                                .then(Commands.literal("off")
                                        .executes(gated(context -> reply(context.getSource(), EditSessions.boxes(context.getSource().getPlayerOrException(), false))))))
                        .then(Commands.literal("voids")
                                //? if <26.4 {
                                .requires(JesCommands::mayEdit)
                                //?}
                                .then(Commands.literal("show")
                                        .executes(gated(context -> reply(context.getSource(), EditSessions.showVoids(context.getSource().getPlayerOrException(), true)))))
                                .then(Commands.literal("hide")
                                        .executes(gated(context -> reply(context.getSource(), EditSessions.showVoids(context.getSource().getPlayerOrException(), false)))))
                                .then(Commands.literal("hitbox")
                                        .then(Commands.literal("on")
                                                .executes(gated(context -> reply(context.getSource(), EditSessions.voidHitbox(context.getSource().getPlayerOrException(), true)))))
                                        .then(Commands.literal("off")
                                                .executes(gated(context -> reply(context.getSource(), EditSessions.voidHitbox(context.getSource().getPlayerOrException(), false)))))))
                        .then(Commands.literal("jigsaws")
                                //? if <26.4 {
                                .requires(JesCommands::mayEdit)
                                //?}
                                .then(Commands.literal("unlock")
                                        .executes(gated(context -> reply(context.getSource(), EditSessions.jigsaws(context.getSource().getPlayerOrException(), true)))))
                                .then(Commands.literal("lock")
                                        .executes(gated(context -> reply(context.getSource(), EditSessions.jigsaws(context.getSource().getPlayerOrException(), false))))))
                        // Under load, so the suggestions after /jes edit are the commands, not every structure.
                        .then(Commands.literal("load")
                                //? if <26.4 {
                                .requires(JesCommands::mayEdit)
                                //?}
                                .then(Commands.argument("structure", ResourceLocationArgument.id())
                                        //? if >=26.4 {
                                        /*.suggests(net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, context, builder) ->
                                                SuggestionContext.suggestResource(server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet(), builder)))
                                        *///?} else {
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggestResource(
                                                context.getSource().getServer().registryAccess().registryOrThrow(Registries.STRUCTURE).keySet(), builder))
                                        //?}
                                        .executes(context -> edit(context.getSource(), ResourceLocationArgument.getId(context, "structure")))))));
    }

    /**
     * An edit command, which from 26.4 checks Pack tools access itself: the game no longer takes a rule of
     * the mod's own on a command, so there it's sent to everyone and turns away those who can't edit.
     */
    private static com.mojang.brigadier.Command<CommandSourceStack> gated(com.mojang.brigadier.Command<CommandSourceStack> command) {
        //? if >=26.4 {
        /*return context -> {
            if (!mayEdit(context.getSource())) {
                context.getSource().sendFailure(Component.translatable("commands.help.failed"));
                return 0;
            }
            return command.run(context);
        };
        *///?} else {
        return command;
        //?}
    }

    private static boolean mayEdit(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player != null && PackToolsAccess.allowed(player);
    }

    private static int edit(CommandSourceStack source, ResourceLocation structure) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!PackToolsAccess.allowed(player)) {
            source.sendFailure(Component.translatableWithFallback("commands.justenoughstructures.edit.denied",
                    "Only those who can use Pack tools can edit structures"));
            return 0;
        }
        if (!source.getServer().registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(structure)) {
            source.sendFailure(Component.translatableWithFallback("commands.justenoughstructures.edit.unknown",
                    "There's no structure %s to edit", structure.toString()));
            return 0;
        }
        int entered = reply(source, EditSessions.enter(player, structure));
        if (entered == 1) {
            source.sendSuccess(EditHelp::hint, false);
        }
        return entered;
    }

    private static int help(CommandSourceStack source) throws CommandSyntaxException {
        for (Component line : EditHelp.lines(source.getPlayerOrException())) {
            source.sendSuccess(() -> line, false);
        }
        return 1;
    }

    /** Says how the save went, then warns about each kind of change it left out. */
    private static int save(CommandSourceStack source) throws CommandSyntaxException {
        EditSessions.Saved saved = EditSessions.save(source.getPlayerOrException());
        int result = reply(source, new EditSessions.Result(saved.done(), saved.message()));
        for (Component warning : saved.warnings()) {
            source.sendSuccess(() -> warning, false);
        }
        return result;
    }

    private static int reply(CommandSourceStack source, EditSessions.Result result) {
        if (result.done()) {
            if (result.message() != null) {
                source.sendSuccess(result::message, false);
            }
            return 1;
        }
        source.sendFailure(result.message());
        return 0;
    }

    /** Those who can use Pack tools, and sources that aren't players at operator level, as /reload needs: the console, command blocks, functions. */
    private static boolean mayReload(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player != null ? PackToolsAccess.allowed(player) : Players.hasPermission(source, 2);
    }

    // The text has an English fallback as well, as a player without JES has no lang file for it.
    private static int reload(CommandSourceStack source, boolean everything) {
        //? if >=26.4 {
        /*// From 26.4 a command's own rule must be one the game can send to players, which this isn't, so
        // it's checked here, with the game's answer for a command someone may not use.
        if (!mayReload(source)) {
            source.sendFailure(Component.translatable("commands.help.failed"));
            return 0;
        }
        *///?}
        if (everything) {
            // First, so a change in it that waits for a /reload is refused below like Pack tools' own.
            JesServer.readSettings(source.getServer());
        }
        if (PackToolsServer.anyWaiting()) {
            source.sendFailure(Component.translatableWithFallback("commands.justenoughstructures.reload.waiting",
                    "Pack tools has changes waiting for /reload. Run /reload first, which brings the loot index up to date too"));
            return 0;
        }
        JustEnoughStructures.LOGGER.info("{} asked for {} to be built again from nothing", source.getTextName(),
                everything ? "everything Just Enough Structures keeps" : "the loot index and loot chances");
        source.sendSuccess(() -> everything
                ? Component.translatableWithFallback("commands.justenoughstructures.reload.all",
                        "Building everything Just Enough Structures keeps again, starting with the loot index")
                : Component.translatableWithFallback("commands.justenoughstructures.reload.loot",
                        "Building the loot index and loot chances again"), true);
        JesServer.rebuild(source.getServer(), everything, built -> {
            // In the log too, as over RCON the command has returned before this comes.
            if (built) {
                JustEnoughStructures.LOGGER.info("The loot index is built again");
            } else {
                JustEnoughStructures.LOGGER.warn("The loot index couldn't be built again; the error is above");
            }
            if (built) {
                source.sendSuccess(() -> Component.translatableWithFallback("commands.justenoughstructures.reload.done",
                        "The loot index is built again"), true);
            } else {
                source.sendFailure(Component.translatableWithFallback("commands.justenoughstructures.reload.failed",
                        "The loot index couldn't be built again. The log says why"));
            }
        });
        return 1;
    }

    /** Every structure the browser shows: all of them less the ones the server hides. */
    private static Iterable<ResourceLocation> visible(MinecraftServer server) {
        return server.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet().stream()
                .filter(id -> !ServerConfig.hides(id)).toList();
    }

    private static int open(CommandSourceStack source, ResourceLocation structure) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!JesNetwork.canSend(player, JesNetwork.OPEN_BROWSER)) {
            // Their game has another version of JES, which shows its own text for this key, or no JES and
            // so no lang file, which shows the fallback. The fallback says the same as en_us.json.
            source.sendFailure(Component.translatableWithFallback("commands.justenoughstructures.open.no_mod",
                    "To open the structure browser, install the same version of Just Enough Structures as the server"));
            return 0;
        }
        if (structure != null && (ServerConfig.hides(structure)
                || !source.getServer().registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(structure))) {
            source.sendFailure(Component.translatable("commands.justenoughstructures.open.unknown", structure.toString()));
            return 0;
        }
        FriendlyByteBuf buf = Blobs.buffer(source.registryAccess());
        Messages.writeOpenBrowser(buf, structure);
        JesNetwork.send(player, JesNetwork.OPEN_BROWSER, buf);
        return 1;
    }
}
