package com.finndog.justenoughstructures.client.screen;

import com.finndog.justenoughstructures.server.PlacedStructure;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * One block of a change in the Your changes list, opened from its row, as the Blocks tab's popup goes
 * through the blocks of a kind: what was there in the first slot and what's there now in the third,
 * why a save leaves it out, if it does, and its arrows going through the row's other blocks.
 */
final class ChangePopup extends SidePopup {
    final PlacedStructure.Listed change;
    private final Component reason;

    ChangePopup(PlacedStructure.Listed change, Component title, Component reason, int index, int count) {
        super(title, index, count);
        this.change = change;
        this.reason = reason;
    }

    private int infoHeight(Font font) {
        int height = 5 + 3 + 20 + 6;
        if (reason != null) {
            height += Gui.fineLine(font) + 1;
        }
        if (Gui.advanced()) {
            height += Gui.fineLine(font) + 1;
        }
        return height;
    }

    @Override
    int height(Font font) {
        return 17 + 18 + 7 + infoHeight(font);
    }

    @Override
    public ItemStack render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        hoveredTip = null;
        // The chest's frame, as the Blocks tab's popup: its title bar, a row of slots, then its bottom edge.
        Gui.blit(g, TEXTURE, x, y, 0, 0, WIDTH, 17);
        Gui.blit(g, TEXTURE, x, y + 17, 0, 17, WIDTH, 18);
        Gui.blit(g, TEXTURE, x, y + 35, 0, 215, WIDTH, 7);
        renderTitle(g, font);

        Block before = block(change.before());
        Block after = block(change.after());
        ItemStack hovered = ItemStack.EMPTY;
        for (int slot = 0; slot < 9; slot++) {
            int sx = x + 8 + slot * 18;
            int sy = y + 18;
            if (slot == 1) {
                // The arrow between what was there and what's there now, in place of a slot.
                Gui.tone(g, sx - 1, sy - 1, sx + 17, sy + 17, Gui.Tone.PANEL);
                g.drawString(font, "→", sx + 5, sy + 4, Gui.label(), false);
                continue;
            }
            if (slot > 2) {
                Gui.tone(g, sx - 1, sy - 1, sx + 17, sy + 17, Gui.Tone.SLOT);
                continue;
            }
            ItemStack stack = ChangesScreen.icon(slot == 0 ? before : after);
            g.renderItem(stack, sx, sy);
            if (!stack.isEmpty() && mouseX >= sx - 1 && mouseX < sx + 17 && mouseY >= sy - 1 && mouseY < sy + 17) {
                g.fill(sx, sy, sx + 16, sy + 16, 0x80FFFFFF);
                hoveredTip = List.of((slot == 0 ? before : after).getName());
            }
        }

        int infoTop = y + 17 + 18 + 7;
        Gui.panel(g, x, infoTop, WIDTH, infoHeight(font));
        int ty = infoTop + 5;
        if (reason != null) {
            Gui.fineClipped(g, font, reason.getString(), x + 7, ty, WIDTH - 14, Gui.ink(0xFF8A4A00, 0xFFFFB060));
            ty += Gui.fineLine(font) + 1;
        }
        if (Gui.advanced()) {
            Gui.fineClipped(g, font, BuiltInRegistries.BLOCK.getKey(before) + " → " + BuiltInRegistries.BLOCK.getKey(after), x + 7, ty, WIDTH - 14,
                    Gui.labelSoftSmall());
        }
        return hovered;
    }

    private static Block block(net.minecraft.world.level.block.state.BlockState state) {
        return state == null ? Blocks.AIR : state.getBlock();
    }
}
