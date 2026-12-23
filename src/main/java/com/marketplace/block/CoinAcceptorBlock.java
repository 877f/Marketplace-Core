package com.marketplace.block;

import com.marketplace.Perms;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.item.CoinItem;
import com.marketplace.item.CoinPouchItem;
import com.marketplace.item.Coins;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * Pay the owner's price to get a redstone pulse. Pays from the coins in your hand (change is given
 * back) or, if you aren't holding enough, from your balance. Owner: sneak + right-click with an
 * empty hand to set the price and pulse length.
 */
public class CoinAcceptorBlock extends Block implements EntityBlock {
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    public CoinAcceptorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(POWERED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(POWERED);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CoinAcceptorBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack stack) {
        super.setPlacedBy(level, pos, state, by, stack);
        if (by instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof CoinAcceptorBlockEntity be) {
            be.setOwner(p.getUUID(), p.getScoreboardName());
            p.sendSystemMessage(Component.literal("Coin Acceptor placed. Sneak + right-click it with an empty hand to set the price.")
                    .withStyle(ChatFormatting.GREEN));
        }
    }

    public static boolean isOwner(Player p, CoinAcceptorBlockEntity be) {
        return p.getUUID().equals(be.owner()) || (p instanceof ServerPlayer sp && Perms.has(sp, Perms.ADMIN_SHOPS));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof CoinAcceptorBlockEntity be)) return InteractionResult.PASS;
        if (player.isShiftKeyDown() && isOwner(player, be)) {
            CoinAcceptorMenu.open(sp, sl, pos);
            return InteractionResult.SUCCESS;
        }
        pay(state, sl, pos, sp, be, ItemStack.EMPTY, InteractionHand.MAIN_HAND);
        return InteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof CoinAcceptorBlockEntity be)) return InteractionResult.PASS;
        if (!(stack.getItem() instanceof CoinItem) && !(stack.getItem() instanceof CoinPouchItem)) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        pay(state, sl, pos, sp, be, stack, hand);
        return InteractionResult.SUCCESS;
    }

    private void pay(BlockState state, ServerLevel level, BlockPos pos, ServerPlayer player, CoinAcceptorBlockEntity be, ItemStack held, InteractionHand hand) {
        if (state.getValue(POWERED)) return; // still pulsing
        MinecraftServer server = level.getServer();
        long price = be.price();
        boolean self = player.getUUID().equals(be.owner());

        if (price > 0 && !self) {
            long heldValue = Coins.valueOf(held);
            if (heldValue >= price) {
                // Pay with the coins in hand; change comes back as coins (or stays in the pouch).
                if (held.getItem() instanceof CoinPouchItem) {
                    CoinPouchItem.setCoins(held, heldValue - price);
                } else {
                    player.setItemInHand(hand, ItemStack.EMPTY);
                    Coins.give(player, heldValue - price);
                }
                if (be.owner() != null) Economy.deposit(server, be.owner(), price, "coin_acceptor");
            } else {
                if (be.owner() == null || !Economy.has(server, player.getUUID(), price)) {
                    player.sendSystemMessage(Component.literal("This costs " + Money.format(price) + ".").withStyle(ChatFormatting.RED));
                    level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.BLOCKS, 0.6f, 1.0f);
                    return;
                }
                if (!Economy.transfer(server, player.getUUID(), be.owner(), price, "coin_acceptor")) return;
            }
            be.addEarned(price);
            player.sendSystemMessage(Component.literal("Paid " + Money.format(price) + ".").withStyle(ChatFormatting.GREEN));
        }

        level.setBlock(pos, state.setValue(POWERED, true), Block.UPDATE_ALL);
        updateNeighbours(level, pos);
        level.scheduleTick(pos, this, be.pulseTicks());
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0f, 1.4f);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(POWERED)) {
            level.setBlock(pos, state.setValue(POWERED, false), Block.UPDATE_ALL);
            updateNeighbours(level, pos);
        }
    }

    private void updateNeighbours(Level level, BlockPos pos) {
        level.updateNeighborsAt(pos, this, null);
        for (Direction d : Direction.values()) level.updateNeighborsAt(pos.relative(d), this, null);
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(POWERED) ? 15 : 0;
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(POWERED) ? 15 : 0;
    }
}
