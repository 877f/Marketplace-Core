package com.marketplace.admin;

import com.marketplace.MarketplaceCore;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/** Quick actions for the admin panel: named commands saved once and run with two clicks (data/marketplace/admin_actions.dat). */
public class AdminActions extends SavedData {
    public record Action(String name, String command) {
        static final Codec<Action> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(Action::name),
                Codec.STRING.fieldOf("command").forGetter(Action::command)
        ).apply(i, Action::new));
    }

    public static final Codec<AdminActions> CODEC = Action.CODEC.listOf().xmap(AdminActions::new, d -> new ArrayList<>(d.actions.values()));

    public static final SavedDataType<AdminActions> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(MarketplaceCore.MODID, "admin_actions"), AdminActions::new, CODEC);

    /** Keyed by lower-case name, in the order they were added. */
    private final Map<String, Action> actions = new LinkedHashMap<>();

    public AdminActions() {}

    private AdminActions(List<Action> loaded) {
        loaded.forEach(a -> actions.put(key(a.name()), a));
    }

    public static AdminActions get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public List<Action> all() {
        return List.copyOf(actions.values());
    }

    public @Nullable Action get(String name) {
        return actions.get(key(name));
    }

    /** Adds or replaces. */
    public void put(Action action) {
        actions.put(key(action.name()), action);
        setDirty();
    }

    public boolean remove(String name) {
        if (actions.remove(key(name)) == null) return false;
        setDirty();
        return true;
    }
}
