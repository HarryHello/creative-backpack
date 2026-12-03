package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;
import io.github.harryhello.creativebackpack.api.BackpackId;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;

public final class BackpackStorageTest {
    private static final SavedData.Factory<BackpackStorage> FACTORY =
        new SavedData.Factory<>(BackpackStorage::new, BackpackStorage::load, BackpackStorage.DATA_FIX);

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Path directory = Files.createTempDirectory("creative-backpack-test-");
        try {
            verify(directory);
        } finally {
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void verify(Path directory) throws Exception {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var stone = new StackKey(new ItemStack(Items.STONE));
        var pristine = new ItemStack(Items.DIAMOND_PICKAXE);
        check(!new StackKey(pristine).individual(), "pristine equipment can be packed as a count");
        var used = pristine.copy();
        used.setDamageValue(5);
        check(new StackKey(used).individual(), "modified equipment has individual slots");
        check(!new StackKey(pristine).equals(new StackKey(used)), "modified gear never aliases a plain item");
        UUID owner = UUID.randomUUID();
        String personal = BackpackStorage.fileId(BackpackId.personal(owner));
        String shared = BackpackStorage.fileId(BackpackId.shared(owner));
        var storage = new DimensionDataStorage(directory.toFile(), DataFixers.getDataFixer(), registries);

        BigInteger amount = new BigInteger("10000000000000000000");
        var entry = new CompoundTag();
        entry.putString("scope", "player/" + owner);
        entry.put("stack", stone.stack(1).save(registries));
        entry.putString("count", amount.toString());
        var unresolved = entry.copy();
        unresolved.putString("count", "invalid");
        UUID secondOwner = UUID.randomUUID();
        var anotherPlayer = entry.copy();
        anotherPlayer.putString("scope", "player/" + secondOwner);
        anotherPlayer.putString("count", "11");

        var entries = new ListTag();
        entries.add(entry);
        entries.add(unresolved);
        entries.add(anotherPlayer);
        var payload = new CompoundTag();
        payload.put("entries", entries);
        var legacy = new CompoundTag();
        legacy.put("data", payload);
        legacy.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        Path legacyPath = directory.resolve("creative_backpack.dat");
        NbtIo.writeCompressed(legacy, legacyPath);
        byte[] legacyBytes = Files.readAllBytes(legacyPath);

        var migrated = BackpackStorage.fromLegacy(storage, owner, registries);
        check(migrated != null && migrated.isDirty(), "legacy import is marked dirty");
        check(migrated.ledger().count(stone).equals(amount), "only the requested owner migrates");
        check(BackpackStorage.fromLegacy(storage, secondOwner, registries).ledger().count(stone).intValueExact() == 11,
            "other players can migrate later");
        check(!migrated.autoPickup(), "old worlds opt out by default");
        migrated.autoPickup(true);
        storage.set(personal, migrated);
        var separate = new BackpackStorage();
        separate.ledger().deposit(stone, BigInteger.valueOf(7));
        separate.setDirty();
        storage.set(shared, separate);
        storage.save();

        var restarted = new DimensionDataStorage(directory.toFile(), DataFixers.getDataFixer(), registries);
        var shard = restarted.get(FACTORY, personal);
        check(shard != null && shard.ledger().count(stone).equals(amount), "exact count survives restart");
        check(shard.autoPickup(), "player auto-pickup preference survives restart");
        check(restarted.get(FACTORY, shared).ledger().count(stone).intValueExact() == 7, "personal and shared IDs are separate");
        check(shard.save(new CompoundTag(), registries).getList("entries", Tag.TAG_COMPOUND).size() == 2,
            "unreadable entry survives");
        Path sharedPath = directory.resolve(shared + ".dat");
        byte[] sharedBytes = Files.readAllBytes(sharedPath);
        shard.ledger().pickUp(stone, 64, true, n -> n);
        shard.setDirty();
        restarted.save();
        check(Arrays.equals(legacyBytes, Files.readAllBytes(legacyPath)), "legacy backup is unmodified");
        check(Arrays.equals(sharedBytes, Files.readAllBytes(sharedPath)), "untouched shard is unmodified");

        var again = new DimensionDataStorage(directory.toFile(), DataFixers.getDataFixer(), registries);
        check(again.get(FACTORY, personal).ledger().count(stone).equals(amount.subtract(BigInteger.ONE)),
            "second restart reads updated shard rather than re-importing legacy");
        Path config = directory.resolve("config");
        Files.createDirectory(config);
        Path rules = config.resolve("creative_backpack-server.properties");
        Files.writeString(rules, "autoPickup=managed\n");
        BackpackPolicy.load(config);
        check(!BackpackPolicy.allowsAutoPickup(null), "managed auto-pickup is denied without a provider");
        BackpackPolicy.registerAutoProvider(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("test", "upgrade"), player -> true);
        check(BackpackPolicy.allowsAutoPickup(null), "managed auto-pickup accepts the registered upgrade");
        Files.writeString(rules, "autoPickup=off\n");
        BackpackPolicy.load(config);
        check(!BackpackPolicy.allowsAutoPickup(null), "pack off overrides an upgrade");
        var available = new net.minecraft.world.entity.player.StackedContents();
        available.accountStack(new ItemStack(Items.STICK));
        var ingredients = net.minecraft.core.NonNullList.of(net.minecraft.world.item.crafting.Ingredient.EMPTY,
            net.minecraft.world.item.crafting.Ingredient.of(Items.STICK), net.minecraft.world.item.crafting.Ingredient.of(Items.STONE));
        var recipe = new net.minecraft.world.item.crafting.ShapelessRecipe("", net.minecraft.world.item.crafting.CraftingBookCategory.MISC,
            new ItemStack(Items.STONE_SHOVEL), ingredients);
        check(!available.canCraft(recipe, null), "inventory alone does not meet the recipe");
        var budgetBag = new BackpackStorage();
        budgetBag.ledger().deposit(stone, BigInteger.TEN.pow(20));
        var usedItem = new StackKey(used);
        budgetBag.ledger().deposit(usedItem, BigInteger.ONE);
        var budget = BackpackRecipes.materialBudget(budgetBag.ledger());
        check(budget.size() == 1 && budget.values().iterator().next() == 576,
            "recipe budget saturates large stock and excludes modified items");
        BackpackRecipes.addBudget(available, budget);
        check(available.canCraft(recipe, null), "the same vanilla recipe matcher now sees backpack material");
        check(!available.canCraft(recipe, null, 2), "shared ingredient availability is not overstated");
        check(budgetBag.ledger().count(stone).equals(BigInteger.TEN.pow(20)), "preview never debits the bag");
        Files.writeString(rules, "allowRecipeBook=false\n");
        BackpackPolicy.load(config);
        check(!BackpackPolicy.allowsRecipeBook(), "pack owner can disable recipe integration");
        System.out.println("BackpackStorage: legacy isolation, exact counts, dirty writes and restart checks passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
