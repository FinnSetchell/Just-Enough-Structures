package com.finndog.justenoughstructures.client;

/**
 * Where the chest button beside the recipe viewer goes: in the screen's bottom-left corner, after the
 * viewer's own buttons there. With EMI, third in the row of its two; with JEI, third in the row of its
 * two; with REI, right of its favourites button. Where the row has no room it goes just above the
 * viewer's first button. Kept apart from the button, which only a client has, so a game
 * test can check it.
 */
public final class ViewerButtonSpot {
    public static final int SIZE = 20;
    /**
     * EMI's two buttons: 20 wide, at x 2 and 24, 22 up from the screen's bottom edge, in every EMI the
     * builds work with (EmiScreenManager.addWidgets). EMI keeps that row clear up to the container.
     */
    static final int EMI_MARGIN = 2;
    static final int EMI_GAP = 2;
    /** EMI's search bar, which it centres on the screen, not on the container, on the same row. */
    static final int EMI_SEARCH_WIDTH = 160;
    /**
     * JEI's bookmark and history buttons: 20 wide, 2 apart, 6 in from the screen's left and bottom edges,
     * in every JEI the builds work with (its BookmarkOverlay). JEI's API has no way to ask where they are.
     */
    static final int JEI_MARGIN = 6;
    static final int JEI_GAP = 2;
    /**
     * REI's one button in the bottom-left corner is its favourites "+": 16 wide, 4 in from its favourites
     * area, which starts 2 from the screen's left edge and ends 3 up from its bottom, in every REI the
     * builds work with (FavoritesTogglePanelButton, REIRuntimeImpl.calculateFavoritesListArea). REI's
     * exclusion zones don't move it. The button goes right of it, on the row of REI's search field, 22 up
     * from the bottom edge (ScreenOverlayImpl.getSearchFieldArea).
     */
    static final int REI_MARGIN = 2;
    static final int REI_FAVOURITES_RIGHT = 2 + 4 + 16;
    static final int REI_FAVOURITES_TOP = 3 + 4 + 16;
    static final int REI_GAP = 2;

    private ViewerButtonSpot() {
    }

    /** Its left edge beside EMI: third in EMI's row of buttons, or over the first where the row has no room. */
    public static int emiX(int screenWidth, int leftPos) {
        return inEmiRow(screenWidth, leftPos) ? EMI_MARGIN + 2 * (SIZE + EMI_GAP) : EMI_MARGIN;
    }

    /** Its top edge beside EMI: on the row of EMI's buttons, or just above it where the row has no room. */
    public static int emiY(int screenWidth, int screenHeight, int leftPos) {
        int row = screenHeight - EMI_MARGIN - SIZE;
        return inEmiRow(screenWidth, leftPos) ? row : row - SIZE - EMI_GAP;
    }

    /** Whether there's room beside EMI at all, left of the container starting at {@code leftPos}. */
    public static boolean fitsEmi(int leftPos) {
        return EMI_MARGIN + SIZE + EMI_GAP <= leftPos;
    }

    /** Its left edge beside REI: right of REI's favourites button, or over it where the row has no room. */
    public static int reiX(int leftPos) {
        return inReiRow(leftPos) ? REI_FAVOURITES_RIGHT + REI_GAP : REI_MARGIN;
    }

    /** Its top edge beside REI: on the row of REI's search field, or just above REI's favourites button where the row has no room. */
    public static int reiY(int screenHeight, int leftPos) {
        return inReiRow(leftPos) ? screenHeight - REI_MARGIN - SIZE : screenHeight - REI_FAVOURITES_TOP - REI_GAP - SIZE;
    }

    /** Whether there's room beside REI, left of the container, where REI's centred search field starts. */
    public static boolean fitsRei(int leftPos) {
        return REI_MARGIN + SIZE + REI_MARGIN <= leftPos;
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

    /**
     * Whether a third button fits in EMI's row, 2 clear of the container and of EMI's centred search bar,
     * which the recipe book can leave left of the container.
     */
    private static boolean inEmiRow(int screenWidth, int leftPos) {
        int end = Math.min(leftPos, (screenWidth - EMI_SEARCH_WIDTH) / 2);
        return EMI_MARGIN + 3 * SIZE + 3 * EMI_GAP <= end;
    }

    /** Whether the button fits right of REI's favourites button, 2 clear of the container, where REI's centred search field starts. */
    private static boolean inReiRow(int leftPos) {
        return REI_FAVOURITES_RIGHT + REI_GAP + SIZE + REI_GAP <= leftPos;
    }

    /** Whether a third button fits in JEI's row, keeping JEI's margin from the container. */
    private static boolean inJeiRow(int leftPos) {
        return JEI_MARGIN + 3 * SIZE + 2 * JEI_GAP + JEI_MARGIN <= leftPos;
    }
}
