package com.marketplace.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.marketplace.home.SpawnPoint;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.config.PrepareSpawnTask;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A player's very first join: vanilla picks the highest block under open sky near the world spawn.
 * With exactSpawn on, a player with no saved position starts on the exact spawn block instead (see
 * {@link SpawnPoint}). A player with a saved position, so every returning player, is never touched.
 */
@Mixin(PrepareSpawnTask.class)
public abstract class PrepareSpawnTaskMixin {
    @Shadow @Final private MinecraftServer server;

    @ModifyVariable(method = "start", at = @At("STORE"))
    private CompletableFuture<Vec3> marketplace$exactFirstSpawn(CompletableFuture<Vec3> spawnPosition,
            @Local ServerPlayer.SavedPosition loadedPosition, @Local ServerLevel spawnLevel) {
        if (loadedPosition.position().isPresent()) return spawnPosition;
        // A new player whose saved dimension is missing or elsewhere still gets vanilla's spot.
        if (spawnLevel != server.findRespawnDimension()) return spawnPosition;
        Vec3 exact = SpawnPoint.exact(server);
        if (exact == null) return spawnPosition;
        spawnPosition.cancel(false);
        return CompletableFuture.completedFuture(exact);
    }
}
