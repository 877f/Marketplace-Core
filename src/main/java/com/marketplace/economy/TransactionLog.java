package com.marketplace.economy;

import com.marketplace.MarketplaceCore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.server.MinecraftServer;
import org.jspecify.annotations.Nullable;

/** Appends every balance change to {@code logs/marketplace-transactions.log} on a background thread. */
public final class TransactionLog {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Marketplace transaction log");
        t.setDaemon(true);
        return t;
    });

    private TransactionLog() {}

    public static void log(MinecraftServer server, String type, @Nullable UUID from, @Nullable UUID to, long amount, String reason) {
        EconomyData data = EconomyData.get(server);
        String line = String.format("[%s] %-8s %s -> %s  %s (%d c)  reason=%s%n",
                LocalDateTime.now().format(TIME), type,
                from == null ? "SERVER" : data.getName(from) + "/" + from,
                to == null ? "SERVER" : data.getName(to) + "/" + to,
                Money.format(amount), amount, reason);
        Path file = server.getServerDirectory().resolve("logs").resolve("marketplace-transactions.log");
        WRITER.execute(() -> {
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                MarketplaceCore.LOGGER.warn("Could not write transaction log", e);
            }
        });
    }
}
