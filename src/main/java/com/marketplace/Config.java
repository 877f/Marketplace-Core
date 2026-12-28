package com.marketplace;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server config: {@code config/marketplace-synced.toml} (a copy in a world's {@code syncedconfig} folder overrides it). */
public final class Config {
    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();

    static {
        B.comment("Money is stored in copper. 1 gold = 10 silver = 100 copper.").push("economy");
    }

    public static final ModConfigSpec.LongValue STARTING_BALANCE = B
            .comment("Balance (in copper) given to a player the first time they join.")
            .defineInRange("startingBalance", 100L, 0L, Long.MAX_VALUE);

    public static final ModConfigSpec.BooleanValue BALTOP_HIDE_OPS = B
            .comment("Hide server operators from /baltop.")
            .define("baltopHideOperators", false);

    static {
        B.pop().push("shops");
    }

    public static final ModConfigSpec.ConfigValue<String> SHOP_TRIGGER = B
            .comment("Text on the first line of a sign that turns the chest it is attached to into a shop (case-insensitive).")
            .define("signTrigger", "[Shop]");

    public static final ModConfigSpec.IntValue SHOP_MAX_QUANTITY = B
            .comment("Largest number of items a single shop trade can move.")
            .defineInRange("maxQuantityPerTrade", 64, 1, 64);

    public static final ModConfigSpec.ConfigValue<String> ADMIN_SHOP_TRIGGER = B
            .comment("First line that makes an admin shop (infinite stock, no chest needed). Only admins can create these.")
            .define("adminSignTrigger", "[AdminShop]");

    static {
        B.pop().push("auction");
    }

    public static final ModConfigSpec.DoubleValue AH_LISTING_FEE = B
            .comment("Fee to list an item, as a fraction of the asking price. Not refunded.")
            .defineInRange("listingFee", 0.02, 0.0, 1.0);

    public static final ModConfigSpec.LongValue AH_LISTING_FEE_MIN = B
            .comment("Minimum listing fee in copper.")
            .defineInRange("listingFeeMin", 1L, 0L, Long.MAX_VALUE);

    public static final ModConfigSpec.DoubleValue AH_SALE_TAX = B
            .comment("Tax taken from the seller's payout when an item sells.")
            .defineInRange("saleTax", 0.05, 0.0, 1.0);

    public static final ModConfigSpec.IntValue AH_MAX_LISTINGS = B
            .comment("Active listings allowed per player.")
            .defineInRange("maxListingsPerPlayer", 10, 1, 1000);

    public static final ModConfigSpec.DoubleValue AH_DURATION_HOURS = B
            .comment("Real-time hours before an unsold listing expires and goes to the seller's /mail.")
            .defineInRange("listingHours", 48.0, 0.01, 10000.0);

    static {
        B.pop().push("trade");
    }

    public static final ModConfigSpec.IntValue TRADE_COUNTDOWN = B
            .comment("Seconds both players must stay Ready before a /trade completes.")
            .defineInRange("countdownSeconds", 3, 0, 60);

    public static final ModConfigSpec.IntValue TRADE_REQUEST_TIMEOUT = B
            .comment("Seconds a /trade request stays open.")
            .defineInRange("requestTimeoutSeconds", 60, 5, 3600);

    static {
        B.pop().push("homes");
    }

    public static final ModConfigSpec.BooleanValue HOMES_ENABLED = B
            .comment("Enable /sethome, /home, /delhome and /homes. Turn off if you use another homes mod.")
            .define("enabled", true);

    public static final ModConfigSpec.IntValue HOMES_MAX = B
            .comment("Homes allowed per player.")
            .defineInRange("maxHomes", 3, 1, 1000);

    public static final ModConfigSpec.LongValue HOMES_FEE = B
            .comment("Copper charged per /home teleport (0 = free). Players confirm the fee with a chat button before",
                    "anything is charged; at 0 there is no confirmation.")
            .defineInRange("teleportFee", 100L, 0L, Long.MAX_VALUE);

    public static final ModConfigSpec.IntValue HOMES_COOLDOWN = B
            .comment("Seconds between /home teleports.")
            .defineInRange("cooldownSeconds", 30, 0, 86400);

    static {
        B.pop().push("spawn");
    }

    public static final ModConfigSpec.BooleanValue SPAWN_ENABLED = B
            .comment("Enable /spawn, a teleport to the world spawn. Turn off if you use another spawn command.")
            .define("enabled", true);

    public static final ModConfigSpec.LongValue SPAWN_FEE = B
            .comment("Copper charged per /spawn teleport (0 = free). Players confirm the fee with a chat button before",
                    "anything is charged; at 0 there is no confirmation.")
            .defineInRange("teleportFee", 100L, 0L, Long.MAX_VALUE);

    public static final ModConfigSpec.IntValue SPAWN_COOLDOWN = B
            .comment("Seconds between /spawn teleports.")
            .defineInRange("cooldownSeconds", 30, 0, 86400);

    public static final ModConfigSpec.BooleanValue SPAWN_EXACT = B
            .comment("Put players on the exact world spawn block (as set by /setworldspawn, with its facing) for /spawn,",
                    "a player's first join, and a death respawn without a bed or respawn anchor. If that spot is blocked",
                    "or has no floor, the closest safe spot within 5 blocks (3 up or down) is used. Off: vanilla's spot,",
                    "the highest block under open sky near the spawn, which is on the roof if the spawn is indoors.")
            .define("exactSpawn", true);

    static {
        B.pop().push("sell");
    }

    public static final ModConfigSpec.DoubleValue SELL_PRICE_FLOOR = B
            .comment("Lowest a /sell price can fall to, as a fraction of its base price.")
            .defineInRange("priceFloor", 0.25, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue SELL_DROP_PER_BUNDLE = B
            .comment("How much each sold bundle lowers that item's server-wide price (0.005 = 0.5%).")
            .defineInRange("priceDropPerBundle", 0.005, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue SELL_RECOVERY_HOURS = B
            .comment("Real-time hours for a price to recover from the floor back to 100%.")
            .defineInRange("recoveryHours", 24.0, 0.01, 10000.0);

    static {
        B.pop().push("mob_drops");
    }

    public static final ModConfigSpec.BooleanValue MOB_DROPS_ENABLED = B
            .comment("Hostile mobs killed by players can drop coins.")
            .define("enabled", true);

    public static final ModConfigSpec.DoubleValue MOB_DROP_CHANCE = B
            .comment("Base chance (0-1) that a hostile mob drops coins.")
            .defineInRange("chance", 0.10, 0.0, 1.0);

    public static final ModConfigSpec.LongValue MOB_DROP_MIN = B
            .comment("Minimum coins dropped, in copper.")
            .defineInRange("minCopper", 1L, 0L, 1_000_000L);

    public static final ModConfigSpec.LongValue MOB_DROP_MAX = B
            .comment("Maximum coins dropped, in copper.")
            .defineInRange("maxCopper", 3L, 0L, 1_000_000L);

    public static final ModConfigSpec.DoubleValue ANTI_FARM_PENALTY = B
            .comment("Each kill in a chunk multiplies that chunk's drop chance by (1 - penalty). Stops mob farms printing money.")
            .defineInRange("antiFarmPenaltyPerKill", 0.08, 0.0, 1.0);

    public static final ModConfigSpec.DoubleValue ANTI_FARM_RECOVERY_PER_MINUTE = B
            .comment("How much a chunk's drop multiplier recovers per minute (toward 1.0).")
            .defineInRange("antiFarmRecoveryPerMinute", 0.02, 0.0, 1.0);

    static {
        B.pop().push("funds");
    }

    public static final ModConfigSpec.BooleanValue FUND_ANNOUNCE_CONTRIBUTIONS = B
            .comment("Tell everyone online when someone chips in to a /fund (the goal being met is always announced).")
            .define("announceContributions", true);

    static {
        B.pop();
    }

    public static final ModConfigSpec SPEC = B.build();

    private Config() {}
}
