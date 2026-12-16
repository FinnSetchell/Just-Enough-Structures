package com.finndog.justenoughstructures.client.screen;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Pack tools' controls, drawn as they're laid out each frame: buttons, links, switches, check boxes
 * and chips that can sit in rows of a scrolling list. Each one drawn leaves a spot to click, and the
 * last drawn wins, so a button on a row gets the click instead of the row under it. A control clicks
 * like a vanilla button when it's used, and says what the narrator reads for it.
 */
final class ToolsUi {
    static final int BUTTON = 14;
    static final int TEXT = 0xFF404040;
    static int good() {
        return Gui.ink(0xFF2E5B1D, Gui.GOOD_ON_DARK);
    }

    static int changed() {
        return Gui.ink(0xFF9A6200, Gui.WARN_ON_DARK);
    }

    static int bad() {
        return Gui.ink(0xFFB02020, Gui.BAD_ON_DARK);
    }

    static int link() {
        return Gui.ink(0xFF3A55A0, Gui.LINK_ON_DARK);
    }

    private static int linkHovered() {
        return Gui.ink(0xFF2040C0, Gui.LINK_HOVER_ON_DARK);
    }
    static final int SELECTED = 0xFF4B5280;
    /**
     * Over a dark panel, translucent shades of the panel colour: a list's selected row a little
     * lighter, and the lines between rows a little darker.
     */
    static final int PICKED_ON_DARK = 0x40FFFFFF;
    static final int LINE_ON_DARK = 0x40000000;
    /** Status bar kinds for {@link #status}. */
    static final int STATUS_PLAIN = 0;
    static final int STATUS_GOOD = 1;
    static final int STATUS_CHANGED = 2;
    static final int STATUS_BAD = 3;
    static final int STATUS_NEW = 4;

    private final Font font;
    private final List<Spot> spots = new ArrayList<>();
    /** The scroll bars drawn this frame, and the one being dragged. */
    private final List<Scroller> bars = new ArrayList<>();
    private HeldBar held;
    private int mouseX;
    private int mouseY;
    private int clipTop = Integer.MIN_VALUE;
    private int clipBottom = Integer.MAX_VALUE;
    private List<Component> tooltip;

