package io.github.harryhello.creativebackpack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import com.mojang.logging.LogUtils;

/** Operator/pack configuration; this policy is never changed through a client packet. */
public final class BackpackPolicy {
    private static volatile boolean directAccess = true;
    private static volatile boolean recipeBook = true;
    private static volatile boolean compatAutoFetch;
    private enum AutoMode { OFF, PLAYER, MANAGED }
    private static volatile AutoMode autoMode = AutoMode.PLAYER;
    private static final Map<ResourceLocation, Predicate<ServerPlayer>> AUTO_PROVIDERS = new ConcurrentHashMap<>();
    private BackpackPolicy() {}
    public static boolean allowsDirectAccess() { return directAccess; }
    public static boolean allowsRecipeBook() { return recipeBook; }
    public static boolean allowsCompatAutoFetch() { return directAccess && compatAutoFetch; }

    public static boolean allowsAutoPickup(ServerPlayer player) {
        if (autoMode == AutoMode.PLAYER) return true;
        if (autoMode == AutoMode.OFF) return false;
        for (var provider : AUTO_PROVIDERS.values()) {
            try { if (provider.test(player)) return true; }
            catch (RuntimeException ignored) { /* A failing add-on cannot grant access. */ }
        }
        return false;
    }

    public static void registerAutoProvider(ResourceLocation id, Predicate<ServerPlayer> provider) {
        if (AUTO_PROVIDERS.putIfAbsent(id, provider) != null) throw new IllegalStateException("Duplicate auto-pickup provider: " + id);
    }

    public static void load(Path configDirectory) {
        Path path = configDirectory.resolve("creative_backpack-server.properties");
        try {
            Files.createDirectories(configDirectory);
            if (Files.notExists(path)) {
                Files.writeString(path, "# Server-side pack policy. Restart after editing.\nallowDirectAccess=true\n# off, player or managed\nautoPickup=player\nallowRecipeBook=true\n# Allow compatible client add-ons to withdraw ordinary items from personal backpacks.\nallowCompatAutoFetch=false\n");
            }
            var properties = new Properties();
            try (var in = Files.newBufferedReader(path)) { properties.load(in); }
            directAccess = "true".equalsIgnoreCase(properties.getProperty("allowDirectAccess", "true").trim());
            recipeBook = "true".equalsIgnoreCase(properties.getProperty("allowRecipeBook", "true").trim());
            compatAutoFetch = Boolean.parseBoolean(properties.getProperty("allowCompatAutoFetch", "false").trim());
            autoMode = AutoMode.valueOf(properties.getProperty("autoPickup", "player").strip().toUpperCase(Locale.ROOT));
        } catch (IOException | RuntimeException ex) {
            directAccess = false;
            recipeBook = false;
            compatAutoFetch = false;
            autoMode = AutoMode.OFF;
            LogUtils.getLogger().error("Creative Backpack: cannot read {}; direct access disabled", path, ex);
        }
    }
}
