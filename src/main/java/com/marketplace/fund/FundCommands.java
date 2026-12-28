package com.marketplace.fund;

import com.marketplace.Perms;
import com.marketplace.economy.Money;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * /fund [list|info|give] for everyone; create, setgoal, reward, run and cancel for admins
 * (marketplace.admin.fund, OP level 2 by default).
 */
public final class FundCommands {
    private FundCommands() {}

    private static final SuggestionProvider<CommandSourceStack> FUNDS = (ctx, b) ->
            SharedSuggestionProvider.suggest(FundData.get(ctx.getSource().getServer()).all().stream().map(f -> f.name), b);

    private static boolean admin(CommandSourceStack s) {
        return Perms.has(s, Perms.ADMIN_FUND);
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("fund").requires(s -> Perms.has(s, Perms.FUND))
                .executes(FundCommands::open)
                .then(Commands.literal("list").executes(FundCommands::list))
                .then(Commands.literal("info")
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(FUNDS).executes(FundCommands::info)))
                .then(Commands.literal("give")
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(FUNDS)
                                .then(Commands.argument("amount", StringArgumentType.word()).executes(FundCommands::give))))
                // ---- admin
                .then(Commands.literal("create").requires(FundCommands::admin)
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("goal", StringArgumentType.word())
                                        .executes(ctx -> create(ctx, ""))
                                        .then(Commands.argument("description", StringArgumentType.greedyString())
                                                .executes(ctx -> create(ctx, StringArgumentType.getString(ctx, "description")))))))
                .then(Commands.literal("setgoal").requires(FundCommands::admin)
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(FUNDS)
                                .then(Commands.argument("goal", StringArgumentType.word()).executes(FundCommands::setGoal))))
                .then(Commands.literal("reward").requires(FundCommands::admin)
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(FUNDS)
                                .executes(FundCommands::rewardList)
                                .then(Commands.literal("list").executes(FundCommands::rewardList))
                                .then(Commands.literal("add")
                                        .then(Commands.argument("command", StringArgumentType.greedyString()).executes(FundCommands::rewardAdd)))
                                .then(Commands.literal("remove")
                                        .then(Commands.argument("number", IntegerArgumentType.integer(1)).executes(FundCommands::rewardRemove)))))
                .then(Commands.literal("run").requires(FundCommands::admin)
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(FUNDS)
                                .executes(ctx -> run(ctx, false))
                                .then(Commands.literal("confirm").executes(ctx -> run(ctx, true)))))
                .then(Commands.literal("cancel").requires(FundCommands::admin)
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(FUNDS)
                                .executes(ctx -> cancel(ctx, false))
                                .then(Commands.literal("confirm").executes(ctx -> cancel(ctx, true))))));
    }

    // ------------------------------------------------------------------ everyone

    private static int open(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) return list(ctx);
        FundMenu.open(p);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        var funds = FundData.get(src.getServer()).all();
        if (funds.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No funds are open right now.").withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        src.sendSuccess(() -> Component.literal("Server funds:").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), false);
        for (Fund f : funds) {
            MutableComponent line = Component.literal(" " + f.name + " ").withStyle(ChatFormatting.YELLOW)
                    .append(Funds.progressBar(f, 10))
                    .append(Component.literal(" " + Money.format(f.raised()) + " / " + Money.format(f.goal) + " ").withStyle(ChatFormatting.GRAY));
            line.append(f.isMet()
                    ? Component.literal("Goal reached").withStyle(ChatFormatting.GREEN)
                    : Funds.button("[Info]", ChatFormatting.AQUA, "/fund info " + f.name, "Details and how to chip in"));
            src.sendSuccess(() -> line, false);
        }
        return funds.size();
    }

    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Fund f = fund(ctx);
        if (f == null) return 0;
        src.sendSuccess(() -> Component.literal(f.name).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), false);
        if (!f.description.isEmpty()) src.sendSuccess(() -> Component.literal(f.description).withStyle(ChatFormatting.GRAY), false);
        src.sendSuccess(() -> Funds.progressBar(f, 20).copy()
                .append(Component.literal(" " + Money.format(f.raised()) + " of " + Money.format(f.goal)).withStyle(ChatFormatting.GRAY)), false);
        List<Fund.Contribution> top = f.top();
        if (!top.isEmpty()) {
            StringBuilder sb = new StringBuilder("Top: ");
            for (int i = 0; i < Math.min(5, top.size()); i++) {
                if (i > 0) sb.append(", ");
                sb.append(top.get(i).name()).append(" ").append(Money.format(top.get(i).amount()));
            }
            if (top.size() > 5) sb.append(" (+").append(top.size() - 5).append(" more)");
            src.sendSuccess(() -> Component.literal(sb.toString()).withStyle(ChatFormatting.GRAY), false);
        }
        ServerPlayer p = src.getPlayer();
        if (p != null && f.given(p.getUUID()) > 0) {
            src.sendSuccess(() -> Component.literal("You gave " + Money.format(f.given(p.getUUID())) + ".").withStyle(ChatFormatting.GREEN), false);
        }
        if (f.isMet()) {
            src.sendSuccess(() -> Component.literal("Goal reached! Waiting for an admin to deliver the reward.").withStyle(ChatFormatting.GREEN), false);
        } else {
            src.sendSuccess(() -> Component.literal("Chip in: /fund give " + f.name + " <amount>, or use /fund").withStyle(ChatFormatting.YELLOW), false);
        }
        if (admin(src)) showRewards(src, f);
        return 1;
    }

    private static int give(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        Fund f = fund(ctx);
        if (f == null) return 0;
        long amount = Money.parse(StringArgumentType.getString(ctx, "amount"));
        if (amount <= 0) {
            ctx.getSource().sendFailure(Component.literal("Invalid amount. Examples: 150, 30c, 2s, 1g5s"));
            return 0;
        }
        return Funds.contribute(ctx.getSource().getServer(), p, f, amount) > 0 ? 1 : 0;
    }

    // ------------------------------------------------------------------ admin

    private static int create(CommandContext<CommandSourceStack> ctx, String description) {
        CommandSourceStack src = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        if (!Funds.validName(name)) {
            src.sendFailure(Component.literal("Fund names are 1-" + Funds.MAX_NAME + " letters, numbers, - or _."));
            return 0;
        }
        FundData data = FundData.get(src.getServer());
        if (data.get(name) != null) {
            src.sendFailure(Component.literal("There is already a fund called " + data.get(name).name + "."));
            return 0;
        }
        long goal = Money.parse(StringArgumentType.getString(ctx, "goal"));
        if (goal <= 0) {
            src.sendFailure(Component.literal("Invalid goal. Examples: 500, 50s, 25g"));
            return 0;
        }
        if (description.length() > Funds.MAX_DESCRIPTION) {
            src.sendFailure(Component.literal("Keep the description under " + Funds.MAX_DESCRIPTION + " characters."));
            return 0;
        }
        Fund f = new Fund(name, description.trim(), goal);
        data.add(f);
        src.sendSuccess(() -> Component.literal("Fund " + name + " created with a goal of " + Money.format(goal) + ". ")
                .withStyle(ChatFormatting.GREEN)
                .append(Component.literal("Add reward commands with /fund reward " + name + " add <command>.").withStyle(ChatFormatting.GRAY)), true);
        src.getServer().getPlayerList().broadcastSystemMessage(Component.literal("A new server fund is open: " + name
                + (f.description.isEmpty() ? "" : " - " + f.description) + " (goal " + Money.format(goal) + "). ")
                .withStyle(ChatFormatting.GOLD)
                .append(Funds.button("[Chip in]", ChatFormatting.GREEN, "/fund", "Open the funds menu")), false);
        return 1;
    }

    private static int setGoal(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Fund f = fund(ctx);
        if (f == null) return 0;
        long goal = Money.parse(StringArgumentType.getString(ctx, "goal"));
        if (goal <= 0) {
            src.sendFailure(Component.literal("Invalid goal. Examples: 500, 50s, 25g"));
            return 0;
        }
        if (goal < f.raised()) {
            src.sendFailure(Component.literal(f.name + " has already raised " + Money.format(f.raised()) + "; the goal can't be lower than that."));
            return 0;
        }
        boolean wasMet = f.isMet();
        f.goal = goal;
        FundData.get(src.getServer()).setDirty();
        src.sendSuccess(() -> Component.literal(f.name + "'s goal is now " + Money.format(goal) + ".").withStyle(ChatFormatting.GREEN), true);
        if (!wasMet && f.isMet()) {
            src.sendSuccess(() -> Component.literal("That's already been raised: the fund is ready. ").withStyle(ChatFormatting.YELLOW)
                    .append(Funds.button("[Run reward]", ChatFormatting.GREEN, "/fund run " + f.name, "Shows the reward commands and asks you to confirm")), false);
        }
        return 1;
    }

    private static int rewardList(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Fund f = fund(ctx);
        if (f == null) return 0;
        showRewards(ctx.getSource(), f);
        return f.rewards.size();
    }

    private static void showRewards(CommandSourceStack src, Fund f) {
        if (f.rewards.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No reward commands yet. Add one: /fund reward " + f.name + " add <command>")
                    .withStyle(ChatFormatting.GRAY), false);
            return;
        }
        src.sendSuccess(() -> Component.literal("Reward commands (run in order by /fund run):").withStyle(ChatFormatting.YELLOW), false);
        for (int i = 0; i < f.rewards.size(); i++) {
            int n = i + 1;
            String cmd = f.rewards.get(i);
            src.sendSuccess(() -> Component.literal(" " + n + ". /" + cmd + " ").withStyle(ChatFormatting.WHITE)
                    .append(Funds.button("[x]", ChatFormatting.RED, "/fund reward " + f.name + " remove " + n, "Remove this command")), false);
        }
    }

    private static int rewardAdd(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Fund f = fund(ctx);
        if (f == null) return 0;
        String command = StringArgumentType.getString(ctx, "command").trim();
        if (command.startsWith("/")) command = command.substring(1);
        if (command.isEmpty()) {
            src.sendFailure(Component.literal("Give the command to run, e.g. /fund reward " + f.name + " add setblock 0 64 0 minecraft:beacon"));
            return 0;
        }
        // Check it parses for the admin adding it, so typos show up now and not when the reward runs.
        MinecraftServer server = src.getServer();
        ParseResults<CommandSourceStack> parse = server.getCommands().getDispatcher().parse(command, src);
        CommandSyntaxException error = Commands.getParseException(parse);
        if (error != null) {
            src.sendFailure(Component.literal("That command doesn't work: " + error.getMessage()));
            return 0;
        }
        if (command.split(" ", 2)[0].equalsIgnoreCase("fund")) {
            src.sendFailure(Component.literal("A reward can't run /fund itself."));
            return 0;
        }
        f.rewards.add(command);
        FundData.get(server).setDirty();
        String added = command;
        src.sendSuccess(() -> Component.literal("Added reward " + f.rewards.size() + " to " + f.name + ": /" + added)
                .withStyle(ChatFormatting.GREEN), true);
        return f.rewards.size();
    }

    private static int rewardRemove(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Fund f = fund(ctx);
        if (f == null) return 0;
        int n = IntegerArgumentType.getInteger(ctx, "number");
        if (n > f.rewards.size()) {
            src.sendFailure(Component.literal(f.name + " has " + f.rewards.size() + " reward command(s)."));
            return 0;
        }
        String removed = f.rewards.remove(n - 1);
        FundData.get(src.getServer()).setDirty();
        src.sendSuccess(() -> Component.literal("Removed reward " + n + ": /" + removed).withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int run(CommandContext<CommandSourceStack> ctx, boolean confirmed) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Fund f = fund(ctx);
        if (f == null) return 0;
        if (!confirmed) {
            if (!f.isMet()) {
                src.sendFailure(Component.literal(f.name + " still needs " + Money.format(f.remaining()) + "."));
                return 0;
            }
            Funds.sendRunPrompt(src, f);
            return 1;
        }
        return Funds.runReward(src, f) ? 1 : 0;
    }

    private static int cancel(CommandContext<CommandSourceStack> ctx, boolean confirmed) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        Fund f = fund(ctx);
        if (f == null) return 0;
        if (!confirmed) {
            src.sendSuccess(() -> Component.literal("Cancel " + f.name + " and refund " + Money.format(f.raised()) + " to "
                    + f.contributions.size() + " player(s)? ").withStyle(ChatFormatting.YELLOW)
                    .append(Funds.button("[Confirm]", ChatFormatting.RED, "/fund cancel " + f.name + " confirm", "This can't be undone")), false);
            return 1;
        }
        Funds.cancel(src.getServer(), f, src.getTextName());
        src.sendSuccess(() -> Component.literal("Cancelled " + f.name + " and refunded everyone.").withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static Fund fund(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        Fund f = FundData.get(ctx.getSource().getServer()).get(name);
        if (f == null) ctx.getSource().sendFailure(Component.literal("No open fund called " + name + ". See /fund list."));
        return f;
    }
}
