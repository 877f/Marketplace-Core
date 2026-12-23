package com.marketplace.shop;

import com.marketplace.Config;
import com.marketplace.Perms;
import com.marketplace.economy.Economy;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

/** Shop creation, lookup and protection. */
public final class ShopManager {
    private ShopManager() {}

    /** Signs placed recently, waiting for their owner to finish typing. */
    private record Pending(ResourceKey<Level> dim, BlockPos pos, UUID player, long expiresAt) {}

    private static final List<Pending> PENDING = new ArrayList<>();
    private static final int PENDING_TICKS = 20 * 60 * 5;

    // ------------------------------------------------------------------ lookups

    /** The chest a wall sign hangs on, or that a standing sign sits on. */
    public static @Nullable BlockPos attachedChest(Level level, BlockPos signPos, BlockState signState) {
        BlockPos target;
        if (signState.getBlock() instanceof WallSignBlock) {
            target = signPos.relative(signState.getValue(WallSignBlock.FACING).getOpposite());
        } else if (signState.getBlock() instanceof StandingSignBlock) {
            target = signPos.below();
        } else {
            return null;
        }
        return level.getBlockState(target).getBlock() instanceof ChestBlock ? target : null;
    }

    /** The other half of a double chest, or null. */
    public static @Nullable BlockPos otherHalf(BlockState state, BlockPos pos) {
        if (!(state.getBlock() instanceof ChestBlock) || !state.hasProperty(ChestBlock.TYPE)
                || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null;
        return pos.relative(ChestBlock.getConnectedDirection(state));
    }

    public static @Nullable Shop shopForSign(ServerLevel level, BlockPos pos) {
        ShopData data = ShopData.get(level.getServer());
        return valid(level, data, data.atSign(level.dimension(), pos));
    }

    /** The shop using this chest block, including either half of a double chest. */
    public static @Nullable Shop shopForChest(ServerLevel level, BlockPos pos) {
        return shopForChest(level, pos, level.getBlockState(pos));
    }

    public static @Nullable Shop shopForChest(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof ChestBlock)) return null;
        ShopData data = ShopData.get(level.getServer());
        Shop s = valid(level, data, data.atChest(level.dimension(), pos));
        if (s != null) return s;
        BlockPos other = otherHalf(state, pos);
        return other == null ? null : valid(level, data, data.atChest(level.dimension(), other));
    }

    /** Used by the hopper mixin and capability override: true if automation must not touch this block. */
    public static boolean isProtectedContainer(@Nullable Level level, BlockPos pos, BlockState state) {
        return level instanceof ServerLevel sl && state.getBlock() instanceof ChestBlock && shopForChest(sl, pos, state) != null;
    }

    public static boolean isShopBlock(ServerLevel level, BlockPos pos) {
        return shopForSign(level, pos) != null || shopForChest(level, pos) != null;
    }

    /** Drops shops whose sign or chest disappeared without a break event (pistons, /setblock, ...). */
    private static @Nullable Shop valid(ServerLevel level, ShopData data, @Nullable Shop s) {
        if (s == null) return null;
        if (!level.isLoaded(s.signPos) || !level.isLoaded(s.chestPos)) return s;
        if (level.getBlockEntity(s.signPos) instanceof SignBlockEntity
                && (s.admin || level.getBlockState(s.chestPos).getBlock() instanceof ChestBlock)) return s;
        data.remove(s);
        MinecraftServer server = level.getServer();
        // May be called from inside a capability lookup, so invalidate on the next task instead of now.
        server.execute(() -> invalidate(level, s));
        Economy.notify(server, s.owner, "Your shop at " + s.where() + " was removed because its sign or chest is gone.");
        return null;
    }

    /** The shop's chest inventory; always null for admin shops. */
    public static @Nullable Container container(ServerLevel level, Shop s) {
        if (s.admin) return null;
        BlockState st = level.getBlockState(s.chestPos);
        if (st.getBlock() instanceof ChestBlock cb) return ChestBlock.getContainer(cb, st, level, s.chestPos, true);
        return null;
    }

    public static boolean canManage(ServerPlayer player, Shop s) {
        if (s.admin) return Perms.has(player, Perms.ADMIN_SHOPS);
        return player.getUUID().equals(s.owner) || Perms.has(player, Perms.ADMIN_SHOPS);
    }

    // ------------------------------------------------------------------ create / update

    private static void createShop(ServerLevel level, BlockPos signPos, ServerPlayer player) {
        BlockPos chest = attachedChest(level, signPos, level.getBlockState(signPos));
        if (chest == null) {
            player.sendSystemMessage(Component.literal("A shop sign must be placed on the side or top of a chest.").withStyle(ChatFormatting.RED));
            return;
        }
        if (!Perms.has(player, Perms.SHOP_CREATE)) {
            player.sendSystemMessage(Component.literal("You don't have permission to create shops.").withStyle(ChatFormatting.RED));
            return;
        }
        if (shopForChest(level, chest) != null) {
            player.sendSystemMessage(Component.literal("That chest is already a shop.").withStyle(ChatFormatting.RED));
            return;
        }
        Shop s = new Shop(level.dimension(), signPos, chest, player.getUUID(), player.getScoreboardName(), false, List.of());
        ShopData.get(level.getServer()).add(s);
        updateSign(level, s);
        invalidate(level, s);
        player.sendSystemMessage(Component.literal("Shop created! Right-click the sign to choose items and prices.").withStyle(ChatFormatting.GREEN));
    }

    private static void createAdminShop(ServerLevel level, BlockPos signPos, ServerPlayer player) {
        if (!Perms.has(player, Perms.ADMIN_SHOPS)) {
            player.sendSystemMessage(Component.literal("Only admins can create admin shops.").withStyle(ChatFormatting.RED));
            return;
        }
        Shop s = new Shop(level.dimension(), signPos, signPos, player.getUUID(), "Server", false, List.of(), true);
        ShopData.get(level.getServer()).add(s);
        updateSign(level, s);
        player.sendSystemMessage(Component.literal("Admin shop created (infinite stock). Right-click the sign to set it up.").withStyle(ChatFormatting.GREEN));
    }

    public static void updateSign(ServerLevel level, Shop s) {
        if (!(level.getBlockEntity(s.signPos) instanceof SignBlockEntity sign)) return;
        Component[] lines = {
                s.admin ? Component.literal("[AdminShop]").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD)
                        : Component.literal("[Shop]").withStyle(ChatFormatting.DARK_BLUE, ChatFormatting.BOLD),
                Component.literal(s.ownerName),
                Component.literal(s.buying ? "Buying" : "Selling").withStyle(s.buying ? ChatFormatting.DARK_PURPLE : ChatFormatting.DARK_GREEN),
                Component.literal("Right-click").withStyle(ChatFormatting.DARK_GRAY)
        };
        List<Component> list = List.of(lines);
        sign.setText(new SignText(list, list, DyeColor.BLACK, false), SignTextSlot.FRONT);
        sign.setWaxed(true);
        sign.setChanged();
        BlockState st = level.getBlockState(s.signPos);
        level.sendBlockUpdated(s.signPos, st, st, Block.UPDATE_ALL);
    }

    public static void invalidate(ServerLevel level, Shop s) {
        if (s.admin) return;
        level.invalidateCapabilities(s.chestPos);
        BlockPos other = otherHalf(level.getBlockState(s.chestPos), s.chestPos);
        if (other != null) level.invalidateCapabilities(other);
    }

    private static void remove(ServerLevel level, Shop s) {
        ShopData.get(level.getServer()).remove(s);
        invalidate(level, s);
    }

    // ------------------------------------------------------------------ events

    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockState placed = event.getPlacedBlock();
        BlockPos pos = event.getPos();

        if (placed.getBlock() instanceof SignBlock && event.getEntity() instanceof ServerPlayer player) {
            PENDING.add(new Pending(level.dimension(), pos.immutable(), player.getUUID(), level.getServer().getTickCount() + PENDING_TICKS));
        }

        if (placed.getBlock() instanceof ChestBlock) {
            // Stop strangers attaching a chest to a shop chest to make it a double chest they can open.
            for (Direction d : Direction.Plane.HORIZONTAL) {
                Shop s = shopForChest(level, pos.relative(d));
                if (s == null) continue;
                if (!(event.getEntity() instanceof ServerPlayer p) || !canManage(p, s)) {
                    event.setCanceled(true);
                    if (event.getEntity() instanceof ServerPlayer p2) {
                        p2.sendSystemMessage(Component.literal("You can't place a chest next to someone else's shop.").withStyle(ChatFormatting.RED));
                    }
                    return;
                }
                level.getServer().execute(() -> invalidate(level, s));
            }
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (PENDING.isEmpty() || server.getTickCount() % 10 != 0) return;
        String trigger = Config.SHOP_TRIGGER.get().trim();
        String adminTrigger = Config.ADMIN_SHOP_TRIGGER.get().trim();
        Iterator<Pending> it = PENDING.iterator();
        List<Runnable> creations = new ArrayList<>();
        while (it.hasNext()) {
            Pending p = it.next();
            ServerLevel level = server.getLevel(p.dim());
            if (level == null || server.getTickCount() > p.expiresAt()) {
                it.remove();
                continue;
            }
            if (!level.isLoaded(p.pos())) continue;
            if (!(level.getBlockEntity(p.pos()) instanceof SignBlockEntity sign)) {
                it.remove();
                continue;
            }
            String first = sign.getText(SignTextSlot.FRONT).getMessages(false).get(0).getString().trim();
            boolean admin = first.equalsIgnoreCase(adminTrigger);
            if (!admin && !first.equalsIgnoreCase(trigger)) continue;
            it.remove();
            ServerPlayer player = server.getPlayerList().getPlayer(p.player());
            if (player != null && shopForSign(level, p.pos()) == null) {
                creations.add(admin ? () -> createAdminShop(level, p.pos(), player) : () -> createShop(level, p.pos(), player));
            }
        }
        creations.forEach(Runnable::run);
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        PENDING.clear();
    }

    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();

        Shop s = shopForSign(level, pos);
        if (s != null) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getHand() != InteractionHand.MAIN_HAND) return;
            if (canManage(player, s) && !player.isShiftKeyDown()) ShopOwnerMenu.open(player, level, s);
            else ShopCustomerMenu.open(player, level, s);
            return;
        }

        s = shopForChest(level, pos);
        if (s != null && !canManage(player, s)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            if (event.getHand() == InteractionHand.MAIN_HAND) {
                player.sendSystemMessage(Component.literal("This chest belongs to " + s.ownerName + "'s shop. Use the sign to trade.").withStyle(ChatFormatting.RED));
            }
        }
    }

    public static void onBreak(BreakBlockEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        Shop s = shopForSign(level, pos);
        if (s == null) s = shopForChest(level, pos);
        if (s == null) return;

        if (!(event.getPlayer() instanceof ServerPlayer player) || !canManage(player, s)) {
            event.setCanceled(true);
            event.getPlayer().sendSystemMessage(Component.literal(s.admin ? "This is an admin shop." : "This is " + s.ownerName + "'s shop.").withStyle(ChatFormatting.RED));
            return;
        }
        if (pos.equals(s.signPos) || pos.equals(s.chestPos)) {
            remove(level, s);
            player.sendSystemMessage(Component.literal("Shop removed.").withStyle(ChatFormatting.YELLOW));
        } else {
            // Breaking the far half of a double chest: the shop carries on as a single chest.
            Shop shop = s;
            level.getServer().execute(() -> invalidate(level, shop));
        }
    }

    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        event.getAffectedBlocks().removeIf(pos -> isShopBlock(level, pos));
    }

    public static void onMobGrief(LivingDestroyBlockEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level && isShopBlock(level, event.getPos())) {
            event.setCanceled(true);
        }
    }
}
