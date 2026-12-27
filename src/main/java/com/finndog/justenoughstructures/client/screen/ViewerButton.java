package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.JesLog;
import com.finndog.justenoughstructures.JustEnoughStructures;
import com.finndog.justenoughstructures.client.ClientState;
import com.finndog.justenoughstructures.client.JesClient;
import com.finndog.justenoughstructures.client.ViewerButtonSpot;
import com.finndog.justenoughstructures.mixin.AbstractContainerScreenAccessor;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
//? if emi {
import com.finndog.justenoughstructures.compat.emi.EmiOverlay;
//?}
//? if jei {
import com.finndog.justenoughstructures.compat.jei.JesJeiPlugin;
//?}
//? if rei {
import com.finndog.justenoughstructures.compat.rei.JesReiPlugin;
//?}

/**
 * The chest button at the bottom of EMI, JEI or REI that opens the browser, where {@link ViewerButtonSpot}
 * puts it for the viewer that shows its overlay, and only while one does: on container screens, and on
 * each viewer's own recipe screen, where the viewer shows its overlay too. With more than one shown on a
 * container, EMI's spot wins, then JEI's. Until it's first clicked it has a yellow "!".
 *
 * <p>The viewers have no way for another mod to put a button in their overlay, so this is JES's own
 * widget, added as the screen opens, and each viewer is told to keep its lists off it.
 */
public final class ViewerButton extends JesButton {
    private static final int SIZE = ViewerButtonSpot.SIZE;
    private static final ResourceLocation BADGE = JustEnoughStructures.id("textures/gui/new_badge.png");

    private static ViewerButton current;
    private static ItemStack chest;

    private final Screen screen;