    /** A spot with no action is a control that can't be used now, kept so the narrator can still read it. */
    private record Spot(int x, int y, int w, int h, int clipTop, int clipBottom, Runnable action, String label, NarrationSupplier narration,
                        boolean clicks) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h && my >= clipTop && my < clipBottom;
        }
    }

    ToolsUi(Font font) {
        this.font = font;
    }

    /** Starts a frame. {@code mouseX} and {@code mouseY} are -1 when something else has the mouse, like a popup. */
    void begin(int mouseX, int mouseY) {
        spots.clear();
        bars.clear();
        tooltip = null;
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        unclip();
    }

    /** Keeps what's drawn next from being clicked or hovered outside these rows, as in a scrolled list. */
    void clip(int top, int bottom) {
        clipTop = top;
        clipBottom = bottom;
    }

    void unclip() {
        clipTop = Integer.MIN_VALUE;
        clipBottom = Integer.MAX_VALUE;
    }

    boolean hovered(int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h && mouseY >= clipTop && mouseY < clipBottom;
    }

    /**
     * A spot to click with nothing drawn, like a text field. Draw what's on it after it. It doesn't
     * click, as a vanilla text box doesn't.
     */
    void spot(int x, int y, int w, int h, Runnable action) {
        add(x, y, w, h, action, null, null, false);
    }

    /**
     * A whole row of a list, read out by its name. Picking a row doesn't click, as in vanilla's lists.
     * Draw what's on the row after it.
     */
    void row(int x, int y, int w, int h, Runnable action, Component name) {
        add(x, y, w, h, action, null, name == null ? null : Narration.row(name), false);
    }

    /** A spot with nothing drawn that works as a button, like a box that opens a list to choose from: it clicks. */
    void press(int x, int y, int w, int h, Runnable action, Narration narration) {
        add(x, y, w, h, action, null, narration, true);
    }

    /** {@code label}, if given, is what the scripted scenarios find it by. */
    private void add(int x, int y, int w, int h, Runnable action, String label, NarrationSupplier narration, boolean clicks) {
        if (action != null || narration != null) {
            spots.add(new Spot(x, y, w, h, clipTop, clipBottom, action, label, narration, clicks));
        }
    }

    /** What the narrator reads for the control at a point, or null. */
    NarrationSupplier narrationAt(double mx, double my) {
        for (int i = spots.size() - 1; i >= 0; i--) {
            Spot spot = spots.get(i);
            if (spot.narration() != null && spot.contains(mx, my)) {
                return spot.narration();
            }
        }
        return null;
    }

    /** The middle of the last button or link drawn with this label, or null. Test hook for the scripted scenarios. */
    int[] centre(String label) {
        for (int i = spots.size() - 1; i >= 0; i--) {
            Spot spot = spots.get(i);
            if (spot.action() != null && label.equals(spot.label())) {
                return new int[]{spot.x() + spot.w() / 2, spot.y() + spot.h() / 2};
            }
        }
        return null;
    }

    void tooltip(int x, int y, int w, int h, Component... lines) {
        if (lines.length > 0 && lines[0] != null && hovered(x, y, w, h)) {
            tooltip = List.of(lines);
        }
    }

    List<Component> tooltip() {
        return tooltip;
    }

    /** Registers a scroll bar drawn this frame, so a press can grab it. */
    void bar(Scroller scroller) {
        bars.add(scroller);
    }

    /** A point part of the way down one of this frame's scroll bars, the first being 0, or null. Test hook for the scripted scenarios. */
    int[] barPoint(int index, float along) {
        return index < bars.size() ? bars.get(index).barPoint(along) : null;
    }

    /** How far the list with that scroll bar is scrolled, or -1 without one. */
    double scrolled(int index) {
        return index < bars.size() ? bars.get(index).offset() : -1;
    }

    /** Moves the list whose scroll bar is held, if one is. */
    boolean drag(double my) {
        if (held == null) {
            return false;
        }
        held.dragTo(my);
        return true;
    }

    /** On mouse release, stops dragging a scroll bar. */
    void release() {
        if (held != null) {
            held.letGo();
            held = null;
        }
    }

    boolean click(double mx, double my) {
        for (int i = bars.size() - 1; i >= 0; i--) {
            held = bars.get(i).grab(mx, my);
            if (held != null) {
                return true;
            }
        }
        for (int i = spots.size() - 1; i >= 0; i--) {
            Spot spot = spots.get(i);
            if (spot.action() != null && spot.contains(mx, my)) {
                if (spot.clicks()) {
                    Gui.clickSound();
                }
                spot.action().run();
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ controls

    int buttonWidth(Component label) {
        return font.width(label) + 10;
    }

    /** A vanilla button, {@link #BUTTON} high unless said otherwise. Returns its width. */
    int button(GuiGraphics g, Component label, int x, int y, boolean active, Runnable action, Component... tip) {
        return button(g, label, x, y, buttonWidth(label), BUTTON, active, action, tip);
    }

    int button(GuiGraphics g, Component label, int x, int y, int w, int h, boolean active, Runnable action, Component... tip) {
        return button(g, label, x, y, w, h, active, false, action, tip);
    }

    /**
     * The same, as one side of a choice: while {@code chosen}, pressed in like vanilla's current choice
     * (a switched-off button's background, its label still white), so only the one under the mouse
     * looks raised, and read as selected.
     */
    int button(GuiGraphics g, Component label, int x, int y, int w, int h, boolean active, boolean chosen, Runnable action, Component... tip) {
        boolean over = hovered(x, y, w, h);
        int state = !active || chosen && !over ? 0 : over ? 2 : 1;
        Gui.buttonBackground(g, x, y, w, h, state);
        String text = Gui.clip(font, label.getString(), w - 6);
        Gui.drawClipped(g, font, label.getString(), x + (w - font.width(text) + 1) / 2, y + (h - 8) / 2, w - 6, active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
        add(x, y, w, h, active ? action : null, label.getString(), (chosen ? Narration.selected(label, active) : Narration.button(label, active)).withHint(tip), true);
        tooltip(x, y, w, h, tip);
        return w;
    }

    /** How wide {@link #itemButton} is with this label. */
    int itemButtonWidth(Component label) {
        return font.width(label) + 24;
    }

    /** A vanilla button with a small item before its label. Returns its width. */
    int itemButton(GuiGraphics g, ItemStack icon, Component label, int x, int y, int h, Runnable action) {
        int w = itemButtonWidth(label);
        Gui.buttonBackground(g, x, y, w, h, hovered(x, y, w, h) ? 2 : 1);
        Gui.smallItem(g, icon, x + 3, y + (h - 12) / 2f);
        g.drawString(font, label, x + 18, y + (h - 8) / 2, 0xFFFFFFFF, true);
        add(x, y, w, h, action, label.getString(), Narration.button(label, true), true);
        return w;
    }

    int backButtonWidth(Component label) {
        return font.width(label) + 19;
    }

    /** A button with an arrow pointing back before its label. */
    int backButton(GuiGraphics g, Component label, int x, int y, boolean active, Runnable action, Component... tip) {
        int w = backButtonWidth(label);
        boolean over = hovered(x, y, w, BUTTON);
        Gui.buttonBackground(g, x, y, w, BUTTON, !active ? 0 : over ? 2 : 1);
        int colour = active ? 0xFFFFFFFF : 0xFFA0A0A0;
        NavBar.chevron(g, x + 5, y + 3, colour, true);
        g.drawString(font, label, x + 14, y + 3, colour, true);
        add(x, y, w, BUTTON, active ? action : null, label.getString(), Narration.button(label, active).withHint(tip), true);
        tooltip(x, y, w, BUTTON, tip);
        return w;
    }

    /** How tall a {@link #ledgerTab} is. */
    static final int LEDGER_TAB = 20;

    /**
     * One of the tabs down a page's left side, like a ledger's, its visible part from {@code x} to the
     * page's left edge at {@code pageX}: a small item, its label and a count. The open one is drawn after
     * the page and joins it, in the page's fill {@code page}. It works like a tab, so it only clicks when
     * it isn't open already.
     */
    void ledgerTab(GuiGraphics g, ItemStack icon, Component label, String count, int x, int y, int pageX, boolean open, Gui.Tone page, Runnable action) {
        int h = LEDGER_TAB;
        int w = pageX - x;
        // The others run on under the page's frame, the open one through it into the page.
        Gui.sideTab(g, x, y, w + 3, h, open ? page : null);
        if (!open && hovered(x, y, w, h)) {
            Gui.toneFaint(g, x + 3, y + 3, pageX, y + h - 3, Gui.Tone.LIGHT, 64);
        }
        boolean light = open && page == Gui.Tone.PANEL;
        int countWidth = count.isEmpty() ? 0 : Gui.fineWidth(font, count) + 4;
        Gui.smallItem(g, icon, x + 5, y + (h - 12) / 2f);
        Gui.drawClipped(g, font, label.getString(), x + 21, y + (h - 8) / 2, w - 25 - countWidth, light ? TEXT : 0xFFFFFFFF, !light);
        if (!count.isEmpty()) {
            Gui.fine(g, font, count, x + w - 4 - Gui.fineWidth(font, count), y + (h - Gui.fineLine(font)) / 2 + 1, light ? changed() : 0xFFFFD27A);
        }
        add(x, y, w, h, action, label.getString(), Narration.tab(label, open), !open);
    }

    /** Text that can be clicked, underlined under the mouse. Returns its width. */
    int link(GuiGraphics g, Component label, int x, int y, boolean fine, Runnable action, Component... tip) {
        String text = label.getString();
        int w = fine ? Gui.fineWidth(font, text) : font.width(text);
        int h = fine ? Gui.fineLine(font) : font.lineHeight;
        boolean over = hovered(x, y - 1, w, h + 2);
        if (fine) {
            Gui.fine(g, font, text, x, y, over ? linkHovered() : link());
        } else {
            g.drawString(font, text, x, y, over ? linkHovered() : link(), false);
        }
        if (over) {
            g.fill(x, y + h, x + w, y + h + 1, linkHovered());
        }
        add(x, y - 1, w, h + 2, action, text, Narration.button(label, action != null).withHint(tip), true);
        tooltip(x, y - 1, w, h + 2, tip);
        return w;
    }

    /**
     * A 9-pixel icon button, its top left at x, y. The box behind it lights up in {@code lit} under the
     * mouse. {@code name} is its tooltip, and {@code label}, if given, lets the scripted scenarios find it.
     */
    void iconButton(GuiGraphics g, int x, int y, ResourceLocation icon, int lit, Component name, String label, Runnable action) {
        iconButton(g, x, y, icon, lit, 0xFFFFFFFF, true, name, label, action);
    }

    /** The same, drawn in {@code ink} with the soft shadow until the mouse is over it, for one on a light panel. */
    void iconButton(GuiGraphics g, int x, int y, ResourceLocation icon, int lit, int ink, Component name, String label, Runnable action) {
        iconButton(g, x, y, icon, lit, ink, false, name, label, action);
    }

    private void iconButton(GuiGraphics g, int x, int y, ResourceLocation icon, int lit, int ink, boolean onButton, Component name, String label, Runnable action) {
        if (hovered(x - 1, y - 2, 11, 12)) {
            g.fill(x - 1, y - 2, x + 10, y + 10, lit);
            Gui.icon(g, icon, x, y, Icons.SMALL);
        } else {
            Gui.icon(g, icon, x, y, Icons.SMALL, Icons.SMALL, ink, onButton);
        }
        add(x - 1, y - 2, 11, 12, action, label, name == null ? null : Narration.button(name, action != null), true);
        tooltip(x - 1, y - 2, 11, 12, name);
    }

    /** A sliding switch, 17 by 10, green when on. {@code name} is what the narrator calls it. */
    void toggle(GuiGraphics g, int x, int y, boolean on, Component name, Runnable action, Component... tip) {
        g.fill(x, y, x + 17, y + 10, 0xFF000000);
        g.fill(x + 1, y + 1, x + 16, y + 9, on ? 0xFF4F7A3A : 0xFF555555);
        // The knob uses the chest texture's panel tones, so resource packs restyle it.
        int knob = on ? x + 9 : x + 1;
        Gui.tone(g, knob, y + 1, knob + 7, y + 9, Gui.Tone.PANEL);
        Gui.tone(g, knob, y + 1, knob + 6, y + 2, Gui.Tone.LIGHT);
        Gui.tone(g, knob, y + 1, knob + 1, y + 8, Gui.Tone.LIGHT);
        Gui.tone(g, knob + 6, y + 1, knob + 7, y + 9, Gui.Tone.DARK);
        Gui.tone(g, knob, y + 8, knob + 7, y + 9, Gui.Tone.DARK);
        if (hovered(x - 1, y - 1, 19, 12)) {
            g.fill(x - 1, y - 1, x + 18, y, 0xFFFFFFFF);
            g.fill(x - 1, y + 10, x + 18, y + 11, 0xFFFFFFFF);
        }
        add(x - 1, y - 1, 19, 12, action, null, Narration.check(name, on, action != null).withHint(tip), true);
        tooltip(x - 1, y - 1, 19, 12, tip);
    }

    /** A box ticked when on, and its label beside it, both clickable. Returns the width. */
    int check(GuiGraphics g, Component label, int x, int y, boolean on, Runnable action, Component... tip) {
        return check(g, label, label, x, y, on, action, tip);
    }

    /** The same, read out as {@code name}, for a box whose label only says yes or no. */
    int check(GuiGraphics g, Component label, Component name, int x, int y, boolean on, Runnable action, Component... tip) {
        int w = 12 + font.width(label);
        checkBox(g, x, y, on, hovered(x, y - 1, w, 11));
        g.drawString(font, label, x + 12, y + 1, TEXT, false);
        add(x, y - 1, w, 11, action, label.getString(), Narration.check(name, on, action != null).withHint(tip), true);
        tooltip(x, y - 1, w, 11, tip);
        return w;
    }

    /** A check box whose label wraps onto more lines when it's wider than {@code w} allows. Returns its height. */
    int wrappedCheck(GuiGraphics g, Component label, int x, int y, int w, boolean on, Runnable action, Component... tip) {
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(label, Math.max(10, w - 12));
        int h = checkHeight(label, w);
        int textW = 0;
        for (net.minecraft.util.FormattedCharSequence line : lines) {
            textW = Math.max(textW, font.width(line));
        }
        int spotW = Math.min(w, 12 + textW);
        checkBox(g, x, y, on, hovered(x, y - 1, spotW, h + 1));
        int ly = y + 1;
        for (net.minecraft.util.FormattedCharSequence line : lines) {
            g.drawString(font, line, x + 12, ly, TEXT, false);
            ly += font.lineHeight + 1;
        }
        add(x, y - 1, spotW, h + 1, action, label.getString(), Narration.check(label, on, action != null).withHint(tip), true);
        tooltip(x, y - 1, spotW, h + 1, tip);
        return h;
    }

    /** How tall {@link #wrappedCheck} is with this label in this width. */
    int checkHeight(Component label, int w) {
        return Math.max(1, font.split(label, Math.max(10, w - 12)).size()) * (font.lineHeight + 1);
    }

    private void checkBox(GuiGraphics g, int x, int y, boolean on, boolean over) {
        g.fill(x, y, x + 9, y + 9, over ? 0xFFFFFFFF : 0xFFA0A0A0);
        g.fill(x + 1, y + 1, x + 8, y + 8, 0xFF000000);
        if (on) {
            Gui.checkmark(g, x, y);
        }
    }

    /** Width of an icon-only button: room for a 9-pixel icon. */
    static final int ICON_BUTTON = Icons.SMALL + 6;

    /**
     * An icon-only button, {@link #BUTTON} high. {@code label} is its tooltip, above {@code tip} if
     * given, and the name the scripted scenarios find it by. Returns its width.
     */
    int iconOnlyButton(GuiGraphics g, ResourceLocation icon, Component label, int x, int y, boolean active, Runnable action, Component tip) {
        return iconOnlyButton(g, icon, label, x, y, ICON_BUTTON, BUTTON, active, action, tip);
    }

    /** The same, {@code w} by {@code h}, with the icon in the middle. */
    int iconOnlyButton(GuiGraphics g, ResourceLocation icon, Component label, int x, int y, int w, int h, boolean active, Runnable action, Component tip) {
        boolean over = hovered(x, y, w, h);
        Gui.buttonBackground(g, x, y, w, h, !active ? 0 : over ? 2 : 1);
        Gui.icon(g, icon, x + (w - Icons.SMALL) / 2, y + (h - Icons.SMALL) / 2, Icons.SMALL, Icons.SMALL, active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
        add(x, y, w, h, active ? action : null, label.getString(), Narration.button(label, active).withHint(tip), true);
        if (tip == null) {
            tooltip(x, y, w, h, label);
        } else {
            tooltip(x, y, w, h, label, tip);
        }
        return w;
    }

    /** How wide {@link #removableChip} is with this label. */
    int removableChipWidth(String label) {
        return Gui.fineWidth(font, label) + 6 + Icons.SMALL + 1;
    }

    /** A small tag with the remove icon after its label, which takes it away. Returns its width. */
    int removableChip(GuiGraphics g, String label, int x, int y, Runnable action, Component... tip) {
        int w = removableChipWidth(label);
        int h = Gui.fineLine(font) + 4;
        boolean over = hovered(x, y, w, h);
        Gui.outlined(g, x, y, w, h, Gui.ink(0xFF777777, 0x80000000), over ? Gui.ink(0xFFC0C0C0, 0x48FFFFFF) : Gui.ink(0xFFA8A8A8, 0x28FFFFFF));
        int ink = Gui.ink(0xFF303030, 0xFFE0E0E0);
        Gui.fine(g, font, label, x + 3, y + 2, ink);
        Gui.icon(g, Icons.REMOVE, x + w - Icons.SMALL - 2, y + (h - Icons.SMALL) / 2, Icons.SMALL, Icons.SMALL, over ? bad() : ink, false);
        add(x, y, w, h, action, null, Narration.button(Component.literal(label), action != null).withHint(tip), true);
        tooltip(x, y, w, h, tip);
        return w;
    }

    /** A small tag, lit up when on. Returns its width. */
    int chip(GuiGraphics g, String label, int x, int y, boolean on, Runnable action, Component... tip) {
        int w = drawChip(g, label, x, y, on);
        int h = chipHeight();
        add(x, y, w, h, action, null, Narration.button(Component.literal(label), action != null).withHint(tip), true);
        tooltip(x, y, w, h, tip);
        return w;
    }

    /**
     * A chip that's one of a row of choices, like a filter, lit up while it's chosen. It works like a
     * tab, so it only clicks when it isn't chosen already. Returns its width.
     */
    int tabChip(GuiGraphics g, String label, int x, int y, boolean chosen, Runnable action) {
        return tabChip(g, label, x, y, Integer.MAX_VALUE, chosen, action);
    }

    /** The same, at most {@code room} wide: a longer label is cut short, and its tooltip shows all of it. */
    int tabChip(GuiGraphics g, String label, int x, int y, int room, boolean chosen, Runnable action) {
        String shown = Gui.fineClip(font, label, room - 6);
        int w = drawChip(g, shown, x, y, chosen);
        add(x, y, w, chipHeight(), action, label, Narration.tab(Component.literal(label), chosen), !chosen);
        if (!shown.equals(label)) {
            tooltip(x, y, w, chipHeight(), Component.literal(label));
        }
        return w;
    }

    private int drawChip(GuiGraphics g, String label, int x, int y, boolean on) {
        int w = Gui.fineWidth(font, label) + 6;
        int h = chipHeight();
        boolean over = hovered(x, y, w, h);
        Gui.outlined(g, x, y, w, h, on ? 0xFF2B3060 : Gui.ink(0xFF777777, 0x80000000),
                on ? SELECTED : over ? Gui.ink(0xFFC0C0C0, 0x48FFFFFF) : Gui.ink(0xFFA8A8A8, 0x28FFFFFF));
        Gui.fine(g, font, label, x + 3, y + 2, on ? 0xFFFFFFFF : Gui.ink(0xFF303030, 0xFFE0E0E0));
        return w;
    }

    int chipHeight() {
        return Gui.fineLine(font) + 4;
    }

    /** A section's heading, with a line under it. Returns the y below it. */
    int heading(GuiGraphics g, Component title, int x, int y, int w) {
        g.drawString(font, title, x, y, TEXT, false);
        g.fill(x, y + 10, x + w, y + 11, 0xFF8B8B8B);
        return y + 14;
    }

    /** A status bar's fill and text colours, by its kind. Over a dark panel they swap round: a dark bar with light text. */
    static int[] statusColours(int kind) {
        int[] colours = switch (kind) {
            case STATUS_GOOD -> new int[]{0xFFCFE8C0, 0xFF24451A};
            case STATUS_CHANGED -> new int[]{0xFFF1DCAE, 0xFF5A3A00};
            case STATUS_BAD -> new int[]{0xFFF0C0C0, 0xFF6A1010};
            case STATUS_NEW -> new int[]{0xFFC6D4F0, 0xFF1F2F60};
            default -> new int[]{0xFFD6D6D6, 0xFF505050};
        };
        return Gui.darkPanel() ? new int[]{colours[1], colours[0]} : colours;
    }

    /** A coloured status bar with wrapped text. Returns its height. */
    int status(GuiGraphics g, Component text, int x, int y, int w, int kind) {
        int[] colours = statusColours(kind);
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(text, w - 8);
        int h = Math.max(1, lines.size()) * (font.lineHeight + 1) + 3;
        g.fill(x, y, x + w, y + h, colours[0]);
        int ly = y + 2;
        for (net.minecraft.util.FormattedCharSequence line : lines) {
            g.drawString(font, line, x + 4, ly, colours[1], false);
            ly += font.lineHeight + 1;
        }
        return h;
    }
}
