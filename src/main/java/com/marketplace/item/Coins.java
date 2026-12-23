package com.marketplace.item;

import com.marketplace.economy.Money;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Helpers for converting between copper amounts and coin item stacks. */
public final class Coins {
    private Coins() {}

    /** Coin stacks for an amount, largest denominations first. */
    public static List<ItemStack> toStacks(long amount) {
        List<ItemStack> out = new ArrayList<>();
        amount = addStacks(out, ModItems.GOLD_COIN.get().getDefaultInstance(), amount, Money.GOLD);
        amount = addStacks(out, ModItems.SILVER_COIN.get().getDefaultInstance(), amount, Money.SILVER);
        addStacks(out, ModItems.COPPER_COIN.get().getDefaultInstance(), amount, Money.COPPER);
        return out;
    }

    private static long addStacks(List<ItemStack> out, ItemStack proto, long amount, long unit) {
        long count = amount / unit;
        int max = proto.getMaxStackSize();
        while (count > 0) {
            int n = (int) Math.min(count, max);
            out.add(proto.copyWithCount(n));
            count -= n;
        }
        return amount % unit;
    }

    /** Copper value of a stack: coins are worth their face value, pouches their contents. */
    public static long valueOf(ItemStack stack) {
        if (stack.getItem() instanceof CoinItem coin) return coin.value() * stack.getCount();
        if (stack.getItem() instanceof CoinPouchItem) return CoinPouchItem.getCoins(stack);
        return 0;
    }

    public static int freeSlots(Inventory inv) {
        int free = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            if (inv.getItem(i).isEmpty()) free++;
        }
        return free;
    }

    /** True if the coins for {@code amount} would fit in empty main-inventory slots. */
    public static boolean fits(Player player, long amount) {
        return toStacks(amount).size() <= freeSlots(player.getInventory());
    }

    /** Gives coins to the player, dropping anything that doesn't fit at their feet. */
    public static void give(Player player, long amount) {
        for (ItemStack stack : toStacks(amount)) {
            giveOrDrop(player, stack);
        }
    }

    public static void giveOrDrop(Player player, ItemStack stack) {
        // Fills existing stacks, then empty slots, and drops whatever is left at the player's feet.
        player.getInventory().placeItemBackInInventory(stack, net.minecraft.util.Prediction.SERVER_ONLY);
    }

    /** Removes every loose coin from the main inventory and returns their total value. */
    public static long takeLooseCoins(Player player) {
        Inventory inv = player.getInventory();
        long total = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack s = inv.getItem(i);
            if (s.getItem() instanceof CoinItem coin) {
                total += coin.value() * s.getCount();
                inv.setItem(i, ItemStack.EMPTY);
            }
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof CoinItem coin) {
            total += coin.value() * off.getCount();
            player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, ItemStack.EMPTY);
        }
        return total;
    }
}
