package com.marketplace.mixin;

import com.marketplace.shop.ShopManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla hoppers, hopper minecarts and droppers reach chests through {@code getBlockContainer}
 * rather than capabilities. Hiding shop chests here stops them inserting or extracting.
 * (Modded pipes use capabilities; see MarketplaceCore#registerCapabilities.)
 */
@Mixin(HopperBlockEntity.class)
public abstract class HopperBlockEntityMixin {
    @Inject(method = "getBlockContainer", at = @At("HEAD"), cancellable = true)
    private static void marketplace$hideShopChests(Level level, BlockPos pos, BlockState state, CallbackInfoReturnable<Container> cir) {
        if (ShopManager.isProtectedContainer(level, pos, state)) {
            cir.setReturnValue(null);
        }
    }
}
