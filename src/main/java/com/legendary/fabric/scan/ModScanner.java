package com.legendary.fabric.scan;

import com.legendary.fabric.protocol.ProtocolV4;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public final class ModScanner {
    private static final Pattern MOD_ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final long MAX_HASH_FILE_BYTES = 256L * 1024L * 1024L;

    private final Logger logger;
    private final ConcurrentHashMap<Path, CachedHash> hashCache = new ConcurrentHashMap<>();

    private record CachedHash(long size, long modifiedMillis, String hash) {
    }

    public ModScanner(Logger logger) {
        this.logger = logger;
    }

    public List<ProtocolV4.ModEntry> scan() {
        List<ProtocolV4.ModEntry> entries = new ArrayList<>();
        for (ModContainer container : FabricLoader.getInstance().getAllMods()) {
            String id = container.getMetadata().getId().toLowerCase(Locale.ROOT);
            if (!MOD_ID_PATTERN.matcher(id).matches()) {
                logger.warn("Bỏ qua mod có id không hợp lệ trong báo cáo: {}", id);
                continue;
            }
            String version = container.getMetadata().getVersion().getFriendlyString();
            if (version == null || version.isBlank()) {
                version = "unknown";
            }
            if (version.length() > ProtocolV4.MAX_FIELD_LENGTH) {
                version = version.substring(0, ProtocolV4.MAX_FIELD_LENGTH);
            }

            entries.add(new ProtocolV4.ModEntry(id, version, hashJarIfUnambiguous(container)));
            if (entries.size() >= ProtocolV4.MAX_ENTRIES) {
                logger.warn("Danh sách mod chạm giới hạn {} mục của protocol.", ProtocolV4.MAX_ENTRIES);
                break;
            }
        }
        entries.sort((left, right) -> left.modId().compareToIgnoreCase(right.modId()));
        return List.copyOf(entries);
    }

    private String hashJarIfUnambiguous(ModContainer container) {
        try {
            ModOrigin origin = container.getOrigin();
            if (origin.getKind() != ModOrigin.Kind.PATH) {
                return "";
            }
            List<Path> paths = origin.getPaths();
            if (paths.size() != 1) {
                return "";
            }
            Path path = paths.get(0).toAbsolutePath().normalize();
            if (!Files.isRegularFile(path)) {
                return "";
            }

            long size = Files.size(path);
            if (size < 1 || size > MAX_HASH_FILE_BYTES) {
                logger.debug("Bỏ qua SHA-256 của {} do kích thước file ngoài giới hạn.",
                        container.getMetadata().getId());
                return "";
            }
            long modified = Files.getLastModifiedTime(path).toMillis();
            CachedHash cached = hashCache.get(path);
            if (cached != null && cached.size() == size && cached.modifiedMillis() == modified) {
                return cached.hash();
            }

            String hash = sha256(path);
            hashCache.put(path, new CachedHash(size, modified, hash));
            return hash;
        } catch (UnsupportedOperationException | IOException | SecurityException ex) {
            logger.debug("Không lấy được SHA-256 cho mod {}: {}",
                    container.getMetadata().getId(), ex.getMessage());
            return "";
        }
    }

    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[16 * 1024];
            try (InputStream input = Files.newInputStream(path)) {
                int read;
                while ((read = input.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("JVM không có SHA-256.", impossible);
        }
    }
}
