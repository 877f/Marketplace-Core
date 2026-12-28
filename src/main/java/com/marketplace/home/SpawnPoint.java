package com.marketplace.home;

import com.marketplace.Config;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import org.jspecify.annotations.Nullable;

/**
 * The exact world spawn. Vanilla puts new and respawning players on the highest block under open sky
 * near the spawn point, so a spawn inside a building lands them on its roof. With {@code exactSpawn}
 * on, /spawn, a first join and a death respawn without a bed or anchor use the spawn block itself, or
 * the closest safe spot around it.
 */
public final class SpawnPoint {
    /** How far the search for a safe spot goes from a blocked spawn: blocks out, and blocks up or down. */
    public static final int REACH = 5;
    public static final int REACH_Y = 3;

    /** Offsets around the spawn, closest first. */
    private static final List<BlockPos> OFFSETS = offsets();

    private SpawnPoint() {}

    /**
     * Where a player should stand at the world spawn: the bottom centre of the spawn block when a player
     * fits there on a floor, else of the closest safe spot within {@link #REACH} blocks. Null if there is
     * none, so the caller can fall back to vanilla.
     */
    public static @Nullable Vec3 find(ServerLevel level, BlockPos spawn) {
        for (BlockPos offset : OFFSETS) {
            BlockPos feet = spawn.offset(offset);
            if (safe(level, feet)) return Vec3.atBottomCenterOf(feet);
        }
        return null;
    }

    /** The exact spot for the world spawn, or null when exactSpawn is off or nothing nearby is safe. */
    public static @Nullable Vec3 exact(MinecraftServer server) {
        if (!Config.SPAWN_EXACT.get()) return null;
        return find(server.findRespawnDimension(), server.getRespawnData().pos());
    }

    /** A player fits at feet (no blocks, liquid or harmful blocks), standing on a floor, inside the world. */
    public static boolean safe(ServerLevel level, BlockPos feet) {
        if (feet.getY() - 1 < level.getMinY() || feet.getY() + 1 > level.getMaxY()) return false;
        if (!level.getWorldBorder().isWithinBounds(feet)) return false;
        AABB box = EntityTypes.PLAYER.getDimensions().makeBoundingBox(Vec3.atBottomCenterOf(feet));
        if (!level.noCollision(box) || level.containsAnyLiquid(box)) return false;
        if (harmful(level.getBlockState(feet)) || harmful(level.getBlockState(feet.above()))) return false;
        BlockPos below = feet.below();
        BlockState floor = level.getBlockState(below);
        return !floor.getCollisionShape(level, below).isEmpty() && floor.getFluidState().isEmpty() && !harmful(floor);
    }

    private static boolean harmful(BlockState state) {
        return state.is(BlockTags.FIRE) || state.is(BlockTags.CAMPFIRES) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.COBWEB) || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.LAVA)
                || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY);
    }

    private static List<BlockPos> offsets() {
        List<BlockPos> list = new ArrayList<>();
        for (int y = -REACH_Y; y <= REACH_Y; y++)
            for (int x = -REACH; x <= REACH; x++)
                for (int z = -REACH; z <= REACH; z++)
                    list.add(new BlockPos(x, y, z));
        // Closest first; at the same distance, level before up before down, so a tie keeps the same floor.
        list.sort(Comparator.<BlockPos>comparingInt(p -> p.getX() * p.getX() + p.getY() * p.getY() + p.getZ() * p.getZ())
                .thenComparingInt(p -> p.getY() == 0 ? 0 : p.getY() > 0 ? 1 : 2)
                .thenComparingInt(p -> Math.abs(p.getY())));
        return List.copyOf(list);
    }

    /**
     * A death respawn with no bed or respawn anchor (none set, or it's gone or blocked) goes to the exact
     * spawn. A valid bed or anchor, leaving the End, and a spot another mod already chose are left alone.
     */
    public static void onRespawnPosition(PlayerRespawnPositionEvent event) {
        if (event.isFromEndFight() || !(event.getEntity() instanceof ServerPlayer player)) return;
        TeleportTransition t = event.getTeleportTransition();
        if (t != event.getOriginalTeleportTransition()) return;
        MinecraftServer server = player.level().getServer();
        ServerPlayer.RespawnConfig config = player.getRespawnConfig();
        boolean worldSpawn = config == null
                || server.getLevel(ServerPlayer.RespawnConfig.getDimensionOrDefault(config)) == null
                || t.missingRespawnBlock();
        if (!worldSpawn) return;
        Vec3 pos = exact(server);
        if (pos == null) return;
        LevelData.RespawnData data = server.getRespawnData();
        event.setTeleportTransition(new TeleportTransition(server.findRespawnDimension(), pos, Vec3.ZERO, data.yaw(), data.pitch(),
                t.missingRespawnBlock(), t.asPassenger(), t.relatives(), t.postTeleportTransition()));
    }
}
