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
		if (entity == null || !Boolean.TRUE.equals(entity.getAttached(ExampleMod.LEASHED))) return;

		HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
		// Back leaning forward, hips on the ground.
		model.body.xRot = 0.45F;
		model.body.yRot = 0;
		model.body.y = 9.2F;
		model.body.z = -1.2F;
		model.head.y = 9.2F;
		model.head.z = -1.2F;
		// Arms straight down like front paws.
		model.rightArm.xRot = -0.15F;
		model.leftArm.xRot = -0.15F;
		model.rightArm.zRot = 0;
		model.leftArm.zRot = 0;
		model.rightArm.y = 11.5F;
		model.leftArm.y = 11.5F;
		model.rightArm.z = -1;
		model.leftArm.z = -1;
		// Legs folded out in front.
		model.rightLeg.xRot = -1.4F;
		model.leftLeg.xRot = -1.4F;
		model.rightLeg.yRot = 0.35F;
		model.leftLeg.yRot = -0.35F;
		model.rightLeg.y = 20;
		model.leftLeg.y = 20;
		model.rightLeg.z = 3;
		model.leftLeg.z = 3;
	}
}
