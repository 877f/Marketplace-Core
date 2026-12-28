package com.marketplace.fund;

import com.marketplace.Perms;
import com.marketplace.economy.Economy;
import com.marketplace.economy.Money;
import com.marketplace.gui.Gui;
import com.marketplace.gui.ServerMenu;
import com.marketplace.item.ModItems;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/**
 * /fund: a list of open funds; click one to chip in. Amount buttons add up a pending amount and
 * nothing is taken until Confirm, so a stray click can't spend money. Admins also get the reward
 * commands, Run reward and Cancel &amp; refund (which needs a second click).
 */
public class FundMenu extends ServerMenu {
    private static final int PER_PAGE = 45;
    private static final int PREV = 48;
    private static final int HELP = 49;
    private static final int NEXT = 50;

    private static final int SHOW = 4;
    private static final int[] AMOUNT_SLOTS = {19, 20, 21, 22, 23};
    private static final long[] AMOUNTS = {Money.SILVER, 10 * Money.SILVER, Money.GOLD, 10 * Money.GOLD, 100 * Money.GOLD};
    private static final int ALL_NEEDED = 24;
    private static final int CLEAR = 25;
    private static final int CONFIRM = 31;
    private static final int CUSTOM = 40;
    private static final int BACK = 45;
    private static final int REWARDS = 50;
    private static final int RUN = 51;
    private static final int CANCEL = 53;

    private int page = 0;
    /** The fund being viewed, or null for the list. */
    private @Nullable String selected;
    private long pending;
    private boolean cancelArmed;
    private boolean runArmed;
    private final List<Fund> shown = new ArrayList<>();

