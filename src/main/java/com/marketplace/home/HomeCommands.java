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
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * /sethome [name], /home [name], /delhome <name>, /homes. Teleports cost a fee and have a cooldown.
 * With a fee, /home first shows the price and a [Confirm] button that runs
 * {@code /home <name> confirm <token>}: the token is single-use and expires after 30 seconds, so a
 * double click can't charge twice. "confirm" only ever comes after the home name, so a home called
 * "confirm" still works.
 */
public final class HomeCommands {
    private static final String DEFAULT = "home";
    public static final long CONFIRM_MS = 30_000L;
    private static final Map<UUID, Long> LAST_TELEPORT = new HashMap<>();
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /** A shown-but-not-yet-confirmed teleport. */
    private record Pending(String home, String token, long expiresAt) {}

    /** What a teleport needs, after every check passed. */
    private record Target(String name, HomeData.Home home, ServerLevel level) {}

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
                        .executes(ctx -> home(ctx, StringArgumentType.getString(ctx, "name")))
                        .then(Commands.literal("confirm")
                                .then(Commands.argument("token", StringArgumentType.word())
                                        .executes(HomeCommands::confirm)))));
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
        Target t = check(ctx.getSource(), p, name);
        if (t == null) return 0;
        long fee = Config.HOMES_FEE.get();
        if (fee <= 0) return teleport(ctx.getSource(), p, t, 0);

        String token = Long.toHexString(RANDOM.nextLong() & 0xFFFFFFFFFFFFL);
        PENDING.put(p.getUUID(), new Pending(t.name(), token, System.currentTimeMillis() + CONFIRM_MS));
        long balance = Economy.balance(server, p.getUUID());
        ctx.getSource().sendSuccess(() -> Component.literal("Teleport to home '" + t.name() + "' for " + Money.format(fee)
                        + "? Your balance: " + Money.format(balance) + ". ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal("[Confirm]").withStyle(s -> s.withColor(ChatFormatting.GREEN).withBold(true)
                        .withClickEvent(new ClickEvent.RunCommand("/home " + t.name() + " confirm " + token))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("Pay " + Money.format(fee) + " and teleport. Expires in 30s.")))))
                , false);
        return 1;
    }

    private static int confirm(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        String name = StringArgumentType.getString(ctx, "name");
        String token = StringArgumentType.getString(ctx, "token");
        Pending pending = PENDING.get(p.getUUID());
        // Single use: whatever happens next, this confirmation is spent.
        if (pending == null || !pending.token().equals(token) || !pending.home().equals(name)) {
            ctx.getSource().sendFailure(Component.literal("That confirmation was already used or replaced. Run /home " + name + " again."));
            return 0;
        }
        PENDING.remove(p.getUUID());
        if (System.currentTimeMillis() > pending.expiresAt()) {
            ctx.getSource().sendFailure(Component.literal("That confirmation expired. Run /home " + name + " again."));
            return 0;
        }
        Target t = check(ctx.getSource(), p, name); // things may have changed since it was shown
        if (t == null) return 0;
        return teleport(ctx.getSource(), p, t, Config.HOMES_FEE.get());
    }

    /** Home exists, its dimension exists, no cooldown, and the fee is affordable. Sends the reason if not. */
    private static @org.jspecify.annotations.Nullable Target check(CommandSourceStack src, ServerPlayer p, @org.jspecify.annotations.Nullable String name) {
        MinecraftServer server = src.getServer();
        Map<String, HomeData.Home> homes = HomeData.get(server).homes(p.getUUID());
        if (homes.isEmpty()) {
            src.sendFailure(Component.literal("You have no homes. Set one with /sethome [name]."));
            return null;
        }
        if (name == null) name = homes.containsKey(DEFAULT) || homes.size() > 1 ? DEFAULT : homes.keySet().iterator().next();
        HomeData.Home h = homes.get(name);
        if (h == null) {
            src.sendFailure(Component.literal("No home called '" + name + "'. Your homes: " + String.join(", ", homes.keySet())));
            return null;
        }
        long now = System.currentTimeMillis();
        long cooldownMs = Config.HOMES_COOLDOWN.get() * 1000L;
        Long last = LAST_TELEPORT.get(p.getUUID());
        if (last != null && now - last < cooldownMs) {
            src.sendFailure(Component.literal("Wait " + ((cooldownMs - (now - last) + 999) / 1000) + "s before teleporting home again."));
            return null;
        }
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, h.dimension()));
        if (level == null) {
            src.sendFailure(Component.literal("That home's dimension no longer exists."));
            return null;
        }
        long fee = Config.HOMES_FEE.get();
        if (fee > 0 && !Economy.has(server, p.getUUID(), fee)) {
            src.sendFailure(Component.literal("Teleporting home costs " + Money.format(fee) + ". Your balance: "
                    + Money.format(Economy.balance(server, p.getUUID())) + "."));
            return null;
        }
        return new Target(name, h, level);
    }

    private static int teleport(CommandSourceStack src, ServerPlayer p, Target t, long fee) {
        MinecraftServer server = src.getServer();
        if (fee > 0 && !Economy.withdraw(server, p.getUUID(), fee, "home_teleport")) {
            src.sendFailure(Component.literal("Teleporting home costs " + Money.format(fee) + "."));
            return 0;
        }
        HomeData.Home h = t.home();
        if (!p.teleportTo(t.level(), h.x(), h.y(), h.z(), Set.of(), h.yRot(), h.xRot(), true)) {
            if (fee > 0) Economy.deposit(server, p.getUUID(), fee, "home_teleport_refund");
            src.sendFailure(Component.literal("Teleport failed." + (fee > 0 ? " Your " + Money.format(fee) + " was refunded." : "")));
            return 0;
        }
        LAST_TELEPORT.put(p.getUUID(), System.currentTimeMillis());
        String paid = fee > 0 ? " (" + Money.format(fee) + ")" : "";
        src.sendSuccess(() -> Component.literal("Teleported to '" + t.name() + "'" + paid + ".").withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    // ------------------------------------------------------------------ for tests

    /** The token of the player's pending confirmation, or null. */
    public static @org.jspecify.annotations.Nullable String pendingToken(UUID player) {
        Pending pending = PENDING.get(player);
        return pending == null ? null : pending.token();
    }

    /** Makes the player's pending confirmation look 30 seconds old. */
    public static void expirePending(UUID player) {
        PENDING.computeIfPresent(player, (k, v) -> new Pending(v.home(), v.token(), 0));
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
        MutableComponent msg = listMessage(homes);
        ctx.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    /** "Homes (2/3): base, farm". Clicking a name runs /home <name>, which shows the same confirmation. */
    public static MutableComponent listMessage(Map<String, HomeData.Home> homes) {
        MutableComponent msg = Component.literal("Homes (" + homes.size() + "/" + Config.HOMES_MAX.get() + "): ").withStyle(ChatFormatting.YELLOW);
        boolean first = true;
        for (String name : homes.keySet()) {
            if (!first) msg.append(Component.literal(", ").withStyle(ChatFormatting.GRAY));
            msg.append(Component.literal(name).withStyle(s -> s.withColor(ChatFormatting.AQUA)
                    .withClickEvent(new ClickEvent.RunCommand("/home " + name))));
            first = false;
        }
        long fee = Config.HOMES_FEE.get();
        if (fee > 0) msg.append(Component.literal("  (" + Money.format(fee) + " per teleport, click to confirm)").withStyle(ChatFormatting.DARK_GRAY));
        return msg;
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        LAST_TELEPORT.clear();
        PENDING.clear();
    }
}
