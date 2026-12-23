package com.marketplace.economy;

import com.marketplace.MarketplaceCore;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Persistent balances, last-known names and queued offline notifications. Saved in {@code data/marketplace/economy.dat}. */
public class EconomyData extends SavedData {
    public static final Codec<EconomyData> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.LONG).optionalFieldOf("balances", Map.of()).forGetter(d -> d.balances),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.STRING).optionalFieldOf("names", Map.of()).forGetter(d -> d.names),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.STRING.listOf()).optionalFieldOf("pending", Map.of()).forGetter(d -> d.pending)
    ).apply(i, EconomyData::new));

    public static final SavedDataType<EconomyData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, "economy"), EconomyData::new, CODEC);

    private final Map<UUID, Long> balances;
    private final Map<UUID, String> names;
    private final Map<UUID, List<String>> pending;

    public EconomyData() {
        this(Map.of(), Map.of(), Map.of());
    }

    private EconomyData(Map<UUID, Long> balances, Map<UUID, String> names, Map<UUID, List<String>> pending) {
        this.balances = new HashMap<>(balances);
        this.names = new HashMap<>(names);
        this.pending = new HashMap<>();
        pending.forEach((k, v) -> this.pending.put(k, new ArrayList<>(v)));
    }

    public static EconomyData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean isKnown(UUID id) {
        return balances.containsKey(id);
    }

    public long getBalance(UUID id) {
        return balances.getOrDefault(id, 0L);
    }

    void setBalance(UUID id, long amount) {
        balances.put(id, amount);
        setDirty();
    }

    public Map<UUID, Long> balances() {
        return java.util.Collections.unmodifiableMap(balances);
    }

    public String getName(UUID id) {
        return names.getOrDefault(id, id.toString().substring(0, 8));
    }

    public void setName(UUID id, String name) {
        if (!name.equals(names.put(id, name))) setDirty();
    }

    public UUID findByName(String name) {
        for (Map.Entry<UUID, String> e : names.entrySet()) {
            if (e.getValue().equalsIgnoreCase(name)) return e.getKey();
        }
        return null;
    }

    public java.util.Collection<String> knownNames() {
        return names.values();
    }

    public void queue(UUID id, String message) {
        List<String> list = pending.computeIfAbsent(id, k -> new ArrayList<>());
        list.add(message);
        // Keep the queue bounded so a busy shop owner who never logs in doesn't grow the file forever.
        while (list.size() > 50) list.remove(0);
        setDirty();
    }

    public List<String> drainPending(UUID id) {
        List<String> list = pending.remove(id);
        if (list != null) setDirty();
        return list == null ? List.of() : list;
    }
}
