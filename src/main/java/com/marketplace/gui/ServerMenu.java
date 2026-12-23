package com.marketplace.gui;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * A chest-style menu that only exists on the server. The client sees a vanilla 9xN chest screen,
 * so no client code is needed. Slots in the top area are either "input" slots (real items) or
 * locked button slots whose clicks are routed to {@link #onButton}.
 */
public abstract class ServerMenu extends AbstractContainerMenu {
    protected final SimpleContainer gui;
    protected final int rows;
    protected final int guiSize;
    protected final ServerPlayer player;

    protected ServerMenu(int containerId, Inventory inventory, int rows) {
        super(typeFor(rows), containerId);
        this.rows = rows;
        this.guiSize = rows * 9;
        this.gui = new SimpleContainer(guiSize);
        this.player = (ServerPlayer) inventory.player;
        for (int i = 0; i < guiSize; i++) {
            int x = 8 + (i % 9) * 18;
            int y = 18 + (i / 9) * 18;
            addSlot(isInputSlot(i) ? new InputSlot(gui, i, x, y) : new LockedSlot(gui, i, x, y));
        }
        addStandardInventorySlots(inventory, 8, 18 + rows * 18 + 13);
    }

    private static MenuType<?> typeFor(int rows) {
        return switch (rows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            default -> MenuType.GENERIC_9x6;
        };
    }

    /** Must not depend on instance fields: it is called from the constructor. */
    protected abstract boolean isInputSlot(int index);

    /** Whether a stack may be placed in an input slot. */
    protected boolean mayPlaceInput(ItemStack stack) {
        return true;
    }

    /** Called when a locked top-area slot is clicked. */
    protected abstract void onButton(int index, int button, ContainerInput input);

    protected boolean isGuiSlot(int index) {
        return index >= 0 && index < guiSize;
    }

    @Override
    public void clicked(int slotIndex, int button, ContainerInput input, Player player) {
        if (isGuiSlot(slotIndex) && !isInputSlot(slotIndex)) {
            if (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE) {
                onButton(slotIndex, button, input);
            }
            // The client may have predicted picking the button up; push the real state back.
            sendAllDataToRemote();
            return;
        }
        super.clicked(slotIndex, button, input, player);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack carried, Slot target) {
        return !(target instanceof LockedSlot) && super.canTakeItemForPickAll(carried, target);
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return !(slot instanceof LockedSlot);
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    protected void set(int index, ItemStack stack) {
        gui.setItem(index, stack);
    }

    protected void fill() {
        for (int i = 0; i < guiSize; i++) {
            if (!isInputSlot(i) && gui.getItem(i).isEmpty()) gui.setItem(i, Gui.filler());
        }
    }

    protected class InputSlot extends Slot {
        InputSlot(Container c, int i, int x, int y) {
            super(c, i, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return mayPlaceInput(stack);
        }
    }

    protected static class LockedSlot extends Slot {
        LockedSlot(Container c, int i, int x, int y) {
            super(c, i, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }
    }
}
