package com.aetheris.fabric;

import com.aetheris.core.AllowlistViolation;
import com.aetheris.core.HandshakeCodec;
import com.aetheris.core.HandshakeCodec.HandshakeException;
import com.aetheris.core.HandshakeCodec.ModEntry;
import com.aetheris.core.HandshakeCodec.OutgoingChallenge;
import com.aetheris.core.HandshakeCodec.ReportContents;
import com.aetheris.core.HandshakeCodec.ServerIdentity;
import com.aetheris.core.MessageCooldown;
import com.aetheris.core.ReportAssembler;
import com.aetheris.core.ServerKeyStore;
import com.aetheris.core.VerificationRegistry;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Dedicated-server Fabric adapter for the Aetheris v4 verification core.
 * The packet IDs and bytes stay compatible with AetherisPaper and the existing client.
 */
public final class AetherisFabricMod implements ModInitializer {
    public static final String MOD_ID = "aetheris";
    private static final Logger LOGGER = Logger.getLogger("Aetheris");
    private static final int MAX_INVALID_CHUNKS_PER_ROUND = 5;
    private static final int MAX_HEARTBEAT_RETRIES = 3;
    private static final long SEND_RETRY_MILLIS = 750L;

    public record PlayerReport(String modVersion, List<ModEntry> entries, long receivedAtMillis) {
        public PlayerReport {
            entries = List.copyOf(entries);
        }
    }

    private static final class Round {
        final OutgoingChallenge challenge;
        final ReportAssembler assembler;
        final boolean heartbeat;
        final long deadlineMillis;
        boolean processing;
        int invalidChunks;

        Round(OutgoingChallenge challenge, boolean heartbeat, long deadlineMillis) {
            this.challenge = challenge;
            this.assembler = new ReportAssembler(challenge);
            this.heartbeat = heartbeat;
            this.deadlineMillis = deadlineMillis;
        }
    }

    private static final class Session {
        boolean verifiedOnce;
        boolean bypassActive;
        boolean initialTimeoutNotified;
        boolean invalidStaffNotified;
        boolean heartbeatStaffNotified;
        int heartbeatFailures;
        long initialDeadlineMillis;
        long nextSendAttemptMillis;
        long nextHeartbeatMillis;
        Round round;
    }

    private static volatile AetherisFabricMod instance;

    private AetherisConfig config;
    private AllowlistStore allowlist;
    private ServerIdentity identity;
    private final VerificationRegistry verification = new VerificationRegistry();
    private final MessageCooldown messageCooldown = new MessageCooldown();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerReport> reports = new ConcurrentHashMap<>();

    @Override
    public void onInitialize() {
        instance = this;
        try {
            config = AetherisConfig.load();
            allowlist = new AllowlistStore(config.directory());
            ServerKeyStore.LoadResult keyResult = ServerKeyStore.loadOrCreate(
                    config.directory().resolve("keys"), config.keyId());
            identity = keyResult.identity();

            PayloadTypeRegistry.clientboundPlay().register(
                    AetherisPayload.CHALLENGE_TYPE, AetherisPayload.CHALLENGE_CODEC);
            PayloadTypeRegistry.serverboundPlay().register(
                    AetherisPayload.REPORT_TYPE, AetherisPayload.REPORT_CODEC);
            ServerPlayNetworking.registerGlobalReceiver(AetherisPayload.REPORT_TYPE,
                    (payload, context) -> receiveReport(context.server(), context.player(), payload.data()));

            ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> onJoin(handler.player));
            ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> onQuit(handler.player.getUUID()));
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            registerGateCallbacks();

            AetherisCommands.register(this);

