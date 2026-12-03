package io.github.harryhello.creativebackpack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import com.mojang.logging.LogUtils;

/** Operator/pack configuration; this policy is never changed through a client packet. */
public final class BackpackPolicy {
    private static volatile boolean directAccess = true;
    private BackpackPolicy() {}
    public static boolean allowsDirectAccess() { return directAccess; }

    public static void load(Path configDirectory) {
        Path path = configDirectory.resolve("creative_backpack-server.properties");
        try {
            Files.createDirectories(configDirectory);
            if (Files.notExists(path)) {
                Files.writeString(path, "# Server-side pack policy. Restart after editing.\nallowDirectAccess=true\n");
            }
            var properties = new Properties();
            try (var in = Files.newBufferedReader(path)) { properties.load(in); }
            directAccess = "true".equalsIgnoreCase(properties.getProperty("allowDirectAccess", "true").trim());
        } catch (IOException | RuntimeException ex) {
            directAccess = false;
            LogUtils.getLogger().error("Creative Backpack: cannot read {}; direct access disabled", path, ex);
        }
    }
}
