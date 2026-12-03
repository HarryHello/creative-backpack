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
        verifyTransfers(directory, registries);
        verifyMultiSource(directory, registries);
        System.out.println("BackpackStorage: legacy isolation, exact counts, dirty writes and restart checks passed");
    }

    private static void verifyTransfers(Path directory, RegistryAccess registries) {
        var bag = new BackpackStorage();
        var stone = new ItemStack(Items.STONE);
        var used = new ItemStack(Items.DIAMOND_PICKAXE);
        used.setDamageValue(5);
        var newPick = new ItemStack(Items.DIAMOND_PICKAXE);
        var stoneKey = new StackKey(stone);
        var usedKey = new StackKey(used);
        var newKey = new StackKey(newPick);
        var changes = new java.util.ArrayList<java.util.Set<StackKey>>();
        var valid = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.function.Supplier<PendingBackpackTransfer> begin = () ->
            new PendingBackpackTransfer(bag, () -> true, valid::get,
                keys -> changes.add(java.util.Set.copyOf(keys)));

        var offered = stone.copyWithCount(70);
        try (var preview = begin.get()) {
            check(preview.insert(offered).getCount() == 6, "oversized offer returns an exact remainder");
            check(offered.getCount() == 70, "insertion never mutates the caller's stack");
            check(preview.getCount(stone).intValueExact() == 64, "preview reads staged stock");
            check(bag.ledger().count(stoneKey).signum() == 0, "live ledger does not expose tentative stock");
            check(preview.extract(stone, 200).getCount() == 64, "output is capped to a legal stack");
            check(preview.extract(stone, 1).isEmpty(), "staged output is not available twice");
            preview.insert(used);
        }
        check(!bag.isDirty() && changes.isEmpty() && bag.ledger().count(usedKey).signum() == 0,
            "aborting neither changes the ledger nor dirties or notifies the bag");

        try (var transfer = begin.get()) {
            check(transfer.insert(stone.copyWithCount(12)).isEmpty(), "accept a normal stack");
            transfer.insert(used);
            transfer.insert(used);
            transfer.insert(newPick);
            check(transfer.commit(), "commit the batch");
        }
        check(bag.isDirty() && changes.getFirst().equals(java.util.Set.of(stoneKey, usedKey, newKey)),
            "mark dirty and notify exactly the changed identities once");

        try (var transfer = begin.get()) {
            var output = transfer.extract(used, 2);
            check(output.getCount() == 1 && output.getDamageValue() == 5,
                "extract one independent item, with its durability intact");
            check(transfer.getCount(newPick).equals(BigInteger.ONE), "does not debit unused gear");
            check(transfer.extract(stone, 20).getCount() == 12, "cap output to actual availability");
            check(transfer.commit(), "commit withdrawal");
        }
        check(!bag.ledger().snapshot().containsKey(stoneKey), "zero balance removes the key");

        try (var stale = begin.get(); var newer = begin.get()) {
            check(stale.extract(used, 1).getCount() == 1, "stage stock still visible to a second transfer");
            stale.insert(stone);
            newer.extract(used, 1);
            check(newer.commit() && !stale.commit(), "stale read cannot overwrite another transfer");
        }
        check(bag.ledger().count(usedKey).signum() == 0 && bag.ledger().count(stoneKey).signum() == 0,
            "conflict aborts the whole batch, not just the conflicted key");
        try (var revoked = begin.get()) {
            revoked.extract(newPick, 1);
            valid.set(false);
            check(!revoked.commit(), "access is revalidated before commit");
        }
        check(bag.ledger().count(newKey).equals(BigInteger.ONE) && changes.size() == 3,
            "revoked and conflicting transfers are never signaled or applied");

        valid.set(true);
        try (var unchanged = begin.get()) {
            unchanged.extract(newPick, 1);
            unchanged.insert(newPick);
            check(unchanged.commit() && changes.size() == 3, "zero net change sends no update");
        }
        Path output = directory.resolve("transfer-test.dat");
        bag.save(output.toFile(), registries);
        var reopened = new DimensionDataStorage(directory.toFile(), DataFixers.getDataFixer(), registries)
            .get(FACTORY, "transfer-test");
        check(reopened != null && reopened.ledger().snapshot().equals(bag.ledger().snapshot()),
            "committed transfers survive reload using the same save format");
        System.out.println("BackpackTransfer: preview, abort, exact extraction, commit, conflict and persistence checks passed");
    }

    private static void verifyMultiSource(Path directory, RegistryAccess registries) {
        var shared = BackpackId.shared(UUID.randomUUID());
        var personal = BackpackId.personal(UUID.randomUUID());
        var readOnly = BackpackId.shared(UUID.randomUUID());
        var world = new BackpackStorage();
        var owner = new BackpackStorage();
        var spectator = new BackpackStorage();
        var stone = new StackKey(new ItemStack(Items.STONE));
        world.ledger().deposit(stone, BigInteger.valueOf(10));
        owner.ledger().deposit(stone, BigInteger.valueOf(30));
        spectator.ledger().deposit(stone, BigInteger.valueOf(90));
        var rw = io.github.harryhello.creativebackpack.api.BackpackView.Permission.READ_WRITE;
        var ro = io.github.harryhello.creativebackpack.api.BackpackView.Permission.READ_ONLY;
        var source = new io.github.harryhello.creativebackpack.api.BackpackView.Source(personal, null, player -> rw);
        var view = new io.github.harryhello.creativebackpack.api.BackpackView(
            java.util.List.of(source, new io.github.harryhello.creativebackpack.api.BackpackView.Source(personal, "duplicate", player -> ro),
                new io.github.harryhello.creativebackpack.api.BackpackView.Source(shared, "Public", player -> rw)), personal);
        check(view.sources().size() == 2 && view.sources().getFirst() == source && view.defaultDeposit().equals(personal),
            "deduplicate sources without replacing their permission or insertion order");
        var visible = java.util.List.of(new MultiBackpackViews.Visible(0, personal, owner, "", rw),
            new MultiBackpackViews.Visible(1, shared, world, "Public", rw),
            new MultiBackpackViews.Visible(2, readOnly, spectator, "Archive", ro));
        check(MultiBackpackViews.aggregate(visible, false).get(stone).intValueExact() == 130,
            "visible but non-extractable stock contributes to the display");
        var plan = MultiBackpackViews.planWithdrawal(visible, stone, 64);
        check(new java.util.ArrayList<>(plan.values()).equals(java.util.List.of(30, 10)),
            "withdraw live available stock in order, ignoring read-only bags");
        plan.forEach((slot, n) -> slot.bag().ledger().applyDeltas(java.util.Map.of(stone, BigInteger.valueOf(-n))));
        check(MultiBackpackViews.planWithdrawal(visible, stone, 64).isEmpty()
            && spectator.ledger().count(stone).intValueExact() == 90, "last stock is not withdrawable twice");
        world.displayName("Shared supplies");
        world.permission(personal.uuid(), ro);
        world.deleted(true);
        world.save(directory.resolve("view-admin-test.dat").toFile(), registries);
        var reopened = new DimensionDataStorage(directory.toFile(), DataFixers.getDataFixer(), registries)
            .get(FACTORY, "view-admin-test");
        check(reopened != null && reopened.deleted() && reopened.displayName().equals("Shared supplies")
            && reopened.permission(personal.uuid()).equals(ro), "archive/name/ACL survive restart");
        check(io.github.harryhello.creativebackpack.api.BackpackView.normalizeName(" 公会\n库存 ").equals("公会 库存"),
            "names cannot insert wire delimiters");
        var dispatcher = new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
        BackpackCommands.register(dispatcher, net.minecraft.commands.CommandBuildContext.simple(registries,
            net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
        var root = dispatcher.getRoot();
        var thirdParty = dispatcher.register(net.minecraft.commands.Commands.literal("list").executes(context -> 77));
        check(root.getChild("creative_backpack:delete").getChild("bag").getChild("confirm").getCommand() != null,
            "namespaced command tree registers, with an explicit archive confirmation");
        check(root.getChild("create") == null, "aliases are delayed until live registration");
        BackpackCommands.registerAliases(dispatcher);
        check(root.getChild("list") == thirdParty && root.getChild("creative_backpack:list") != thirdParty,
            "a short command from another registrar is not overridden");
        check(root.getChild("create").getCommand() == root.getChild("creative_backpack:create").getCommand(),
            "an unclaimed short alias has the same implementation");
        check(root.getChild("creativebackpack").getChild("create").getCommand() == root.getChild("create").getCommand(),
            "the previous grouped syntax still works");
        var basic = new net.minecraft.commands.CommandSourceStack(net.minecraft.commands.CommandSource.NULL,
            net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec2.ZERO, null, 0,
            "test", net.minecraft.network.chat.Component.literal("test"), null, null);
        check(!root.getChild("create").canUse(basic) && !root.getChild("creative_backpack:create").canUse(basic)
            && !root.getChild("creativebackpack").canUse(basic), "aliases keep the operator permission check");
        System.out.println("BackpackView: deduplication, read-only stock, live withdrawal plans, ACL and commands passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
