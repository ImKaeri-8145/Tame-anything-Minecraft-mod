package com.example.client.mixin;

import com.example.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// A leashed player who crouches sits like a dog.
@Mixin(HumanoidModel.class)
public class ExampleClientMixin {
	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
	private void modid$dogSit(HumanoidRenderState state, CallbackInfo info) {
		if (!(state instanceof AvatarRenderState avatar) || !state.isCrouching) return;
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) return;
		Entity entity = client.level.getEntity(avatar.id);
		// Sits when on a lead or wearing a collar.
		if (entity == null || !(Boolean.TRUE.equals(entity.getAttached(ExampleMod.LEASHED))
				|| entity.getAttached(ExampleMod.COLLAR) != null)) return;

		HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
		// Sitting up like a puppy: bottom on the ground, chest up.
		model.body.xRot = 0.25F;
		model.body.yRot = 0;
		model.body.y = 8.4F;
		model.body.z = 0;
		model.head.y = 8.4F;
		model.head.z = 0;
		// A curious head tilt.
		model.head.zRot = 0.18F;
		// Front paws together on the ground, between the knees.
		model.rightArm.xRot = -0.25F;
		model.leftArm.xRot = -0.25F;
		model.rightArm.yRot = 0;
		model.leftArm.yRot = 0;
		model.rightArm.zRot = -0.12F;
		model.leftArm.zRot = 0.12F;
		model.rightArm.y = 11.2F;
		model.leftArm.y = 11.2F;
		model.rightArm.z = -0.5F;
		model.leftArm.z = -0.5F;
		// Back legs folded, knees out to the sides.
		model.rightLeg.xRot = -1.45F;
		model.leftLeg.xRot = -1.45F;
		model.rightLeg.yRot = 0.6F;
		model.leftLeg.yRot = -0.6F;
		model.rightLeg.x = -2.6F;
		model.leftLeg.x = 2.6F;
		model.rightLeg.y = 20;
		model.leftLeg.y = 20;
		model.rightLeg.z = 3;
		model.leftLeg.z = 3;
	}
}
