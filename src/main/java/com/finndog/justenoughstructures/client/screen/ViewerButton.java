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
 * puts it, and only there while a recipe viewer shows its own overlay. Until it's first clicked it has a
 * yellow "!".
 *
 * <p>The viewers have no way for another mod to put a button in their overlay, so this is JES's own
 * widget, added as the screen opens, and JEI and REI are told to keep their lists off it. EMI keeps the
 * whole row left of the container clear for its own buttons already.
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
        if (!(screen instanceof AbstractContainerScreen<?> container) || !viewerInstalled()) {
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
        int x = ViewerButtonSpot.x(screen.width, leftPos);
        setX(x);
        setY(ViewerButtonSpot.y(screen.height));
        visible = ViewerButtonSpot.fits(x) && ClientState.viewerButton && !ClientState.isCommandOnly() && viewerShown();
    }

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

    /** Whether an installed recipe viewer shows its overlay now, so the button hides when the player hides it. */
    private static boolean viewerShown() {
        Map<String, String> mods = JustEnoughStructures.modVersions();
        try {
            //? if emi {
            if (mods.containsKey("emi") && EmiOverlay.shown()) {
                return true;
            }
            //?}
            //? if jei {
            if (mods.containsKey("jei") && JesJeiPlugin.listShown()) {
                return true;
            }
            //?}
            //? if rei {
            if (mods.containsKey("roughlyenoughitems") && JesReiPlugin.overlayShown()) {
                return true;
            }
            //?}
        } catch (RuntimeException | LinkageError e) {
            // A viewer that changed beyond what JES knows: the button stays, rather than never showing.
            JesLog.warnOnce("viewer-button-shown", "Couldn't ask the recipe viewer whether it's shown, so the button beside it always is", e);
            return true;
        }
        return false;
    }
}
