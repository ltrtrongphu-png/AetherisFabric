package com.aetheris.fabric;

import com.aetheris.core.MessageCooldown;
import com.aetheris.core.VerificationRegistry;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;

public final class VerificationGate {
    private final AetherisRuntime runtime;
    private final VerificationRegistry registry;
    private final MessageCooldown cooldown = new MessageCooldown();

    VerificationGate(AetherisRuntime runtime, VerificationRegistry registry) {
        this.runtime = runtime;
        this.registry = registry;
    }

    public boolean isBypassed(ServerPlayer player) {
        return player.hasPermissions(2) || runtime.config().bypassUuids().contains(player.getUUID());
    }

    public boolean isRestricted(ServerPlayer player) {
        return registry.isRestricted(player.getUUID(), runtime.config().gateEnabled(), isBypassed(player));
    }

    public void notifyPending(ServerPlayer player) {
        long interval = runtime.config().messageCooldownSeconds() * 1000L;
        if (cooldown.tryAcquire(player.getUUID(), System.currentTimeMillis(), interval)) {
            player.sendSystemMessage(Component.literal("[Aetheris] Bạn cần hoàn tất xác minh client trước khi thao tác."));
        }
    }

    private InteractionResult block(Player player) {
        if (player instanceof ServerPlayer serverPlayer && isRestricted(serverPlayer)) {
            notifyPending(serverPlayer);
            return InteractionResult.FAIL;
        }
        return InteractionResult.PASS;
    }

    public static void register(AetherisRuntime runtime) {
        VerificationGate gate = runtime.gate();
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> level.isClientSide ? InteractionResult.PASS : gate.block(player));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> level.isClientSide ? InteractionResult.PASS : gate.block(player));
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> level.isClientSide ? InteractionResult.PASS : gate.block(player));
        UseItemCallback.EVENT.register((player, level, hand) -> level.isClientSide ? InteractionResult.PASS : gate.block(player));
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayer serverPlayer && gate.isRestricted(serverPlayer)) {
                gate.notifyPending(serverPlayer);
                return false;
            }
            return true;
        });
    }
}
