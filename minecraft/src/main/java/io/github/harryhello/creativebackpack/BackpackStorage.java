package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.Function;
import io.github.harryhello.creativebackpack.api.BackpackId;
import io.github.harryhello.creativebackpack.api.BackpackView;
import io.github.harryhello.creativebackpack.core.BackpackInventory;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;

/** Server-thread working set. Ordinary stock never loads independent items. */
final class BackpackStorage {
    private final BackpackInventory<StackKey> ordinary = new BackpackInventory<>(this::stockChanged);
    private final BackpackInventory<StackKey> independent = new BackpackInventory<>(this::stockChanged);
    private final Set<StackKey> stockUpdates = new LinkedHashSet<>();
    private final Map<StackKey, Long> changes = new LinkedHashMap<>();
    private final Map<UUID, BackpackView.Permission> permissions = new LinkedHashMap<>();
    private Consumer<BackpackInventory<StackKey>> readIndependent;
    private Supplier<Iterable<Map.Entry<StackKey, BigInteger>>> tablePages;
    private Function<StackKey, BigInteger> tableCount;
    private boolean loading;
    private long independentRevision;
    private long revision = 1, metadataRevision = 1, persistedMetadata;

    BackpackStorage() {}
    BackpackStorage(CompoundTag metadata, Consumer<BackpackInventory<StackKey>> loader) {
        displayName = BackpackView.normalizeName(metadata.getString("displayName"));
        deleted = metadata.getBoolean("deleted");
        autoPickup = metadata.getBoolean("autoPickup");
        recipeInputsOff = metadata.getBoolean("recipeInputsOff");
        for (var raw : metadata.getList("permissions", Tag.TAG_COMPOUND)) {
            if (raw instanceof CompoundTag row && row.hasUUID("player"))
                permissions.put(row.getUUID("player"), new BackpackView.Permission(true,
                    row.getBoolean("extract"), row.getBoolean("insert")));
        }
        readIndependent = loader;
        persistedMetadata = metadataRevision;
    }

    void linkIndependentTable(Supplier<Iterable<Map.Entry<StackKey, BigInteger>>> pages,
                               Function<StackKey, BigInteger> count) {
        tablePages = pages;
        tableCount = count;
    }

    Iterable<Map.Entry<StackKey, BigInteger>> independentEntries() {
        return readIndependent != null && tablePages != null ? tablePages.get() : ledger(true).orderedEntries();
    }

    long independentRevision() { return independentRevision; }

    private void stockChanged(StackKey key) {
        if (!loading) {
            changes.put(key, ++revision);
            if (key.individual()) ++independentRevision;
        }
    }
    private void metadataChanged() { metadataRevision = ++revision; }
    void loadOrdinary(Consumer<BackpackInventory<StackKey>> read) {
        loading = true;
        try { read.accept(ordinary); }
        finally { loading = false; }
    }

    boolean independentLoaded() { return readIndependent == null; }
    BackpackInventory<StackKey> ledger() { return ordinary; }
    BackpackInventory<StackKey> ledger(StackKey key) { return ledger(key.individual()); }
    BackpackInventory<StackKey> ledger(boolean gear) {
        if (!gear) return ordinary;
        if (readIndependent != null) {
            loading = true;
            try {
                readIndependent.accept(independent);
                readIndependent = null;
                tablePages = null;
                tableCount = null;
            } finally { loading = false; }
        }
        return independent;
    }

    BigInteger count(StackKey key) {
        return key.individual() && readIndependent != null && tableCount != null
            ? tableCount.apply(key) : ledger(key).count(key);
    }
    void deposit(StackKey key, BigInteger count) { ledger(key).deposit(key, count); }
    Map<StackKey, BigInteger> allSnapshot() {
        var all = new LinkedHashMap<>(ordinary.snapshot());
        all.putAll(ledger(true).snapshot());
        return all;
    }

