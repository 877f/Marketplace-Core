package com.marketplace.auction;

import com.marketplace.Config;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.gui.Gui;
import com.marketplace.gui.ServerMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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

/** /ah: browse listings (newest first), click one, then confirm the purchase. */
public class AuctionMenu extends ServerMenu {
    private static final int PER_PAGE = 45;
    private static final int MINE = 45;
    private static final int MAIL = 47;
    private static final int PREV = 48;
    private static final int BALANCE = 49;
    private static final int NEXT = 50;
    private static final int HELP = 53;
    private static final int CONFIRM = 20;
    private static final int ITEM = 22;
    private static final int CANCEL = 24;

    private int page = 0;
    /** Listing ids in the order shown on the current page. */
    private final List<UUID> shown = new ArrayList<>();
    private UUID selected;
    private int ticks;

    public static void open(ServerPlayer player) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new AuctionMenu(id, inv), Component.literal("Auction House")));
    }

    private AuctionMenu(int id, Inventory inventory) {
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

    @Override
    protected void onButton(int index, int button, ContainerInput input) {
        if (selected != null) {
            if (index == CONFIRM) {
                AuctionHouse.Result r = AuctionHouse.buy(player, selected);
                player.sendSystemMessage(Component.literal(r.message()).withStyle(r.ok() ? ChatFormatting.GREEN : ChatFormatting.RED));
                selected = null;
            } else if (index == CANCEL) {
                selected = null;
            }
        } else if (index < PER_PAGE) {
            if (index < shown.size()) selected = shown.get(index);
        } else if (index == PREV && page > 0) {
            page--;
        } else if (index == NEXT) {
            page++;
        } else if (index == MAIL) {
            MailMenu.open(player);
            return;
        }
        refresh();
    }

    @Override
    public void broadcastChanges() {
        // Listings come and go while the screen is open.
        if (selected == null && ++ticks % 40 == 0) refresh();
        super.broadcastChanges();
    }

    private void refresh() {
        MinecraftServer server = player.level().getServer();
        AuctionData data = AuctionData.get(server);
        for (int i = 0; i < guiSize; i++) set(i, ItemStack.EMPTY);

        if (selected != null) {
            AuctionData.Listing l = data.get(selected);
            if (l == null) {
                player.sendSystemMessage(Component.literal("That listing is no longer available.").withStyle(ChatFormatting.RED));
                selected = null;
            } else {
                for (int i = 0; i < guiSize; i++) set(i, Gui.filler());
                set(ITEM, Gui.withLore(l.item().copy(), details(l)));
                boolean own = l.seller().equals(player.getUUID());
                set(CONFIRM, own
                        ? Gui.button(Items.STAINED_GLASS_PANE.gray(), "This is your listing", ChatFormatting.GRAY)
                        : Gui.button(Items.EMERALD_BLOCK, Gui.text("Buy for " + Money.format(l.price()), ChatFormatting.GREEN, ChatFormatting.BOLD),
                                List.of(Gui.text("Your balance: " + Money.format(Economy.balance(server, player.getUUID())), ChatFormatting.GRAY))));
                set(CANCEL, Gui.button(Items.BARRIER, "Back", ChatFormatting.RED));
                return;
            }
        }

        List<AuctionData.Listing> all = data.listings();
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.max(0, Math.min(page, pages - 1));
        shown.clear();
        for (int slot = 0; slot < PER_PAGE; slot++) {
            int i = page * PER_PAGE + slot;
            if (i >= all.size()) break;
            AuctionData.Listing l = all.get(i);
            shown.add(l.id());
            List<Component> lore = details(l);
            lore.add(Gui.text("Click to view", ChatFormatting.GREEN));
            set(slot, Gui.withLore(l.item().copy(), lore));
        }
        for (int i = PER_PAGE; i < guiSize; i++) set(i, Gui.filler());
        set(MINE, Gui.button(Items.WRITABLE_BOOK, "Your listings: " + data.countBy(player.getUUID()) + "/" + Config.AH_MAX_LISTINGS.get(),
                ChatFormatting.YELLOW, "List the item in your hand with", "/ah sell <price>"));
        int mail = data.mail(player.getUUID()).size();
        set(MAIL, Gui.button(Items.CHEST, "Mail (" + mail + ")", ChatFormatting.AQUA, "Expired listings and other", "items waiting for you."));
        if (page > 0) set(PREV, Gui.button(Items.PAPER, "Previous page", ChatFormatting.WHITE, "Page " + page + "/" + pages));
        if (page < pages - 1) set(NEXT, Gui.button(Items.PAPER, "Next page", ChatFormatting.WHITE, "Page " + (page + 2) + "/" + pages));
        set(BALANCE, Gui.button(Items.GOLD_INGOT, "Your balance", ChatFormatting.GOLD, Money.format(Economy.balance(server, player.getUUID()))));
        set(HELP, Gui.button(Items.BOOK, "How it works", ChatFormatting.AQUA,
                "Listing fee: " + Math.round(Config.AH_LISTING_FEE.get() * 100) + "% (min " + Money.format(Config.AH_LISTING_FEE_MIN.get()) + ")",
                "Sale tax: " + Math.round(Config.AH_SALE_TAX.get() * 100) + "%",
                "Unsold items return to /mail after " + Math.round(Config.AH_DURATION_HOURS.get()) + "h.",
                "Sellers are paid even when offline."));
    }

    private static List<Component> details(AuctionData.Listing l) {
        List<Component> lore = new ArrayList<>();
        lore.add(Gui.text("Price: ", ChatFormatting.WHITE).append(Gui.text(Money.format(l.price()), ChatFormatting.GOLD)));
        lore.add(Gui.text("Seller: " + l.sellerName(), ChatFormatting.GRAY));
        long left = Math.max(0, l.expiresAt() - System.currentTimeMillis()) / 60_000;
        lore.add(Gui.text("Expires in " + (left >= 60 ? (left / 60) + "h " + (left % 60) + "m" : left + "m"), ChatFormatting.DARK_GRAY));
        return lore;
    }
}
