package com.marketplace.gui;

import com.marketplace.auction.AuctionData;
import com.marketplace.item.Coins;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * Keeps items in our menus (the /sell and /trade slots, and the cursor in any menu) from being
 * lost when the player disconnects, dies or the server stops.
 *
 * <p>Vanilla closes a menu only when the player entity is removed, which on logout happens after
 * the player was saved, and on death after the inventory was dropped. Items handed back at that
 * point went into an inventory nobody would ever load. So on each of those events, before vanilla
 * saves or drops anything, the items are taken out and:
 * <ul>
 * <li>logout and /stop: put back in the inventory, with whatever doesn't fit sent to /mail;</li>
 * <li>death: put in the inventory, so they drop with the rest of it (or stay, with keepInventory);
 *     what doesn't fit is added to the death drops (or mailed, with keepInventory).</li>
 * </ul>
 */
public final class MenuSafety {
    private MenuSafety() {}

    /** Death overflow waiting for this player's {@link LivingDropsEvent}. */
    private static final Map<UUID, List<ItemStack>> DEATH_DROPS = new HashMap<>();
    /** While set, {@link #giveBack} never drops: whatever doesn't fit goes to /mail. */
    private static int safeReturns;

    // ------------------------------------------------------------------ events

    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) safely(() -> rescue(p, false));
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        beforeServerStops(event.getServer());
    }

    /** Runs before the server saves its players on /stop. */
    public static void beforeServerStops(MinecraftServer server) {
        beforeServerStops(List.copyOf(server.getPlayerList().getPlayers()));
    }

    /** The same for just these players (tests use it so they don't touch other tests' players). */
    public static void beforeServerStops(List<ServerPlayer> players) {
        safely(() -> players.forEach(p -> rescue(p, false)));
    }

    /** Registered at the lowest priority and skipped when cancelled, so only real deaths count. */
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) rescue(p, true);
    }

    /** Registered first and also when cancelled, so grave mods see these drops like any other. */
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        List<ItemStack> extra = DEATH_DROPS.remove(p.getUUID());
        if (extra == null) return;
        for (ItemStack s : extra) {
            if (event.isCanceled()) {
                mail(p, s); // nobody will spawn the drops: keep them safe
            } else {
                ItemEntity e = new ItemEntity(p.level(), p.getX(), p.getEyeY() - 0.3, p.getZ(), s);
                e.setDefaultPickUpDelay();
                event.getDrops().add(e);
            }
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        DEATH_DROPS.clear();
        safeReturns = 0;
    }

    // ------------------------------------------------------------------ handing items back

    /**
     * Gives an item back to a player from one of our menus. Normally that's the inventory, then the
     * ground, as vanilla does; but a player who is leaving (or has left) gets /mail instead of the ground.
     */
    public static void giveBack(ServerPlayer p, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (p.isRemoved() && p.getRemovalReason() != net.minecraft.world.entity.Entity.RemovalReason.CHANGED_DIMENSION) {
            mail(p, stack); // already saved: the inventory would never be loaded again
        } else if (safeReturns > 0 || p.hasDisconnected()) {
            insert(p, stack);
            if (!stack.isEmpty()) mail(p, stack);
        } else {
            Coins.giveOrDrop(p, stack);
        }
    }

    private static void safely(Runnable r) {
        safeReturns++;
        try {
            r.run();
        } finally {
            safeReturns--;
        }
    }

    /** Takes every real item out of the player's open menu, hands it back, and closes our menus. */
    private static void rescue(ServerPlayer p, boolean death) {
        AbstractContainerMenu menu = p.containerMenu;
        List<ItemStack> items = new ArrayList<>();
        if (menu instanceof ServerMenu ours) {
            items.addAll(ours.takeAllItems()); // a trade also ends here and the partner gets their side back
        } else if (!menu.getCarried().isEmpty()) {
            // Any other menu: only the cursor is ours to look after. Its own slots are vanilla's business.
            items.add(menu.getCarried());
            menu.setCarried(ItemStack.EMPTY);
        }
        if (death) deliverOnDeath(p, items);
        else items.forEach(s -> giveBack(p, s));
        if (menu instanceof ServerMenu && p.containerMenu == menu) p.doCloseContainer();
    }

    private static void deliverOnDeath(ServerPlayer p, List<ItemStack> items) {
        boolean keep = p.level().getGameRules().get(GameRules.KEEP_INVENTORY);
        for (ItemStack s : items) {
            insert(p, s); // dropped, or kept, with the rest of the inventory
            if (s.isEmpty()) continue;
            if (keep || p.isSpectator()) mail(p, s);
            else DEATH_DROPS.computeIfAbsent(p.getUUID(), k -> new ArrayList<>()).add(s);
        }
    }

    /**
     * Puts as much as fits into the main inventory and leaves the rest in {@code stack}. Not
     * {@code Inventory.add}: for a creative player that deletes whatever doesn't fit.
     */
    private static void insert(ServerPlayer p, ItemStack stack) {
        var inv = p.getInventory();
        while (!stack.isEmpty()) {
            int slot = inv.getSlotWithRemainingSpace(stack);
            if (slot == -1) slot = inv.getFreeSlot();
            if (slot == -1) return;
            ItemStack here = inv.getItem(slot);
            if (here.isEmpty()) {
                int n = Math.min(stack.getCount(), inv.getMaxStackSize(stack));
                inv.setItem(slot, stack.split(n));
            } else {
                int n = Math.min(stack.getCount(), inv.getMaxStackSize(here) - here.getCount());
                if (n <= 0) return;
                here.grow(n);
                stack.shrink(n);
            }
        }
    }

    private static void mail(ServerPlayer p, ItemStack stack) {
        AuctionData.get(p.level().getServer()).addMail(p.getUUID(), stack.copy());
        stack.setCount(0);
    }
}
