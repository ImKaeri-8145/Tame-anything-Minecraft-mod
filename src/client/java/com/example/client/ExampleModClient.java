package com.example.client;

import com.example.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.core.WritableRegistry;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.Entity;
import java.util.Map;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;

public class ExampleModClient implements ClientModInitializer {
	private static int petId = -1;

	// The same colors make_collars.py uses for the item pictures.
	private static final Map<String, Integer> BANDS = Map.ofEntries(
			Map.entry("white", 0xE9ECEC), Map.entry("orange", 0xF07613), Map.entry("magenta", 0xBD44B3),
			Map.entry("light_blue", 0x3AAFD9), Map.entry("yellow", 0xF8C527), Map.entry("lime", 0x70B919),
			Map.entry("pink", 0xED8DAC), Map.entry("gray", 0x3E4447), Map.entry("light_gray", 0x8E8E86),
			Map.entry("cyan", 0x158991), Map.entry("purple", 0x792AAC), Map.entry("blue", 0x35399D),
			Map.entry("brown", 0x724728), Map.entry("green", 0x546D1B), Map.entry("red", 0xA12722),
			Map.entry("black", 0x141519));

	@SuppressWarnings({ "unchecked", "rawtypes" })
	@Override
	public void onInitializeClient() {
		MenuScreens.register((WritableRegistry<MenuScreens.ScreenConstructor<?, ?>>) BuiltInClientRegistries.MENU_SCREEN,
				ExampleMod.MOB_MENU, MobScreen::new);

		LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
			if (renderer instanceof AvatarRenderer) {
				helper.register(new CollarLayer((AvatarRenderer) renderer));
			}
		});

		ClientPlayNetworking.registerGlobalReceiver(ExampleMod.PetScreen.TYPE,
				(payload, context) -> petId = payload.entityId());

		ClientPlayNetworking.registerGlobalReceiver(ExampleMod.RecipeAnswer.TYPE,
				(payload, context) -> ItemListScreen.show(payload.stacks()));

		// An "Items" button on every inventory, and the drawing for our item list.
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof AbstractContainerScreen) {
				Screens.getWidgets(screen).add(Button.builder(Component.literal("Items"),
						b -> client.setScreenAndShow(new ItemListScreen())).bounds(4, 4, 44, 20).build());
			} else if (screen instanceof ItemListScreen list) {
				list.hook();
			}
		});

		// Add a name box beside a pet's inventory.
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (petId < 0 || !(screen instanceof ContainerScreen || screen instanceof MobScreen)) return;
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

	// Draws the collar around a player's neck.
	private static class CollarLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
		CollarLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
			super(parent);
		}

		@Override
		public void submit(PoseStack poses, SubmitNodeCollector collector, int light, AvatarRenderState state,
				float limbAngle, float limbDistance) {
			Minecraft client = Minecraft.getInstance();
			if (state.isInvisible || client.level == null) return;
			Entity entity = client.level.getEntity(state.id);
			if (entity == null) return;

			if (Boolean.TRUE.equals(entity.getAttached(ExampleMod.MAID))) drawOutfit(poses, collector);

			String collar = entity.getAttached(ExampleMod.COLLAR);
			if (collar == null) return;

			// The name looks like collar_light_blue_gold or electric_collar_red_iron.
			String color = collar.substring(collar.indexOf("collar_") + 7, collar.lastIndexOf('_'));
			int band = 0xFF000000 | BANDS.getOrDefault(color, 0xFFFFFF);
			int tag = collar.endsWith("_gold") ? 0xFFFAD63C : 0xFFD7D7D7;

			poses.pushPose();
			// Follow the body, so it moves when crouching or sitting.
			getParentModel().body.translateAndRotate(poses);
			collector.submitCustomGeometry(poses, RenderTypes.debugFilledBox(), (pose, buffer) -> {
				// Sizes are in skin pixels. Negative z is the front.
				box(pose, buffer, -4.4F, -0.2F, -2.6F, 4.4F, 1.3F, 2.6F, band);
				box(pose, buffer, -1, 1.3F, -3, 1, 3.3F, -2.4F, tag);
			});
			poses.popPose();
		}

		private static final int BLACK = 0xFF1D1D22;
		private static final int WHITE = 0xFFF2F2F2;

		// A black dress with a white apron, cuffs and headband.
		private void drawOutfit(PoseStack poses, SubmitNodeCollector collector) {
			PlayerModel model = getParentModel();

			part(poses, collector, model.body, (pose, buffer) -> {
				box(pose, buffer, -4.3F, 0, -2.35F, 4.3F, 10, 2.35F, BLACK);
				// Skirt.
				box(pose, buffer, -5.2F, 10, -3.2F, 5.2F, 16, 3.2F, BLACK);
				box(pose, buffer, -5.4F, 15.2F, -3.4F, 5.4F, 16.2F, 3.4F, WHITE);
				// Apron and its straps.
				box(pose, buffer, -3, 4, -2.6F, 3, 10, -2.35F, WHITE);
				box(pose, buffer, -3.2F, 10, -3.5F, 3.2F, 15.2F, -3.2F, WHITE);
				box(pose, buffer, -3, 0, -2.55F, -2, 4, -2.35F, WHITE);
				box(pose, buffer, 2, 0, -2.55F, 3, 4, -2.35F, WHITE);
			});
			part(poses, collector, model.rightArm, (pose, buffer) -> {
				box(pose, buffer, -3.4F, -2.4F, -2.4F, 1.4F, 2.5F, 2.4F, BLACK);
				box(pose, buffer, -3.35F, 7.5F, -2.35F, 1.35F, 8.7F, 2.35F, WHITE);
			});
			part(poses, collector, model.leftArm, (pose, buffer) -> {
				box(pose, buffer, -1.4F, -2.4F, -2.4F, 3.4F, 2.5F, 2.4F, BLACK);
				box(pose, buffer, -1.35F, 7.5F, -2.35F, 3.35F, 8.7F, 2.35F, WHITE);
			});
			part(poses, collector, model.head, (pose, buffer) -> {
				box(pose, buffer, -4.7F, -9, -1.5F, 4.7F, -8.3F, 0.2F, WHITE);
				for (int x = -4; x <= 3; x += 2) {
					box(pose, buffer, x, -10, -1.2F, x + 1, -9, -0.2F, WHITE);
				}
			});
		}

		private interface Shape {
			void draw(PoseStack.Pose pose, VertexConsumer buffer);
		}

		private static void part(PoseStack poses, SubmitNodeCollector collector, ModelPart modelPart,
				Shape shape) {
			poses.pushPose();
			modelPart.translateAndRotate(poses);
			collector.submitCustomGeometry(poses, RenderTypes.debugFilledBox(), shape::draw);
			poses.popPose();
		}

		private static void box(PoseStack.Pose pose, VertexConsumer buffer, float x1, float y1, float z1,
				float x2, float y2, float z2, int color) {
			float[][] corners = { { x1, y1, z1 }, { x2, y1, z1 }, { x2, y2, z1 }, { x1, y2, z1 },
					{ x1, y1, z2 }, { x2, y1, z2 }, { x2, y2, z2 }, { x1, y2, z2 } };
			int[][] faces = { { 0, 1, 2, 3 }, { 5, 4, 7, 6 }, { 4, 0, 3, 7 }, { 1, 5, 6, 2 },
					{ 4, 5, 1, 0 }, { 3, 2, 6, 7 } };
			for (int[] face : faces) {
				// Both directions, so no side disappears.
				for (int i = 0; i < 4; i++) vertex(pose, buffer, corners[face[i]], color);
				for (int i = 3; i >= 0; i--) vertex(pose, buffer, corners[face[i]], color);
			}
		}

		private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, float[] point, int color) {
			buffer.addVertex(pose, point[0] / 16, point[1] / 16, point[2] / 16).setColor(color);
		}
	}
}
