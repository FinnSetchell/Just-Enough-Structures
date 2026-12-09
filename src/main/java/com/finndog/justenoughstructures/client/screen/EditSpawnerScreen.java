package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.Nbt;
import com.finndog.justenoughstructures.Regs;
import com.finndog.justenoughstructures.capture.StructureSnapshot;
import com.finndog.justenoughstructures.capture.TrialSpawners;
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
import net.minecraft.util.FormattedCharSequence;

/**
 * A spawner or trial spawner right-clicked in an edit plot, shown as the browser shows one: the mobs
 * it makes, with Pack tools a click away to change its mob or make it the other kind of spawner.
 */
public final class EditSpawnerScreen extends BackdropScreen {
    private final SpawnerPopup popup;
    private final Codecs.EditSpawner sent;
    private Button close;
    private HeldBar heldBar;

    private EditSpawnerScreen(Codecs.EditSpawner sent, SpawnerPopup popup, Component title) {
        super(title);
        this.sent = sent;
        this.popup = popup;
    }

    /** Opens the spawner the server sent, over the world. */
    public static void open(Minecraft minecraft, Codecs.EditSpawner sent) {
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

    private void layoutButtons() {
        close.setX(popup.x + SpawnerPopup.WIDTH - 50);
        close.setY(popup.buttonRowY(font));
    }

    private void act(SpawnerPopup.Action action) {
        if (action == SpawnerPopup.Action.TOOLS) {
            Gui.clickSound();
            Codecs.EditBar bar = EditBar.shown(minecraft);
            minecraft.setScreen(new PackToolsScreen(this, PackToolsScreen.Section.SPAWNERS, ToolsSpawners.SpawnerRef.of(
                    bar == null ? null : bar.structure(), bar == null ? 0L : bar.seed(), popup.spawner, Nbt.hasList(sent.tag(), TrialSpawners.TAG))));
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Gui.beginClipped();
        backdrop(g);
        popup.render(g, font, mouseX, mouseY);
        layoutButtons();
        super.render(g, mouseX, mouseY, partialTick);
        if (popup.hoveredTip != null) {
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
        SpawnerPopup.Action action = popup.actionAt(mouseX, mouseY);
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

    /** The spawner shown, for the scripted scenarios. */
    public Codecs.EditSpawner spawner() {
        return sent;
    }
}
