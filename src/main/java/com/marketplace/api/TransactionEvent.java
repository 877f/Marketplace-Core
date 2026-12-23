package com.marketplace.api;

import java.util.UUID;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import org.jspecify.annotations.Nullable;

/**
 * Fired on {@code NeoForge.EVENT_BUS} around every balance change.
 * {@code from} is null when money enters the economy (deposit), {@code to} is null when it leaves (withdraw).
 */
public abstract class TransactionEvent extends Event {
    public enum Type { DEPOSIT, WITHDRAW, TRANSFER, SET }

    private final Type type;
    private final @Nullable UUID from;
    private final @Nullable UUID to;
    private final long amount;
    private final String reason;

    protected TransactionEvent(Type type, @Nullable UUID from, @Nullable UUID to, long amount, String reason) {
        this.type = type;
        this.from = from;
        this.to = to;
        this.amount = amount;
        this.reason = reason;
    }

    public Type getType() { return type; }
    public @Nullable UUID getFrom() { return from; }
    public @Nullable UUID getTo() { return to; }
    /** Amount in copper. */
    public long getAmount() { return amount; }
    /** Free-form source tag, e.g. {@code "pay"}, {@code "shop"}, {@code "sell"}, {@code "mymod:plot_purchase"}. */
    public String getReason() { return reason; }

    /** Cancel to block the transaction. */
    public static class Pre extends TransactionEvent implements ICancellableEvent {
        public Pre(Type type, @Nullable UUID from, @Nullable UUID to, long amount, String reason) {
            super(type, from, to, amount, reason);
        }
    }

    /** Fired after the balances have changed. */
    public static class Post extends TransactionEvent {
        public Post(Type type, @Nullable UUID from, @Nullable UUID to, long amount, String reason) {
            super(type, from, to, amount, reason);
        }
    }
}
