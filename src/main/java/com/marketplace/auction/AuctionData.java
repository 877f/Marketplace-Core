package com.marketplace.auction;

import com.marketplace.MarketplaceCore;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/** Auction listings plus every player's /mail box (expired listings, etc). */
public class AuctionData extends SavedData {
    public record Listing(UUID id, UUID seller, String sellerName, ItemStack item, long price, long listedAt, long expiresAt) {
        static final Codec<Listing> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(Listing::id),
                UUIDUtil.CODEC.fieldOf("seller").forGetter(Listing::seller),
                Codec.STRING.fieldOf("seller_name").forGetter(Listing::sellerName),
                ItemStack.CODEC.fieldOf("item").forGetter(Listing::item),
                Codec.LONG.fieldOf("price").forGetter(Listing::price),
                Codec.LONG.fieldOf("listed_at").forGetter(Listing::listedAt),
                Codec.LONG.fieldOf("expires_at").forGetter(Listing::expiresAt)
        ).apply(i, Listing::new));
    }

    public static final Codec<AuctionData> CODEC = RecordCodecBuilder.create(i -> i.group(
            Listing.CODEC.listOf().optionalFieldOf("listings", List.of()).forGetter(d -> new ArrayList<>(d.listings.values())),
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, ItemStack.CODEC.listOf()).optionalFieldOf("mail", Map.of()).forGetter(d -> d.mail)
    ).apply(i, AuctionData::new));

    public static final SavedDataType<AuctionData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, "auctions"), AuctionData::new, CODEC);

    private final Map<UUID, Listing> listings = new LinkedHashMap<>();
    private final Map<UUID, List<ItemStack>> mail = new HashMap<>();

    public AuctionData() {}

    private AuctionData(List<Listing> listings, Map<UUID, List<ItemStack>> mail) {
        listings.forEach(l -> this.listings.put(l.id(), l));
        mail.forEach((k, v) -> this.mail.put(k, new ArrayList<>(v)));
    }

    public static AuctionData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    // ------------------------------------------------------------------ listings

    /** Newest first. */
    public List<Listing> listings() {
        List<Listing> out = new ArrayList<>(listings.values());
        out.sort(Comparator.comparingLong(Listing::listedAt).reversed());
        return out;
    }

    public @Nullable Listing get(UUID id) {
        return listings.get(id);
    }

    public int countBy(UUID seller) {
        int n = 0;
        for (Listing l : listings.values()) if (l.seller().equals(seller)) n++;
        return n;
    }

    public void add(Listing l) {
        listings.put(l.id(), l);
        setDirty();
    }

    public boolean remove(UUID id) {
        boolean removed = listings.remove(id) != null;
        if (removed) setDirty();
        return removed;
    }

    public List<Listing> expired(long now) {
        List<Listing> out = new ArrayList<>();
        for (Listing l : listings.values()) if (l.expiresAt() <= now) out.add(l);
        return out;
    }

    // ------------------------------------------------------------------ mail

    public List<ItemStack> mail(UUID player) {
        return mail.getOrDefault(player, List.of());
    }

    public void addMail(UUID player, ItemStack stack) {
        if (stack.isEmpty()) return;
        mail.computeIfAbsent(player, k -> new ArrayList<>()).add(stack.copy());
        setDirty();
    }

    /** Removes and returns one mail item, or EMPTY. */
    public ItemStack takeMail(UUID player, int index) {
        List<ItemStack> box = mail.get(player);
        if (box == null || index < 0 || index >= box.size()) return ItemStack.EMPTY;
        ItemStack s = box.remove(index);
        if (box.isEmpty()) mail.remove(player);
        setDirty();
        return s;
    }
}
