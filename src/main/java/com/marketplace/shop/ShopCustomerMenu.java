package com.marketplace.shop;

import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.gui.Gui;
import com.marketplace.gui.ServerMenu;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** What customers see: up to three listings. Click one to trade once. */
public class ShopCustomerMenu extends ServerMenu {
    private static final int[] LISTING_SLOTS = {11, 13, 15};
    private static final int INFO = 4;
    private static final int BALANCE = 22;

    private final ServerLevel level;
    private final Shop shop;
    private int ticks;

    public static void open(ServerPlayer player, ServerLevel level, Shop shop) {
        String title = (shop.admin ? "Server Shop" : shop.ownerName + "'s Shop") + (shop.buying ? " (Buying)" : "");
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new ShopCustomerMenu(id, inv, level, shop),
                Component.literal(title)));
    }

    private ShopCustomerMenu(int id, Inventory inventory, ServerLevel level, Shop shop) {
        super(id, inventory, 3);
        this.level = level;
        this.shop = shop;
        refresh();
    }

    @Override
    protected boolean isInputSlot(int index) {
        return false;
    }

    @Override
    protected void onButton(int index, int button, ContainerInput input) {
        for (int i = 0; i < LISTING_SLOTS.length; i++) {
            if (LISTING_SLOTS[i] != index) continue;
            Shop.Listing l = shop.listings.get(i);
            ShopTrade.Result r = shop.buying
                    ? ShopTrade.sell(player, level, shop, l)
                    : ShopTrade.buy(player, level, shop, l);
            player.sendSystemMessage(Component.literal(r.message()).withStyle(r.ok() ? ChatFormatting.GREEN : ChatFormatting.RED));
            refresh();
            return;
        }
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player p) {
        return ShopManager.shopForSign(level, shop.signPos) == shop
                && p.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(shop.signPos)) < 64;
    }

    @Override
    public void broadcastChanges() {
        // Stock can change while the screen is open (owner restocking, other customers).
        if (++ticks % 20 == 0) refresh();
        super.broadcastChanges();
    }

    private void refresh() {
        Container chest = ShopManager.container(level, shop);
        for (int i = 0; i < guiSize; i++) set(i, Gui.filler());

        for (int i = 0; i < LISTING_SLOTS.length; i++) {
            Shop.Listing l = shop.listings.get(i);
            if (!l.isActive()) {
                set(LISTING_SLOTS[i], Gui.button(Items.STAINED_GLASS_PANE.lightGray(), "Empty", ChatFormatting.DARK_GRAY));
                continue;
            }
            List<Component> lore = new ArrayList<>();
            if (shop.buying) {
                lore.add(Gui.text("Sell " + l.quantity + " for ", ChatFormatting.WHITE).append(Gui.text(Money.format(l.price), ChatFormatting.GOLD)));
                int room = shop.admin ? Integer.MAX_VALUE : chest == null ? 0 : ShopTrade.space(chest, l);
                int have = ShopTrade.countInInventory(player.getInventory(), l);
                lore.add(Gui.text("You have: " + have, ChatFormatting.GRAY));
                if (room < l.quantity) lore.add(Gui.text("Shop chest is full", ChatFormatting.RED));
                else lore.add(Gui.text("Click to sell", ChatFormatting.GREEN));
            } else {
                lore.add(Gui.text("Buy " + l.quantity + " for ", ChatFormatting.WHITE).append(Gui.text(Money.format(l.price), ChatFormatting.GOLD)));
                int stock = shop.admin ? Integer.MAX_VALUE : chest == null ? 0 : ShopTrade.count(chest, l);
                lore.add(Gui.text("In stock: " + (shop.admin ? "unlimited" : String.valueOf(stock)), ChatFormatting.GRAY));
                if (stock < l.quantity) lore.add(Gui.text("Out of stock", ChatFormatting.RED));
                else lore.add(Gui.text("Click to buy", ChatFormatting.GREEN));
            }
            ItemStack display = l.template.copyWithCount(Math.min(l.quantity, l.template.getMaxStackSize()));
            set(LISTING_SLOTS[i], Gui.withLore(display, lore));
        }

        set(INFO, Gui.button(Items.OAK_SIGN, shop.admin ? "Server Shop" : shop.ownerName + "'s Shop", ChatFormatting.AQUA,
                shop.buying ? "This shop BUYS items from you." : "This shop SELLS items to you.",
                "Each click is one trade."));
        set(BALANCE, Gui.button(Items.GOLD_INGOT, "Your balance", ChatFormatting.GOLD,
                Money.format(Economy.balance(level.getServer(), player.getUUID()))));
    }
}
