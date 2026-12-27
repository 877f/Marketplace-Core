package com.marketplace.admin;

import com.marketplace.MarketplaceCore;
import com.marketplace.auction.AuctionData;
import com.marketplace.economy.EconomyData;
import com.marketplace.economy.Money;
import com.marketplace.fund.Fund;
import com.marketplace.fund.FundData;
import com.marketplace.fund.FundMenu;
import com.marketplace.gui.Gui;
import com.marketplace.gui.ServerMenu;
import com.marketplace.shop.Shop;
import com.marketplace.shop.ShopData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * /mpadmin: one place to open the Marketplace menus, look up every command (and run or fill one
 * in), see server stats, and run saved quick actions. Everything runs as the admin who clicks, with
 * their own permissions, so the panel can't do anything they couldn't type.
 */
public class AdminPanelMenu extends ServerMenu {
    private static final int STATS = 4;
    private static final int MENUS_LABEL = 9;
    private static final int[] MENU_SLOTS = {10, 11, 12, 13, 14};
    private static final String[][] MENUS = {
            {"shop", "Server shop"}, {"sell", "Sell to server"}, {"ah", "Auction house"}, {"mail", "Mail"}, {"fund", "Server funds"}};
    private static final Item[] MENU_ICONS = {Items.EMERALD, Items.HOPPER, Items.BELL, Items.ENDER_CHEST, Items.GOLD_BLOCK};
    private static final int READY_FUNDS = 16;
    private static final int COMMANDS_LABEL = 27;
    private static final int FIRST_CATEGORY = 28;
    private static final int ACTIONS = 40;
    private static final int PER_PAGE = 45;
    private static final int BACK = 45;
    private static final int CLOSE = 49;
    private static final int HELP = 49;

    private enum Page { MAIN, CATEGORY, ACTIONS }

    private Page page = Page.MAIN;
    private int category;
    private int armed = -1;
    /** What each top slot does on the current page. */
    private final List<Runnable> actions = new ArrayList<>();

