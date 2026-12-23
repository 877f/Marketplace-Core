package com.marketplace.shop;

import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.gui.Gui;
import com.marketplace.gui.ServerMenu;
import com.marketplace.item.Coins;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** /shop: the server's infinite-stock catalog. Category page first, then items (45 per page). */
public class ServerShopMenu extends ServerMenu {
    private static final int PER_PAGE = 45;
    private static final int BACK = 45;
    private static final int PREV = 48;
    private static final int BALANCE = 49;
    private static final int NEXT = 50;

    /** -1 = category list. */
    private int category = -1;
    private int page = 0;

    public static void open(ServerPlayer player) {
        if (ServerCatalog.categories().isEmpty()) {
            player.sendSystemMessage(Component.literal("The server shop is empty.").withStyle(ChatFormatting.RED));
            return;
        }
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new ServerShopMenu(id, inv), Component.literal("Server Shop")));
    }

    private ServerShopMenu(int id, Inventory inventory) {
        super(id, inventory, 6);
        refresh();
    }

    @Override
    protected boolean isInputSlot(int index) {
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        return ItemStack.EMPTY;
    }

    private List<ServerCatalog.Category> cats() {
        return ServerCatalog.categories();
    }

    @Override
    protected void onButton(int index, int button, ContainerInput input) {
        List<ServerCatalog.Category> cats = cats();
        if (category < 0 || category >= cats.size()) {
            if (index < cats.size() && index < PER_PAGE) {
                category = index;
                page = 0;
            }
        } else {
            List<ServerCatalog.Entry> entries = cats.get(category).entries();
            int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
            if (index == BACK) {
                category = -1;
            } else if (index == PREV && page > 0) {
                page--;
            } else if (index == NEXT && page < pages - 1) {
                page++;
            } else if (index < PER_PAGE) {
                int i = page * PER_PAGE + index;
                if (i < entries.size()) buy(entries.get(i));
            }
        }
        refresh();
    }

    private void buy(ServerCatalog.Entry e) {
        MinecraftServer server = player.level().getServer();
        String what = e.count() + "x " + new ItemStack(e.item()).getHoverName().getString();
        if (!Economy.has(server, player.getUUID(), e.price())) {
            player.sendSystemMessage(Component.literal("You can't afford " + what + " (" + Money.format(e.price()) + ").").withStyle(ChatFormatting.RED));
            return;
        }
        if (!Economy.withdraw(server, player.getUUID(), e.price(), "server_shop")) {
            player.sendSystemMessage(Component.literal("The purchase was blocked.").withStyle(ChatFormatting.RED));
            return;
        }
        int left = e.count();
        int max = e.item().getDefaultMaxStackSize();
        while (left > 0) {
            int n = Math.min(left, max);
            Coins.giveOrDrop(player, new ItemStack(e.item(), n));
            left -= n;
        }
        player.sendSystemMessage(Component.literal("Bought " + what + " for " + Money.format(e.price()) + ".").withStyle(ChatFormatting.GREEN));
    }

    private void refresh() {
        for (int i = 0; i < guiSize; i++) set(i, ItemStack.EMPTY);
        for (int i = PER_PAGE; i < guiSize; i++) set(i, Gui.filler());
        List<ServerCatalog.Category> cats = cats();
        long balance = Economy.balance(player.level().getServer(), player.getUUID());
        set(BALANCE, Gui.button(Items.GOLD_INGOT, "Your balance", ChatFormatting.GOLD, Money.format(balance)));

        if (category < 0 || category >= cats.size()) {
            category = -1;
            for (int i = 0; i < cats.size() && i < PER_PAGE; i++) {
                ServerCatalog.Category c = cats.get(i);
                set(i, Gui.button(c.icon(), Gui.text(c.name(), ChatFormatting.YELLOW, ChatFormatting.BOLD),
                        List.of(Gui.text(c.entries().size() + " items", ChatFormatting.GRAY), Gui.text("Click to browse", ChatFormatting.GREEN))));
            }
            return;
        }

        List<ServerCatalog.Entry> entries = cats.get(category).entries();
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        for (int slot = 0; slot < PER_PAGE; slot++) {
            int i = page * PER_PAGE + slot;
            if (i >= entries.size()) break;
            ServerCatalog.Entry e = entries.get(i);
            ChatFormatting color = balance >= e.price() ? ChatFormatting.GREEN : ChatFormatting.RED;
            set(slot, Gui.withLore(e.display(), List.of(
                    Gui.text("Buy " + e.count() + " for ", ChatFormatting.WHITE).append(Gui.text(Money.format(e.price()), ChatFormatting.GOLD)),
                    Gui.text(balance >= e.price() ? "Click to buy" : "You can't afford this", color))));
        }
        set(BACK, Gui.button(Items.ARROW, "Back to categories", ChatFormatting.WHITE));
        if (page > 0) set(PREV, Gui.button(Items.PAPER, "Previous page", ChatFormatting.WHITE, "Page " + page + "/" + pages));
        if (page < pages - 1) set(NEXT, Gui.button(Items.PAPER, "Next page", ChatFormatting.WHITE, "Page " + (page + 2) + "/" + pages));
    }
}
