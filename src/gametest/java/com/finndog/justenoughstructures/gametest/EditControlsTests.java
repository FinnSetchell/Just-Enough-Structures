package com.finndog.justenoughstructures.gametest;

import static com.finndog.justenoughstructures.gametest.TestSupport.key;
import static com.finndog.justenoughstructures.gametest.TestSupport.packToolsFor;

import com.finndog.justenoughstructures.Ids;
import com.finndog.justenoughstructures.Players;
import com.finndog.justenoughstructures.capture.StructureCapture;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.Messages;
import com.finndog.justenoughstructures.server.EditHelp;
import com.finndog.justenoughstructures.server.EditPlots;
import com.finndog.justenoughstructures.server.EditSessions;
import com.finndog.justenoughstructures.server.JesServer;
import com.finndog.justenoughstructures.server.PlacedStructure;
import com.finndog.justenoughstructures.server.ServerConfig;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * What players edit with besides the blocks: the help's chat buttons, rerolling the layout, and the
 * bar along the top.
 */
public final class EditControlsTests {
    /** Built from jigsaw pieces placed at random, so another seed lays it out another way. */
    private static final ResourceLocation OUTPOST = Ids.parse("pillager_outpost");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** What the lang keys of everything JES says to an edit command start with. */
    private static final String EDIT_KEYS = "commands.justenoughstructures.edit.";

    private EditControlsTests() {
    }

