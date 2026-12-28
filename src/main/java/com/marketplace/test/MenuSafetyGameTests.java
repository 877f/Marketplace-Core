package com.marketplace.test;

import com.marketplace.MarketplaceCore;
import com.marketplace.auction.AuctionData;
import com.marketplace.economy.Economy;
import com.marketplace.sell.SellMenu;
import com.marketplace.trade.TradeManager;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Items inside /sell and /trade, or on the cursor in any menu, when the player disconnects, dies or
 * the server stops. Logouts are real ({@code onDisconnect}, as a dropped connection does) and the
 * check reads the player's saved .dat file, because vanilla saves before it closes the menu.
 */
final class MenuSafetyGameTests {
    static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, MarketplaceCore.MODID);

    static final Map<String, Consumer<GameTestHelper>> TESTS = Map.of(
            "menu_logout_sell", MenuSafetyGameTests::logoutSell,
            "menu_logout_full_inventory", MenuSafetyGameTests::logoutFullInventory,
            "menu_logout_cursor", MenuSafetyGameTests::logoutCursor,
            "menu_death_drops", MenuSafetyGameTests::deathDrops,
            "menu_death_keep_inventory", MenuSafetyGameTests::deathKeepInventory,
            "trade_logout", MenuSafetyGameTests::tradeLogout,
            "trade_death", MenuSafetyGameTests::tradeDeath,
            "menu_server_stop", MenuSafetyGameTests::serverStop);

    static {
        TESTS.forEach((name, fn) -> FUNCTIONS.register(name, () -> fn));
    }

    private MenuSafetyGameTests() {}

    // ------------------------------------------------------------------ helpers

    private static ServerPlayer player(GameTestHelper h) {
        @SuppressWarnings("removal")
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        Economy.set(h.getLevel().getServer(), p.getUUID(), 500, "test");
        // Mock players all start at world spawn: put them in this test's own area so drops can be told apart.
        Vec3 here = h.absoluteVec(new Vec3(1.5, 2, 1.5));
        p.teleportTo(h.getLevel(), here.x, here.y, here.z, java.util.Set.of(), 0, 0, true);
        return p;
    }

    /** Shift-clicks the first stack of this item from the player's inventory part of the menu. */
    private static void moveIn(AbstractContainerMenu menu, ServerPlayer p, Item item) {
        menu.clicked(playerSlot(menu, p, item), 0, ContainerInput.QUICK_MOVE, p);
    }

    /** Picks the first stack of this item up onto the cursor. */
    private static void pickUp(AbstractContainerMenu menu, ServerPlayer p, Item item) {
        menu.clicked(playerSlot(menu, p, item), 0, ContainerInput.PICKUP, p);
    }

    private static int playerSlot(AbstractContainerMenu menu, ServerPlayer p, Item item) {
        for (int i = 0; i < menu.slots.size(); i++) {
            if (menu.slots.get(i).container == p.getInventory() && menu.slots.get(i).getItem().is(item)) return i;
        }
        throw new IllegalStateException("no " + item + " in the player's inventory");
    }

    private static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    private static void fillInventory(ServerPlayer p) {
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) p.getInventory().setItem(i, new ItemStack(Items.COBBLESTONE, 64));
    }

    /** A real disconnect: what the server does when the connection drops. */
    private static void logout(ServerPlayer p) {
        p.connection.onDisconnect(new DisconnectionDetails(Component.literal("test logout")));
    }

    /** Dies the way a real player does. A mock player's client never says it loaded, which makes it invulnerable. */
    private static void kill(GameTestHelper h, ServerPlayer p) {
        p.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        p.kill(h.getLevel());
        h.assertTrue(p.isDeadOrDying(), "the player died");
    }

    /** What a real client does after death: the death screen closes the open menu. */
    private static void clientClosesMenu(ServerPlayer p) {
        if (p.containerMenu != p.inventoryMenu) {
            p.connection.handleContainerClose(new ServerboundContainerClosePacket(p.containerMenu.containerId));
        }
    }

    /** How many of the item are in the player's saved inventory on disk. */
    private static int saved(MinecraftServer server, UUID id, Item item) {
        Path file = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat");
        CompoundTag tag;
        try {
            tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        } catch (Exception e) {
            throw new IllegalStateException("no saved data for " + id + ": " + e);
        }
        String want = BuiltInRegistries.ITEM.getKey(item).toString();
        int n = 0;
        for (Tag t : tag.getListOrEmpty("Inventory")) {
            if (t instanceof CompoundTag c && c.getStringOr("id", "").equals(want)) n += c.getIntOr("count", 1);
        }
        return n;
    }

    private static int mailed(MinecraftServer server, UUID id, Item item) {
        return AuctionData.get(server).mail(id).stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static int onGround(GameTestHelper h, Vec3 at, Item item) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(2.5)).stream()
                .filter(e -> e.isAlive() && e.getItem().is(item)).mapToInt(e -> e.getItem().getCount()).sum();
    }

    private static void killItems(GameTestHelper h, Vec3 at) {
        h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(2.5)).forEach(Entity::discard);
    }

    /**
     * /stop, as far as players go: ServerStoppingEvent's handler, then the server saves every player
     * (MinecraftServer.stopServer). The handler is given only this test's players: the real one
     * walks every player on the server and would end other tests' trades.
     */
    private static void simulateStop(MinecraftServer server, ServerPlayer... players) {
        com.marketplace.gui.MenuSafety.beforeServerStops(List.of(players));
        server.getPlayerList().saveAll();
    }

    private static String where(int saved, int ground, int mail) {
        return " (saved " + saved + ", on the ground " + ground + ", mailed " + mail + ")";
    }

    // ------------------------------------------------------------------ tests

    private static void logoutSell(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        ServerPlayer p = player(h);
        UUID id = p.getUUID();
        Vec3 at = p.position();
        p.getInventory().add(new ItemStack(Items.DIAMOND, 10));
        SellMenu.open(p);
        AbstractContainerMenu m = p.containerMenu;
        moveIn(m, p, Items.DIAMOND);
        h.assertTrue(m instanceof SellMenu && count(p, Items.DIAMOND) == 0 && m.getSlot(0).getItem().getCount() == 10, "diamonds are in /sell");

        logout(p);
        int saved = saved(server, id, Items.DIAMOND), ground = onGround(h, at, Items.DIAMOND), mail = mailed(server, id, Items.DIAMOND);
        h.assertTrue(saved == 10 && ground == 0 && mail == 0, "the 10 diamonds in /sell are in the saved inventory" + where(saved, ground, mail));
        h.assertTrue(Economy.balance(server, id) == 500, "nothing was sold");
        h.succeed();
    }

    private static void logoutFullInventory(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        ServerPlayer p = player(h);
        UUID id = p.getUUID();
        Vec3 at = p.position();
        p.getInventory().add(new ItemStack(Items.EMERALD, 10));
        SellMenu.open(p);
        moveIn(p.containerMenu, p, Items.EMERALD);
        fillInventory(p); // picked up while the menu was open: nothing fits any more

        logout(p);
        int saved = saved(server, id, Items.EMERALD), ground = onGround(h, at, Items.EMERALD), mail = mailed(server, id, Items.EMERALD);
        h.assertTrue(saved == 0 && ground == 0 && mail == 10, "with a full inventory the 10 emeralds go to /mail" + where(saved, ground, mail));
        h.assertTrue(saved(server, id, Items.COBBLESTONE) == 64 * Inventory.INVENTORY_SIZE, "the rest of the inventory is untouched");
        h.succeed();
    }

    private static void logoutCursor(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();

        // A menu with no item slots at all (/fund): only the cursor holds anything.
        ServerPlayer a = player(h);
        a.getInventory().add(new ItemStack(Items.GOLD_INGOT, 5));
        com.marketplace.fund.FundMenu.open(a);
        pickUp(a.containerMenu, a, Items.GOLD_INGOT);
        h.assertTrue(a.containerMenu.getCarried().getCount() == 5, "gold on the cursor in /fund");

        // /sell, with the items on the cursor rather than in the menu.
        ServerPlayer b = player(h);
        b.getInventory().add(new ItemStack(Items.DIAMOND, 4));
        SellMenu.open(b);
        pickUp(b.containerMenu, b, Items.DIAMOND);

        // A vanilla chest window.
        ServerPlayer c = player(h);
        c.getInventory().add(new ItemStack(Items.IRON_INGOT, 6));
        c.openMenu(new SimpleMenuProvider((id, inv, pl) -> ChestMenu.threeRows(id, inv), Component.literal("Chest")));
        pickUp(c.containerMenu, c, Items.IRON_INGOT);
        h.assertTrue(c.containerMenu.getCarried().getCount() == 6, "iron on the cursor in a chest");

        Vec3 at = a.position();
        logout(a);
        logout(b);
        logout(c);
        int sa = saved(server, a.getUUID(), Items.GOLD_INGOT), ga = onGround(h, at, Items.GOLD_INGOT);
        int sb = saved(server, b.getUUID(), Items.DIAMOND), gb = onGround(h, at, Items.DIAMOND);
        int sc = saved(server, c.getUUID(), Items.IRON_INGOT), gc = onGround(h, at, Items.IRON_INGOT);
        h.assertTrue(sa == 5 && ga == 0, "cursor in /fund saved" + where(sa, ga, 0));
        h.assertTrue(sb == 4 && gb == 0, "cursor in /sell saved" + where(sb, gb, 0));
        h.assertTrue(sc == 6 && gc == 0, "cursor in a chest saved" + where(sc, gc, 0));
        h.succeed();
    }

    private static void deathDrops(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        var rules = h.getLevel().getGameRules();
        boolean keep = rules.get(GameRules.KEEP_INVENTORY);
        rules.set(GameRules.KEEP_INVENTORY, false, server);
        try {
            ServerPlayer p = player(h);
            p.getInventory().add(new ItemStack(Items.DIAMOND, 10));
            p.getInventory().add(new ItemStack(Items.GOLD_INGOT, 3));
            p.getInventory().add(new ItemStack(Items.APPLE, 4)); // an ordinary item, for comparison
            SellMenu.open(p);
            moveIn(p.containerMenu, p, Items.DIAMOND);
            pickUp(p.containerMenu, p, Items.GOLD_INGOT);
            Vec3 at = p.position();
            killItems(h, at);

            kill(h, p);
            clientClosesMenu(p);
            ServerPlayer back = server.getPlayerList().respawn(p, false, Entity.RemovalReason.KILLED);

            int apples = onGround(h, at, Items.APPLE), diamonds = onGround(h, at, Items.DIAMOND), gold = onGround(h, at, Items.GOLD_INGOT);
            h.assertTrue(apples == 4, "the ordinary inventory dropped (" + apples + " apples)");
            h.assertTrue(diamonds == 10, "the 10 diamonds in /sell dropped with it (" + diamonds + " on the ground, "
                    + count(back, Items.DIAMOND) + " kept)");
            h.assertTrue(gold == 3, "the 3 gold on the cursor dropped with it (" + gold + " on the ground)");
            h.assertTrue(count(back, Items.DIAMOND) == 0 && count(back, Items.GOLD_INGOT) == 0
                    && mailed(server, back.getUUID(), Items.DIAMOND) == 0, "nothing duplicated after respawn");
            killItems(h, at);
        } finally {
            rules.set(GameRules.KEEP_INVENTORY, keep, server);
        }
        h.succeed();
    }

    private static void deathKeepInventory(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        var rules = h.getLevel().getGameRules();
        boolean keep = rules.get(GameRules.KEEP_INVENTORY);
        rules.set(GameRules.KEEP_INVENTORY, true, server);
        try {
            ServerPlayer p = player(h);
            p.getInventory().add(new ItemStack(Items.DIAMOND, 10));
            p.getInventory().add(new ItemStack(Items.GOLD_INGOT, 3));
            SellMenu.open(p);
            moveIn(p.containerMenu, p, Items.DIAMOND);
            pickUp(p.containerMenu, p, Items.GOLD_INGOT);

            // Second player: inventory filled up while /sell was open.
            ServerPlayer full = player(h);
            UUID fullId = full.getUUID();
            full.getInventory().add(new ItemStack(Items.EMERALD, 10));
            SellMenu.open(full);
            moveIn(full.containerMenu, full, Items.EMERALD);
            fillInventory(full);

            Vec3 at = p.position();
            killItems(h, at);
            kill(h, p);
            kill(h, full);
            clientClosesMenu(p);
            clientClosesMenu(full);
            ServerPlayer back = server.getPlayerList().respawn(p, false, Entity.RemovalReason.KILLED);
            ServerPlayer fullBack = server.getPlayerList().respawn(full, false, Entity.RemovalReason.KILLED);

            h.assertTrue(count(back, Items.DIAMOND) == 10 && count(back, Items.GOLD_INGOT) == 3,
                    "keepInventory: the /sell items and the cursor came back (" + count(back, Items.DIAMOND) + " diamonds, "
                            + count(back, Items.GOLD_INGOT) + " gold)");
            int ground = onGround(h, at, Items.DIAMOND) + onGround(h, at, Items.GOLD_INGOT);
            h.assertTrue(ground == 0, "nothing dropped (" + ground + " on the ground)");
            int eg = onGround(h, at, Items.EMERALD), em = mailed(server, fullId, Items.EMERALD);
            h.assertTrue(em == 10 && eg == 0 && count(fullBack, Items.EMERALD) == 0,
                    "keepInventory with a full inventory: the emeralds went to /mail" + where(count(fullBack, Items.EMERALD), eg, em));
            killItems(h, at);
        } finally {
            rules.set(GameRules.KEEP_INVENTORY, keep, server);
        }
        h.succeed();
    }

    /** Opens a trade: A offers 5 diamonds and 1s with 2 gold on the cursor; B offers 4 emeralds and 2c. Both ready. */
    private static ServerPlayer[] openTrade(GameTestHelper h) {
        ServerPlayer a = player(h);
        ServerPlayer b = player(h);
        a.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        a.getInventory().add(new ItemStack(Items.GOLD_INGOT, 2));
        b.getInventory().add(new ItemStack(Items.EMERALD, 4));
        TradeManager.request(a, b);
        h.assertTrue(TradeManager.accept(b) == null, "trade opened");
        AbstractContainerMenu ma = a.containerMenu, mb = b.containerMenu;
        moveIn(ma, a, Items.DIAMOND);
        moveIn(mb, b, Items.EMERALD);
        ma.clicked(38, 1, ContainerInput.PICKUP, a); // +1s
        mb.clicked(38, 0, ContainerInput.PICKUP, b); // +1c
        mb.clicked(38, 0, ContainerInput.PICKUP, b); // +1c
        pickUp(ma, a, Items.GOLD_INGOT);
        ma.clicked(45, 0, ContainerInput.PICKUP, a); // ready
        mb.clicked(45, 0, ContainerInput.PICKUP, b); // ready
        h.assertTrue(ma.getSlot(0).getItem().getCount() == 5 && mb.getSlot(0).getItem().getCount() == 4
                && ma.getCarried().getCount() == 2, "both offers are in");
        return new ServerPlayer[] {a, b};
    }

    private static void tradeLogout(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        ServerPlayer[] ab = openTrade(h);
        ServerPlayer a = ab[0], b = ab[1];
        UUID aId = a.getUUID();
        Vec3 at = a.position();

        logout(a);
        h.assertTrue(!TradeManager.isTrading(b.getUUID()) && b.containerMenu == b.inventoryMenu, "B's trade window closed");
        int sd = saved(server, aId, Items.DIAMOND), gd = onGround(h, at, Items.DIAMOND), md = mailed(server, aId, Items.DIAMOND);
        int sg = saved(server, aId, Items.GOLD_INGOT), gg = onGround(h, at, Items.GOLD_INGOT);
        h.assertTrue(sd == 5 && gd == 0 && md == 0, "A's 5 offered diamonds are in A's saved inventory" + where(sd, gd, md));
        h.assertTrue(sg == 2 && gg == 0, "A's cursor gold is in A's saved inventory" + where(sg, gg, 0));
        h.assertTrue(count(b, Items.EMERALD) == 4 && count(b, Items.DIAMOND) == 0 && count(b, Items.GOLD_INGOT) == 0,
                "B got exactly their own emeralds back");
        h.assertTrue(onGround(h, at, Items.EMERALD) == 0, "no emeralds dropped");
        h.assertTrue(Economy.balance(server, aId) == 500 && Economy.balance(server, b.getUUID()) == 500, "no money moved");
        h.succeed();
    }

    private static void tradeDeath(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        var rules = h.getLevel().getGameRules();
        boolean keep = rules.get(GameRules.KEEP_INVENTORY);
        rules.set(GameRules.KEEP_INVENTORY, false, server);
        try {
            ServerPlayer[] ab = openTrade(h);
            ServerPlayer a = ab[0], b = ab[1];
            Vec3 at = a.position();
            killItems(h, at);

            kill(h, a);
            clientClosesMenu(a);
            ServerPlayer back = server.getPlayerList().respawn(a, false, Entity.RemovalReason.KILLED);

            h.assertTrue(!TradeManager.isTrading(b.getUUID()) && b.containerMenu == b.inventoryMenu, "B's trade window closed");
            int dd = onGround(h, at, Items.DIAMOND), dg = onGround(h, at, Items.GOLD_INGOT);
            h.assertTrue(dd == 5 && dg == 2, "A's offer and cursor dropped where A died (" + dd + " diamonds, " + dg + " gold)");
            h.assertTrue(count(back, Items.DIAMOND) == 0 && count(b, Items.DIAMOND) == 0, "no diamonds duplicated");
            h.assertTrue(count(b, Items.EMERALD) == 4 && onGround(h, at, Items.EMERALD) == 0, "B got their own emeralds back");
            h.assertTrue(Economy.balance(server, back.getUUID()) == 500 && Economy.balance(server, b.getUUID()) == 500, "no money moved");
            killItems(h, at);
        } finally {
            rules.set(GameRules.KEEP_INVENTORY, keep, server);
        }
        h.succeed();
    }

    private static void serverStop(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        ServerPlayer p = player(h);
        p.getInventory().add(new ItemStack(Items.DIAMOND, 10));
        p.getInventory().add(new ItemStack(Items.GOLD_INGOT, 2));
        SellMenu.open(p);
        moveIn(p.containerMenu, p, Items.DIAMOND);
        pickUp(p.containerMenu, p, Items.GOLD_INGOT);
        ServerPlayer[] ab = openTrade(h);

        simulateStop(server, p, ab[0], ab[1]);
        int sd = saved(server, p.getUUID(), Items.DIAMOND), sg = saved(server, p.getUUID(), Items.GOLD_INGOT);
        h.assertTrue(sd == 10 && sg == 2, "/sell items and cursor are in the saved data on /stop (" + sd + " diamonds, " + sg + " gold)");
        int ad = saved(server, ab[0].getUUID(), Items.DIAMOND), ag = saved(server, ab[0].getUUID(), Items.GOLD_INGOT);
        int be = saved(server, ab[1].getUUID(), Items.EMERALD);
        h.assertTrue(ad == 5 && ag == 2 && be == 4, "both traders' own items are in their saved data (" + ad + " diamonds, " + ag
                + " gold, " + be + " emeralds)");
        h.assertTrue(saved(server, ab[1].getUUID(), Items.DIAMOND) == 0, "no diamonds went to B");
        h.assertTrue(Economy.balance(server, ab[0].getUUID()) == 500 && Economy.balance(server, ab[1].getUUID()) == 500, "no money moved");
        h.succeed();
    }
}
