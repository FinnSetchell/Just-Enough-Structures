package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.client.EmiHold;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Hold EMI reloads: what the switch and /jes hold do, what's kept, and when the held reload is let through. EMI itself isn't needed. */
public final class EmiHoldTests {
    private EmiHoldTests() {
    }

    public static void holdIsKeptAcrossRestarts(GameTestHelper helper) {
        try {
            EmiHold.forTests(true);
            EmiHold.set(true);
            // As after a restart: nothing in memory, so it's read from the file.
            EmiHold.forTests(true);
            helper.assertTrue(EmiHold.on() && EmiHold.held(), "a hold switched on wasn't on after a restart");
            EmiHold.set(false);
            EmiHold.forTests(true);
            helper.assertTrue(!EmiHold.on(), "a hold switched off was on after a restart");

            Path bad = Files.createTempFile("emi_hold", ".json");
            Files.writeString(bad, "{ not json");
            helper.assertTrue(!EmiHold.readForTests(bad), "an unreadable file held EMI reloads");
            Files.writeString(bad, "{\"format\": 1, \"hold\": true,}");
            helper.assertTrue(EmiHold.readForTests(bad), "a file with a trailing comma, as people write them, wasn't read");
            Files.delete(bad);
            helper.assertTrue(!EmiHold.readForTests(bad), "no file held EMI reloads");

            // Without EMI the switch does nothing, whatever's saved.
            EmiHold.set(true);
            EmiHold.forTests(false);
            helper.assertTrue(EmiHold.on() && !EmiHold.held(), "a hold was in force without EMI");
        } catch (IOException e) {
            helper.fail("Couldn't write a test file: " + e);
        } finally {
            EmiHold.forTests(true);
            EmiHold.set(false);
            EmiHold.forTests(null);
        }
        helper.succeed();
    }

    public static void heldReloadIsLetThroughOnce(GameTestHelper helper) {
        AtomicInteger released = new AtomicInteger();
        EmiHold.onRelease(released::incrementAndGet);
        try {
            EmiHold.forTests(true);
            EmiHold.set(true);
            helper.assertTrue(!EmiHold.behind(), "EMI was behind with nothing held");
            EmiHold.heldOne();
            EmiHold.heldOne();
            helper.assertTrue(EmiHold.behind(), "EMI wasn't behind after a held reload");
            // EMI reloading by itself takes the newest, so nothing is left to let through.
            EmiHold.loading();
            helper.assertTrue(!EmiHold.behind(), "EMI was behind after loading the newest");
            EmiHold.set(false);
            helper.assertTrue(released.get() == 0, "a reload was let through with nothing held");

            EmiHold.set(true);
            EmiHold.heldOne();
            EmiHold.heldOne();
            EmiHold.set(false);
            helper.assertTrue(released.get() == 1, "two held reloads were let through " + released.get() + " times, not once");
            helper.assertTrue(!EmiHold.behind(), "EMI was behind once the hold was off");
        } finally {
            EmiHold.forTests(true);
            EmiHold.set(false);
            EmiHold.forTests(null);
        }
        helper.succeed();
    }

    public static void holdCommandSaysWhatItDid(GameTestHelper helper) {
        try {
            EmiHold.forTests(false);
            expect(helper, EmiHold.command(true, true), false, "commands.justenoughstructures.hold.no_emi");
            expect(helper, EmiHold.command(null, true), false, "commands.justenoughstructures.hold.no_emi");

            EmiHold.forTests(true);
            EmiHold.set(false);
            expect(helper, EmiHold.command(true, false), false, "commands.justenoughstructures.hold.denied");
            helper.assertTrue(!EmiHold.on(), "someone without Pack tools held EMI reloads");
            expect(helper, EmiHold.command(null, true), true, "commands.justenoughstructures.hold.on");
            expect(helper, EmiHold.command(true, true), true, "commands.justenoughstructures.hold.already_on");
            // Anyone can turn it off, so nobody who lost Pack tools is left holding.
            EmiHold.heldOne();
            expect(helper, EmiHold.command(false, false), true, "commands.justenoughstructures.hold.off_reloading");
            expect(helper, EmiHold.command(false, false), true, "commands.justenoughstructures.hold.already_off");
            expect(helper, EmiHold.command(true, true), true, "commands.justenoughstructures.hold.on");
            expect(helper, EmiHold.command(null, false), true, "commands.justenoughstructures.hold.off");
            helper.assertTrue(!EmiHold.on(), "/jes hold didn't switch the hold off");
        } finally {
            EmiHold.forTests(true);
            EmiHold.set(false);
            EmiHold.forTests(null);
        }
        helper.succeed();
    }

    private static void expect(GameTestHelper helper, EmiHold.Reply reply, boolean done, String key) {
        Component message = reply.message();
        String got = message.getContents() instanceof TranslatableContents text ? text.getKey() : message.getString();
        helper.assertTrue(reply.done() == done && got.equals(key), "/jes hold said " + got + (reply.done() ? " (done)" : " (refused)") + ", not " + key);
    }
}
