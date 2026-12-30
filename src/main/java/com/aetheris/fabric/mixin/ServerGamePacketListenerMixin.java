package com.aetheris.fabric.mixin;

import com.aetheris.fabric.AetherisFabricMod;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Packet hooks are intentionally limited to actions without a cancellable Fabric callback:
 * inventory clicks/drags and player action packets (drop/swap). World interactions are handled
 * through Fabric's public callbacks in AetherisFabricMod.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerMixin {
    @Shadow @Final public ServerPlayer player;

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void aetheris$gateInventoryClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (AetherisFabricMod.blockIfPending(player)) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void aetheris$gatePlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (AetherisFabricMod.blockIfPending(player)) {
            ci.cancel();
        }
    }
}
