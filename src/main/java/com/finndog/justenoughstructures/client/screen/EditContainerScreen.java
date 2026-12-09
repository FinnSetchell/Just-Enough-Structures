package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.render.EditBar;
import com.finndog.justenoughstructures.network.Codecs;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationSupplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/**
 * A loot container right-clicked in an edit plot, shown as the browser shows one: a roll of its
 * table or every item's chance, with Pack tools a click away to switch its table or edit it.
 */
public final class EditContainerScreen extends BackdropScreen {
    private final ChestPopup popup;
    private final Codecs.EditContainer sent;
    private Button reroll;
    private Button close;
    private HeldBar heldBar;

    private EditContainerScreen(Codecs.EditContainer sent, ChestPopup popup, Component title) {
        super(title);
        this.sent = sent;
        this.popup = popup;
    }

    /** Opens the container the server sent, over the world. */
    public static void open(Minecraft minecraft, Codecs.EditContainer sent) {
        Block block = Regs.value(BuiltInRegistries.BLOCK, sent.block());
        Component title = block.getName();
        StructureSnapshot.Container container = new StructureSnapshot.Container(sent.pos(), sent.block().toString(), sent.table(), 0L, false,
                new StructureSnapshot.Source(sent.template(), sent.spot(), sent.block(), sent.patchedFrom()));
        ChestPopup popup = ChestPopup.forContainer(container, title, sent.size(), 0, 1);
        popup.waiting = sent.waiting();
        popup.icon = new ItemStack(block);
        popup.seed = RandomSource.create().nextLong();
        minecraft.setScreen(new EditContainerScreen(sent, popup, title));
        ResourceLocation table = ResourceLocation.tryParse(sent.table());
        if (table != null) {
            ClientRequests.odds(table).thenAccept(odds -> popup.odds = odds);
            roll(popup);
        }
    }

    private static void roll(ChestPopup popup) {
        ResourceLocation table = ResourceLocation.tryParse(popup.table);
        popup.items = null;
        ClientRequests.loot(table, popup.seed, popup.size).thenAccept(items -> popup.items = items);
    }

    @Override
    protected void init() {
        popup.place(width, height, font);
        reroll = addRenderableWidget(Button.builder(Component.translatable("screen.justenoughstructures.reroll_loot"), b -> rollAgain())
                .bounds(0, 0, ChestPopup.WIDTH - 12 - 48, 20).build());
        close = addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(0, 0, 44, 20).build());
        layoutButtons();
    }

    private void layoutButtons() {
        int rowY = popup.buttonRowY(font);
        reroll.setX(popup.x + 6);
        reroll.setY(rowY);
        close.setX(popup.x + ChestPopup.WIDTH - 50);
        close.setY(rowY);
    }

    private void rollAgain() {
        popup.switchTo(ChestPopup.View.ROLL);
        popup.seed = popup.seed * 6364136223846793005L + 1442695040888963407L;
        roll(popup);
        layoutButtons();
    }

    private void act(ChestPopup.Action action) {
        // A tab clicks when it opens, as a vanilla tab does, and a link whenever it's used.
        if (popup.changes(action)) {
            Gui.clickSound();
        }
        switch (action) {
            case ROLL, ODDS -> {
                popup.switchTo(action == ChestPopup.Action.ODDS ? ChestPopup.View.ODDS : ChestPopup.View.ROLL);
                popup.place(width, height, font);
                layoutButtons();
            }
            case TOOLS_CONTAINER -> {
                Codecs.EditBar bar = EditBar.shown(minecraft);
                minecraft.setScreen(new PackToolsScreen(this, PackToolsScreen.Section.CHESTS, ToolsChests.ChestRef.of(
                        bar == null ? null : bar.structure(), bar == null ? 0L : bar.seed(), popup.container, popup.title, popup.size)));
            }
            case TOOLS_TABLE -> {
                ResourceLocation table = ResourceLocation.tryParse(popup.table);
                if (table != null) {
                    minecraft.setScreen(new PackToolsScreen(this, PackToolsScreen.Section.LOOT, table));
                }
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Gui.beginClipped();
        backdrop(g);
        ItemStack hovered = popup.render(g, font, mouseX, mouseY);
        layoutButtons();
        super.render(g, mouseX, mouseY, partialTick);
        if (!hovered.isEmpty()) {
            List<Component> lines = new ArrayList<>(getTooltipFromItem(minecraft, hovered));
            lines.addAll(popup.hoveredExtra);
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        } else if (popup.hoveredTip != null) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            popup.hoveredTip.forEach(line -> lines.addAll(font.split(line, 220)));
            g.renderTooltip(font, lines, mouseX, mouseY);
        } else if (Gui.clippedAt(mouseX, mouseY) != null) {
            Gui.clippedTooltip(g, font, mouseX, mouseY);
        }
    }

    @Override
    NarrationSupplier narrationAt(double mouseX, double mouseY) {
        return popup.narrationAt(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        heldBar = button == InputConstants.MOUSE_BUTTON_LEFT ? popup.grabBar(mouseX, mouseY) : null;
        if (heldBar != null) {
            return true;
        }
        ChestPopup.Action action = popup.actionAt(mouseX, mouseY);
        if (action != null) {
            act(action);
            return true;
        }
        if (!popup.contains(mouseX, mouseY, font)) {
            onClose();
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (heldBar != null) {
            heldBar.dragTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (heldBar != null) {
            heldBar.letGo();
            heldBar = null;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return popup.scroll(mouseX, mouseY, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The container shown, for the scripted scenarios. */
    public Codecs.EditContainer container() {
        return sent;
    }
}
