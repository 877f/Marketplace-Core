package com.marketplace.shop;

import com.marketplace.MarketplaceCore;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/** Every chest shop on the server, indexed by sign and chest position. */
public class ShopData extends SavedData {
    public static final Codec<ShopData> CODEC = Shop.CODEC.listOf().xmap(ShopData::new, d -> new ArrayList<>(d.bySign.values()));
    public static final SavedDataType<ShopData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, "shops"), ShopData::new, CODEC);

    record Key(ResourceKey<Level> dim, BlockPos pos) {}

    private final Map<Key, Shop> bySign = new HashMap<>();
    private final Map<Key, Shop> byChest = new HashMap<>();

    public ShopData() {}

    private ShopData(List<Shop> shops) {
        shops.forEach(this::index);
    }

    public static ShopData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private void index(Shop s) {
        bySign.put(new Key(s.dimension, s.signPos), s);
        if (!s.admin) byChest.put(new Key(s.dimension, s.chestPos), s);
    }

    public void add(Shop s) {
        index(s);
        setDirty();
    }

    public void remove(Shop s) {
        bySign.remove(new Key(s.dimension, s.signPos));
        if (!s.admin) byChest.remove(new Key(s.dimension, s.chestPos));
        setDirty();
    }

    public @Nullable Shop atSign(ResourceKey<Level> dim, BlockPos pos) {
        return bySign.get(new Key(dim, pos));
    }

    /** Shop whose primary chest block is exactly at {@code pos} (see {@link ShopManager#shopForChest} for double chests). */
    public @Nullable Shop atChest(ResourceKey<Level> dim, BlockPos pos) {
        return byChest.get(new Key(dim, pos));
    }

    public Collection<Shop> all() {
        return bySign.values();
    }
}
