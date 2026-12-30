package com.aetheris.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AetherisFabricMod implements ModInitializer {
    public static final String MOD_ID = "aetheris";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static volatile AetherisRuntime runtime;

    public static AetherisRuntime runtime() { return runtime; }

    @Override
    public void onInitialize() {
        ProtocolPayloads.registerTypes();
        VerificationGate.registerFactory();
        ServerPlayNetworking.registerGlobalReceiver(ProtocolPayloads.Report.TYPE, (payload, context) -> {
            AetherisRuntime current = runtime;
            if (current != null) {
                current.handshake().receive(context.player(), payload.bytes());
            }
        });

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                runtime = AetherisRuntime.start(server);
                VerificationGate.register(runtime);
                LOGGER.info("Aetheris server mod initialized (Minecraft 26.3, handshake v4).");
            } catch (Exception ex) {
                LOGGER.error("Aetheris could not start safely; verification will not be bypassed.", ex);
                throw new IllegalStateException("Aetheris failed to initialize", ex);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            AetherisRuntime current = runtime;
            runtime = null;
            if (current != null) current.close();
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            AetherisRuntime current = runtime;
            if (current != null) current.handshake().onJoin(handler.player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            AetherisRuntime current = runtime;
            if (current != null) current.handshake().onDisconnect(handler.player);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            AetherisRuntime current = runtime;
            if (current != null) current.handshake().tick();
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> {
            AetherisRuntime current = runtime;
            if (current != null) AetherisCommands.register(dispatcher, current);
        });
        LOGGER.info("Aetheris Fabric entrypoint loaded.");
    }
}
