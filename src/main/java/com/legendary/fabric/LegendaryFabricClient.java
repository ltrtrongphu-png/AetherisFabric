package com.legendary.fabric;

import com.legendary.fabric.network.ChallengePayload;
import com.legendary.fabric.network.ReportPayload;
import com.legendary.fabric.protocol.ProtocolV4;
import com.legendary.fabric.protocol.TrustAnchorStore;
import com.legendary.fabric.scan.ModScanner;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public final class LegendaryFabricClient implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("LegendaryMod");
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "LegendaryMod-Handshake");
        thread.setDaemon(true);
        return thread;
    });
    private static final AtomicLong CONNECTION_GENERATION = new AtomicLong();

    private Map<Integer, java.security.PublicKey> trustAnchors = Map.of();
    private ModScanner scanner;

    @Override
    public void onInitializeClient() {
        try {
            trustAnchors = TrustAnchorStore.load(
                    net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir(),
                    getClass().getResourceAsStream("/legendary-trustanchor.txt"));
            if (trustAnchors.isEmpty()) {
                LOGGER.warn("Chưa có trust anchor. Thêm dòng keyId:base64 từ /legendary exportkey vào config/legendarymod/trust-anchors.txt.");
            } else {
                LOGGER.info("Đã nạp {} trust anchor cho LegendaryPaper protocol v4.", trustAnchors.size());
            }
        } catch (IOException | GeneralSecurityException ex) {
            LOGGER.error("Không đọc được trust anchor; LegendaryMod sẽ không phản hồi challenge: {}", ex.getMessage());
            trustAnchors = Map.of();
        }

        scanner = new ModScanner(LOGGER);

        PayloadTypeRegistry.playS2C().register(ChallengePayload.ID, ChallengePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ReportPayload.ID, ReportPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(ChallengePayload.ID, this::onChallenge);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> CONNECTION_GENERATION.incrementAndGet());

        LOGGER.info("LegendaryMod client v4 đã khởi tạo cho Minecraft 1.21.4.");
    }

    private void onChallenge(ChallengePayload payload, ClientPlayNetworking.Context context) {
        if (trustAnchors.isEmpty()) {
            return;
        }

        MinecraftClient client = context.client();
        ClientPlayNetworkHandler connection = client.getNetworkHandler();
        if (connection == null) {
            return;
        }
        long generation = CONNECTION_GENERATION.get();
        byte[] challengeBytes = payload.data();

        try {
            WORKER.execute(() -> {
                final List<byte[]> packets;
                try {
                    ProtocolV4.Challenge challenge =
                            ProtocolV4.verifyChallenge(challengeBytes, trustAnchors, System.currentTimeMillis());
                    List<ProtocolV4.ModEntry> mods = scanner.scan();
                    String modVersion = net.fabricmc.loader.api.FabricLoader.getInstance()
                            .getModContainer("legendarymod")
                            .map(container -> container.getMetadata().getVersion().getFriendlyString())
                            .orElse("4.0.0");
                    packets = ProtocolV4.createReportChunks(challenge, modVersion, mods);
                } catch (GeneralSecurityException | IOException | ProtocolV4.ProtocolException ex) {
                    LOGGER.warn("Không tạo được phản hồi LegendaryPaper protocol v4: {}", ex.getMessage());
                    return;
                } catch (RuntimeException ex) {
                    LOGGER.error("Lỗi nội bộ khi tạo báo cáo LegendaryMod.", ex);
                    return;
                }

                client.execute(() -> {
                    if (CONNECTION_GENERATION.get() != generation || client.getNetworkHandler() != connection) {
                        return;
                    }
                    if (!ClientPlayNetworking.canSend(ReportPayload.ID)) {
                        LOGGER.warn("Server chưa đăng ký kênh legendary:report; không gửi báo cáo.");
                        return;
                    }
                    for (byte[] packet : packets) {
                        ClientPlayNetworking.send(new ReportPayload(packet));
                    }
                    LOGGER.debug("Đã gửi báo cáo protocol v4 gồm {} chunk.", packets.size());
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ex) {
            LOGGER.warn("Bỏ qua challenge vì hàng đợi handshake đang bận.");
        }
    }
}
