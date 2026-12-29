package com.marketplace.admin;

import com.mojang.brigadier.tree.CommandNode;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * The commands the admin panel and /commands list, by category. Each entry is checked against the
 * live command tree, so a category only shows what the viewer can actually use, and the Plots and
 * Aircraft categories only appear when those mods are installed.
 */
public final class CommandCatalog {
    private CommandCatalog() {}

    public enum Kind {
        /** Runs the command; it opens a menu. */
        MENU,
        /** Closes the panel and runs the command; the answer is in chat. */
        RUN,
        /** Closes the panel and puts the command in a chat button to fill in the rest. */
        FILL,
        /** Nothing to click: how-to text. */
        INFO
    }

    /**
     * {@code command}: what is run or filled in (no slash). {@code usage}: shown as the item's name.
     * {@code admin}: for admins only; /commands never lists these, even to ops.
     */
    public record Entry(Kind kind, String command, String usage, boolean admin, String... description) {}

    public record Category(String name, Item icon, List<Entry> entries) {}

    private static Entry menu(String cmd, String... desc) {
        return new Entry(Kind.MENU, cmd, "/" + cmd, false, desc);
    }

    private static Entry run(String cmd, boolean admin, String... desc) {
        return new Entry(Kind.RUN, cmd, "/" + cmd, admin, desc);
    }

    private static Entry fill(String cmd, String args, boolean admin, String... desc) {
        return new Entry(Kind.FILL, cmd + " ", "/" + cmd + " " + args, admin, desc);
    }

    private static Entry info(String title, boolean admin, String... desc) {
        return new Entry(Kind.INFO, "", title, admin, desc);
    }

