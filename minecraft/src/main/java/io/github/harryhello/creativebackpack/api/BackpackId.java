package io.github.harryhello.creativebackpack.api;

import java.util.Objects;
import java.util.UUID;

/** A world-local storage address, not a permission or a reference to any chunk. */
public record BackpackId(Kind kind, UUID uuid) {
    public enum Kind { PERSONAL, SHARED }

    public BackpackId {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(uuid);
    }

    public static BackpackId personal(UUID owner) { return new BackpackId(Kind.PERSONAL, owner); }
    public static BackpackId shared(UUID id) { return new BackpackId(Kind.SHARED, id); }
}
