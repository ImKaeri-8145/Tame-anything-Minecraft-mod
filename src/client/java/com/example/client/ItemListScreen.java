package com.example.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.ExampleMod;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

// A searchable list of every item. Left-click: how to make it. Right-click: what it makes.
public class ItemListScreen extends Screen {
	private static String search = "";
	private static int page;

	private final List<ItemStack> shown = new ArrayList<>();
	// Empty while browsing; 11 stacks per recipe otherwise.
	private List<ItemStack> recipes = List.of();
	private boolean viewing;
	private int recipe;

	ItemListScreen() {
		super(Component.literal("Items"));
	}

	static void show(List<ItemStack> stacks) {
		if (Minecraft.getInstance().gui.screen() instanceof ItemListScreen list) {
			list.recipes = stacks;
			list.recipe = 0;
			list.viewing = true;
		}
	}

	@Override
	protected void init() {
		EditBox box = new EditBox(font, width / 2 - 80, 8, 160, 20, Component.literal("Search"));
		box.setValue(search);
		box.setResponder(text -> {
			search = text;
			page = 0;
			viewing = false;
			filter();
		});
		addRenderableWidget(box);
		setInitialFocus(box);

		addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1))
				.bounds(width / 2 - 80, height - 26, 40, 20).build());
		addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1))
				.bounds(width / 2 + 40, height - 26, 40, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Back"), b -> {
			if (viewing) viewing = false;
			else onClose();
		}).bounds(width / 2 - 30, height - 26, 60, 20).build());

		filter();
	}

	private void filter() {
		shown.clear();
		String wanted = search.toLowerCase(Locale.ROOT).strip();
		BuiltInRegistries.ITEM.forEach(item -> {
			ItemStack stack = new ItemStack(item);
			if (!stack.isEmpty() && stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(wanted)) {
				shown.add(stack);
			}
		});
	}

	private int columns() {
		return Math.max(1, (width - 20) / 18);
	}

	private int perPage() {
		return columns() * Math.max(1, (height - 70) / 18);
	}

	private void turn(int step) {
		if (viewing) {
			recipe = Math.floorMod(recipe + step, Math.max(1, recipes.size() / 11));
		} else {
			page = Math.floorMod(page + step, Math.max(1, (shown.size() + perPage() - 1) / perPage()));
		}
	}

	// Where each stack currently on screen is drawn.
	private List<Spot> spots() {
		List<Spot> spots = new ArrayList<>();
		if (!viewing) {
			int left = (width - columns() * 18) / 2;
			for (int i = 0; i < perPage() && page * perPage() + i < shown.size(); i++) {
				spots.add(new Spot(shown.get(page * perPage() + i),
						left + i % columns() * 18, 36 + i / columns() * 18));
			}
		} else if (!recipes.isEmpty()) {
			int x = width / 2 - 60;
			int y = height / 2 - 27;
			for (int i = 0; i < 9; i++) {
				spots.add(new Spot(recipes.get(recipe * 11 + i), x + i % 3 * 18, y + i / 3 * 18));
			}
			spots.add(new Spot(recipes.get(recipe * 11 + 9), x + 70, y + 18));
			spots.add(new Spot(recipes.get(recipe * 11 + 10), x + 104, y + 18));
		}
		return spots;
	}

	private record Spot(ItemStack stack, int x, int y) {
		boolean has(double mouseX, double mouseY) {
			return mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18;
		}
	}

	private double mouseX() {
		return minecraft.mouseHandler.xpos() * width / minecraft.getWindow().getScreenWidth();
	}

	private double mouseY() {
		return minecraft.mouseHandler.ypos() * height / minecraft.getWindow().getScreenHeight();
	}

	// Called every time the screen is set up.
	void hook() {
		ScreenEvents.afterExtract(this).register((screen, graphics) -> draw(graphics));
		ScreenMouseEvents.allowMouseClick(this).register((screen, event) -> {
			for (Spot spot : spots()) {
				if (!spot.stack().isEmpty() && spot.has(event.x(), event.y())) {
					ClientPlayNetworking.send(new ExampleMod.RecipeAsk(
							ExampleMod.itemId(spot.stack()), event.button() == 1));
					return false;
				}
			}
			return true;
		});
	}

	private void draw(GuiGraphicsExtractor graphics) {
		if (viewing) {
			String text = recipes.isEmpty() ? "No recipe found"
					: "Recipe " + (recipe + 1) + " of " + recipes.size() / 11 + "   (grid, station, result)";
			graphics.centeredText(font, text, width / 2, height / 2 - 45, 0xFFFFFFFF);
		}
		for (Spot spot : spots()) {
			graphics.fill(spot.x(), spot.y(), spot.x() + 17, spot.y() + 17, 0x60FFFFFF);
			if (!spot.stack().isEmpty()) graphics.item(spot.stack(), spot.x(), spot.y());
		}
		for (Spot spot : spots()) {
			if (!spot.stack().isEmpty() && spot.has(mouseX(), mouseY())) {
				graphics.setTooltipForNextFrame(font, spot.stack(), (int) mouseX(), (int) mouseY());
			}
		}
	}
}
