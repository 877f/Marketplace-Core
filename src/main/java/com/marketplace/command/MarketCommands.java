package com.marketplace.command;

import com.marketplace.Perms;
import com.marketplace.auction.AuctionHouse;
import com.marketplace.auction.AuctionMenu;
import com.marketplace.auction.MailMenu;
import com.marketplace.economy.Money;
import com.marketplace.shop.ServerShopMenu;
import com.marketplace.trade.TradeManager;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** /shop, /ah, /mail, /trade. */
public final class MarketCommands {
    private MarketCommands() {}

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();

        d.register(Commands.literal("shop").requires(s -> Perms.has(s, Perms.SERVER_SHOP))
                .executes(ctx -> {
                    ServerShopMenu.open(ctx.getSource().getPlayerOrException());
                    return 1;
                }));

        for (String name : new String[] {"ah", "auction"}) {
            d.register(Commands.literal(name).requires(s -> Perms.has(s, Perms.AUCTION))
                    .executes(ctx -> {
                        AuctionMenu.open(ctx.getSource().getPlayerOrException());
                        return 1;
                    })
                    .then(Commands.literal("sell")
                            .then(Commands.argument("price", StringArgumentType.word())
                                    .executes(MarketCommands::ahSell))));
        }

        d.register(Commands.literal("mail").requires(s -> Perms.has(s, Perms.MAIL))
                .executes(ctx -> {
                    MailMenu.open(ctx.getSource().getPlayerOrException());
                    return 1;
                }));

        d.register(Commands.literal("trade").requires(s -> Perms.has(s, Perms.TRADE))
                .then(Commands.literal("accept").executes(ctx -> reply(ctx, TradeManager.accept(ctx.getSource().getPlayerOrException()), false)))
                .then(Commands.literal("deny").executes(ctx -> reply(ctx, TradeManager.deny(ctx.getSource().getPlayerOrException()), true)))
                .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> reply(ctx, TradeManager.request(ctx.getSource().getPlayerOrException(),
                                EntityArgument.getPlayer(ctx, "player")), true))));
    }

    /** Null message = success with nothing to say. {@code infoIsSuccess}: show non-null messages as success. */
    private static int reply(CommandContext<CommandSourceStack> ctx, String message, boolean infoIsSuccess) {
        if (message == null) return 1;
        boolean ok = infoIsSuccess && (message.startsWith("Trade request sent") || message.startsWith("Trade declined"));
        if (ok) ctx.getSource().sendSuccess(() -> Component.literal(message).withStyle(ChatFormatting.GREEN), false);
        else ctx.getSource().sendFailure(Component.literal(message));
        return ok ? 1 : 0;
    }

    private static int ahSell(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        long price = Money.parse(StringArgumentType.getString(ctx, "price"));
        if (price <= 0) {
            ctx.getSource().sendFailure(Component.literal("Invalid price. Examples: 50, 3s, 1g5s"));
            return 0;
        }
        AuctionHouse.Result r = AuctionHouse.list(p, price);
        if (r.ok()) ctx.getSource().sendSuccess(() -> Component.literal(r.message()).withStyle(ChatFormatting.GREEN), false);
        else ctx.getSource().sendFailure(Component.literal(r.message()));
        return r.ok() ? 1 : 0;
    }
}
