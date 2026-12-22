package com.example.client;

import com.example.ExampleMod;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;

public class ExampleModClient implements ClientModInitializer {
	private static int petId = -1;

	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(ExampleMod.PetScreen.TYPE,
				(payload, context) -> petId = payload.entityId());

		// Add a name box beside a pet's inventory.
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (petId < 0 || !(screen instanceof ContainerScreen)) return;
			int id = petId;
			int x = width / 2 + 92;
			int y = height / 2 - 30;

			EditBox box = new EditBox(client.font, x, y, 90, 20, Component.literal("Name"));
			box.setMaxLength(50);
			Button button = Button.builder(Component.literal("Name (1 level)"), b ->
					ClientPlayNetworking.send(new ExampleMod.NamePet(id, box.getValue())))
					.bounds(x, y + 24, 90, 20).build();
			Screens.getWidgets(screen).add(box);
			Screens.getWidgets(screen).add(button);

			// Typing "e" in the box must not close the inventory.
			ScreenKeyboardEvents.allowKeyPress(screen).register((current, event) -> {
				if (!box.isFocused() || event.isEscape()) return true;
				box.keyPressed(event);
				return false;
			});
			ScreenEvents.remove(screen).register(removed -> petId = -1);
		});
	}
}
