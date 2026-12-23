package com.marketplace.sell;

import com.marketplace.MarketplaceCore;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Loads {@code data/<namespace>/marketplace/sell_prices/*.json}. Each file:
 * <pre>
 * { "entries": [
 *     { "item": "minecraft:diamond", "price": 5 },
 *     { "tag": "minecraft:concrete", "price": 5, "count": 64 },
 *     { "item": "minecraft:dirt", "price": 0 }      // price 0 removes an item added by an earlier file
 * ] }
 * </pre>
 * Prices are in copper per bundle of {@code count} items (default 1). Files load in id order and
 * later entries override earlier ones for the same item/tag.
 */
public class SellPrices extends SimpleJsonResourceReloadListener<SellPrices.PriceFile> {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, "sell_prices");

    public record Entry(Optional<Identifier> item, Optional<Identifier> tag, long price, int count) {
        public static final Codec<Entry> CODEC = RecordCodecBuilder.<Entry>create(i -> i.group(
                Identifier.CODEC.optionalFieldOf("item").forGetter(Entry::item),
                Identifier.CODEC.optionalFieldOf("tag").forGetter(Entry::tag),
                Codec.LONG.fieldOf("price").forGetter(Entry::price),
                Codec.intRange(1, 1_000_000).optionalFieldOf("count", 1).forGetter(Entry::count)
        ).apply(i, Entry::new)).validate(e -> e.item.isPresent() == e.tag.isPresent()
                ? DataResult.error(() -> "Sell price entry needs exactly one of 'item' or 'tag'")
                : DataResult.success(e));

        /** Stable key used to track server-wide supply for this entry. */
        public String key() {
            return item.map(Identifier::toString).orElseGet(() -> "#" + tag.orElseThrow());
        }
    }

    public record PriceFile(List<Entry> entries) {
        public static final Codec<PriceFile> CODEC = RecordCodecBuilder.create(i -> i.group(
                Entry.CODEC.listOf().fieldOf("entries").forGetter(PriceFile::entries)
        ).apply(i, PriceFile::new));
    }

    private static volatile Map<Item, Entry> byItem = Map.of();
    private static volatile List<Map.Entry<TagKey<Item>, Entry>> byTag = List.of();

    public SellPrices() {
        super(PriceFile.CODEC, FileToIdConverter.json("marketplace/sell_prices"));
    }

    @Override
    protected void apply(Map<Identifier, PriceFile> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<Item, Entry> items = new HashMap<>();
        Map<Identifier, Entry> tags = new java.util.LinkedHashMap<>();
        for (PriceFile file : new TreeMap<>(files).values()) {
            for (Entry e : file.entries()) {
                if (e.item().isPresent()) {
                    Identifier id = e.item().get();
                    Optional<Item> item = BuiltInRegistries.ITEM.getOptional(id);
                    if (item.isEmpty()) {
                        MarketplaceCore.LOGGER.debug("Skipping sell price for unknown item {}", id);
                        continue;
                    }
                    if (e.price() <= 0) items.remove(item.get());
                    else items.put(item.get(), e);
                } else {
                    Identifier id = e.tag().get();
                    if (e.price() <= 0) tags.remove(id);
                    else tags.put(id, e);
                }
            }
        }
        List<Map.Entry<TagKey<Item>, Entry>> tagList = new ArrayList<>();
        tags.forEach((id, e) -> tagList.add(Map.entry(TagKey.create(Registries.ITEM, id), e)));
        byItem = Map.copyOf(items);
        byTag = List.copyOf(tagList);
        MarketplaceCore.LOGGER.info("Loaded {} item and {} tag sell prices", items.size(), tagList.size());
    }

    /** The price entry for a stack, or null if it can't be sold. Exact items win over tags. */
    public static @Nullable Entry lookup(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Entry e = byItem.get(stack.getItem());
        if (e != null) return e;
        for (Map.Entry<TagKey<Item>, Entry> t : byTag) {
            if (stack.is(t.getKey())) return t.getValue();
        }
        return null;
    }

    public static boolean isSellable(ItemStack stack) {
        return lookup(stack) != null;
    }
}
