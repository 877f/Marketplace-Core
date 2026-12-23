package com.marketplace.block;

import com.marketplace.economy.Money;
import com.marketplace.gui.Gui;
import com.marketplace.gui.ServerMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Owner settings for a Coin Acceptor: price and pulse length. */
public class CoinAcceptorMenu extends ServerMenu {
    private static final int PRICE_MINUS = 10, PRICE = 11, PRICE_PLUS = 12;
    private static final int PULSE_MINUS = 14, PULSE = 15, PULSE_PLUS = 16;
    private static final int INFO = 22;

    private final ServerLevel level;
    private final BlockPos pos;

    public static void open(ServerPlayer player, ServerLevel level, BlockPos pos) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new CoinAcceptorMenu(id, inv, level, pos), Component.literal("Coin Acceptor")));
    }

    private CoinAcceptorMenu(int id, Inventory inventory, ServerLevel level, BlockPos pos) {
        super(id, inventory, 3);
        this.level = level;
        this.pos = pos.immutable();
        refresh();
    }

    private CoinAcceptorBlockEntity be() {
        return level.getBlockEntity(pos) instanceof CoinAcceptorBlockEntity be ? be : null;
    }

    @Override
    protected boolean isInputSlot(int index) {
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player p) {
        return be() != null && p.distanceToSqr(Vec3.atCenterOf(pos)) < 64;
    }

    @Override
    protected void onButton(int index, int button, ContainerInput input) {
        CoinAcceptorBlockEntity be = be();
        if (be == null) return;
        boolean shift = input == ContainerInput.QUICK_MOVE;
        long priceStep = shift ? Money.GOLD : button == 1 ? Money.SILVER : Money.COPPER;
        int pulseStep = shift ? 100 : button == 1 ? 20 : 2;
        switch (index) {
            case PRICE_MINUS -> be.setPrice(be.price() - priceStep);
            case PRICE_PLUS -> be.setPrice(be.price() + priceStep);
            case PULSE_MINUS -> be.setPulseTicks(be.pulseTicks() - pulseStep);
            case PULSE_PLUS -> be.setPulseTicks(be.pulseTicks() + pulseStep);
            default -> { return; }
        }
        refresh();
    }

    private void refresh() {
        for (int i = 0; i < guiSize; i++) set(i, Gui.filler());
        CoinAcceptorBlockEntity be = be();
        if (be == null) return;
        set(PRICE_MINUS, Gui.button(Items.STAINED_GLASS_PANE.red(), "- Price", ChatFormatting.RED, "Left: -1c  Right: -1s  Shift: -1g"));
        set(PRICE, Gui.button(Items.GOLD_NUGGET, "Price: " + Money.format(be.price()), ChatFormatting.GOLD, "0 = free (just a button)"));
        set(PRICE_PLUS, Gui.button(Items.STAINED_GLASS_PANE.lime(), "+ Price", ChatFormatting.GREEN, "Left: +1c  Right: +1s  Shift: +1g"));
        set(PULSE_MINUS, Gui.button(Items.STAINED_GLASS_PANE.red(), "- Pulse", ChatFormatting.RED, "Left: -0.1s  Right: -1s  Shift: -5s"));
        set(PULSE, Gui.button(Items.REDSTONE, String.format("Pulse: %.1fs", be.pulseTicks() / 20.0), ChatFormatting.RED,
                "How long the redstone signal stays on"));
        set(PULSE_PLUS, Gui.button(Items.STAINED_GLASS_PANE.lime(), "+ Pulse", ChatFormatting.GREEN, "Left: +0.1s  Right: +1s  Shift: +5s"));
        set(INFO, Gui.button(Items.BOOK, "Earned so far: " + Money.format(be.earned()), ChatFormatting.AQUA,
                "Owner: " + be.ownerName(), "Payments go straight to your balance."));
    }
}
