package com.marketplace.test;

import com.marketplace.MarketplaceCore;
import com.marketplace.admin.CommandCatalog;
import com.marketplace.admin.CommandCatalog.Category;
import com.marketplace.admin.CommandCatalog.Entry;
import com.marketplace.admin.CommandCatalog.Kind;
import com.marketplace.command.CommandList;
import com.marketplace.test.EconPlanGameTests.TestPlayer;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.Permissions;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * /commands and plain /help: every player can run them, the list never has admin entries (not even
 * for ops), only the sender gets it, and /help &lt;command&gt; still works like vanilla. The Plots and
 * Aircraft lines are checked against whether those mods' commands exist, so the same tests pass with
 * Core alone and inside the Plots and Aircraft suites.
 */
final class CommandListGameTests {
    static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, MarketplaceCore.MODID);

    static final Map<String, Consumer<GameTestHelper>> TESTS = Map.of(
            "commands_non_op", CommandListGameTests::nonOp,
            "commands_no_admin_entries", CommandListGameTests::noAdminEntries,
            "commands_only_sender", CommandListGameTests::onlySender,
            "commands_help_same_list", CommandListGameTests::helpSameList,
            "commands_help_command", CommandListGameTests::helpCommand);

    static {
        TESTS.forEach((name, fn) -> FUNCTIONS.register(name, () -> fn));
    }

    /** The separator between entries in a line. */
    private static final String D = " \u00b7 ";

    private CommandListGameTests() {}

    // ------------------------------------------------------------------ helpers

    private static void run(TestPlayer p, String command) {
        p.level().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), command);
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher(GameTestHelper h) {
        return h.getLevel().getServer().getCommands().getDispatcher();
    }

    private static void op(TestPlayer p) {
        p.level().getServer().getPlayerList().op(p.nameAndId(), Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
    }

    /** The chat as lines of plain text. */
    private static List<String> lines(TestPlayer p) {
        return p.chat.stream().map(Component::getString).toList();
    }

    /** Every piece of text in the chat with no children: the clickable entries, separators, names. */
    private static List<Component> leaves(TestPlayer p) {
        List<Component> out = new ArrayList<>();
        for (Component c : p.chat) leaves(c, out);
        return out;
    }

    private static void leaves(Component c, List<Component> out) {
        if (c.getSiblings().isEmpty()) out.add(c);
        for (Component s : c.getSiblings()) leaves(s, out);
    }

    private static Component entry(GameTestHelper h, TestPlayer p, String label) {
        for (Component c : leaves(p)) if (c.getString().equals(label)) return c;
        h.fail(Component.literal("no \"" + label + "\" in the list: " + lines(p)));
        return null;
    }

    private static String hover(Component c) {
        return c.getStyle().getHoverEvent() instanceof HoverEvent.ShowText t ? t.value().getString() : "";
    }

    /** What clicking it does: "run /x", "fill /x " or "none". */
    private static String click(Component c) {
        ClickEvent e = c.getStyle().getClickEvent();
        if (e instanceof ClickEvent.RunCommand r) return "run " + r.command();
        if (e instanceof ClickEvent.SuggestCommand s) return "fill " + s.command();
        return e == null ? "none" : e.toString();
    }

    /** What clicking the entry should do. */
    private static String expectedClick(Entry e) {
        return switch (e.kind()) {
            case RUN, MENU -> "run /" + e.command().trim();
            case FILL -> "fill /" + e.command();
            case INFO -> "none";
        };
    }

    private static List<String> clicks(TestPlayer p) {
        return leaves(p).stream().map(CommandListGameTests::click).filter(s -> !s.equals("none")).toList();
    }

    private static boolean hasTranslation(Component c, String key) {
        if (c.getContents() instanceof TranslatableContents t && t.getKey().equals(key)) return true;
        return c.getSiblings().stream().anyMatch(s -> hasTranslation(s, key));
    }

    // ------------------------------------------------------------------ tests

    /**
     * A survival player who is not an op runs /commands: a header, then one line per category with
     * the commands they can use. Clicks run RUN and MENU entries and fill FILL ones; the how-to
     * entries have hover text and no click.
     */
    private static void nonOp(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TestPlayer p = EconPlanGameTests.join(h, "L");
        CommandSourceStack source = p.createCommandSourceStack();
        h.assertTrue(!p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER), "the player is not an op");
        CommandNode<CommandSourceStack> node = dispatcher(h).getRoot().getChild("commands");
        h.assertTrue(node != null && node.canUse(source), "/commands is there and the player may use it");

        p.chat.clear();
        run(p, "commands");
        List<String> lines = lines(p);
        long categories = CommandCatalog.CATEGORIES.stream().filter(c -> !CommandList.entries(server, source, c).isEmpty()).count();
        h.assertTrue(lines.size() == 1 + categories && lines.get(0).startsWith("Commands"),
                "a header and one line per category (" + categories + "), got " + lines);
        h.assertTrue(lines.contains("Economy: /bal" + D + "<player>" + D + "/baltop" + D + "/pay" + D + "/withdraw" + D + "/deposit"), "economy line, got " + lines);
        h.assertTrue(lines.contains("Shops & selling: /shop" + D + "/sell" + D + "Chest shop" + D + "Coin Acceptor"), "shops line, got " + lines);
        h.assertTrue(lines.contains("Auction & mail: /ah" + D + "sell" + D + "/mail"), "auction line, got " + lines);
        h.assertTrue(lines.contains("Trades & homes: /trade" + D + "accept" + D + "deny" + D + "/homes" + D + "/sethome" + D + "/home" + D + "/delhome" + D + "/spawn"),
                "trades line, got " + lines);
        h.assertTrue(lines.contains("Funds: /fund" + D + "list" + D + "info" + D + "give"), "funds line, got " + lines);

        h.assertTrue(click(entry(h, p, "/bal")).equals("run /bal"), "RUN: /bal runs");
        h.assertTrue(click(entry(h, p, "<player>")).equals("fill /bal "), "FILL: /bal <player> goes in the chat box");
        h.assertTrue(click(entry(h, p, "/shop")).equals("run /shop"), "MENU: /shop runs");
        Component pay = entry(h, p, "/pay");
        h.assertTrue(click(pay).equals("fill /pay "), "FILL: /pay goes in the chat box, got " + click(pay));
        h.assertTrue(hover(pay).equals("/pay <player> <amount>\nSend money (amounts: 150, 30c, 2s, 1g5s)\nClick to put it in the chat box"),
                "/pay hover shows the usage, description and what a click does, got [" + hover(pay) + "]");
        h.assertTrue(hover(entry(h, p, "/homes")).startsWith("/homes\nList your homes") && hover(entry(h, p, "/homes")).endsWith("Click to run"),
                "/homes hover, got [" + hover(entry(h, p, "/homes")) + "]");
        Component chest = entry(h, p, "Chest shop");
        h.assertTrue(click(chest).equals("none") && hover(chest).contains("write [Shop] on line 1"),
                "the chest shop how-to has hover text and no click, got " + click(chest) + " [" + hover(chest) + "]");
        h.succeed();
    }

    /**
     * An op runs /commands and /help: the catalog lets an op see the admin entries, but the list
     * leaves every one of them out (Admin shop included) and has every other entry, with the right
     * click. The Plots and Aircraft lines are there only when their commands are.
     */
    private static void noAdminEntries(GameTestHelper h) {
        MinecraftServer server = h.getLevel().getServer();
        TestPlayer admin = EconPlanGameTests.join(h, "O");
        op(admin);
        try {
            CommandSourceStack source = admin.createCommandSourceStack();
            h.assertTrue(CommandCatalog.visible(server, source, CommandCatalog.CATEGORIES.get(0)).stream()
                    .anyMatch(e -> e.command().startsWith("eco give")), "the op can use /eco give");
            for (String command : List.of("commands", "help")) {
                admin.chat.clear();
                run(admin, command);
                List<String> clicks = clicks(admin);
                String text = String.join("\n", lines(admin));
                List<String> hovers = leaves(admin).stream().map(CommandListGameTests::hover).toList();
                for (Category c : CommandCatalog.CATEGORIES) {
                    for (Entry e : CommandCatalog.visible(server, source, c)) {
                        if (e.admin()) {
                            h.assertTrue(e.kind() == Kind.INFO || !clicks.contains(expectedClick(e)),
                                    "/" + command + " leaves out the admin entry " + e.usage());
                            h.assertTrue(hovers.stream().noneMatch(s -> s.startsWith(e.usage())),
                                    "/" + command + " has no hover for the admin entry " + e.usage());
                        } else if (e.kind() != Kind.INFO && !CommandList.entries(server, source, c).isEmpty()) {
                            h.assertTrue(clicks.contains(expectedClick(e)), "/" + command + " lists " + e.usage() + " (" + expectedClick(e) + ")");
                        }
                    }
                }
                h.assertTrue(!text.contains("Admin shop") && hovers.stream().noneMatch(s -> s.contains("[AdminShop]")),
                        "/" + command + " has no Admin shop how-to: " + text);
                h.assertTrue(clicks.stream().noneMatch(s -> s.startsWith("fill /eco") || s.startsWith("fill /fund create")
                        || s.startsWith("run /market") || s.startsWith("fill /plot create")), "/" + command + " has no admin clicks: " + clicks);
                var root = dispatcher(h).getRoot();
                boolean plots = root.getChild("plot") != null;
                boolean aircraft = root.getChild("aircraftdealer") != null
                        || root.getChild("aircraft") != null && root.getChild("aircraft").getChild("list") != null;
                h.assertTrue(text.contains("\nPlots: ") == plots, "/" + command + ": Plots line only with Marketplace Plots (installed: " + plots + ")");
                h.assertTrue(text.contains("\nAircraft: ") == aircraft,
                        "/" + command + ": Aircraft line only with Marketplace Aircraft (installed: " + aircraft + ")");
                if (plots) h.assertTrue(text.contains("Plots: /plot" + D + "forsale" + D + "list" + D + "info" + D + "buy" + D + "sell" + D + "trust" + D + "untrust" + D + "trusted" + D + "border"),
                        "plots line: " + text);
            }
        } finally {
            server.getPlayerList().deop(admin.nameAndId());
        }
        h.succeed();
    }

    /** A runs /commands and /help; an op and another player get nothing, not even an admin echo. */
    private static void onlySender(GameTestHelper h) {
        TestPlayer a = EconPlanGameTests.join(h, "S"), opB = EconPlanGameTests.join(h, "S"), c = EconPlanGameTests.join(h, "S");
        op(opB);
        try {
            a.chat.clear();
            opB.chat.clear();
            c.chat.clear();
            run(a, "commands");
            int first = a.chat.size();
            run(a, "help");
            h.assertTrue(first > 1 && a.chat.size() == 2 * first, "A got the list twice, got " + lines(a));
            h.assertTrue(opB.chat.isEmpty(), "the op got nothing: " + lines(opB));
            h.assertTrue(c.chat.isEmpty(), "the other player got nothing: " + lines(c));
        } finally {
            h.getLevel().getServer().getPlayerList().deop(opB.nameAndId());
        }
        h.succeed();
    }

    /** Plain /help gives the player the same list as /commands, clicks and hovers included. */
    private static void helpSameList(GameTestHelper h) {
        TestPlayer p = EconPlanGameTests.join(h, "H");
        p.chat.clear();
        run(p, "commands");
        List<Component> commands = List.copyOf(p.chat);
        p.chat.clear();
        run(p, "help");
        h.assertTrue(!commands.isEmpty() && commands.equals(p.chat), "/help matches /commands: " + lines(p));
        h.assertTrue(lines(p).stream().noneMatch(s -> s.startsWith("/help")), "not vanilla's list: " + lines(p));
        h.succeed();
    }

    /** /help <command> is vanilla's: usage lines for that command, and an error for an unknown one. */
    private static void helpCommand(GameTestHelper h) {
        TestPlayer p = EconPlanGameTests.join(h, "U");
        CommandSourceStack source = p.createCommandSourceStack();
        CommandDispatcher<CommandSourceStack> d = dispatcher(h);
        CommandNode<CommandSourceStack> help = d.getRoot().getChild("help");
        h.assertTrue(help != null && help.getChild("command") != null, "/help still has its <command> argument");

        for (String name : List.of("bal", "home", "pay")) {
            List<String> expected = d.getSmartUsage(d.getRoot().getChild(name), source).values().stream().map(u -> "/" + name + " " + u).toList();
            p.chat.clear();
            run(p, "help " + name);
            h.assertTrue(!expected.isEmpty() && lines(p).equals(expected), "/help " + name + ": expected " + expected + ", got " + lines(p));
        }
        p.chat.clear();
        run(p, "help help");
        h.assertTrue(lines(p).equals(List.of("/help [<command>]")), "/help help shows /help's own usage, got " + lines(p));

        p.chat.clear();
        run(p, "help notarealcommand");
        h.assertTrue(p.chat.stream().anyMatch(c -> hasTranslation(c, "commands.help.failed")), "unknown command error, got " + lines(p));
        h.succeed();
    }
}
