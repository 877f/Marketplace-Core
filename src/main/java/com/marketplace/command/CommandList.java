package com.marketplace.command;

import com.marketplace.Perms;
import com.marketplace.admin.CommandCatalog;
import com.marketplace.admin.CommandCatalog.Category;
import com.marketplace.admin.CommandCatalog.Entry;
import com.marketplace.admin.CommandCatalog.Kind;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * /commands: the player commands from {@link CommandCatalog}, one chat line per category, sent only
 * to whoever ran it. Entries marked admin are never listed, even to ops; everything else is filtered
 * by {@link CommandCatalog#visible}, so a category whose commands are missing (Plots or Aircraft not
 * installed) or not allowed is left out. Plain /help shows the same list to players; /help
 * &lt;command&gt; is untouched, and the console still gets vanilla's /help.
 */
public final class CommandList {
    private static final Component SEPARATOR = Component.literal(" \u00b7 ").withStyle(ChatFormatting.DARK_GRAY);

    private CommandList() {}

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("commands")
                .requires(s -> Perms.has(s, Perms.COMMANDS))
                .executes(ctx -> show(ctx.getSource())));

        // Vanilla registers /help before this event. Registering "help" again merges into its node:
        // the plain command is replaced and the "help <command>" child is kept as it is.
        CommandNode<CommandSourceStack> help = dispatcher.getRoot().getChild("help");
        Command<CommandSourceStack> vanilla = help == null ? null : help.getCommand();
        dispatcher.register(Commands.literal("help").executes(ctx -> {
            CommandSourceStack source = ctx.getSource();
            if (vanilla != null && (source.getPlayer() == null || !Perms.has(source, Perms.COMMANDS))) return vanilla.run(ctx);
            return show(source);
        }));
    }

    /** Sends the list to the source alone (never broadcast, shown even with sendCommandFeedback off). */
    public static int show(CommandSourceStack source) {
        List<Component> lines = lines(source.getServer(), source);
        source.sendSystemMessage(Component.literal("Commands").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                .append(Component.literal("  click to use, hover for details").withStyle(ChatFormatting.GRAY)
                        .withStyle(s -> s.withBold(false))));
        for (Component line : lines) source.sendSystemMessage(line);
        if (lines.isEmpty()) source.sendSystemMessage(Component.literal("No commands available.").withStyle(ChatFormatting.GRAY));
        return lines.size();
    }

    /** The category lines this source would see: every visible entry not marked admin. */
    public static List<Component> lines(MinecraftServer server, CommandSourceStack source) {
        List<Component> out = new ArrayList<>();
        for (Category c : CommandCatalog.CATEGORIES) {
            List<Entry> entries = entries(server, source, c);
            if (entries.isEmpty()) continue;
            MutableComponent line = Component.literal(c.name() + ": ").withStyle(ChatFormatting.GOLD);
            String previousRoot = null;
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                if (i > 0) line.append(SEPARATOR);
                line.append(link(e, previousRoot));
                if (e.kind() != Kind.INFO) previousRoot = e.command().trim().split(" ")[0];
            }
            out.add(line);
        }
        return out;
    }

    /**
     * The entries listed for one category: visible to the source and not admin. Empty when nothing
     * but how-to text is left, so a category never shows without a command in it.
     */
    public static List<Entry> entries(MinecraftServer server, CommandSourceStack source, Category c) {
        List<Entry> list = CommandCatalog.visible(server, source, c).stream().filter(e -> !e.admin()).toList();
        return list.stream().anyMatch(e -> e.kind() != Kind.INFO) ? list : List.of();
    }

    /** What the entry shows in the line: "/plot", then "list" for the next /plot command. */
    static String label(Entry e, String previousRoot) {
        if (e.kind() == Kind.INFO) return e.usage();
        String[] words = e.command().trim().split(" ");
        if (!words[0].equals(previousRoot)) return "/" + String.join(" ", words);
        String rest = String.join(" ", java.util.Arrays.copyOfRange(words, 1, words.length));
        if (!rest.isEmpty()) return rest;
        // Same command again, with arguments (/bal then /bal <player>): show the arguments.
        return e.usage().substring(e.usage().indexOf(' ') + 1);
    }

    private static Component link(Entry e, String previousRoot) {
        MutableComponent hover = Component.empty();
        hover.append(Component.literal(e.usage()).withStyle(e.kind() == Kind.INFO ? ChatFormatting.AQUA : ChatFormatting.YELLOW));
        for (String d : e.description()) hover.append("\n").append(Component.literal(d).withStyle(ChatFormatting.GRAY));
        String hint = switch (e.kind()) {
            case RUN -> "Click to run";
            case MENU -> "Click to open";
            case FILL -> "Click to put it in the chat box";
            case INFO -> null;
        };
        if (hint != null) hover.append("\n").append(Component.literal(hint).withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));

        MutableComponent text = Component.literal(label(e, previousRoot))
                .withStyle(e.kind() == Kind.INFO ? ChatFormatting.AQUA : ChatFormatting.YELLOW);
        ClickEvent click = switch (e.kind()) {
            case RUN, MENU -> new ClickEvent.RunCommand("/" + e.command().trim());
            case FILL -> new ClickEvent.SuggestCommand("/" + e.command());
            case INFO -> null;
        };
        HoverEvent hoverEvent = new HoverEvent.ShowText(hover);
        return text.withStyle(s -> s.withClickEvent(click).withHoverEvent(hoverEvent));
    }
}
