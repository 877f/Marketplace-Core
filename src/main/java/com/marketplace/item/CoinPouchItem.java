package com.marketplace.item;

import com.marketplace.economy.Money;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/**
 * Holds coins in one slot.
 * Right-click: pull every loose coin in your inventory into the pouch.
 * Sneak + right-click: empty the pouch back out as coins.
 */
public class CoinPouchItem extends Item {
    public CoinPouchItem(Properties properties) {
        super(properties);
    }

    public static long getCoins(ItemStack stack) {
        Long v = stack.get(ModItems.POUCH_COINS.get());
        return v == null ? 0 : v;
    }

    public static void setCoins(ItemStack stack, long amount) {
        if (amount <= 0) stack.remove(ModItems.POUCH_COINS.get());
        else stack.set(ModItems.POUCH_COINS.get(), amount);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        ItemStack pouch = player.getItemInHand(hand);
        long stored = getCoins(pouch);

        if (player.isShiftKeyDown()) {
            if (stored == 0) {
                sp.sendSystemMessage(Component.literal("The pouch is empty.").withStyle(ChatFormatting.GRAY));
            } else if (!Coins.fits(player, stored)) {
                sp.sendSystemMessage(Component.literal("Not enough inventory space to empty the pouch.").withStyle(ChatFormatting.RED));
            } else {
                setCoins(pouch, 0);
                Coins.give(player, stored);
                sp.sendSystemMessage(Component.literal("Took " + Money.format(stored) + " out of the pouch.").withStyle(ChatFormatting.GREEN));
            }
        } else {
            long taken = Coins.takeLooseCoins(player);
            if (taken == 0) {
                sp.sendSystemMessage(Component.literal("No loose coins to store. Sneak + right-click to empty the pouch.").withStyle(ChatFormatting.GRAY));
            } else {
                setCoins(pouch, stored + taken);
                sp.sendSystemMessage(Component.literal("Stored " + Money.format(taken) + ". Pouch holds " + Money.format(stored + taken) + ".").withStyle(ChatFormatting.GREEN));
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> builder, TooltipFlag flag) {
        builder.accept(Component.literal("Contains: " + Money.format(getCoins(stack))).withStyle(ChatFormatting.GOLD));
        builder.accept(Component.literal("Right-click: store loose coins").withStyle(ChatFormatting.DARK_GRAY));
        builder.accept(Component.literal("Sneak + right-click: empty").withStyle(ChatFormatting.DARK_GRAY));
    }
}
