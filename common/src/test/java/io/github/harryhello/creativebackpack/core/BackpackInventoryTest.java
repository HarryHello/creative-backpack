package io.github.harryhello.creativebackpack.core;

import java.math.BigInteger;

public final class BackpackInventoryTest {
    private static int checks;
    private record Item(String id, String components) {}
    private static final Item STONE = new Item("minecraft:stone", "");
    private static final Item PICK_A = new Item("minecraft:diamond_pickaxe", "damage=3");
    private static final Item PICK_B = new Item("minecraft:diamond_pickaxe", "damage=4");

    public static void main(String[] args) {
        var scopes = new StorageScopes<String, Item>();
        var pack = scopes.inventory("player:1");
        var enormous = BigInteger.TEN.pow(40);
        pack.deposit(STONE, enormous);
        pack.deposit(STONE, BigInteger.ONE);
        check(pack.count(STONE).equals(enormous.add(BigInteger.ONE)), "unbounded count");
        check(pack.withdraw(STONE, 100, 64, offered -> {
            check(offered == 64, "legal stack cap");
            return 14;
        }) == 14, "partially full inventory");
        check(pack.count(STONE).equals(enormous.subtract(BigInteger.valueOf(13))), "only debit accepted items");
        var before = pack.snapshot();
        check(pack.withdraw(STONE, 64, 64, offered -> 0) == 0, "full inventory");
        check(before.equals(pack.snapshot()), "full inventory must preserve stored items");
        pack.deposit(PICK_A, BigInteger.TWO);
        check(pack.count(PICK_B).signum() == 0, "distinct components");
        check(pack.withdraw(PICK_B, 1, 1, offered -> { throw new AssertionError("empty item was offered"); }) == 0, "zero stock");
        check(pack.withdraw(PICK_A, 64, 1, offered -> offered) == 1, "unstackable item");
        check(scopes.inventory("player:1").count(PICK_A).equals(BigInteger.ONE), "same scope");
        check(scopes.inventory("block:1").count(PICK_A).signum() == 0, "separate scope");
        check(pack.withdraw(PICK_A, 1, 1, offered -> offered) == 1, "last item");
        check(!pack.snapshot().containsKey(PICK_A), "zero stock does not create saved entries");
        try { pack.withdraw(STONE, 64, 64, offered -> offered + 1); throw new AssertionError("accepted an invalid receipt"); }
        catch (IllegalStateException expected) { check(before.get(STONE).equals(pack.count(STONE)), "invalid receipt debited stock"); }
        try { pack.deposit(STONE, BigInteger.ZERO); throw new AssertionError("accepted a zero deposit"); }
        catch (IllegalArgumentException expected) { check(before.get(STONE).equals(pack.count(STONE)), "zero deposit mutated stock"); }
        try { pack.withdraw(STONE, -1, 64, n -> n); throw new AssertionError("accepted a negative withdrawal"); }
        catch (IllegalArgumentException expected) { check(before.get(STONE).equals(pack.count(STONE)), "negative withdrawal mutated stock"); }
        var cursorStock = new BackpackInventory<Item>();
        cursorStock.deposit(STONE, enormous);
        check(cursorStock.pickUp(STONE, 64, true, n -> n) == 1, "right-click takes one from a large stock");
        check(cursorStock.count(STONE).equals(enormous.subtract(BigInteger.ONE)), "single pickup debits exactly one");
        check(cursorStock.pickUp(STONE, 64, false, n -> n) == 64, "left-click takes one legal stack");
        cursorStock.deposit(PICK_A, BigInteger.valueOf(5));
        check(cursorStock.pickUp(PICK_A, 16, true, n -> n) == 1, "right-click takes one from a partial stack");
        check(cursorStock.pickUp(PICK_A, 16, false, n -> 0) == 0, "rejected cursor leaves stock untouched");
        check(cursorStock.count(PICK_A).equals(BigInteger.valueOf(4)), "rejected cursor preserves balance");
        check(cursorStock.pickUp(PICK_B, 1, true, n -> n) == 0, "nothing can be picked up at zero stock");
        label("0", "0");
        label("999", "999");
        label("1000", "1k");
        label("1500", "1.5k");
        label("1999", "1.9k");
        label("999999", "999.9k");
        label("1000000", "1M");
        label("1250000", "1.2M");
        label("3200000000", "3.2B");
        label("7250000000000", "7.2T");
        label("1500000000000000", "1.5e15");
        label("10000000000000000000000000000000000000000", "1e40");
        System.out.printf("BackpackInventory: %d checks passed%n", checks);
    }

    private static void label(String count, String expected) {
        check(StockCountLabel.format(new BigInteger(count)).equals(expected), "stock label " + count);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
