package io.github.harryhello.creativebackpack;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public final class BackpackPackets {
    public static final String ID = "creative_backpack";
    public static final int OPEN = 0, DEPOSIT_HOTBAR = 1, PICK_UP = 2, DEPOSIT_CURSOR = 3;
    private BackpackPackets() {}

    public record Action(int kind, int slot, boolean rightClick, ItemStack stack) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "action_v2"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = new StreamCodec<>() {
            @Override public Action decode(RegistryFriendlyByteBuf buf) {
                return new Action(buf.readUnsignedByte(), buf.readVarInt(), buf.readBoolean(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
            }
            @Override public void encode(RegistryFriendlyByteBuf buf, Action action) {
                buf.writeByte(action.kind); buf.writeVarInt(action.slot); buf.writeBoolean(action.rightClick);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, action.stack);
            }
        };
        @Override public Type<Action> type() { return TYPE; }
    }

    /** Empty stack marks the beginning of a new inventory snapshot. */
    public record Stock(ItemStack stack, String count, boolean response) implements CustomPacketPayload {
        public static final Type<Stock> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "stock_v2"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Stock> CODEC = new StreamCodec<>() {
            @Override public Stock decode(RegistryFriendlyByteBuf buf) {
                return new Stock(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readUtf(), buf.readBoolean());
            }
            @Override public void encode(RegistryFriendlyByteBuf buf, Stock stock) {
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stock.stack); buf.writeUtf(stock.count); buf.writeBoolean(stock.response);
            }
        };
        @Override public Type<Stock> type() { return TYPE; }
    }
}
