package com.marketplace.fund;

import com.marketplace.MarketplaceCore;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/** Open funds (world/data/marketplace/funds.dat). A fund is removed once its reward runs or it is cancelled. */
public class FundData extends SavedData {
    public static final Codec<FundData> CODEC = Fund.CODEC.listOf().xmap(FundData::new, d -> new ArrayList<>(d.funds.values()));

    public static final SavedDataType<FundData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, "funds"), FundData::new, CODEC);

    /** Keyed by lower-case name, in creation order. */
    private final Map<String, Fund> funds = new LinkedHashMap<>();

    public FundData() {}

    private FundData(List<Fund> loaded) {
        loaded.forEach(f -> funds.put(key(f.name), f));
    }

    public static FundData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public @Nullable Fund get(String name) {
        return funds.get(key(name));
    }

    public Collection<Fund> all() {
        return funds.values();
    }

    public void add(Fund fund) {
        funds.put(key(fund.name), fund);
        setDirty();
    }

    public void remove(Fund fund) {
        funds.remove(key(fund.name));
        setDirty();
    }
}
