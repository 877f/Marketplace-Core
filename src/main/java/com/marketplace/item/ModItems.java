package com.marketplace.item;

import com.marketplace.MarketplaceCore;
import com.marketplace.economy.Money;
import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MarketplaceCore.MODID);
    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, MarketplaceCore.MODID);

    /** Copper value stored inside a coin pouch. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Long>> POUCH_COINS =
            COMPONENTS.registerComponentType("pouch_coins", b -> b.persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG));

    public static final DeferredItem<CoinItem> COPPER_COIN = ITEMS.registerItem("copper_coin", p -> new CoinItem(p, Money.COPPER));
    public static final DeferredItem<CoinItem> SILVER_COIN = ITEMS.registerItem("silver_coin", p -> new CoinItem(p, Money.SILVER));
    public static final DeferredItem<CoinItem> GOLD_COIN = ITEMS.registerItem("gold_coin", p -> new CoinItem(p, Money.GOLD));
    public static final DeferredItem<CoinPouchItem> COIN_POUCH = ITEMS.registerItem("coin_pouch", p -> new CoinPouchItem(p.stacksTo(1)));

    private ModItems() {}

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        COMPONENTS.register(modBus);
        modBus.addListener(ModItems::addToTabs);
    }

    private static void addToTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(COPPER_COIN);
            event.accept(SILVER_COIN);
            event.accept(GOLD_COIN);
        } else if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(COIN_POUCH);
        } else if (event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) {
            event.accept(com.marketplace.block.ModBlocks.COIN_ACCEPTOR_ITEM);
        }
    }
}
