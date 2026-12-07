package com.finndog.justenoughstructures.client;

/**
 * Where the chest button beside the recipe viewer goes: on the screen's bottom row, just left of the
 * container, or of EMI's search bar where the recipe book has pushed the container past it. Kept apart
 * from the button, which only a client has, so a game test can check it.
 */
public final class ViewerButtonSpot {
    public static final int SIZE = 20;
    /** EMI's search bar, which it centres on the screen, not on the container. */
    static final int EMI_SEARCH_WIDTH = 160;
    /** The bottom-left corner holds EMI's and JEI's own two buttons; the button stays right of them. */
    static final int LEFTMOST = 46;

    private ViewerButtonSpot() {
    }

    /** The button's left edge on a screen this wide, with the container starting at {@code leftPos}. */
    public static int x(int screenWidth, int leftPos) {
        return Math.min(leftPos, (screenWidth - EMI_SEARCH_WIDTH) / 2) - SIZE - 2;
    }

    /** Its top edge on a screen this high. */
    public static int y(int screenHeight) {
        return screenHeight - SIZE - 2;
    }

    /** Whether there's room for it at {@code x}, clear of the viewers' own bottom-left buttons. */
    public static boolean fits(int x) {
        return x >= LEFTMOST;
    }
}
