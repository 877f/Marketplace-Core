package com.marketplace.test;

import com.marketplace.MarketplaceCore;
import com.marketplace.auction.AuctionData;
import com.marketplace.auction.MailMenu;
import com.marketplace.block.CoinAcceptorBlock;
import com.marketplace.block.CoinAcceptorBlockEntity;
import com.marketplace.block.ModBlocks;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.fund.FundData;
import com.marketplace.fund.FundMenu;
import com.marketplace.home.HomeCommands;
import com.marketplace.item.CoinPouchItem;
import com.marketplace.item.Coins;
import com.marketplace.item.ModItems;
import com.marketplace.sell.MarketData;
import com.marketplace.sell.SellMenu;
import com.marketplace.sell.SellPrices;
import com.marketplace.shop.ServerCatalog;
import com.marketplace.shop.ServerShopMenu;
import com.marketplace.shop.Shop;
import com.marketplace.shop.ShopCustomerMenu;
import com.marketplace.shop.ShopData;
import com.marketplace.shop.ShopManager;
import com.marketplace.shop.ShopTrade;
import com.marketplace.trade.TradeManager;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * One test per row of the "Econ tests" section of Test_Plan.md (core rows; plots rows 32-37 live in
 * marketplace-plots). Players here are real named survival players that log in, out and back in
 * through the same code as a client, and record every chat line they are sent, so a test can
 * check what the player was told as well as what happened.
 */
