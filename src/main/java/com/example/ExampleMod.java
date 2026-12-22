package com.example;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.mojang.serialization.Codec;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public class ExampleMod implements ModInitializer {
	// Saved with the world.
	private static final AttachmentType<UUID> OWNER = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("modid", "owner"), UUIDUtil.CODEC);
	private static final AttachmentType<Boolean> SITTING = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("modid", "sitting"), Codec.BOOL);

	// The mob each owner's monsters are currently fighting.
	private static final Map<UUID, LivingEntity> FIGHTS = new HashMap<>();

	@Override
	public void onInitialize() {
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			// Wolves, cats and parrots keep their normal taming and sitting.
			if (player.isSpectator() || !(entity instanceof Mob mob) || mob instanceof TamableAnimal) {
				return InteractionResult.PASS;
			}

			ItemStack stack = player.getItemInHand(hand);
			boolean monster = mob instanceof Enemy;
			UUID ownerId = mob.getAttached(OWNER);

			// Sit or stand: owner, empty main hand, not crouching.
			if (ownerId != null && ownerId.equals(player.getUUID()) && hand == InteractionHand.MAIN_HAND
					&& stack.isEmpty() && !player.isShiftKeyDown()) {
				boolean sit = !Boolean.TRUE.equals(mob.getAttached(SITTING));
				mob.setAttached(SITTING, sit);
				mob.getNavigation().stop();
				return InteractionResult.SUCCESS;
			}

			if (!stack.is(monster ? Items.GOLDEN_APPLE : Items.APPLE)) {
				return InteractionResult.PASS;
			}
			if (!(level instanceof ServerLevel serverLevel)) {
				return InteractionResult.SUCCESS;
			}
			if (ownerId != null) {
				return InteractionResult.PASS;
			}

			stack.consume(1, player);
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

		ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
			Entity attacker = source.getEntity();

			if (attacker instanceof Mob mob) {
				boolean pet = mob instanceof TamableAnimal animal && animal.isTame();
				UUID ownerId = mob.getAttached(OWNER);
				// Pets and tamed mobs never hurt players.
				if (victim instanceof Player && (pet || ownerId != null)) return false;
				// Tamed monsters only hurt the mob their owner is fighting.
				if (ownerId != null && mob instanceof Enemy && FIGHTS.get(ownerId) != victim) return false;
			}

			// Remember who the owner is fighting. Players never count.
			if (victim instanceof ServerPlayer player && attacker instanceof LivingEntity enemy
					&& !(enemy instanceof Player)) {
				startFight(player.getUUID(), enemy);
			} else if (attacker instanceof ServerPlayer player && !(victim instanceof Player)) {
				startFight(player.getUUID(), victim);
			}
			return true;
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			FIGHTS.values().removeIf(enemy -> !enemy.isAlive() || enemy.isRemoved());

			for (ServerLevel level : server.getAllLevels()) {
				for (Entity entity : level.getAllEntities()) {
					if (!(entity instanceof Mob mob)) continue;
					if (mob instanceof TamableAnimal) {
						if (((TamableAnimal) mob).isTame() && mob.getTarget() instanceof Player) mob.setTarget(null);
						continue;
					}
					UUID ownerId = mob.getAttached(OWNER);
					if (ownerId == null) continue;

					boolean sitting = Boolean.TRUE.equals(mob.getAttached(SITTING));
					LivingEntity enemy = null;
					// Creepers would blow themselves up, so they don't fight.
					if (!sitting && mob instanceof Enemy && !mob.getClass().getSimpleName().equals("Creeper")) {
						enemy = FIGHTS.get(ownerId);
						if (enemy != null && enemy.level() != level) enemy = null;
					}
					if (mob.getTarget() != enemy) mob.setTarget(enemy);

					if (mob.isLeashed() || mob.isPassenger() || mob.isVehicle()) continue;
					if (sitting) {
						holdStill(mob);
						continue;
					}

					ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
					if (owner == null || owner.level() != level || owner.isSpectator()) continue;

					double distance = mob.distanceToSqr(owner);
					if (distance > 15 * 15) {
						if (owner.onGround()) {
							mob.teleportTo(owner.getX(), owner.getY(), owner.getZ());
						}
					} else if (enemy != null) {
						continue;
					} else if (distance > 5 * 5) {
						if (server.getTickCount() % 10 == 0) mob.getNavigation().moveTo(owner, 1.2);
					} else {
						holdStill(mob);
					}
				}
			}
		});
	}

	private static void startFight(UUID ownerId, LivingEntity enemy) {
		// Never turn an owner's own mobs against each other.
		if (enemy instanceof Mob mob && ownerId.equals(mob.getAttached(OWNER))) return;
		FIGHTS.put(ownerId, enemy);
	}

	private static void holdStill(Mob mob) {
		mob.getNavigation().stop();
		Vec3 motion = mob.getDeltaMovement();
		// Bats hover; everything else can still fall.
		boolean bat = mob.getClass().getSimpleName().equals("Bat");
		mob.setDeltaMovement(0, bat ? 0 : Math.min(motion.y, 0), 0);
	}
}
