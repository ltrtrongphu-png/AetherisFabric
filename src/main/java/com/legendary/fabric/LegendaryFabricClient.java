package com.legendary.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

public final class LegendaryFabricClient implements ClientModInitializer {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "LegendaryFabric-Protocol");
        thread.setDaemon(true);
        return thread;
    });

    /*
     * Keep only the newest pending challenge. This bounds memory/work while
     * ensuring a server switch during an in-flight scan does not lose the
     * new server's only join challenge.
     */
    private record PendingChallenge(Minecraft client, Object connection, byte[] bytes) {
    }

    private static final AtomicReference<PendingChallenge> PENDING_CHALLENGE = new AtomicReference<>();
    private static final AtomicBoolean WORKER_RUNNING = new AtomicBoolean();
    private static final AtomicLong LAST_CHALLENGE_NANOS = new AtomicLong();
    private static final AtomicReference<Object> LAST_CHALLENGE_CONNECTION = new AtomicReference<>();
    private static final long MIN_CHALLENGE_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(1);

    private volatile TrustAnchors anchors;
    private volatile String modVersion = "unknown";

    @Override
    public void onInitializeClient() {
        modVersion = FabricLoader.getInstance().getModContainer("legendarymod")
            .map(container -> container.getMetadata().getVersion().getFriendlyString())
            .orElse("unknown");

        Path trustAnchorPath = FabricLoader.getInstance().getConfigDir()
            .resolve("legendary-trustanchor.txt");

        try {
            anchors = TrustAnchors.load(trustAnchorPath);
        } catch (Exception exception) {
            System.err.println("[LegendaryFabric] Trust anchor setup: " + exception.getMessage());
        }

        PayloadTypeRegistry.playS2C().register(ChallengePayload.TYPE, ChallengePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ReportPayload.TYPE, ReportPayload.CODEC);

        ClientPlayNetworking.registerGlobalReceiver(ChallengePayload.TYPE, (payload, context) -> {
            Minecraft client = context.client();
            Object expectedConnection = client.getConnection();
            if (expectedConnection == null) {
                return;
            }

            long now = System.nanoTime();
            Object previousConnection = LAST_CHALLENGE_CONNECTION.getAndSet(expectedConnection);
            if (previousConnection != expectedConnection) {
                LAST_CHALLENGE_NANOS.set(0L);
            }

            long previous = LAST_CHALLENGE_NANOS.get();
            if (previous != 0L && now - previous < MIN_CHALLENGE_INTERVAL_NANOS) {
                return;
            }
            LAST_CHALLENGE_NANOS.set(now);

            // Coalesce duplicates and server switches into one bounded pending slot.
            PENDING_CHALLENGE.set(new PendingChallenge(client, expectedConnection, payload.bytes()));
            scheduleWorker();
        });

        System.out.println("[LegendaryFabric] Client initialized; protocol v4; MC 1.21.4-1.21.11.");
    }

    private void scheduleWorker() {
        if (!WORKER_RUNNING.compareAndSet(false, true)) {
            return;
        }

        try {
            WORKER.execute(this::drainPendingChallenges);
        } catch (RejectedExecutionException exception) {
            WORKER_RUNNING.set(false);
            PENDING_CHALLENGE.set(null);
            System.err.println("[LegendaryFabric] Protocol worker unavailable: " + exception.getMessage());
        }
    }

    private void drainPendingChallenges() {
        try {
            PendingChallenge pending;
            while ((pending = PENDING_CHALLENGE.getAndSet(null)) != null) {
                process(pending.client(), pending.connection(), pending.bytes());
            }
        } finally {
            WORKER_RUNNING.set(false);
            // Close the race where a challenge arrives just as the worker drains its slot.
            if (PENDING_CHALLENGE.get() != null) {
                scheduleWorker();
            }
        }
    }

    private void process(Minecraft client, Object expectedConnection, byte[] challenge) {
        try {
            TrustAnchors trust = anchors;
            if (trust == null) {
                throw new IllegalStateException(
                    "Add the server public key to config/legendary-trustanchor.txt"
                );
            }

            // Verify the server before touching mod files or hashing the local inventory.
            ProtocolV4.Challenge verified = ProtocolV4.verifyChallenge(challenge, trust);
            if ((verified.flags() & 1) == 0) {
                throw new IllegalStateException("Server did not request mod inventory");
            }

            // Refresh on every server challenge so heartbeat reports do not use stale inventory.
            List<ProtocolV4.ModEntry> mods = ModScanner.scan();
            List<byte[]> packets = ProtocolV4.answer(verified, modVersion, mods);

            client.execute(() -> {
                // Do not disclose a previous server's inventory to a newly connected server.
                if (client.getConnection() != expectedConnection) {
                    return;
                }
                for (byte[] packet : packets) {
                    ClientPlayNetworking.send(new ReportPayload(packet));
                }
            });
        } catch (Exception exception) {
            System.err.println(
                "[LegendaryFabric] Challenge rejected; no report sent: " + exception.getMessage()
            );
        }
    }
}
