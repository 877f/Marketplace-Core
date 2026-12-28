package com.marketplace.shop;

import com.marketplace.Config;
import com.marketplace.api.SaleCheckEvent;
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

/**
 * Owner setup screen. One row per listing:
 * [item] [ ] [qty -] [qty] [qty +] [price -] [price] [price +] [clear]
 * Bottom row: [mode toggle] ... [stock info] ... [close]
 */
public class ShopOwnerMenu extends ServerMenu {
    private static final int MODE = 27;
    private static final int INFO = 31;
    private static final int CLOSE = 35;

    private final ServerLevel level;
    private final Shop shop;

    public static void open(ServerPlayer player, ServerLevel level, Shop shop) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new ShopOwnerMenu(id, inv, level, shop),
                Component.literal("Shop Setup")));
    }

    private ShopOwnerMenu(int id, Inventory inventory, ServerLevel level, Shop shop) {
        super(id, inventory, 4);
        this.level = level;
        this.shop = shop;
        refresh();
    }

    @Override
    protected boolean isInputSlot(int index) {
        return false;
    }

    private static int step(int button, ContainerInput input, int normal, int right, int shift) {
        if (input == ContainerInput.QUICK_MOVE) return shift;
        return button == 1 ? right : normal;
    }

    @Override
    protected void onButton(int index, int button, ContainerInput input) {
        int row = index / 9;
        int col = index % 9;
        if (row < Shop.MAX_LISTINGS) {
            Shop.Listing l = shop.listings.get(row);
            int maxQty = Config.SHOP_MAX_QUANTITY.get();
            switch (col) {
                case 0 -> {
                    ItemStack carried = getCarried();
                    if (!carried.isEmpty() && maySell(carried)) l.template = carried.copyWithCount(1);
                }
                case 2 -> l.quantity = Math.max(1, l.quantity - step(button, input, 1, 8, 16));
                case 4 -> l.quantity = Math.min(maxQty, l.quantity + step(button, input, 1, 8, 16));
                case 5 -> l.price = Math.max(1, l.price - step(button, input, 1, 10, 100));
                case 7 -> l.price = Math.min(1_000_000_000L, l.price + step(button, input, 1, 10, 100));
                case 8 -> shop.listings.set(row, Shop.Listing.empty());
                default -> { return; }
            }
        } else if (index == MODE) {
            shop.buying = !shop.buying;
            ShopManager.updateSign(level, shop);
        } else if (index == CLOSE) {
            player.closeContainer();
            return;
        } else {
            return;
        }
        ShopData.get(level.getServer()).setDirty();
        refresh();
    }

    private boolean maySell(ItemStack stack) {
        String refusal = SaleCheckEvent.check(player, stack, SaleCheckEvent.Venue.CHEST_SHOP);
        if (refusal != null) player.sendSystemMessage(Component.literal(refusal).withStyle(ChatFormatting.RED));
        return refusal == null;
    }

    /** Shift-clicking an item in your inventory sets it as the first empty listing. */
    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        if (index < guiSize) return ItemStack.EMPTY;
        ItemStack stack = slots.get(index).getItem();
        if (stack.isEmpty() || !maySell(stack)) return ItemStack.EMPTY;
        for (Shop.Listing l : shop.listings) {
            if (l.template.isEmpty()) {
                l.template = stack.copyWithCount(1);
                ShopData.get(level.getServer()).setDirty();
                refresh();
                break;
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player p) {
        return ShopManager.shopForSign(level, shop.signPos) == shop
                && p.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(shop.signPos)) < 64;
    }

    private void refresh() {
        Container chest = ShopManager.container(level, shop);
        for (int r = 0; r < Shop.MAX_LISTINGS; r++) {
            Shop.Listing l = shop.listings.get(r);
            int b = r * 9;
            if (l.template.isEmpty()) {
                set(b, Gui.button(Items.STAINED_GLASS_PANE.lightGray(), "Listing " + (r + 1) + ": empty", ChatFormatting.WHITE,
                        "Click here holding an item,", "or shift-click one in your inventory."));
            } else {
                set(b, Gui.withLore(l.template.copyWithCount(1), List.of(
                        Gui.text("Listing " + (r + 1), ChatFormatting.YELLOW),
                        Gui.text("Click with another item to replace", ChatFormatting.DARK_GRAY))));
            }
            set(b + 1, Gui.filler());
            set(b + 2, Gui.button(Items.STAINED_GLASS_PANE.red(), "- Quantity", ChatFormatting.RED,
                    "Left: -1  Right: -8  Shift: -16"));
            set(b + 3, Gui.button(Items.PAPER, "Quantity: " + l.quantity, ChatFormatting.WHITE,
                    "Items per trade"));
            set(b + 4, Gui.button(Items.STAINED_GLASS_PANE.lime(), "+ Quantity", ChatFormatting.GREEN,
                    "Left: +1  Right: +8  Shift: +16"));
            set(b + 5, Gui.button(Items.STAINED_GLASS_PANE.red(), "- Price", ChatFormatting.RED,
                    "Left: -1c  Right: -1s  Shift: -1g"));
            set(b + 6, Gui.button(Items.GOLD_NUGGET, "Price: " + Money.format(l.price), ChatFormatting.GOLD,
                    "Per trade of " + l.quantity));
            set(b + 7, Gui.button(Items.STAINED_GLASS_PANE.lime(), "+ Price", ChatFormatting.GREEN,
                    "Left: +1c  Right: +1s  Shift: +1g"));
            set(b + 8, Gui.button(Items.BARRIER, "Clear listing", ChatFormatting.RED));
        }

        set(28, Gui.filler());
        set(29, Gui.filler());
        set(30, Gui.filler());
        set(32, Gui.filler());
        set(33, Gui.filler());
        set(34, Gui.filler());
        set(MODE, shop.buying
                ? Gui.button(Items.HOPPER, "Mode: BUYING", ChatFormatting.LIGHT_PURPLE,
                        "Customers sell these items to you.", shop.admin ? "The server pays them." : "Money comes from your balance.", "Click to switch to Selling.")
                : Gui.button(Items.CHEST, "Mode: SELLING", ChatFormatting.GREEN,
                        "Customers buy these items from the chest.", "Click to switch to Buying."));

        List<Component> info = new ArrayList<>();
        info.add(Gui.text("Location: " + shop.where(), ChatFormatting.GRAY));
        for (int r = 0; r < Shop.MAX_LISTINGS; r++) {
            Shop.Listing l = shop.listings.get(r);
            if (!l.isActive()) continue;
            if (shop.admin) {
                info.add(Gui.text((r + 1) + ". " + l.template.getHoverName().getString() + ": unlimited", ChatFormatting.WHITE));
                continue;
            }
            if (chest == null) continue;
            String line = shop.buying
                    ? "room for " + ShopTrade.space(chest, l) + " more"
                    : ShopTrade.count(chest, l) + " in stock";
            info.add(Gui.text((r + 1) + ". " + l.template.getHoverName().getString() + ": " + line, ChatFormatting.WHITE));
        }
        info.add(Gui.text("Sneak + right-click the sign to preview", ChatFormatting.DARK_GRAY));
        info.add(Gui.text("what customers see.", ChatFormatting.DARK_GRAY));
        set(INFO, Gui.button(Items.OAK_SIGN, Gui.text("Shop info", ChatFormatting.AQUA), info));
        set(CLOSE, Gui.button(Items.OAK_DOOR, "Close", ChatFormatting.WHITE));
    }
}
