package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.client.ClientRequests;
import com.finndog.justenoughstructures.client.render.EditBar;
import com.finndog.justenoughstructures.network.Messages;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/**
 * A loot container right-clicked in an edit plot, shown as the browser shows one: a roll of its
 * table or every item's chance, with Pack tools a click away to switch its table or edit it.
 */
public final class EditContainerScreen extends PopupOverWorldScreen<ChestPopup> {
    private final Messages.EditContainer sent;
    private Button reroll;
    private Button close;

    private EditContainerScreen(Messages.EditContainer sent, ChestPopup popup, Component title) {
        super(title, popup);
        this.sent = sent;
    }

    /** Opens the container the server sent, over the world. */
    public static void open(Minecraft minecraft, Messages.EditContainer sent) {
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

    @Override
    void layoutButtons() {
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

    @Override
    boolean act(double mouseX, double mouseY) {
        ChestPopup.Action action = popup.actionAt(mouseX, mouseY);
        if (action == null) {
            return false;
        }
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
                Messages.EditBar bar = EditBar.shown(minecraft);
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
        return true;
    }

    /** The container shown, for the scripted scenarios. */
    public Messages.EditContainer container() {
        return sent;
    }
}
