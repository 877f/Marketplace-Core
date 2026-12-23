package com.marketplace.sell;

import com.marketplace.Config;
import com.marketplace.MarketplaceCore;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Server-wide supply/demand for /sell. Each price entry has a multiplier (1.0 = full price) that
 * drops as the whole server sells it and recovers linearly over real time.
 */
public class MarketData extends SavedData {
    record State(double multiplier, long updatedMillis) {
        static final Codec<State> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.DOUBLE.fieldOf("m").forGetter(State::multiplier),
                Codec.LONG.fieldOf("t").forGetter(State::updatedMillis)
        ).apply(i, State::new));
    }

    public static final Codec<MarketData> CODEC = Codec.unboundedMap(Codec.STRING, State.CODEC)
            .xmap(MarketData::new, d -> d.states);

    public static final SavedDataType<MarketData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, "market"), MarketData::new, CODEC);

    private final Map<String, State> states;

    public MarketData() {
        this(Map.of());
    }

    private MarketData(Map<String, State> states) {
        this.states = new HashMap<>(states);
    }

    public static MarketData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Current multiplier for an entry, with time-based recovery applied. */
    public double multiplier(String key) {
        State s = states.get(key);
        if (s == null) return 1.0;
        double floor = Config.SELL_PRICE_FLOOR.get();
        double perMilli = (1.0 - floor) / (Config.SELL_RECOVERY_HOURS.get() * 3_600_000.0);
        long elapsed = Math.max(0, System.currentTimeMillis() - s.updatedMillis());
        return Math.min(1.0, s.multiplier() + elapsed * perMilli);
    }

    /**
     * Payout in copper for selling {@code bundles} bundles, applying the drop after each bundle.
     * Pure: does not change state, so it is safe for previews.
     */
    public long quote(SellPrices.Entry entry, long bundles) {
        return (long) Math.floor(simulate(entry, bundles)[0]);
    }

    /** Records a sale and returns the payout (identical to {@link #quote} just before). */
    public long sell(SellPrices.Entry entry, long bundles) {
        double[] r = simulate(entry, bundles);
        states.put(entry.key(), new State(r[1], System.currentTimeMillis()));
        setDirty();
        return (long) Math.floor(r[0]);
    }

    private double[] simulate(SellPrices.Entry entry, long bundles) {
        double m = multiplier(entry.key());
        double floor = Config.SELL_PRICE_FLOOR.get();
        double keep = 1.0 - Config.SELL_DROP_PER_BUNDLE.get();
        double total = 0;
        for (long b = 0; b < bundles; b++) {
            total += entry.price() * m;
            m = Math.max(floor, m * keep);
            // Once at the floor every further bundle pays the same, so finish in one step.
            if (m == floor) {
                total += entry.price() * m * (bundles - b - 1);
                break;
            }
        }
        return new double[] {total, m};
    }
}
