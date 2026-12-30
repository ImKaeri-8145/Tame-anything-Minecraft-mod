package com.example;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.serialization.Codec;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.core.NonNullList;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.item.enchantment.Enchantments;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuProvider;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.item.crafting.display.SmithingRecipeDisplay;
import net.minecraft.world.item.crafting.display.StonecutterRecipeDisplay;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public class ExampleMod implements ModInitializer {
	// Saved with the world.
	private static final AttachmentType<UUID> OWNER = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("modid", "owner"), UUIDUtil.CODEC);
	private static final AttachmentType<Boolean> SITTING = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("modid", "sitting"), Codec.BOOL);

	private static final AttachmentType<List<ItemStack>> BAG = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("modid", "bag"), ItemStack.OPTIONAL_CODEC.listOf());

	// Sent to everyone's game so they can see who is on a lead.
	public static final AttachmentType<Boolean> LEASHED = AttachmentRegistry.create(
			Identifier.fromNamespaceAndPath("modid", "leashed"),
			builder -> builder.syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.all()));

	// Server -> game: the inventory about to open belongs to this mob.
	public record PetScreen(int entityId) implements CustomPacketPayload {
		public static final CustomPacketPayload.Type<PetScreen> TYPE =
				new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("modid", "pet_screen"));
		public static final StreamCodec<RegistryFriendlyByteBuf, PetScreen> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, PetScreen::entityId, PetScreen::new);

		@Override
		public CustomPacketPayload.Type<PetScreen> type() {
			return TYPE;
		}
	}

	// Game -> server: give this mob a name.
	public record NamePet(int entityId, String name) implements CustomPacketPayload {
		public static final CustomPacketPayload.Type<NamePet> TYPE =
				new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("modid", "name_pet"));
		public static final StreamCodec<RegistryFriendlyByteBuf, NamePet> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, NamePet::entityId, ByteBufCodecs.STRING_UTF8, NamePet::name, NamePet::new);

		@Override
		public CustomPacketPayload.Type<NamePet> type() {
			return TYPE;
		}
	}

	// Orders given to bats with the staff.
	private static final Map<UUID, BatTask> TASKS = new HashMap<>();

	private static class BatTask {
		Entity goal;
		boolean carrying;
		int ticks;

		BatTask(Entity goal) {
			this.goal = goal;
		}
	}

	private static Item batStaff;
	private static Item remote;
	private static Item maidOutfit;

	// Whether a player is wearing the maid outfit. Survives death.
	public static final AttachmentType<Boolean> MAID = AttachmentRegistry.create(
			Identifier.fromNamespaceAndPath("modid", "maid"),
			builder -> builder.persistent(Codec.BOOL).copyOnDeath()
					.syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.all()));
	private static final Map<String, Item> COLLARS = new HashMap<>();
	private static final String[] COLORS = { "white", "orange", "magenta", "light_blue", "yellow", "lime",
			"pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black" };

	// Who put a collar on a player, and which collar. Both survive death.
	public static final AttachmentType<UUID> COLLAR_OWNER = AttachmentRegistry.create(
			Identifier.fromNamespaceAndPath("modid", "collar_owner"),
			builder -> builder.persistent(UUIDUtil.CODEC).copyOnDeath()
					.syncWith(UUIDUtil.STREAM_CODEC, AttachmentSyncPredicate.all()));
	public static final AttachmentType<String> COLLAR = AttachmentRegistry.create(
			Identifier.fromNamespaceAndPath("modid", "collar"),
			builder -> builder.persistent(Codec.STRING).copyOnDeath()
					.syncWith(ByteBufCodecs.STRING_UTF8, AttachmentSyncPredicate.all()));

	// Game -> server: how is this item made, or what is it used in?
	public record RecipeAsk(String item, boolean uses) implements CustomPacketPayload {
		public static final CustomPacketPayload.Type<RecipeAsk> TYPE =
				new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("modid", "recipe_ask"));
		public static final StreamCodec<RegistryFriendlyByteBuf, RecipeAsk> CODEC = StreamCodec.composite(
				ByteBufCodecs.STRING_UTF8, RecipeAsk::item, ByteBufCodecs.BOOL, RecipeAsk::uses, RecipeAsk::new);

		@Override
		public CustomPacketPayload.Type<RecipeAsk> type() {
			return TYPE;
		}
	}

	// Server -> game: 11 stacks per recipe (9 grid slots, the station, the result).
	public record RecipeAnswer(List<ItemStack> stacks) implements CustomPacketPayload {
		public static final CustomPacketPayload.Type<RecipeAnswer> TYPE =
				new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("modid", "recipe_answer"));
		public static final StreamCodec<RegistryFriendlyByteBuf, RecipeAnswer> CODEC = StreamCodec.composite(
				ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list()), RecipeAnswer::stacks, RecipeAnswer::new);

		@Override
		public CustomPacketPayload.Type<RecipeAnswer> type() {
			return TYPE;
		}
	}

	public static final MenuType<MobMenu> MOB_MENU =
			new ExtendedMenuType<>(MobMenu::new, ByteBufCodecs.VAR_INT);

	// The real name of a mob while "(Sit)" is shown after it.
	private static final AttachmentType<String> SIT_NAME = AttachmentRegistry.createPersistent(
			Identifier.fromNamespaceAndPath("modid", "sit_name"), Codec.STRING);

	private static Item creatureBucket;
	// Mobs that need water.
	private static final List<String> AQUATIC = List.of("Cod", "Salmon", "TropicalFish", "Pufferfish",
			"Tadpole", "Axolotl", "Squid", "GlowSquid", "Dolphin", "Guardian", "ElderGuardian");
	// The ones the normal game can already put in a bucket.
	private static final List<String> VANILLA_BUCKET = List.of("Cod", "Salmon", "TropicalFish",
			"Pufferfish", "Tadpole", "Axolotl");

	// The mob each owner's monsters are currently fighting.
	private static final Map<UUID, LivingEntity> FIGHTS = new HashMap<>();

	// Leashed player -> the player holding the lead.
	private static final Map<UUID, UUID> LEASHES = new HashMap<>();

	// Petting progress for each player.
	private static final Map<UUID, Petting> PETTING = new HashMap<>();

	private static class Petting {
		UUID target;
		float yaw, pitch;
		int direction, start, lastTurn;
	}

	@Override
	public void onInitialize() {
		ResourceKey<Item> staffKey = ResourceKey.create(Registries.ITEM,
				Identifier.fromNamespaceAndPath("modid", "bat_staff"));
		batStaff = Registry.register(BuiltInRegistries.ITEM, staffKey,
				new Item(new Item.Properties().setId(staffKey).stacksTo(1)));

		for (String color : COLORS) {
			for (String metal : new String[] { "iron", "gold" }) {
				for (String kind : new String[] { "collar_", "electric_collar_" }) {
					String name = kind + color + "_" + metal;
					COLLARS.put(name, addItem(name));
				}
			}
		}
		remote = addItem("remote");
		maidOutfit = addItem("maid_outfit");
		creatureBucket = addItem("creature_bucket");
		Registry.register(BuiltInRegistries.MENU, Identifier.fromNamespaceAndPath("modid", "mob"), MOB_MENU);

		// Our own tab in the creative inventory.
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath("modid", "items"),
				FabricCreativeModeTab.builder()
						.title(Component.literal("Collars & Staff"))
						.icon(() -> new ItemStack(batStaff))
						.displayItems((context, output) -> {
							output.accept(batStaff);
							output.accept(remote);
							output.accept(maidOutfit);
							for (String kind : new String[] { "collar_", "electric_collar_" }) {
								for (String color : COLORS) {
									output.accept(COLLARS.get(kind + color + "_iron"));
									output.accept(COLLARS.get(kind + color + "_gold"));
								}
							}
						})
						.build());

		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (!player.isSpectator() && player.getItemInHand(hand).is(creatureBucket)) {
				if (player instanceof ServerPlayer serverPlayer) release(serverPlayer, hand);
				return InteractionResult.SUCCESS;
			}
			if (!player.isSpectator() && player.getItemInHand(hand).is(remote)) {
				if (player instanceof ServerPlayer serverPlayer) shock(serverPlayer);
				return InteractionResult.SUCCESS;
			}
			if (player.isSpectator() || !player.getItemInHand(hand).is(batStaff)) return InteractionResult.PASS;
			if (player instanceof ServerPlayer serverPlayer) fireStaff(serverPlayer);
			return InteractionResult.SUCCESS;
		});

		PayloadTypeRegistry.clientboundPlay().register(PetScreen.TYPE, PetScreen.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(NamePet.TYPE, NamePet.CODEC);

		PayloadTypeRegistry.serverboundPlay().register(RecipeAsk.TYPE, RecipeAsk.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(RecipeAnswer.TYPE, RecipeAnswer.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(RecipeAsk.TYPE, (payload, context) ->
				ServerPlayNetworking.send(context.player(), findRecipes(context.player(), payload)));

		// Naming costs one experience level.
		ServerPlayNetworking.registerGlobalReceiver(NamePet.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			Entity entity = ((ServerLevel) player.level()).getEntity(payload.entityId());
			String name = payload.name().strip();
			boolean myMob = entity instanceof Mob pet && isOwner(pet, player);
			boolean myPlayer = entity instanceof ServerPlayer other
					&& player.getUUID().equals(other.getAttached(COLLAR_OWNER));
			if (!(myMob || myPlayer) || player.distanceToSqr(entity) > 64
					|| name.isEmpty() || name.length() > 50) return;
			if (!player.isCreative()) {
				if (player.experienceLevel < 1) return;
				player.giveExperienceLevels(-1);
			}
			if (entity instanceof ServerPlayer other) {
				// Players show the given name after their own.
				Scoreboard board = ((ServerLevel) other.level()).getScoreboard();
				PlayerTeam team = board.getPlayerTeam(teamName(other));
				if (team == null) team = board.addPlayerTeam(teamName(other));
				team.setPlayerSuffix(Component.literal(" (" + name + ")"));
				board.addPlayerToTeam(other.getScoreboardName(), team);
			} else {
				boolean sitting = entity.getAttached(SIT_NAME) != null;
				if (sitting) entity.setAttached(SIT_NAME, name);
				entity.setCustomName(Component.literal(sitting ? name + " (Sit)" : name));
				entity.setCustomNameVisible(true);
			}
		});

		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			// Crouch + right-click your own mob or pet to open its inventory.
			if (!player.isSpectator() && player.isShiftKeyDown() && hand == InteractionHand.MAIN_HAND
					&& entity instanceof Mob pet && isOwner(pet, player)) {
				if (player instanceof ServerPlayer serverPlayer) openBag(serverPlayer, pet);
				return InteractionResult.SUCCESS;
			}

			if (!player.isSpectator() && hand == InteractionHand.MAIN_HAND && entity instanceof Player target) {
				InteractionResult result = useCollar(player, target);
				if (result != InteractionResult.PASS) return result;
			}

			// Leads work on any mob and on players.
			if (!player.isSpectator() && hand == InteractionHand.MAIN_HAND) {
				ItemStack held = player.getItemInHand(hand);
				if (entity instanceof ServerPlayer target && player instanceof ServerPlayer holder) {
					if (player.getUUID().equals(LEASHES.get(target.getUUID()))) {
						LEASHES.remove(target.getUUID());
						target.removeAttached(LEASHED);
						returnLead(holder);
						return InteractionResult.SUCCESS;
					}
					// No leashing back whoever is leashing you.
					if (held.is(Items.LEAD) && !LEASHES.containsKey(target.getUUID())
							&& !target.getUUID().equals(LEASHES.get(holder.getUUID()))) {
						LEASHES.put(target.getUUID(), holder.getUUID());
						target.setAttached(LEASHED, true);
						held.consume(1, player);
						return InteractionResult.SUCCESS;
					}
				} else if (entity instanceof Mob leashMob && !leashMob.isLeashed() && held.is(Items.LEAD)) {
					if (player instanceof ServerPlayer) {
						leashMob.setLeashedTo(player, true);
						held.consume(1, player);
					}
					return InteractionResult.SUCCESS;
				}
			}

			// A water bucket picks up water creatures.
			if (!player.isSpectator() && entity instanceof Mob fish && AQUATIC.contains(fish.getClass().getSimpleName())
					&& player.getItemInHand(hand).is(Items.WATER_BUCKET)) {
				boolean owned = fish instanceof TamableAnimal animal ? animal.isTame() : fish.getAttached(OWNER) != null;
				// Untamed fish use the normal fish buckets.
				if (!owned && VANILLA_BUCKET.contains(fish.getClass().getSimpleName())) return InteractionResult.PASS;
				if (player instanceof ServerPlayer serverPlayer) {
					if (owned && !isOwner(fish, player)) return InteractionResult.FAIL;
					capture(serverPlayer, hand, fish);
				}
				return InteractionResult.SUCCESS;
			}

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
			boolean tamed = serverLevel.getRandom().nextInt(monster ? 6 : 3) == 0;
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

		// Stored items drop when the mob dies.
		ServerLivingEntityEvents.AFTER_DEATH.register((victim, source) -> {
			if (!(victim instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) return;
			List<ItemStack> bag = mob.getAttached(BAG);
			if (bag == null) return;
			for (ItemStack stack : bag) {
				if (!stack.isEmpty()) mob.spawnAtLocation(level, stack.copy());
			}
			mob.removeAttached(BAG);
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			FIGHTS.values().removeIf(enemy -> !enemy.isAlive() || enemy.isRemoved());

			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				checkPetting(player, server.getTickCount());
				giveRemote(player);
				for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
					keepUnbroken(player.getInventory().getItem(i));
				}
				for (EquipmentSlot slot : EquipmentSlot.values()) {
					keepUnbroken(player.getItemBySlot(slot));
				}
			}

			LEASHES.entrySet().removeIf(leash -> {
				ServerPlayer leashed = server.getPlayerList().getPlayer(leash.getKey());
				ServerPlayer holder = server.getPlayerList().getPlayer(leash.getValue());
				// The lead comes off if either one leaves, dies or changes dimension.
				if (leashed == null || holder == null) {
					if (leashed != null) leashed.removeAttached(LEASHED);
					return true;
				}
				if (!leashed.isAlive() || !holder.isAlive() || leashed.level() != holder.level()
						|| leashed.distanceTo(holder) > 16) {
					returnLead(holder);
					leashed.removeAttached(LEASHED);
					return true;
				}
				pullLeash((ServerLevel) holder.level(), leashed, holder, server.getTickCount());
				return false;
			});

			for (ServerLevel level : server.getAllLevels()) {
				for (Entity entity : level.getAllEntities()) {
					if (!(entity instanceof Mob mob)) continue;
					for (EquipmentSlot slot : EquipmentSlot.values()) {
						keepUnbroken(mob.getItemBySlot(slot));
					}
					if (mob instanceof TamableAnimal) {
						if (((TamableAnimal) mob).isTame() && mob.getTarget() instanceof Player) mob.setTarget(null);
						if (((TamableAnimal) mob).isTame()) showSit(mob, ((TamableAnimal) mob).isOrderedToSit());
						continue;
					}
					UUID ownerId = mob.getAttached(OWNER);
					if (ownerId == null) continue;

					boolean sitting = Boolean.TRUE.equals(mob.getAttached(SITTING));
					showSit(mob, sitting);
					LivingEntity enemy = null;
					// Creepers would blow themselves up, so they don't fight.
					if (!sitting && mob instanceof Enemy && !mob.getClass().getSimpleName().equals("Creeper")) {
						enemy = FIGHTS.get(ownerId);
						if (enemy != null && enemy.level() != level) enemy = null;
					}
					if (mob.getTarget() != enemy) mob.setTarget(enemy);

					if (mob.isLeashed() || mob.isPassenger() || mob.isVehicle()) continue;
					BatTask task = TASKS.get(mob.getUUID());
					if (task != null) {
						if (!sitting && runTask(level, mob, ownerId, task)) continue;
						TASKS.remove(mob.getUUID());
					}

					if (sitting) {
						holdStill(mob);
						continue;
					}

					ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
					if (owner == null || owner.level() != level || owner.isSpectator()) continue;

					double distance = mob.distanceToSqr(owner);
					boolean aquatic = AQUATIC.contains(mob.getClass().getSimpleName());
					if (distance > 15 * 15) {
						if (aquatic) {
							if (owner.onGround() || owner.isInWater()) teleportToWater(level, mob, owner);
						} else if (owner.onGround()) {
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

	private static void pullLeash(ServerLevel level, ServerPlayer leashed, ServerPlayer holder, int tick) {
		Vec3 gap = holder.position().subtract(leashed.position());
		double distance = gap.length();

		// A dotted line stands in for the rope.
		if (tick % 4 == 0) {
			for (int i = 1; i < 8; i++) {
				Vec3 point = leashed.position().add(gap.scale(i / 8.0));
				level.sendParticles(ParticleTypes.CRIT, point.x, point.y + 1, point.z, 1, 0, 0, 0, 0);
			}
		}

		if (distance > 4) {
			Vec3 pull = gap.normalize().scale(Math.min(0.6, 0.15 + (distance - 4) * 0.1));
			leashed.setDeltaMovement(pull.x, Math.max(pull.y + 0.08, -0.4), pull.z);
			leashed.connection.send(new ClientboundSetEntityMotionPacket(leashed));
		}
	}

	// Shaking the crosshair over a mob or another player for two seconds pets them.
	private static void checkPetting(ServerPlayer player, int tick) {
		Petting petting = PETTING.computeIfAbsent(player.getUUID(), id -> new Petting());
		Vec3 eyes = player.getEyePosition();
		Vec3 end = eyes.add(player.getLookAngle().scale(4));

		LivingEntity target = null;
		double nearest = Double.MAX_VALUE;
		for (LivingEntity other : player.level().getEntitiesOfClass(LivingEntity.class,
				player.getBoundingBox().inflate(5))) {
			if (other == player || !(other instanceof Mob || other instanceof Player)
					|| other.isSpectator() || other.isInvisible() || !player.hasLineOfSight(other)) continue;
			Vec3 point = other.getBoundingBox().inflate(0.4).clip(eyes, end).orElse(null);
			if (point != null && eyes.distanceToSqr(point) < nearest) {
				nearest = eyes.distanceToSqr(point);
				target = other;
			}
		}

		float turnYaw = Mth.wrapDegrees(player.getYRot() - petting.yaw);
		float turnPitch = player.getXRot() - petting.pitch;
		petting.yaw = player.getYRot();
		petting.pitch = player.getXRot();

		// Start over if they look away, switch players or stop shaking.
		if (player.isSpectator() || target == null || !target.getUUID().equals(petting.target)
				|| tick - petting.lastTurn > 10) {
			petting.target = target == null ? null : target.getUUID();
			petting.start = tick;
			petting.lastTurn = tick;
			petting.direction = 0;
			return;
		}

		float turn = Math.abs(turnYaw) > Math.abs(turnPitch) ? turnYaw : turnPitch;
		if (Math.abs(turn) > 1) {
			int direction = turn > 0 ? 1 : -1;
			if (direction != petting.direction) {
				petting.direction = direction;
				petting.lastTurn = tick;
			}
		}

		if (tick - petting.start >= 40) {
			((ServerLevel) target.level()).sendParticles(ParticleTypes.HEART,
					target.getX(), target.getY() + target.getBbHeight() + 0.2, target.getZ(), 7, 0.3, 0.3, 0.3, 0.02);
			petting.start = tick;
		}
	}

	private static RecipeAnswer findRecipes(ServerPlayer player, RecipeAsk ask) {
		ServerLevel level = (ServerLevel) player.level();
		ContextMap context = SlotDisplayContext.fromLevel(level);
		List<ItemStack> found = new ArrayList<>();

		for (RecipeHolder<?> holder : level.recipeAccess().getRecipes()) {
			for (RecipeDisplay display : holder.value().display()) {
				// At most 40 recipes.
				if (found.size() >= 40 * 11) return new RecipeAnswer(found);

				List<ItemStack> grid = new ArrayList<>();
				for (int i = 0; i < 9; i++) grid.add(ItemStack.EMPTY);

				if (display instanceof ShapedCraftingRecipeDisplay shaped) {
					for (int i = 0; i < shaped.ingredients().size(); i++) {
						int slot = i / shaped.width() * 3 + i % shaped.width();
						grid.set(slot, first(shaped.ingredients().get(i), context));
					}
				} else if (display instanceof ShapelessCraftingRecipeDisplay shapeless) {
					for (int i = 0; i < Math.min(9, shapeless.ingredients().size()); i++) {
						grid.set(i, first(shapeless.ingredients().get(i), context));
					}
				} else if (display instanceof FurnaceRecipeDisplay furnace) {
					grid.set(4, first(furnace.ingredient(), context));
				} else if (display instanceof StonecutterRecipeDisplay cutter) {
					grid.set(4, first(cutter.input(), context));
				} else if (display instanceof SmithingRecipeDisplay smithing) {
					grid.set(3, first(smithing.template(), context));
					grid.set(4, first(smithing.base(), context));
					grid.set(5, first(smithing.addition(), context));
				} else {
					continue;
				}

				ItemStack result = first(display.result(), context);
				boolean wanted = ask.uses()
						? grid.stream().anyMatch(stack -> !stack.isEmpty() && itemId(stack).equals(ask.item()))
						: !result.isEmpty() && itemId(result).equals(ask.item());
				if (!wanted) continue;

				found.addAll(grid);
				found.add(first(display.craftingStation(), context));
				found.add(result);
			}
		}
		return new RecipeAnswer(found);
	}

	private static ItemStack first(SlotDisplay slot, ContextMap context) {
		List<ItemStack> options = slot.resolveForStacks(context);
		return options.isEmpty() ? ItemStack.EMPTY : options.get(0);
	}

	public static String itemId(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
	}

	// Shows "(Sit)" after the name while a mob is sitting.
	private static void showSit(Mob mob, boolean sitting) {
		String saved = mob.getAttached(SIT_NAME);
		if (sitting && saved == null) {
			String name = mob.getCustomName() == null ? "" : mob.getCustomName().getString();
			mob.setAttached(SIT_NAME, name);
			String shown = name.isEmpty() ? mob.getType().getDescription().getString() : name;
			mob.setCustomName(Component.literal(shown + " (Sit)"));
			mob.setCustomNameVisible(true);
		} else if (!sitting && saved != null) {
			mob.setCustomName(saved.isEmpty() ? null : Component.literal(saved));
			mob.setCustomNameVisible(!saved.isEmpty());
			mob.removeAttached(SIT_NAME);
		}
	}

	private static void teleportToWater(ServerLevel level, Mob mob, ServerPlayer owner) {
		BlockPos at = owner.blockPosition();
		for (BlockPos pos : BlockPos.betweenClosed(at.offset(-4, -3, -4), at.offset(4, 2, 4))) {
			if (level.getFluidState(pos).is(FluidTags.WATER)) {
				mob.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
				return;
			}
		}
	}

	// Stores the whole creature, so taming, name and items are kept.
	private static void capture(ServerPlayer player, InteractionHand hand, Mob fish) {
		TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING,
				player.level().registryAccess());
		fish.stopRiding();
		if (!fish.save(output)) return;

		ItemStack bucket = new ItemStack(creatureBucket);
		bucket.set(DataComponents.CUSTOM_DATA, CustomData.of(output.buildResult()));
		bucket.set(DataComponents.CUSTOM_NAME, Component.literal("Bucket of " + fish.getName().getString()));
		fish.discard();
		player.setItemInHand(hand, bucket);
	}

	private static void release(ServerPlayer player, InteractionHand hand) {
		ServerLevel level = (ServerLevel) player.level();
		CustomData data = player.getItemInHand(hand).get(DataComponents.CUSTOM_DATA);
		if (data == null || !(player.pick(5, 1, true) instanceof BlockHitResult hit)
				|| hit.getType() == HitResult.Type.MISS) return;

		BlockPos pos = hit.getBlockPos();
		if (!level.getFluidState(pos).is(FluidTags.WATER)) {
			pos = pos.relative(hit.getDirection());
			if (!level.getFluidState(pos).is(FluidTags.WATER) && !level.getBlockState(pos).isAir()) return;
		}

		CompoundTag tag = data.copyTag();
		Entity creature = EntityType.create(
				TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag),
				level, new EntitySpawnRequest(EntitySpawnReason.BUCKET, true)).orElse(null);
		if (creature == null) return;

		if (level.getFluidState(pos).isEmpty()) level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
		creature.setPos(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5);
		if (level.addFreshEntity(creature)) player.setItemInHand(hand, new ItemStack(Items.BUCKET));
	}

	// Unbreaking means the item never wears out.
	private static void keepUnbroken(ItemStack stack) {
		if (stack.isDamaged() && stack.getEnchantments().keySet().stream()
				.anyMatch(enchantment -> enchantment.is(Enchantments.UNBREAKING))) {
			stack.setDamageValue(0);
		}
	}

	private static Item addItem(String name) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("modid", name));
		return Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key).stacksTo(1)));
	}

	private static String teamName(Player player) {
		return "c_" + player.getUUID().toString().substring(0, 13);
	}

	private static InteractionResult useCollar(Player player, Player target) {
		ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
		UUID owner = target.getAttached(COLLAR_OWNER);

		if (owner == null) {
			String name = null;
			for (Map.Entry<String, Item> entry : COLLARS.entrySet()) {
				if (held.is(entry.getValue())) name = entry.getKey();
			}
			// The other player accepts by crouching. Nobody can collar their own owner.
			if (name == null || !target.isShiftKeyDown()
					|| target.getUUID().equals(player.getAttached(COLLAR_OWNER))) {
				return InteractionResult.PASS;
			}
			if (player instanceof ServerPlayer) {
				target.setAttached(COLLAR_OWNER, player.getUUID());
				target.setAttached(COLLAR, name);
				held.consume(1, player);
			}
			return InteractionResult.SUCCESS;
		}

		if (!owner.equals(player.getUUID())) return InteractionResult.PASS;

		// The other player accepts the outfit by crouching.
		if (held.is(maidOutfit)) {
			if (Boolean.TRUE.equals(target.getAttached(MAID)) || !target.isShiftKeyDown()) return InteractionResult.PASS;
			if (player instanceof ServerPlayer) {
				target.setAttached(MAID, true);
				held.consume(1, player);
			}
			return InteractionResult.SUCCESS;
		}

		// Shears take the outfit off first, then the collar.
		if (held.is(Items.SHEARS) && Boolean.TRUE.equals(target.getAttached(MAID))) {
			if (player instanceof ServerPlayer holder) {
				target.removeAttached(MAID);
				ItemStack outfit = new ItemStack(maidOutfit);
				if (!holder.getInventory().add(outfit)) {
					holder.spawnAtLocation((ServerLevel) holder.level(), outfit);
				}
			}
			return InteractionResult.SUCCESS;
		}

		if (held.is(Items.SHEARS)) {
			if (player instanceof ServerPlayer holder && target instanceof ServerPlayer other) {
				Item collar = COLLARS.get(other.getAttached(COLLAR));
				if (collar != null && !holder.getInventory().add(new ItemStack(collar))) {
					holder.spawnAtLocation((ServerLevel) holder.level(), new ItemStack(collar));
				}
				other.removeAttached(COLLAR_OWNER);
				other.removeAttached(COLLAR);
				Scoreboard board = ((ServerLevel) other.level()).getScoreboard();
				PlayerTeam team = board.getPlayerTeam(teamName(other));
				if (team != null) board.removePlayerTeam(team);
			}
			return InteractionResult.SUCCESS;
		}

		FoodProperties food = held.get(DataComponents.FOOD);
		if (food != null) {
			if (player instanceof ServerPlayer && target.getFoodData().needsFood()) {
				target.getFoodData().eat(food);
				held.consume(1, player);
			}
			return InteractionResult.SUCCESS;
		}

		if (held.isEmpty() && player.isShiftKeyDown()) {
			if (player instanceof ServerPlayer holder && target instanceof ServerPlayer other) {
				ServerPlayNetworking.send(holder, new PetScreen(other.getId()));
				Container bag = new PlayerBag(holder, other);
				holder.openMenu(new SimpleMenuProvider(
						(id, inventory, p) -> new ChestMenu(MenuType.GENERIC_9x5, id, inventory, bag, 5),
						other.getDisplayName()));
			}
			return InteractionResult.SUCCESS;
		}
		return InteractionResult.PASS;
	}

	// Crafting an electric collar also gives a remote.
	private static void giveRemote(ServerPlayer player) {
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!COLLARS.containsValue(stack.getItem()) || !stack.has(DataComponents.CUSTOM_DATA)) continue;
			stack.remove(DataComponents.CUSTOM_DATA);
			ItemStack extra = new ItemStack(remote);
			if (!player.getInventory().add(extra)) player.spawnAtLocation((ServerLevel) player.level(), extra);
		}
	}

	private static void shock(ServerPlayer player) {
		ServerLevel level = (ServerLevel) player.level();
		for (ServerPlayer other : level.players()) {
			String collar = other.getAttached(COLLAR);
			if (player.getUUID().equals(other.getAttached(COLLAR_OWNER))
					&& collar != null && collar.startsWith("electric_")
					&& other.hurtServer(level, level.damageSources().magic(), 1)) {
				level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
						other.getX(), other.getY() + 1.4, other.getZ(), 15, 0.3, 0.3, 0.3, 0.1);
			}
		}
	}

	// A collared player's equipment (first six slots), then their inventory.
	private static final EquipmentSlot[] PLAYER_WORN = { EquipmentSlot.HEAD, EquipmentSlot.CHEST,
			EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND };

	private static class PlayerBag implements Container {
		private final ServerPlayer holder;
		private final ServerPlayer target;

		PlayerBag(ServerPlayer holder, ServerPlayer target) {
			this.holder = holder;
			this.target = target;
		}

		@Override
		public int getContainerSize() {
			return 45;
		}

		@Override
		public boolean isEmpty() {
			return false;
		}

		@Override
		public ItemStack getItem(int slot) {
			if (slot < 6) return target.getItemBySlot(PLAYER_WORN[slot]);
			return slot < 42 ? target.getInventory().getItem(slot - 6) : ItemStack.EMPTY;
		}

		@Override
		public ItemStack removeItem(int slot, int amount) {
			return getItem(slot).split(amount);
		}

		@Override
		public ItemStack removeItemNoUpdate(int slot) {
			ItemStack taken = getItem(slot);
			setItem(slot, ItemStack.EMPTY);
			return taken;
		}

		@Override
		public void setItem(int slot, ItemStack stack) {
			if (slot < 6) {
				target.setItemSlot(PLAYER_WORN[slot], stack);
			} else if (slot < 42) {
				target.getInventory().setItem(slot - 6, stack);
			} else if (!stack.isEmpty()) {
				// The last three slots just hand the item over.
				ItemStack gift = stack.copy();
				if (!target.getInventory().add(gift)) {
					target.spawnAtLocation((ServerLevel) target.level(), gift);
				}
			}
		}

		@Override
		public void setChanged() {
		}

		@Override
		public boolean stillValid(Player player) {
			return target.isAlive() && !target.isRemoved() && player.level() == target.level()
					&& player.distanceToSqr(target) < 64
					&& holder.getUUID().equals(target.getAttached(COLLAR_OWNER));
		}

		@Override
		public void clearContent() {
		}
	}

	private static void fireStaff(ServerPlayer player) {
		ServerLevel level = (ServerLevel) player.level();
		Vec3 eyes = player.getEyePosition();
		// The ray stops at walls.
		Vec3 end = player.pick(32, 1, false).getLocation();

		Entity hit = null;
		double nearest = Double.MAX_VALUE;
		for (Entity entity : level.getAllEntities()) {
			boolean item = entity instanceof ItemEntity;
			if (!item && !(entity instanceof Mob mob && !isOwner(mob, player))) continue;
			Vec3 point = entity.getBoundingBox().inflate(item ? 0.5 : 0.2).clip(eyes, end).orElse(null);
			if (point != null && eyes.distanceToSqr(point) < nearest) {
				nearest = eyes.distanceToSqr(point);
				hit = entity;
			}
		}

		Vec3 line = (hit == null ? end : hit.position()).subtract(eyes);
		for (double d = 1; d < line.length(); d += 1) {
			Vec3 point = eyes.add(line.normalize().scale(d));
			level.sendParticles(ParticleTypes.END_ROD, point.x, point.y - 0.2, point.z, 1, 0, 0, 0, 0);
		}
		if (hit == null) return;

		for (Entity entity : level.getAllEntities()) {
			if (entity instanceof Mob bat && bat.getClass().getSimpleName().equals("Bat") && isOwner(bat, player)
					&& !bat.isLeashed() && !Boolean.TRUE.equals(bat.getAttached(SITTING))
					&& bat.distanceToSqr(player) < 48 * 48) {
				TASKS.put(bat.getUUID(), new BatTask(hit));
				// Only one bat is needed to fetch an item.
				if (hit instanceof ItemEntity) break;
			}
		}
	}

	// Returns false when the order is finished.
	private static boolean runTask(ServerLevel level, Mob bat, UUID ownerId, BatTask task) {
		ServerPlayer owner = level.getServer().getPlayerList().getPlayer(ownerId);
		if (owner == null || !owner.isAlive() || owner.level() != level || ++task.ticks > 200) return false;
		Entity goal = task.carrying ? owner : task.goal;
		if (!goal.isAlive() || goal.level() != level) return false;

		if (task.carrying) {
			if (!task.goal.isAlive()) return false;
			task.goal.teleportTo(bat.getX(), bat.getY() - 0.3, bat.getZ());
			((ItemEntity) task.goal).setPickUpDelay(10);
		}

		Vec3 way = goal.position().add(0, goal.getBbHeight() / 2, 0).subtract(bat.position());
		if (way.length() > 1.3) {
			bat.setDeltaMovement(way.normalize().scale(0.45));
			return true;
		}

		if (task.carrying) {
			task.goal.teleportTo(owner.getX(), owner.getY(), owner.getZ());
			((ItemEntity) task.goal).setNoPickUpDelay();
			return false;
		}
		if (goal instanceof ItemEntity) {
			task.carrying = true;
			return true;
		}
		// Keep trying while the target is still flashing from another bite.
		if (goal instanceof LivingEntity target
				&& target.hurtServer(level, level.damageSources().mobAttack(bat), 2)) {
			owner.heal(2);
			return false;
		}
		return true;
	}

	private static void returnLead(ServerPlayer holder) {
		ItemStack lead = new ItemStack(Items.LEAD);
		// Drop it at their feet if the inventory is full.
		if (!holder.getInventory().add(lead)) {
			holder.spawnAtLocation((ServerLevel) holder.level(), lead);
		}
	}

	private static boolean isOwner(Mob mob, Player player) {
		if (mob instanceof TamableAnimal animal) return animal.isTame() && animal.isOwnedBy(player);
		return player.getUUID().equals(mob.getAttached(OWNER));
	}

	private static void openBag(ServerPlayer player, Mob mob) {
		float size = mob.getBbWidth() * mob.getBbHeight();
		int storage = size < 1.0F ? 3 : size <= 1.3F ? 14 : 27;

		// The off hand is no longer used, so hand back anything left there.
		ItemStack offhand = mob.getItemBySlot(EquipmentSlot.OFFHAND);
		if (!offhand.isEmpty()) {
			mob.spawnAtLocation((ServerLevel) mob.level(), offhand.copy());
			mob.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
		}

		Container bag = new MobBag(mob, storage);
		ServerPlayNetworking.send(player, new PetScreen(mob.getId()));
		player.openMenu(new ExtendedMenuProvider<Integer>() {
			@Override
			public Integer getScreenOpeningData(ServerPlayer opener) {
				return storage;
			}

			@Override
			public Component getDisplayName() {
				return mob.getDisplayName();
			}

			@Override
			public AbstractContainerMenu createMenu(int id, net.minecraft.world.entity.player.Inventory inventory,
					Player opener) {
				return new MobMenu(id, inventory, bag, storage);
			}
		});
	}

	// Four armor slots, one tool slot, then storage.
	private static class MobBag implements Container {
		private static final EquipmentSlot[] WORN = { EquipmentSlot.HEAD, EquipmentSlot.CHEST,
				EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND };

		private final Mob mob;
		private final NonNullList<ItemStack> items;

		MobBag(Mob mob, int storage) {
			this.mob = mob;
			items = NonNullList.withSize(storage, ItemStack.EMPTY);
			List<ItemStack> saved = mob.getAttached(BAG);
			if (saved == null) return;
			int next = 0;
			for (ItemStack stack : saved) {
				if (stack.isEmpty()) continue;
				// Anything that no longer fits is dropped, never deleted.
				if (next < storage) items.set(next++, stack.copy());
				else mob.spawnAtLocation((ServerLevel) mob.level(), stack.copy());
			}
			setChanged();
		}

		@Override
		public int getContainerSize() {
			return WORN.length + items.size();
		}

		@Override
		public boolean isEmpty() {
			for (int i = 0; i < getContainerSize(); i++) {
				if (!getItem(i).isEmpty()) return false;
			}
			return true;
		}

		@Override
		public ItemStack getItem(int slot) {
			return slot < WORN.length ? mob.getItemBySlot(WORN[slot]) : items.get(slot - WORN.length);
		}

		@Override
		public ItemStack removeItem(int slot, int amount) {
			ItemStack taken = getItem(slot).split(amount);
			setChanged();
			return taken;
		}

		@Override
		public ItemStack removeItemNoUpdate(int slot) {
			ItemStack taken = getItem(slot);
			setItem(slot, ItemStack.EMPTY);
			return taken;
		}

		@Override
		public void setItem(int slot, ItemStack stack) {
			if (slot < WORN.length) {
				mob.setItemSlot(WORN[slot], stack);
				// Anything you give it always drops if it dies.
				mob.setGuaranteedDrop(WORN[slot]);
			} else {
				items.set(slot - WORN.length, stack);
			}
			setChanged();
		}

		@Override
		public void setChanged() {
			mob.setAttached(BAG, items.stream().map(ItemStack::copy).toList());
		}

		@Override
		public boolean stillValid(Player player) {
			return mob.isAlive() && !mob.isRemoved() && player.distanceToSqr(mob) < 64;
		}

		@Override
		public void clearContent() {
			for (int i = 0; i < getContainerSize(); i++) setItem(i, ItemStack.EMPTY);
		}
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
		mob.setDeltaMovement(0, bat || mob.isInWater() ? 0 : Math.min(motion.y, 0), 0);
	}
}
