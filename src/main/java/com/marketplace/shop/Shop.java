package com.marketplace.shop;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** A sign + chest shop. Either selling (customers buy) or buying (customers sell); never both. */
public class Shop {
    public static final int MAX_LISTINGS = 3;

    public static class Listing {
        public static final Codec<Listing> CODEC = RecordCodecBuilder.create(i -> i.group(
                ItemStack.OPTIONAL_CODEC.optionalFieldOf("item", ItemStack.EMPTY).forGetter(l -> l.template),
                Codec.INT.optionalFieldOf("quantity", 1).forGetter(l -> l.quantity),
                Codec.LONG.optionalFieldOf("price", 1L).forGetter(l -> l.price)
        ).apply(i, Listing::new));

        public ItemStack template;
        public int quantity;
        public long price;

        public Listing(ItemStack template, int quantity, long price) {
            this.template = template;
            this.quantity = quantity;
            this.price = price;
        }

        public static Listing empty() {
            return new Listing(ItemStack.EMPTY, 1, 1);
        }

        public boolean isActive() {
            return !template.isEmpty() && quantity > 0 && price >= 0;
        }

        public boolean matches(ItemStack stack) {
            return !stack.isEmpty() && ItemStack.isSameItemSameComponents(template, stack);
        }
    }

    public static final Codec<Shop> CODEC = RecordCodecBuilder.create(i -> i.group(
            Identifier.CODEC.fieldOf("dimension").forGetter(s -> s.dimension.identifier()),
            BlockPos.CODEC.fieldOf("sign").forGetter(s -> s.signPos),
            BlockPos.CODEC.fieldOf("chest").forGetter(s -> s.chestPos),
            UUIDUtil.CODEC.fieldOf("owner").forGetter(s -> s.owner),
            Codec.STRING.optionalFieldOf("owner_name", "?").forGetter(s -> s.ownerName),
            Codec.BOOL.optionalFieldOf("buying", false).forGetter(s -> s.buying),
            Listing.CODEC.listOf().optionalFieldOf("listings", List.of()).forGetter(s -> s.listings),
            Codec.BOOL.optionalFieldOf("admin", false).forGetter(s -> s.admin)
    ).apply(i, (dim, sign, chest, owner, name, buying, listings, admin) ->
            new Shop(ResourceKey.create(Registries.DIMENSION, dim), sign, chest, owner, name, buying, listings, admin)));

    public final ResourceKey<Level> dimension;
    public final BlockPos signPos;
    public final BlockPos chestPos;
    public final UUID owner;
    public String ownerName;
    public boolean buying;
    public final List<Listing> listings;
    /** Admin shops have no chest (chestPos == signPos), infinite stock, and trade with the server's money. */
    public final boolean admin;

    public Shop(ResourceKey<Level> dimension, BlockPos signPos, BlockPos chestPos, UUID owner, String ownerName, boolean buying, List<Listing> listings) {
        this(dimension, signPos, chestPos, owner, ownerName, buying, listings, false);
    }

    public Shop(ResourceKey<Level> dimension, BlockPos signPos, BlockPos chestPos, UUID owner, String ownerName, boolean buying, List<Listing> listings, boolean admin) {
        this.admin = admin;
        this.dimension = dimension;
        this.signPos = signPos.immutable();
        this.chestPos = chestPos.immutable();
        this.owner = owner;
        this.ownerName = ownerName;
        this.buying = buying;
        this.listings = new ArrayList<>(listings);
        while (this.listings.size() < MAX_LISTINGS) this.listings.add(Listing.empty());
        while (this.listings.size() > MAX_LISTINGS) this.listings.remove(this.listings.size() - 1);
    }

    public String where() {
        return chestPos.getX() + ", " + chestPos.getY() + ", " + chestPos.getZ();
    }
}
