package com.marketplace.block;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/** Owner, price and pulse length of a Coin Acceptor, plus what it has earned. */
public class CoinAcceptorBlockEntity extends BlockEntity {
    public static final long DEFAULT_PRICE = 10;
    public static final int DEFAULT_PULSE = 20;

    private @Nullable UUID owner;
    private String ownerName = "?";
    private long price = DEFAULT_PRICE;
    private int pulseTicks = DEFAULT_PULSE;
    private long earned;

    public CoinAcceptorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.COIN_ACCEPTOR_BE.get(), pos, state);
    }

    public @Nullable UUID owner() { return owner; }
    public String ownerName() { return ownerName; }
    public long price() { return price; }
    public int pulseTicks() { return pulseTicks; }
    public long earned() { return earned; }

    public void setOwner(UUID owner, String name) {
        this.owner = owner;
        this.ownerName = name;
        setChanged();
    }

    public void setPrice(long price) {
        this.price = Math.max(0, Math.min(price, 1_000_000_000L));
        setChanged();
    }

    public void setPulseTicks(int ticks) {
        this.pulseTicks = Math.max(2, Math.min(ticks, 20 * 60));
        setChanged();
    }

    public void addEarned(long amount) {
        this.earned += amount;
        setChanged();
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.storeNullable("owner", UUIDUtil.CODEC, owner);
        output.putString("owner_name", ownerName);
        output.putLong("price", price);
        output.putInt("pulse", pulseTicks);
        output.putLong("earned", earned);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        owner = input.read("owner", UUIDUtil.CODEC).orElse(null);
        ownerName = input.getStringOr("owner_name", "?");
        price = input.getLongOr("price", DEFAULT_PRICE);
        pulseTicks = input.getIntOr("pulse", DEFAULT_PULSE);
        earned = input.getLongOr("earned", 0);
    }
}
