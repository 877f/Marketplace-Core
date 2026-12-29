package com.marketplace.test;

import com.marketplace.MarketplaceCore;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.sell.MarketData;
import com.marketplace.sell.SellPrices;
import com.marketplace.shop.Shop;
import com.marketplace.shop.ShopData;
import com.marketplace.shop.ShopManager;
import com.marketplace.shop.ShopTrade;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Game tests, run with {@code ./gradlew runGameTestServer}. They are inert in normal play:
 * NeoForge only runs tests for namespaces listed in {@code neoforge.enabledGameTestNamespaces}.
 */
public final class MarketplaceGameTests {
    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, MarketplaceCore.MODID);

    private static final List<String> NAMES = List.of("economy", "sell_prices", "shop_sign_creates_shop", "shop_trades",
            "shop_protection", "commands", "sell_menu");

    static {
        FUNCTIONS.register("commands", () -> MarketplaceGameTests::commands);
        FUNCTIONS.register("sell_menu", () -> MarketplaceGameTests::sellMenu);
        FUNCTIONS.register("economy", () -> MarketplaceGameTests::economy);
        FUNCTIONS.register("sell_prices", () -> MarketplaceGameTests::sellPrices);
        FUNCTIONS.register("shop_sign_creates_shop", () -> MarketplaceGameTests::shopSignCreatesShop);
        FUNCTIONS.register("shop_trades", () -> MarketplaceGameTests::shopTrades);
        FUNCTIONS.register("shop_protection", () -> MarketplaceGameTests::shopProtection);
    }

    private MarketplaceGameTests() {}

    public static void register(IEventBus modBus) {
        FUNCTIONS.register(modBus);
        FeatureGameTests.FUNCTIONS.register(modBus);
        MenuSafetyGameTests.FUNCTIONS.register(modBus);
        EconPlanGameTests.FUNCTIONS.register(modBus);
        SpawnGameTests.FUNCTIONS.register(modBus);
        CommandListGameTests.FUNCTIONS.register(modBus);
        modBus.addListener(MarketplaceGameTests::registerTests);
    }

    private static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> env = event.registerEnvironment(id("default"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        List<String> all = new java.util.ArrayList<>(NAMES);
        all.addAll(FeatureGameTests.TESTS.keySet());
        all.addAll(MenuSafetyGameTests.TESTS.keySet());
        all.addAll(EconPlanGameTests.TESTS.keySet());
        all.addAll(SpawnGameTests.TESTS.keySet());
        all.addAll(CommandListGameTests.TESTS.keySet());
        for (String name : all) {
            ResourceKey<Consumer<GameTestHelper>> fn = ResourceKey.create(Registries.TEST_FUNCTION, id(name));
            event.registerTest(id(name), new FunctionGameTestInstance(fn,
                    new TestData<>(env, Identifier.withDefaultNamespace("empty"), EconPlanGameTests.TIMEOUTS.getOrDefault(name, 200), 1, true)));
        }
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, path);
    }

    // ------------------------------------------------------------------ tests

    private static void economy(GameTestHelper h) {
        h.assertTrue(Money.parse("1g5s") == 150, "parse 1g5s");
        h.assertTrue(Money.parse("1g 2s 3c") == 123, "parse with spaces");
        h.assertTrue(Money.parse("42") == 42, "plain number is copper");
        h.assertTrue(Money.parse("abc") == -1 && Money.parse("5x") == -1 && Money.parse("") == -1, "invalid amounts rejected");
        h.assertTrue(Money.format(1234).equals("12g 3s 4c"), "format 1234 -> " + Money.format(1234));
        h.assertTrue(Money.format(0).equals("0c") && Money.format(10).equals("1s"), "format 0 and 10");

        MinecraftServer server = h.getLevel().getServer();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        h.assertTrue(Economy.deposit(server, a, 500, "test"), "deposit");
        h.assertTrue(!Economy.withdraw(server, a, 501, "test"), "can't overdraw");
        h.assertTrue(Economy.transfer(server, a, b, 200, "test"), "transfer");
        h.assertTrue(!Economy.transfer(server, a, b, 301, "test"), "can't transfer more than balance");
        h.assertTrue(Economy.balance(server, a) == 300 && Economy.balance(server, b) == 200, "balances after transfer");
        h.assertTrue(Economy.withdraw(server, b, 200, "test") && Economy.balance(server, b) == 0, "withdraw all");
        h.succeed();
    }

    private static void sellPrices(GameTestHelper h) {
        h.assertTrue(SellPrices.isSellable(new ItemStack(Items.DIAMOND)), "diamond sellable");
        h.assertTrue(!SellPrices.isSellable(new ItemStack(Items.DIRT)), "dirt not sellable");
        h.assertTrue(SellPrices.isSellable(new ItemStack(Items.MUSIC_DISC_CAT)), "music disc via tag");
        h.assertTrue(SellPrices.isSellable(new ItemStack(Items.CONCRETE.lime())), "lime concrete via tag");
        h.assertTrue(SellPrices.isSellable(new ItemStack(Items.TERRACOTTA)), "plain terracotta via tag");
        SellPrices.Entry raw = SellPrices.lookup(new ItemStack(Items.RAW_IRON));
        h.assertTrue(raw != null && raw.count() == 64 && raw.price() == 8, "raw iron is 8c per 64");

        MarketData market = MarketData.get(h.getLevel().getServer());
        SellPrices.Entry star = SellPrices.lookup(new ItemStack(Items.NETHER_STAR));
        long first = market.quote(star, 1);
        h.assertTrue(first == 1000, "first nether star pays 10g, got " + first);
        long paid = market.sell(star, 10);
        long after = market.quote(star, 1);
        h.assertTrue(paid < 10_000 && paid > 9_000, "10 stars pay a bit under 100g, got " + paid);
        h.assertTrue(after < first, "price dropped after selling (" + after + ")");
        long many = market.quote(star, 100_000);
        h.assertTrue(many >= (long) (100_000 * 1000 * 0.25) - 1000, "never below the 25% floor");
        h.succeed();
    }

    /** Builds a chest with a wall sign on its south face, both relative to the test origin. */
    private static BlockPos[] buildChestAndSign(GameTestHelper h) {
        BlockPos chest = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos sign = chest.relative(Direction.SOUTH);
        ServerLevel level = h.getLevel();
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(sign, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.SOUTH));
        return new BlockPos[] {chest, sign};
    }

    private static void writeSign(ServerLevel level, BlockPos pos, String firstLine) {
        SignBlockEntity sign = (SignBlockEntity) level.getBlockEntity(pos);
        Component[] lines = {Component.literal(firstLine), Component.empty(), Component.empty(), Component.empty()};
        sign.setText(new SignText(lines, lines, DyeColor.BLACK, false), true);
    }

    private static void shopSignCreatesShop(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos[] p = buildChestAndSign(h);
        ServerPlayer owner = h.makeMockServerPlayerInLevel();
        // What the game fires when a player places the sign...
        NeoForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(BlockSnapshot.create(level.dimension(), level, p[1]),
                Blocks.CHEST.defaultBlockState(), owner));
        // ...then the player types the trigger text.
        writeSign(level, p[1], "[shop]");
        h.succeedWhen(() -> {
            Shop s = ShopManager.shopForSign(level, p[1]);
            h.assertTrue(s != null, "shop created from sign");
            h.assertTrue(s.owner.equals(owner.getUUID()) && s.chestPos.equals(p[0]), "owner and chest recorded");
            SignBlockEntity sign = (SignBlockEntity) level.getBlockEntity(p[1]);
            h.assertTrue(sign.isWaxed(), "sign waxed so it can't be edited");
            h.assertTrue(sign.getText(true).getMessages(false)[2].getString().equals("Selling"), "sign shows mode");
        });
    }

    private static Shop makeShop(GameTestHelper h, BlockPos[] p, UUID owner) {
        Shop s = new Shop(h.getLevel().dimension(), p[1], p[0], owner, "owner", false, List.of());
        ShopData.get(h.getLevel().getServer()).add(s);
        ShopManager.invalidate(h.getLevel(), s);
        return s;
    }

    private static void shopTrades(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos[] p = buildChestAndSign(h);
        ServerPlayer owner = h.makeMockServerPlayerInLevel();
        ServerPlayer customer = h.makeMockServerPlayerInLevel();
        Shop s = makeShop(h, p, owner.getUUID());
        Shop.Listing l = s.listings.get(0);
        l.template = new ItemStack(Items.DIAMOND);
        l.quantity = 10;
        l.price = 25;
        Container chest = ShopManager.container(level, s);
        chest.setItem(0, new ItemStack(Items.DIAMOND, 15));

        // Selling shop: customer buys. (Mock players got the starting balance on login.)
        h.assertTrue(Economy.balance(server, customer.getUUID()) == com.marketplace.Config.STARTING_BALANCE.get(), "starting balance given on first login");
        Economy.set(server, customer.getUUID(), 0, "test");
        h.assertTrue(!ShopTrade.buy(customer, level, s, l).ok(), "can't buy with no money");
        Economy.set(server, customer.getUUID(), 100, "test");
        Economy.set(server, owner.getUUID(), 0, "test");
        h.assertTrue(ShopTrade.buy(customer, level, s, l).ok(), "buy succeeds");
        h.assertTrue(ShopTrade.count(chest, l) == 5, "10 diamonds left the chest");
        h.assertTrue(ShopTrade.countInInventory(customer.getInventory(), l) == 10, "customer got 10 diamonds");
        h.assertTrue(Economy.balance(server, customer.getUUID()) == 75 && Economy.balance(server, owner.getUUID()) == 25, "money moved");
        h.assertTrue(!ShopTrade.buy(customer, level, s, l).ok(), "out of stock with only 5 left");

        // Buying shop: customer sells.
        s.buying = true;
        Economy.set(server, owner.getUUID(), 20, "test");
        h.assertTrue(!ShopTrade.sell(customer, level, s, l).ok(), "owner can't afford 25c");
        Economy.set(server, owner.getUUID(), 30, "test");
        h.assertTrue(ShopTrade.sell(customer, level, s, l).ok(), "sell succeeds");
        h.assertTrue(ShopTrade.count(chest, l) == 15 && ShopTrade.countInInventory(customer.getInventory(), l) == 0, "items moved into chest");
        h.assertTrue(Economy.balance(server, owner.getUUID()) == 5 && Economy.balance(server, customer.getUUID()) == 100, "money moved back");
        h.assertTrue(!ShopTrade.buy(owner, level, s, l).ok(), "owner can't trade with own shop");
        h.succeed();
    }

    private static void shopProtection(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos[] p = buildChestAndSign(h);
        // Unprotected chest first: hoppers and pipes can see it.
        h.assertTrue(HopperBlockEntity.getContainerAt(level, p[0]) != null, "plain chest visible to hoppers");

        Shop s = makeShop(h, p, UUID.randomUUID());
        h.assertTrue(HopperBlockEntity.getContainerAt(level, p[0]) == null, "shop chest hidden from vanilla hoppers (mixin)");
        var handler = level.getCapability(Capabilities.Item.BLOCK, p[0], null);
        h.assertTrue(handler != null && handler.size() == 0, "shop chest gives pipes an empty inventory");

        // Extending to a double chest protects the new half too.
        // (A north-facing LEFT half connects to the east; setBlock doesn't auto-merge like player placement does.)
        BlockPos other = p[0].relative(Direction.EAST);
        level.setBlockAndUpdate(p[0], Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.TYPE,
                net.minecraft.world.level.block.state.properties.ChestType.LEFT));
        level.setBlockAndUpdate(other, Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.TYPE,
                net.minecraft.world.level.block.state.properties.ChestType.RIGHT));
        h.assertTrue(ShopManager.otherHalf(level.getBlockState(p[0]), p[0]).equals(other), "chests merged");
        h.assertTrue(ShopManager.shopForChest(level, other) == s, "other half of double chest belongs to the shop");
        h.assertTrue(HopperBlockEntity.getContainerAt(level, other) == null, "other half hidden from hoppers");

        // Explosions skip shop blocks.
        List<BlockPos> blast = new java.util.ArrayList<>(List.of(p[0], p[1], other, p[0].above()));
        blast.removeIf(pos -> ShopManager.isShopBlock(level, pos));
        h.assertTrue(blast.size() == 1, "only the non-shop block stays in the blast list");

        // Removing the sign dissolves the shop.
        level.removeBlock(p[1], false);
        h.assertTrue(ShopManager.shopForChest(level, p[0]) == null, "shop gone once its sign is gone");
        h.succeed();
    }

    private static void run(MinecraftServer server, net.minecraft.commands.CommandSourceStack src, String cmd) {
        server.getCommands().performPrefixedCommand(src, cmd);
    }

    private static int countCoins(ServerPlayer p) {
        int n = 0;
        for (int i = 0; i < net.minecraft.world.entity.player.Inventory.INVENTORY_SIZE; i++) {
            n += (int) com.marketplace.item.Coins.valueOf(p.getInventory().getItem(i));
        }
        return n;
    }

    private static void commands(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        ServerPlayer a = h.makeMockServerPlayerInLevel();
        ServerPlayer b = h.makeMockServerPlayerInLevel();
        var console = server.createCommandSourceStack();
        // Mock players all share one name, so admin commands target them by UUID through the API instead.
        Economy.set(server, a.getUUID(), 0, "test");
        Economy.set(server, b.getUUID(), 0, "test");

        // Non-op players must not be able to use /eco.
        h.assertTrue(!Economy.has(server, a.getUUID(), 1), "precondition");
        run(server, a.createCommandSourceStack(), "eco give " + a.getScoreboardName() + " 5g");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 0, "non-op /eco ignored");

        Economy.set(server, a.getUUID(), 1000, "test");
        run(server, a.createCommandSourceStack(), "withdraw 1g2s3c");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 877, "withdraw took 123c, balance " + Economy.balance(server, a.getUUID()));
        h.assertTrue(countCoins(a) == 123, "123c of coins in inventory, got " + countCoins(a));
        run(server, a.createCommandSourceStack(), "deposit");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 1000 && countCoins(a) == 0, "deposit returned all coins");
        run(server, a.createCommandSourceStack(), "withdraw 99999g");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 1000, "can't withdraw more than balance");
        // An offline player known only by name (every mock player is called "test-mock-player").
        UUID offline = UUID.randomUUID();
        com.marketplace.economy.EconomyData.get(server).setName(offline, "EcoTarget");
        run(server, console, "eco set EcoTarget 7s");
        h.assertTrue(Economy.balance(server, offline) == 70, "console /eco set on offline player, got " + Economy.balance(server, offline));
        run(server, console, "eco give ecotarget 3c");
        run(server, console, "eco take EcoTarget 1s");
        h.assertTrue(Economy.balance(server, offline) == 63, "give/take, got " + Economy.balance(server, offline));

        run(server, a.createCommandSourceStack(), "pay EcoTarget 2s");
        h.assertTrue(Economy.balance(server, offline) == 83 && Economy.balance(server, a.getUUID()) == 980, "pay to offline player");
        run(server, a.createCommandSourceStack(), "pay EcoTarget 99g");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 980, "can't pay more than balance");
        run(server, a.createCommandSourceStack(), "pay EcoTarget -5");
        h.assertTrue(Economy.balance(server, a.getUUID()) == 980, "negative amount rejected");
        run(server, a.createCommandSourceStack(), "baltop");
        run(server, a.createCommandSourceStack(), "bal EcoTarget");
        h.succeed();
    }

    private static void sellMenu(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        Economy.set(server, p.getUUID(), 0, "test");
        com.marketplace.sell.SellMenu.open(p);
        var menu = p.containerMenu;
        h.assertTrue(menu instanceof com.marketplace.sell.SellMenu, "/sell menu opened");

        h.assertTrue(!menu.getSlot(0).mayPlace(new ItemStack(Items.DIRT)), "dirt refused");
        menu.getSlot(0).set(new ItemStack(Items.DIAMOND, 3));
        menu.getSlot(1).set(new ItemStack(Items.RAW_IRON, 64));
        menu.getSlot(2).set(new ItemStack(Items.RAW_IRON, 10)); // leftover: not a full bundle of 64
        menu.broadcastChanges();
        ItemStack confirm = menu.getSlot(49).getItem();
        h.assertTrue(confirm.getHoverName().getString().contains("Confirm"), "confirm button present");

        // Locked buttons can't be picked up.
        menu.clicked(45 - 1 + 2, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, p); // slot 46: filler
        h.assertTrue(menu.getCarried().isEmpty(), "filler not picked up");

        long expected = MarketData.get(server).quote(SellPrices.lookup(new ItemStack(Items.DIAMOND)), 3)
                + MarketData.get(server).quote(SellPrices.lookup(new ItemStack(Items.RAW_IRON)), 1);
        menu.clicked(49, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, p);
        h.assertTrue(Economy.balance(server, p.getUUID()) == expected, "paid " + Economy.balance(server, p.getUUID()) + ", expected " + expected);

        int leftover = 0;
        for (int i = 0; i < 45; i++) leftover += menu.getSlot(i).getItem().getCount();
        h.assertTrue(leftover == 10, "only the 10 leftover raw iron remain, found " + leftover);

        p.closeContainer();
        int returned = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(Items.RAW_IRON)) returned += s.getCount();
        }
        h.assertTrue(returned == 10, "leftovers returned on close, got " + returned);
        h.succeed();
    }
}
