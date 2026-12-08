package com.finndog.justenoughstructures.gametest;

import com.finndog.justenoughstructures.client.ClientState;
import com.finndog.justenoughstructures.client.ViewerButtonSpot;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.gametest.framework.GameTestHelper;

/** The chest button beside the recipe viewer: where it goes, and its two saved flags. */
public final class ViewerButtonTests {
    private ViewerButtonTests() {
    }

    /**
     * It sits on the bottom row left of the container, or left of EMI's centred search bar once the
     * recipe book has pushed the container past it, and not where EMI's own buttons are.
     */
    public static void viewerButtonSitsBesideTheSearchBar(GameTestHelper helper) {
        // The inventory at 1280 x 720, GUI scale 3: 427 x 240, the container 176 wide from x 125.
        helper.assertTrue(ViewerButtonSpot.x(427, 125) == 103, "beside the container it's at x " + ViewerButtonSpot.x(427, 125));
        helper.assertTrue(ViewerButtonSpot.y(240) == 218, "on the bottom row it's at y " + ViewerButtonSpot.y(240));
        // The recipe book open moves the container to x 202; EMI's search bar stays at (427 - 160) / 2 = 133.
        int withBook = ViewerButtonSpot.x(427, 202);
        helper.assertTrue(withBook == 111 && withBook + ViewerButtonSpot.SIZE <= 133,
                "with the recipe book open it's at x " + withBook + ", over EMI's search bar from x 133");
        helper.assertTrue(ViewerButtonSpot.fits(103) && ViewerButtonSpot.fits(46), "a button right of x 46 doesn't fit");
        helper.assertTrue(!ViewerButtonSpot.fits(45) && !ViewerButtonSpot.fits(-22), "a button over the viewers' own buttons fits");
        helper.succeed();
    }

    /**
     * With JEI it sits third in the row of JEI's own two buttons in the bottom-left corner, 2 from the
     * second as they are from each other, or just above the first where the row would reach the container.
     * In the smallest windows EMI's and REI's spot has no room and hides, while JEI's still has.
     */
    public static void viewerButtonSitsBesideJeisButtons(GameTestHelper helper) {
        // 1920 x 1080 at GUI scale 3: 640 x 360, the inventory from x 232. JEI's buttons are at x 6 and 28, 20 wide.
        helper.assertTrue(ViewerButtonSpot.jeiX(232) == 28 + 20 + 2, "beside JEI's buttons it's at x " + ViewerButtonSpot.jeiX(232));
        helper.assertTrue(ViewerButtonSpot.jeiY(360, 232) == 360 - 6 - 20, "on JEI's row it's at y " + ViewerButtonSpot.jeiY(360, 232));
        helper.assertTrue(ViewerButtonSpot.fitsJei(232), "it doesn't fit beside JEI's buttons at 640 x 360");
        // 854 x 480 at GUI scale 3: 284 x 160, the inventory from x 54. No room for a third in the row, so over the first.
        helper.assertTrue(ViewerButtonSpot.jeiX(54) == 6 && ViewerButtonSpot.jeiY(160, 54) == 160 - 26 - 22,
                "in a small window it's at " + ViewerButtonSpot.jeiX(54) + ", " + ViewerButtonSpot.jeiY(160, 54) + ", not over JEI's first button");
        helper.assertTrue(ViewerButtonSpot.fitsJei(54), "it doesn't fit beside JEI's buttons at 284 x 160");
        helper.assertTrue(!ViewerButtonSpot.fits(ViewerButtonSpot.x(284, 54)), "beside EMI's search bar it fits at 284 x 160, over EMI's own buttons");
        // The row takes a third button from a container at x 76 (6 + 3 * 20 + 2 * 2 + 6); none fits below 32.
        helper.assertTrue(ViewerButtonSpot.jeiX(76) == 50 && ViewerButtonSpot.jeiX(75) == 6, "the row's last fit isn't at x 76");
        helper.assertTrue(ViewerButtonSpot.fitsJei(32) && !ViewerButtonSpot.fitsJei(31), "the last fit beside JEI isn't at x 32");
        helper.succeed();
    }

    /** Both flags are saved in state.json and come back after a restart; a file from before them leaves the button shown, with its "!". */
    public static void viewerButtonFlagsSurviveARestart(GameTestHelper helper) {
        ClientState.load();
        boolean shown = ClientState.viewerButton;
        boolean clicked = ClientState.viewerButtonClicked;
        try {
            Path file = Files.createTempDirectory("jes-state").resolve("state.json");
            for (boolean value : new boolean[]{true, false}) {
                ClientState.viewerButton = value;
                ClientState.viewerButtonClicked = !value;
                ClientState.write(file);
                JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                helper.assertTrue(json.has("viewer_button") && json.get("viewer_button").getAsBoolean() == value
                        && json.has("viewer_button_clicked") && json.get("viewer_button_clicked").getAsBoolean() == !value,
                        "state.json has " + json.get("viewer_button") + " and " + json.get("viewer_button_clicked") + " for " + value);
                ClientState.viewerButton = !value;
                ClientState.viewerButtonClicked = value;
                ClientState.read(file);
                helper.assertTrue(ClientState.viewerButton == value && ClientState.viewerButtonClicked == !value,
                        value + " came back as " + ClientState.viewerButton + " and " + ClientState.viewerButtonClicked);
            }
            Files.writeString(file, "{\"format\": 1, \"spin\": false}");
            ClientState.viewerButton = true;
            ClientState.viewerButtonClicked = false;
            ClientState.read(file);
            helper.assertTrue(ClientState.viewerButton && !ClientState.viewerButtonClicked, "a file without the flags hid the button or took its \"!\"");
        } catch (IOException e) {
            throw new AssertionError("couldn't use a temporary file", e);
        } finally {
            ClientState.viewerButton = shown;
            ClientState.viewerButtonClicked = clicked;
        }
        helper.succeed();
    }
}
