package com.marketplace;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

/**
 * Permission nodes ({@code marketplace.<path>}). Works with LuckPerms and other permission mods
 * through NeoForge's PermissionAPI. Without one, "everyone" nodes default to true and admin nodes
 * default to OP level 2.
 */
public final class Perms {
    public static final PermissionNode<Boolean> BAL = everyone("command.bal");
    public static final PermissionNode<Boolean> BAL_OTHERS = everyone("command.bal.others");
    public static final PermissionNode<Boolean> BALTOP = everyone("command.baltop");
    public static final PermissionNode<Boolean> PAY = everyone("command.pay");
    public static final PermissionNode<Boolean> WITHDRAW = everyone("command.withdraw");
    public static final PermissionNode<Boolean> DEPOSIT = everyone("command.deposit");
    public static final PermissionNode<Boolean> SELL = everyone("command.sell");
    public static final PermissionNode<Boolean> SHOP_CREATE = everyone("shop.create");
    public static final PermissionNode<Boolean> SERVER_SHOP = everyone("command.shop");
    public static final PermissionNode<Boolean> AUCTION = everyone("command.ah");
    public static final PermissionNode<Boolean> MAIL = everyone("command.mail");
    public static final PermissionNode<Boolean> TRADE = everyone("command.trade");
    public static final PermissionNode<Boolean> HOME = everyone("command.home");
    public static final PermissionNode<Boolean> SPAWN = everyone("command.spawn");
    /** /commands, and the command list plain /help shows. Without it /help is vanilla's. */
    public static final PermissionNode<Boolean> COMMANDS = everyone("command.commands");
    public static final PermissionNode<Boolean> ACCEPTOR_PLACE = everyone("acceptor.place");
    /** /fund, /fund list|info|give */
    public static final PermissionNode<Boolean> FUND = everyone("command.fund");
    /** /eco give|take|set */
    public static final PermissionNode<Boolean> ADMIN_ECO = admin("admin.eco");
    /** Open, break and manage anyone's shop. */
    public static final PermissionNode<Boolean> ADMIN_SHOPS = admin("admin.shops");
    /** /fund create|setgoal|reward|run|cancel. Reward commands still run with the admin's own permissions. */
    public static final PermissionNode<Boolean> ADMIN_FUND = admin("admin.fund");
    /** /mpadmin: the admin panel and its quick actions. Everything in it runs with the admin's own permissions. */
    public static final PermissionNode<Boolean> ADMIN_PANEL = admin("admin.panel");

    private Perms() {}

    private static PermissionNode<Boolean> everyone(String path) {
        return new PermissionNode<>(MarketplaceCore.MODID, path, PermissionTypes.BOOLEAN, (player, uuid, ctx) -> true);
    }

    private static PermissionNode<Boolean> admin(String path) {
        return new PermissionNode<>(MarketplaceCore.MODID, path, PermissionTypes.BOOLEAN,
                (player, uuid, ctx) -> player != null && player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));
    }

    public static void gather(PermissionGatherEvent.Nodes event) {
        event.addNodes(BAL, BAL_OTHERS, BALTOP, PAY, WITHDRAW, DEPOSIT, SELL, SHOP_CREATE, SERVER_SHOP, AUCTION, MAIL,
                TRADE, HOME, SPAWN, COMMANDS, ACCEPTOR_PLACE, FUND, ADMIN_ECO, ADMIN_SHOPS, ADMIN_FUND, ADMIN_PANEL);
    }

    public static boolean has(ServerPlayer player, PermissionNode<Boolean> node) {
        return PermissionAPI.getPermission(player, node);
    }

    /** For command {@code requires}: console and command blocks fall back to OP level 2. */
    public static boolean has(CommandSourceStack source, PermissionNode<Boolean> node) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
        return has(player, node);
    }
}
