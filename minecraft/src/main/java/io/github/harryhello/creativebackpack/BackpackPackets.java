package io.github.harryhello.creativebackpack;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public final class BackpackPackets {
    public static final String ID = "creative_backpack";
    public static final int MAX_QUERY_CHARS = 2048;
    public static final int OPEN = 0, DEPOSIT_HOTBAR = 1, PICK_UP = 2, DEPOSIT_CURSOR = 3, CLOSE = 4, OPEN_PANEL = 5, STASH_SLOT = 6, INDIVIDUAL_PAGE = 8, GET_AUTO_PICKUP = 9, SET_AUTO_PICKUP = 10, RECIPE_MATERIALS = 11, GET_RECIPE_SETTINGS = 12, SET_RECIPE_SETTINGS = 13, VIEW_POLL = 14, VIEW_SELECT = 15, VIEW_LOOKUP = 16, WORLD_PICK = 17, FILL_SLOT = 18, LITEMATICA_COUNTS = 19, SCROLL_TRANSFER = 20, COMPAT_FETCH = 21, SCROLL_MATCHING = 22;
    public static final int SHOW = 0, STOCK = 1, HIDE = 2, SHOW_PANEL = 3, PAGE_START = 4, PAGE_ITEM = 5, PAGE_END = 6, PAGE_CHANGED = 7, AUTO_PICKUP_STATE = 8, RECIPE_RESET = 9, RECIPE_BATCH = 10, RECIPE_END = 11, RECIPE_STATE = 12, VIEW_SHOW = 13, VIEW_RESET = 14, VIEW_SOURCE = 15, VIEW_END = 16, VIEW_DETAIL = 17, VIEW_ACK = 18, LITEMATICA_COUNTS_REPLY = 19, DEBT_RESET = 20, DEBT_ITEM = 21;
    private BackpackPackets() {}

    static boolean withdraws(Action action) {
        return switch (action.kind()) {
            case PICK_UP, FILL_SLOT -> true;
            case SCROLL_TRANSFER, SCROLL_MATCHING -> !action.rightClick();
            default -> false;
        };
    }

    public record Action(int kind, long session, int menuId, int slot, boolean rightClick, ItemStack stack, String query) implements CustomPacketPayload {
        public Action(int kind, long session, int slot, boolean rightClick, ItemStack stack) {
            this(kind, session, -1, slot, rightClick, stack, "");
        }
        public Action(int kind, long session, int menuId, int slot, boolean rightClick, ItemStack stack) {
            this(kind, session, menuId, slot, rightClick, stack, "");
        }
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "action_v13"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = new StreamCodec<>() {
            @Override public Action decode(RegistryFriendlyByteBuf buf) {
                return new Action(buf.readUnsignedByte(), buf.readVarLong(), buf.readVarInt(), buf.readVarInt(),
                    buf.readBoolean(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readUtf(MAX_QUERY_CHARS));
            }
            @Override public void encode(RegistryFriendlyByteBuf buf, Action action) {
                buf.writeByte(action.kind); buf.writeVarLong(action.session); buf.writeVarInt(action.menuId); buf.writeVarInt(action.slot);
                buf.writeBoolean(action.rightClick); ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, action.stack); buf.writeUtf(action.query, MAX_QUERY_CHARS);
            }
        };
        @Override public Type<Action> type() { return TYPE; }
    }

    public record Stock(int kind, long session, ItemStack stack, String count, boolean response) implements CustomPacketPayload {
        public static final Type<Stock> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "stock_v13"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Stock> CODEC = new StreamCodec<>() {
            @Override public Stock decode(RegistryFriendlyByteBuf buf) {
                return new Stock(buf.readUnsignedByte(), buf.readVarLong(),
                    ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readUtf(), buf.readBoolean());
            }
            @Override public void encode(RegistryFriendlyByteBuf buf, Stock stock) {
                buf.writeByte(stock.kind); buf.writeVarLong(stock.session);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stock.stack);
                buf.writeUtf(stock.count); buf.writeBoolean(stock.response);
            }
        };
        @Override public Type<Stock> type() { return TYPE; }
    }
}
