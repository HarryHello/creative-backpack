package io.github.harryhello.creativebackpack.api;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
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
     * Open the creative-style multi-source view from the normal inventory menu.
     * The entry guard is checked at open and on every subsequent interaction.
     * The visible contents and per-source actions are governed by the view's permissions.
     */
    public static boolean openView(ServerPlayer player, BackpackView view, Predicate<ServerPlayer> entryGuard) {
        return BackpackServer.openView(player, Objects.requireNonNull(view), Objects.requireNonNull(entryGuard));
    }

    /** Optional operator-managed ACL. Combine with the add-on's own live entry/possession checks. */
    public static BackpackView.Permission storedPermission(ServerPlayer player, BackpackId id) {
        return BackpackServer.storedPermission(Objects.requireNonNull(player), Objects.requireNonNull(id));
    }

    /** Rename existing shared storage. The server-side caller must enforce administrative permissions. */
    public static boolean renameShared(MinecraftServer server, BackpackId id, String name, BooleanSupplier adminGuard) {
        return BackpackServer.renameShared(Objects.requireNonNull(server), Objects.requireNonNull(id),
            BackpackView.normalizeName(name), Objects.requireNonNull(adminGuard));
    }

    /**
     * Start a transfer with an existing shared bag, from a trusted server-side add-on.
     * Returns empty for personal or missing bags, or when the guard denies access.
     * The guard runs at open and commit; it must be side-effect-free and verify the
     * actual bound block/side and access policy without loading chunks. An ID alone
     * is not authority. Close without committing to simulate or discard a transfer.
     */
    public static Optional<BackpackTransfer> beginTransfer(MinecraftServer server, BackpackId id,
                                                           BooleanSupplier guard) {
        return BackpackServer.beginTransfer(Objects.requireNonNull(server), Objects.requireNonNull(id),
            Objects.requireNonNull(guard));
    }

    /**
     * Add an upgrade/eligibility provider. Its result is consulted on the server thread in
     * managed mode, and can never override the operator's off policy.
     */
    public static void registerAutoPickupProvider(ResourceLocation id, Predicate<ServerPlayer> allowed) {
        BackpackPolicy.registerAutoProvider(Objects.requireNonNull(id), Objects.requireNonNull(allowed));
    }
}
