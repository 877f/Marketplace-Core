package com.marketplace.block;

import com.marketplace.Perms;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

/** Only the owner (or an admin) can break a Coin Acceptor; placing one needs a permission. */
public final class AcceptorProtection {
    private AcceptorProtection() {}

    public static void onBreak(BreakBlockEvent event) {
        if (!(event.getLevel().getBlockEntity(event.getPos()) instanceof CoinAcceptorBlockEntity be)) return;
        if (be.owner() == null || CoinAcceptorBlock.isOwner(event.getPlayer(), be)) return;
        event.setCanceled(true);
        event.getPlayer().sendSystemMessage(Component.literal("This Coin Acceptor belongs to " + be.ownerName() + ".").withStyle(ChatFormatting.RED));
    }

    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getPlacedBlock().getBlock() instanceof CoinAcceptorBlock)) return;
        if (event.getEntity() instanceof ServerPlayer p && !Perms.has(p, Perms.ACCEPTOR_PLACE)) {
            event.setCanceled(true);
            p.sendSystemMessage(Component.literal("You don't have permission to place Coin Acceptors.").withStyle(ChatFormatting.RED));
        }
    }
}
