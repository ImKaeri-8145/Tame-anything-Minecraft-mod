package com.example;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;

// Slots: 4 armor, 1 tool, the mob's storage, then the player's inventory.
public class MobMenu extends AbstractContainerMenu {
	private static final EquipmentSlot[] ARMOR = { EquipmentSlot.HEAD, EquipmentSlot.CHEST,
			EquipmentSlot.LEGS, EquipmentSlot.FEET };

	private final Container mob;
	private final int mobSlots;

	// Used by the player's game.
	public MobMenu(int id, Inventory inventory, int storage) {
		this(id, inventory, new SimpleContainer(5 + storage), storage);
	}

	public MobMenu(int id, Inventory inventory, Container mob, int storage) {
		super(ExampleMod.MOB_MENU, id);
		this.mob = mob;
		this.mobSlots = 5 + storage;

		for (int i = 0; i < 4; i++) {
			EquipmentSlot type = ARMOR[i];
			addSlot(new Slot(mob, i, 8, 18 + i * 18, Slot.Section.EQUIPMENT) {
				@Override
				public boolean mayPlace(ItemStack stack) {
					Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
					return equippable != null && equippable.slot() == type;
				}

				@Override
				public int getMaxStackSize() {
					return 1;
				}
			});
		}
		addSlot(new Slot(mob, 4, 26, 72, Slot.Section.EQUIPMENT));
		for (int i = 0; i < storage; i++) {
			addSlot(new Slot(mob, 5 + i, 44 + i % 7 * 18, 18 + i / 7 * 18, Slot.Section.CONTAINER));
		}

		for (int i = 0; i < 27; i++) {
			addSlot(new Slot(inventory, 9 + i, 8 + i % 9 * 18, 104 + i / 9 * 18, Slot.Section.INVENTORY));
		}
		for (int i = 0; i < 9; i++) {
			addSlot(new Slot(inventory, i, 8 + i * 18, 162, Slot.Section.HOTBAR));
		}
	}

	// How many slots at the start belong to the mob.
	public int mobSlots() {
		return mobSlots;
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		Slot slot = slots.get(index);
		if (!slot.hasItem()) return ItemStack.EMPTY;
		ItemStack stack = slot.getItem();
		ItemStack before = stack.copy();
		boolean moved = index < mobSlots
				? moveItemStackTo(stack, mobSlots, slots.size(), true)
				: moveItemStackTo(stack, 0, mobSlots, false);
		if (!moved) return ItemStack.EMPTY;
		if (stack.isEmpty()) {
			slot.setByPlayer(ItemStack.EMPTY);
		} else {
			slot.setChanged();
		}
		return before;
	}

	@Override
	public boolean stillValid(Player player) {
		return mob.stillValid(player);
	}
}
