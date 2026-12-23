package com.example.client;

import com.example.MobMenu;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

// Looks like the player's inventory, drawn with plain rectangles.
public class MobScreen extends AbstractContainerScreen<MobMenu> {
	public MobScreen(MobMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, 176, 186);
		inventoryLabelY = 93;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		int left = (width - imageWidth) / 2;
		int top = (height - imageHeight) / 2;

		// Grey panel with a light top edge and a dark bottom edge.
		graphics.fill(left - 1, top - 1, left + imageWidth + 1, top + imageHeight + 1, 0xFF000000);
		graphics.fill(left, top, left + imageWidth, top + imageHeight, 0xFF555555);
		graphics.fill(left, top, left + imageWidth - 2, top + imageHeight - 2, 0xFFFFFFFF);
		graphics.fill(left + 2, top + 2, left + imageWidth - 2, top + imageHeight - 2, 0xFFC6C6C6);

		for (Slot slot : menu.slots) {
			int x = left + slot.x - 1;
			int y = top + slot.y - 1;
			graphics.fill(x, y, x + 18, y + 18, 0xFFFFFFFF);
			graphics.fill(x, y, x + 17, y + 17, 0xFF373737);
			graphics.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
		}
	}
}
