package com.marketplace.block;

import com.marketplace.MarketplaceCore;
import com.marketplace.item.ModItems;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MarketplaceCore.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MarketplaceCore.MODID);

    public static final DeferredBlock<CoinAcceptorBlock> COIN_ACCEPTOR = BLOCKS.registerBlock("coin_acceptor", CoinAcceptorBlock::new,
            p -> p.mapColor(MapColor.METAL).strength(3.0f, 1200.0f).sound(SoundType.METAL));

    public static final DeferredItem<BlockItem> COIN_ACCEPTOR_ITEM = ModItems.ITEMS.registerSimpleBlockItem("coin_acceptor", COIN_ACCEPTOR);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CoinAcceptorBlockEntity>> COIN_ACCEPTOR_BE =
            BLOCK_ENTITIES.register("coin_acceptor", () -> new BlockEntityType<>(CoinAcceptorBlockEntity::new, Set.of(COIN_ACCEPTOR.get())));

    private ModBlocks() {}

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
    }
}
