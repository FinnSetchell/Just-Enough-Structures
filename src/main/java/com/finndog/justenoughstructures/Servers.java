package com.finndog.justenoughstructures;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;

/** Work handed to the server thread the same way on every version. */
public final class Servers {
    private Servers() {
    }

    /** Queues {@code task} for the server thread, which runs it between ticks, once the work of the tick going on now is done. */
    public static void nextTick(MinecraftServer server, Runnable task) {
        //? if >=1.21.11 {
        /*server.schedule(new TickTask(server.getTickCount(), task));
        *///?} else {
        server.tell(new TickTask(server.getTickCount(), task));
        //?}
    }
}
