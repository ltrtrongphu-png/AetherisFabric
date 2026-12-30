package com.aetheris.fabric;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Small dependency-free Aetheris configuration stored under config/aetheris/. */
public final class AetherisConfig {
    private final Path directory;
    private final Path file;
    private volatile Properties values;

    private AetherisConfig(Path directory, Properties values) {
        this.directory = directory;
        this.file = directory.resolve("config.properties");
        this.values = values;
    }

    public static AetherisConfig load() throws IOException {
        return load(FabricLoader.getInstance().getConfigDir().resolve("aetheris"));
    }

    static AetherisConfig load(Path directory) throws IOException {
        Files.createDirectories(directory);
        Path file = directory.resolve("config.properties");
        Properties values = new Properties();
        if (Files.exists(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                values.load(in);
            }
        }
        setDefault(values, "config-version", "1");
        setDefault(values, "handshake.key-id", "1");
        setDefault(values, "handshake.timeout-seconds", "15");
        setDefault(values, "handshake.heartbeat-minutes", "10");
        setDefault(values, "handshake.kick-if-missing-client", "false");
        setDefault(values, "verification-gate.enabled", "true");
        setDefault(values, "verification-gate.revert-on-heartbeat-failure", "false");
        setDefault(values, "verification-gate.message-cooldown-seconds", "3");
        setDefault(values, "staff.uuids", "");
        setDefault(values, "bypass.uuids", "");
        AetherisConfig config = new AetherisConfig(directory, values);
        config.save();
        return config;
    }

    private static void setDefault(Properties values, String key, String value) {
        if (!values.containsKey(key)) values.setProperty(key, value);
    }

    public synchronized void reload() throws IOException {
        Properties loaded = new Properties();
        if (Files.exists(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                loaded.load(in);
            }
        }
        setDefault(loaded, "config-version", "1");
        setDefault(loaded, "handshake.key-id", "1");
        setDefault(loaded, "handshake.timeout-seconds", "15");
        setDefault(loaded, "handshake.heartbeat-minutes", "10");
        setDefault(loaded, "handshake.kick-if-missing-client", "false");
        setDefault(loaded, "verification-gate.enabled", "true");
        setDefault(loaded, "verification-gate.revert-on-heartbeat-failure", "false");
        setDefault(loaded, "verification-gate.message-cooldown-seconds", "3");
        setDefault(loaded, "staff.uuids", "");
        setDefault(loaded, "bypass.uuids", "");
        values = loaded;
        save();
    }

    public synchronized void save() throws IOException {
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "config", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                values.store(out, "Aetheris server configuration");
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private String get(String key) { return values.getProperty(key); }
    public int keyId() { return boundedInt("handshake.key-id", 1, 0, 255); }
    public int timeoutSeconds() { return boundedInt("handshake.timeout-seconds", 15, 1, 300); }
    /** 0 disables periodic heartbeat verification. */
    public int heartbeatMinutes() { return boundedInt("handshake.heartbeat-minutes", 10, 0, 1440); }
    public boolean kickIfMissingClient() { return Boolean.parseBoolean(get("handshake.kick-if-missing-client")); }
    public boolean gateEnabled() { return Boolean.parseBoolean(get("verification-gate.enabled")); }
    public boolean revertOnHeartbeatFailure() { return Boolean.parseBoolean(get("verification-gate.revert-on-heartbeat-failure")); }
    public int messageCooldownSeconds() { return boundedInt("verification-gate.message-cooldown-seconds", 3, 0, 60); }
    public Set<UUID> staffUuids() { return readUuids("staff.uuids"); }
    public Set<UUID> bypassUuids() { return readUuids("bypass.uuids"); }
    public boolean isStaff(UUID id) { return staffUuids().contains(id); }
    public boolean isBypassed(UUID id) { return bypassUuids().contains(id); }
    public Path directory() { return directory; }

    public synchronized void setStaff(UUID id, boolean enabled) throws IOException {
        updateUuidSet("staff.uuids", id, enabled);
    }

    public synchronized void setBypass(UUID id, boolean enabled) throws IOException {
        updateUuidSet("bypass.uuids", id, enabled);
    }

    private void updateUuidSet(String key, UUID id, boolean enabled) throws IOException {
        Set<UUID> current = new java.util.HashSet<>(readUuids(key));
        if (enabled) current.add(id); else current.remove(id);
        values.setProperty(key, current.stream().map(UUID::toString).sorted().collect(Collectors.joining(",")));
        save();
    }

    private int boundedInt(String key, int fallback, int min, int max) {
        try { return Math.max(min, Math.min(max, Integer.parseInt(get(key)))); }
        catch (RuntimeException ignored) { return fallback; }
    }

    private Set<UUID> readUuids(String key) {
        return Arrays.stream(get(key).split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> { try { return UUID.fromString(s); } catch (IllegalArgumentException ex) { return null; } })
                .filter(java.util.Objects::nonNull).collect(Collectors.toUnmodifiableSet());
    }
}
