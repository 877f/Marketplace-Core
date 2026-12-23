package com.marketplace.api;

import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Public economy API for companion mods. All amounts are in copper (1g = 10s = 100c).
 * Call only on the logical server while a server is running.
 */
public final class MarketplaceAPI {
    private MarketplaceAPI() {}

    public static long getBalance(UUID player) {
        return Economy.balance(server(), player);
    }

    public static boolean has(UUID player, long amount) {
        return Economy.has(server(), player, amount);
    }

    /** Adds money. Returns false if a listener cancelled it. */
    public static boolean deposit(UUID player, long amount, String reason) {
        return Economy.deposit(server(), player, amount, reason);
    }

    /** Removes money. Returns false if the player can't afford it or a listener cancelled it. */
    public static boolean withdraw(UUID player, long amount, String reason) {
        return Economy.withdraw(server(), player, amount, reason);
    }

    /** Moves money between players. Returns false if {@code from} can't afford it or a listener cancelled it. */
    public static boolean transfer(UUID from, UUID to, long amount, String reason) {
        return Economy.transfer(server(), from, to, amount, reason);
    }

    /** Sends a chat message now, or on the player's next login if they are offline. */
    public static void notify(UUID player, String message) {
        Economy.notify(server(), player, message);
    }

    /** Puts an item in the player's /mail box (they collect it with /mail). Works for offline players. */
    public static void sendMail(UUID player, net.minecraft.world.item.ItemStack stack) {
        com.marketplace.auction.AuctionData.get(server()).addMail(player, stack);
    }

    /** Items waiting in a player's /mail box (read-only view). */
    public static java.util.List<net.minecraft.world.item.ItemStack> getMail(UUID player) {
        return java.util.Collections.unmodifiableList(com.marketplace.auction.AuctionData.get(server()).mail(player));
    }

    /**
     * Forgets every shop whose sign or chest lies inside the box (inclusive). Use it before you wipe or
     * replace blocks without breaking them, so no stale shop is left at those positions. The blocks
     * themselves are not touched. Returns how many shops were removed.
     */
    public static int removeShopsIn(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                                    net.minecraft.core.BlockPos min, net.minecraft.core.BlockPos max) {
        var data = com.marketplace.shop.ShopData.get(server());
        var box = net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(min, max);
        java.util.List<com.marketplace.shop.Shop> doomed = new java.util.ArrayList<>();
        for (var s : data.all()) {
            if (s.dimension.equals(dimension) && (box.isInside(s.signPos) || (!s.admin && box.isInside(s.chestPos)))) doomed.add(s);
        }
        doomed.forEach(data::remove);
        return doomed.size();
    }

    /** {@code 123 -> "1g 2s 3c"} */
    public static String format(long copper) {
        return Money.format(copper);
    }

    /** {@code "1g2s3c" -> 123}; returns -1 when invalid. */
    public static long parse(String text) {
        return Money.parse(text);
    }

    private static MinecraftServer server() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) throw new IllegalStateException("Marketplace API used with no server running");
        return server;
    }
}
