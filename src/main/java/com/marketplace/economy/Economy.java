package com.marketplace.economy;

import com.marketplace.api.TransactionEvent;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;

/** All balance changes go through here so they are evented and logged. */
public final class Economy {
    private Economy() {}

    public static long balance(MinecraftServer server, UUID id) {
        return EconomyData.get(server).getBalance(id);
    }

    public static boolean has(MinecraftServer server, UUID id, long amount) {
        return balance(server, id) >= amount;
    }

    public static boolean deposit(MinecraftServer server, UUID to, long amount, String reason) {
        if (amount < 0) return false;
        if (NeoForge.EVENT_BUS.post(new TransactionEvent.Pre(TransactionEvent.Type.DEPOSIT, null, to, amount, reason)).isCanceled()) return false;
        EconomyData data = EconomyData.get(server);
        data.setBalance(to, saturatedAdd(data.getBalance(to), amount));
        TransactionLog.log(server, "DEPOSIT", null, to, amount, reason);
        NeoForge.EVENT_BUS.post(new TransactionEvent.Post(TransactionEvent.Type.DEPOSIT, null, to, amount, reason));
        return true;
    }

    public static boolean withdraw(MinecraftServer server, UUID from, long amount, String reason) {
        if (amount < 0) return false;
        EconomyData data = EconomyData.get(server);
        if (data.getBalance(from) < amount) return false;
        if (NeoForge.EVENT_BUS.post(new TransactionEvent.Pre(TransactionEvent.Type.WITHDRAW, from, null, amount, reason)).isCanceled()) return false;
        data.setBalance(from, data.getBalance(from) - amount);
        TransactionLog.log(server, "WITHDRAW", from, null, amount, reason);
        NeoForge.EVENT_BUS.post(new TransactionEvent.Post(TransactionEvent.Type.WITHDRAW, from, null, amount, reason));
        return true;
    }

    public static boolean transfer(MinecraftServer server, UUID from, UUID to, long amount, String reason) {
        if (amount < 0 || from.equals(to)) return false;
        EconomyData data = EconomyData.get(server);
        if (data.getBalance(from) < amount) return false;
        if (NeoForge.EVENT_BUS.post(new TransactionEvent.Pre(TransactionEvent.Type.TRANSFER, from, to, amount, reason)).isCanceled()) return false;
        data.setBalance(from, data.getBalance(from) - amount);
        data.setBalance(to, saturatedAdd(data.getBalance(to), amount));
        TransactionLog.log(server, "TRANSFER", from, to, amount, reason);
        NeoForge.EVENT_BUS.post(new TransactionEvent.Post(TransactionEvent.Type.TRANSFER, from, to, amount, reason));
        return true;
    }

    public static boolean set(MinecraftServer server, UUID id, long amount, String reason) {
        if (amount < 0) return false;
        if (NeoForge.EVENT_BUS.post(new TransactionEvent.Pre(TransactionEvent.Type.SET, null, id, amount, reason)).isCanceled()) return false;
        EconomyData.get(server).setBalance(id, amount);
        TransactionLog.log(server, "SET", null, id, amount, reason);
        NeoForge.EVENT_BUS.post(new TransactionEvent.Post(TransactionEvent.Type.SET, null, id, amount, reason));
        return true;
    }

    /** Sends a message now if the player is online, otherwise queues it for their next login. */
    public static void notify(MinecraftServer server, UUID id, String message) {
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player != null) {
            player.sendSystemMessage(Component.literal(message).withStyle(ChatFormatting.GOLD));
        } else {
            EconomyData.get(server).queue(id, message);
        }
    }

    public static void deliverPending(ServerPlayer player) {
        List<String> messages = EconomyData.get(player.level().getServer()).drainPending(player.getUUID());
        if (messages.isEmpty()) return;
        player.sendSystemMessage(Component.literal("While you were away:").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD));
        for (String m : messages) {
            player.sendSystemMessage(Component.literal(" • " + m).withStyle(ChatFormatting.GOLD));
        }
    }

    private static long saturatedAdd(long a, long b) {
        long r = a + b;
        return ((a ^ r) & (b ^ r)) < 0 ? Long.MAX_VALUE : r;
    }
}
