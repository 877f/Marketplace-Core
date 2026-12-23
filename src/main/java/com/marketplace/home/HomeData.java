package com.marketplace.home;

import com.marketplace.MarketplaceCore;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Named homes per player. */
public class HomeData extends SavedData {
    public record Home(Identifier dimension, double x, double y, double z, float yRot, float xRot) {
        static final Codec<Home> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("dimension").forGetter(Home::dimension),
                Codec.DOUBLE.fieldOf("x").forGetter(Home::x),
                Codec.DOUBLE.fieldOf("y").forGetter(Home::y),
                Codec.DOUBLE.fieldOf("z").forGetter(Home::z),
                Codec.FLOAT.optionalFieldOf("yaw", 0f).forGetter(Home::yRot),
                Codec.FLOAT.optionalFieldOf("pitch", 0f).forGetter(Home::xRot)
        ).apply(i, Home::new));
    }

    public static final Codec<HomeData> CODEC = Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.unboundedMap(Codec.STRING, Home.CODEC))
            .xmap(HomeData::new, d -> d.homes);

    public static final SavedDataType<HomeData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, "homes"), HomeData::new, CODEC);

    private final Map<UUID, Map<String, Home>> homes = new HashMap<>();

    public HomeData() {}

    private HomeData(Map<UUID, Map<String, Home>> loaded) {
        loaded.forEach((k, v) -> homes.put(k, new TreeMap<>(v)));
    }

    public static HomeData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Sorted by name. */
    public Map<String, Home> homes(UUID player) {
        return homes.getOrDefault(player, Map.of());
    }

    public void set(UUID player, String name, Home home) {
        homes.computeIfAbsent(player, k -> new TreeMap<>()).put(name, home);
        setDirty();
    }

    public boolean delete(UUID player, String name) {
        Map<String, Home> m = homes.get(player);
        if (m == null || m.remove(name) == null) return false;
        if (m.isEmpty()) homes.remove(player);
        setDirty();
        return true;
    }
}
