package com.marketplace.home;

import com.marketplace.Config;
import com.marketplace.Perms;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** /sethome [name], /home [name], /delhome <name>, /homes. Teleports cost a fee and have a cooldown. */
public final class HomeCommands {
    private static final String DEFAULT = "home";
    private static final Map<UUID, Long> LAST_TELEPORT = new HashMap<>();

    private HomeCommands() {}

    private static final SuggestionProvider<CommandSourceStack> HOMES = (ctx, b) -> {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) return b.buildFuture();
        return SharedSuggestionProvider.suggest(HomeData.get(ctx.getSource().getServer()).homes(p.getUUID()).keySet(), b);
    };

    private static boolean allowed(CommandSourceStack s) {
        return Config.HOMES_ENABLED.get() && Perms.has(s, Perms.HOME);
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("sethome").requires(HomeCommands::allowed)
                .executes(ctx -> setHome(ctx, DEFAULT))
                .then(Commands.argument("name", StringArgumentType.word())
                        .executes(ctx -> setHome(ctx, StringArgumentType.getString(ctx, "name")))));
        d.register(Commands.literal("home").requires(HomeCommands::allowed)
                .executes(ctx -> home(ctx, null))
                .then(Commands.argument("name", StringArgumentType.word()).suggests(HOMES)
                        .executes(ctx -> home(ctx, StringArgumentType.getString(ctx, "name")))));
        d.register(Commands.literal("delhome").requires(HomeCommands::allowed)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(HOMES)
                        .executes(HomeCommands::delHome)));
        d.register(Commands.literal("homes").requires(HomeCommands::allowed).executes(HomeCommands::list));
    }

    private static int setHome(CommandContext<CommandSourceStack> ctx, String name) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        HomeData data = HomeData.get(ctx.getSource().getServer());
        Map<String, HomeData.Home> homes = data.homes(p.getUUID());
        int max = Config.HOMES_MAX.get();
        if (!homes.containsKey(name) && homes.size() >= max) {
            ctx.getSource().sendFailure(Component.literal("You already have " + max + " home(s). Remove one with /delhome <name>."));
            return 0;
        }
        data.set(p.getUUID(), name, new HomeData.Home(p.level().dimension().identifier(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()));
        ctx.getSource().sendSuccess(() -> Component.literal("Home '" + name + "' set.").withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int home(CommandContext<CommandSourceStack> ctx, String name) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        Map<String, HomeData.Home> homes = HomeData.get(server).homes(p.getUUID());
        if (homes.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("You have no homes. Set one with /sethome [name]."));
            return 0;
        }
        if (name == null) name = homes.containsKey(DEFAULT) || homes.size() > 1 ? DEFAULT : homes.keySet().iterator().next();
        HomeData.Home h = homes.get(name);
        if (h == null) {
            ctx.getSource().sendFailure(Component.literal("No home called '" + name + "'. Your homes: " + String.join(", ", homes.keySet())));
            return 0;
        }

        long now = System.currentTimeMillis();
        long cooldownMs = Config.HOMES_COOLDOWN.get() * 1000L;
        Long last = LAST_TELEPORT.get(p.getUUID());
        if (last != null && now - last < cooldownMs) {
            ctx.getSource().sendFailure(Component.literal("Wait " + ((cooldownMs - (now - last) + 999) / 1000) + "s before teleporting home again."));
            return 0;
        }
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, h.dimension()));
        if (level == null) {
            ctx.getSource().sendFailure(Component.literal("That home's dimension no longer exists."));
            return 0;
        }
        long fee = Config.HOMES_FEE.get();
        if (fee > 0 && !Economy.withdraw(server, p.getUUID(), fee, "home_teleport")) {
            ctx.getSource().sendFailure(Component.literal("Teleporting home costs " + Money.format(fee) + "."));
            return 0;
        }
        if (!p.teleportTo(level, h.x(), h.y(), h.z(), Set.of(), h.yRot(), h.xRot(), true)) {
            if (fee > 0) Economy.deposit(server, p.getUUID(), fee, "home_teleport_refund");
            ctx.getSource().sendFailure(Component.literal("Teleport failed."));
            return 0;
        }
        LAST_TELEPORT.put(p.getUUID(), now);
        String paid = fee > 0 ? " (" + Money.format(fee) + ")" : "";
        String finalName = name;
        ctx.getSource().sendSuccess(() -> Component.literal("Teleported to '" + finalName + "'" + paid + ".").withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int delHome(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        String name = StringArgumentType.getString(ctx, "name");
        if (!HomeData.get(ctx.getSource().getServer()).delete(p.getUUID(), name)) {
            ctx.getSource().sendFailure(Component.literal("No home called '" + name + "'."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Home '" + name + "' removed.").withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        Map<String, HomeData.Home> homes = HomeData.get(ctx.getSource().getServer()).homes(p.getUUID());
        if (homes.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("You have no homes. Set one with /sethome [name]."));
            return 0;
        }
        MutableComponent msg = Component.literal("Homes (" + homes.size() + "/" + Config.HOMES_MAX.get() + "): ").withStyle(ChatFormatting.YELLOW);
        boolean first = true;
        for (String name : homes.keySet()) {
            if (!first) msg.append(Component.literal(", ").withStyle(ChatFormatting.GRAY));
            msg.append(Component.literal(name).withStyle(s -> s.withColor(ChatFormatting.AQUA)
                    .withClickEvent(new ClickEvent.RunCommand("/home " + name))));
            first = false;
        }
        long fee = Config.HOMES_FEE.get();
        if (fee > 0) msg.append(Component.literal("  (" + Money.format(fee) + " per teleport)").withStyle(ChatFormatting.DARK_GRAY));
        ctx.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        LAST_TELEPORT.clear();
    }
}
