package io.github.harryhello.creativebackpack.fabric;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/** Local preferences only. Admin commands stay in the server dispatcher. */
final class FabricBackpackClientRules {
    private static final String ROOT = "creativebackpack";
    private static final String READ_LITEMATICA = "enable_litematica_read_backpack";

    private FabricBackpackClientRules() {}

    static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            literal(ROOT).executes(ctx -> status(ctx.getSource()))
                // Fabric turns this particular result into server fallthrough. Literal local rules win
                // over the greedy argument, so their errors and settings always stay client-side.
                .then(argument("server_arguments", StringArgumentType.greedyString())
                    .executes(ctx -> { throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand().create(); }))
                .then(literal(READ_LITEMATICA).executes(ctx -> status(ctx.getSource()))
                    .then(literal("set").then(argument("value", BoolArgumentType.bool())
                        .executes(ctx -> set(ctx.getSource(), BoolArgumentType.getBool(ctx, "value"))))))));
    }

    private static int status(FabricClientCommandSource source) {
        boolean enabled = FabricLitematicaCompat.enabled();
        source.sendFeedback(Component.literal(READ_LITEMATICA + " = " + enabled)
            .withStyle(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,
                "/" + ROOT + " " + READ_LITEMATICA + " set " + !enabled))));
        source.sendFeedback(description());
        return 1;
    }

    static Component description() {
        return Component.translatable(FabricLitematicaCompat.enabled()
            ? "creative_backpack.compat.litematica.on" : "creative_backpack.compat.litematica.off");
    }

    private static int set(FabricClientCommandSource source, boolean value) {
        boolean saved = FabricLitematicaCompat.setEnabled(value);
        status(source);
        if (!saved) source.sendError(Component.translatable("creative_backpack.compat.litematica.unsaved"));
        return saved ? 1 : 0;
    }
}
