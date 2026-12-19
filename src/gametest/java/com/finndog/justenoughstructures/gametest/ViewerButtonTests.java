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
     * With EMI it sits third in the row of EMI's own two buttons in the bottom-left corner, at x 2 and 24
     * and 22 up from the bottom, 2 from the second as they are from each other. Where the row would reach
     * the container, or EMI's centred search bar once the recipe book has pushed the container past it, it
     * sits just above EMI's first button instead.
     */
    public static void viewerButtonSitsBesideEmisButtons(GameTestHelper helper) {
        // The inventory at 1280 x 720, GUI scale 3: 427 x 240, the container 176 wide from x 125.
        helper.assertTrue(ViewerButtonSpot.emiX(427, 125) == 24 + 20 + 2, "beside EMI's buttons it's at x " + ViewerButtonSpot.emiX(427, 125));
        helper.assertTrue(ViewerButtonSpot.emiY(427, 240, 125) == 240 - 22, "on EMI's row it's at y " + ViewerButtonSpot.emiY(427, 240, 125));
        helper.assertTrue(ViewerButtonSpot.fitsEmi(125), "it doesn't fit beside EMI's buttons at 427 x 240");
        // The recipe book open moves the container to x 202; EMI's search bar stays at (427 - 160) / 2 = 133.
        helper.assertTrue(ViewerButtonSpot.emiX(427, 202) == 46 && ViewerButtonSpot.emiY(427, 240, 202) == 218,
                "with the recipe book open it's at " + ViewerButtonSpot.emiX(427, 202) + ", " + ViewerButtonSpot.emiY(427, 240, 202));
        // 854 x 480 at GUI scale 3: 284 x 160, the inventory from x 54. No room in the row, so over EMI's first button.
        helper.assertTrue(ViewerButtonSpot.emiX(284, 54) == 2 && ViewerButtonSpot.emiY(284, 160, 54) == 160 - 22 - 22,
                "in a small window it's at " + ViewerButtonSpot.emiX(284, 54) + ", " + ViewerButtonSpot.emiY(284, 160, 54) + ", not over EMI's first button");
        helper.assertTrue(ViewerButtonSpot.fitsEmi(54), "it doesn't fit beside EMI's buttons at 284 x 160");
        // The row takes a third button up to 2 short of x 68 (2 + 3 * 20 + 3 * 2), from the container or the search bar.
        helper.assertTrue(ViewerButtonSpot.emiX(640, 68) == 46 && ViewerButtonSpot.emiX(640, 67) == 2, "the row's last fit by the container isn't at x 68");
        helper.assertTrue(ViewerButtonSpot.emiX(296, 200) == 46 && ViewerButtonSpot.emiX(295, 200) == 2, "the row's last fit by the search bar isn't at x 68");
        helper.assertTrue(ViewerButtonSpot.fitsEmi(24) && !ViewerButtonSpot.fitsEmi(23), "the last fit beside EMI isn't at x 24");
        helper.succeed();
    }

    /**
     * REI's one button in the bottom-left corner is its favourites "+", 16 wide from x 6, its top 23 up
     * from the bottom (FavoritesTogglePanelButton). The button sits right of it, 2 apart, on the row of
     * REI's search field, or just above it where that row would reach the container.
     */
    public static void viewerButtonSitsBesideReisFavouritesButton(GameTestHelper helper) {
        // 427 x 240 as above: REI's search field is 18 high from y 218; the "+" is at 6 to 22, 217 to 233.
        helper.assertTrue(ViewerButtonSpot.reiX(125) == 24 && ViewerButtonSpot.reiY(240, 125) == 240 - 22,
                "beside REI it's at " + ViewerButtonSpot.reiX(125) + ", " + ViewerButtonSpot.reiY(240, 125) + ", not beside its \"+\"");
        helper.assertTrue(ViewerButtonSpot.fitsRei(125) && ViewerButtonSpot.fitsRei(54), "it doesn't fit beside REI");
        // The row takes it from a container at x 46 (24 + 20 + 2); below that it goes just above the "+".
        helper.assertTrue(ViewerButtonSpot.reiX(46) == 24 && ViewerButtonSpot.reiX(45) == 2, "the row's last fit beside REI isn't at x 46");
        helper.assertTrue(ViewerButtonSpot.reiY(240, 45) == 240 - 23 - 2 - 20, "above REI's \"+\" it's at y " + ViewerButtonSpot.reiY(240, 45));
        helper.assertTrue(ViewerButtonSpot.fitsRei(24) && !ViewerButtonSpot.fitsRei(23), "the last fit beside REI isn't at x 24");
        helper.succeed();
    }

    /**
     * With JEI it sits third in the row of JEI's own two buttons in the bottom-left corner, 2 from the
     * second as they are from each other, or just above the first where the row would reach the container.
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
