package com.marketplace.auction;

import com.marketplace.Config;
import com.marketplace.api.SaleCheckEvent;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.item.Coins;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Fixed-price auction house rules: listing fee, sale tax, limits and expiry. */
public final class AuctionHouse {
    private AuctionHouse() {}

    public record Result(boolean ok, String message) {}

    public static long listingFee(long price) {
        return Math.max(Config.AH_LISTING_FEE_MIN.get(), (long) Math.ceil(price * Config.AH_LISTING_FEE.get()));
    }

    public static long saleTax(long price) {
        return (long) Math.floor(price * Config.AH_SALE_TAX.get());
    }

    public static String describe(ItemStack stack) {
        return stack.getCount() + "x " + stack.getHoverName().getString();
    }

    /** Lists the stack in the player's main hand. */
    public static Result list(ServerPlayer seller, long price) {
        MinecraftServer server = seller.level().getServer();
        AuctionData data = AuctionData.get(server);
        ItemStack held = seller.getMainHandItem();
        if (held.isEmpty()) return new Result(false, "Hold the item you want to sell in your main hand.");
        if (price <= 0) return new Result(false, "The price must be more than 0.");
        String refusal = SaleCheckEvent.check(seller, held, SaleCheckEvent.Venue.AUCTION);
        if (refusal != null) return new Result(false, refusal);
        int max = Config.AH_MAX_LISTINGS.get();
        if (data.countBy(seller.getUUID()) >= max) return new Result(false, "You already have " + max + " active listings.");
        long fee = listingFee(price);
        if (!Economy.has(server, seller.getUUID(), fee)) {
            return new Result(false, "You need " + Money.format(fee) + " for the listing fee.");
        }
        if (!Economy.withdraw(server, seller.getUUID(), fee, "auction_fee")) return new Result(false, "Listing was blocked.");

        ItemStack item = held.copy();
        seller.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        long now = System.currentTimeMillis();
        long expires = now + (long) (Config.AH_DURATION_HOURS.get() * 3_600_000L);
        data.add(new AuctionData.Listing(UUID.randomUUID(), seller.getUUID(), seller.getScoreboardName(), item, price, now, expires));
        return new Result(true, "Listed " + describe(item) + " for " + Money.format(price) + " (fee " + Money.format(fee) + ").");
    }

    public static Result buy(ServerPlayer buyer, UUID listingId) {
        MinecraftServer server = buyer.level().getServer();
        AuctionData data = AuctionData.get(server);
        AuctionData.Listing l = data.get(listingId);
        if (l == null) return new Result(false, "That listing is no longer available.");
        if (l.seller().equals(buyer.getUUID())) return new Result(false, "You can't buy your own listing.");
        if (!Economy.has(server, buyer.getUUID(), l.price())) {
            return new Result(false, "You can't afford that (" + Money.format(l.price()) + ").");
        }
        if (!Economy.withdraw(server, buyer.getUUID(), l.price(), "auction_buy")) return new Result(false, "Purchase was blocked.");
        long payout = l.price() - saleTax(l.price());
        if (!Economy.deposit(server, l.seller(), payout, "auction_sale")) {
            Economy.deposit(server, buyer.getUUID(), l.price(), "auction_refund");
            return new Result(false, "Purchase was blocked.");
        }
        data.remove(l.id());
        Coins.giveOrDrop(buyer, l.item().copy());
        Economy.notify(server, l.seller(), buyer.getScoreboardName() + " bought your " + describe(l.item())
                + " on the auction house. You received " + Money.format(payout) + " after tax.");
        return new Result(true, "Bought " + describe(l.item()) + " for " + Money.format(l.price()) + ".");
    }

    // ------------------------------------------------------------------ events

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 200 == 0) processExpired(server);
    }

    /** Moves expired listings to their sellers' mail. */
    public static void processExpired(MinecraftServer server) {
        AuctionData data = AuctionData.get(server);
        for (AuctionData.Listing l : data.expired(System.currentTimeMillis())) {
            data.remove(l.id());
            data.addMail(l.seller(), l.item());
            Economy.notify(server, l.seller(), "Your auction listing of " + describe(l.item()) + " expired. Collect it with /mail.");
        }
    }

    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        int n = AuctionData.get(player.level().getServer()).mail(player.getUUID()).size();
        if (n > 0) {
            player.sendSystemMessage(Component.literal("You have " + n + " item(s) waiting in your mail. ")
                    .withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal("[Open /mail]").withStyle(s -> s.withColor(ChatFormatting.AQUA)
                            .withClickEvent(new ClickEvent.RunCommand("/mail")))));
        }
    }
}
