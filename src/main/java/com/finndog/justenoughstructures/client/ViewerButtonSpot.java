package com.finndog.justenoughstructures.client;

/**
 * Where the chest button beside the recipe viewer goes. With EMI or REI: on the screen's bottom row, just
 * left of the container, or of EMI's search bar where the recipe book has pushed the container past it.
 * With JEI: in the bottom-left corner, beside JEI's own two buttons. Kept apart from the button, which only
 * a client has, so a game test can check it.
 */
public final class ViewerButtonSpot {
    public static final int SIZE = 20;
    /** EMI's search bar, which it centres on the screen, not on the container. */
    static final int EMI_SEARCH_WIDTH = 160;
    /** The bottom-left corner holds EMI's own two buttons; the button stays right of them. */
    static final int LEFTMOST = 46;
    /**
     * JEI's bookmark and history buttons: 20 wide, 2 apart, 6 in from the screen's left and bottom edges,
     * in every JEI the builds work with (its BookmarkOverlay). JEI's API has no way to ask where they are.
     */
    static final int JEI_MARGIN = 6;
    static final int JEI_GAP = 2;

    private ViewerButtonSpot() {
    }

    /** The button's left edge beside EMI or REI on a screen this wide, with the container starting at {@code leftPos}. */
    public static int x(int screenWidth, int leftPos) {
        return Math.min(leftPos, (screenWidth - EMI_SEARCH_WIDTH) / 2) - SIZE - 2;
    }

    /** Its top edge beside EMI or REI on a screen this high. */
    public static int y(int screenHeight) {
        return screenHeight - SIZE - 2;
    }

    /** Whether there's room beside EMI or REI at {@code x}, clear of their own bottom-left buttons. */
    public static boolean fits(int x) {
        return x >= LEFTMOST;
    }

    /** Its left edge beside JEI: third in JEI's row of buttons, or over the first where the row has no room. */
    public static int jeiX(int leftPos) {
        return inJeiRow(leftPos) ? JEI_MARGIN + 2 * (SIZE + JEI_GAP) : JEI_MARGIN;
    }

    /** Its top edge beside JEI: on the row of JEI's buttons, or just above it where the row has no room. */
    public static int jeiY(int screenHeight, int leftPos) {
        int row = screenHeight - JEI_MARGIN - SIZE;
        return inJeiRow(leftPos) ? row : row - SIZE - JEI_GAP;
    }

    /** Whether there's room beside JEI at all, left of the container starting at {@code leftPos}. */
    public static boolean fitsJei(int leftPos) {
        return JEI_MARGIN + SIZE + JEI_MARGIN <= leftPos;
    }

    /** Whether a third button fits in JEI's row, keeping JEI's margin from the container. */
    private static boolean inJeiRow(int leftPos) {
        return JEI_MARGIN + 3 * SIZE + 2 * JEI_GAP + JEI_MARGIN <= leftPos;
    }
}