    /**
     * {@code /jes edit help}: with nothing being edited it says how to start; while editing it gives a
     * button for each edit command, each running a {@code /jes edit} command that the server takes as
     * typed, labelled and explained through lang keys, with the toggles showing the way they'd switch now.
     * The line given on starting to edit is a button for the help itself.
     */
    public static void editHelpButtonsRunEditCommands(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        MinecraftServer server = helper.getLevel().getServer();
        CommandSourceStack source = player.createCommandSourceStack();
        try {
            List<Component> idle = EditHelp.lines(player);
            helper.assertTrue(idle.size() == 1 && clicks(idle).isEmpty() && key(idle.get(0)).equals("commands.justenoughstructures.edit.help.not_editing"),
                    "the help with nothing being edited isn't the one line on how to start: " + idle.stream().map(Component::getString).toList());
            EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
            helper.assertTrue(entered.done(), "editing " + OUTPOST + " was refused: " + entered.message().getString());

            List<Click> clicks = clicks(EditHelp.lines(player));
            List<String> commands = clicks.stream().filter(click -> !click.suggest()).map(Click::command).toList();
            helper.assertTrue(commands.containsAll(List.of("/jes edit save", "/jes edit discard", "/jes edit status", "/jes edit reroll",
                    "/jes edit boxes off", "/jes edit voids hide", "/jes edit voids hitbox on", "/jes edit jigsaws unlock", "/jes edit leave")),
                    "the help is missing buttons: " + commands);
            for (Click click : clicks) {
                helper.assertTrue(click.command().startsWith("/jes edit "), "a help button runs something else: " + click.command());
                String typed = click.command().substring(1).trim();
                helper.assertTrue(parses(server, source, typed), "the server doesn't take a help button's command as typed: " + typed);
                helper.assertTrue(click.label().startsWith("commands.justenoughstructures.edit.help.") && click.hover().startsWith("commands.justenoughstructures.edit.help."),
                        "a help button's text isn't from the lang file: " + click);
            }
            helper.assertTrue(clicks.stream().anyMatch(click -> click.suggest() && click.command().equals("/jes edit reroll ")),
                    "the help has no button that puts the reroll command in the chat box for a seed: " + clicks);

            EditSessions.boxes(player, false);
            EditSessions.jigsaws(player, true);
            EditSessions.showVoids(player, false);
            EditSessions.voidHitbox(player, true);
            List<String> switched = clicks(EditHelp.lines(player)).stream().map(Click::command).toList();
            helper.assertTrue(switched.containsAll(List.of("/jes edit boxes on", "/jes edit jigsaws lock", "/jes edit voids show", "/jes edit voids hitbox off"))
                            && !switched.contains("/jes edit boxes off") && !switched.contains("/jes edit jigsaws unlock")
                            && !switched.contains("/jes edit voids hide") && !switched.contains("/jes edit voids hitbox on"),
                    "the toggles don't show the way they'd switch now: " + switched);

            List<Click> hint = clicks(List.of(entered.message()));
            helper.assertTrue(hint.size() == 1 && hint.get(0).command().equals("/jes edit help") && !hint.get(0).suggest()
                            && parses(server, source, "jes edit help"),
                    "the line on starting to edit doesn't have a button for /jes edit help: " + hint);
        } finally {
            EditSessions.leave(player);
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /**
     * {@code /jes edit load}: after the line saying what's being edited, with its button for the help, comes a
     * second, starting with a gold "Disclaimer:", that says the feature isn't finished and has a button for
     * {@code /jes edit changes}. No third line points at the help again.
     */
    public static void editLoadSaysItIsAWorkInProgress(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        MinecraftServer server = helper.getLevel().getServer();
        try {
            List<Component> told = told(server, player, "jes edit load " + OUTPOST);
            List<String> keys = told.stream().map(TestSupport::key).toList();
            helper.assertTrue(keys.size() >= 2 && keys.get(0).equals(EDIT_KEYS + "entered") && keys.get(1).equals(EDIT_KEYS + "help.disclaimer")
                            && keys.stream().noneMatch(key -> key.equals(EDIT_KEYS + "help.hint")),
                    "loading a structure to edit didn't say what's being edited, then the disclaimer, and nothing more on the help: " + keys);
            List<Click> help = clicks(List.of(told.get(0)));
            helper.assertTrue(help.size() == 1 && help.get(0).command().equals("/jes edit help") && !help.get(0).suggest(),
                    "the line saying what's being edited has no button for /jes edit help: " + help);
            Component disclaimer = told.get(1);
            Object label = ((TranslatableContents) disclaimer.getContents()).getArgs()[0];
            helper.assertTrue(label instanceof Component said && key(said).equals(EDIT_KEYS + "help.disclaimer_label")
                            && Objects.equals(said.getStyle().getColor(), net.minecraft.network.chat.TextColor.fromLegacyFormat(net.minecraft.ChatFormatting.GOLD)),
                    "the disclaimer doesn't start with Disclaimer: in gold: " + disclaimer.getString());
            List<Click> clicks = clicks(List.of(disclaimer));
            helper.assertTrue(clicks.size() == 1 && clicks.get(0).command().equals("/jes edit changes") && !clicks.get(0).suggest()
                            && clicks.get(0).label().equals(EDIT_KEYS + "help.disclaimer_command") && clicks.get(0).hover().equals(EDIT_KEYS + "help.changes_hover")
                            && parses(server, player.createCommandSourceStack(), "jes edit changes"),
                    "the disclaimer's button doesn't run /jes edit changes: " + clicks);
        } finally {
            EditSessions.leave(player);
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /**
     * Every {@code /jes edit} command but leave and status turns away a player who can't use Pack tools,
     * and answers one who can. Goes through the commands as registered, so one added without its check fails here.
     */
    public static void editCommandsAreForPackToolsUsers(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerPlayer player = TestPlayers.mock(helper);
        MinecraftServer server = helper.getLevel().getServer();
        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        List<String> commands = new ArrayList<>();
        collect(dispatcher.getRoot().getChild("jes").getChild("edit"), "jes edit", commands);
        List<String> open = List.of("jes edit leave", "jes edit status");
        try {
            helper.assertTrue(commands.containsAll(open) && commands.containsAll(List.of("jes edit save", "jes edit changes", "jes edit reroll 1",
                    "jes edit voids hitbox on", "jes edit load " + OUTPOST)), "commands are missing from /jes edit: " + commands);
            for (String command : commands) {
                ServerConfig.set(packToolsFor(4));
                List<String> refused = answers(server, player, command);
                // The refusal is the game's own, or load's, which says why.
                boolean turnedAway = !refused.isEmpty() && refused.stream().noneMatch(key -> key.startsWith(EDIT_KEYS) && !key.equals(EDIT_KEYS + "denied"));
                helper.assertTrue(turnedAway != open.contains(command), "a player who can't use Pack tools typing /" + command + " is told " + refused);
                if (command.startsWith("jes edit load")) {
                    // Would start editing; editLoadTakesTheStructure does that.
                    continue;
                }
                ServerConfig.set(packToolsFor(0));
                List<String> allowed = answers(server, player, command);
                helper.assertTrue(allowed.stream().anyMatch(key -> key.startsWith(EDIT_KEYS)),
                        "a player who can use Pack tools typing /" + command + " is told " + allowed);
            }
        } finally {
            EditSessions.leave(player);
            ServerConfig.set(before);
        }
        helper.succeed();
    }

    /** Each command at or under {@code node} that can be run, as typed, with a value for each argument. */
    private static void collect(CommandNode<CommandSourceStack> node, String typed, List<String> commands) {
        if (node.getCommand() != null) {
            commands.add(typed);
        }
        for (CommandNode<CommandSourceStack> child : node.getChildren()) {
            String word = child instanceof LiteralCommandNode ? child.getName() : child.getName().equals("seed") ? "1" : OUTPOST.toString();
            collect(child, typed + " " + word, commands);
        }
    }

    /** The lang keys of everything the player is told on running a command. */
    private static List<String> answers(MinecraftServer server, ServerPlayer player, String command) {
        List<String> keys = new ArrayList<>();
        for (Component message : told(server, player, command)) {
            // A failure comes wrapped in an empty text, its own as one of that's siblings.
            keys.add(key(message));
            message.getSiblings().forEach(part -> keys.add(key(part)));
        }
        return keys;
    }

    /** Each chat message the player is sent on running a command, in order. */
    private static List<Component> told(MinecraftServer server, ServerPlayer player, String command) {
        List<Component> told = new ArrayList<>();
        server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withSource(new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                told.add(message);
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        }), command);
        return told;
    }

    /**
     * {@code /jes edit reroll [seed]}: the structure is placed again laid out with the seed given, the
     * same layout each time for the same seed and another than the first, with a block changed and not
     * saved put back in its template's grid cell; with no seed given, another seed is picked.
     */
    public static void editRerollLaysOutWithTheSeed(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable after = () -> {
            EditSessions.leave(player);
            ServerConfig.set(before);
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(server);
        String[] failed = {null};
        int[] phase = {0};
        List<List<String>> layouts = new ArrayList<>();
        PlacedStructure.Change[] changed = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            try {
                if (phase[0] == 0) {
                    check(Objects.equals(EditSessions.seed(OUTPOST), StructureCapture.defaultSeed(OUTPOST)),
                            "the first placing isn't laid out with the preview's first seed but " + EditSessions.seed(OUTPOST));
                    layouts.add(layout(placed));
                    BlockPos solid = solidSpot(level, placed);
                    changed[0] = placed.spotAt(solid);
                    level.setBlock(solid, Blocks.GOLD_BLOCK.defaultBlockState(), FLAGS);
                    // Through the command, so its seed argument is checked as well.
                    server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), "jes edit reroll 42");
                    check(EditSessions.placed(OUTPOST) == null && Objects.equals(EditSessions.seed(OUTPOST), 42L),
                            "/jes edit reroll 42 didn't start placing it again with seed 42: seed " + EditSessions.seed(OUTPOST));
                    phase[0] = 1;
                    helper.assertTrue(false, "waiting for the reroll with seed 42");
                }
                if (phase[0] == 1) {
                    PlacedStructure.Piece cell = placed.grid().stream()
                            .filter(each -> each.template().id().equals(changed[0].piece().template().id()) && each.palette() == changed[0].piece().palette())
                            .findFirst().orElse(null);
                    check(cell != null, "the grid has no cell for " + changed[0].piece().template().id() + " palette " + changed[0].piece().palette());
                    BlockState carried = level.getBlockState(cell.offset().offset(changed[0].local()));
                    check(carried.is(Blocks.GOLD_BLOCK), "the gold not saved before the reroll isn't in the grid's " + changed[0].piece().template().id()
                            + " at " + changed[0].local().toShortString() + " but " + carried);
                    layouts.add(layout(placed));
                    EditSessions.Result again = EditSessions.reroll(player, 42L);
                    check(again.done(), "rerolling again was refused: " + again.message().getString());
                    phase[0] = 2;
                    helper.assertTrue(false, "waiting for the second reroll with seed 42");
                }
                layouts.add(layout(placed));
                check(layouts.get(1).equals(layouts.get(2)), "seed 42 laid " + OUTPOST + " out two ways: " + layouts.get(1) + " and " + layouts.get(2));
                check(!layouts.get(0).equals(layouts.get(1)), "seed 42 laid " + OUTPOST + " out as the first seed did: " + layouts.get(0));
                EditSessions.Result random = EditSessions.reroll(player, null);
                check(random.done() && !Objects.equals(EditSessions.seed(OUTPOST), 42L), "rerolling with no seed didn't pick another: " + EditSessions.seed(OUTPOST));
            } catch (RuntimeException e) {
                // A wait is the game test's own exception, and tried again next tick; anything else is a failure,
                // handed on as the game test's own too, since any other exception here stops the test server.
                if (!(e instanceof GameTestAssertException)) {
                    failed[0] = String.valueOf(e.getMessage());
                    after.run();
                    helper.fail(failed[0]);
                }
                throw e;
            }
            after.run();
        });
    }

    /**
     * The bar along the top, as sent: the structure and its seed; nothing unsaved at first, then the
     * count after a change; the piece the player is in, by template and in its outline's colour, and
     * none once they're outside the pieces; and taken away when they stop editing.
     */
    public static void editBarShowsThePieceSeedAndUnsaved(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        ServerPlayer player = TestPlayers.mock(helper);
        player.setGameMode(GameType.CREATIVE);
        List<Messages.EditBar> sent = new ArrayList<>();
        JesNetwork.ServerSender senderBefore = JesNetwork.serverSender();
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        JesNetwork.setServerSender((target, channel, buf) -> {
            if (target != player) {
                senderBefore.send(target, channel, buf);
            } else if (channel.equals(JesNetwork.EDIT_BAR)) {
                sent.add(Messages.readEditBar(buf));
            }
        });
        JesNetwork.setServerCanSend((target, channel) -> target == player || canSendBefore.test(target, channel));
        Runnable after = () -> {
            EditSessions.leave(player);
            JesServer.left(player);
            JesNetwork.setServerSender(senderBefore);
            JesNetwork.setServerCanSend(canSendBefore);
            ServerConfig.set(before);
        };
        EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
        if (!entered.done()) {
            after.run();
            helper.fail("editing " + OUTPOST + " was refused: " + entered.message().getString());
            return;
        }
        ServerLevel level = EditPlots.level(helper.getLevel().getServer());
        String[] failed = {null};
        PlacedStructure.Piece[] inside = {null};
        helper.succeedWhen(() -> {
            helper.assertTrue(failed[0] == null, String.valueOf(failed[0]));
            PlacedStructure placed = EditSessions.placed(OUTPOST);
            helper.assertTrue(placed != null, OUTPOST + " isn't placed yet");
            Messages.EditBar last = sent.isEmpty() ? null : sent.get(sent.size() - 1);
            try {
                if (inside[0] == null) {
                    helper.assertTrue(last != null && last.unsaved() == 0, "waiting for the bar once " + OUTPOST + " is placed");
                    check(OUTPOST.equals(last.structure()) && last.seed() == StructureCapture.defaultSeed(OUTPOST),
                            "the bar names another structure or seed: " + last);
                    check(last.piece() == null && !last.codeBuilt(), "where the player arrives, outside the pieces, the bar names a piece: " + last);
                    inside[0] = pieceToStandIn(placed);
                    BlockPos middle = middle(inside[0].box());
                    Players.teleport(player, level, middle.getX() + 0.5, middle.getY(), middle.getZ() + 0.5, 0.0F, 0.0F);
                    level.setBlock(solidSpot(level, placed), Blocks.GOLD_BLOCK.defaultBlockState(), FLAGS);
                    helper.assertTrue(false, "waiting for the bar to show the piece and the change");
                }
                helper.assertTrue(last.unsaved() == 1 && last.piece() != null, "waiting for the bar to show the piece and the change: " + last);
                check(last.piece().equals(inside[0].template().id()) && last.colour() == placed.colour(inside[0]),
                        "the bar names " + last.piece() + " in " + Integer.toHexString(last.colour()) + ", not the piece the player is in, "
                                + inside[0].template().id() + " in " + Integer.toHexString(placed.colour(inside[0])));
                check(placed.outlines().stream().anyMatch(box -> box.colour() == last.colour() && box.minX() == inside[0].box().minX()
                        && box.minY() == inside[0].box().minY() && box.minZ() == inside[0].box().minZ()), "the bar's colour isn't the piece's outline's");
                EditSessions.leave(player);
                check(sent.get(sent.size() - 1).structure() == null, "the bar wasn't taken away when the player left: " + sent.get(sent.size() - 1));
            } catch (RuntimeException e) {
                // A wait is the game test's own exception, and tried again next tick; anything else is a failure,
                // handed on as the game test's own too, since any other exception here stops the test server.
                if (!(e instanceof GameTestAssertException)) {
                    failed[0] = String.valueOf(e.getMessage());
                    after.run();
                    helper.fail(failed[0]);
                }
                throw e;
            }
            after.run();
        });
    }

    /**
     * Someone in a plot is told whether they can use Pack tools without opening the browser, once, and
     * hears when the server's rules change. So is someone who joins the game still in one, as when another
     * mod keeps them there. A client is only told once it listens, which can be after it joined, and is
     * never sent the structure list for this.
     */
    public static void editPlotsSayWhetherPackToolsAreAllowed(GameTestHelper helper) {
        ServerConfig.Settings before = ServerConfig.get();
        ServerConfig.set(packToolsFor(0));
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = TestPlayers.mock(helper);
        List<Messages.BrowserSettings> told = new ArrayList<>();
        int[] transfers = {0};
        boolean[] listens = {false};
        JesNetwork.ServerSender senderBefore = JesNetwork.serverSender();
        BiPredicate<ServerPlayer, ResourceLocation> canSendBefore = JesNetwork.serverCanSend();
        JesNetwork.setServerSender((target, channel, buf) -> {
            if (target != player) {
                senderBefore.send(target, channel, buf);
            } else if (channel.equals(JesNetwork.SETTINGS)) {
                told.add(Messages.readBrowserSettings(buf));
            } else if (channel.equals(JesNetwork.TRANSFER)) {
                transfers[0]++;
            }
        });
        JesNetwork.setServerCanSend((target, channel) -> target == player ? listens[0] : canSendBefore.test(target, channel));
        Runnable after = () -> {
            RefusedTeleports.refuse(player, false);
            EditSessions.leave(player);
            JesServer.left(player);
            JesNetwork.setServerSender(senderBefore);
            JesNetwork.setServerCanSend(canSendBefore);
            ServerConfig.set(before);
        };
        List<Runnable> steps = List.of(
                () -> {
                    EditSessions.Result entered = EditSessions.enter(player, OUTPOST);
                    check(entered.done(), "editing " + OUTPOST + " was refused: " + entered.message().getString());
                },
                () -> {
                    check(told.isEmpty(), "a client that doesn't listen was told " + told);
                    listens[0] = true;
                },
                () -> {
                    check(told.size() == 1 && told.get(0).packTools() && !told.get(0).reloaded(),
                            "in the plot, without opening the browser, the player was told " + told);
                    told.clear();
                    JesServer.structuresChanged(server);
                    check(told.size() == 1 && told.get(0).packTools() && told.get(0).structuresChanged(),
                            "after the server's rules changed, the player in the plot was told " + told);
                    told.clear();
                    // Out of the game and back in, with another mod keeping them in the plot, and not listening yet as they join.
                    RefusedTeleports.refuse(player, true);
                    listens[0] = false;
                    JesServer.left(player);
                    JesServer.joined(player);
                    check(EditSessions.editing(player), "the player who couldn't be sent back isn't kept as editing");
                    listens[0] = true;
                },
                () -> {
                    check(told.size() == 1 && told.get(0).packTools(), "back in the game and still in the plot, the player was told " + told);
                    check(transfers[0] == 0, "the player was sent the structure list or another transfer, in " + transfers[0] + " parts");
                    after.run();
                    helper.succeed();
                });
        // Ten ticks apart, so being told twice shows too.
        for (int step = 0; step < steps.size(); step++) {
            Runnable run = steps.get(step);
            helper.runAfterDelay(1 + 10L * step, () -> {
                try {
                    run.run();
                } catch (IllegalStateException e) {
                    after.run();
                    helper.fail(e.getMessage());
                }
            });
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    /** A piece whose middle belongs to it, not to a later piece over it or one built by code. */
    private static PlacedStructure.Piece pieceToStandIn(PlacedStructure placed) {
        for (PlacedStructure.Piece piece : placed.pieces()) {
            if (placed.pieceAt(middle(piece.box())) == piece) {
                return piece;
            }
        }
        throw new IllegalStateException(OUTPOST + " has no piece whose middle is its own");
    }

    private static BlockPos middle(BoundingBox box) {
        return new BlockPos((box.minX() + box.maxX()) / 2, (box.minY() + box.maxY()) / 2, (box.minZ() + box.maxZ()) / 2);
    }

    /** A spot in a piece holding a plain solid block of its template. */
    private static BlockPos solidSpot(ServerLevel level, PlacedStructure placed) {
        for (PlacedStructure.Piece piece : placed.pieces()) {
            for (net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo info : PlacedStructure.blocks(piece)) {
                BlockPos world = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
                        .calculateRelativePosition(piece.settings(), info.pos()).offset(piece.offset());
                BlockState state = level.getBlockState(world);
                if (placed.pieceAt(world) == piece && !state.isAir() && !state.is(Blocks.JIGSAW) && !state.hasBlockEntity()
                        && state.isCollisionShapeFullBlock(level, world)) {
                    return world;
                }
            }
        }
        throw new IllegalStateException(OUTPOST + " has no solid block to change");
    }

    /** Each piece's template, place and turn, in order. */
    /** The structure's own pieces, not the grid's, which stays the same. */
    private static List<String> layout(PlacedStructure placed) {
        return placed.pieces().subList(0, placed.pieces().size() - placed.grid().size()).stream()
                .map(piece -> piece.template().id() + "@" + piece.offset().toShortString() + "/" + piece.settings().getRotation())
                .toList();
    }

    private static boolean parses(MinecraftServer server, CommandSourceStack source, String typed) {
        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        ParseResults<CommandSourceStack> parsed = dispatcher.parse(typed, source);
        return !parsed.getReader().canRead() && parsed.getExceptions().isEmpty() && parsed.getContext().getLastChild().getCommand() != null;
    }

    /** A chat button: what it runs, or puts in the chat box, and the lang keys of its label and hover text. */
    record Click(String command, boolean suggest, String label, String hover) {
    }

    /** Every button in these lines, looking inside translated text's values too. */
    static List<Click> clicks(List<Component> lines) {
        List<Click> clicks = new ArrayList<>();
        for (Component line : lines) {
            collect(line, clicks);
        }
        return clicks;
    }

    private static void collect(Component component, List<Click> clicks) {
        ClickEvent event = component.getStyle().getClickEvent();
        if (event != null) {
            Object[] args = ((TranslatableContents) component.getContents()).getArgs();
            Component hover = hoverText(component);
            clicks.add(new Click(command(event), suggests(event), key((Component) args[0]), key(hover)));
            return;
        }
        if (component.getContents() instanceof TranslatableContents translatable) {
            for (Object arg : translatable.getArgs()) {
                if (arg instanceof Component inner) {
                    collect(inner, clicks);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            collect(sibling, clicks);
        }
    }

    private static Component hoverText(Component component) {
        //? if >=1.21.11 {
        /*return component.getStyle().getHoverEvent() instanceof net.minecraft.network.chat.HoverEvent.ShowText show ? show.value() : null;
        *///?} else {
        net.minecraft.network.chat.HoverEvent hover = component.getStyle().getHoverEvent();
        return hover == null ? null : hover.getValue(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT);
        //?}
    }

    private static String command(ClickEvent event) {
        //? if >=1.21.11 {
        /*if (event instanceof ClickEvent.RunCommand run) {
            return run.command();
        }
        return event instanceof ClickEvent.SuggestCommand suggest ? suggest.command() : String.valueOf(event);
        *///?} else {
        return event.getValue();
        //?}
    }

    private static boolean suggests(ClickEvent event) {
        //? if >=1.21.11 {
        /*return event instanceof ClickEvent.SuggestCommand;
        *///?} else {
        return event.getAction() == ClickEvent.Action.SUGGEST_COMMAND;
        //?}
    }
}
