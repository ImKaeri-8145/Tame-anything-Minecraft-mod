package com.example;

import java.util.UUID;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class ExampleMod implements ModInitializer {
	// Who owns a tamed mob. Saved with the world.
	private static final AttachmentType<UUID> OWNER = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("modid", "owner"), UUIDUtil.CODEC);

	@Override
	public void onInitialize() {
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			// Wolves, cats and parrots keep their normal taming.
			if (player.isSpectator() || !(entity instanceof Mob mob) || mob instanceof TamableAnimal) {
				return InteractionResult.PASS;
			}

			boolean monster = mob instanceof Enemy;
			ItemStack stack = player.getItemInHand(hand);
			if (!stack.is(monster ? Items.GOLDEN_APPLE : Items.APPLE)) {
				return InteractionResult.PASS;
			}
			if (!(level instanceof ServerLevel serverLevel)) {
				return InteractionResult.SUCCESS;
			}
			if (mob.getAttached(OWNER) != null) {
				return InteractionResult.PASS;
			}

			stack.consume(1, player);
			// Animals: 1 in 3. Monsters: 1 in 8.
			boolean tamed = serverLevel.getRandom().nextInt(monster ? 8 : 3) == 0;
			if (tamed) {
				mob.setAttached(OWNER, player.getUUID());
				mob.setPersistenceRequired();
				mob.setTarget(null);
			}
			serverLevel.sendParticles(tamed ? ParticleTypes.HEART : ParticleTypes.SMOKE,
					mob.getX(), mob.getY() + mob.getBbHeight(), mob.getZ(), 7, 0.3, 0.3, 0.3, 0.02);
			return InteractionResult.SUCCESS;
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerLevel level : server.getAllLevels()) {
				for (Entity entity : level.getAllEntities()) {
					if (!(entity instanceof Mob mob)) continue;
					UUID ownerId = mob.getAttached(OWNER);
					if (ownerId == null) continue;

					// Never attack the owner.
					if (mob.getTarget() != null && mob.getTarget().getUUID().equals(ownerId)) {
						mob.setTarget(null);
					}

					if (server.getTickCount() % 10 != 0 || mob.isLeashed() || mob.isPassenger()) continue;
					ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
					if (owner == null || owner.level() != level || owner.isSpectator()) continue;

					double distance = mob.distanceToSqr(owner);
					if (distance > 100) {
						mob.teleportTo(owner.getX(), owner.getY(), owner.getZ());
					} else if (distance > 16) {
						mob.getNavigation().moveTo(owner, 1.2);
					}
				}
			}
		});
	}
}
