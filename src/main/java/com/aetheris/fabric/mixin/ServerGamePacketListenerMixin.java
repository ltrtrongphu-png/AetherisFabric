package com.aetheris.fabric.mixin;

import com.aetheris.fabric.AetherisRuntime;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabric API has no cancellable server-side equivalent of Paper InventoryClickEvent/InventoryDragEvent.
 * These packet handlers are therefore the narrow Mixin boundary for pending players' inventory actions.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerMixin {
    @Shadow @Final public ServerPlayer player;

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void aetheris$blockContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        AetherisRuntime runtime = AetherisRuntime.current();
        if (runtime != null && runtime.gate().isRestricted(player)) {
            runtime.gate().notifyPending(player);
            ci.cancel();
        }
    }

    @Inject(method = "handleContainerButtonClick", at = @At("HEAD"), cancellable = true)
    private void aetheris$blockContainerButton(ServerboundContainerButtonClickPacket packet, CallbackInfo ci) {
        AetherisRuntime runtime = AetherisRuntime.current();
        if (runtime != null && runtime.gate().isRestricted(player)) {
            runtime.gate().notifyPending(player);
            ci.cancel();
        }
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    private void aetheris$blockCreativeSlot(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        AetherisRuntime runtime = AetherisRuntime.current();
        if (runtime != null && runtime.gate().isRestricted(player)) {
            runtime.gate().notifyPending(player);
            ci.cancel();
        }
    }
}