    public static final List<Category> CATEGORIES = List.of(
            new Category("Economy", Items.GOLD_INGOT, List.of(
                    run("bal", false, "Your balance"),
                    fill("bal", "<player>", false, "Someone else's balance"),
                    run("baltop", false, "The richest players"),
                    fill("pay", "<player> <amount>", false, "Send money (amounts: 150, 30c, 2s, 1g5s)"),
                    fill("withdraw", "<amount>", false, "Take money out as coins"),
                    run("deposit", false, "Put every coin you carry back in your balance"),
                    fill("eco give", "<player> <amount>", true, "Add money to a balance (works offline)"),
                    fill("eco take", "<player> <amount>", true, "Remove money from a balance"),
                    fill("eco set", "<player> <amount>", true, "Set a balance"))),
            new Category("Shops & selling", Items.CHEST, List.of(
                    menu("shop", "The server shop: buy by category"),
                    menu("sell", "Sell items to the server"),
                    info("Chest shop", false, "Sneak-place a sign on a chest,", "write [Shop] on line 1,", "then right-click the sign."),
                    info("Admin shop", true, "Write [AdminShop] on any sign", "for an infinite-stock shop.", "(Admins only)"),
                    info("Coin Acceptor", false, "Place it, sneak + right-click with", "an empty hand to set the price.", "Paying it gives a redstone pulse."))),
            new Category("Auction & mail", Items.BELL, List.of(
                    menu("ah", "Browse the auction house"),
                    fill("ah sell", "<price>", false, "List the item in your hand"),
                    menu("mail", "Collect items waiting for you"))),
            new Category("Trades & homes", Items.COMPASS, List.of(
                    fill("trade", "<player>", false, "Ask someone to trade"),
                    run("trade accept", false, "Accept a trade request"),
                    run("trade deny", false, "Decline a trade request"),
                    run("homes", false, "List your homes (click one, then confirm)"),
                    fill("sethome", "[name]", false, "Set a home where you stand"),
                    fill("home", "[name]", false, "Teleport home: shows the fee and", "your balance, click [Confirm] to go"),
                    fill("delhome", "<name>", false, "Delete a home"),
                    run("spawn", false, "Teleport to spawn: shows the fee and", "your balance, click [Confirm] to go"))),
            new Category("Funds", Items.BEACON, List.of(
                    menu("fund", "Chip in to a server fund"),
                    run("fund list", false, "Every open fund and its progress"),
                    fill("fund info", "<name>", false, "One fund, its top givers and rewards"),
                    fill("fund give", "<name> <amount>", false, "Chip in from chat"),
                    fill("fund create", "<name> <goal> [description]", true, "Open a new fund"),
                    fill("fund reward", "<name> add <command>", true, "Save a reward command", "(or: <name> remove <n>, <name> list)"),
                    fill("fund run", "<name>", true, "Run a met fund's rewards, as you, here", "(shows the commands, then [Confirm])"),
                    fill("fund setgoal", "<name> <goal>", true, "Change a fund's goal"),
                    fill("fund cancel", "<name>", true, "Close a fund and refund everyone"))),
            new Category("Plots", Items.GRASS_BLOCK, List.of(
                    run("plot", false, "Plot help"),
                    run("plot forsale", false, "Plots you can buy"),
                    run("plot list", false, "Your plots"),
                    run("plot info", false, "The plot you're standing in"),
                    fill("plot buy", "[id]", false, "Buy a plot"),
                    run("plot sell", false, "Sell your plot back to the server"),
                    fill("plot trust", "<player>", false, "Let someone build in your plot"),
                    fill("plot untrust", "<name>", false, "Remove a trusted builder"),
                    run("plot trusted", false, "Who can build in your plot"),
                    run("plot border", false, "Show or hide your plot border"),
                    run("market wand", true, "Get the selection wand"),
                    run("market list", true, "Every market"),
                    run("market bypass", true, "Toggle building anywhere in markets"),
                    fill("market create", "<name>", true, "Make a market from your selection"),
                    fill("market delete", "<name>", true, "Delete a market"),
                    fill("plot create", "<price>", true, "Make a plot from your selection"),
                    fill("plot create", "<price> full", true, "Make a plot from your selection's", "X and Z, from bedrock to build limit"),
                    fill("plot delete", "<id>", true, "Delete a plot"),
                    fill("plot setprice", "<id> <price>", true, "Change a plot's price"),
                    fill("plot snapshot", "<id>", true, "Retake a plot's reset snapshot"))),
            new Category("Aircraft", Items.ELYTRA, List.of(
                    menu("aircraftdealer", "Buy aircraft, parts and insurance"),
                    run("aircraft list", false, "Your aircraft and where they are"),
                    fill("aircraft trust", "<player>", false, "Let someone use all your aircraft"),
                    fill("aircraft untrust", "<player>", false, "Take that back"),
                    fill("aircraft transfer", "<player>", false, "Give away the aircraft you hold,", "ride or look at"),
                    run("aircraftdealer armed unlock", true, "Put armed aircraft and weapons on sale", "(announced to everyone)"),
                    run("aircraftdealer armed lock", true, "Stop selling them"))));

    /**
     * Whether the viewer can use the entry: every literal word of its command must exist in the
     * command tree and pass that node's permission check. INFO entries are always shown.
     */
    public static boolean available(MinecraftServer server, CommandSourceStack source, Entry e) {
        if (e.kind() == Kind.INFO) return true;
        CommandNode<CommandSourceStack> node = server.getCommands().getDispatcher().getRoot();
        for (String word : e.command().trim().split(" ")) {
            CommandNode<CommandSourceStack> child = node.getChild(word);
            if (child == null || !child.canUse(source)) return false;
            node = child;
        }
        return true;
    }

    public static List<Entry> visible(MinecraftServer server, CommandSourceStack source, Category c) {
        return c.entries().stream().filter(e -> available(server, source, e)).toList();
    }

    /** A category is shown if anything in it, other than how-to text, can be used. */
    public static boolean shown(MinecraftServer server, CommandSourceStack source, Category c) {
        return c.entries().stream().anyMatch(e -> e.kind() != Kind.INFO && available(server, source, e));
    }
}
