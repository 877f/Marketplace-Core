package com.marketplace.mob;

import com.marketplace.Config;
import com.marketplace.item.Coins;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Hostile mobs killed by a player may drop coins. Every kill lowers that chunk's multiplier, which
 * recovers over time, so a kill chamber that sees hundreds of deaths quickly stops paying out.
 */
public final class MobCoinDrops {
    private MobCoinDrops() {}

    private record Key(ResourceKey<Level> dim, long chunk) {}

    private record Density(double multiplier, long updatedMillis) {}

    private static final Map<Key, Density> DENSITY = new HashMap<>();

    public static void onDeath(LivingDeathEvent event) {
        LivingEntity mob = event.getEntity();
        if (!Config.MOB_DROPS_ENABLED.get() || !(mob instanceof Enemy) || !(mob.level() instanceof ServerLevel level)) return;
        if (!(mob.getKillCredit() instanceof Player) && !(event.getSource().getEntity() instanceof Player)) return;

        int cx = mob.blockPosition().getX() >> 4;
        int cz = mob.blockPosition().getZ() >> 4;
        Key key = new Key(level.dimension(), ((long) cx << 32) | (cz & 0xFFFFFFFFL));
        double multiplier = currentMultiplier(key);
        // Record the kill whether or not coins drop, so a farm can't dodge the penalty.
        DENSITY.put(key, new Density(multiplier * (1.0 - Config.ANTI_FARM_PENALTY.get()), System.currentTimeMillis()));
        if (DENSITY.size() > 10_000) prune();

        RandomSource rand = level.getRandom();
        if (rand.nextDouble() >= Config.MOB_DROP_CHANCE.get() * multiplier) return;
        long min = Config.MOB_DROP_MIN.get();
        long max = Math.max(min, Config.MOB_DROP_MAX.get());
        long amount = min + (max > min ? (long) (rand.nextDouble() * (max - min + 1)) : 0);
        for (ItemStack stack : Coins.toStacks(amount)) {
            mob.spawnAtLocation(level, stack);
        }
    }

    private static double currentMultiplier(Key key) {
        Density d = DENSITY.get(key);
        if (d == null) return 1.0;
        double minutes = (System.currentTimeMillis() - d.updatedMillis()) / 60_000.0;
        return Math.min(1.0, d.multiplier() + minutes * Config.ANTI_FARM_RECOVERY_PER_MINUTE.get());
    }

    private static void prune() {
        DENSITY.keySet().removeIf(k -> currentMultiplier(k) >= 1.0);
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        DENSITY.clear();
    }
}
