package com.aetheris.fabric;

import com.aetheris.core.ServerKeyStore;
import com.aetheris.core.VerificationRegistry;
import com.aetheris.core.HandshakeCodec.ServerIdentity;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AetherisRuntime implements AutoCloseable {
    private static volatile AetherisRuntime current;

    private final MinecraftServer server;
    private volatile AetherisConfig config;
    private final AllowlistStore allowlist;
    private final ServerIdentity identity;
    private final VerificationRegistry registry = new VerificationRegistry();
    private final AetherisStaffNotifier staffNotifier;
    private final VerificationGate gate;
    private final ExecutorService cryptoExecutor;
    private final AetherisHandshakeService handshake;

    private AetherisRuntime(MinecraftServer server, AetherisConfig config, AllowlistStore allowlist,
                            ServerIdentity identity, ExecutorService cryptoExecutor) {
        this.server = server;
        this.config = config;
        this.allowlist = allowlist;
        this.identity = identity;
        this.cryptoExecutor = cryptoExecutor;
        this.staffNotifier = new AetherisStaffNotifier(config);
        this.gate = new VerificationGate(this, registry);
        this.handshake = new AetherisHandshakeService(this, server, identity, cryptoExecutor);
    }

    public static AetherisRuntime start(MinecraftServer server) throws IOException, GeneralSecurityException {
        Path directory = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("aetheris");
        AetherisConfig config = AetherisConfig.load(directory);
        AllowlistStore allowlist = new AllowlistStore(directory);
        ServerKeyStore.LoadResult key = ServerKeyStore.loadOrCreate(directory.resolve("keys"), config.keyId());
        ExecutorService crypto = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "Aetheris-crypto");
            thread.setDaemon(true);
            return thread;
        });
        AetherisRuntime runtime = new AetherisRuntime(server, config, allowlist, key.identity(), crypto);
        current = runtime;
        return runtime;
    }

    public static AetherisRuntime current() { return current; }
    public MinecraftServer server() { return server; }
    public AetherisConfig config() { return config; }
    public AllowlistStore allowlist() { return allowlist; }
    public ServerIdentity identity() { return identity; }
    public VerificationRegistry registry() { return registry; }
    public AetherisStaffNotifier staffNotifier() { return staffNotifier; }
    public VerificationGate gate() { return gate; }
    public AetherisHandshakeService handshake() { return handshake; }
    ExecutorService cryptoExecutor() { return cryptoExecutor; }

    public synchronized void reload() throws IOException {
        config.reload();
        allowlist.reload();
        staffNotifier.report(server, "Đã nạp lại config.properties và allowlist.properties.");
    }

    @Override
    public void close() {
        handshake.shutdown();
        cryptoExecutor.shutdownNow();
        registry.clear();
        if (current == this) current = null;
    }
}
