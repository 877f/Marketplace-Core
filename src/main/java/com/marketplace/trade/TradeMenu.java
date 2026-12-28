package com.marketplace.trade;

import com.marketplace.api.SaleCheckEvent;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.gui.Gui;
import com.marketplace.gui.ServerMenu;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Layout (6 rows):
 * <pre>
 * [ your offer 4x4 ] | [ their offer 4x4 ]
 * [-$][your $][+$] . . [their $] . . .
 * [ready] . . . [cancel] . . . [their ready]
 * </pre>
 */
public class TradeMenu extends ServerMenu {
    private static final int MONEY_MINUS = 36;
    private static final int MONEY_SELF = 37;
    private static final int MONEY_PLUS = 38;
    private static final int MONEY_OTHER = 41;
    private static final int READY_SELF = 45;
    private static final int CANCEL = 49;
    private static final int READY_OTHER = 53;

    private final TradeSession session;
    private final int side;
    private int lastRefusal = -1;

    TradeMenu(int id, Inventory inventory, TradeSession session, int side) {
        super(id, inventory, 6);
        this.session = session;
        this.side = side;
        refresh();
    }

    private static boolean isOfferSlot(int index) {
        return index < 36 && index % 9 < 4;
    }

    @Override
    protected boolean isInputSlot(int index) {
        return isOfferSlot(index);
    }

    @Override
    protected boolean mayPlaceInput(ItemStack stack) {
        String refusal = SaleCheckEvent.check(player, stack, SaleCheckEvent.Venue.TRADE);
        // Minecraft asks once per slot it tries: say it once per click.
        if (refusal != null && lastRefusal != player.tickCount) {
            lastRefusal = player.tickCount;
            player.sendSystemMessage(Component.literal(refusal).withStyle(ChatFormatting.RED));
        }
        return refusal == null;
    }

    /** The items this side is offering, as currently placed. */
    List<ItemStack> offer() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < 36; i++) if (isOfferSlot(i)) out.add(gui.getItem(i));
        return out;
    }

    /** Removes and returns everything this side offered. */
    List<ItemStack> takeOffer() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < 36; i++) {
            if (!isOfferSlot(i)) continue;
            ItemStack s = gui.removeItemNoUpdate(i);
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    @Override
    protected void onButton(int index, int button, ContainerInput input) {
        if (session.finished) return;
        long step = input == ContainerInput.QUICK_MOVE ? Money.GOLD : button == 1 ? Money.SILVER : Money.COPPER;
        switch (index) {
            case MONEY_MINUS -> session.setMoney(side, session.money[side] - step);
            case MONEY_PLUS -> session.setMoney(side, session.money[side] + step);
            case READY_SELF -> session.toggleReady(side);
            case CANCEL -> session.cancel(player.getScoreboardName() + " cancelled.");
            default -> { }
        }
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem() || session.finished) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (isOfferSlot(index)) {
            if (!moveItemStackTo(stack, guiSize, slots.size(), true)) return ItemStack.EMPTY;
        } else if (index >= guiSize) {
            boolean moved = false;
            for (int i = 0; i < 36 && !stack.isEmpty(); i++) {
                if (isOfferSlot(i) && moveItemStackTo(stack, i, i + 1, false)) moved = true;
            }
            if (!moved) return ItemStack.EMPTY;
        } else {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return original;
    }

    @Override
    public void broadcastChanges() {
        refresh();
        super.broadcastChanges();
    }

    @Override
    public boolean stillValid(Player p) {
        return !session.finished;
    }

    /** Also ends the trade: the partner gets their own side back, and this side's items are returned to the caller. */
    @Override
    public List<ItemStack> takeAllItems() {
        List<ItemStack> mine = super.takeAllItems();
        if (!session.finished) session.cancel(player.getScoreboardName() + " left the trade.");
        return mine;
    }

    @Override
    public void removed(Player p) {
        // Closing the window cancels the trade: each side gets its own items back (ServerMenu.removed).
        if (!session.finished) session.cancel(p.getScoreboardName() + " closed the trade window.");
        super.removed(p);
    }

    private void refresh() {
        TradeMenu other = session.menus[1 - side];
        int otherSide = 1 - side;
        for (int i = 0; i < 36; i++) {
            int col = i % 9;
            if (col == 4) set(i, Gui.filler());
            else if (col > 4) {
                // Mirror the partner's offer slot at the same row, shifted to the right half.
                int src = i - 5;
                ItemStack shown = other == null ? ItemStack.EMPTY : other.gui.getItem(src).copy();
                set(i, shown);
            }
        }
        for (int i = 36; i < guiSize; i++) {
            if (i != MONEY_MINUS && i != MONEY_SELF && i != MONEY_PLUS && i != MONEY_OTHER
                    && i != READY_SELF && i != CANCEL && i != READY_OTHER) set(i, Gui.filler());
        }
        long balance = Economy.balance(player.level().getServer(), player.getUUID());
        set(MONEY_MINUS, Gui.button(Items.STAINED_GLASS_PANE.red(), "- Money", ChatFormatting.RED, "Left: -1c  Right: -1s  Shift: -1g"));
        set(MONEY_SELF, Gui.button(Items.GOLD_NUGGET, "Your money offer: " + Money.format(session.money[side]), ChatFormatting.GOLD,
                "Balance: " + Money.format(balance)));
        set(MONEY_PLUS, Gui.button(Items.STAINED_GLASS_PANE.lime(), "+ Money", ChatFormatting.GREEN, "Left: +1c  Right: +1s  Shift: +1g"));
        set(MONEY_OTHER, Gui.button(Items.GOLD_INGOT, "Their money offer: " + Money.format(session.money[otherSide]), ChatFormatting.GOLD));

        String countdown = session.countdown > 0 ? " (" + ((session.countdown + 19) / 20) + "...)" : "";
        set(READY_SELF, session.ready[side]
                ? Gui.button(Items.DYE.lime(), "You are READY" + countdown, ChatFormatting.GREEN, "Click to un-ready")
                : Gui.button(Items.DYE.gray(), "Click when ready", ChatFormatting.YELLOW, "Any change to either offer", "clears Ready for both."));
        set(CANCEL, Gui.button(Items.BARRIER, "Cancel trade", ChatFormatting.RED));
        set(READY_OTHER, session.ready[otherSide]
                ? Gui.button(Items.DYE.lime(), "They are READY" + countdown, ChatFormatting.GREEN)
                : Gui.button(Items.DYE.gray(), "They are not ready", ChatFormatting.GRAY));
    }
}
