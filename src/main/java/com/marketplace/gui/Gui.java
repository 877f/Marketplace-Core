package com.marketplace.gui;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/** Builders for the decorative/button items shown in server-side menus. */
public final class Gui {
    private Gui() {}

    public static MutableComponent text(String s, ChatFormatting... formats) {
        return Component.literal(s).withStyle(st -> st.withItalic(false)).withStyle(formats);
    }

    public static ItemStack button(Item item, Component name, List<Component> lore) {
        return named(new ItemStack(item), name, lore);
    }

    public static ItemStack button(Item item, String name, ChatFormatting color, String... lore) {
        List<Component> lines = new ArrayList<>();
        for (String l : lore) lines.add(text(l, ChatFormatting.GRAY));
        return named(new ItemStack(item), text(name, color), lines);
    }

    public static ItemStack named(ItemStack stack, Component name, List<Component> lore) {
        stack.set(DataComponents.CUSTOM_NAME, name.copy().withStyle(st -> st.withItalic(false)));
        if (!lore.isEmpty()) stack.set(DataComponents.LORE, new ItemLore(lore));
        return stack;
    }

    /** Adds lore lines below an item's own name (keeps the real item visible, e.g. shop listings). */
    public static ItemStack withLore(ItemStack stack, List<Component> lore) {
        stack.set(DataComponents.LORE, new ItemLore(lore));
        return stack;
    }

    public static ItemStack filler() {
        return named(new ItemStack(Items.STAINED_GLASS_PANE.gray()), Component.literal(" "), List.of());
    }
}
