package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;
import io.github.harryhello.creativebackpack.api.BackpackId;
import io.github.harryhello.creativebackpack.api.BackpackView;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;

public final class BackpackStorageTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        IndependentCatalogPagerTest.verify();
        LitematicaStockCountsTest.verify();
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        Path directory = Files.createTempDirectory("creative-backpack-sqlite-test-");
        try {
            verifyDatabase(directory, registries);
            CompositeItemsStorageTest.verify(directory);
            verifyRecipesAndPolicy(directory);
            BackpackRecipePlacementTest.run();
            verifyPagedSql(directory, registries);
            verifyTransfers();
            BackpackGesturesTest.verify();
            BackpackMatchingTransferTest.verify();
            verifyMultiSource(registries);
            BackpackDebtTest.verify();
        } finally {
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void verifyDatabase(Path directory, RegistryAccess registries) throws Exception {
        var owner = BackpackId.personal(UUID.randomUUID());
        var owner2 = BackpackId.personal(UUID.randomUUID());
        var stone = new StackKey(new ItemStack(Items.STONE));
        var pristine = new StackKey(new ItemStack(Items.DIAMOND_PICKAXE));
        var used = new ItemStack(Items.DIAMOND_PICKAXE);
        used.setDamageValue(5);
        used.set(DataComponents.CUSTOM_NAME, Component.literal("First drill"));
        var gear = new StackKey(used);
        var other = used.copy();
        other.setDamageValue(6);
        var gear2 = new StackKey(other);
        check(!pristine.individual() && gear.individual() && !gear.equals(gear2), "use complete item components");
        var amount = BigInteger.TEN.pow(30);
        var db = directory.resolve("creative_backpack.sqlite3");
        var legacy = directory.resolve("creative_backpack.dat");
        Files.writeString(legacy, "not an input to the new storage");
        BackpackId shared;
        try (var storage = new SqliteBackpackStore(db, registries)) {
            check(storage.get(owner, false) == null, "no legacy data is read");
            shared = storage.createShared();
            var bag = storage.get(owner, true);
            var team = storage.get(shared, false);
            bag.deposit(stone, amount);
            bag.deposit(pristine, BigInteger.TWO);
            bag.deposit(gear, BigInteger.TEN);
            bag.deposit(gear2, BigInteger.ONE);
            bag.displayName("Personal stock");
            bag.autoPickup(true);
            bag.recipeInputsEnabled(false);
            team.displayName("Shared tools");
            team.permission(owner.uuid(), BackpackView.Permission.READ_ONLY);
            team.deposit(stone, BigInteger.valueOf(7));
            var second = storage.get(owner2, true);
            second.deposit(stone, BigInteger.ONE);
            storage.flush(false);
            // Mutate while a prior save snapshot is in flight. Its completion cannot erase the new work.
            bag.deposit(stone, BigInteger.TWO);
            bag.applyDeltas(java.util.Map.of(gear2, BigInteger.ONE.negate()));
            team.deleted(true);
            storage.flush(true);
            check(!bag.isDirty() && !team.isDirty() && !second.isDirty(), "all snapshots acknowledged after commit");
            check(storage.addresses().size() == 3, "personal and shared IDs are different and listable");
        }
        check(Files.readString(legacy).equals("not an input to the new storage"), "old files stay untouched");
        try (var connection = BackpackSqliteDriver.connect(db); var stmt = connection.createStatement()) {
            try (var rows = stmt.executeQuery("SELECT count(*) FROM ordinary_stock")) {
                check(rows.next() && rows.getInt(1) == 4, "ordinary storage has separate rows without components");
            }
            try (var rows = stmt.executeQuery("SELECT count(*) FROM independent_stock")) {
                check(rows.next() && rows.getInt(1) == 1, "metadata variants stay separate and zero rows disappear");
            }
        }
        try (var storage = new SqliteBackpackStore(db, registries)) {
            var bag = storage.get(owner, false);
            check(bag != null && bag.count(stone).equals(amount.add(BigInteger.TWO)), "latest exact count survives reopen");
            check(!bag.independentLoaded() && bag.ledger().count(pristine).equals(BigInteger.TWO),
                "ordinary inventory does not load independent items and includes pristine equipment");
            check(bag.autoPickup() && !bag.recipeInputsEnabled() && bag.displayName().equals("Personal stock"),
                "preferences and name persist");
            var team = storage.get(shared, false);
            check(team.deleted() && team.permission(owner.uuid()).equals(BackpackView.Permission.READ_ONLY)
                && team.count(stone).intValueExact() == 7, "archive and ACL retain stock and survive reopening");
            check(bag.count(gear).equals(BigInteger.TEN) && bag.count(gear2).signum() == 0 && !bag.independentLoaded(),
                "independent point lookup uses the exact name and durability without materializing the table");
            var page = bag.independentEntries().iterator();
            check(page.hasNext() && page.next().getKey().equals(gear) && !page.hasNext() && !bag.independentLoaded(),
                "browsing does not materialize the whole independent stock");
            bag.applyDeltas(java.util.Map.of(gear, BigInteger.ONE.negate(), stone, BigInteger.ONE.negate()));
        }
        try (var storage = new SqliteBackpackStore(db, registries)) {
            var bag = storage.get(owner, false);
            check(bag.count(gear).intValueExact() == 9 && bag.count(stone).equals(amount.add(BigInteger.ONE)),
                "final close flushes both tables");
        }
        var first = new CompoundTag();
        first.putInt("Aa", 1); first.putInt("BB", 2);
        var second = new CompoundTag();
        second.putInt("BB", 2); second.putInt("Aa", 1);
        check(java.util.Arrays.equals(BackpackSqliteNbt.encode(first), BackpackSqliteNbt.encode(second)),
            "identical tag values get the same canonical key even with colliding Java hash codes");
        System.out.println("BackpackSQLite: exact counts, both tables, lazy gear, concurrent snapshot revisions, archive and reopen passed");
    }

    private static void verifyRecipesAndPolicy(Path directory) throws Exception {
        var stone = new StackKey(new ItemStack(Items.STONE));
        var used = new ItemStack(Items.DIAMOND_PICKAXE);
        used.setDamageValue(5);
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
        budgetBag.deposit(usedItem, BigInteger.ONE);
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
    }

    private static void verifyPagedSql(Path directory, RegistryAccess registries) {
        var file = directory.resolve("paged.sqlite3");
        BackpackId id;
        try (var storage = new SqliteBackpackStore(file, registries)) {
            id = storage.createShared();
            var bag = storage.get(id, false);
            for (int i = 0; i < 70; i++) {
                var item = new ItemStack(Items.PAPER);
                item.set(DataComponents.CUSTOM_NAME, Component.literal("paper " + i));
                bag.deposit(new StackKey(item), BigInteger.valueOf(i + 1));
            }
        }
        try (var storage = new SqliteBackpackStore(file, registries)) {
            var bag = storage.get(id, false);
            int variants = 0;
            BigInteger quantity = BigInteger.ZERO;
            for (var entry : bag.independentEntries()) {
                variants++;
                quantity = quantity.add(entry.getValue());
            }
            check(variants == 70 && quantity.intValueExact() == 2485 && !bag.independentLoaded(),
                "keyset pagination visits all rows across more than two batches without caching them");
        }
    }

    private static void verifyTransfers() {
        var bag = new BackpackStorage(new CompoundTag(), ledger -> {});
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
            check(bag.count(stoneKey).signum() == 0, "live ledger does not expose tentative stock");
            check(preview.extract(stone, 200).getCount() == 64, "output is capped to a legal stack");
            check(preview.extract(stone, 1).isEmpty(), "staged output is not available twice");
            preview.insert(used);
        }
        check(!bag.isDirty() && changes.isEmpty() && bag.count(usedKey).signum() == 0,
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
        check(bag.count(usedKey).signum() == 0 && bag.count(stoneKey).signum() == 0,
            "conflict aborts the whole batch, not just the conflicted key");
        try (var revoked = begin.get()) {
            revoked.extract(newPick, 1);
            valid.set(false);
            check(!revoked.commit(), "access is revalidated before commit");
        }
        check(bag.count(newKey).equals(BigInteger.ONE) && changes.size() == 3,
            "revoked and conflicting transfers are never signaled or applied");

        valid.set(true);
        try (var unchanged = begin.get()) {
            unchanged.extract(newPick, 1);
            unchanged.insert(newPick);
            check(unchanged.commit() && changes.size() == 3, "zero net change sends no update");
        }
        System.out.println("BackpackTransfer: preview, abort, exact extraction, commit and conflict passed");
    }

    private static void verifyMultiSource(RegistryAccess registries) {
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
