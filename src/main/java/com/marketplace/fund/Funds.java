package com.marketplace.fund;

import com.marketplace.Config;
import com.marketplace.MarketplaceCore;
import com.marketplace.Perms;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Everything that changes a fund goes through here, so the command and the menu behave the same. */
public final class Funds {
    public static final int MAX_NAME = 24;
    public static final int MAX_DESCRIPTION = 100;

    private Funds() {}

    public static boolean validName(String name) {
        return name.matches("[A-Za-z0-9_-]{1," + MAX_NAME + "}");
    }

    /**
     * Takes up to {@code amount} from the player's balance for the fund, never more than the fund
     * still needs. Returns what was actually taken (0 on failure, with a message to the player).
     */
    public static long contribute(MinecraftServer server, ServerPlayer player, Fund fund, long amount) {
        FundData data = FundData.get(server);
        if (data.get(fund.name) != fund) {
            fail(player, "That fund is no longer open.");
            return 0;
        }
        if (amount <= 0) {
            fail(player, "Pick an amount to chip in.");
            return 0;
        }
        if (fund.isMet()) {
            fail(player, fund.name + " has already reached its goal. An admin will deliver the reward.");
            return 0;
        }
        long take = Math.min(amount, fund.remaining());
        if (!Economy.has(server, player.getUUID(), take)) {
            fail(player, "You don't have " + Money.format(take) + ". Balance: "
                    + Money.format(Economy.balance(server, player.getUUID())) + ".");
            return 0;
        }
        if (!Economy.withdraw(server, player.getUUID(), take, "fund:" + fund.name)) {
            fail(player, "The payment didn't go through.");
            return 0;
        }
        fund.add(player.getUUID(), player.getScoreboardName(), take);
        data.setDirty();

        String progress = " (" + Money.format(fund.raised()) + " of " + Money.format(fund.goal) + ")";
        player.sendSystemMessage(Component.literal("You chipped in " + Money.format(take) + " to " + fund.name + progress + "."
                + (take < amount ? " Only " + Money.format(take) + " was still needed." : "")).withStyle(ChatFormatting.GREEN));
        if (Config.FUND_ANNOUNCE_CONTRIBUTIONS.get()) {
            Component msg = Component.literal(player.getScoreboardName() + " chipped in " + Money.format(take) + " to "
                    + fund.name + progress + ".").withStyle(ChatFormatting.GOLD);
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p != player) p.sendSystemMessage(msg);
            }
        }
        MarketplaceCore.LOGGER.info("[fund] {} gave {} to {} ({} / {})", player.getScoreboardName(), take, fund.name,
                fund.raised(), fund.goal);
        if (fund.isMet()) announceMet(server, fund);
        return take;
    }

    private static void announceMet(MinecraftServer server, Fund fund) {
        int n = fund.contributions.size();
        server.getPlayerList().broadcastSystemMessage(Component.literal("★ " + fund.name + " reached its goal of "
                + Money.format(fund.goal) + "! Thanks to " + n + (n == 1 ? " contributor" : " contributors")
                + ". An admin will deliver the reward soon.").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), false);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (Perms.has(p, Perms.ADMIN_FUND)) tellAdmin(p, fund);
        }
        MarketplaceCore.LOGGER.info("[fund] {} reached its goal of {}", fund.name, fund.goal);
    }

    /** The reminder admins get: a clickable button to run the reward. */
    private static void tellAdmin(ServerPlayer admin, Fund fund) {
        MutableComponent msg = Component.literal("Fund " + fund.name + " is ready (" + fund.rewards.size()
                + " reward command" + (fund.rewards.size() == 1 ? "" : "s") + "). ").withStyle(ChatFormatting.YELLOW);
        msg.append(button("[Run reward]", ChatFormatting.GREEN, "/fund run " + fund.name, "Shows the reward commands and asks you to confirm"));
        msg.append(" ");
        msg.append(button("[Info]", ChatFormatting.AQUA, "/fund info " + fund.name, "Show the fund and its reward commands"));
        admin.sendSystemMessage(msg);
    }

    public static MutableComponent button(String label, ChatFormatting color, String command, String hover) {
        return Component.literal(label).withStyle(s -> s.withColor(color).withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }

    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MinecraftServer server = player.level().getServer();
        if (!Perms.has(player, Perms.ADMIN_FUND)) return;
        for (Fund f : FundData.get(server).all()) {
            if (f.isMet()) tellAdmin(player, f);
        }
    }

    /**
     * The confirmation shown before a reward runs: what will run (or that nothing will), and a
     * [Confirm] button that runs {@code /fund run <name> confirm}.
     */
    public static void sendRunPrompt(CommandSourceStack src, Fund fund) {
        if (fund.rewards.isEmpty()) {
            src.sendSuccess(() -> Component.literal(fund.name + " has NO reward commands. Confirming only announces the reward and closes the fund: nothing is built or given. ")
                    .withStyle(ChatFormatting.YELLOW)
                    .append(button("[Confirm]", ChatFormatting.GREEN, "/fund run " + fund.name + " confirm", "Close the fund without running anything")), false);
            return;
        }
        int n = fund.rewards.size();
        src.sendSuccess(() -> Component.literal("Run " + fund.name + "'s reward now? These " + n + " command" + (n == 1 ? "" : "s")
                + " run as you, where you are standing:").withStyle(ChatFormatting.YELLOW), false);
        for (int i = 0; i < n; i++) {
            String line = " " + (i + 1) + ". /" + fund.rewards.get(i);
            src.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
        }
        src.sendSuccess(() -> button("[Confirm]", ChatFormatting.GREEN, "/fund run " + fund.name + " confirm", "Run them now and close the fund"), false);
    }

    /**
     * Closes a met fund and runs its reward commands as {@code source}: with that source's own
     * permissions and at its position, so relative coordinates are relative to whoever runs it.
     */
    public static boolean runReward(CommandSourceStack source, Fund fund) {
        MinecraftServer server = source.getServer();
        FundData data = FundData.get(server);
        if (data.get(fund.name) != fund) {
            source.sendFailure(Component.literal("That fund is no longer open."));
            return false;
        }
        if (!fund.isMet()) {
            source.sendFailure(Component.literal(fund.name + " still needs " + Money.format(fund.remaining()) + "."));
            return false;
        }
        data.remove(fund);
        List<String> names = fund.top().stream().map(Fund.Contribution::name).toList();
        String thanks = names.size() <= 8 ? String.join(", ", names)
                : String.join(", ", names.subList(0, 8)) + " and " + (names.size() - 8) + " more";
        server.getPlayerList().broadcastSystemMessage(Component.literal("★ The " + fund.name + " reward is here! Thank you, "
                + thanks + ".").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), false);
        MarketplaceCore.LOGGER.info("[fund] {} reward run by {} ({} commands)", fund.name, source.getTextName(), fund.rewards.size());

        int total = fund.rewards.size();
        if (total == 0) {
            source.sendSuccess(() -> Component.literal("Fund closed. It had no reward commands, so nothing was run.")
                    .withStyle(ChatFormatting.YELLOW), false);
        }
        for (int i = 0; i < total; i++) {
            String command = fund.rewards.get(i);
            String label = "Reward " + (i + 1) + "/" + total + " ";
            // Inside another command (typed /fund run) these run right after it, so report through the callback.
            CommandSourceStack s = source.withCallback((success, result) -> {
                if (success) {
                    source.sendSystemMessage(Component.literal(label + "done: /" + command).withStyle(ChatFormatting.GREEN));
                } else {
                    source.sendSystemMessage(Component.literal(label + "FAILED: /" + command + " (run it by hand if it's still needed)")
                            .withStyle(ChatFormatting.RED));
                    MarketplaceCore.LOGGER.warn("[fund] {} reward command failed: /{}", fund.name, command);
                }
            });
            server.getCommands().performPrefixedCommand(s, command);
        }
        return true;
    }

    /** Closes a fund and gives every contributor back exactly what they put in. */
    public static void cancel(MinecraftServer server, Fund fund, String by) {
        FundData data = FundData.get(server);
        if (data.get(fund.name) != fund) return;
        data.remove(fund);
        for (Fund.Contribution c : fund.contributions.values()) {
            if (c.amount() <= 0) continue;
            if (Economy.deposit(server, c.id(), c.amount(), "fund_refund:" + fund.name)) {
                Economy.notify(server, c.id(), "The fund " + fund.name + " was cancelled. Your " + Money.format(c.amount())
                        + " was refunded.");
            } else {
                MarketplaceCore.LOGGER.error("[fund] refund of {} to {} ({}) for {} failed", c.amount(), c.name(), c.id(), fund.name);
            }
        }
        server.getPlayerList().broadcastSystemMessage(Component.literal("The fund " + fund.name
                + " was cancelled. Everyone who chipped in has been refunded.").withStyle(ChatFormatting.YELLOW), false);
        MarketplaceCore.LOGGER.info("[fund] {} cancelled by {}, refunded {} to {} players", fund.name, by, fund.raised(),
                fund.contributions.size());
    }

    /** "■■■■■□□□□□ 50%" */
    public static Component progressBar(Fund fund, int width) {
        double frac = fund.goal <= 0 ? 1 : Math.min(1.0, (double) fund.raised() / fund.goal);
        int full = (int) Math.floor(frac * width);
        int pct = (int) Math.floor(frac * 100);
        return Component.literal("■".repeat(full)).withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GREEN))
                .append(Component.literal("■".repeat(width - full)).withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(" " + pct + "%").withStyle(ChatFormatting.WHITE));
    }

    private static void fail(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal(message).withStyle(ChatFormatting.RED));
    }
}
