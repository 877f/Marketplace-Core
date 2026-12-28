package com.marketplace.home;

import com.marketplace.Config;
import com.marketplace.Perms;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * /spawn: teleport to the world spawn (see {@link SpawnPoint}). It works like /home: with a fee it
 * first shows the price and a [Confirm] button that runs {@code /spawn confirm <token>} (single use,
 * expires after 30 seconds), there is a cooldown, and a failed teleport refunds the fee.
 */
public final class SpawnCommand {
    private static final Map<UUID, Long> LAST_TELEPORT = new HashMap<>();
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private record Pending(String token, long expiresAt) {}

    private SpawnCommand() {}

    private static boolean allowed(CommandSourceStack s) {
        return Config.SPAWN_ENABLED.get() && Perms.has(s, Perms.SPAWN);
    }

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("spawn").requires(SpawnCommand::allowed)
                .executes(SpawnCommand::spawn)
                .then(Commands.literal("confirm")
                        .then(Commands.argument("token", StringArgumentType.word())
                                .executes(SpawnCommand::confirm))));
    }

    private static int spawn(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        MinecraftServer server = ctx.getSource().getServer();
        if (!check(ctx.getSource(), p)) return 0;
        long fee = Config.SPAWN_FEE.get();
        if (fee <= 0) return teleport(ctx.getSource(), p, 0);

        String token = Long.toHexString(RANDOM.nextLong() & 0xFFFFFFFFFFFFL);
        PENDING.put(p.getUUID(), new Pending(token, System.currentTimeMillis() + HomeCommands.CONFIRM_MS));
        long balance = Economy.balance(server, p.getUUID());
        ctx.getSource().sendSuccess(() -> Component.literal("Teleport to spawn for " + Money.format(fee)
                        + "? Your balance: " + Money.format(balance) + ". ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal("[Confirm]").withStyle(s -> s.withColor(ChatFormatting.GREEN).withBold(true)
                        .withClickEvent(new ClickEvent.RunCommand("/spawn confirm " + token))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("Pay " + Money.format(fee) + " and teleport. Expires in 30s.")))))
                , false);
        return 1;
    }

    private static int confirm(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        String token = StringArgumentType.getString(ctx, "token");
        Pending pending = PENDING.get(p.getUUID());
        // Single use: whatever happens next, this confirmation is spent.
        if (pending == null || !pending.token().equals(token)) {
            ctx.getSource().sendFailure(Component.literal("That confirmation was already used or replaced. Run /spawn again."));
            return 0;
        }
        PENDING.remove(p.getUUID());
        if (System.currentTimeMillis() > pending.expiresAt()) {
            ctx.getSource().sendFailure(Component.literal("That confirmation expired. Run /spawn again."));
            return 0;
        }
        if (!check(ctx.getSource(), p)) return 0; // things may have changed since it was shown
        return teleport(ctx.getSource(), p, Config.SPAWN_FEE.get());
    }

    /** No cooldown, and the fee is affordable. Sends the reason if not. */
    private static boolean check(CommandSourceStack src, ServerPlayer p) {
        MinecraftServer server = src.getServer();
        long now = System.currentTimeMillis();
        long cooldownMs = Config.SPAWN_COOLDOWN.get() * 1000L;
        Long last = LAST_TELEPORT.get(p.getUUID());
        if (last != null && now - last < cooldownMs) {
            src.sendFailure(Component.literal("Wait " + ((cooldownMs - (now - last) + 999) / 1000) + "s before teleporting to spawn again."));
            return false;
        }
        long fee = Config.SPAWN_FEE.get();
        if (fee > 0 && !Economy.has(server, p.getUUID(), fee)) {
            src.sendFailure(Component.literal("Teleporting to spawn costs " + Money.format(fee) + ". Your balance: "
                    + Money.format(Economy.balance(server, p.getUUID())) + "."));
            return false;
        }
        return true;
    }

    private static int teleport(CommandSourceStack src, ServerPlayer p, long fee) {
        MinecraftServer server = src.getServer();
        if (fee > 0 && !Economy.withdraw(server, p.getUUID(), fee, "spawn_teleport")) {
            src.sendFailure(Component.literal("Teleporting to spawn costs " + Money.format(fee) + "."));
            return 0;
        }
        // The exact spawn block (or the closest safe spot), unless exactSpawn is off or nothing nearby is safe:
        // then vanilla's spot, the highest block under open sky within the spawnRadius game rule.
        LevelData.RespawnData spawn = server.getRespawnData();
        ServerLevel level = server.findRespawnDimension();
        Vec3 pos = SpawnPoint.exact(server);
        if (pos == null) pos = Vec3.atBottomCenterOf(p.adjustSpawnLocation(level, spawn.pos()));
        if (!p.teleportTo(level, pos.x, pos.y, pos.z, Set.of(), spawn.yaw(), spawn.pitch(), true)) {
            if (fee > 0) Economy.deposit(server, p.getUUID(), fee, "spawn_teleport_refund");
            src.sendFailure(Component.literal("Teleport failed." + (fee > 0 ? " Your " + Money.format(fee) + " was refunded." : "")));
            return 0;
        }
        LAST_TELEPORT.put(p.getUUID(), System.currentTimeMillis());
        String paid = fee > 0 ? " (" + Money.format(fee) + ")" : "";
        src.sendSuccess(() -> Component.literal("Teleported to spawn" + paid + ".").withStyle(ChatFormatting.GREEN), false);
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
        PENDING.computeIfPresent(player, (k, v) -> new Pending(v.token(), 0));
    }

    /** Forgets the player's last teleport, so a test can teleport again without waiting. */
    public static void clearCooldown(UUID player) {
        LAST_TELEPORT.remove(player);
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        LAST_TELEPORT.clear();
        PENDING.clear();
    }
}
