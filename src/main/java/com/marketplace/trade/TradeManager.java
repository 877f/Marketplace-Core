package com.marketplace.trade;

import com.marketplace.Config;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

/** /trade requests and the sessions that are open. */
public final class TradeManager {
    private TradeManager() {}

    private record Request(UUID from, long expiresAt) {}

    /** Keyed by the player who was asked. */
    private static final Map<UUID, Request> REQUESTS = new HashMap<>();
    private static final Map<UUID, TradeSession> SESSIONS = new HashMap<>();

    public static boolean isTrading(UUID id) {
        return SESSIONS.containsKey(id);
    }

    public static String request(ServerPlayer from, ServerPlayer to) {
        if (from == to) return "You can't trade with yourself.";
        if (isTrading(from.getUUID())) return "You are already trading.";
        if (isTrading(to.getUUID())) return to.getScoreboardName() + " is already trading.";
        MinecraftServer server = from.level().getServer();

        // If they already asked us, this counts as accepting.
        Request theirs = REQUESTS.get(from.getUUID());
        if (theirs != null && theirs.from().equals(to.getUUID()) && theirs.expiresAt() > server.getTickCount()) {
            REQUESTS.remove(from.getUUID());
            start(to, from);
            return null;
        }

        REQUESTS.put(to.getUUID(), new Request(from.getUUID(), server.getTickCount() + Config.TRADE_REQUEST_TIMEOUT.get() * 20L));
        to.sendSystemMessage(Component.literal(from.getScoreboardName() + " wants to trade with you. ").withStyle(ChatFormatting.YELLOW)
                .append(button("[Accept]", ChatFormatting.GREEN, "/trade accept", "Open the trade window"))
                .append(Component.literal(" "))
                .append(button("[Deny]", ChatFormatting.RED, "/trade deny", "Decline")));
        return "Trade request sent to " + to.getScoreboardName() + ".";
    }

    private static Component button(String text, ChatFormatting color, String command, String hover) {
        return Component.literal(text).withStyle(s -> s.withColor(color).withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }

    /** Returns an error message, or null on success. */
    public static @Nullable String accept(ServerPlayer target) {
        MinecraftServer server = target.level().getServer();
        Request r = REQUESTS.remove(target.getUUID());
        if (r == null || r.expiresAt() < server.getTickCount()) return "You have no pending trade request.";
        ServerPlayer from = server.getPlayerList().getPlayer(r.from());
        if (from == null) return "That player is no longer online.";
        if (isTrading(from.getUUID()) || isTrading(target.getUUID())) return "One of you is already trading.";
        start(from, target);
        return null;
    }

    public static String deny(ServerPlayer target) {
        Request r = REQUESTS.remove(target.getUUID());
        if (r == null) return "You have no pending trade request.";
        ServerPlayer from = target.level().getServer().getPlayerList().getPlayer(r.from());
        if (from != null) from.sendSystemMessage(Component.literal(target.getScoreboardName() + " declined your trade.").withStyle(ChatFormatting.RED));
        return "Trade declined.";
    }

    private static void start(ServerPlayer a, ServerPlayer b) {
        TradeSession s = new TradeSession(a, b);
        SESSIONS.put(a.getUUID(), s);
        SESSIONS.put(b.getUUID(), s);
        s.open();
    }

    static void end(TradeSession s) {
        SESSIONS.remove(s.players[0].getUUID(), s);
        SESSIONS.remove(s.players[1].getUUID(), s);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        long now = event.getServer().getTickCount();
        REQUESTS.values().removeIf(r -> r.expiresAt() < now);
        // Each session appears twice in the map; tick it once.
        Iterator<TradeSession> it = SESSIONS.values().stream().distinct().toList().iterator();
        while (it.hasNext()) it.next().tick();
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        REQUESTS.clear();
        SESSIONS.clear();
    }
}