    public static void open(ServerPlayer player) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new FundMenu(id, inv), Component.literal("Server Funds")));
    }

    private FundMenu(int id, Inventory inventory) {
        super(id, inventory, 6);
        refresh();
    }

    @Override
    protected boolean isInputSlot(int index) {
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        return ItemStack.EMPTY;
    }

    private MinecraftServer server() {
        return player.level().getServer();
    }

    private boolean isAdmin() {
        return Perms.has(player, Perms.ADMIN_FUND);
    }

    private @Nullable Fund current() {
        return selected == null ? null : FundData.get(server()).get(selected);
    }

    @Override
    protected void onButton(int index, int button, ContainerInput input) {
        if (selected == null) {
            if (index < PER_PAGE && index < shown.size()) {
                selected = shown.get(index).name;
                pending = 0;
                cancelArmed = false;
                runArmed = false;
            } else if (index == PREV && page > 0) {
                page--;
            } else if (index == NEXT) {
                page++;
            }
            refresh();
            return;
        }

        Fund f = current();
        if (f == null || index == BACK) {
            selected = null;
            refresh();
            return;
        }
        boolean wasArmed = cancelArmed;
        boolean wasRunArmed = runArmed;
        cancelArmed = false;
        runArmed = false;
        for (int i = 0; i < AMOUNT_SLOTS.length; i++) {
            if (index == AMOUNT_SLOTS[i]) pending = Math.min(f.remaining(), pending + AMOUNTS[i]);
        }
        if (index == ALL_NEEDED) {
            pending = f.remaining();
        } else if (index == CLEAR) {
            pending = 0;
        } else if (index == CONFIRM && pending > 0) {
            if (Funds.contribute(server(), player, f, pending) > 0) pending = 0;
        } else if (index == RUN && isAdmin() && f.isMet()) {
            if (wasRunArmed) {
                Funds.runReward(player.createCommandSourceStack(), f);
                selected = null;
            } else {
                runArmed = true; // like Cancel: a second click runs it
            }
        } else if (index == CANCEL && isAdmin()) {
            if (wasArmed) {
                Funds.cancel(server(), f, player.getScoreboardName());
                selected = null;
            } else {
                cancelArmed = true;
            }
        }
        refresh();
    }

    private void refresh() {
        for (int i = 0; i < guiSize; i++) set(i, ItemStack.EMPTY);
        if (selected != null && current() == null) selected = null;
        if (selected == null) drawList();
        else drawFund(current());
        fill();
    }

    // ------------------------------------------------------------------ list

    private void drawList() {
        shown.clear();
        List<Fund> all = new ArrayList<>(FundData.get(server()).all());
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.max(0, Math.min(page, pages - 1));
        for (int i = page * PER_PAGE; i < Math.min(all.size(), (page + 1) * PER_PAGE); i++) shown.add(all.get(i));
        for (int slot = 0; slot < shown.size(); slot++) set(slot, fundItem(shown.get(slot), true));
        for (int i = PER_PAGE; i < guiSize; i++) set(i, Gui.filler());
        set(HELP, all.isEmpty()
                ? Gui.button(Items.BARRIER, "No funds are open", ChatFormatting.GRAY, "Admins start one with", "/fund create <name> <goal>")
                : Gui.button(Items.BOOK, "Server funds", ChatFormatting.GOLD, "Everyone chips in toward a reward", "for the whole server. When the goal",
                        "is met, an admin delivers it.", "", "Click a fund to chip in."));
        if (page > 0) set(PREV, Gui.button(Items.PAPER, "Previous page", ChatFormatting.WHITE, "Page " + page + "/" + pages));
        if (page < pages - 1) set(NEXT, Gui.button(Items.PAPER, "Next page", ChatFormatting.WHITE, "Page " + (page + 2) + "/" + pages));
    }

    private ItemStack fundItem(Fund f, boolean clickHint) {
        List<Component> lore = new ArrayList<>();
        for (String line : wrap(f.description, 36)) lore.add(Gui.text(line, ChatFormatting.GRAY));
        if (!f.description.isEmpty()) lore.add(Component.empty());
        lore.add(Gui.text("Raised: " + Money.format(f.raised()) + " of " + Money.format(f.goal), ChatFormatting.YELLOW));
        lore.add(Funds.progressBar(f, 20));
        lore.add(Gui.text("Contributors: " + f.contributions.size(), ChatFormatting.GRAY));
        long mine = f.given(player.getUUID());
        if (mine > 0) lore.add(Gui.text("You gave: " + Money.format(mine), ChatFormatting.GREEN));
        if (isAdmin()) lore.add(Gui.text("Reward commands: " + f.rewards.size(), ChatFormatting.DARK_AQUA));
        lore.add(Component.empty());
        if (f.isMet()) lore.add(Gui.text("Goal reached! Waiting for an admin.", ChatFormatting.GREEN));
        else if (clickHint) lore.add(Gui.text("Click to chip in", ChatFormatting.GREEN));
        else lore.add(Gui.text("Still needed: " + Money.format(f.remaining()), ChatFormatting.GOLD));
        return Gui.button(f.isMet() ? Items.BEACON : Items.GOLD_BLOCK, Gui.text(f.name, ChatFormatting.GOLD, ChatFormatting.BOLD), lore);
    }

    // ------------------------------------------------------------------ one fund

    private void drawFund(Fund f) {
        set(SHOW, fundItem(f, false));
        long balance = Economy.balance(server(), player.getUUID());
        if (!f.isMet()) {
            Item[] icons = {ModItems.SILVER_COIN.get(), ModItems.SILVER_COIN.get(), ModItems.GOLD_COIN.get(), ModItems.GOLD_COIN.get(),
                    ModItems.COIN_POUCH.get()};
            int[] counts = {1, 10, 1, 10, 1};
            for (int i = 0; i < AMOUNT_SLOTS.length; i++) {
                ItemStack b = Gui.button(icons[i], "+" + Money.format(AMOUNTS[i]), ChatFormatting.YELLOW, "Add to the amount below");
                b.setCount(counts[i]);
                set(AMOUNT_SLOTS[i], b);
            }
            set(ALL_NEEDED, Gui.button(Items.EMERALD, "Everything still needed", ChatFormatting.GREEN, Money.format(f.remaining())));
            set(CLEAR, Gui.button(Items.BARRIER, "Clear", ChatFormatting.RED, "Reset the amount to 0"));
            if (pending <= 0) {
                set(CONFIRM, Gui.button(Items.STAINED_GLASS_PANE.gray(), "Pick an amount above", ChatFormatting.GRAY,
                        "Your balance: " + Money.format(balance)));
            } else if (pending > balance) {
                set(CONFIRM, Gui.button(Items.STAINED_GLASS_PANE.red(), "Chip in " + Money.format(pending), ChatFormatting.RED,
                        "You only have " + Money.format(balance) + "."));
            } else {
                set(CONFIRM, Gui.button(Items.CONCRETE.lime(), "Confirm: chip in " + Money.format(pending), ChatFormatting.GREEN,
                        "Taken from your balance (" + Money.format(balance) + ").", "Contributions are final unless", "an admin cancels the fund."));
            }
            set(CUSTOM, Gui.button(Items.PAPER, "Another amount?", ChatFormatting.WHITE, "Type /fund give " + f.name + " <amount>",
                    "e.g. /fund give " + f.name + " 2g5s"));
        }
        for (int i = PER_PAGE; i < guiSize; i++) set(i, Gui.filler());
        set(BACK, Gui.button(Items.ARROW, "Back", ChatFormatting.WHITE, "All funds"));
        if (isAdmin()) {
            List<Component> cmds = new ArrayList<>();
            if (f.rewards.isEmpty()) cmds.add(Gui.text("None yet", ChatFormatting.GRAY));
            for (int i = 0; i < Math.min(10, f.rewards.size()); i++) {
                cmds.add(Gui.text((i + 1) + ". /" + truncate(f.rewards.get(i), 48), ChatFormatting.GRAY));
            }
            if (f.rewards.size() > 10) cmds.add(Gui.text("... and " + (f.rewards.size() - 10) + " more", ChatFormatting.GRAY));
            cmds.add(Component.empty());
            cmds.add(Gui.text("Edit: /fund reward " + f.name + " add|remove", ChatFormatting.DARK_AQUA));
            set(REWARDS, Gui.button(Items.COMMAND_BLOCK, Gui.text("Reward commands", ChatFormatting.AQUA), cmds));
            set(RUN, !f.isMet()
                    ? Gui.button(Items.STAINED_GLASS_PANE.gray(), "Run reward", ChatFormatting.GRAY, "Needs " + Money.format(f.remaining()) + " more")
                    : runArmed && f.rewards.isEmpty()
                    ? Gui.button(Items.REDSTONE_BLOCK, "Click again to close the fund", ChatFormatting.RED, "There are NO reward commands:",
                            "nothing is built or given.", "It only announces the reward.")
                    : runArmed
                    ? Gui.button(Items.REDSTONE_BLOCK, "Click again to run " + f.rewards.size() + " command" + (f.rewards.size() == 1 ? "" : "s"),
                            ChatFormatting.RED, "They run as you, where you are", "standing, then the fund closes.")
                    : Gui.button(Items.NETHER_STAR, "Run reward", ChatFormatting.GREEN, f.rewards.isEmpty() ? "No reward commands saved."
                            : f.rewards.size() + " command" + (f.rewards.size() == 1 ? "" : "s") + " (see the command block).", "Click twice to run."));
            set(CANCEL, cancelArmed
                    ? Gui.button(Items.TNT, "Click again to cancel", ChatFormatting.RED, "Refunds " + Money.format(f.raised()) + " to "
                            + f.contributions.size() + " player(s).")
                    : Gui.button(Items.TNT, "Cancel & refund", ChatFormatting.RED, "Closes the fund and gives", "everyone their money back."));
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    private static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            if (word.isEmpty()) continue;
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }
}
