package com.aetheris.fabric.mixin;

import com.aetheris.fabric.AetherisFabricMod;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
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
 * Fabric API has no cancellable server-side event for inventory click/drag/button and some inventory
 * packets. The hooks are deliberately narrow: normal block-breaking, item-use release, sprinting,
 * sleeping and other unrelated player actions are not cancelled by this mixin.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerMixin {
    @Shadow @Final public ServerPlayer player;

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void aetheris$gateInventoryClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (AetherisFabricMod.blockIfPending(player)) ci.cancel();
    }

    @Inject(method = "handleContainerButtonClick", at = @At("HEAD"), cancellable = true)
    private void aetheris$gateInventoryButton(ServerboundContainerButtonClickPacket packet, CallbackInfo ci) {
        if (AetherisFabricMod.blockIfPending(player)) ci.cancel();
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    private void aetheris$gateCreativeInventorySlot(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        if (AetherisFabricMod.blockIfPending(player)) ci.cancel();
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void aetheris$gateDropAndSwap(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        ServerboundPlayerActionPacket.Action action = packet.getAction();
        if (action == ServerboundPlayerActionPacket.Action.DROP_ITEM
                || action == ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS
                || action == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
            if (AetherisFabricMod.blockIfPending(player)) ci.cancel();
        }
    }

    @Inject(method = "handlePlayerCommand", at = @At("HEAD"), cancellable = true)
    private void aetheris$gateOpenInventory(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        if (packet.getAction() == ServerboundPlayerCommandPacket.Action.OPEN_INVENTORY
                && AetherisFabricMod.blockIfPending(player)) {
            ci.cancel();
        }
    }
}
