package io.github.harryhello.creativebackpack;

import com.mojang.logging.LogUtils;
import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.Comparator;
import io.github.harryhello.creativebackpack.api.BackpackId;
import io.github.harryhello.creativebackpack.api.BackpackView;
import io.github.harryhello.creativebackpack.core.BackpackInventory;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

/** One file per bag in the overworld data directory. Loaded only when addressed. */
final class BackpackStorage extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String LEGACY_NAME = "creative_backpack";
    // 1.21.1 calls the factory's data fixer even on a same-version reload.
    // Command storage leaves our custom fields as opaque data.
    static final DataFixTypes DATA_FIX = DataFixTypes.SAVED_DATA_COMMAND_STORAGE;
    private static final Factory<BackpackStorage> FACTORY =
        new Factory<>(BackpackStorage::new, BackpackStorage::load, DATA_FIX);
    private static final Map<MinecraftServer, Set<BackpackId>> KNOWN = new WeakHashMap<>();
    private final BackpackInventory<StackKey> ledger = new BackpackInventory<>();
    private final List<CompoundTag> unresolved = new ArrayList<>();

    private final Set<StackKey> stockUpdates = new LinkedHashSet<>();

    boolean queueStockUpdates(Set<StackKey> keys) {
        boolean schedule = stockUpdates.isEmpty();
        stockUpdates.addAll(keys);
        return schedule;
    }

    Set<StackKey> drainStockUpdates() {
        var updates = new LinkedHashSet<>(stockUpdates);
        stockUpdates.clear();
        return updates;
    }

    private String displayName = "";
    String displayName() { return displayName; }
    void displayName(String value) {
        if (!displayName.equals(value)) {
            displayName = value;
            setDirty();
        }
    }

    private boolean deleted;
    private final Map<UUID, BackpackView.Permission> permissions = new LinkedHashMap<>();

    boolean deleted() { return deleted; }
    void deleted(boolean value) {
        if (deleted != value) { deleted = value; setDirty(); }
    }

    BackpackView.Permission permission(UUID uuid) {
        return permissions.getOrDefault(uuid, BackpackView.Permission.HIDDEN);
    }

    void permission(UUID uuid, BackpackView.Permission value) {
        if (permission(uuid).equals(value)) return;
        if (value.visible()) permissions.put(uuid, value);
        else permissions.remove(uuid);
        setDirty();
    }

    Map<UUID, BackpackView.Permission> permissions() { return Map.copyOf(permissions); }

    private static void remember(MinecraftServer server, BackpackId id) {
        KNOWN.computeIfAbsent(server, ignored -> new LinkedHashSet<>()).add(id);
    }

    static List<BackpackId> addresses(MinecraftServer server) throws IOException {
        var result = new LinkedHashSet<>(KNOWN.getOrDefault(server, Set.of()));
        Path directory = filePath(server, "unused").getParent();
        if (Files.isDirectory(directory)) try (var paths = Files.list(directory)) {
            paths.filter(Files::isRegularFile).forEach(path -> {
                var name = path.getFileName().toString();
                if (!name.endsWith(".dat")) return;
                for (var kind : BackpackId.Kind.values()) {
                    String prefix = kind == BackpackId.Kind.PERSONAL ? "creative_backpack_player_" : "creative_backpack_shared_";
                    if (!name.startsWith(prefix)) continue;
                    try { result.add(new BackpackId(kind, UUID.fromString(name.substring(prefix.length(), name.length() - 4)))); }
                    catch (IllegalArgumentException ignored) {}
                }
            });
        }
        if (Files.exists(filePath(server, LEGACY_NAME))) {
            var legacy = server.overworld().getDataStorage().get(Legacy.FACTORY, LEGACY_NAME);
            if (legacy != null) for (var scope : legacy.entries.keySet()) {
                if (!scope.startsWith("player/")) continue;
                try { result.add(BackpackId.personal(UUID.fromString(scope.substring(7)))); }
                catch (IllegalArgumentException ignored) {}
            }
        }
        return result.stream().sorted(Comparator.comparing(BackpackId::kind).thenComparing(BackpackId::uuid)).toList();
    }

    private boolean autoPickup;
    private boolean recipeInputsOff;

    boolean recipeInputsEnabled() { return !recipeInputsOff; }
    void recipeInputsEnabled(boolean enabled) {
        if (recipeInputsOff == enabled) {
            recipeInputsOff = !enabled;
            setDirty();
        }
    }

    boolean autoPickup() { return autoPickup; }
    void autoPickup(boolean value) {
        if (autoPickup != value) {
            autoPickup = value;
            setDirty();
        }
    }

    BackpackInventory<StackKey> ledger() { return ledger; }

    static BackpackId createShared(MinecraftServer server) {
        var storage = server.overworld().getDataStorage();
        BackpackId id;
        do id = BackpackId.shared(UUID.randomUUID());
        while (storage.get(FACTORY, fileId(id)) != null || Files.exists(filePath(server, fileId(id))));
        var bag = new BackpackStorage();
        bag.setDirty();
        storage.set(fileId(id), bag);
        remember(server, id);
        return id;
    }

    static BackpackStorage existingRaw(MinecraftServer server, BackpackId id) {
        var data = server.overworld().getDataStorage().get(FACTORY, fileId(id));
        if (data != null) remember(server, id);
        return data;
    }

    static BackpackStorage existing(MinecraftServer server, BackpackId id) {
        var data = existingRaw(server, id);
        return data == null || data.deleted() ? null : data;
    }

    static BackpackStorage get(MinecraftServer server, BackpackId id) {
        var data = getRaw(server, id);
        return data == null || data.deleted() ? null : data;
    }

    static BackpackStorage getRaw(MinecraftServer server, BackpackId id) {
        var storage = server.overworld().getDataStorage();
        String name = fileId(id);
        var current = existingRaw(server, id);
        if (current != null) return current;
        // Do not reseed from the legacy file after a failed read of an existing shard.
        if (Files.exists(filePath(server, name))) {
            LOGGER.warn("Creative Backpack could not read its existing data file {}", name);
            return null;
        }
        if (id.kind() != BackpackId.Kind.PERSONAL) return null;
        var bag = Files.exists(filePath(server, LEGACY_NAME))
            ? fromLegacy(storage, id.uuid(), server.registryAccess()) : new BackpackStorage();
        if (bag == null) return null;
        storage.set(name, bag);
        remember(server, id);
        return bag;
    }

    static BackpackStorage fromLegacy(DimensionDataStorage storage,
                                      UUID owner, HolderLookup.Provider registries) {
        var legacy = storage.get(Legacy.FACTORY, LEGACY_NAME);
        if (legacy == null) return null;
        var bag = new BackpackStorage();
        for (CompoundTag entry : legacy.entries.getOrDefault("player/" + owner, List.of())) {
            bag.readEntry(entry, registries);
            bag.setDirty();
        }
        return bag;
    }

    static String fileId(BackpackId id) {
        return "creative_backpack_" + (id.kind() == BackpackId.Kind.PERSONAL ? "player_" : "shared_") + id.uuid();
    }

    private static Path filePath(MinecraftServer server, String name) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(name + ".dat");
    }

    static BackpackStorage load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.getInt("schema") != 1) throw new IllegalArgumentException("Unknown Creative Backpack shard schema");
        var bag = new BackpackStorage();
        bag.autoPickup = tag.getBoolean("autoPickup");
        bag.displayName = BackpackView.normalizeName(tag.getString("displayName"));
        bag.deleted = tag.getBoolean("deleted");
        for (var raw : tag.getList("permissions", Tag.TAG_COMPOUND)) {
            if (raw instanceof CompoundTag row && row.hasUUID("player"))
                bag.permissions.put(row.getUUID("player"), new BackpackView.Permission(true,
                    row.getBoolean("extract"), row.getBoolean("insert")));
        }
        bag.recipeInputsOff = tag.getBoolean("recipeInputsOff");
        for (Tag raw : entryList(tag)) {
            if (!(raw instanceof CompoundTag entry)) throw new IllegalArgumentException("Invalid backpack entry");
            bag.readEntry(entry, registries);
        }
        return bag;
    }

    private static ListTag entryList(CompoundTag tag) {
        if (!(tag.get("entries") instanceof ListTag entries))
            throw new IllegalArgumentException("Missing Creative Backpack entries");
        return entries;
    }

    private void readEntry(CompoundTag entry, HolderLookup.Provider registries) {
        try {
            BigInteger count = new BigInteger(entry.getString("count"));
            var stack = ItemStack.parse(registries, entry.get("stack")).orElse(ItemStack.EMPTY);
            if (count.signum() > 0 && !stack.isEmpty()) {
                ledger.deposit(new StackKey(stack), count);
                return;
            }
        } catch (RuntimeException ignored) {
            // A removed mod or changed data component must not erase saved stock.
        }
        unresolved.add(entry.copy());
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var entries = new ListTag();
        entries.addAll(unresolved);
        ledger.snapshot().forEach((key, count) -> {
            var entry = new CompoundTag();
            entry.putString("count", count.toString());
            entry.put("stack", key.stack(1).save(registries));
            entries.add(entry);
        });
        tag.putInt("schema", 1);
        tag.putBoolean("autoPickup", autoPickup);
        if (!displayName.isEmpty()) tag.putString("displayName", displayName);
        if (deleted) tag.putBoolean("deleted", true);
        if (!permissions.isEmpty()) {
            var acl = new ListTag();
            permissions.forEach((uuid, permission) -> {
                var row = new CompoundTag();
                row.putUUID("player", uuid);
                row.putBoolean("extract", permission.extract());
                row.putBoolean("insert", permission.insert());
                acl.add(row);
            });
            tag.put("permissions", acl);
        }
        tag.putBoolean("recipeInputsOff", recipeInputsOff);
        tag.put("entries", entries);
        return tag;
    }

    @Override public void save(File file, HolderLookup.Provider registries) {
        if (!isDirty()) return;
        Path destination = file.toPath();
        Path staged = null;
        try {
            var root = new CompoundTag();
            root.put("data", save(new CompoundTag(), registries));
            root.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());
            Path directory = destination.toAbsolutePath().getParent();
            Files.createDirectories(directory);
            staged = Files.createTempFile(directory, "backpack-", ".tmp");
            NbtIo.writeCompressed(root, staged);
            try {
                Files.move(staged, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(staged, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            setDirty(false);
        } catch (IOException | RuntimeException ex) {
            LOGGER.error("Could not save Creative Backpack data to {}", destination, ex);
        } finally {
            if (staged != null) {
                try { Files.deleteIfExists(staged); }
                catch (IOException ex) { LOGGER.warn("Could not remove temporary Creative Backpack file {}", staged, ex); }
            }
        }
    }

    /** Read-only, so an upgrade keeps its original source for players who haven't logged in. */
    private static final class Legacy extends SavedData {
        private static final Factory<Legacy> FACTORY = new Factory<>(Legacy::new, Legacy::load, DATA_FIX);
        private final Map<String, List<CompoundTag>> entries = new HashMap<>();

        private static Legacy load(CompoundTag tag, HolderLookup.Provider registries) {
            var data = new Legacy();
            for (Tag raw : entryList(tag)) {
                if (!(raw instanceof CompoundTag entry)) throw new IllegalArgumentException("Invalid legacy backpack entry");
                data.entries.computeIfAbsent(entry.getString("scope"), ignored -> new ArrayList<>()).add(entry);
            }
            return data;
        }

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            throw new IllegalStateException("Legacy Creative Backpack storage is read-only");
        }
    }
}
