package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import io.github.harryhello.creativebackpack.api.BackpackId;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;

final class CompositeItemsStorageTest {
    private record Sample(String description, ItemStack stack, boolean individual) {}
    private static final BigInteger TWO = BigInteger.TWO;

    static void verify(Path directory) throws Exception {
        // The same vanilla dynamic types (including real enchantment and pattern registry keys)
        // are required by the ItemStack codec used for reopened inventories.
        var registries = VanillaRegistries.createLookup();
        IndependentDisplayGroupsTest.verify(registries);
        var enchantments = registries.lookupOrThrow(Registries.ENCHANTMENT);
        var patterns = registries.lookupOrThrow(Registries.BANNER_PATTERN);
        check(!FeatureFlags.DEFAULT_FLAGS.contains(FeatureFlags.BUNDLE)
            && FeatureFlags.REGISTRY.subset(FeatureFlags.VANILLA, FeatureFlags.BUNDLE).contains(FeatureFlags.BUNDLE)
            && Items.BUNDLE.isEnabled(FeatureFlags.DEFAULT_FLAGS),
            "the optional 1.21.1 creative/recipe experiment does not remove the actual bundle item from storage");

        var pristine = new ItemStack(Items.DIAMOND_PICKAXE);
        var relic = pristine.copy();
        relic.setDamageValue(17);
        relic.set(DataComponents.CUSTOM_NAME, Component.literal("Nested named drill"));
        var filled = boxed(5, relic);
        var differentCount = boxed(8, relic);
        var differentItemPatch = boxed(5, pristine);
        var redBanner = new ItemStack(Items.RED_BANNER);
        var patterned = redBanner.copy();
        patterned.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers.Builder()
            .add(patterns.getOrThrow(BannerPatterns.STRIPE_TOP), DyeColor.WHITE)
            .add(patterns.getOrThrow(BannerPatterns.CROSS), DyeColor.BLACK).build());
        var reversed = redBanner.copy();
        reversed.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers.Builder()
            .add(patterns.getOrThrow(BannerPatterns.CROSS), DyeColor.BLACK)
            .add(patterns.getOrThrow(BannerPatterns.STRIPE_TOP), DyeColor.WHITE).build());

        var oneEnchant = new ItemStack(Items.ENCHANTED_BOOK);
        var levels = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        levels.set(enchantments.getOrThrow(Enchantments.SHARPNESS), 3);
        oneEnchant.set(DataComponents.STORED_ENCHANTMENTS, levels.toImmutable());
        var twoEnchants = oneEnchant.copy();
        var extra = new ItemEnchantments.Mutable(oneEnchant.get(DataComponents.STORED_ENCHANTMENTS));
        extra.set(enchantments.getOrThrow(Enchantments.UNBREAKING), 2);
        twoEnchants.set(DataComponents.STORED_ENCHANTMENTS, extra.toImmutable());
        var higherLevel = new ItemStack(Items.ENCHANTED_BOOK);
        var higher = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        higher.set(enchantments.getOrThrow(Enchantments.SHARPNESS), 4);
        higherLevel.set(DataComponents.STORED_ENCHANTMENTS, higher.toImmutable());
        var filledBundle = new ItemStack(Items.BUNDLE);
        filledBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStack(Items.BREAD, 5), patterned.copy())));
        var otherBundle = new ItemStack(Items.BUNDLE);
        otherBundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStack(Items.BREAD, 5), reversed.copy())));

        var samples = List.of(
            new Sample("empty green shulker", new ItemStack(Items.GREEN_SHULKER_BOX), false),
            new Sample("empty red shulker", new ItemStack(Items.RED_SHULKER_BOX), false),
            new Sample("filled green shulker", filled, true),
            new Sample("shulker differing by nested count", differentCount, true),
            new Sample("shulker differing by nested components", differentItemPatch, true),
            new Sample("empty bundle", new ItemStack(Items.BUNDLE), false),
            new Sample("filled bundle", filledBundle, true),
            new Sample("bundle differing by nested banner order", otherBundle, true),
            new Sample("plain red banner", redBanner, false),
            new Sample("patterned red banner", patterned, true),
            new Sample("red banner with reversed pattern layers", reversed, true),
            new Sample("single enchantment", oneEnchant, true),
            new Sample("two enchantments", twoEnchants, true),
            new Sample("single enchantment at another level", higherLevel, true)
        );

        var expected = new LinkedHashMap<StackKey, Sample>();
        for (var sample : samples) {
            var key = new StackKey(sample.stack());
            check(key.individual() == sample.individual(), sample.description() + " correct stock category");
            check(expected.put(key, sample) == null, sample.description() + " remains a distinct stock variant");
        }
        var file = directory.resolve("composite-items.sqlite3");
        var bagId = BackpackId.personal(UUID.randomUUID());
        try (var storage = new SqliteBackpackStore(file, registries)) {
            var bag = storage.get(bagId, true);
            for (var sample : samples) {
                bag.deposit(new StackKey(sample.stack()), BigInteger.ONE);
                // Only completely identical copies may share a row in storage.
                bag.deposit(new StackKey(sample.stack().copy()), BigInteger.ONE);
            }
            storage.flush(true);
        }

        try (var conn = BackpackSqliteDriver.connect(file); var statement = conn.createStatement()) {
            for (var individual : List.of(false, true)) {
                var name = individual ? "independent_stock" : "ordinary_stock";
                try (var rows = statement.executeQuery("SELECT count(*) FROM " + name)) {
                    check(rows.next() && rows.getInt(1) == samples.stream().filter(s -> s.individual() == individual).count(),
                        name + " holds exactly one SQL row per complete item variant");
                }
            }
        }

        try (var storage = new SqliteBackpackStore(file, registries)) {
            var bag = storage.get(bagId, false);
            for (var entry : expected.entrySet())
                check(bag.count(entry.getKey()).equals(TWO), entry.getValue().description() + " exact reopened count");
            var verified = 0;
            ItemStack storedBox = null;
            for (var entry : bag.independentEntries()) {
                var sample = expected.get(entry.getKey());
                check(sample != null && sample.individual(), "decoded item matches an exact independent identity");
                check(ItemStack.matches(entry.getKey().stack(1), sample.stack()) && entry.getValue().equals(TWO),
                    sample.description() + " exact reopened stack, including nested content");
                if (sample.stack() == filled) storedBox = entry.getKey().stack(1);
                verified++;
            }
            check(verified == samples.stream().filter(Sample::individual).count(), "all modified variants are decodable");
            check(!bag.independentLoaded(), "round-trip enumeration needn't fill the writable cache");
            check(storedBox != null && ItemStack.matches(storedBox, filled), "stored shulker preserves its contents");
            var slots = NonNullList.withSize(27, ItemStack.EMPTY);
            storedBox.get(DataComponents.CONTAINER).copyInto(slots);
            check(ItemStack.matches(slots.get(0), new ItemStack(Items.STONE, 5)) && slots.get(1).isEmpty()
                && ItemStack.matches(slots.get(2), relic), "nested counts, empty gaps, name and durability survive");
        }
        System.out.println("CompositeItemsStorage: 14 exact variants, nested quantities, bundle flags, banner layer order and enchanted books passed");
    }

    private static ItemStack boxed(int count, ItemStack nested) {
        var result = new ItemStack(Items.GREEN_SHULKER_BOX);
        result.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
            List.of(new ItemStack(Items.STONE, count), ItemStack.EMPTY, nested.copy())));
        return result;
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
