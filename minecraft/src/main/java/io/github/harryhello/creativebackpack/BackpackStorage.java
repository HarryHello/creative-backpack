package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import io.github.harryhello.creativebackpack.core.BackpackInventory;
import io.github.harryhello.creativebackpack.core.StorageScopes;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

public final class BackpackStorage extends SavedData {
    private static final Factory<BackpackStorage> FACTORY =
        new Factory<>(BackpackStorage::new, BackpackStorage::load, null);
    private final StorageScopes<String, StackKey> scopes = new StorageScopes<>();
    private final java.util.Set<String> known = new java.util.HashSet<>();
    private final List<CompoundTag> unresolved = new ArrayList<>();

    public static BackpackStorage of(ServerPlayer player) {
        return player.serverLevel().getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "creative_backpack");
    }

    public static String playerScope(UUID player) { return "player/" + player; }

    /**
     * Return the storage behind an entry point. Call on the logical server thread.
     * Whenever a caller mutates a returned ledger it must also call setDirty().
     */
    public BackpackInventory<StackKey> scope(String id) {
        known.add(id);
        return scopes.inventory(id);
    }

    private static BackpackStorage load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new BackpackStorage();
        for (Tag raw : tag.getList("entries", Tag.TAG_COMPOUND)) {
            if (!(raw instanceof CompoundTag entry)) continue;
            String scope = entry.getString("scope");
            try {
                BigInteger count = new BigInteger(entry.getString("count"));
                var stack = ItemStack.parse(registries, entry.get("stack")).orElse(ItemStack.EMPTY);
                if (!scope.isBlank() && count.signum() > 0 && !stack.isEmpty()) {
                    data.scope(scope).deposit(new StackKey(stack), count);
                } else data.unresolved.add(entry.copy());
            } catch (RuntimeException e) {
                // Preserve the serialized record if its mod or data component is absent.
                data.unresolved.add(entry.copy());
            }
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var entries = new ListTag();
        entries.addAll(unresolved);
        for (String id : known) {
            scopes.inventory(id).snapshot().forEach((key, count) -> {
                var entry = new CompoundTag();
                entry.putString("scope", id);
                entry.putString("count", count.toString());
                entry.put("stack", key.stack(1).save(registries));
                entries.add(entry);
            });
        }
        tag.put("entries", entries);
        return tag;
    }
}
