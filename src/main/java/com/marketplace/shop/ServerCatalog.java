package com.marketplace.shop;

import com.marketplace.MarketplaceCore;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The /shop catalog: {@code data/<namespace>/marketplace/server_shop/*.json}, one file per category:
 * <pre>
 * { "name": "Building", "icon": "minecraft:bricks", "order": 0,
 *   "entries": [ { "item": "minecraft:stone_bricks", "count": 64, "price": 8 } ] }
 * </pre>
 * Prices are in copper per purchase of {@code count} items. A later datapack can replace a
 * category by using the same file path, or hide it with {@code "entries": []}.
 */
public class ServerCatalog extends SimpleJsonResourceReloadListener<ServerCatalog.CategoryFile> {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, "server_shop");

    public record EntryFile(Identifier item, int count, long price) {
        static final Codec<EntryFile> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("item").forGetter(EntryFile::item),
                Codec.intRange(1, 6400).optionalFieldOf("count", 1).forGetter(EntryFile::count),
                Codec.LONG.fieldOf("price").forGetter(EntryFile::price)
        ).apply(i, EntryFile::new));
    }

    public record CategoryFile(String name, Optional<Identifier> icon, int order, List<EntryFile> entries) {
        static final Codec<CategoryFile> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(CategoryFile::name),
                Identifier.CODEC.optionalFieldOf("icon").forGetter(CategoryFile::icon),
                Codec.INT.optionalFieldOf("order", 100).forGetter(CategoryFile::order),
                EntryFile.CODEC.listOf().fieldOf("entries").forGetter(CategoryFile::entries)
        ).apply(i, CategoryFile::new));
    }

    /** A purchasable entry: {@code count} of {@code item} for {@code price} copper. */
    public record Entry(Item item, int count, long price) {
        public ItemStack display() {
            return new ItemStack(item, Math.min(count, item.getDefaultMaxStackSize()));
        }
    }

    public record Category(String name, Item icon, List<Entry> entries) {}

    private static volatile List<Category> categories = List.of();

    public ServerCatalog() {
        super(CategoryFile.CODEC, FileToIdConverter.json("marketplace/server_shop"));
    }

    @Override
    protected void apply(Map<Identifier, CategoryFile> files, ResourceManager manager, ProfilerFiller profiler) {
        List<Map.Entry<Identifier, CategoryFile>> sorted = new ArrayList<>(files.entrySet());
        sorted.sort(Comparator.<Map.Entry<Identifier, CategoryFile>>comparingInt(e -> e.getValue().order())
                .thenComparing(e -> e.getKey().toString()));
        List<Category> out = new ArrayList<>();
        int total = 0;
        for (Map.Entry<Identifier, CategoryFile> e : sorted) {
            CategoryFile f = e.getValue();
            List<Entry> entries = new ArrayList<>();
            for (EntryFile ef : f.entries()) {
                Optional<Item> item = BuiltInRegistries.ITEM.getOptional(ef.item());
                if (item.isEmpty() || ef.price() < 0) {
                    MarketplaceCore.LOGGER.debug("Skipping server shop entry {} in {}", ef.item(), e.getKey());
                    continue;
                }
                entries.add(new Entry(item.get(), ef.count(), ef.price()));
            }
            if (entries.isEmpty()) continue;
            Item icon = f.icon().flatMap(BuiltInRegistries.ITEM::getOptional).orElse(entries.get(0).item());
            if (icon == Items.AIR) icon = entries.get(0).item();
            out.add(new Category(f.name(), icon, List.copyOf(entries)));
            total += entries.size();
        }
        categories = List.copyOf(out);
        MarketplaceCore.LOGGER.info("Loaded {} server shop categories ({} items)", out.size(), total);
    }

    public static List<Category> categories() {
        return categories;
    }
}
