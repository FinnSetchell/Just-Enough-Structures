package com.finndog.justenoughstructures.client;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.function.BiConsumer;

/**
 * {@code /jes hold}, {@code /jes hold on} and {@code /jes hold off}: switch {@link EmiHold} from chat. A
 * client command, as the hold is the player's own game, registered through each loader's client
 * command event. It shares {@code /jes} with the server's commands: the loaders send anything the
 * client doesn't know, like {@code /jes open}, on to the server.
 */
public final class JesClientCommands {
    private JesClientCommands() {
    }

    /** The command tree, for any loader's client command source; {@code reply} shows the source what came of it. */
    public static <S> LiteralArgumentBuilder<S> jes(BiConsumer<S, EmiHold.Reply> reply) {
        return LiteralArgumentBuilder.<S>literal("jes")
                .then(LiteralArgumentBuilder.<S>literal("hold")
                        .executes(context -> hold(context.getSource(), null, reply))
                        .then(LiteralArgumentBuilder.<S>literal("on").executes(context -> hold(context.getSource(), true, reply)))
                        .then(LiteralArgumentBuilder.<S>literal("off").executes(context -> hold(context.getSource(), false, reply))));
    }

    private static <S> int hold(S source, Boolean wanted, BiConsumer<S, EmiHold.Reply> reply) {
        EmiHold.Reply result = EmiHold.command(wanted, ClientRequests.canUsePackTools());
        reply.accept(source, result);
        return result.done() ? 1 : 0;
    }
}