    public static void open(ServerPlayer player) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new AdminPanelMenu(id, inv), Component.literal("Marketplace Admin")));
    }

    private AdminPanelMenu(int id, Inventory inventory) {
        super(id, inventory, 6);
        refresh();
    }

    @Override
    protected boolean isInputSlot(int index) {
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        return ItemStack.EMPTY;
    }

    private MinecraftServer server() {
        return player.level().getServer();
    }

    private CommandSourceStack source() {
        return player.createCommandSourceStack();
    }

    @Override
    protected void onButton(int index, int button, ContainerInput input) {
        Runnable r = index < actions.size() ? actions.get(index) : null;
        int wasArmed = armed;
        armed = -1;
        if (r == null) {
            refresh();
            return;
        }
        if (page == Page.ACTIONS && index < PER_PAGE && wasArmed != index) {
            armed = index; // quick actions need a second click
            refresh();
            return;
        }
        r.run();
        if (player.containerMenu == this) refresh();
    }

    private void refresh() {
        actions.clear();
        for (int i = 0; i < guiSize; i++) {
            set(i, ItemStack.EMPTY);
            actions.add(null);
        }
        switch (page) {
            case MAIN -> drawMain();
            case CATEGORY -> drawCategory();
            case ACTIONS -> drawActions();
        }
        fill();
    }

    private void button(int slot, ItemStack stack, Runnable action) {
        set(slot, stack);
        actions.set(slot, action);
    }

    private void go(Page p) {
        page = p;
        armed = -1;
    }

    // ------------------------------------------------------------------ main

    private void drawMain() {
        set(STATS, stats());
        set(MENUS_LABEL, Gui.button(Items.NAME_TAG, "Open a menu", ChatFormatting.WHITE, "Opens it as you would"));
        for (int i = 0; i < MENUS.length; i++) {
            String cmd = MENUS[i][0];
            if (!CommandCatalog.available(server(), source(), new CommandCatalog.Entry(CommandCatalog.Kind.MENU, cmd, cmd, false))) continue;
            button(MENU_SLOTS[i], Gui.button(MENU_ICONS[i], MENUS[i][1], ChatFormatting.GREEN, "/" + cmd), () -> runAsPlayer(cmd));
        }
        long ready = FundData.get(server()).all().stream().filter(Fund::isMet).count();
        if (ready > 0) {
            button(READY_FUNDS, Gui.button(Items.BEACON, ready + (ready == 1 ? " fund is" : " funds are") + " ready", ChatFormatting.GOLD,
                    "Goal met: waiting for you to", "run the reward. Click to open."), () -> FundMenu.open(player));
        }

        set(COMMANDS_LABEL, Gui.button(Items.NAME_TAG, "Command reference", ChatFormatting.WHITE, "Every command you can use,", "by category"));
        int slot = FIRST_CATEGORY;
        for (int i = 0; i < CommandCatalog.CATEGORIES.size() && slot < FIRST_CATEGORY + 7; i++) {
            CommandCatalog.Category c = CommandCatalog.CATEGORIES.get(i);
            if (!CommandCatalog.shown(server(), source(), c)) continue;
            int index = i;
            int count = CommandCatalog.visible(server(), source(), c).size();
            button(slot++, Gui.button(c.icon(), c.name(), ChatFormatting.AQUA, count + " entries"), () -> {
                category = index;
                go(Page.CATEGORY);
            });
        }

        int saved = AdminActions.get(server()).all().size();
        button(ACTIONS, Gui.button(Items.COMMAND_BLOCK, "Quick actions", ChatFormatting.LIGHT_PURPLE, saved + " saved",
                "Your own one-click commands.", "Add: /mpadmin action add <name> <command>"), () -> go(Page.ACTIONS));
        button(CLOSE, Gui.button(Items.BARRIER, "Close", ChatFormatting.RED), player::closeContainer);
    }

    private ItemStack stats() {
        MinecraftServer server = server();
        var balances = EconomyData.get(server).balances();
        long total = 0;
        for (long b : balances.values()) total += b;
        int shops = 0;
        int adminShops = 0;
        for (Shop s : ShopData.get(server).all()) {
            shops++;
            if (s.admin) adminShops++;
        }
        int listings = AuctionData.get(server).listings().size();
        int funds = FundData.get(server).all().size();
        List<Component> lore = List.of(
                Gui.text("Players with a balance: " + balances.size(), ChatFormatting.GRAY),
                Gui.text("Money in balances: " + Money.format(total), ChatFormatting.GRAY),
                Gui.text("Chest shops: " + shops + " (" + adminShops + " admin)", ChatFormatting.GRAY),
                Gui.text("Auction listings: " + listings, ChatFormatting.GRAY),
                Gui.text("Open funds: " + funds, ChatFormatting.GRAY),
                Gui.text("Players online: " + server.getPlayerCount(), ChatFormatting.GRAY));
        return Gui.button(Items.CLOCK, Gui.text("Server stats", ChatFormatting.GOLD, ChatFormatting.BOLD), lore);
    }

    // ------------------------------------------------------------------ command reference

    private void drawCategory() {
        CommandCatalog.Category c = CommandCatalog.CATEGORIES.get(category);
        List<CommandCatalog.Entry> entries = CommandCatalog.visible(server(), source(), c);
        for (int i = 0; i < Math.min(PER_PAGE, entries.size()); i++) {
            CommandCatalog.Entry e = entries.get(i);
            button(i, entryItem(e), () -> use(e));
            if (e.kind() == CommandCatalog.Kind.INFO) actions.set(i, null);
        }
        for (int i = PER_PAGE; i < guiSize; i++) set(i, Gui.filler());
        button(BACK, Gui.button(Items.ARROW, "Back", ChatFormatting.WHITE), () -> go(Page.MAIN));
        set(CLOSE, Gui.button(c.icon(), c.name(), ChatFormatting.AQUA, "Admin-only commands are red"));
    }

    private static ItemStack entryItem(CommandCatalog.Entry e) {
        Item icon = switch (e.kind()) {
            case MENU -> Items.ENDER_EYE;
            case RUN -> e.admin() ? Items.REDSTONE : Items.DYE.lime();
            case FILL -> Items.WRITABLE_BOOK;
            case INFO -> Items.BOOK;
        };
        List<Component> lore = new ArrayList<>();
        for (String d : e.description()) lore.add(Gui.text(d, ChatFormatting.GRAY));
        if (e.admin()) lore.add(Gui.text("Admin", ChatFormatting.RED));
        String hint = switch (e.kind()) {
            case MENU -> "Click to open";
            case RUN -> "Click to run (the answer is in chat)";
            case FILL -> "Click to fill it in, in chat";
            case INFO -> "";
        };
        if (!hint.isEmpty()) {
            lore.add(Component.empty());
            lore.add(Gui.text(hint, ChatFormatting.GREEN));
        }
        return Gui.button(icon, Gui.text(e.usage(), e.admin() ? ChatFormatting.RED : ChatFormatting.YELLOW), lore);
    }

    private void use(CommandCatalog.Entry e) {
        switch (e.kind()) {
            case MENU -> runAsPlayer(e.command());
            case RUN -> {
                player.closeContainer();
                runAsPlayer(e.command());
            }
            case FILL -> {
                player.closeContainer();
                player.sendSystemMessage(Component.literal("Press T, then click: ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(e.usage()).withStyle(s -> s.withColor(ChatFormatting.YELLOW).withUnderlined(true)
                                .withClickEvent(new ClickEvent.SuggestCommand("/" + e.command()))
                                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Puts /" + e.command().trim() + " in your chat box"))))));
            }
            case INFO -> {}
        }
    }

    private void runAsPlayer(String command) {
        server().getCommands().performPrefixedCommand(source(), command);
    }

    // ------------------------------------------------------------------ quick actions

    private void drawActions() {
        List<AdminActions.Action> list = AdminActions.get(server()).all();
        for (int i = 0; i < Math.min(PER_PAGE, list.size()); i++) {
            AdminActions.Action a = list.get(i);
            boolean isArmed = armed == i;
            ItemStack item = Gui.button(isArmed ? Items.REDSTONE_BLOCK : Items.COMMAND_BLOCK,
                    Gui.text(isArmed ? "Click again to run " + a.name() : a.name(), isArmed ? ChatFormatting.RED : ChatFormatting.LIGHT_PURPLE),
                    List.of(Gui.text("/" + truncate(a.command(), 48), ChatFormatting.GRAY), Component.empty(),
                            Gui.text(isArmed ? "Runs as you, where you stand" : "Click twice to run", ChatFormatting.GREEN)));
            button(i, item, () -> runAction(a));
        }
        for (int i = PER_PAGE; i < guiSize; i++) set(i, Gui.filler());
        button(BACK, Gui.button(Items.ARROW, "Back", ChatFormatting.WHITE), () -> go(Page.MAIN));
        set(HELP, Gui.button(Items.BOOK, list.isEmpty() ? "No quick actions yet" : "Quick actions", ChatFormatting.LIGHT_PURPLE,
                "/mpadmin action add <name> <command>", "/mpadmin action remove <name>", "/mpadmin action list",
                "", "They run as you: your permissions,", "and ~ ~ ~ is where you stand."));
    }

    private void runAction(AdminActions.Action a) {
        player.closeContainer();
        runReported(source(), a);
    }

    /** Runs a quick action and tells the source whether it worked. */
    static void runReported(CommandSourceStack source, AdminActions.Action a) {
        MarketplaceCore.LOGGER.info("[admin] {} ran quick action {}: /{}", source.getTextName(), a.name(), a.command());
        CommandSourceStack s = source.withCallback((success, result) -> source.sendSystemMessage(success
                ? Component.literal(a.name() + ": done").withStyle(ChatFormatting.GREEN)
                : Component.literal(a.name() + ": FAILED (/" + a.command() + ")").withStyle(ChatFormatting.RED)));
        source.getServer().getCommands().performPrefixedCommand(s, a.command());
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }
}
