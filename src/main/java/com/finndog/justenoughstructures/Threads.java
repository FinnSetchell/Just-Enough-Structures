package com.finndog.justenoughstructures;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Daemon threads for JES work kept off the game's threads. */
public final class Threads {
    private Threads() {
    }

    /** A single daemon thread that runs tasks in order, so it never keeps the game from closing. */
    public static ExecutorService single(String name) {
        return Executors.newSingleThreadExecutor(r -> daemon(r, name));
    }

    /** The same with a set priority, for long work that should yield to the game. */
    public static ExecutorService single(String name, int priority) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = daemon(r, name);
            t.setPriority(priority);
            return t;
        });
    }

    /** Several daemon threads with a set priority, named {@code name} and a number, for work that can be split. */
    public static ExecutorService fixed(String name, int threads, int priority) {
        AtomicInteger made = new AtomicInteger();
        return Executors.newFixedThreadPool(threads, r -> {
            Thread t = daemon(r, name + " " + made.incrementAndGet());
            t.setPriority(priority);
            return t;
        });
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }
}
