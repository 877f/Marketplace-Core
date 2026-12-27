package com.marketplace.fund;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;

/**
 * A server fund: players chip in toward a goal, and once it is met an admin runs the saved reward
 * commands. The amount raised is always the sum of the contributions, so the two can't drift apart.
 */
public final class Fund {
    public record Contribution(UUID id, String name, long amount) {
        static final Codec<Contribution> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(Contribution::id),
                Codec.STRING.fieldOf("name").forGetter(Contribution::name),
                Codec.LONG.fieldOf("amount").forGetter(Contribution::amount)
        ).apply(i, Contribution::new));
    }

    public static final Codec<Fund> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("name").forGetter(f -> f.name),
            Codec.STRING.optionalFieldOf("description", "").forGetter(f -> f.description),
            Codec.LONG.fieldOf("goal").forGetter(f -> f.goal),
            Contribution.CODEC.listOf().optionalFieldOf("contributions", List.of())
                    .forGetter(f -> List.copyOf(f.contributions.values())),
            Codec.STRING.listOf().optionalFieldOf("rewards", List.of()).forGetter(f -> List.copyOf(f.rewards))
    ).apply(i, (name, description, goal, contributions, rewards) -> {
        Fund f = new Fund(name, description, goal);
        contributions.forEach(c -> f.contributions.put(c.id(), c));
        f.rewards.addAll(rewards);
        return f;
    }));

    public final String name;
    public String description;
    public long goal;
    /** In the order people first chipped in. */
    public final Map<UUID, Contribution> contributions = new LinkedHashMap<>();
    /** Commands without the leading slash, run in order by {@code /fund run}. */
    public final List<String> rewards = new ArrayList<>();

    public Fund(String name, String description, long goal) {
        this.name = name;
        this.description = description;
        this.goal = goal;
    }

    public long raised() {
        long sum = 0;
        for (Contribution c : contributions.values()) sum += c.amount();
        return sum;
    }

    public long remaining() {
        return Math.max(0, goal - raised());
    }

    public boolean isMet() {
        return raised() >= goal;
    }

    public long given(UUID player) {
        Contribution c = contributions.get(player);
        return c == null ? 0 : c.amount();
    }

    void add(UUID player, String playerName, long amount) {
        contributions.put(player, new Contribution(player, playerName, given(player) + amount));
    }

    /** Biggest contributors first. */
    public List<Contribution> top() {
        List<Contribution> list = new ArrayList<>(contributions.values());
        list.sort(Comparator.comparingLong(Contribution::amount).reversed());
        return list;
    }
}
