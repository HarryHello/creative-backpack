package io.github.harryhello.creativebackpack.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import net.minecraft.server.level.ServerPlayer;

/** An ordered, server-defined projection over existing bags, not a new store. */
public record BackpackView(List<Source> sources, BackpackId defaultDeposit) {
    public static final int MAX_SOURCES = 16;

    public BackpackView {
        var distinct = new LinkedHashMap<BackpackId, Source>();
        for (var source : sources) distinct.putIfAbsent(source.id(), source);
        if (distinct.isEmpty() || distinct.size() > MAX_SOURCES)
            throw new IllegalArgumentException("A view requires 1 to " + MAX_SOURCES + " distinct sources");
        if (defaultDeposit != null && !distinct.containsKey(defaultDeposit))
            throw new IllegalArgumentException("Deposit target is not in this view");
        sources = List.copyOf(distinct.values());
    }

    /** A null alias uses the stored name. Permission callbacks must be side-effect-free and not load chunks. */
    public record Source(BackpackId id, String alias, Function<ServerPlayer, Permission> permission) {
        public Source {
            Objects.requireNonNull(id);
            Objects.requireNonNull(permission);
            alias = alias == null ? "" : normalizeName(alias);
        }
    }

    public record Permission(boolean visible, boolean extract, boolean insert) {
        public static final Permission HIDDEN = new Permission(false, false, false);
        public static final Permission READ_ONLY = new Permission(true, false, false);
        public static final Permission READ_WRITE = new Permission(true, true, true);
        public Permission {
            if (!visible && (extract || insert)) throw new IllegalArgumentException("A hidden source cannot be modified");
        }
    }

    /** Plain text, up to 48 Unicode code points; empty clears the stored name/alias. */
    public static String normalizeName(String name) {
        String clean = Objects.requireNonNull(name).replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", " ").strip();
        return clean.substring(0, clean.offsetByCodePoints(0, Math.min(48, clean.codePointCount(0, clean.length()))));
    }
}
