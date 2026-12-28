package com.marketplace.test;

import com.marketplace.MarketplaceCore;
import com.marketplace.auction.AuctionData;
import com.marketplace.auction.AuctionHouse;
import com.marketplace.auction.MailMenu;
import com.marketplace.block.CoinAcceptorBlock;
import com.marketplace.block.CoinAcceptorBlockEntity;
import com.marketplace.block.ModBlocks;
import com.marketplace.economy.Economy;
import com.marketplace.item.Coins;
import com.marketplace.item.ModItems;
import com.marketplace.shop.ServerCatalog;
import com.marketplace.shop.ServerShopMenu;
import com.marketplace.shop.Shop;
import com.marketplace.shop.ShopData;
import com.marketplace.shop.ShopManager;
import com.marketplace.shop.ShopTrade;
import com.marketplace.trade.TradeManager;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Tests for admin shops, /shop, the auction house and mail, /trade, homes and the Coin Acceptor. */
final class FeatureGameTests {
    static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, MarketplaceCore.MODID);

    static final Map<String, Consumer<GameTestHelper>> TESTS = Map.of(
            "sale_check", FeatureGameTests::saleCheck,
            "admin_shop", FeatureGameTests::adminShop,
            "server_catalog", FeatureGameTests::serverCatalog,
            "auction_and_mail", FeatureGameTests::auctionAndMail,
            "trade_window", FeatureGameTests::tradeWindow,
            "homes", FeatureGameTests::homes,
            "spawn", FeatureGameTests::spawn,
            "coin_acceptor", FeatureGameTests::coinAcceptor,
            "funds", FeatureGameTests::funds,
            "admin_panel", FeatureGameTests::adminPanel);

    static {
        TESTS.forEach((name, fn) -> FUNCTIONS.register(name, () -> fn));
    }

    private FeatureGameTests() {}

    private static ServerPlayer player(GameTestHelper h, long balance) {
        @SuppressWarnings("removal")
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        Economy.set(h.getLevel().getServer(), p.getUUID(), balance, "test");
        return p;
    }

    private static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    private static void click(AbstractContainerMenu menu, int slot, ServerPlayer p) {
        menu.clicked(slot, 0, ContainerInput.PICKUP, p);
    }

    // ------------------------------------------------------------------ items another mod won't let be sold

    private static void saleCheck(GameTestHelper h) {
        ServerPlayer a = player(h, 500);
        ServerPlayer b = player(h, 500);
        Consumer<com.marketplace.api.SaleCheckEvent> listener = e -> {
            if (e.getStack().is(Items.NETHER_STAR)) e.refuse("bound");
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(com.marketplace.api.SaleCheckEvent.class, listener);
        try {
            a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHER_STAR));
            AuctionHouse.Result listed = AuctionHouse.list(a, 100);
            h.assertTrue(!listed.ok() && listed.message().equals("bound"), "/ah refused it: " + listed.message());
            h.assertTrue(Economy.balance(h.getLevel().getServer(), a.getUUID()) == 500, "no listing fee charged");

            TradeManager.request(a, b);
            h.assertTrue(TradeManager.accept(b) == null, "trade opened");
            AbstractContainerMenu menu = a.containerMenu;
            int star = -1;
            for (int i = 54; i < menu.slots.size(); i++) if (menu.slots.get(i).getItem().is(Items.NETHER_STAR)) star = i;
            menu.clicked(star, 0, ContainerInput.QUICK_MOVE, a);
            h.assertTrue(menu.getSlot(0).getItem().isEmpty() && count(a, Items.NETHER_STAR) == 1, "/trade refused a shift-click");
            menu.clicked(star, 0, ContainerInput.PICKUP, a);
            menu.clicked(0, 0, ContainerInput.PICKUP, a);
            h.assertTrue(menu.getSlot(0).getItem().isEmpty() && menu.getCarried().is(Items.NETHER_STAR), "/trade refused a placed item");
            a.closeContainer();

            BlockPos sign = h.absolutePos(new BlockPos(1, 1, 1));
            Shop shop = new Shop(h.getLevel().dimension(), sign, sign, b.getUUID(), "b", false,
                    List.of(new Shop.Listing(new ItemStack(Items.NETHER_STAR), 1, 10)), true);
            h.assertTrue(!com.marketplace.shop.ShopTrade.buy(a, h.getLevel(), shop, shop.listings.get(0)).ok(), "a shop won't trade it");
            com.marketplace.shop.ShopOwnerMenu.open(a, h.getLevel(), shop);
            menu = a.containerMenu;
            menu.setCarried(new ItemStack(Items.NETHER_STAR));
            click(menu, 9, a);
            h.assertTrue(shop.listings.get(1).template.isEmpty(), "can't be listed in a shop");
            menu.setCarried(new ItemStack(Items.DIAMOND));
            click(menu, 9, a);
            h.assertTrue(shop.listings.get(1).template.is(Items.DIAMOND), "other items still can");
            menu.setCarried(ItemStack.EMPTY);
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(listener);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ admin shop

    private static void adminShop(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos sign = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(sign, Blocks.OAK_SIGN.defaultBlockState());
        ServerPlayer customer = player(h, 100);

        Shop s = new Shop(level.dimension(), sign, sign, UUID.randomUUID(), "Server", false, List.of(), true);
        ShopData.get(server).add(s);
        h.assertTrue(ShopManager.shopForSign(level, sign) == s, "admin shop survives without a chest");
        Shop.Listing l = s.listings.get(0);
        l.template = new ItemStack(Items.ENDER_PEARL);
        l.quantity = 20; // more than one stack of pearls (16)
        l.price = 30;

        h.assertTrue(ShopTrade.buy(customer, level, s, l).ok(), "buy from admin shop");
        h.assertTrue(count(customer, Items.ENDER_PEARL) == 20, "got 20 pearls (split into legal stacks)");
        h.assertTrue(Economy.balance(server, customer.getUUID()) == 70, "paid the server 30c");
        h.assertTrue(ShopTrade.buy(customer, level, s, l).ok() && ShopTrade.buy(customer, level, s, l).ok(), "infinite stock");
        h.assertTrue(!ShopTrade.buy(customer, level, s, l).ok(), "can't buy with 10c left");

        s.buying = true;
        long before = Economy.balance(server, customer.getUUID());
        h.assertTrue(ShopTrade.sell(customer, level, s, l).ok(), "sell to admin shop");
        h.assertTrue(Economy.balance(server, customer.getUUID()) == before + 30 && count(customer, Items.ENDER_PEARL) == 40, "server paid, pearls taken");

        // A non-admin writing [AdminShop] gets nothing.
        BlockPos chest = h.absolutePos(new BlockPos(3, 1, 1));
        BlockPos sign2 = chest.relative(Direction.SOUTH);
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(sign2, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.SOUTH));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent(
                net.neoforged.neoforge.common.util.BlockSnapshot.create(level.dimension(), level, sign2), Blocks.CHEST.defaultBlockState(), customer));
        var sbe = (net.minecraft.world.level.block.entity.SignBlockEntity) level.getBlockEntity(sign2);
        net.minecraft.network.chat.Component[] lines = {net.minecraft.network.chat.Component.literal("[AdminShop]"),
                net.minecraft.network.chat.Component.empty(), net.minecraft.network.chat.Component.empty(), net.minecraft.network.chat.Component.empty()};
        sbe.setText(new net.minecraft.world.level.block.entity.SignText(lines, lines, net.minecraft.world.item.DyeColor.BLACK, false),
                true);
        h.runAfterDelay(25, () -> {
            h.assertTrue(ShopManager.shopForSign(level, sign2) == null, "non-admins can't create admin shops");
            h.succeed();
        });
    }

    // ------------------------------------------------------------------ /shop

    private static void serverCatalog(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        List<ServerCatalog.Category> cats = ServerCatalog.categories();
        h.assertTrue(cats.size() == 3, "3 default categories, got " + cats.size());
        h.assertTrue(cats.get(0).name().equals("Building Blocks"), "sorted by order");

        ServerPlayer p = player(h, 1000);
        ServerShopMenu.open(p);
        AbstractContainerMenu menu = p.containerMenu;
        h.assertTrue(menu instanceof ServerShopMenu, "/shop opened");
        click(menu, 0, p); // Building Blocks
        ServerCatalog.Entry first = cats.get(0).entries().get(0);
        click(menu, 0, p); // first item
        h.assertTrue(Economy.balance(server, p.getUUID()) == 1000 - first.price(), "charged " + first.price());
        h.assertTrue(count(p, first.item()) == first.count(), "received the items");
        click(menu, 45, p); // back
        click(menu, 2, p); // Rare
        Economy.set(server, p.getUUID(), 0, "test");
        click(menu, 0, p);
        h.assertTrue(count(p, Items.NAME_TAG) == 0, "can't buy without money");
        h.succeed();
    }

    // ------------------------------------------------------------------ auction + mail

    private static void auctionAndMail(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        AuctionData data = AuctionData.get(server);
        ServerPlayer seller = player(h, 100);
        ServerPlayer buyer = player(h, 1000);

        h.assertTrue(!AuctionHouse.list(seller, 50).ok(), "empty hand can't list");
        seller.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND, 3));
        AuctionHouse.Result r = AuctionHouse.list(seller, 200);
        h.assertTrue(r.ok(), "listed: " + r.message());
        h.assertTrue(seller.getMainHandItem().isEmpty(), "item taken from hand");
        h.assertTrue(Economy.balance(server, seller.getUUID()) == 96, "2% listing fee (4c) charged");

        AuctionData.Listing l = data.listings().stream().filter(x -> x.seller().equals(seller.getUUID())).findFirst().orElseThrow();
        h.assertTrue(!AuctionHouse.buy(seller, l.id()).ok(), "can't buy own listing");
        h.assertTrue(AuctionHouse.buy(buyer, l.id()).ok(), "bought");
        h.assertTrue(count(buyer, Items.DIAMOND) == 3, "buyer got diamonds");
        h.assertTrue(Economy.balance(server, buyer.getUUID()) == 800, "buyer paid 2g");
        h.assertTrue(Economy.balance(server, seller.getUUID()) == 96 + 190, "seller got 2g minus 5% tax");
        h.assertTrue(!AuctionHouse.buy(buyer, l.id()).ok(), "listing is gone after sale");

        // Listing limit.
        for (int i = 0; i < 10; i++) {
            seller.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            h.assertTrue(AuctionHouse.list(seller, 1).ok(), "listing " + i);
        }
        seller.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        h.assertTrue(!AuctionHouse.list(seller, 1).ok(), "11th listing refused");

        // Expiry -> mail.
        UUID other = UUID.randomUUID();
        data.add(new AuctionData.Listing(UUID.randomUUID(), seller.getUUID(), "seller", new ItemStack(Items.EMERALD, 5), 10, 0, 1));
        AuctionHouse.processExpired(server);
        h.assertTrue(data.mail(seller.getUUID()).stream().anyMatch(s -> s.is(Items.EMERALD)), "expired listing went to mail");

        MailMenu.open(seller);
        click(seller.containerMenu, 49, seller); // take all
        h.assertTrue(count(seller, Items.EMERALD) == 5 && data.mail(seller.getUUID()).isEmpty(), "mail collected");
        h.assertTrue(data.mail(other).isEmpty(), "no stray mail");
        h.succeed();
    }

    // ------------------------------------------------------------------ /trade

    private static void tradeWindow(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        ServerPlayer a = player(h, 500);
        ServerPlayer b = player(h, 500);
        a.getInventory().add(new ItemStack(Items.DIAMOND, 7));

        h.assertTrue(TradeManager.request(a, a).contains("yourself"), "can't trade with yourself");
        TradeManager.request(a, b);
        h.assertTrue(TradeManager.accept(b) == null, "accepted");
        AbstractContainerMenu ma = a.containerMenu;
        AbstractContainerMenu mb = b.containerMenu;
        h.assertTrue(TradeManager.isTrading(a.getUUID()) && ma != mb && ma.getClass().getSimpleName().equals("TradeMenu"), "both windows open");

        // A offers 7 diamonds by shift-clicking them in; B offers 1s 2c.
        int diamondSlot = -1;
        for (int i = 54; i < ma.slots.size(); i++) if (ma.slots.get(i).getItem().is(Items.DIAMOND)) diamondSlot = i;
        ma.clicked(diamondSlot, 0, ContainerInput.QUICK_MOVE, a);
        h.assertTrue(ma.getSlot(0).getItem().is(Items.DIAMOND) && count(a, Items.DIAMOND) == 0, "diamonds moved into the offer");
        mb.clicked(38, 1, ContainerInput.PICKUP, b); // +1s
        mb.clicked(38, 0, ContainerInput.PICKUP, b); // +1c
        mb.clicked(38, 0, ContainerInput.PICKUP, b); // +1c

        h.runAfterDelay(2, () -> {
            h.assertTrue(mb.getSlot(5).getItem().is(Items.DIAMOND), "B sees A's offer mirrored");
            click(ma, 45, a); // ready
            click(mb, 45, b); // ready
        });
        h.succeedWhen(() -> {
            h.assertTrue(!TradeManager.isTrading(a.getUUID()), "trade finished");
            h.assertTrue(count(b, Items.DIAMOND) == 7, "B received the diamonds");
            h.assertTrue(Economy.balance(server, a.getUUID()) == 512 && Economy.balance(server, b.getUUID()) == 488, "money moved");
        });
    }

    // ------------------------------------------------------------------ homes

    private static void homes(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        var cmds = server.getCommands();
        h.assertTrue(com.marketplace.Config.HOMES_FEE.getDefault() == 100L, "default fee is 100c");
        long oldFee = com.marketplace.Config.HOMES_FEE.get();
        int oldCooldown = com.marketplace.Config.HOMES_COOLDOWN.get();
        com.marketplace.Config.HOMES_FEE.set(100L);
        com.marketplace.Config.HOMES_COOLDOWN.set(0); // so only the token can stop a second charge
        try {
            ServerPlayer p = player(h, 250);
            java.util.UUID id = p.getUUID();
            BlockPos home = h.absolutePos(new BlockPos(1, 2, 1));
            BlockPos away = home.offset(5, 3, 5);
            Runnable goAway = () -> p.teleportTo(h.getLevel(), away.getX() + 0.5, away.getY(), away.getZ() + 0.5, java.util.Set.of(), 0, 0, true);
            p.teleportTo(h.getLevel(), home.getX() + 0.5, home.getY(), home.getZ() + 0.5, java.util.Set.of(), 0, 0, true);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "sethome base");
            goAway.run();

            // /home only asks.
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base");
            String token = com.marketplace.home.HomeCommands.pendingToken(id);
            h.assertTrue(token != null && !p.blockPosition().equals(home) && Economy.balance(server, id) == 250, "/home asks first: no charge, no move");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base confirm nottherighttoken");
            h.assertTrue(!p.blockPosition().equals(home) && Economy.balance(server, id) == 250, "a wrong token does nothing");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base confirm " + token);
            h.assertTrue(p.blockPosition().equals(home) && Economy.balance(server, id) == 150, "confirmed: moved home and charged 100c");
            goAway.run();
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base confirm " + token);
            h.assertTrue(!p.blockPosition().equals(home) && Economy.balance(server, id) == 150, "the same confirmation can't be used twice");

            // Expired after 30 seconds.
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base");
            String expired = com.marketplace.home.HomeCommands.pendingToken(id);
            com.marketplace.home.HomeCommands.expirePending(id);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base confirm " + expired);
            h.assertTrue(!p.blockPosition().equals(home) && Economy.balance(server, id) == 150, "an expired confirmation does nothing");

            // Balance checked before showing, and again on confirm.
            Economy.set(server, id, 50, "test");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base");
            h.assertTrue(com.marketplace.home.HomeCommands.pendingToken(id) == null, "no confirmation without the money");
            Economy.set(server, id, 150, "test");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base");
            String broke = com.marketplace.home.HomeCommands.pendingToken(id);
            Economy.set(server, id, 50, "test");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base confirm " + broke);
            h.assertTrue(!p.blockPosition().equals(home) && Economy.balance(server, id) == 50, "balance checked again on confirm");

            // Cooldown checked before showing, and again on confirm.
            Economy.set(server, id, 500, "test");
            com.marketplace.Config.HOMES_COOLDOWN.set(30);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base");
            h.assertTrue(com.marketplace.home.HomeCommands.pendingToken(id) == null, "no confirmation during the cooldown");
            com.marketplace.Config.HOMES_COOLDOWN.set(0);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base");
            String cooling = com.marketplace.home.HomeCommands.pendingToken(id);
            com.marketplace.Config.HOMES_COOLDOWN.set(30);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base confirm " + cooling);
            h.assertTrue(!p.blockPosition().equals(home) && Economy.balance(server, id) == 500, "cooldown checked again on confirm");
            com.marketplace.Config.HOMES_COOLDOWN.set(0);

            // Missing home: no confirmation.
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home nowhere");
            h.assertTrue(com.marketplace.home.HomeCommands.pendingToken(id) == null, "no confirmation for a home that doesn't exist");

            // A home called "confirm" still works.
            BlockPos second = home.offset(2, 0, 0);
            p.teleportTo(h.getLevel(), second.getX() + 0.5, second.getY(), second.getZ() + 0.5, java.util.Set.of(), 0, 0, true);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "sethome confirm");
            goAway.run();
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home confirm");
            String c = com.marketplace.home.HomeCommands.pendingToken(id);
            h.assertTrue(c != null, "/home confirm asks about the home called confirm");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home confirm confirm " + c);
            h.assertTrue(p.blockPosition().equals(second) && Economy.balance(server, id) == 400, "went to the home called confirm");

            // Clicking a home in /homes runs /home <name>, which asks first.
            var homesMsg = com.marketplace.home.HomeCommands.listMessage(com.marketplace.home.HomeData.get(server).homes(id));
            boolean clickable = homesMsg.getSiblings().stream().anyMatch(sib -> sib.getStyle().getClickEvent()
                    instanceof net.minecraft.network.chat.ClickEvent.RunCommand rc && rc.command().equals("/home base"));
            h.assertTrue(clickable, "/homes names run /home <name>");

            // Free homes skip the confirmation.
            com.marketplace.Config.HOMES_FEE.set(0L);
            goAway.run();
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "home base");
            h.assertTrue(p.blockPosition().equals(home) && Economy.balance(server, id) == 400
                    && com.marketplace.home.HomeCommands.pendingToken(id) == null, "fee 0: teleports at once");

            // Limits and /delhome as before.
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "sethome c");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "sethome d");
            h.assertTrue(com.marketplace.home.HomeData.get(server).homes(id).size() == 3, "limited to 3 homes");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "delhome c");
            h.assertTrue(com.marketplace.home.HomeData.get(server).homes(id).size() == 2, "delhome works");
        } finally {
            com.marketplace.Config.HOMES_FEE.set(oldFee);
            com.marketplace.Config.HOMES_COOLDOWN.set(oldCooldown);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ spawn

    private static void spawn(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        var cmds = server.getCommands();
        var cfg = new Object() {
            final long fee = com.marketplace.Config.SPAWN_FEE.get();
            final int cooldown = com.marketplace.Config.SPAWN_COOLDOWN.get();
            final boolean enabled = com.marketplace.Config.SPAWN_ENABLED.get();
        };
        h.assertTrue(com.marketplace.Config.SPAWN_FEE.getDefault() == 100L, "default fee is 100c");
        // Move the world spawn into this test's area for the test.
        var oldSpawn = server.getRespawnData();
        BlockPos spawn = h.absolutePos(new BlockPos(1, 2, 1));
        server.setRespawnData(net.minecraft.world.level.storage.LevelData.RespawnData.of(h.getLevel().dimension(), spawn, 0, 0));
        com.marketplace.Config.SPAWN_FEE.set(100L);
        com.marketplace.Config.SPAWN_COOLDOWN.set(0); // so only the token can stop a second charge
        try {
            ServerPlayer p = player(h, 250);
            UUID id = p.getUUID();
            // Like a new player, /spawn lands anywhere within the spawnRadius game rule of the spawn point.
            int radius = h.getLevel().getGameRules().get(net.minecraft.world.level.gamerules.GameRules.RESPAWN_RADIUS) + 1;
            BlockPos away = spawn.offset(radius + 10, 3, radius + 10);
            Runnable goAway = () -> p.teleportTo(h.getLevel(), away.getX() + 0.5, away.getY(), away.getZ() + 0.5, java.util.Set.of(), 0, 0, true);
            java.util.function.BooleanSupplier atSpawn = () -> Math.abs(p.getBlockX() - spawn.getX()) <= radius
                    && Math.abs(p.getBlockZ() - spawn.getZ()) <= radius;
            goAway.run();

            // /spawn only asks.
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn");
            String token = com.marketplace.home.SpawnCommand.pendingToken(id);
            h.assertTrue(token != null && !atSpawn.getAsBoolean() && Economy.balance(server, id) == 250, "/spawn asks first: no charge, no move");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn confirm nottherighttoken");
            h.assertTrue(!atSpawn.getAsBoolean() && Economy.balance(server, id) == 250, "a wrong token does nothing");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn confirm " + token);
            h.assertTrue(atSpawn.getAsBoolean() && Economy.balance(server, id) == 150, "confirmed: moved to spawn and charged 100c");
            goAway.run();
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn confirm " + token);
            h.assertTrue(!atSpawn.getAsBoolean() && Economy.balance(server, id) == 150, "the same confirmation can't be used twice");

            // Expired after 30 seconds.
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn");
            String expired = com.marketplace.home.SpawnCommand.pendingToken(id);
            com.marketplace.home.SpawnCommand.expirePending(id);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn confirm " + expired);
            h.assertTrue(!atSpawn.getAsBoolean() && Economy.balance(server, id) == 150, "an expired confirmation does nothing");

            // Balance checked before showing, and again on confirm.
            Economy.set(server, id, 50, "test");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn");
            h.assertTrue(com.marketplace.home.SpawnCommand.pendingToken(id) == null, "no confirmation without the money");
            Economy.set(server, id, 150, "test");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn");
            String broke = com.marketplace.home.SpawnCommand.pendingToken(id);
            Economy.set(server, id, 50, "test");
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn confirm " + broke);
            h.assertTrue(!atSpawn.getAsBoolean() && Economy.balance(server, id) == 50, "balance checked again on confirm");

            // Cooldown (from the teleport above) checked before showing, and again on confirm.
            Economy.set(server, id, 500, "test");
            com.marketplace.Config.SPAWN_COOLDOWN.set(30);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn");
            h.assertTrue(com.marketplace.home.SpawnCommand.pendingToken(id) == null, "no confirmation during the cooldown");
            com.marketplace.Config.SPAWN_COOLDOWN.set(0);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn");
            String cooling = com.marketplace.home.SpawnCommand.pendingToken(id);
            com.marketplace.Config.SPAWN_COOLDOWN.set(30);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn confirm " + cooling);
            h.assertTrue(!atSpawn.getAsBoolean() && Economy.balance(server, id) == 500, "cooldown checked again on confirm");
            com.marketplace.Config.SPAWN_COOLDOWN.set(0);

            // Free: no confirmation.
            com.marketplace.Config.SPAWN_FEE.set(0L);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn");
            h.assertTrue(atSpawn.getAsBoolean() && Economy.balance(server, id) == 500, "a free /spawn teleports at once");

            // Turned off: no command.
            goAway.run();
            com.marketplace.Config.SPAWN_ENABLED.set(false);
            cmds.performPrefixedCommand(p.createCommandSourceStack(), "spawn");
            h.assertTrue(!atSpawn.getAsBoolean(), "/spawn does nothing when turned off");
            com.marketplace.home.SpawnCommand.clearCooldown(id);
        } finally {
            com.marketplace.Config.SPAWN_FEE.set(cfg.fee);
            com.marketplace.Config.SPAWN_COOLDOWN.set(cfg.cooldown);
            com.marketplace.Config.SPAWN_ENABLED.set(cfg.enabled);
            server.setRespawnData(oldSpawn);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ funds

    private static void funds(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        var console = server.createCommandSourceStack();
        var cmds = server.getCommands();
        ServerPlayer a = player(h, 70);
        ServerPlayer b = player(h, 500);
        BlockPos target = h.absolutePos(new BlockPos(1, 1, 1));

        cmds.performPrefixedCommand(console, "fund create Fountain 1g A fountain at spawn");
        com.marketplace.fund.Fund f = com.marketplace.fund.FundData.get(server).get("fountain");
        h.assertTrue(f != null && f.goal == 100 && f.description.equals("A fountain at spawn"), "fund created");
        cmds.performPrefixedCommand(console, "fund create fountain 5g");
        h.assertTrue(com.marketplace.fund.FundData.get(server).all().size() == 1, "names are unique, ignoring case");
        cmds.performPrefixedCommand(a.createCommandSourceStack(), "fund create Sneaky 1g");
        h.assertTrue(com.marketplace.fund.FundData.get(server).get("Sneaky") == null, "players can't create funds");

        cmds.performPrefixedCommand(console, "fund reward Fountain add /setblock " + target.getX() + " " + target.getY() + " "
                + target.getZ() + " minecraft:gold_block");
        cmds.performPrefixedCommand(console, "fund reward Fountain add notarealcommand 1 2 3");
        cmds.performPrefixedCommand(a.createCommandSourceStack(), "fund reward Fountain add say hi");
        h.assertTrue(f.rewards.size() == 1 && f.rewards.get(0).startsWith("setblock "), "only valid admin commands are saved, got " + f.rewards);

        cmds.performPrefixedCommand(a.createCommandSourceStack(), "fund give Fountain 50");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 20 && f.raised() == 50, "a chipped in 50c");
        cmds.performPrefixedCommand(a.createCommandSourceStack(), "fund give Fountain 50");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 20 && f.raised() == 50, "can't give more than your balance");

        // b uses the menu: pick the fund, +1g is capped to the 50c still needed, nothing is taken until Confirm.
        com.marketplace.fund.FundMenu.open(b);
        AbstractContainerMenu menu = b.containerMenu;
        h.assertTrue(menu instanceof com.marketplace.fund.FundMenu, "fund menu opened");
        click(menu, 0, b);
        click(menu, 21, b);
        h.assertTrue(Economy.balance(server, b.getUUID()) == 500, "amount buttons don't take money");
        click(menu, 31, b);
        h.assertTrue(Economy.balance(server, b.getUUID()) == 450 && f.raised() == 100 && f.isMet(),
                "confirm took only what was needed, balance " + Economy.balance(server, b.getUUID()));
        cmds.performPrefixedCommand(b.createCommandSourceStack(), "fund give Fountain 10");
        h.assertTrue(Economy.balance(server, b.getUUID()) == 450 && f.raised() == 100, "a met fund takes no more");

        cmds.performPrefixedCommand(a.createCommandSourceStack(), "fund run Fountain");
        h.assertTrue(!h.getLevel().getBlockState(target).is(Blocks.GOLD_BLOCK) && com.marketplace.fund.FundData.get(server).get("Fountain") != null,
                "players can't run the reward");
        cmds.performPrefixedCommand(console, "fund run Fountain");
        h.assertTrue(!h.getLevel().getBlockState(target).is(Blocks.GOLD_BLOCK) && com.marketplace.fund.FundData.get(server).get("Fountain") != null,
                "/fund run only shows the commands and a [Confirm] button");
        cmds.performPrefixedCommand(console, "fund run Fountain confirm");
        h.assertTrue(h.getLevel().getBlockState(target).is(Blocks.GOLD_BLOCK), "reward command placed the block");
        h.assertTrue(com.marketplace.fund.FundData.get(server).get("Fountain") == null, "fund closed after the reward");

        // Cancelling refunds exactly what each player put in.
        cmds.performPrefixedCommand(console, "fund create Bridge 5g");
        cmds.performPrefixedCommand(a.createCommandSourceStack(), "fund give Bridge 10");
        cmds.performPrefixedCommand(b.createCommandSourceStack(), "fund give Bridge 1g");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 10 && Economy.balance(server, b.getUUID()) == 350, "both chipped in");
        cmds.performPrefixedCommand(console, "fund run Bridge");
        cmds.performPrefixedCommand(console, "fund run Bridge confirm");
        h.assertTrue(com.marketplace.fund.FundData.get(server).get("Bridge") != null, "can't run before the goal is met, even confirmed");
        cmds.performPrefixedCommand(console, "fund cancel Bridge");
        h.assertTrue(com.marketplace.fund.FundData.get(server).get("Bridge") != null, "cancel asks for confirmation first");
        cmds.performPrefixedCommand(console, "fund cancel Bridge confirm");
        h.assertTrue(com.marketplace.fund.FundData.get(server).get("Bridge") == null, "cancelled");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 20 && Economy.balance(server, b.getUUID()) == 450, "everyone refunded");

        // In the menu, Run reward needs a second click, and says plainly when there are no reward commands.
        ServerPlayer admin = player(h, 0);
        server.getPlayerList().op(admin.nameAndId(), java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER),
                java.util.Optional.empty());
        try {
            cmds.performPrefixedCommand(console, "fund create Empty 1");
            cmds.performPrefixedCommand(a.createCommandSourceStack(), "fund give Empty 1");
            com.marketplace.fund.FundMenu.open(admin);
            AbstractContainerMenu fm = admin.containerMenu;
            click(fm, 0, admin);
            h.assertTrue(name(fm, 51).equals("Run reward"), "run button shown, got " + name(fm, 51));
            click(fm, 51, admin);
            h.assertTrue(com.marketplace.fund.FundData.get(server).get("Empty") != null, "first click doesn't run it");
            var lore = fm.getSlot(51).getItem().get(net.minecraft.core.component.DataComponents.LORE);
            h.assertTrue(name(fm, 51).equals("Click again to close the fund") && lore != null
                    && lore.lines().get(0).getString().contains("NO reward commands"), "confirmation says there are no reward commands");
            click(fm, 4, admin); // any other click disarms it
            click(fm, 51, admin);
            h.assertTrue(com.marketplace.fund.FundData.get(server).get("Empty") != null, "another click in between disarms it");
            click(fm, 51, admin);
            h.assertTrue(com.marketplace.fund.FundData.get(server).get("Empty") == null, "second click runs it");
        } finally {
            server.getPlayerList().deop(admin.nameAndId());
        }

        // What is saved loads back the same.
        com.marketplace.fund.Fund saved = new com.marketplace.fund.Fund("Saved", "desc", 300);
        saved.contributions.put(a.getUUID(), new com.marketplace.fund.Fund.Contribution(a.getUUID(), "A", 120));
        saved.rewards.add("say done");
        var tag = com.marketplace.fund.Fund.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, saved).getOrThrow();
        com.marketplace.fund.Fund loaded = com.marketplace.fund.Fund.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, tag).getOrThrow();
        h.assertTrue(loaded.name.equals("Saved") && loaded.goal == 300 && loaded.raised() == 120 && loaded.given(a.getUUID()) == 120
                && loaded.rewards.equals(List.of("say done")) && loaded.description.equals("desc"), "fund round-trips through NBT");
        h.succeed();
    }

    // ------------------------------------------------------------------ admin panel

    private static String name(AbstractContainerMenu menu, int slot) {
        return menu.getSlot(slot).getItem().getHoverName().getString();
    }

    private static void adminPanel(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        var console = server.createCommandSourceStack();
        var cmds = server.getCommands();
        ServerPlayer admin = player(h, 0);
        ServerPlayer pleb = player(h, 0);
        server.getPlayerList().op(admin.nameAndId(), java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER),
                java.util.Optional.empty());
        try {
            cmds.performPrefixedCommand(pleb.createCommandSourceStack(), "mpadmin");
            h.assertTrue(!(pleb.containerMenu instanceof com.marketplace.admin.AdminPanelMenu), "non-admins can't open the panel");

            cmds.performPrefixedCommand(admin.createCommandSourceStack(), "mpadmin");
            h.assertTrue(admin.containerMenu instanceof com.marketplace.admin.AdminPanelMenu, "admin panel opened");
            AbstractContainerMenu menu = admin.containerMenu;
            h.assertTrue(name(menu, 10).equals("Server shop") && name(menu, 28).equals("Economy"), "main page layout, got "
                    + name(menu, 10) + " / " + name(menu, 28));
            boolean plots = server.getCommands().getDispatcher().getRoot().getChild("plot") != null;
            h.assertTrue(name(menu, 32).equals("Funds") && name(menu, 33).equals("Plots") == plots,
                    "Plots category only when Marketplace Plots is installed (installed: " + plots + ")");

            click(menu, 28, admin);
            boolean ecoGive = false;
            for (int i = 0; i < 45; i++) if (name(menu, i).startsWith("/eco give")) ecoGive = true;
            h.assertTrue(ecoGive, "admins see /eco give in the Economy page");
            var plebEconomy = com.marketplace.admin.CommandCatalog.visible(server, pleb.createCommandSourceStack(),
                    com.marketplace.admin.CommandCatalog.CATEGORIES.get(0));
            h.assertTrue(plebEconomy.stream().noneMatch(e -> e.command().startsWith("eco")) && !plebEconomy.isEmpty(),
                    "players only see commands they can use");
            click(menu, 45, admin);
            h.assertTrue(name(menu, 28).equals("Economy"), "back to the main page");
            click(menu, 10, admin);
            h.assertTrue(admin.containerMenu instanceof com.marketplace.shop.ServerShopMenu, "panel button opened the server shop");

            BlockPos target = h.absolutePos(new BlockPos(1, 1, 1));
            cmds.performPrefixedCommand(console, "mpadmin action add gold /setblock " + target.getX() + " " + target.getY() + " "
                    + target.getZ() + " minecraft:gold_block");
            cmds.performPrefixedCommand(console, "mpadmin action add bad notarealcommand");
            var saved = com.marketplace.admin.AdminActions.get(server);
            h.assertTrue(saved.get("gold") != null && saved.get("bad") == null, "only valid commands are saved");

            com.marketplace.admin.AdminPanelMenu.open(admin);
            menu = admin.containerMenu;
            click(menu, 40, admin);
            h.assertTrue(name(menu, 0).equals("gold"), "quick action listed, got " + name(menu, 0));
            click(menu, 0, admin);
            h.assertTrue(!h.getLevel().getBlockState(target).is(Blocks.GOLD_BLOCK) && name(menu, 0).startsWith("Click again"),
                    "first click only arms it");
            click(menu, 0, admin);
            h.assertTrue(h.getLevel().getBlockState(target).is(Blocks.GOLD_BLOCK), "second click ran it");
            h.assertTrue(!(admin.containerMenu instanceof com.marketplace.admin.AdminPanelMenu), "panel closes so the result shows in chat");

            cmds.performPrefixedCommand(console, "mpadmin action remove gold");
            h.assertTrue(saved.get("gold") == null, "removed");
        } finally {
            server.getPlayerList().deop(admin.nameAndId());
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ coin acceptor

    private static void coinAcceptor(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos lamp = pos.relative(Direction.EAST);
        level.setBlockAndUpdate(pos, ModBlocks.COIN_ACCEPTOR.get().defaultBlockState());
        level.setBlockAndUpdate(lamp, Blocks.REDSTONE_LAMP.defaultBlockState());
        ServerPlayer owner = player(h, 0);
        ServerPlayer customer = player(h, 15);
        CoinAcceptorBlockEntity be = (CoinAcceptorBlockEntity) level.getBlockEntity(pos);
        be.setOwner(owner.getUUID(), "owner");
        be.setPrice(10);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);

        // Pay from balance.
        level.getBlockState(pos).useWithoutItem(level, customer, hit);
        h.assertTrue(level.getBlockState(pos).getValue(CoinAcceptorBlock.POWERED), "powered after paying");
        h.assertTrue(Economy.balance(server, customer.getUUID()) == 5 && Economy.balance(server, owner.getUUID()) == 10, "10c moved to owner");
        h.assertTrue(level.getBlockState(lamp).getValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT), "lamp lit by the pulse");

        h.runAfterDelay(be.pulseTicks() + 5, () -> {
            h.assertTrue(!level.getBlockState(pos).getValue(CoinAcceptorBlock.POWERED), "pulse ended");
            // Can't afford with balance alone.
            level.getBlockState(pos).useWithoutItem(level, customer, hit);
            h.assertTrue(!level.getBlockState(pos).getValue(CoinAcceptorBlock.POWERED), "no pulse without payment");
            // Pay with a gold coin in hand: 90c change comes back as coins.
            ItemStack gold = new ItemStack(ModItems.GOLD_COIN.get());
            customer.setItemInHand(InteractionHand.MAIN_HAND, gold);
            level.getBlockState(pos).useItemOn(gold, level, customer, InteractionHand.MAIN_HAND, hit);
            int coins = 0;
            for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) coins += (int) Coins.valueOf(customer.getInventory().getItem(i));
            h.assertTrue(coins == 90, "90c change, got " + coins);
            h.assertTrue(Economy.balance(server, owner.getUUID()) == 20 && be.earned() == 20, "owner earned 20c total");
            h.succeed();
        });
    }
}
