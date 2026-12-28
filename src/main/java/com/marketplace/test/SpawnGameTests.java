package com.marketplace.test;

import com.marketplace.Config;
import com.marketplace.MarketplaceCore;
import com.marketplace.home.SpawnCommand;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.config.PrepareSpawnTask;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.storage.LevelData;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Exact world spawn: /spawn, a first join and a death respawn without a bed land on the spawn block,
 * not on the roof of the building around it. Every test moves the world spawn into its own area and
 * puts it back before it returns, all in one call, so tests running side by side don't see each other's.
 */
final class SpawnGameTests {
    static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
            DeferredRegister.create(Registries.TEST_FUNCTION, MarketplaceCore.MODID);

    static final Map<String, Consumer<GameTestHelper>> TESTS = Map.of(
            "spawn_under_roof", SpawnGameTests::underRoof,
            "spawn_blocked", SpawnGameTests::blocked,
            "spawn_first_join", SpawnGameTests::firstJoin,
            "spawn_death_no_bed", SpawnGameTests::deathNoBed,
            "spawn_death_bed", SpawnGameTests::deathBed,
            "spawn_exact_off", SpawnGameTests::exactOff);

    static {
        TESTS.forEach((name, fn) -> FUNCTIONS.register(name, () -> fn));
    }

    private static final float YAW = 90f;
    private static final float PITCH = 20f;

    private SpawnGameTests() {}

    // ------------------------------------------------------------------ setup

    /** A closed stone room, inside x 1..5, z 1..5, y 2..3 (relative), floor at y 1 and roof at y 4. */
    private static void room(GameTestHelper h) {
        for (int x = 0; x <= 6; x++)
            for (int z = 0; z <= 6; z++)
                for (int y = 1; y <= 4; y++) {
                    boolean shell = y == 1 || y == 4 || x == 0 || x == 6 || z == 0 || z == 6;
                    h.setBlock(new BlockPos(x, y, z), shell ? Blocks.STONE : Blocks.AIR);
                }
    }

    private static boolean insideRoom(GameTestHelper h, BlockPos abs) {
        BlockPos r = h.relativePos(abs);
        return r.getX() >= 1 && r.getX() <= 5 && r.getZ() >= 1 && r.getZ() <= 5 && r.getY() >= 2 && r.getY() <= 3;
    }

    /** Runs body with the world spawn at spawn (facing YAW, PITCH), exactSpawn set, /spawn free and without cooldown. */
    private static void withSpawn(GameTestHelper h, BlockPos spawn, boolean exact, Runnable body) {
        MinecraftServer server = h.getLevel().getServer();
        LevelData.RespawnData old = server.getRespawnData();
        boolean oldExact = Config.SPAWN_EXACT.get();
        long oldFee = Config.SPAWN_FEE.get();
        int oldCooldown = Config.SPAWN_COOLDOWN.get();
        server.setRespawnData(LevelData.RespawnData.of(h.getLevel().dimension(), spawn, YAW, PITCH));
        Config.SPAWN_EXACT.set(exact);
        Config.SPAWN_FEE.set(0L);
        Config.SPAWN_COOLDOWN.set(0);
        try {
            body.run();
        } finally {
            server.setRespawnData(old);
            Config.SPAWN_EXACT.set(oldExact);
            Config.SPAWN_FEE.set(oldFee);
            Config.SPAWN_COOLDOWN.set(oldCooldown);
        }
    }

