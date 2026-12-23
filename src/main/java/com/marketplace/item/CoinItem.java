package com.marketplace.item;

import com.marketplace.economy.Economy;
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

/** A physical coin. Right-click deposits the whole stack into your balance. */
public class CoinItem extends Item {
    private final long value;

    public CoinItem(Properties properties, long value) {
        super(properties);
        this.value = value;
    }

    public long value() {
        return value;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp) {
            ItemStack stack = player.getItemInHand(hand);
            long amount = value * stack.getCount();
            if (Economy.deposit(sp.level().getServer(), sp.getUUID(), amount, "coin_deposit")) {
                player.setItemInHand(hand, ItemStack.EMPTY);
                sp.sendSystemMessage(Component.literal("Deposited " + Money.format(amount) + ". Balance: "
                        + Money.format(Economy.balance(sp.level().getServer(), sp.getUUID()))).withStyle(ChatFormatting.GREEN));
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> builder, TooltipFlag flag) {
        builder.accept(Component.literal("Worth " + Money.format(value) + " each").withStyle(ChatFormatting.GRAY));
        builder.accept(Component.literal("Right-click to deposit").withStyle(ChatFormatting.DARK_GRAY));
    }
}
