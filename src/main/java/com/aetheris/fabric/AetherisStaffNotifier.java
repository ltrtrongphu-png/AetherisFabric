package com.aetheris.fabric;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.UUID;

public final class AetherisStaffNotifier {
    private final AetherisConfig config;

    public AetherisStaffNotifier(AetherisConfig config) {
        this.config = config;
    }

    public void report(MinecraftServer server, String message) {
        Component line = Component.literal("[Aetheris] " + message);
        Set<UUID> configured = config.staffUuids();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.hasPermissions(2) || configured.contains(player.getUUID())) {
                player.sendSystemMessage(line);
            }
        }
        server.sendSystemMessage(line);
    }
}
