package com.marketplace.trade;

import com.marketplace.Config;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;

/**
 * One trade between two players. Each player's offered items live in the input slots of their
 * own {@link TradeMenu}; money offers live here. Any change clears both Ready flags. When both
 * are Ready a countdown runs, then everything is swapped at once.
 */
public class TradeSession {
    final ServerPlayer[] players = new ServerPlayer[2];
    final TradeMenu[] menus = new TradeMenu[2];
    final long[] money = new long[2];
    final boolean[] ready = new boolean[2];
    /** Ticks left before completion, or -1 when not counting down. */
    int countdown = -1;
    boolean finished;
    private int lastSignature;

    TradeSession(ServerPlayer a, ServerPlayer b) {
        players[0] = a;
        players[1] = b;
    }

    void open() {
        for (int side = 0; side < 2; side++) {
            int s = side;
            ServerPlayer other = players[1 - side];
            players[side].openMenu(new SimpleMenuProvider((id, inv, p) -> {
                TradeMenu m = new TradeMenu(id, inv, this, s);
                menus[s] = m;
                return m;
            }, Component.literal("Trade with " + other.getScoreboardName())));
        }
        if (menus[0] == null || menus[1] == null) cancel("The trade window couldn't open.");
        lastSignature = signature();
    }

    int side(ServerPlayer p) {
        return players[0] == p ? 0 : 1;
    }

    private int signature() {
        int h = Long.hashCode(money[0]) * 31 + Long.hashCode(money[1]);
        for (TradeMenu m : menus) {
            if (m == null) continue;
            for (ItemStack s : m.offer()) h = h * 31 + (s.isEmpty() ? 0 : s.getItem().hashCode() * 97 + s.getCount() + s.getComponents().hashCode());
        }
        return h;
    }

    void setMoney(int side, long amount) {
        money[side] = Math.max(0, Math.min(amount, Economy.balance(players[side].level().getServer(), players[side].getUUID())));
    }

    void toggleReady(int side) {
        ready[side] = !ready[side];
        if (!(ready[0] && ready[1])) countdown = -1;
        else countdown = Config.TRADE_COUNTDOWN.get() * 20;
    }

    void tick() {
        if (finished) return;
        int sig = signature();
        if (sig != lastSignature) {
            lastSignature = sig;
            if (ready[0] || ready[1]) {
                ready[0] = ready[1] = false;
                countdown = -1;
                for (ServerPlayer p : players) p.sendSystemMessage(Component.literal("The offer changed. Both players must click Ready again.").withStyle(ChatFormatting.YELLOW));
            }
        }
        if (countdown > 0) countdown--;
        if (countdown == 0 && ready[0] && ready[1]) complete();
    }

    private void complete() {
        MinecraftServer server = players[0].level().getServer();
        for (int side = 0; side < 2; side++) {
            if (!Economy.has(server, players[side].getUUID(), money[side])) {
                ready[0] = ready[1] = false;
                countdown = -1;
                for (ServerPlayer p : players) {
                    p.sendSystemMessage(Component.literal(players[side].getScoreboardName() + " no longer has the money they offered.").withStyle(ChatFormatting.RED));
                }
                return;
            }
        }
        for (int side = 0; side < 2; side++) {
            if (money[side] > 0 && !Economy.transfer(server, players[side].getUUID(), players[1 - side].getUUID(), money[side], "trade")) {
                // Undo the first transfer if the second is blocked.
                if (side == 1 && money[0] > 0) Economy.transfer(server, players[1].getUUID(), players[0].getUUID(), money[0], "trade_refund");
                cancel("A money transfer was blocked.");
                return;
            }
        }
        finished = true;
        List<ItemStack> fromA = menus[0].takeOffer();
        List<ItemStack> fromB = menus[1].takeOffer();
        fromA.forEach(s -> com.marketplace.gui.MenuSafety.giveBack(players[1], s));
        fromB.forEach(s -> com.marketplace.gui.MenuSafety.giveBack(players[0], s));
        TradeManager.end(this);
        for (int side = 0; side < 2; side++) {
            players[side].closeContainer();
            players[side].sendSystemMessage(Component.literal("Trade complete! You received " + fromOther(side == 0 ? fromB : fromA)
                    + (money[1 - side] > 0 ? " and " + Money.format(money[1 - side]) : "") + ".").withStyle(ChatFormatting.GREEN));
        }
    }

    private static String fromOther(List<ItemStack> items) {
        int n = items.stream().mapToInt(ItemStack::getCount).sum();
        return n == 0 ? "no items" : n + " item(s)";
    }

    /** Ends the trade; each side's offered items go back to them. Safe to call more than once. */
    void cancel(String reason) {
        if (finished) return;
        finished = true;
        TradeManager.end(this);
        for (int side = 0; side < 2; side++) {
            ServerPlayer owner = players[side];
            if (menus[side] != null) menus[side].takeOffer().forEach(s -> com.marketplace.gui.MenuSafety.giveBack(owner, s));
            if (players[side].containerMenu == menus[side]) players[side].closeContainer();
            players[side].sendSystemMessage(Component.literal("Trade cancelled: " + reason).withStyle(ChatFormatting.RED));
        }
    }
}