    private ViewerButton(Screen screen) {
        super(0, 0, SIZE, SIZE, Component.translatable("screen.justenoughstructures.viewer_button"), button -> open(screen));
        this.screen = screen;
        Component key = JesClient.OPEN.getTranslatedKeyMessage();
        setTooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.viewer_button")
                .append("\n").append(Component.translatable("screen.justenoughstructures.viewer_button.hint", key).withStyle(ChatFormatting.GRAY))));
    }

    /**
     * Called as any screen opens or is resized: adds the button to a container screen or a recipe viewer's
     * own recipe screen, if a recipe viewer is installed.
     */
    public static void afterInit(Screen screen, Consumer<AbstractWidget> addWidget) {
        // In creative the inventory switches to the creative one in its own init, so its after-init comes
        // after the creative screen's, for a screen that never shows: only the shown screen gets the button.
        if (!viewerInstalled() || Minecraft.getInstance().screen != screen
                || !(screen instanceof AbstractContainerScreen<?> || recipeScreen(screen) != Viewer.NONE)) {
            return;
        }
        ClientState.load();
        ViewerButton button = new ViewerButton(screen);
        current = button;
        button.place();
        addWidget.accept(button);
    }

    /**
     * Called before {@code screen} gets a mouse click: presses the button if the click is on it, and says
     * whether it did, for the loader to keep the click from the screen. REI 21 and later offer a click on
     * their recipe screen only to the first widget under it, their own first, so the button never got one there.
     */
    public static boolean takeClick(Screen screen, double mouseX, double mouseY, int mouseButton) {
        ViewerButton button = current;
        if (button == null || button.screen != screen || !button.visible || !button.isMouseOver(mouseX, mouseY)) {
            return false;
        }
        //? if >=1.21.11 {
        /*return button.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(mouseX, mouseY,
                new net.minecraft.client.input.MouseButtonInfo(mouseButton, 0)), false);
        *///?} else {
        return button.mouseClicked(mouseX, mouseY, mouseButton);
        //?}
    }

    /** Every client tick: moves the button with the recipe book, and shows it only while the viewer shows. */
    public static void tick(Minecraft minecraft) {
        if (current != null) {
            if (minecraft.screen == current.screen) {
                current.place();
            } else {
                current = null;
            }
        }
    }

    /**
     * The area the button and its "!" cover on {@code screen}, for the viewers to keep their lists off,
     * or none while it isn't shown there.
     */
    public static List<int[]> area(Screen screen) {
        ViewerButton button = current;
        if (button == null || button.screen != screen || !button.visible) {
            return List.of();
        }
        return List.of(new int[] {button.getX(), button.getY() - 3, SIZE + 1, SIZE + 3});
    }

    private void place() {
        Viewer viewer = shownViewer(screen);
        int leftPos = leftPos(screen, viewer);
        boolean fits;
        if (viewer == Viewer.JEI) {
            setX(ViewerButtonSpot.jeiX(leftPos));
            setY(ViewerButtonSpot.jeiY(screen.height, leftPos));
            fits = ViewerButtonSpot.fitsJei(leftPos);
        } else if (viewer == Viewer.REI) {
            setX(ViewerButtonSpot.reiX(leftPos));
            setY(ViewerButtonSpot.reiY(screen.height, leftPos));
            fits = ViewerButtonSpot.fitsRei(leftPos);
        } else {
            setX(ViewerButtonSpot.emiX(screen.width, leftPos));
            setY(ViewerButtonSpot.emiY(screen.width, screen.height, leftPos));
            fits = ViewerButtonSpot.fitsEmi(leftPos);
        }
        visible = viewer != Viewer.NONE && fits && ClientState.viewerButton && !ClientState.isCommandOnly();
    }

    /** Which viewer's spot the button takes: the viewer showing its overlay, or none. */
    private enum Viewer { NONE, EMI, JEI, REI }

    private static void open(Screen screen) {
        if (!ClientState.viewerButtonClicked) {
            ClientState.viewerButtonClicked = true;
            ClientState.save();
        }
        JesScreen browser = new JesScreen(screen);
        //? if rei {
        if (recipeScreen(screen) == Viewer.REI) {
            browser.afterClose(JesReiPlugin.keepWhereBackGoes());
        }
        //?}
        Minecraft.getInstance().setScreen(browser);
    }

    /** The chest in place of the words, which stay the button's name for the narrator, as on the Pack tools button. */
    @Override
    public void renderString(GuiGraphics g, Font font, int colour) {
        // The vanilla chest, so packs restyle it.
        if (chest == null) {
            chest = new ItemStack(Items.CHEST);
        }
        g.renderItem(chest, getX() + 2, getY() + 2);
        if (!ClientState.viewerButtonClicked) {
            Gui.push(g);
            // Over the item, which is drawn raised.
            Gui.lift(g, 200);
            Gui.blit(g, BADGE, getX() + 14, getY() - 3, 0, 0, 7, 10, 7, 10);
            Gui.pop(g);
        }
    }

    /** Whether a recipe viewer this build works with is installed. */
    private static boolean viewerInstalled() {
        Map<String, String> mods = JustEnoughStructures.modVersions();
        boolean installed = false;
        //? if emi {
        installed |= mods.containsKey("emi");
        //?}
        //? if jei {
        installed |= mods.containsKey("jei");
        //?}
        //? if rei {
        installed |= mods.containsKey("roughlyenoughitems");
        //?}
        return installed;
    }

    /**
     * The installed recipe viewer that shows its overlay on {@code screen} now, so the button hides when the
     * player hides it: any of them on a container, only its own on a viewer's recipe screen.
     */
    private static Viewer shownViewer(Screen screen) {
        Map<String, String> mods = JustEnoughStructures.modVersions();
        boolean container = screen instanceof AbstractContainerScreen<?>;
        try {
            Viewer own = container ? Viewer.NONE : recipeScreen(screen);
            //? if emi {
            if (mods.containsKey("emi") && (container || own == Viewer.EMI) && EmiOverlay.shown()) {
                return Viewer.EMI;
            }
            //?}
            //? if jei {
            if (mods.containsKey("jei") && (container || own == Viewer.JEI) && JesJeiPlugin.listShown()) {
                return Viewer.JEI;
            }
            //?}
            //? if rei {
            if (mods.containsKey("roughlyenoughitems") && (container || own == Viewer.REI) && JesReiPlugin.overlayShown()) {
                return Viewer.REI;
            }
            //?}
        } catch (RuntimeException | LinkageError e) {
            // A viewer that changed beyond what JES knows: on a container the button stays, in EMI's spot,
            // rather than never showing.
            JesLog.warnOnce("viewer-button-shown", "Couldn't ask the recipe viewer whether it's shown, so the button beside it always is", e);
            return container ? Viewer.EMI : Viewer.NONE;
        }
        return Viewer.NONE;
    }

    /** Which installed viewer's own recipe screen {@code screen} is, or none. */
    private static Viewer recipeScreen(Screen screen) {
        Map<String, String> mods = JustEnoughStructures.modVersions();
        try {
            //? if emi {
            if (mods.containsKey("emi") && EmiOverlay.recipeScreenLeft(screen) >= 0) {
                return Viewer.EMI;
            }
            //?}
            //? if jei {
            if (mods.containsKey("jei") && JesJeiPlugin.recipeScreenLeft(screen) >= 0) {
                return Viewer.JEI;
            }
            //?}
            //? if rei {
            if (mods.containsKey("roughlyenoughitems") && JesReiPlugin.recipeScreenLeft(screen) >= 0) {
                return Viewer.REI;
            }
            //?}
        } catch (RuntimeException | LinkageError e) {
            JesLog.warnOnce("viewer-button-recipes", "Couldn't ask the recipe viewer about its recipe screen, so the button isn't shown there", e);
        }
        return Viewer.NONE;
    }

    /**
     * Where what {@code screen} shows starts on the left, which the button keeps clear of: a container's
     * panel, or a recipe screen's as {@code viewer} keeps its lists off it.
     */
    private static int leftPos(Screen screen, Viewer viewer) {
        if (screen instanceof AbstractContainerScreen<?>) {
            return ((AbstractContainerScreenAccessor) screen).justenoughstructures$leftPos();
        }
        try {
            //? if emi {
            if (viewer == Viewer.EMI) {
                return EmiOverlay.recipeScreenLeft(screen);
            }
            //?}
            //? if jei {
            if (viewer == Viewer.JEI) {
                return JesJeiPlugin.recipeScreenLeft(screen);
            }
            //?}
            //? if rei {
            if (viewer == Viewer.REI) {
                return JesReiPlugin.recipeScreenLeft(screen);
            }
            //?}
        } catch (RuntimeException | LinkageError e) {
            JesLog.warnOnce("viewer-button-recipes", "Couldn't ask the recipe viewer about its recipe screen, so the button isn't shown there", e);
        }
        // No room, so the button stays hidden.
        return 0;
    }
}
