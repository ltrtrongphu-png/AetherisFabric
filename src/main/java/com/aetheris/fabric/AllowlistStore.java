package com.aetheris.fabric;

import com.aetheris.core.HandshakeCodec.ModEntry;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/** Immutable-snapshot allowlist; unknown mods are reported to staff, never used to fail verification. */
public final class AllowlistStore {
    public enum Verdict { UNKNOWN_MOD, HASH_MISMATCH }
    public record Violation(ModEntry entry, Verdict verdict) { }
    private static final Pattern MOD_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    private final Path file;
    private final AtomicReference<Map<String, Set<String>>> snapshot = new AtomicReference<>(Map.of());

    public AllowlistStore(Path directory) throws IOException {
        Files.createDirectories(directory);
        this.file = directory.resolve("allowlist.properties");
        if (Files.notExists(file)) {
            // Match the Paper baseline without granting a wildcard to the Aetheris client itself.
            persist(Map.of(
                    "minecraft", Set.of("*"),
                    "fabricloader", Set.of("*"),
                    "fabric-api", Set.of("*")
            ));
        }
        reload();
    }

    public synchronized void reload() throws IOException {
        Properties p = new Properties();
        if (Files.exists(file)) {
            try (InputStream in = Files.newInputStream(file)) { p.load(in); }
        }
        Map<String, Set<String>> decoded = new HashMap<>();
        for (String key : p.stringPropertyNames()) {
            if (!key.startsWith("mods.")) continue;
            String mod = key.substring(5).toLowerCase(Locale.ROOT);
            if (!MOD_ID.matcher(mod).matches()) continue;
            Set<String> hashes = new TreeSet<>();
            for (String raw : p.getProperty(key, "").split(",")) {
                String hash = raw.trim().toLowerCase(Locale.ROOT);
                if (hash.equals("*") || HASH.matcher(hash).matches()) hashes.add(hash);
            }
            if (!hashes.isEmpty()) decoded.put(mod, Set.copyOf(hashes));
        }
        snapshot.set(Map.copyOf(decoded));
    }

    public synchronized boolean allow(String modId, String hash) throws IOException {
        validate(modId, hash);
        Map<String, Set<String>> next = mutable();
        boolean changed = next.computeIfAbsent(modId.toLowerCase(Locale.ROOT), ignored -> new TreeSet<>()).add(hash);
        if (changed) publish(next);
        return changed;
    }

    public synchronized boolean disallow(String modId, String hash) throws IOException {
        if (!MOD_ID.matcher(modId).matches()) throw new IllegalArgumentException("Invalid mod id");
        Map<String, Set<String>> next = mutable();
        String id = modId.toLowerCase(Locale.ROOT);
        boolean changed;
        if (hash == null) changed = next.remove(id) != null;
        else {
            Set<String> hashes = next.get(id);
            changed = hashes != null && hashes.remove(hash);
            if (hashes != null && hashes.isEmpty()) next.remove(id);
        }
        if (changed) publish(next);
        return changed;
    }

    public synchronized int allowAll(Collection<ModEntry> entries) throws IOException {
        Map<String, Set<String>> next = mutable();
        int count = 0;
        for (ModEntry entry : entries) {
            String id = entry.modId().toLowerCase(Locale.ROOT);
            String hash = entry.sha256Hex().isEmpty() ? "*" : entry.sha256Hex();
            if (next.computeIfAbsent(id, ignored -> new TreeSet<>()).add(hash)) count++;
        }
        if (count > 0) publish(next);
        return count;
    }

    public List<Violation> evaluate(Collection<ModEntry> entries) {
        Map<String, Set<String>> current = snapshot.get();
        List<Violation> out = new ArrayList<>();
        for (ModEntry entry : entries) {
            Set<String> hashes = current.get(entry.modId().toLowerCase(Locale.ROOT));
            if (hashes == null) out.add(new Violation(entry, Verdict.UNKNOWN_MOD));
            else if (!hashes.contains("*") && !hashes.contains(entry.sha256Hex()))
                out.add(new Violation(entry, Verdict.HASH_MISMATCH));
        }
        return List.copyOf(out);
    }

    public Map<String, Set<String>> snapshot() { return snapshot.get(); }

    private Map<String, Set<String>> mutable() {
        Map<String, Set<String>> out = new HashMap<>();
        snapshot.get().forEach((id, hashes) -> out.put(id, new TreeSet<>(hashes)));
        return out;
    }

    private void publish(Map<String, Set<String>> next) throws IOException {
        Map<String, Set<String>> frozen = new HashMap<>();
        next.forEach((id, hashes) -> frozen.put(id, Set.copyOf(hashes)));
        persist(frozen);
        snapshot.set(Map.copyOf(frozen));
    }

    private void persist(Map<String, Set<String>> values) throws IOException {
        Properties p = new Properties();
        values.forEach((id, hashes) -> p.setProperty("mods." + id, String.join(",", new TreeSet<>(hashes))));
        Path temp = Files.createTempFile(file.getParent(), "allowlist", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) { p.store(out, "Aetheris allowlist; * accepts any SHA-256"); }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(temp); }
    }

    private static void validate(String modId, String hash) {
        if (!MOD_ID.matcher(modId).matches()) throw new IllegalArgumentException("Invalid mod id");
        if (!hash.equals("*") && !HASH.matcher(hash).matches()) throw new IllegalArgumentException("Expected SHA-256 or *");
    }
}