final class EconPlanGameTests {
    static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, MarketplaceCore.MODID);

    static final Map<String, Consumer<GameTestHelper>> TESTS = new LinkedHashMap<>();
    /** Tests that need longer than the default 200 ticks. */
    static final Map<String, Integer> TIMEOUTS = Map.of("econ_23_home_confirm_expires", 1_000_000, "econ_08_coin_pouch", 400,
            "econ_15_shop_chest_protected", 400, "econ_21_coin_acceptor_door", 400);

    static {
        TESTS.put("econ_03_eco_set_and_bal", EconPlanGameTests::ecoSetAndBal);
        TESTS.put("econ_04_pay", EconPlanGameTests::pay);
        TESTS.put("econ_05_pay_refused", EconPlanGameTests::payRefused);
        TESTS.put("econ_06_withdraw_deposit", EconPlanGameTests::withdrawDeposit);
        TESTS.put("econ_07_withdraw_full_inventory", EconPlanGameTests::withdrawFullInventory);
        TESTS.put("econ_08_coin_pouch", EconPlanGameTests::coinPouch);
        TESTS.put("econ_09_sell_raw_iron", EconPlanGameTests::sellRawIron);
        TESTS.put("econ_10_sell_escape", EconPlanGameTests::sellEscape);
        TESTS.put("econ_11_sell_crash_rejoin", EconPlanGameTests::sellCrashRejoin);
        TESTS.put("econ_12_sell_killed_by_player", EconPlanGameTests::sellKilledByPlayer);
        TESTS.put("econ_13_server_shop", EconPlanGameTests::serverShop);
        TESTS.put("econ_14_shop_owner_offline", EconPlanGameTests::shopOwnerOffline);
        TESTS.put("econ_15_shop_chest_protected", EconPlanGameTests::shopChestProtected);
        TESTS.put("econ_16_shop_refusals", EconPlanGameTests::shopRefusals);
        TESTS.put("econ_17_auction_fees", EconPlanGameTests::auctionFees);
        TESTS.put("econ_18_trade_ready_reset", EconPlanGameTests::tradeReadyReset);
        TESTS.put("econ_19_trade_crash", EconPlanGameTests::tradeCrash);
        TESTS.put("econ_20_mail_full_inventory", EconPlanGameTests::mailFullInventory);
        TESTS.put("econ_21_coin_acceptor_door", EconPlanGameTests::coinAcceptorDoor);
        TESTS.put("econ_22_home_double_confirm", EconPlanGameTests::homeDoubleConfirm);
        TESTS.put("econ_23_home_confirm_expires", EconPlanGameTests::homeConfirmExpires);
        TESTS.put("econ_24_home_too_poor", EconPlanGameTests::homeTooPoor);
        TESTS.put("econ_25_home_across_dimensions", EconPlanGameTests::homeAcrossDimensions);
        TESTS.put("econ_27_fund_cap", EconPlanGameTests::fundCap);
        TESTS.put("econ_28_fund_menu_reward", EconPlanGameTests::fundMenuReward);
        TESTS.put("econ_29_fund_no_rewards_chat", EconPlanGameTests::fundNoRewardsChat);
        TESTS.put("econ_30_fund_cancel_offline", EconPlanGameTests::fundCancelOffline);
        TESTS.put("econ_31_non_op_refused", EconPlanGameTests::nonOpRefused);
        TESTS.forEach((name, fn) -> FUNCTIONS.register(name, () -> fn));
    }

    private EconPlanGameTests() {}

    // ------------------------------------------------------------------ players

    private static final AtomicInteger IDS = new AtomicInteger();

    /** A player that keeps every chat line it is sent. */
    static final class TestPlayer extends ServerPlayer {
        final List<Component> chat = new ArrayList<>();

        TestPlayer(MinecraftServer server, ServerLevel level, GameProfile profile, ClientInformation info) {
            super(server, level, profile, info);
        }

        @Override
        public void sendSystemMessage(Component message, boolean overlay) {
            chat.add(message);
            super.sendSystemMessage(message, overlay);
        }

        String text() {
            StringBuilder sb = new StringBuilder();
            for (Component c : chat) sb.append(c.getString()).append('\n');
            return sb.toString();
        }

        /** Every "run this command" button in the chat, in order. */
        List<String> buttons() {
            List<String> out = new ArrayList<>();
            for (Component c : chat) collectButtons(c, out);
            return out;
        }

        private static void collectButtons(Component c, List<String> out) {
            if (c.getStyle().getClickEvent() instanceof ClickEvent.RunCommand rc) out.add(rc.command());
            for (Component s : c.getSiblings()) collectButtons(s, out);
        }
    }

    /** A new survival player, standing in this test's area, with 500g. */
    private static TestPlayer join(GameTestHelper h, String prefix) {
        TestPlayer p = login(h, UUID.randomUUID(), "E" + prefix + IDS.incrementAndGet()); // "E": unique next to other mods' test players
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL); // the test server defaults to creative; players are survival
        Vec3 here = h.absoluteVec(new Vec3(1.5, 2, 1.5));
        p.teleportTo(h.getLevel(), here.x, here.y, here.z, Set.of(), 0, 0, true);
        Economy.set(h.getLevel().getServer(), p.getUUID(), 50_000, "test");
        return p;
    }

    /** Logs a player in the way the server does for a real client: saved data loaded, then placed. */
    private static TestPlayer login(GameTestHelper h, UUID id, String name) {
        MinecraftServer server = h.getLevel().getServer();
        GameProfile profile = new GameProfile(id, name);
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        TestPlayer p = new TestPlayer(server, h.getLevel(), profile, cookie.clientInformation());
        try (ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(p.problemPath(), com.mojang.logging.LogUtils.getLogger())) {
            server.getPlayerList().loadPlayerData(p.nameAndId())
                    .map(tag -> TagValueInput.create(reporter, server.registryAccess(), tag))
                    .ifPresent(p::load);
        }
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, p, cookie);
        p.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket()); // the client says it has loaded
        return p;
    }

    /** The connection drops, as when the game is killed from Task Manager. */
    private static void crash(ServerPlayer p) {
        p.connection.onDisconnect(new DisconnectionDetails(Component.literal("Timed out")));
    }

    private static TestPlayer rejoin(GameTestHelper h, ServerPlayer old) {
        return login(h, old.getUUID(), old.getScoreboardName());
    }

    private static void op(ServerPlayer p) {
        p.level().getServer().getPlayerList().op(p.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
    }

    private static void deop(ServerPlayer p) {
        p.level().getServer().getPlayerList().deop(p.nameAndId());
    }

    // ------------------------------------------------------------------ helpers

    private static void run(CommandSourceStack src, String command) {
        src.getServer().getCommands().performPrefixedCommand(src, command);
    }

    private static void run(ServerPlayer p, String command) {
        run(p.createCommandSourceStack(), command);
    }

    private static CommandSourceStack console(GameTestHelper h) {
        return h.getLevel().getServer().createCommandSourceStack();
    }

    private static long bal(GameTestHelper h, ServerPlayer p) {
        return Economy.balance(h.getLevel().getServer(), p.getUUID());
    }

    private static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    private static long coins(ServerPlayer p) {
        long n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) n += Coins.valueOf(p.getInventory().getItem(i));
        return n;
    }

    private static int onGround(GameTestHelper h, Vec3 at, Item item) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(2.5)).stream()
                .filter(e -> e.isAlive() && e.getItem().is(item)).mapToInt(e -> e.getItem().getCount()).sum();
    }

    private static long coinsOnGround(GameTestHelper h, Vec3 at) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(2.5)).stream()
                .filter(Entity::isAlive).mapToLong(e -> Coins.valueOf(e.getItem())).sum();
    }

    private static int mailed(GameTestHelper h, UUID id, Item item) {
        return AuctionData.get(h.getLevel().getServer()).mail(id).stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static void fill(ServerPlayer p) {
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) p.getInventory().setItem(i, new ItemStack(Items.COBBLESTONE, 64));
    }

    private static int playerSlot(AbstractContainerMenu menu, ServerPlayer p, Item item) {
        for (int i = 0; i < menu.slots.size(); i++) {
            if (menu.slots.get(i).container == p.getInventory() && menu.slots.get(i).getItem().is(item)) return i;
        }
        throw new IllegalStateException("no " + item + " in the player's inventory");
    }

    private static void shiftClick(AbstractContainerMenu menu, ServerPlayer p, Item item) {
        menu.clicked(playerSlot(menu, p, item), 0, ContainerInput.QUICK_MOVE, p);
    }

    private static void click(AbstractContainerMenu menu, ServerPlayer p, int slot) {
        menu.clicked(slot, 0, ContainerInput.PICKUP, p);
    }

    private static String name(AbstractContainerMenu menu, int slot) {
        return menu.getSlot(slot).getItem().getHoverName().getString();
    }

    /** Esc in the client: it closes the screen and tells the server. */
    private static void escape(ServerPlayer p) {
        p.connection.handleContainerClose(new ServerboundContainerClosePacket(p.containerMenu.containerId));
    }

    private static String button(GameTestHelper h, TestPlayer p, String startsWith) {
        List<String> b = p.buttons();
        for (int i = b.size() - 1; i >= 0; i--) if (b.get(i).startsWith(startsWith)) return b.get(i);
        h.fail(Component.literal("no button starting with " + startsWith + " in chat: " + p.text()));
        return null;
    }

    /** A chest with a wall sign on its south face at a spot relative to the test origin, made into A's shop. */
    private static Shop shop(GameTestHelper h, BlockPos rel, ServerPlayer owner, int stock) {
        ServerLevel level = h.getLevel();
        BlockPos chest = h.absolutePos(rel);
        BlockPos sign = chest.relative(Direction.SOUTH);
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(sign, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.SOUTH));
        Shop s = new Shop(level.dimension(), sign, chest, owner.getUUID(), owner.getScoreboardName(), false, List.of());
        ShopData.get(level.getServer()).add(s);
        ShopManager.invalidate(level, s);
        Shop.Listing l = s.listings.get(0);
        l.template = new ItemStack(Items.DIAMOND);
        l.quantity = 10;
        l.price = 25;
        if (stock > 0) ShopManager.container(level, s).setItem(0, new ItemStack(Items.DIAMOND, stock));
        return s;
    }

    private static void removeShop(GameTestHelper h, Shop s) {
        ShopData.get(h.getLevel().getServer()).remove(s);
        ShopManager.invalidate(h.getLevel(), s);
    }

    // ------------------------------------------------------------------ 1 Setup

    /** 3: /eco set for A and B, 500g each. Both run /bal and see 500g. */
    private static void ecoSetAndBal(GameTestHelper h) {
        TestPlayer a = join(h, "A"), b = join(h, "B");
        Economy.set(h.getLevel().getServer(), a.getUUID(), 0, "test");
        Economy.set(h.getLevel().getServer(), b.getUUID(), 0, "test");
        run(console(h), "eco set " + a.getScoreboardName() + " 500g");
        run(console(h), "eco set " + b.getScoreboardName() + " 500g");
        run(a, "bal");
        run(b, "bal");
        h.assertTrue(bal(h, a) == 50_000 && bal(h, b) == 50_000, "both balances are 500g");
        h.assertTrue(a.text().contains("Balance: 500g") && b.text().contains("Balance: 500g"),
                "both see 500g in /bal: A saw [" + a.text() + "], B saw [" + b.text() + "]");
        h.succeed();
    }

    // ------------------------------------------------------------------ 2 Money

    /** 4: A runs /pay B 1g5s. A loses 1g 5s and B gains 1g 5s. */
    private static void pay(GameTestHelper h) {
        TestPlayer a = join(h, "A"), b = join(h, "B");
        run(a, "pay " + b.getScoreboardName() + " 1g5s");
        h.assertTrue(bal(h, a) == 50_000 - 150 && bal(h, b) == 50_000 + 150, "A lost and B gained 1g 5s (150c): A " + bal(h, a) + ", B " + bal(h, b));
        h.assertTrue(b.text().contains("sent you 1g 5s"), "B was told: " + b.text());
        h.succeed();
    }

    /** 5: /pay to yourself, /pay 0, /pay more than you have. All refused, no balance changes. */
    private static void payRefused(GameTestHelper h) {
        TestPlayer a = join(h, "A"), b = join(h, "B");
        run(a, "pay " + a.getScoreboardName() + " 1g");
        h.assertTrue(a.text().contains("can't pay yourself"), "yourself refused: " + a.text());
        run(a, "pay " + b.getScoreboardName() + " 0");
        h.assertTrue(a.text().contains("Invalid amount"), "0 refused: " + a.text());
        run(a, "pay " + b.getScoreboardName() + " 501g");
        h.assertTrue(a.text().contains("You don't have 501g"), "too much refused: " + a.text());
        h.assertTrue(bal(h, a) == 50_000 && bal(h, b) == 50_000, "no balance changed: A " + bal(h, a) + ", B " + bal(h, b));
        h.succeed();
    }

    /** 6: /withdraw 3g4s7c, then /deposit. Balance ends where it started. */
    private static void withdrawDeposit(GameTestHelper h) {
        TestPlayer a = join(h, "A");
        run(a, "withdraw 3g4s7c");
        h.assertTrue(bal(h, a) == 50_000 - 347 && coins(a) == 347, "withdrew 347c as coins: balance " + bal(h, a) + ", coins " + coins(a));
        run(a, "deposit");
        h.assertTrue(bal(h, a) == 50_000 && coins(a) == 0, "back to 500g with no coins: balance " + bal(h, a) + ", coins " + coins(a));
        h.succeed();
    }

    /** 7: Fill your inventory, then /withdraw 5g. Refused, no money lost. */
    private static void withdrawFullInventory(GameTestHelper h) {
        TestPlayer a = join(h, "A");
        fill(a);
        Vec3 at = a.position();
        run(a, "withdraw 5g");
        h.assertTrue(a.text().contains("Not enough empty inventory slots"), "refused with a reason: " + a.text());
        h.assertTrue(bal(h, a) == 50_000 && coins(a) == 0 && coinsOnGround(h, at) == 0,
                "no money lost or dropped: balance " + bal(h, a) + ", coins " + coins(a) + ", on the ground " + coinsOnGround(h, at));
        h.succeed();
    }

    /** 8: Coins in a Coin Pouch, dropped, B picks it up and /deposit. B gets exactly the pouch's amount. */
    private static void coinPouch(GameTestHelper h) {
        TestPlayer a = join(h, "A"), b = join(h, "B");
        run(a, "withdraw 3g4s7c");
        a.getInventory().setSelectedSlot(8);
        a.getInventory().setItem(8, new ItemStack(ModItems.COIN_POUCH.get()));
        a.getMainHandItem().use(h.getLevel(), a, InteractionHand.MAIN_HAND); // right-click: stores loose coins
        long inPouch = CoinPouchItem.getCoins(a.getMainHandItem());
        h.assertTrue(inPouch == 347 && coins(a) == 347, "pouch holds the 347c, got " + inPouch);
        a.drop(true); // Q with the pouch selected
        h.assertTrue(a.getMainHandItem().isEmpty(), "pouch dropped");
        Vec3 at = a.position();
        h.runAfterDelay(45, () -> { // past the pickup delay
            ItemEntity pouch = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(16)).stream()
                    .filter(e -> e.getItem().is(ModItems.COIN_POUCH.get())).findFirst().orElse(null);
            h.assertTrue(pouch != null, "pouch on the ground");
            b.teleportTo(h.getLevel(), pouch.getX(), pouch.getY(), pouch.getZ(), Set.of(), 0, 0, true);
            pouch.playerTouch(b);
            h.assertTrue(count(b, ModItems.COIN_POUCH.get()) == 1, "B picked it up");
            run(b, "deposit");
            h.assertTrue(bal(h, b) == 50_000 + 347, "B got exactly 347c, balance " + bal(h, b));
            h.assertTrue(bal(h, a) == 50_000 - 347 && coins(b) == 0, "no coins left anywhere");
            h.succeed();
        });
    }

    /** 9: /sell a stack of raw iron; dirt, a saddle and a name tag are refused. Iron pays about 8c. */
    private static void sellRawIron(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TestPlayer a = join(h, "A");
        Economy.set(server, a.getUUID(), 0, "test");
        a.getInventory().add(new ItemStack(Items.RAW_IRON, 64));
        a.getInventory().add(new ItemStack(Items.DIRT, 10));
        a.getInventory().add(new ItemStack(Items.SADDLE));
        a.getInventory().add(new ItemStack(Items.NAME_TAG));
        SellMenu.open(a);
        AbstractContainerMenu m = a.containerMenu;
        for (Item refused : List.of(Items.DIRT, Items.SADDLE, Items.NAME_TAG)) {
            shiftClick(m, a, refused);
            click(m, a, playerSlot(m, a, refused)); // pick it up...
            click(m, a, 10); // ...and try to drop it into the sell area
            h.assertTrue(!m.getSlot(10).hasItem() && m.getCarried().is(refused), refused + " was refused");
            click(m, a, findEmpty(m, a)); // put it back
        }
        shiftClick(m, a, Items.RAW_IRON);
        h.assertTrue(m.getSlot(0).getItem().is(Items.RAW_IRON) && m.getSlot(0).getItem().getCount() == 64, "raw iron accepted");
        long quote = MarketData.get(server).quote(SellPrices.lookup(new ItemStack(Items.RAW_IRON)), 1);
        click(m, a, 49); // Confirm
        long paid = bal(h, a);
        h.assertTrue(SellPrices.lookup(new ItemStack(Items.RAW_IRON)).price() == 8, "raw iron's price is 8c per 64");
        h.assertTrue(paid == quote && paid >= 6 && paid <= 8, "a stack paid about 8c: " + paid + "c (quote " + quote + "c)");
        h.assertTrue(count(a, Items.DIRT) == 10 && count(a, Items.SADDLE) == 1 && count(a, Items.NAME_TAG) == 1, "refused items kept");
        h.succeed();
    }

    private static int findEmpty(AbstractContainerMenu m, ServerPlayer p) {
        for (int i = 0; i < m.slots.size(); i++) if (m.slots.get(i).container == p.getInventory() && !m.slots.get(i).hasItem()) return i;
        return 0;
    }

    /** 10: Put items in /sell, then press Esc. Everything comes back. */
    private static void sellEscape(GameTestHelper h) {
        TestPlayer a = join(h, "A");
        a.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        a.getInventory().add(new ItemStack(Items.RAW_IRON, 64));
        a.getInventory().add(new ItemStack(Items.RAW_IRON, 10));
        SellMenu.open(a);
        AbstractContainerMenu m = a.containerMenu;
        shiftClick(m, a, Items.DIAMOND);
        shiftClick(m, a, Items.RAW_IRON);
        shiftClick(m, a, Items.RAW_IRON);
        h.assertTrue(count(a, Items.DIAMOND) == 0 && count(a, Items.RAW_IRON) == 0, "all in the sell area");
        escape(a);
        h.assertTrue(a.containerMenu == a.inventoryMenu, "closed");
        h.assertTrue(count(a, Items.DIAMOND) == 5 && count(a, Items.RAW_IRON) == 74 && bal(h, a) == 50_000,
                "everything came back, nothing sold: " + count(a, Items.DIAMOND) + " diamonds, " + count(a, Items.RAW_IRON) + " raw iron");
        h.succeed();
    }

    /** 11: 10 diamonds in /sell, the game is killed, rejoin. You still have them. */
    private static void sellCrashRejoin(GameTestHelper h) {
        TestPlayer a = join(h, "A");
        a.getInventory().add(new ItemStack(Items.DIAMOND, 10));
        SellMenu.open(a);
        shiftClick(a.containerMenu, a, Items.DIAMOND);
        Vec3 at = a.position();
        crash(a);
        TestPlayer back = rejoin(h, a);
        h.assertTrue(count(back, Items.DIAMOND) == 10, "rejoined with " + count(back, Items.DIAMOND) + " diamonds, "
                + onGround(h, at, Items.DIAMOND) + " on the ground, " + mailed(h, a.getUUID(), Items.DIAMOND) + " mailed");
        h.assertTrue(onGround(h, at, Items.DIAMOND) == 0 && mailed(h, a.getUUID(), Items.DIAMOND) == 0, "not doubled");
        h.succeed();
    }

    /** 12: 10 diamonds in /sell, B kills you. They drop where you died, with the rest of your items. */
    private static void sellKilledByPlayer(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TestPlayer a = join(h, "A"), b = join(h, "B");
        boolean keep = h.getLevel().getGameRules().get(net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY);
        h.getLevel().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY, false, server);
        try {
            a.getInventory().add(new ItemStack(Items.DIAMOND, 10));
            a.getInventory().add(new ItemStack(Items.APPLE, 4));
            SellMenu.open(a);
            shiftClick(a.containerMenu, a, Items.DIAMOND);
            Vec3 at = a.position();
            var src = b.damageSources().playerAttack(b);
            a.hurtServer(h.getLevel(), src, 10_000f);
            h.assertTrue(a.isDeadOrDying(), "B killed A (pvp " + h.getLevel().isPvpAllowed() + ", invulnerable " + a.isInvulnerableTo(h.getLevel(), src)
                    + ", health " + a.getHealth() + ", mode " + a.gameMode() + ")");
            escape(a); // the death screen closes the menu
            ServerPlayer back = server.getPlayerList().respawn(a, false, Entity.RemovalReason.KILLED);
            int diamonds = onGround(h, at, Items.DIAMOND), apples = onGround(h, at, Items.APPLE);
            h.assertTrue(apples == 4 && diamonds == 10, "dropped where A died: " + diamonds + " diamonds, " + apples + " apples");
            h.assertTrue(count(back, Items.DIAMOND) == 0 && count(b, Items.DIAMOND) == 0, "not doubled");
        } finally {
            h.getLevel().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY, keep, server);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ 3 Shops

    /** 13: Buy one thing from each /shop category. Right price, right items. Elytra is not listed. */
    private static void serverShop(GameTestHelper h) {
        TestPlayer a = join(h, "A");
        List<ServerCatalog.Category> cats = ServerCatalog.categories();
        h.assertTrue(!cats.isEmpty(), "there are categories");
        for (ServerCatalog.Category c : cats) {
            h.assertTrue(c.entries().stream().noneMatch(e -> e.item() == Items.ELYTRA), "no elytra in " + c.name());
        }
        ServerShopMenu.open(a);
        AbstractContainerMenu m = a.containerMenu;
        for (int i = 0; i < cats.size(); i++) {
            ServerCatalog.Entry e = cats.get(i).entries().get(0);
            long before = bal(h, a);
            int had = count(a, e.item());
            click(m, a, i); // open the category
            h.assertTrue(name(m, 0).equals(new ItemStack(e.item()).getHoverName().getString()), "category " + cats.get(i).name() + " shows its items");
            click(m, a, 0); // buy the first item
            h.assertTrue(bal(h, a) == before - e.price(), cats.get(i).name() + ": charged " + (before - bal(h, a)) + "c, price " + e.price());
            h.assertTrue(count(a, e.item()) - had == e.count(), cats.get(i).name() + ": got " + (count(a, e.item()) - had) + " of " + e.count());
            click(m, a, 45); // back
        }
        a.closeContainer();
        h.succeed();
    }

    /** 14: A's [Shop] chest; B buys while A is offline. A is paid and gets a message at next login. */
    private static void shopOwnerOffline(GameTestHelper h) {
        TestPlayer a = join(h, "A"), b = join(h, "B");
        Shop s = shop(h, new BlockPos(1, 1, 1), a, 15);
        try {
            crash(a);
            h.assertTrue(h.getLevel().getServer().getPlayerList().getPlayer(a.getUUID()) == null, "A is offline");
            ShopCustomerMenu.open(b, h.getLevel(), s);
            click(b.containerMenu, b, 11); // the first listing
            h.assertTrue(count(b, Items.DIAMOND) == 10 && bal(h, b) == 50_000 - 25, "B bought 10 diamonds for 25c");
            h.assertTrue(Economy.balance(h.getLevel().getServer(), a.getUUID()) == 50_000 + 25, "offline A was paid 25c");
            TestPlayer back = rejoin(h, a);
            h.assertTrue(back.text().contains("While you were away") && back.text().contains(b.getScoreboardName() + " bought"),
                    "A told at next login: " + back.text());
        } finally {
            removeShop(h, s);
        }
        h.succeed();
    }

    /** 15: B tries to open, break, hopper and TNT A's shop chest. All blocked. */
    private static void shopChestProtected(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestPlayer a = join(h, "A"), b = join(h, "B");
        // High above the test so the TNT can't reach the tests next door.
        BlockPos rel = new BlockPos(1, 40, 1);
        BlockPos chestPos = h.absolutePos(rel);
        level.setBlockAndUpdate(chestPos.below(2), Blocks.STONE.defaultBlockState());
        Shop s = shop(h, rel, a, 15);
        Container chest = ShopManager.container(level, s);
        b.teleportTo(level, chestPos.getX() + 0.5, chestPos.getY(), chestPos.getZ() + 2.5, Set.of(), 0, 0, true);

        // Open.
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(chestPos), Direction.SOUTH, chestPos, false);
        b.gameMode.useItemOn(b, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
        h.assertTrue(!(b.containerMenu instanceof ChestMenu), "B couldn't open the chest");
        // Break.
        boolean broke = b.gameMode.destroyBlock(chestPos);
        h.assertTrue(!broke && level.getBlockState(chestPos).is(Blocks.CHEST), "B couldn't break the chest");
        // Hopper underneath.
        level.setBlockAndUpdate(chestPos.below(), Blocks.HOPPER.defaultBlockState());
        h.runAfterDelay(40, () -> {
            var hopper = (net.minecraft.world.level.block.entity.HopperBlockEntity) level.getBlockEntity(chestPos.below());
            h.assertTrue(hopper.isEmpty() && ShopTrade.count(chest, s.listings.get(0)) == 15, "the hopper took nothing");
            // TNT next to it.
            PrimedTnt tnt = new PrimedTnt(level, chestPos.getX() + 1.5, chestPos.getY(), chestPos.getZ() + 0.5, b);
            tnt.setFuse(1);
            level.addFreshEntity(tnt);
        });
        h.runAfterDelay(50, () -> {
            h.assertTrue(level.getBlockState(chestPos).is(Blocks.CHEST) && level.getBlockState(s.signPos).getBlock() instanceof WallSignBlock,
                    "chest and sign survived the TNT");
            h.assertTrue(ShopManager.shopForChest(level, chestPos) == s && ShopTrade.count(ShopManager.container(level, s), s.listings.get(0)) == 15,
                    "the shop and its 15 diamonds are still there");
            removeShop(h, s);
            h.succeed();
        });
    }

    /** 16: B buys from an empty shop, then with too little money. Refused with a clear message, no money taken. */
    private static void shopRefusals(GameTestHelper h) {
        TestPlayer a = join(h, "A"), b = join(h, "B");
        Shop s = shop(h, new BlockPos(1, 1, 1), a, 0);
        try {
            ShopCustomerMenu.open(b, h.getLevel(), s);
            click(b.containerMenu, b, 11);
            h.assertTrue(b.text().contains("out of stock"), "empty shop: " + b.text());
            h.assertTrue(bal(h, b) == 50_000 && bal(h, a) == 50_000, "no money moved");
            ShopManager.container(h.getLevel(), s).setItem(0, new ItemStack(Items.DIAMOND, 15));
            Economy.set(h.getLevel().getServer(), b.getUUID(), 10, "test");
            click(b.containerMenu, b, 11);
            h.assertTrue(b.text().contains("can't afford that (2s 5c)"), "too little money: " + b.text() + " [menu " + b.containerMenu.getClass().getSimpleName() + "]");
            h.assertTrue(bal(h, b) == 10 && bal(h, a) == 50_000 && count(b, Items.DIAMOND) == 0, "no money or items moved");
        } finally {
            removeShop(h, s);
        }
        h.succeed();
    }

    /** 17: A runs /ah sell 1g, B buys it. A pays a 2c fee, B pays 1g, A receives 95c. */
    private static void auctionFees(GameTestHelper h) {
        TestPlayer a = join(h, "A"), b = join(h, "B");
        a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NAUTILUS_SHELL));
        run(a, "ah sell 1g");
        h.assertTrue(bal(h, a) == 50_000 - 2, "A paid a 2c fee, balance " + bal(h, a));
        run(b, "ah");
        AbstractContainerMenu m = b.containerMenu;
        int slot = -1;
        for (int i = 0; i < 45; i++) if (m.getSlot(i).getItem().is(Items.NAUTILUS_SHELL)) slot = i;
        h.assertTrue(slot >= 0, "B sees the listing in /ah");
        click(m, b, slot);
        click(m, b, 20); // Confirm
        h.assertTrue(bal(h, b) == 50_000 - 100 && count(b, Items.NAUTILUS_SHELL) == 1, "B paid 1g and got it");
        h.assertTrue(bal(h, a) == 50_000 - 2 + 95, "A received 95c, balance " + bal(h, a));
        h.succeed();
    }

    /** 18: In /trade, both click Ready, then A swaps an item. Ready turns off for both. */
    private static void tradeReadyReset(GameTestHelper h) {
        TestPlayer a = join(h, "A"), b = join(h, "B");
        a.getInventory().add(new ItemStack(Items.DIAMOND, 3));
        a.getInventory().add(new ItemStack(Items.EMERALD, 3));
        TradeManager.request(a, b);
        h.assertTrue(TradeManager.accept(b) == null, "trade open");
        AbstractContainerMenu ma = a.containerMenu, mb = b.containerMenu;
        shiftClick(ma, a, Items.DIAMOND);
        h.runAfterDelay(2, () -> {
            click(ma, a, 45);
            click(mb, b, 45);
        });
        h.runAfterDelay(4, () -> {
            ma.broadcastChanges();
            h.assertTrue(name(ma, 45).startsWith("You are READY") && name(ma, 53).startsWith("They are READY"), "both ready");
            ma.clicked(0, 0, ContainerInput.QUICK_MOVE, a); // take the diamonds back...
            shiftClick(ma, a, Items.EMERALD); // ...and offer emeralds instead
        });
        h.runAfterDelay(6, () -> {
            ma.broadcastChanges();
            mb.broadcastChanges();
            h.assertTrue(name(ma, 45).equals("Click when ready") && name(ma, 53).equals("They are not ready"), "A's window: not ready");
            h.assertTrue(name(mb, 45).equals("Click when ready") && name(mb, 53).equals("They are not ready"), "B's window: not ready");
            h.assertTrue(a.text().contains("Both players must click Ready again") && b.text().contains("Both players must click Ready again"),
                    "both were told");
            h.assertTrue(TradeManager.isTrading(a.getUUID()), "the trade is still open");
            a.closeContainer();
            h.succeed();
        });
    }

    /** 19: Items on both sides of /trade; B's game is killed. Both keep their own items. Nothing lost or doubled. */
    private static void tradeCrash(GameTestHelper h) {
        TestPlayer a = join(h, "A"), b = join(h, "B");
        a.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        b.getInventory().add(new ItemStack(Items.EMERALD, 4));
        TradeManager.request(a, b);
        h.assertTrue(TradeManager.accept(b) == null, "trade open");
        shiftClick(a.containerMenu, a, Items.DIAMOND);
        shiftClick(b.containerMenu, b, Items.EMERALD);
        b.containerMenu.clicked(38, 1, ContainerInput.PICKUP, b); // B offers 1s too
        Vec3 at = a.position();
        crash(b);
        h.assertTrue(!TradeManager.isTrading(a.getUUID()) && a.containerMenu == a.inventoryMenu, "A's window closed");
        TestPlayer back = rejoin(h, b);
        h.assertTrue(count(a, Items.DIAMOND) == 5 && count(a, Items.EMERALD) == 0, "A has their own 5 diamonds and nothing of B's");
        h.assertTrue(count(back, Items.EMERALD) == 4 && count(back, Items.DIAMOND) == 0, "B rejoined with their own 4 emeralds and nothing of A's");
        h.assertTrue(onGround(h, at, Items.DIAMOND) + onGround(h, at, Items.EMERALD) == 0
                && mailed(h, b.getUUID(), Items.EMERALD) == 0, "nothing on the ground or in mail");
        h.assertTrue(bal(h, a) == 50_000 && bal(h, back) == 50_000, "no money moved");
        h.succeed();
    }

    /** 20: Take everything from /mail with a full inventory. Items stay in mail or drop. Nothing vanishes. */
    private static void mailFullInventory(GameTestHelper h) {
        TestPlayer a = join(h, "A");
        AuctionData data = AuctionData.get(h.getLevel().getServer());
        data.addMail(a.getUUID(), new ItemStack(Items.DIAMOND, 10));
        data.addMail(a.getUUID(), new ItemStack(Items.EMERALD, 20));
        data.addMail(a.getUUID(), new ItemStack(Items.GOLD_INGOT, 5));
        fill(a);
        Vec3 at = a.position();
        MailMenu.open(a);
        click(a.containerMenu, a, 49); // Take all
        for (Item item : List.of(Items.DIAMOND, Items.EMERALD, Items.GOLD_INGOT)) {
            int want = item == Items.DIAMOND ? 10 : item == Items.EMERALD ? 20 : 5;
            int total = mailed(h, a.getUUID(), item) + count(a, item) + onGround(h, at, item);
            h.assertTrue(total == want, item + ": " + total + " of " + want + " accounted for (mail " + mailed(h, a.getUUID(), item)
                    + ", inventory " + count(a, item) + ", ground " + onGround(h, at, item) + ")");
        }
        h.assertTrue(count(a, Items.COBBLESTONE) == 64 * Inventory.INVENTORY_SIZE, "the rest of the inventory untouched");
        a.closeContainer();
        h.succeed();
    }

    /** 21: A Coin Acceptor on a door; B pays it. Door opens, B is charged once, the owner is paid. */
    private static void coinAcceptorDoor(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestPlayer a = join(h, "A"), b = join(h, "B");
        BlockPos acceptor = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos door = acceptor.relative(Direction.EAST);
        level.setBlockAndUpdate(door.below(), Blocks.STONE.defaultBlockState());
        level.setBlock(door, Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), Block.UPDATE_CLIENTS);
        level.setBlock(door.above(), Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
        level.setBlockAndUpdate(acceptor, ModBlocks.COIN_ACCEPTOR.get().defaultBlockState());
        CoinAcceptorBlockEntity be = (CoinAcceptorBlockEntity) level.getBlockEntity(acceptor);
        be.setOwner(a.getUUID(), a.getScoreboardName());
        be.setPrice(25);
        h.assertTrue(!level.getBlockState(door).getValue(DoorBlock.OPEN), "door starts closed");
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(acceptor), Direction.UP, acceptor, false);
        level.getBlockState(acceptor).useWithoutItem(level, b, hit);
        level.getBlockState(acceptor).useWithoutItem(level, b, hit); // double click
        h.assertTrue(level.getBlockState(door).getValue(DoorBlock.OPEN), "the door opened");
        h.assertTrue(bal(h, b) == 50_000 - 25 && bal(h, a) == 50_000 + 25, "B charged once, A paid once: B " + bal(h, b) + ", A " + bal(h, a));
        h.runAfterDelay(be.pulseTicks() + 5, () -> {
            h.assertTrue(!level.getBlockState(door).getValue(DoorBlock.OPEN), "the door closed after the pulse");
            h.assertTrue(bal(h, b) == 50_000 - 25, "still charged once");
            h.succeed();
        });
    }

    // ------------------------------------------------------------------ 4 Homes and funds

    /** Sets /home's fee to 1g and the cooldown as given, runs the test, and puts them back. */
    private static void withHomeConfig(int cooldown, Runnable test) {
        long fee = com.marketplace.Config.HOMES_FEE.get();
        int cd = com.marketplace.Config.HOMES_COOLDOWN.get();
        com.marketplace.Config.HOMES_FEE.set(100L);
        com.marketplace.Config.HOMES_COOLDOWN.set(cooldown);
        try {
            test.run();
        } finally {
            com.marketplace.Config.HOMES_FEE.set(fee);
            com.marketplace.Config.HOMES_COOLDOWN.set(cd);
        }
    }

    private static BlockPos setHome(GameTestHelper h, TestPlayer p) {
        BlockPos home = p.blockPosition();
        run(p, "sethome base");
        Vec3 away = h.absoluteVec(new Vec3(4.5, 2, 4.5));
        p.teleportTo(h.getLevel(), away.x, away.y, away.z, Set.of(), 0, 0, true);
        return home;
    }

    /** 22: /home, then click Confirm twice fast. Charged 1g once. */
    private static void homeDoubleConfirm(GameTestHelper h) {
        withHomeConfig(0, () -> { // no cooldown, so only the single-use button can stop the second charge
            TestPlayer a = join(h, "A");
            BlockPos home = setHome(h, a);
            run(a, "home base");
            String confirm = button(h, a, "/home base confirm ");
            run(a, confirm);
            run(a, confirm);
            h.assertTrue(a.blockPosition().equals(home), "teleported home");
            h.assertTrue(bal(h, a) == 50_000 - 100, "charged 1g once, balance " + bal(h, a));
        });
        h.succeed();
    }

    /** 23: /home, wait 40 seconds, click Confirm. Refused, no charge. */
    private static void homeConfirmExpires(GameTestHelper h) {
        long fee = com.marketplace.Config.HOMES_FEE.get();
        com.marketplace.Config.HOMES_FEE.set(100L);
        TestPlayer a = join(h, "A");
        BlockPos home = setHome(h, a);
        run(a, "home base");
        String confirm = button(h, a, "/home base confirm ");
        long start = System.currentTimeMillis();
        boolean[] done = {false};
        // Real seconds, not ticks: the test server doesn't run at a steady 20 TPS.
        h.onEachTick(() -> {
            if (done[0] || System.currentTimeMillis() - start < 40_000) return;
            done[0] = true;
            run(a, confirm);
            com.marketplace.Config.HOMES_FEE.set(fee);
            h.assertTrue(a.text().contains("expired"), "told it expired: " + a.text());
            h.assertTrue(!a.blockPosition().equals(home) && bal(h, a) == 50_000, "not moved, not charged: balance " + bal(h, a));
            h.succeed();
        });
    }

    /** 24: /home with less than 1g. Refused before any button shows. */
    private static void homeTooPoor(GameTestHelper h) {
        withHomeConfig(30, () -> {
            TestPlayer a = join(h, "A");
            setHome(h, a);
            Economy.set(h.getLevel().getServer(), a.getUUID(), 99, "test");
            a.chat.clear();
            run(a, "home base");
            h.assertTrue(a.text().contains("costs 1g") && a.text().contains("Your balance: 9s 9c"), "refused with the price and balance: " + a.text());
            h.assertTrue(a.buttons().stream().noneMatch(c -> c.contains("confirm")) && HomeCommands.pendingToken(a.getUUID()) == null,
                    "no Confirm button: " + a.buttons());
            h.assertTrue(bal(h, a) == 99, "not charged");
        });
        h.succeed();
    }

    /** 25: /home to the overworld while standing in the nether. You arrive and pay 1g. */
    private static void homeAcrossDimensions(GameTestHelper h) {
        withHomeConfig(0, () -> {
            MinecraftServer server = h.getLevel().getServer();
            ServerLevel nether = server.getLevel(Level.NETHER);
            h.assertTrue(nether != null, "the nether exists");
            TestPlayer a = join(h, "A");
            BlockPos home = setHome(h, a);
            a.teleportTo(nether, 0.5, 64, 0.5, Set.of(), 0, 0, true);
            h.assertTrue(a.level() == nether, "standing in the nether");
            run(a, "home base");
            run(a, button(h, a, "/home base confirm "));
            h.assertTrue(a.level() == h.getLevel() && a.blockPosition().equals(home), "arrived home in the overworld: " + a.level().dimension() + " " + a.blockPosition());
            h.assertTrue(bal(h, a) == 50_000 - 100, "paid 1g, balance " + bal(h, a));
        });
        h.succeed();
    }

    private static String fundName(String prefix) {
        return prefix + IDS.incrementAndGet();
    }

    /** 27: A 5g fund. A gives 3g, then B tries to give 10g. B is only charged 2g. Goal reached is announced. */
    private static void fundCap(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TestPlayer a = join(h, "A"), b = join(h, "B");
        String f = fundName("Cap");
        run(console(h), "fund create " + f + " 5g");
        run(a, "fund give " + f + " 3g");
        run(b, "fund give " + f + " 10g");
        h.assertTrue(bal(h, a) == 50_000 - 300 && bal(h, b) == 50_000 - 200, "A paid 3g, B only 2g: A " + bal(h, a) + ", B " + bal(h, b));
        h.assertTrue(b.text().contains("Only 2g was still needed"), "B was told why: " + b.text());
        h.assertTrue(a.text().contains(f + " reached its goal") && b.text().contains(f + " reached its goal"), "goal announced to everyone");
        FundData.get(server).remove(FundData.get(server).get(f));
        h.succeed();
    }

    /** 28: Run the reward from the /fund menu. Takes two clicks. The commands run and the fund closes. */
    private static void fundMenuReward(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TestPlayer admin = join(h, "Op"), b = join(h, "B");
        op(admin);
        try {
            String f = fundName("Menu");
            BlockPos target = h.absolutePos(new BlockPos(2, 2, 2));
            run(console(h), "fund create " + f + " 1s");
            run(console(h), "fund reward " + f + " add setblock " + target.getX() + " " + target.getY() + " " + target.getZ() + " minecraft:gold_block");
            run(b, "fund give " + f + " 1s");
            h.assertTrue(FundData.get(server).get(f).isMet(), "goal met");
            FundMenu.open(admin);
            AbstractContainerMenu m = admin.containerMenu;
            int slot = -1;
            for (int i = 0; i < 45; i++) if (name(m, i).equals(f)) slot = i;
            h.assertTrue(slot >= 0, "fund listed in the menu");
            click(m, admin, slot);
            click(m, admin, 51);
            h.assertTrue(!h.getLevel().getBlockState(target).is(Blocks.GOLD_BLOCK) && FundData.get(server).get(f) != null
                    && name(m, 51).startsWith("Click again to run 1"), "first click only asks: " + name(m, 51));
            click(m, admin, 51);
            h.assertTrue(h.getLevel().getBlockState(target).is(Blocks.GOLD_BLOCK), "second click ran the command");
            h.assertTrue(FundData.get(server).get(f) == null, "the fund closed");
        } finally {
            deop(admin);
        }
        h.succeed();
    }

    /** 29: Fill a fund with no reward commands and run it from chat. It warns that nothing will be given and asks to Confirm. */
    private static void fundNoRewardsChat(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TestPlayer admin = join(h, "Op"), b = join(h, "B");
        op(admin);
        try {
            String f = fundName("Empty");
            run(console(h), "fund create " + f + " 1s");
            run(b, "fund give " + f + " 1s");
            run(admin, "fund run " + f);
            h.assertTrue(admin.text().contains("NO reward commands") && admin.text().contains("nothing is built or given"), "warned: " + admin.text());
            String confirm = button(h, admin, "/fund run " + f + " confirm");
            h.assertTrue(FundData.get(server).get(f) != null, "nothing happens before Confirm");
            run(admin, confirm);
            h.assertTrue(FundData.get(server).get(f) == null, "Confirm closed the fund");
        } finally {
            deop(admin);
        }
        h.succeed();
    }

    /** 30: B gives to a fund and logs off. Cancel the fund. B gets the exact amount back at next login. */
    private static void fundCancelOffline(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TestPlayer b = join(h, "B");
        String f = fundName("Gone");
        run(console(h), "fund create " + f + " 5g");
        run(b, "fund give " + f + " 3s7c");
        h.assertTrue(bal(h, b) == 50_000 - 37, "B gave 37c");
        crash(b);
        run(console(h), "fund cancel " + f + " confirm");
        h.assertTrue(FundData.get(server).get(f) == null, "cancelled");
        h.assertTrue(Economy.balance(server, b.getUUID()) == 50_000, "offline B refunded exactly 37c");
        TestPlayer back = rejoin(h, b);
        h.assertTrue(back.text().contains(f + " was cancelled") && back.text().contains("3s 7c"), "B told at next login: " + back.text());
        h.succeed();
    }

    /** 31: B, with no op, tries /mpadmin, /eco, /fund create and /market. All refused. (/market is in plots.) */
    private static void nonOpRefused(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TestPlayer b = join(h, "B");
        String f = fundName("Nope");
        var root = server.getCommands().getDispatcher().getRoot();
        CommandSourceStack src = b.createCommandSourceStack();
        for (String cmd : List.of("mpadmin", "eco give " + b.getScoreboardName() + " 5g", "fund create " + f + " 1g", "market create test")) {
            b.chat.clear();
            run(b, cmd);
            String said = b.text();
            h.assertTrue(said.contains("Unknown or incomplete command") || said.contains("Incorrect argument for command"),
                    "/" + cmd + " refused with a message: [" + said + "]");
        }
        h.assertTrue(!(b.containerMenu instanceof com.marketplace.admin.AdminPanelMenu), "/mpadmin opened nothing");
        h.assertTrue(bal(h, b) == 50_000, "/eco changed nothing");
        h.assertTrue(FundData.get(server).get(f) == null, "/fund create made no fund");
        h.assertTrue(!root.getChild("mpadmin").canUse(src) && !root.getChild("eco").canUse(src)
                && !root.getChild("fund").getChild("create").canUse(src), "the commands aren't available to B");
        var market = root.getChild("market");
        h.assertTrue(market == null || !market.canUse(src), "/market isn't available to B");
        h.succeed();
    }
}
