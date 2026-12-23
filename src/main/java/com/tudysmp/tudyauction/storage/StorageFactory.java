package com.tudysmp.tudyauction.storage;

import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;
import java.util.Locale;

public final class StorageFactory {

    private StorageFactory() {
    }

    public static StorageProvider create(JavaPlugin plugin, String defaultFile) {
        String type = plugin.getConfig().getString("storage.type", "sqlite");
        String file = plugin.getConfig().getString("storage.file", defaultFile);
        Path databasePath = resolveDataFile(plugin.getDataPath(), file, defaultFile);

        String normalized = type == null ? "sqlite" : type.trim().toLowerCase(Locale.ROOT);
        if (!"sqlite".equals(normalized)) {
            plugin.getLogger().warning("Desteklenmeyen storage.type '" + type + "'. Varsayılan olarak sqlite kullanılıyor.");
        }
        return new SqliteStorageProvider(new SqliteDatabase(plugin, databasePath));
    }

    static Path resolveDataFile(Path dataDirectory, String raw, String fallback) {
        String value = (raw == null || raw.isBlank()) ? fallback : raw;
        Path result = dataDirectory;
        for (String segment : value.trim().replace('\\', '/').toLowerCase(Locale.ROOT).split("/")) {
            if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
                continue;
            }
            result = result.resolve(segment);
        }
        return result;
    }
}
