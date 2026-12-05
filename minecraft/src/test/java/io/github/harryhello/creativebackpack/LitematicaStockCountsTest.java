package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import net.minecraft.server.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class LitematicaStockCountsTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        verify();
    }

    static void verify() {
        var bag = new BackpackStorage();
        bag.deposit(new StackKey(new ItemStack(Items.STONE)), BigInteger.TEN.pow(40));
        var modifiedTool = new ItemStack(Items.DIAMOND_PICKAXE);
        modifiedTool.setDamageValue(32);
        bag.deposit(new StackKey(modifiedTool), BigInteger.valueOf(32));
        bag.deposit(new StackKey(new ItemStack(Items.IRON_INGOT)), BigInteger.valueOf(17));
        String result = LitematicaStockCounts.counts(bag,
            "minecraft:stone\nminecraft:stone\nminecraft:diamond_pickaxe\nminecraft:iron_ingot\ninvalid\nnope:missing");
        if (!result.equals("minecraft:stone=2147483647\nminecraft:iron_ingot=17\n"))
            throw new AssertionError("Only requested ordinary identities should appear: " + result);
        if (!bag.ledger().count(new StackKey(new ItemStack(Items.STONE))).equals(BigInteger.TEN.pow(40)))
            throw new AssertionError("Availability query must not withdraw stock");
        if (!LitematicaStockCounts.counts(bag, "minecraft:coal").isEmpty())
            throw new AssertionError("Availability must not expose unrequested bag entries");
        System.out.println("Litematica counts: requested-only, ordinary-only, saturated, and nonmutating");
    }
}
