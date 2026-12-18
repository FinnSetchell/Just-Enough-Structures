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
 * puts it for the viewer that shows its overlay, and only while one does. With more than one shown, EMI's
 * spot wins, then JEI's. Until it's first clicked it has a yellow "!".
 *
 * <p>The viewers have no way for another mod to put a button in their overlay, so this is JES's own
 * widget, added as the screen opens, and each viewer is told to keep its lists off it.
 */
public final class ViewerButton extends JesButton {
    private static final int SIZE = ViewerButtonSpot.SIZE;
    private static final ResourceLocation BADGE = JustEnoughStructures.id("textures/gui/new_badge.png");

    private static ViewerButton current;
    private static ItemStack chest;

    private final AbstractContainerScreen<?> screen;

    private ViewerButton(AbstractContainerScreen<?> screen) {
        super(0, 0, SIZE, SIZE, Component.translatable("screen.justenoughstructures.viewer_button"), button -> open(screen));
        this.screen = screen;
        Component key = JesClient.OPEN.getTranslatedKeyMessage();
        setTooltip(Tooltip.create(Component.translatable("screen.justenoughstructures.viewer_button")
                .append("\n").append(Component.translatable("screen.justenoughstructures.viewer_button.hint", key).withStyle(ChatFormatting.GRAY))));
    }

    /** Called as any screen opens or is resized: adds the button to a container screen, if a recipe viewer is installed. */
    public static void afterInit(Screen screen, Consumer<AbstractWidget> addWidget) {
        // In creative the inventory switches to the creative one in its own init, so its after-init comes
        // after the creative screen's, for a screen that never shows: only the shown screen gets the button.
        if (!(screen instanceof AbstractContainerScreen<?> container) || !viewerInstalled() || Minecraft.getInstance().screen != screen) {
            return;
        }
        ClientState.load();
        ViewerButton button = new ViewerButton(container);
        current = button;
        button.place();
        addWidget.accept(button);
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
        int leftPos = ((AbstractContainerScreenAccessor) screen).justenoughstructures$leftPos();
        Viewer viewer = shownViewer();
        boolean fits;
        if (viewer == Viewer.JEI) {
            setX(ViewerButtonSpot.jeiX(leftPos));
            setY(ViewerButtonSpot.jeiY(screen.height, leftPos));
            fits = ViewerButtonSpot.fitsJei(leftPos);
        } else if (viewer == Viewer.REI) {
            setX(ViewerButtonSpot.reiX());
            setY(ViewerButtonSpot.reiY(screen.height));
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

    private static void open(AbstractContainerScreen<?> screen) {
        if (!ClientState.viewerButtonClicked) {
            ClientState.viewerButtonClicked = true;
            ClientState.save();
        }
        Minecraft.getInstance().setScreen(new JesScreen(screen));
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

    /** The installed recipe viewer that shows its overlay now, so the button hides when the player hides it. */
    private static Viewer shownViewer() {
        Map<String, String> mods = JustEnoughStructures.modVersions();
        try {
            //? if emi {
            if (mods.containsKey("emi") && EmiOverlay.shown()) {
                return Viewer.EMI;
            }
            //?}
            //? if jei {
            if (mods.containsKey("jei") && JesJeiPlugin.listShown()) {
                return Viewer.JEI;
            }
            //?}
            //? if rei {
            if (mods.containsKey("roughlyenoughitems") && JesReiPlugin.overlayShown()) {
                return Viewer.REI;
            }
            //?}
        } catch (RuntimeException | LinkageError e) {
            // A viewer that changed beyond what JES knows: the button stays, in EMI's spot, rather than
            // never showing.
            JesLog.warnOnce("viewer-button-shown", "Couldn't ask the recipe viewer whether it's shown, so the button beside it always is", e);
            return Viewer.EMI;
        }
        return Viewer.NONE;
    }
}
