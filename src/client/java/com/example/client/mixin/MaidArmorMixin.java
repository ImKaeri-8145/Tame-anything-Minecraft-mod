package com.example.client.mixin;

import com.example.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Armor is not drawn on a player wearing the maid outfit.
@Mixin(HumanoidArmorLayer.class)
public class MaidArmorMixin {
	@Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V",
			at = @At("HEAD"), cancellable = true)
	private void modid$hideArmor(PoseStack poses, SubmitNodeCollector collector, int light,
			HumanoidRenderState state, float limbAngle, float limbDistance, CallbackInfo info) {
		Minecraft client = Minecraft.getInstance();
		if (!(state instanceof AvatarRenderState avatar) || client.level == null) return;
		Entity entity = client.level.getEntity(avatar.id);
		if (entity != null && Boolean.TRUE.equals(entity.getAttached(ExampleMod.MAID))) info.cancel();
	}
}
