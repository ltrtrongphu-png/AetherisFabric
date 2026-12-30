package com.aetheris.fabric;

import com.aetheris.core.HandshakeCodec;
import com.aetheris.core.HandshakeCodec.FailureReason;
import com.aetheris.core.HandshakeCodec.HandshakeException;
import com.aetheris.core.HandshakeCodec.ModEntry;
import com.aetheris.core.HandshakeCodec.OutgoingChallenge;
import com.aetheris.core.HandshakeCodec.ReportContents;
import com.aetheris.core.ReportAssembler;
import com.aetheris.core.VerificationRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/** Server-side v4 lifecycle; all expensive crypto is decoded away from the server thread. */
public final class AetherisHandshakeService {
    private static final int MAX_INVALID_PACKETS_PER_ROUND = 5;

    private static final class Round {
        final OutgoingChallenge challenge;
        final ReportAssembler assembler;
        final long startedTick;
        volatile boolean decoding;
        int invalidPackets;
        Round(OutgoingChallenge challenge, long startedTick) {
            this.challenge = challenge;
            this.assembler = new ReportAssembler(challenge);
            this.startedTick = startedTick;
        }
    }

    private static final class Session {
        Round round;
        boolean verifiedOnce;
        boolean bypassActive;
        long deadlineTick;
        long nextHeartbeatTick;
        List<ModEntry> lastEntries = List.of();
    }

    private final AetherisRuntime runtime;
    private final MinecraftServer server;
    private final HandshakeCodec.ServerIdentity identity;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicLong tick = new AtomicLong();

    AetherisHandshakeService(AetherisRuntime runtime, MinecraftServer server, HandshakeCodec.ServerIdentity identity,
                             java.util.concurrent.ExecutorService ignored) {
        this.runtime = runtime;
        this.server = server;
        this.identity = identity;
    }

    public void onJoin(ServerPlayer player) {
        Session session = new Session();
        session.bypassActive = runtime.gate().isBypassed(player);
        sessions.put(player.getUUID(), session);
        if (session.bypassActive) {
            runtime.registry().markPending(player.getUUID());
            return;
        }
        runtime.registry().markPending(player.getUUID());
        issueChallenge(player, session);
    }

    public void onDisconnect(ServerPlayer player) {
        sessions.remove(player.getUUID());
        runtime.registry().remove(player.getUUID());
    }