            LOGGER.info(() -> "Aetheris Fabric server mod enabled; protocol v"
                    + HandshakeCodec.PROTOCOL_VERSION + ", keyId " + identity.keyId()
                    + ", allowlist entries " + allowlist.snapshot().size());
            if (keyResult.created()) {
                LOGGER.info("Generated a new Ed25519 server key. Trust anchor: " + identity.trustAnchorLine());
            } else if (keyResult.migratedFromV3()) {
                LOGGER.info("Migrated the legacy v3 key pair to keyId 1 without changing the public key.");
            }
        } catch (IOException | GeneralSecurityException | RuntimeException ex) {
            LOGGER.log(Level.SEVERE, "Aetheris could not initialize safely; server startup must stop.", ex);
            throw new IllegalStateException("Aetheris initialization failed", ex);
        }
    }

    private void registerGateCallbacks() {
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> gateResult(player));
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> gateResult(player));
        UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> gateResult(player));
        UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> gateResult(player));
        UseItemCallback.EVENT.register((player, level, hand) -> gateResult(player));
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
                !(player instanceof ServerPlayer serverPlayer) || !blockIfPending(serverPlayer));
    }

    private static InteractionResult gateResult(Player player) {
        if (player.level().isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        return blockIfPending(serverPlayer) ? InteractionResult.FAIL : InteractionResult.PASS;
    }

    /** Entry point shared by event callbacks and the two narrowly scoped packet mixins. */
    public static boolean blockIfPending(ServerPlayer player) {
        AetherisFabricMod active = instance;
        if (active == null) {
            return true; // fail-closed until initialization completed
        }
        if (!active.isRestricted(player.getUUID())) {
            return false;
        }
        long cooldown = active.config.messageCooldownSeconds() * 1_000L;
        if (active.messageCooldown.tryAcquire(player.getUUID(), System.currentTimeMillis(), cooldown)) {
            player.sendSystemMessage(Component.literal(
                    "Aetheris: Bạn chưa hoàn tất xác minh client nên thao tác này đang bị khóa."));
        }
        return true;
    }

    public boolean isRestricted(UUID id) {
        if (config == null) {
            return true;
        }
        return verification.isRestricted(id, config.gateEnabled(), config.isBypassed(id));
    }

    public boolean isVerified(UUID id) {
        return verification.isVerified(id);
    }

    public PlayerReport getReport(UUID id) {
        return reports.get(id);
    }

    public AetherisConfig config() {
        return config;
    }

    public AllowlistStore allowlist() {
        return allowlist;
    }

    public ServerIdentity identity() {
        return identity;
    }

    public VerificationRegistry verification() {
        return verification;
    }

    public void reload() throws IOException {
        config.reload();
        allowlist.reload();
    }

    private void onJoin(ServerPlayer player) {
        UUID id = player.getUUID();
        Session session = new Session();
        session.bypassActive = config.isBypassed(id);
        sessions.put(id, session);
        reports.remove(id);
        verification.markPending(id);
        long now = System.currentTimeMillis();
        if (!session.bypassActive) {
            session.initialDeadlineMillis = now + config.timeoutSeconds() * 1_000L;
            session.nextSendAttemptMillis = now;
            trySendChallenge(player, session, false, now);
        }
    }

    private void onQuit(UUID id) {
        sessions.remove(id);
        reports.remove(id);
        verification.remove(id);
        messageCooldown.remove(id);
    }

    private void tick(MinecraftServer server) {
        long now = System.currentTimeMillis();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            Session session = sessions.computeIfAbsent(id, ignored -> {
                Session created = new Session();
                created.bypassActive = config.isBypassed(id);
                verification.markPending(id);
                if (!created.bypassActive) {
                    created.initialDeadlineMillis = now + config.timeoutSeconds() * 1_000L;
                    created.nextSendAttemptMillis = now;
                }
                return created;
            });

            boolean bypassNow = config.isBypassed(id);
            if (bypassNow) {
                if (!session.bypassActive) {
                    session.bypassActive = true;
                    session.round = null;
                }
                continue;
            }
            if (session.bypassActive) {
                session.bypassActive = false;
                if (!session.verifiedOnce) {
                    verification.markPending(id);
                    session.initialTimeoutNotified = false;
                    session.initialDeadlineMillis = now + config.timeoutSeconds() * 1_000L;
                    session.nextSendAttemptMillis = now;
                }
            }

            Round round = session.round;
            if (round != null && now >= round.deadlineMillis) {
                session.round = null;
                if (round.heartbeat) {
                    handleHeartbeatTimeout(server, player, session, now);
                }
            }

            if (!session.verifiedOnce) {
                if (now >= session.initialDeadlineMillis) {
                    handleInitialTimeout(server, player, session);
                } else if (session.round == null && now >= session.nextSendAttemptMillis) {
                    if (!trySendChallenge(player, session, false, now)) {
                        session.nextSendAttemptMillis = now + SEND_RETRY_MILLIS;
                    }
                }
                continue;
            }

            boolean retryingGate = config.revertOnHeartbeatFailure()
                    && verification.state(id) == VerificationRegistry.State.PENDING
                    && session.heartbeatFailures < MAX_HEARTBEAT_RETRIES;
            if (session.round == null && retryingGate && now >= session.nextSendAttemptMillis) {
                if (!trySendChallenge(player, session, true, now)) {
                    session.nextSendAttemptMillis = now + SEND_RETRY_MILLIS;
                }
            } else if (session.round == null && config.heartbeatMinutes() > 0
                    && now >= session.nextHeartbeatMillis) {
                if (!trySendChallenge(player, session, true, now)) {
                    session.nextHeartbeatMillis = now + SEND_RETRY_MILLIS;
                }
            }
        }
    }

    private boolean trySendChallenge(ServerPlayer player, Session session, boolean heartbeat, long now) {
        if (!ServerPlayNetworking.canSend(player, AetherisPayload.CHALLENGE_TYPE)) {
            return false;
        }
        try {
            OutgoingChallenge challenge = HandshakeCodec.encodeChallenge(identity, HandshakeCodec.SCAN_FLAG_MODS);
            Round round = new Round(challenge, heartbeat, now + config.timeoutSeconds() * 1_000L);
            session.round = round;
            ServerPlayNetworking.send(player,
                    new AetherisPayload(AetherisPayload.CHALLENGE_TYPE, challenge.wireBytes()));
            return true;
        } catch (GeneralSecurityException | RuntimeException ex) {
            session.round = null;
            LOGGER.log(Level.WARNING, "Could not create/send v4 challenge to " + player.getName().getString(), ex);
            return false;
        }
    }

    private void receiveReport(MinecraftServer server, ServerPlayer player, byte[] packet) {
        UUID id = player.getUUID();
        Session session = sessions.get(id);
        if (session == null || session.bypassActive || config.isBypassed(id)) {
            return;
        }
        Round round = session.round;
        if (round == null || round.processing || System.currentTimeMillis() >= round.deadlineMillis) {
            return;
        }
        if (round.invalidChunks >= MAX_INVALID_CHUNKS_PER_ROUND) {
            return;
        }

        try {
            ReportAssembler.Progress progress = round.assembler.accept(packet);
            if (progress != ReportAssembler.Progress.COMPLETE) {
                return;
            }
            round.processing = true;
            List<HandshakeCodec.ChunkHeader> chunks = round.assembler.completedChunks();
            CompletableFuture.supplyAsync(() -> {
                try {
                    return ReportAssembler.decode(round.challenge, chunks);
                } catch (HandshakeException ex) {
                    throw new CompletionException(ex);
                }
            }).whenComplete((report, error) -> server.execute(() -> applyDecoded(
                    server, id, session, round, report, error)));
        } catch (HandshakeException | RuntimeException ex) {
            round.invalidChunks++;
            reportInvalidOnce(server, player, session, ex.getMessage());
            if (round.invalidChunks >= MAX_INVALID_CHUNKS_PER_ROUND) {
                session.round = null;
                session.nextSendAttemptMillis = System.currentTimeMillis() + SEND_RETRY_MILLIS;
            }
        }
    }

    private void applyDecoded(MinecraftServer server, UUID id, Session expectedSession, Round expectedRound,
                              ReportContents report, Throwable error) {
        if (sessions.get(id) != expectedSession || expectedSession.round != expectedRound) {
            return; // ignore an async result from a replaced or disconnected session
        }
        expectedRound.processing = false;
        if (error != null || report == null) {
            expectedRound.assembler.reset();
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                reportInvalidOnce(server, player, expectedSession, rootMessage(error));
            }
            return;
        }

        expectedSession.round = null;
        expectedSession.verifiedOnce = true;
        expectedSession.heartbeatFailures = 0;
        expectedSession.heartbeatStaffNotified = false;
        expectedSession.initialTimeoutNotified = false;
        verification.markVerified(id);
        reports.put(id, new PlayerReport(report.modVersion(), report.entries(), System.currentTimeMillis()));
        expectedSession.nextHeartbeatMillis = config.heartbeatMinutes() == 0
                ? Long.MAX_VALUE
                : System.currentTimeMillis() + config.heartbeatMinutes() * 60_000L;

        List<AllowlistViolation> violations = allowlist.evaluate(report.entries());
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        String name = player == null ? id.toString() : player.getName().getString();
        if (violations.isEmpty()) {
            LOGGER.info(() -> name + " completed Aetheris verification with "
                    + report.entries().size() + " reported mods; all are allowlisted.");
        } else {
            LOGGER.warning(name + " reported " + violations.size() + " mod(s) not covered by the allowlist.");
            alertStaff(server, formatViolations(name, report, violations));
        }
    }

    private void reportInvalidOnce(MinecraftServer server, ServerPlayer player, Session session, String detail) {
        if (session.invalidStaffNotified) {
            return;
        }
        session.invalidStaffNotified = true;
        String message = "Aetheris: invalid v4 handshake from " + player.getName().getString()
                + " (" + (detail == null ? "malformed payload" : detail) + ")";
        LOGGER.warning(message);
        alertStaff(server, message);
    }

    private void handleInitialTimeout(MinecraftServer server, ServerPlayer player, Session session) {
        if (session.initialTimeoutNotified || session.verifiedOnce || session.bypassActive) {
            return;
        }
        session.initialTimeoutNotified = true;
        String message = "Aetheris: " + player.getName().getString()
                + " did not submit a valid Aetheris client report before the verification timeout.";
        alertStaff(server, message);
        if (config.kickIfMissingClient()) {
            player.connection.disconnect(Component.literal(
                    "Aetheris: Server yêu cầu client Aetheris và handshake v4 hợp lệ."));
        }
    }

    private void handleHeartbeatTimeout(MinecraftServer server, ServerPlayer player, Session session, long now) {
        if (!session.heartbeatStaffNotified) {
            session.heartbeatStaffNotified = true;
            alertStaff(server, "Aetheris: heartbeat verification timed out for " + player.getName().getString()
                    + " (possible client disconnect or server/client lag).");
        }
        if (config.revertOnHeartbeatFailure()) {
            verification.markPending(player.getUUID());
            if (session.heartbeatFailures < MAX_HEARTBEAT_RETRIES) {
                session.heartbeatFailures++;
                session.nextSendAttemptMillis = now + SEND_RETRY_MILLIS;
            } else {
                session.nextHeartbeatMillis = config.heartbeatMinutes() == 0
                        ? Long.MAX_VALUE : now + config.heartbeatMinutes() * 60_000L;
            }
        } else {
            session.nextHeartbeatMillis = config.heartbeatMinutes() == 0
                    ? Long.MAX_VALUE : now + config.heartbeatMinutes() * 60_000L;
        }
    }

    private String formatViolations(String playerName, ReportContents report, List<AllowlistViolation> violations) {
        StringBuilder out = new StringBuilder("Aetheris: ").append(playerName)
                .append(" reported ").append(violations.size()).append(" unapproved mod(s) (client ")
                .append(report.modVersion()).append("):");
        int shown = Math.min(12, violations.size());
        for (int i = 0; i < shown; i++) {
            AllowlistViolation finding = violations.get(i);
            ModEntry entry = finding.entry();
            out.append("\n - ").append(entry.modId()).append(' ').append(entry.version())
                    .append(" [").append(finding.verdict()).append("] sha256=")
                    .append(entry.sha256Hex().isEmpty() ? "(none)" : entry.sha256Hex())
                    .append(" | /aetheris allow ").append(entry.modId()).append(' ')
                    .append(entry.sha256Hex().isEmpty() ? "*" : entry.sha256Hex());
        }
        if (violations.size() > shown) {
            out.append("\n - and ").append(violations.size() - shown).append(" more");
        }
        return out.toString();
    }

    private void alertStaff(MinecraftServer server, String message) {
        LOGGER.warning(message);
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            if (config.isStaff(online.getUUID())) {
                online.sendSystemMessage(Component.literal(message));
            }
        }
    }

    public static boolean isRestricted(ServerPlayer player) {
        AetherisFabricMod active = instance;
        return active == null || active.isRestricted(player.getUUID());
    }

    public static boolean blockIfPending(ServerPlayer player) {
        AetherisFabricMod active = instance;
        if (active == null || active.isRestricted(player.getUUID())) {
            if (active != null) {
                active.notifyPending(player);
            }
            return true;
        }
        return false;
    }

    private void notifyPending(ServerPlayer player) {
        long cooldown = config.messageCooldownSeconds() * 1_000L;
        if (messageCooldown.tryAcquire(player.getUUID(), System.currentTimeMillis(), cooldown)) {
            player.sendSystemMessage(Component.literal(
                    "Aetheris: Bạn chưa hoàn tất xác minh client nên thao tác này đang bị khóa."));
        }
    }

    public boolean addAllowlist(String modId, String hash) throws IOException {
        return allowlist.allow(modId, hash);
    }

    public boolean removeAllowlist(String modId, String hash) throws IOException {
        return allowlist.disallow(modId, hash);
    }

    public int allowAll(UUID playerId) throws IOException {
        PlayerReport report = reports.get(playerId);
        if (report == null) {
            return -1;
        }
        return allowlist.allowAll(report.entries());
    }

    public List<String> onlinePlayerNames(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .map(player -> player.getName().getString())
                .toList();
    }

    private static String rootMessage(Throwable error) {
        if (error == null) {
            return "invalid or incomplete v4 report";
        }
        Throwable current = error;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
}
