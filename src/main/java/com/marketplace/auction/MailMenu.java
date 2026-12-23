package com.marketplace.auction;

import com.marketplace.gui.Gui;
import com.marketplace.gui.ServerMenu;
import com.marketplace.item.Coins;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** /mail: items waiting for the player. Click one to take it, or take everything. */
public class MailMenu extends ServerMenu {
    private static final int PER_PAGE = 45;
    private static final int PREV = 48;
    private static final int TAKE_ALL = 49;
    private static final int NEXT = 50;

    private int page = 0;

    public static void open(ServerPlayer player) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new MailMenu(id, inv), Component.literal("Mail")));
    }

    private MailMenu(int id, Inventory inventory) {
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
        AuctionData data = AuctionData.get(player.level().getServer());
        if (index < PER_PAGE) {
            ItemStack s = data.takeMail(player.getUUID(), page * PER_PAGE + index);
            if (!s.isEmpty()) Coins.giveOrDrop(player, s);
        } else if (index == TAKE_ALL) {
            int n = 0;
            while (!data.mail(player.getUUID()).isEmpty()) {
                Coins.giveOrDrop(player, data.takeMail(player.getUUID(), 0));
                n++;
            }
            if (n > 0) player.sendSystemMessage(Component.literal("Collected " + n + " item(s).").withStyle(ChatFormatting.GREEN));
        } else if (index == PREV && page > 0) {
            page--;
        } else if (index == NEXT) {
            page++;
        }
        refresh();
    }

    private void refresh() {
        List<ItemStack> box = AuctionData.get(player.level().getServer()).mail(player.getUUID());
        int pages = Math.max(1, (box.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.max(0, Math.min(page, pages - 1));
        for (int i = 0; i < guiSize; i++) set(i, i < PER_PAGE ? ItemStack.EMPTY : Gui.filler());
        for (int slot = 0; slot < PER_PAGE; slot++) {
            int i = page * PER_PAGE + slot;
            if (i >= box.size()) break;
            set(slot, Gui.withLore(box.get(i).copy(), List.of(Gui.text("Click to take", ChatFormatting.GREEN))));
        }
        set(TAKE_ALL, box.isEmpty()
                ? Gui.button(Items.STAINED_GLASS_PANE.gray(), "Your mail is empty", ChatFormatting.GRAY)
                : Gui.button(Items.HOPPER, "Take all (" + box.size() + ")", ChatFormatting.GREEN, "Anything that doesn't fit", "drops at your feet."));
        if (page > 0) set(PREV, Gui.button(Items.PAPER, "Previous page", ChatFormatting.WHITE, "Page " + page + "/" + pages));
        if (page < pages - 1) set(NEXT, Gui.button(Items.PAPER, "Next page", ChatFormatting.WHITE, "Page " + (page + 2) + "/" + pages));
    }
}