    @SuppressWarnings("removal")
    private static ServerPlayer playerAway(GameTestHelper h) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        BlockPos away = h.absolutePos(new BlockPos(20, 3, 20));
        p.teleportTo(h.getLevel(), away.getX() + 0.5, away.getY(), away.getZ() + 0.5, java.util.Set.of(), 0, 0, true);
        return p;
    }

    private static void spawnCommand(ServerPlayer p) {
        p.level().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "spawn");
    }

    private static boolean facing(ServerPlayer p) {
        return Math.abs(Mth.wrapDegrees(p.getYRot() - YAW)) < 0.01f && Math.abs(p.getXRot() - PITCH) < 0.01f;
    }

    /** A first join through the same steps as a real login: PrepareSpawnTask, then placeNewPlayer. */
    private static ServerPlayer join(MinecraftServer server, UUID id, String name) {
        PrepareSpawnTask task = new PrepareSpawnTask(server, new NameAndId(id, name));
        task.start(packet -> {});
        server.managedBlock(task::tick);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        return task.spawnPlayer(connection, CommonListenerCookie.createInitial(new GameProfile(id, name), false));
    }

    /** Dies and respawns the way the respawn screen does. */
    private static ServerPlayer respawn(ServerPlayer p) {
        return p.level().getServer().getPlayerList().respawn(p, false, Entity.RemovalReason.KILLED);
    }

    // ------------------------------------------------------------------ tests

    private static void underRoof(GameTestHelper h) {
        room(h);
        BlockPos spawn = h.absolutePos(new BlockPos(3, 2, 3));
        withSpawn(h, spawn, true, () -> {
            ServerPlayer p = playerAway(h);
            spawnCommand(p);
            h.assertTrue(p.blockPosition().equals(spawn), "/spawn lands on the spawn block inside the room, not on the roof: at "
                    + h.relativePos(p.blockPosition()));
            h.assertTrue(facing(p), "/spawn uses the spawn's saved facing: " + p.getYRot() + " / " + p.getXRot());
        });
        h.succeed();
    }

    private static void blocked(GameTestHelper h) {
        room(h);
        BlockPos spawn = h.absolutePos(new BlockPos(3, 2, 3));
        // A pillar fills the spawn block from floor to roof.
        h.setBlock(new BlockPos(3, 2, 3), Blocks.STONE);
        h.setBlock(new BlockPos(3, 3, 3), Blocks.STONE);
        withSpawn(h, spawn, true, () -> {
            ServerPlayer p = playerAway(h);
            spawnCommand(p);
            BlockPos at = p.blockPosition();
            int dx = Math.abs(at.getX() - spawn.getX()), dz = Math.abs(at.getZ() - spawn.getZ());
            h.assertTrue(at.getY() == spawn.getY() && dx + dz == 1, "blocked spawn: the closest free spot next to the pillar, at "
                    + h.relativePos(at));
            h.assertTrue(h.getLevel().getBlockState(at).isAir() && h.getLevel().getBlockState(at.below()).is(Blocks.STONE),
                    "standing in air on the floor");
        });
        // A spawn in mid-air, with no floor, drops to the floor below it.
        h.setBlock(new BlockPos(3, 2, 3), Blocks.AIR);
        h.setBlock(new BlockPos(3, 3, 3), Blocks.AIR);
        BlockPos midAir = h.absolutePos(new BlockPos(3, 3, 3));
        withSpawn(h, midAir, true, () -> {
            ServerPlayer p = playerAway(h);
            spawnCommand(p);
            h.assertTrue(p.blockPosition().equals(spawn), "spawn with no floor: the floor just below, at " + h.relativePos(p.blockPosition()));
        });
        h.succeed();
    }

    private static void firstJoin(GameTestHelper h) {
        room(h);
        MinecraftServer server = h.getLevel().getServer();
        BlockPos spawn = h.absolutePos(new BlockPos(3, 2, 3));
        withSpawn(h, spawn, true, () -> {
            UUID id = UUID.randomUUID();
            String name = "Pjoin" + Integer.toHexString(id.hashCode() & 0xFFFF);
            ServerPlayer p = join(server, id, name);
            h.assertTrue(p.blockPosition().equals(spawn), "a first join starts inside the room, at " + h.relativePos(p.blockPosition()));
            h.assertTrue(facing(p), "a first join uses the spawn's saved facing");

            // A returning player logs in where they logged out, even far from spawn.
            BlockPos away = h.absolutePos(new BlockPos(15, 6, 15));
            p.teleportTo(h.getLevel(), away.getX() + 0.5, away.getY(), away.getZ() + 0.5, java.util.Set.of(), 0, 0, true);
            server.getPlayerList().remove(p);
            ServerPlayer back = join(server, id, name);
            h.assertTrue(back.blockPosition().equals(away), "a returning player isn't moved on login: at " + h.relativePos(back.blockPosition()));
            server.getPlayerList().remove(back);
        });
        h.succeed();
    }

    private static void deathNoBed(GameTestHelper h) {
        room(h);
        BlockPos spawn = h.absolutePos(new BlockPos(3, 2, 3));
        withSpawn(h, spawn, true, () -> {
            ServerPlayer p = playerAway(h);
            h.assertTrue(p.getRespawnConfig() == null, "no bed set");
            ServerPlayer after = respawn(p);
            h.assertTrue(after.blockPosition().equals(spawn), "death without a bed respawns inside the room, at "
                    + h.relativePos(after.blockPosition()));
            h.assertTrue(facing(after), "respawn uses the spawn's saved facing");
            after.level().getServer().getPlayerList().remove(after);

            // A bed that has since been broken counts as no bed.
            ServerPlayer q = playerAway(h);
            q.setRespawnPosition(new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(h.getLevel().dimension(),
                    h.absolutePos(new BlockPos(12, 2, 3)), 0, 0), false), false);
            ServerPlayer afterBroken = respawn(q);
            h.assertTrue(afterBroken.blockPosition().equals(spawn), "a missing bed respawns inside the room, at "
                    + h.relativePos(afterBroken.blockPosition()));
            afterBroken.level().getServer().getPlayerList().remove(afterBroken);
        });
        h.succeed();
    }

    private static void deathBed(GameTestHelper h) {
        room(h);
        ServerLevel level = h.getLevel();
        // A bed outside the room, on a floor.
        BlockPos foot = new BlockPos(12, 2, 3);
        for (int x = 10; x <= 15; x++)
            for (int z = 1; z <= 5; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
                h.setBlock(new BlockPos(x, 3, z), Blocks.AIR);
            }
        BlockState bed = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
        h.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT));
        h.setBlock(foot.east(), bed.setValue(BedBlock.PART, BedPart.HEAD));
        BlockPos head = h.absolutePos(foot.east());
        BlockPos spawn = h.absolutePos(new BlockPos(3, 2, 3));
        withSpawn(h, spawn, true, () -> {
            ServerPlayer p = playerAway(h);
            p.setRespawnPosition(new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(level.dimension(), head, 0, 0), false), false);
            ServerPlayer after = respawn(p);
            BlockPos at = after.blockPosition();
            h.assertTrue(!at.equals(spawn) && at.distManhattan(head) <= 4, "a valid bed still wins: respawned at "
                    + h.relativePos(at) + ", bed head at " + h.relativePos(head));
            after.level().getServer().getPlayerList().remove(after);
        });
        h.succeed();
    }

    private static void exactOff(GameTestHelper h) {
        room(h);
        MinecraftServer server = h.getLevel().getServer();
        BlockPos spawn = h.absolutePos(new BlockPos(3, 2, 3));
        withSpawn(h, spawn, false, () -> {
            ServerPlayer p = playerAway(h);
            spawnCommand(p);
            h.assertTrue(!insideRoom(h, p.blockPosition()), "exactSpawn off: /spawn uses vanilla's spot outside the room, at "
                    + h.relativePos(p.blockPosition()));

            ServerPlayer q = playerAway(h);
            ServerPlayer after = respawn(q);
            h.assertTrue(!insideRoom(h, after.blockPosition()), "exactSpawn off: a death respawn uses vanilla's spot, at "
                    + h.relativePos(after.blockPosition()));
            server.getPlayerList().remove(after);

            UUID id = UUID.randomUUID();
            ServerPlayer joined = join(server, id, "Poff" + Integer.toHexString(id.hashCode() & 0xFFFF));
            h.assertTrue(!insideRoom(h, joined.blockPosition()), "exactSpawn off: a first join uses vanilla's spot, at "
                    + h.relativePos(joined.blockPosition()));
            server.getPlayerList().remove(joined);
            SpawnCommand.clearCooldown(p.getUUID());
        });
        h.succeed();
    }
}
