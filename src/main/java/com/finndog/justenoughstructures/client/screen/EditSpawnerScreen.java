package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.capture.TrialSpawners;
import com.finndog.justenoughstructures.client.render.EditBar;
import com.finndog.justenoughstructures.network.Messages;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

/**
 * A spawner or trial spawner right-clicked in an edit plot, shown as the browser shows one: the mobs
 * it makes, with Pack tools a click away to change its mob or make it the other kind of spawner.
 */
public final class EditSpawnerScreen extends PopupOverWorldScreen<SpawnerPopup> {
    private final Messages.EditSpawner sent;
    private Button close;

    private EditSpawnerScreen(Messages.EditSpawner sent, SpawnerPopup popup, Component title) {
        super(title, popup);
        this.sent = sent;
    }

    /** Opens the spawner the server sent, over the world. */
    public static void open(Minecraft minecraft, Messages.EditSpawner sent) {
        Component title = Regs.value(BuiltInRegistries.BLOCK, sent.block()).getName();
        StructureSnapshot.Spawner spawner = new StructureSnapshot.Spawner(sent.pos(), sent.mob(), sent.others(),
                new StructureSnapshot.Source(sent.template(), sent.spot(), sent.block(), sent.patchedFrom()));
        minecraft.setScreen(new EditSpawnerScreen(sent, new SpawnerPopup(spawner, sent.tag(), title, 0, 1), title));
    }

    @Override
    protected void init() {
        popup.placeAt((width - SpawnerPopup.WIDTH) / 2, height, font);
        close = addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(0, 0, 44, 20).build());
        layoutButtons();
    }

    @Override
    void layoutButtons() {
        close.setX(popup.x + SpawnerPopup.WIDTH - 50);
        close.setY(popup.buttonRowY(font));
    }

    @Override
    boolean act(double mouseX, double mouseY) {
        SpawnerPopup.Action action = popup.actionAt(mouseX, mouseY);
        if (action == null) {
            return false;
        }
        if (action == SpawnerPopup.Action.TOOLS) {
            Gui.clickSound();
            Messages.EditBar bar = EditBar.shown(minecraft);
            minecraft.setScreen(new PackToolsScreen(this, PackToolsScreen.Section.SPAWNERS, ToolsSpawners.SpawnerRef.of(
                    bar == null ? null : bar.structure(), bar == null ? 0L : bar.seed(), popup.spawner, Nbt.hasList(sent.tag(), TrialSpawners.TAG))));
        }
        return true;
    }

    /** The spawner shown, for the scripted scenarios. */
    public Messages.EditSpawner spawner() {
        return sent;
    }
}
