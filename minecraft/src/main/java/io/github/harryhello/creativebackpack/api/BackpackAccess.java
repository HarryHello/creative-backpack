package io.github.harryhello.creativebackpack.api;

import java.util.Objects;
import java.util.function.Predicate;
import io.github.harryhello.creativebackpack.BackpackPolicy;
import io.github.harryhello.creativebackpack.BackpackServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Experimental server-thread entry points for add-ons. No live ledger escapes this API. */
public final class BackpackAccess {
    private BackpackAccess() {}

    /** Create an independent bag. Store the returned ID, not its contents, in your block/item. */
    public static BackpackId create(MinecraftServer server) {
        return BackpackServer.createShared(Objects.requireNonNull(server));
    }

    /**
     * Open an existing bag. The guard is checked before opening and on subsequent access.
     * For a block, check dimension, distance, that the chunk is already loaded, current
     * block/ID, and the user's permissions without loading chunks. Do not capture the player.
     * The personal namespace always requires the authenticated player to be its owner.
     */
    public static boolean open(ServerPlayer player, BackpackId id, Predicate<ServerPlayer> guard) {
        return BackpackServer.open(player, Objects.requireNonNull(id), Objects.requireNonNull(guard));
    }
    /** Use the existing supported container screen, including the survival inventory. */
    public static boolean openPanel(ServerPlayer player, BackpackId id, Predicate<ServerPlayer> guard) {
        return BackpackServer.open(player, Objects.requireNonNull(id), Objects.requireNonNull(guard), true);
    }
    /**
     * Add an upgrade/eligibility provider. Its result is consulted on the server thread in
     * managed mode, and can never override the operator's off policy.
     */
    public static void registerAutoPickupProvider(ResourceLocation id, Predicate<ServerPlayer> allowed) {
        BackpackPolicy.registerAutoProvider(Objects.requireNonNull(id), Objects.requireNonNull(allowed));
    }
}
