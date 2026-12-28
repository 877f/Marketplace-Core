package com.marketplace.shop;

import com.marketplace.api.SaleCheckEvent;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.item.Coins;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Moves items and money for one shop trade. Every method returns a message for the customer. */
public final class ShopTrade {
    private ShopTrade() {}

    public record Result(boolean ok, String message) {}

    // ------------------------------------------------------------------ container helpers

    public static int count(Container c, Shop.Listing l) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (l.matches(s)) n += s.getCount();
        }
        return n;
    }

    public static int countInInventory(Inventory inv, Shop.Listing l) {
        int n = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack s = inv.getItem(i);
            if (l.matches(s)) n += s.getCount();
        }
        return n;
    }

    /** How many of the listing's item the container could still accept. */
    public static int space(Container c, Shop.Listing l) {
        int max = l.template.getMaxStackSize();
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (s.isEmpty()) n += max;
            else if (l.matches(s)) n += Math.max(0, Math.min(max, s.getMaxStackSize()) - s.getCount());
        }
        return n;
    }

    private static void take(Container c, int size, Shop.Listing l, int amount, java.util.function.Consumer<ItemStack> sink) {
        for (int i = 0; i < size && amount > 0; i++) {
            ItemStack s = c.getItem(i);
            if (!l.matches(s)) continue;
            int t = Math.min(amount, s.getCount());
            sink.accept(s.copyWithCount(t));
            s.shrink(t);
            if (s.isEmpty()) c.setItem(i, ItemStack.EMPTY);
            amount -= t;
        }
        c.setChanged();
    }

    private static void insert(Container c, ItemStack stack) {
        int max = stack.getMaxStackSize();
        for (int i = 0; i < c.getContainerSize() && !stack.isEmpty(); i++) {
            ItemStack s = c.getItem(i);
            if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, stack) && s.getCount() < max) {
                int t = Math.min(stack.getCount(), max - s.getCount());
                s.grow(t);
                stack.shrink(t);
            }
        }
        for (int i = 0; i < c.getContainerSize() && !stack.isEmpty(); i++) {
            if (c.getItem(i).isEmpty()) {
                int t = Math.min(stack.getCount(), max);
                c.setItem(i, stack.split(t));
            }
        }
        c.setChanged();
    }

    private static String describe(Shop.Listing l) {
        return l.quantity + "x " + l.template.getHoverName().getString();
    }

    // ------------------------------------------------------------------ trades

    /** Gives {@code count} of the template, split into legal stack sizes. */
    private static void giveCopies(ServerPlayer player, ItemStack template, int count) {
        int max = template.getMaxStackSize();
        while (count > 0) {
            int n = Math.min(count, max);
            Coins.giveOrDrop(player, template.copyWithCount(n));
            count -= n;
        }
    }

    /** Admin shops: infinite stock, money goes to/from the server. */
    private static Result adminTrade(ServerPlayer customer, MinecraftServer server, Shop s, Shop.Listing l) {
        if (!s.buying) {
            if (!Economy.has(server, customer.getUUID(), l.price)) {
                return new Result(false, "You can't afford that (" + Money.format(l.price) + ").");
            }
            if (!Economy.withdraw(server, customer.getUUID(), l.price, "admin_shop_buy")) {
                return new Result(false, "The transaction was blocked.");
            }
            giveCopies(customer, l.template, l.quantity);
            return new Result(true, "Bought " + describe(l) + " for " + Money.format(l.price) + ".");
        }
        Inventory inv = customer.getInventory();
        if (countInInventory(inv, l) < l.quantity) return new Result(false, "You need " + describe(l) + " to sell.");
        if (!Economy.deposit(server, customer.getUUID(), l.price, "admin_shop_sell")) {
            return new Result(false, "The transaction was blocked.");
        }
        take(inv, Inventory.INVENTORY_SIZE, l, l.quantity, stack -> {});
        return new Result(true, "Sold " + describe(l) + " for " + Money.format(l.price) + ".");
    }

    /** Customer buys from a selling shop. */
    public static Result buy(ServerPlayer customer, ServerLevel level, Shop s, Shop.Listing l) {
        MinecraftServer server = level.getServer();
        if (!l.isActive()) return new Result(false, "Nothing is listed there.");
        String refusal = SaleCheckEvent.check(customer, l.template, SaleCheckEvent.Venue.CHEST_SHOP);
        if (refusal != null) return new Result(false, refusal);
        if (s.admin) return adminTrade(customer, server, s, l);
        if (customer.getUUID().equals(s.owner)) return new Result(false, "You can't trade with your own shop.");
        Container c = ShopManager.container(level, s);
        if (c == null) return new Result(false, "This shop's chest is missing.");
        if (count(c, l) < l.quantity) return new Result(false, "This shop is out of stock.");
        if (!Economy.has(server, customer.getUUID(), l.price)) {
            return new Result(false, "You can't afford that (" + Money.format(l.price) + ").");
        }
        if (!Economy.transfer(server, customer.getUUID(), s.owner, l.price, "shop_buy")) {
            return new Result(false, "The transaction was blocked.");
        }
        take(c, c.getContainerSize(), l, l.quantity, stack -> giveCopies(customer, stack, stack.getCount()));

        Economy.notify(server, s.owner, customer.getScoreboardName() + " bought " + describe(l)
                + " from your shop at " + s.where() + " for " + Money.format(l.price) + ".");
        if (count(c, l) < l.quantity) {
            Economy.notify(server, s.owner, "Your shop at " + s.where() + " is out of "
                    + l.template.getHoverName().getString() + ".");
        }
        return new Result(true, "Bought " + describe(l) + " for " + Money.format(l.price) + ".");
    }

    /** Customer sells to a buying shop. */
    public static Result sell(ServerPlayer customer, ServerLevel level, Shop s, Shop.Listing l) {
        MinecraftServer server = level.getServer();
        if (!l.isActive()) return new Result(false, "Nothing is listed there.");
        String refusal = SaleCheckEvent.check(customer, l.template, SaleCheckEvent.Venue.CHEST_SHOP);
        if (refusal != null) return new Result(false, refusal);
        if (s.admin) return adminTrade(customer, server, s, l);
        if (customer.getUUID().equals(s.owner)) return new Result(false, "You can't trade with your own shop.");
        Container c = ShopManager.container(level, s);
        if (c == null) return new Result(false, "This shop's chest is missing.");
        Inventory inv = customer.getInventory();
        if (countInInventory(inv, l) < l.quantity) return new Result(false, "You need " + describe(l) + " to sell.");
        if (space(c, l) < l.quantity) return new Result(false, "The shop's chest is full.");
        if (!Economy.has(server, s.owner, l.price)) {
            Economy.notify(server, s.owner, "Your buying shop at " + s.where() + " can't pay for "
                    + describe(l) + ": your balance is too low.");
            return new Result(false, "The shop owner can't afford this right now.");
        }
        if (!Economy.transfer(server, s.owner, customer.getUUID(), l.price, "shop_sell")) {
            return new Result(false, "The transaction was blocked.");
        }
        take(inv, Inventory.INVENTORY_SIZE, l, l.quantity, stack -> insert(c, stack));

        Economy.notify(server, s.owner, customer.getScoreboardName() + " sold " + describe(l)
                + " to your shop at " + s.where() + " for " + Money.format(l.price) + ".");
        return new Result(true, "Sold " + describe(l) + " for " + Money.format(l.price) + ".");
    }
}