    void applyDeltas(Map<StackKey, BigInteger> deltas) {
        var plain = new LinkedHashMap<StackKey, BigInteger>();
        var gear = new LinkedHashMap<StackKey, BigInteger>();
        deltas.forEach((key, delta) -> {
            if (count(key).add(delta).signum() < 0) throw new IllegalArgumentException("Negative stock");
            (key.individual() ? gear : plain).put(key, delta);
        });
        var gearLedger = gear.isEmpty() ? null : ledger(true);
        if (!plain.isEmpty()) ordinary.applyDeltas(plain);
        if (gearLedger != null) gearLedger.applyDeltas(gear);
    }

    long metadataRevision() { return metadataRevision; }
    boolean metadataDirty() { return metadataRevision != persistedMetadata; }
    Map<StackKey, Long> changes() { return Map.copyOf(changes); }
    boolean isDirty() { return metadataDirty() || !changes.isEmpty(); }
    void acknowledge(long metadata, Map<StackKey, Long> saved) {
        if (metadataRevision == metadata) persistedMetadata = metadata;
        saved.forEach(changes::remove);
    }

    boolean queueStockUpdates(Set<StackKey> keys) {
        boolean schedule = stockUpdates.isEmpty();
        stockUpdates.addAll(keys);
        return schedule;
    }
    Set<StackKey> drainStockUpdates() {
        var result = new LinkedHashSet<>(stockUpdates);
        stockUpdates.clear();
        return result;
    }

    private String displayName = "";
    private boolean deleted, autoPickup, recipeInputsOff;
    String displayName() { return displayName; }
    void displayName(String value) {
        if (!displayName.equals(value)) { displayName = value; metadataChanged(); }
    }
    boolean deleted() { return deleted; }
    void deleted(boolean value) {
        if (deleted != value) { deleted = value; metadataChanged(); }
    }
    boolean autoPickup() { return autoPickup; }
    void autoPickup(boolean value) {
        if (autoPickup != value) { autoPickup = value; metadataChanged(); }
    }
    boolean recipeInputsEnabled() { return !recipeInputsOff; }
    void recipeInputsEnabled(boolean enabled) {
        if (recipeInputsOff == enabled) { recipeInputsOff = !enabled; metadataChanged(); }
    }
    BackpackView.Permission permission(UUID uuid) {
        return permissions.getOrDefault(uuid, BackpackView.Permission.HIDDEN);
    }
    void permission(UUID uuid, BackpackView.Permission value) {
        if (permission(uuid).equals(value)) return;
        if (value.visible()) permissions.put(uuid, value);
        else permissions.remove(uuid);
        metadataChanged();
    }
    Map<UUID, BackpackView.Permission> permissions() { return Map.copyOf(permissions); }

    CompoundTag metadata() {
        var tag = new CompoundTag();
        tag.putBoolean("autoPickup", autoPickup);
        tag.putBoolean("recipeInputsOff", recipeInputsOff);
        if (!displayName.isEmpty()) tag.putString("displayName", displayName);
        if (deleted) tag.putBoolean("deleted", true);
        var acl = new ListTag();
        permissions.forEach((uuid, perm) -> {
            var row = new CompoundTag();
            row.putUUID("player", uuid);
            row.putBoolean("extract", perm.extract());
            row.putBoolean("insert", perm.insert());
            acl.add(row);
        });
        if (!acl.isEmpty()) tag.put("permissions", acl);
        return tag;
    }

    static BackpackId createShared(MinecraftServer server) { return SqliteBackpackStore.of(server).createShared(); }
    static List<BackpackId> addresses(MinecraftServer server) { return SqliteBackpackStore.of(server).addresses(); }
    static BackpackStorage existingRaw(MinecraftServer server, BackpackId id) {
        return SqliteBackpackStore.of(server).get(id, false);
    }
    static BackpackStorage existing(MinecraftServer server, BackpackId id) {
        var data = existingRaw(server, id);
        return data == null || data.deleted() ? null : data;
    }
    static BackpackStorage get(MinecraftServer server, BackpackId id) {
        var data = SqliteBackpackStore.of(server).get(id, id.kind() == BackpackId.Kind.PERSONAL);
        return data == null || data.deleted() ? null : data;
    }
}