    public void tick() {
        long now = tick.incrementAndGet();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Session session = sessions.computeIfAbsent(player.getUUID(), ignored -> {
                Session fresh = new Session();
                fresh.bypassActive = runtime.gate().isBypassed(player);
                runtime.registry().markPending(player.getUUID());
                return fresh;
            });
            reconcileBypass(player, session, now);
            if (session.bypassActive) continue;

            Round round = session.round;
            if (round != null && !round.decoding && now - session.deadlineTick >= 0) {
                session.round = null;
                if (!session.verifiedOnce) {
                    if (runtime.config().kickIfMissingClient()) {
                        player.connection.disconnect(Component.literal("[Aetheris] Client verification required."));
                        continue;
                    }
                    runtime.gate().notifyPending(player);
                } else if (runtime.config().revertOnHeartbeatFailure()) {
                    runtime.registry().markPending(player.getUUID());
                    runtime.gate().notifyPending(player);
                }
            }
            if (session.round == null && now - session.nextHeartbeatTick >= 0) {
                issueChallenge(player, session);
            }
        }
    }

    private void reconcileBypass(ServerPlayer player, Session session, long now) {
        boolean bypass = runtime.gate().isBypassed(player);
        if (bypass == session.bypassActive) return;
        session.bypassActive = bypass;
        if (bypass) {
            session.round = null;
            return;
        }
        if (!session.verifiedOnce) {
            runtime.registry().markPending(player.getUUID());
            session.nextHeartbeatTick = now;
            issueChallenge(player, session);
        } else {
            session.nextHeartbeatTick = now;
        }
    }

    private void issueChallenge(ServerPlayer player, Session session) {
        if (session.bypassActive || session.round != null
                || !ServerPlayNetworking.canSend(player, ProtocolPayloads.Challenge.TYPE)) {
            session.nextHeartbeatTick = tick.get() + 20;
            return;
        }
        try {
            OutgoingChallenge challenge = HandshakeCodec.encodeChallenge(identity, HandshakeCodec.SCAN_FLAG_MODS);
            Round round = new Round(challenge, tick.get());
            session.round = round;
            session.deadlineTick = round.startedTick + runtime.config().timeoutSeconds() * 20L;
            session.nextHeartbeatTick = tick.get() + runtime.config().heartbeatMinutes() * 1200L;
            ServerPlayNetworking.send(player, new ProtocolPayloads.Challenge(challenge.wireBytes()));
        } catch (GeneralSecurityException ex) {
            runtime.staffNotifier().report(server, "Không tạo được handshake challenge: " + ex.getClass().getSimpleName());
            session.round = null;
            session.nextHeartbeatTick = tick.get() + 100;
        }
    }

    public void receive(ServerPlayer player, byte[] bytes) {
        Session session = sessions.get(player.getUUID());
        if (session == null || session.bypassActive) return;
        Round round = session.round;
        if (round == null || round.decoding) return;
        try {
            ReportAssembler.Progress progress = round.assembler.accept(bytes);
            if (progress != ReportAssembler.Progress.COMPLETE) return;
            round.decoding = true;
            List<com.aetheris.core.HandshakeCodec.ChunkHeader> chunks = round.assembler.completedChunks();
            try {
                runtime.cryptoExecutor().execute(() -> {
                    ReportContents report = null;
                    Throwable failure = null;
                    try {
                        report = ReportAssembler.decode(round.challenge, chunks);
                    } catch (Throwable ex) {
                        failure = ex;
                    }
                    ReportContents decoded = report;
                    Throwable error = failure;
                    server.execute(() -> applyDecoded(player.getUUID(), round, decoded, error));
                });
            } catch (RejectedExecutionException ex) {
                round.decoding = false;
                session.round = null;
                runtime.gate().notifyPending(player);
            }
        } catch (HandshakeException ex) {
            round.invalidPackets++;
            if (round.invalidPackets >= MAX_INVALID_PACKETS_PER_ROUND) {
                session.round = null;
                session.nextHeartbeatTick = tick.get() + 40;
                runtime.staffNotifier().report(server, "Nhiều gói handshake không hợp lệ từ " + player.getGameProfile().name()
                        + " (" + ex.reason() + ").");
            }
        }
    }

    private void applyDecoded(UUID playerId, Round round, ReportContents report, Throwable failure) {
        Session session = sessions.get(playerId);
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (session == null || player == null || session.round != round) return;
        session.round = null;
        if (failure != null || report == null) {
            if (!session.verifiedOnce && runtime.config().kickIfMissingClient()) {
                player.connection.disconnect(Component.literal("[Aetheris] Client verification failed."));
                return;
            }
            if (runtime.config().revertOnHeartbeatFailure() || !session.verifiedOnce) {
                runtime.registry().markPending(playerId);
                runtime.gate().notifyPending(player);
            }
            session.nextHeartbeatTick = tick.get() + 40;
            return;
        }

        session.verifiedOnce = true;
        session.lastEntries = report.entries();
        runtime.registry().markVerified(playerId);
        var violations = runtime.allowlist().evaluate(report.entries());
        if (!violations.isEmpty()) {
            runtime.staffNotifier().report(server, "Client " + player.getGameProfile().name()
                    + " gửi " + violations.size() + " mục mod chưa được allowlist.");
        }
        session.nextHeartbeatTick = tick.get() + runtime.config().heartbeatMinutes() * 1200L;
    }

    public List<ModEntry> lastReport(UUID player) {
        Session session = sessions.get(player);
        return session == null ? List.of() : session.lastEntries;
    }

    public String status(UUID player) {
        Session session = sessions.get(player);
        if (session == null) return "PENDING";
        return session.verifiedOnce ? "VERIFIED" : "PENDING";
    }

    public void shutdown() {
        sessions.clear();
    }
}
