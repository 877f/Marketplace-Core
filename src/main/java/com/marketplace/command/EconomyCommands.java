package com.marketplace.command;

import com.marketplace.Config;
import com.marketplace.Perms;
import com.marketplace.economy.Economy;
import com.marketplace.economy.EconomyData;
import com.marketplace.economy.Money;
import com.marketplace.item.Coins;
import com.marketplace.item.CoinPouchItem;
import com.marketplace.sell.SellMenu;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class EconomyCommands {
    private static final SimpleCommandExceptionType BAD_AMOUNT = new SimpleCommandExceptionType(
            Component.literal("Invalid amount. Examples: 150, 30c, 2s, 1g5s"));
    private static final SimpleCommandExceptionType UNKNOWN_PLAYER = new SimpleCommandExceptionType(
            Component.literal("Unknown player."));
    private static final int PAGE_SIZE = 10;

    private EconomyCommands() {}

    private static final SuggestionProvider<CommandSourceStack> PLAYERS = (ctx, b) -> {
        List<String> names = new ArrayList<>(ctx.getSource().getServer().getPlayerList().getPlayerNamesArray().length);
        names.addAll(List.of(ctx.getSource().getServer().getPlayerList().getPlayerNamesArray()));
        for (String n : EconomyData.get(ctx.getSource().getServer()).knownNames()) {
            if (!names.contains(n)) names.add(n);
        }
        return SharedSuggestionProvider.suggest(names, b);
    };

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();

        for (String name : new String[] {"bal", "balance"}) {
            d.register(Commands.literal(name)
                    .requires(s -> Perms.has(s, Perms.BAL))
                    .executes(EconomyCommands::balSelf)
                    .then(Commands.argument("player", StringArgumentType.word())
                            .requires(s -> Perms.has(s, Perms.BAL_OTHERS))
                            .suggests(PLAYERS)
                            .executes(EconomyCommands::balOther)));
        }

        for (String name : new String[] {"baltop", "topbal"}) {
            d.register(Commands.literal(name)
                    .requires(s -> Perms.has(s, Perms.BALTOP))
                    .executes(ctx -> baltop(ctx, 1))
                    .then(Commands.argument("page", IntegerArgumentType.integer(1))
                            .executes(ctx -> baltop(ctx, IntegerArgumentType.getInteger(ctx, "page")))));
        }

        d.register(Commands.literal("pay")
                .requires(s -> Perms.has(s, Perms.PAY))
                .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
                        .then(Commands.argument("amount", StringArgumentType.word())
                                .executes(EconomyCommands::pay))));

        d.register(Commands.literal("withdraw")
                .requires(s -> Perms.has(s, Perms.WITHDRAW))
                .then(Commands.argument("amount", StringArgumentType.word())
                        .executes(EconomyCommands::withdraw)));

        d.register(Commands.literal("deposit")
                .requires(s -> Perms.has(s, Perms.DEPOSIT))
                .executes(EconomyCommands::deposit));

        d.register(Commands.literal("sell")
                .requires(s -> Perms.has(s, Perms.SELL))
                .executes(ctx -> {
                    SellMenu.open(ctx.getSource().getPlayerOrException());
                    return 1;
                }));

        d.register(Commands.literal("eco")
                .requires(s -> Perms.has(s, Perms.ADMIN_ECO))
                .then(ecoAction("give"))
                .then(ecoAction("take"))
                .then(ecoAction("set")));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> ecoAction(String action) {
        return Commands.literal(action)
                .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
                        .then(Commands.argument("amount", StringArgumentType.word())
                                .executes(ctx -> eco(ctx, action))));
    }

    // ------------------------------------------------------------------ helpers

    private static long amount(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        long a = Money.parse(StringArgumentType.getString(ctx, "amount"));
        if (a < 0) throw BAD_AMOUNT.create();
        return a;
    }

    /** Resolves an online player first, then anyone who has ever joined. */
    private static UUID target(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        String name = StringArgumentType.getString(ctx, "player");
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return online.getUUID();
        UUID id = EconomyData.get(server).findByName(name);
        if (id == null) throw UNKNOWN_PLAYER.create();
        return id;
    }

    private static void ok(CommandSourceStack s, String msg) {
        s.sendSuccess(() -> Component.literal(msg).withStyle(ChatFormatting.GREEN), false);
    }

    private static void fail(CommandSourceStack s, String msg) {
        s.sendFailure(Component.literal(msg));
    }

    // ------------------------------------------------------------------ commands

    private static int balSelf(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        long bal = Economy.balance(ctx.getSource().getServer(), p.getUUID());
        ctx.getSource().sendSuccess(() -> Component.literal("Balance: ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(Money.format(bal)).withStyle(ChatFormatting.GOLD)), false);
        return 1;
    }

    private static int balOther(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        UUID id = target(ctx);
        long bal = Economy.balance(server, id);
        String name = EconomyData.get(server).getName(id);
        ctx.getSource().sendSuccess(() -> Component.literal(name + "'s balance: ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(Money.format(bal)).withStyle(ChatFormatting.GOLD)), false);
        return 1;
    }

    private static int baltop(CommandContext<CommandSourceStack> ctx, int page) {
        MinecraftServer server = ctx.getSource().getServer();
        EconomyData data = EconomyData.get(server);
        boolean hideOps = Config.BALTOP_HIDE_OPS.get();
        List<Map.Entry<UUID, Long>> entries = new ArrayList<>();
        for (Map.Entry<UUID, Long> e : data.balances().entrySet()) {
            if (hideOps && isOp(server, e.getKey())) continue;
            entries.add(e);
        }
        entries.sort(Map.Entry.<UUID, Long>comparingByValue(Comparator.reverseOrder()));
        int pages = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int p = Math.min(page, pages);
        long total = entries.stream().mapToLong(Map.Entry::getValue).sum();

        CommandSourceStack s = ctx.getSource();
        s.sendSuccess(() -> Component.literal("--- Richest players (page " + p + "/" + pages + ") ---").withStyle(ChatFormatting.YELLOW), false);
        for (int i = (p - 1) * PAGE_SIZE; i < Math.min(entries.size(), p * PAGE_SIZE); i++) {
            Map.Entry<UUID, Long> e = entries.get(i);
            int rank = i + 1;
            s.sendSuccess(() -> Component.literal(rank + ". ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(data.getName(e.getKey()) + " ").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(Money.format(e.getValue())).withStyle(ChatFormatting.GOLD)), false);
        }
        s.sendSuccess(() -> Component.literal("Server total: " + Money.format(total)).withStyle(ChatFormatting.DARK_GRAY), false);
        return 1;
    }

    private static boolean isOp(MinecraftServer server, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        return p != null && p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    private static int pay(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        UUID to = target(ctx);
        long amount = amount(ctx);
        if (amount <= 0) throw BAD_AMOUNT.create();
        if (to.equals(p.getUUID())) {
            fail(ctx.getSource(), "You can't pay yourself.");
            return 0;
        }
        if (!Economy.has(server, p.getUUID(), amount)) {
            fail(ctx.getSource(), "You don't have " + Money.format(amount) + ".");
            return 0;
        }
        if (!Economy.transfer(server, p.getUUID(), to, amount, "pay")) {
            fail(ctx.getSource(), "Payment was blocked.");
            return 0;
        }
        String toName = EconomyData.get(server).getName(to);
        ok(ctx.getSource(), "Sent " + Money.format(amount) + " to " + toName + ".");
        Economy.notify(server, to, p.getScoreboardName() + " sent you " + Money.format(amount) + ".");
        return 1;
    }

    private static int withdraw(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        long amount = amount(ctx);
        if (amount <= 0) throw BAD_AMOUNT.create();
        if (!Economy.has(server, p.getUUID(), amount)) {
            fail(ctx.getSource(), "You don't have " + Money.format(amount) + ".");
            return 0;
        }
        if (!Coins.fits(p, amount)) {
            fail(ctx.getSource(), "Not enough empty inventory slots for that many coins.");
            return 0;
        }
        if (!Economy.withdraw(server, p.getUUID(), amount, "coin_withdraw")) {
            fail(ctx.getSource(), "Withdrawal was blocked.");
            return 0;
        }
        Coins.give(p, amount);
        ok(ctx.getSource(), "Withdrew " + Money.format(amount) + " as coins.");
        return 1;
    }

    private static int deposit(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        long total = Coins.takeLooseCoins(p);
        Inventory inv = p.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack s = inv.getItem(i);
            if (s.getItem() instanceof CoinPouchItem) {
                total += CoinPouchItem.getCoins(s);
                CoinPouchItem.setCoins(s, 0);
            }
        }
        if (total == 0) {
            fail(ctx.getSource(), "You have no coins to deposit.");
            return 0;
        }
        if (!Economy.deposit(server, p.getUUID(), total, "coin_deposit")) {
            Coins.give(p, total);
            fail(ctx.getSource(), "Deposit was blocked; your coins were returned.");
            return 0;
        }
        ok(ctx.getSource(), "Deposited " + Money.format(total) + ". Balance: " + Money.format(Economy.balance(server, p.getUUID())));
        return 1;
    }

    private static int eco(CommandContext<CommandSourceStack> ctx, String action) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        UUID id = target(ctx);
        long amount = amount(ctx);
        String name = EconomyData.get(server).getName(id);
        boolean done = switch (action) {
            case "give" -> Economy.deposit(server, id, amount, "admin_give");
            case "take" -> Economy.withdraw(server, id, Math.min(amount, Economy.balance(server, id)), "admin_take");
            default -> Economy.set(server, id, amount, "admin_set");
        };
        if (!done) {
            fail(ctx.getSource(), "That change was blocked.");
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(name + "'s balance is now " + Money.format(Economy.balance(server, id)) + ".")
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }
}
