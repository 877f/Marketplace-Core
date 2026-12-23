package com.marketplace.sell;

import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.gui.Gui;
import com.marketplace.gui.ServerMenu;
import com.marketplace.item.Coins;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * /sell: drop or shift-click sellable items into the top 5 rows. The Confirm button lists every
 * item's price and the total. Closing without confirming hands everything back.
 */
public class SellMenu extends ServerMenu {
    private static final int INPUT_SLOTS = 45;
    private static final int CANCEL = 45;
    private static final int HELP = 47;
    private static final int CONFIRM = 49;
    private static final int BALANCE = 53;

    private int lastSignature = Integer.MIN_VALUE;

    public static void open(ServerPlayer player) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new SellMenu(id, inv),
                Component.literal("Sell to Server")));
    }

    private SellMenu(int id, Inventory inventory) {
        super(id, inventory, 6);
        fill();
        set(CANCEL, Gui.button(Items.BARRIER, "Cancel", ChatFormatting.RED, "Close and get your items back"));
        set(HELP, Gui.button(Items.BOOK, "How it works", ChatFormatting.AQUA,
                "Drag or shift-click items into the top area.",
                "Only items the server buys are accepted.",
                "Prices drop as the whole server sells",
                "an item and recover over time.",
                "Items short of a full bundle are returned."));
        refresh();
    }

    @Override
    protected boolean isInputSlot(int index) {
        return index < INPUT_SLOTS;
    }

    @Override
    protected boolean mayPlaceInput(ItemStack stack) {
        return SellPrices.isSellable(stack);
    }

    @Override
    protected void onButton(int index, int button, ContainerInput input) {
        if (index == CANCEL) {
            player.closeContainer();
        } else if (index == CONFIRM) {
            confirm();
        }
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (index < INPUT_SLOTS) {
            if (!moveItemStackTo(stack, guiSize, slots.size(), true)) return ItemStack.EMPTY;
        } else if (index >= guiSize) {
            if (!SellPrices.isSellable(stack)) return ItemStack.EMPTY;
            if (!moveItemStackTo(stack, 0, INPUT_SLOTS, false)) return ItemStack.EMPTY;
        } else {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return original;
    }

    @Override
    public void broadcastChanges() {
        int sig = signature();
        if (sig != lastSignature) {
            lastSignature = sig;
            refresh();
        }
        super.broadcastChanges();
    }

    private int signature() {
        int h = 1;
        for (int i = 0; i < INPUT_SLOTS; i++) {
            ItemStack s = gui.getItem(i);
            h = 31 * h + (s.isEmpty() ? 0 : s.getItem().hashCode() * 64 + s.getCount());
        }
        return h;
    }

    /** One line of the quote per price entry. */
    private record Group(SellPrices.Entry entry, ItemStack example, long items) {
        long bundles() { return items / entry.count(); }
        long leftover() { return items % entry.count(); }
    }

    private Map<String, Group> groups() {
        Map<String, Group> out = new LinkedHashMap<>();
        for (int i = 0; i < INPUT_SLOTS; i++) {
            ItemStack s = gui.getItem(i);
            SellPrices.Entry e = SellPrices.lookup(s);
            if (e == null) continue;
            out.merge(e.key(), new Group(e, s, s.getCount()),
                    (a, b) -> new Group(a.entry, a.example, a.items + b.items));
        }
        return out;
    }

    private void refresh() {
        MinecraftServer server = player.level().getServer();
        MarketData market = MarketData.get(server);
        Map<String, Group> groups = groups();

        List<Component> lore = new ArrayList<>();
        long total = 0;
        for (Group g : groups.values()) {
            long payout = market.quote(g.entry, g.bundles());
            total += payout;
            double pct = market.multiplier(g.entry.key()) * 100;
            String unit = g.entry.count() == 1 ? "each" : "per " + g.entry.count();
            String name = g.entry.tag().isPresent() ? g.example.getHoverName().getString() + " (any)" : g.example.getHoverName().getString();
            lore.add(Gui.text(g.items + "x " + name + ": ", ChatFormatting.WHITE)
                    .append(Gui.text(Money.format(payout), ChatFormatting.GOLD)));
            lore.add(Gui.text("   " + Money.format(Math.max(1, Math.round(g.entry.price() * pct / 100))) + " " + unit
                    + String.format(" (%.0f%% of base)", pct), ChatFormatting.DARK_GRAY));
            if (g.leftover() > 0) {
                lore.add(Gui.text("   " + g.leftover() + " leftover will be returned", ChatFormatting.RED));
            }
        }
        if (groups.isEmpty()) {
            lore.add(Gui.text("Add items to see prices.", ChatFormatting.GRAY));
        } else {
            lore.add(Component.empty());
            lore.add(Gui.text("Total: ", ChatFormatting.YELLOW).append(Gui.text(Money.format(total), ChatFormatting.GOLD, ChatFormatting.BOLD)));
            lore.add(Gui.text("Click to sell", ChatFormatting.GREEN));
        }
        set(CONFIRM, Gui.button(total > 0 ? Items.EMERALD_BLOCK : Items.STAINED_GLASS_PANE.lime(),
                Gui.text("Confirm Sale: " + Money.format(total), ChatFormatting.GREEN, ChatFormatting.BOLD), lore));
        set(BALANCE, Gui.button(Items.GOLD_INGOT, "Your balance", ChatFormatting.GOLD,
                Money.format(Economy.balance(server, player.getUUID()))));
    }

    private void confirm() {
        MinecraftServer server = player.level().getServer();
        MarketData market = MarketData.get(server);
        Map<String, Group> groups = groups();

        // Pay first: if another mod cancels the deposit, the player keeps their items.
        long total = 0;
        for (Group g : groups.values()) total += market.quote(g.entry, g.bundles());
        if (groups.values().stream().allMatch(g -> g.bundles() == 0)) {
            player.sendSystemMessage(Component.literal("Nothing to sell: add a full bundle of an item first.").withStyle(ChatFormatting.RED));
            return;
        }
        if (!Economy.deposit(server, player.getUUID(), total, "sell")) {
            player.sendSystemMessage(Component.literal("The sale was blocked.").withStyle(ChatFormatting.RED));
            return;
        }

        int soldItems = 0;
        for (Group g : groups.values()) {
            long bundles = g.bundles();
            if (bundles == 0) continue;
            long toRemove = bundles * g.entry.count();
            for (int i = 0; i < INPUT_SLOTS && toRemove > 0; i++) {
                ItemStack s = gui.getItem(i);
                SellPrices.Entry e = SellPrices.lookup(s);
                if (e == null || !e.key().equals(g.entry.key())) continue;
                int take = (int) Math.min(toRemove, s.getCount());
                s.shrink(take);
                toRemove -= take;
                soldItems += take;
                if (s.isEmpty()) gui.setItem(i, ItemStack.EMPTY);
            }
            market.sell(g.entry, bundles); // records the sale; pays the same amount quote() returned above
        }
        player.sendSystemMessage(Component.literal("Sold " + soldItems + " items for " + Money.format(total) + ".").withStyle(ChatFormatting.GREEN));
        gui.setChanged();
        lastSignature = Integer.MIN_VALUE;
        refresh();
    }

    @Override
    public void removed(Player p) {
        super.removed(p);
        for (int i = 0; i < INPUT_SLOTS; i++) {
            ItemStack s = gui.removeItemNoUpdate(i);
            if (!s.isEmpty()) Coins.giveOrDrop(p, s);
        }
    }
}
