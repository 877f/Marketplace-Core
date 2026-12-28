package com.marketplace.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jspecify.annotations.Nullable;

/**
 * Fired on {@code NeoForge.EVENT_BUS} before an item goes to another player through {@code /ah}, {@code /trade} or
 * a chest shop. {@link #refuse} it for items that would be useless to the buyer, such as ones bound to their owner.
 * It can fire several times for one item, so listeners should only answer.
 */
public class SaleCheckEvent extends Event implements ICancellableEvent {
    public enum Venue { AUCTION, TRADE, CHEST_SHOP }

    private final ServerPlayer player;
    private final ItemStack stack;
    private final Venue venue;
    private String message = "That item can't be sold.";

    public SaleCheckEvent(ServerPlayer player, ItemStack stack, Venue venue) {
        this.player = player;
        this.stack = stack;
        this.venue = venue;
    }

    /** Who is listing, offering or trading the item. */
    public ServerPlayer getPlayer() { return player; }
    /** Don't modify it. */
    public ItemStack getStack() { return stack; }
    public Venue getVenue() { return venue; }

    /** Blocks the sale and tells the player why. */
    public void refuse(String message) {
        this.message = message;
        setCanceled(true);
    }

    /** Asks every listener. Returns why the item can't be sold, or null if it can. */
    public static @Nullable String check(ServerPlayer player, ItemStack stack, Venue venue) {
        if (stack.isEmpty()) return null;
        SaleCheckEvent event = NeoForge.EVENT_BUS.post(new SaleCheckEvent(player, stack, venue));
        return event.isCanceled() ? event.message : null;
    }
}
