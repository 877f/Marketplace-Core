package com.marketplace.admin;

import com.marketplace.Perms;
import com.marketplace.fund.Funds;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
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
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** /mpadmin opens the admin panel; /mpadmin action add|remove|list|run manages its quick actions. */
public final class AdminCommands {
    private AdminCommands() {}

    private static final SuggestionProvider<CommandSourceStack> ACTIONS = (ctx, b) ->
            SharedSuggestionProvider.suggest(AdminActions.get(ctx.getSource().getServer()).all().stream().map(AdminActions.Action::name), b);

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("mpadmin").requires(s -> Perms.has(s, Perms.ADMIN_PANEL))
                .executes(AdminCommands::open)
                .then(Commands.literal("action")
                        .then(Commands.literal("list").executes(AdminCommands::list))
                        .then(Commands.literal("add")
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .then(Commands.argument("command", StringArgumentType.greedyString()).executes(AdminCommands::add))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(ACTIONS).executes(AdminCommands::remove)))
                        .then(Commands.literal("run")
                                .then(Commands.argument("name", StringArgumentType.word()).suggests(ACTIONS).executes(AdminCommands::run)))));
    }

    private static int open(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) {
            ctx.getSource().sendFailure(Component.literal("The admin panel is a menu: open it in game. From here, use /mpadmin action ..."));
            return 0;
        }
        AdminPanelMenu.open(p);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        List<AdminActions.Action> all = AdminActions.get(src.getServer()).all();
        if (all.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No quick actions. Add one: /mpadmin action add <name> <command>").withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        src.sendSuccess(() -> Component.literal("Quick actions:").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD), false);
        for (AdminActions.Action a : all) {
            src.sendSuccess(() -> Component.literal(" " + a.name() + ": /" + a.command() + " ").withStyle(ChatFormatting.WHITE)
                    .append(Funds.button("[Run]", ChatFormatting.GREEN, "/mpadmin action run " + a.name(), "Run it now, as you"))
                    .append(" ")
                    .append(Funds.button("[x]", ChatFormatting.RED, "/mpadmin action remove " + a.name(), "Remove it")), false);
        }
        return all.size();
    }

    private static int add(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        if (!Funds.validName(name)) {
            src.sendFailure(Component.literal("Names are 1-" + Funds.MAX_NAME + " letters, numbers, - or _."));
            return 0;
        }
        String command = StringArgumentType.getString(ctx, "command").trim();
        if (command.startsWith("/")) command = command.substring(1);
        if (command.split(" ", 2)[0].equalsIgnoreCase("mpadmin")) {
            src.sendFailure(Component.literal("A quick action can't run /mpadmin itself."));
            return 0;
        }
        ParseResults<CommandSourceStack> parse = src.getServer().getCommands().getDispatcher().parse(command, src);
        CommandSyntaxException error = Commands.getParseException(parse);
        if (error != null) {
            src.sendFailure(Component.literal("That command doesn't work: " + error.getMessage()));
            return 0;
        }
        AdminActions data = AdminActions.get(src.getServer());
        boolean replaced = data.get(name) != null;
        data.put(new AdminActions.Action(name, command));
        String saved = command;
        src.sendSuccess(() -> Component.literal((replaced ? "Replaced" : "Saved") + " quick action " + name + ": /" + saved)
                .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        if (!AdminActions.get(src.getServer()).remove(name)) {
            src.sendFailure(Component.literal("No quick action called " + name + "."));
            return 0;
        }
        src.sendSuccess(() -> Component.literal("Removed quick action " + name + ".").withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int run(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        AdminActions.Action a = AdminActions.get(src.getServer()).get(StringArgumentType.getString(ctx, "name"));
        if (a == null) {
            src.sendFailure(Component.literal("No quick action called " + StringArgumentType.getString(ctx, "name") + "."));
            return 0;
        }
        AdminPanelMenu.runReported(src, a);
        return 1;
    }
}
