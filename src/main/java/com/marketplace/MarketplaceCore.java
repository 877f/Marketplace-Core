package com.marketplace;

import com.marketplace.command.EconomyCommands;
import com.marketplace.economy.Economy;
import com.marketplace.economy.EconomyData;
import com.marketplace.item.ModItems;
import com.marketplace.mob.MobCoinDrops;
import com.marketplace.sell.SellPrices;
import com.marketplace.shop.ShopManager;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.transfer.EmptyResourceHandler;
import org.slf4j.Logger;

@Mod(MarketplaceCore.MODID)
public class MarketplaceCore {
    public static final String MODID = "marketplace";
    public static final Logger LOGGER = LogUtils.getLogger();

    public MarketplaceCore(IEventBus modBus, ModContainer container) {
        // 26.2 (FML 11) has no SYNCED type. COMMON with the 26.3 file name keeps config/marketplace-synced.toml
        // where it is; nothing reads the config on the client, so it does not need syncing.
        container.registerConfig(ModConfig.Type.COMMON, Config.SPEC, MODID + "-synced.toml");
        ModItems.register(modBus);
        com.marketplace.block.ModBlocks.register(modBus);
        com.marketplace.test.MarketplaceGameTests.register(modBus);
        // Run before NeoForge's own chest provider so our answer wins for shop chests.
        modBus.addListener(EventPriority.HIGHEST, MarketplaceCore::registerCapabilities);

        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener(EconomyCommands::register);
        bus.addListener(com.marketplace.command.MarketCommands::register);
        bus.addListener(com.marketplace.home.HomeCommands::register);
        bus.addListener(com.marketplace.home.SpawnCommand::register);
        bus.addListener(com.marketplace.command.CommandList::register);
        bus.addListener(com.marketplace.home.SpawnPoint::onRespawnPosition);
        bus.addListener(com.marketplace.fund.FundCommands::register);
        bus.addListener(com.marketplace.fund.Funds::onLogin);
        bus.addListener(com.marketplace.admin.AdminCommands::register);
        bus.addListener(com.marketplace.home.HomeCommands::onServerStopped);
        bus.addListener(com.marketplace.home.SpawnCommand::onServerStopped);
        bus.addListener(com.marketplace.auction.AuctionHouse::onServerTick);
        bus.addListener(com.marketplace.auction.AuctionHouse::onLogin);
        bus.addListener(com.marketplace.trade.TradeManager::onServerTick);
        bus.addListener(com.marketplace.trade.TradeManager::onServerStopped);
        bus.addListener(com.marketplace.gui.MenuSafety::onLogout);
        bus.addListener(com.marketplace.gui.MenuSafety::onServerStopping);
        bus.addListener(com.marketplace.gui.MenuSafety::onServerStopped);
        bus.addListener(EventPriority.LOWEST, false, com.marketplace.gui.MenuSafety::onDeath);
        bus.addListener(EventPriority.HIGHEST, true, com.marketplace.gui.MenuSafety::onDrops);
        bus.addListener(com.marketplace.block.AcceptorProtection::onBreak);
        bus.addListener(com.marketplace.block.AcceptorProtection::onPlace);
        bus.addListener(Perms::gather);
        bus.addListener(MarketplaceCore::addReloadListeners);
        bus.addListener(MarketplaceCore::onLogin);

        bus.addListener(ShopManager::onPlace);
        bus.addListener(ShopManager::onServerTick);
        bus.addListener(ShopManager::onServerStopped);
        bus.addListener(ShopManager::onRightClick);
        bus.addListener(ShopManager::onBreak);
        bus.addListener(ShopManager::onExplosion);
        bus.addListener(ShopManager::onMobGrief);

        bus.addListener(MobCoinDrops::onDeath);
        bus.addListener(MobCoinDrops::onServerStopped);
    }

    private static void addReloadListeners(AddServerReloadListenersEvent event) {
        event.addListener(SellPrices.ID, new SellPrices());
        event.addListener(com.marketplace.shop.ServerCatalog.ID, new com.marketplace.shop.ServerCatalog());
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var server = player.level().getServer();
        EconomyData data = EconomyData.get(server);
        data.setName(player.getUUID(), player.getScoreboardName());
        if (!data.isKnown(player.getUUID())) {
            Economy.set(server, player.getUUID(), Config.STARTING_BALANCE.get(), "starting_balance");
        }
        Economy.deliverPending(player);
    }

    /** Item pipes from other mods use capabilities: give them an empty inventory for shop chests. */
    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        Block[] chests = BuiltInRegistries.BLOCK.stream().filter(b -> b instanceof ChestBlock).toArray(Block[]::new);
        event.registerBlock(Capabilities.Item.BLOCK,
                (level, pos, state, be, side) -> ShopManager.isProtectedContainer(level, pos, state) ? EmptyResourceHandler.instance() : null,
                chests);
    }
}
