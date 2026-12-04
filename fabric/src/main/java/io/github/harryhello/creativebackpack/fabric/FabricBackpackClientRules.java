package io.github.harryhello.creativebackpack.fabric;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.harryhello.creativebackpack.client.BackpackSettingsScreen.LocalToggle;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

import static io.github.harryhello.creativebackpack.fabric.FabricBackpackFetch.Preference.PLACEMENT;
import static io.github.harryhello.creativebackpack.fabric.FabricBackpackFetch.Preference.RESTOCK;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/** Local preferences only. Admin commands stay in the server dispatcher. */
final class FabricBackpackClientRules {
    private static final String ROOT = "creativebackpack";
    private static final String UNSAVED = "creative_backpack.settings.local.unsaved";

    private record Rule(String name, String labelKey, BooleanSupplier get, Predicate<Boolean> save) {
        String labelPrefix() { return "creative_backpack.settings." + labelKey; }
    }

    private FabricBackpackClientRules() {}

    private static List<Rule> rules() {
        var loader = FabricLoader.getInstance();
        var rules = new ArrayList<Rule>();
        if (loader.isModLoaded("litematica")) {
            rules.add(new Rule("enable_litematica_read_backpack", "litematica",
                FabricLitematicaCompat::enabled, FabricLitematicaCompat::setEnabled));
        }
        if (matches("litematica", "0.19.61")) {
            rules.add(new Rule(PLACEMENT.rule, "fetch.placement",
                () -> FabricBackpackFetch.enabled(PLACEMENT), value -> FabricBackpackFetch.setEnabled(PLACEMENT, value)));
        }
        if (matches("tweakeroo", "0.21.61")) {
            rules.add(new Rule(RESTOCK.rule, "fetch.restock",
                () -> FabricBackpackFetch.enabled(RESTOCK), value -> FabricBackpackFetch.setEnabled(RESTOCK, value)));
        }
        return rules;
    }

    private static boolean matches(String id, String version) {
        return FabricLoader.getInstance().getModContainer(id)
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString().equals(version)).orElse(false);
    }

    static List<LocalToggle> controls() {
        return rules().stream().map(rule -> new LocalToggle(
            () -> Component.translatable(rule.labelPrefix() + (rule.get().getAsBoolean() ? ".on" : ".off")),
            () -> rule.save().test(!rule.get().getAsBoolean()),
            Component.translatable(rule.labelPrefix() + ".hint"), Component.translatable(UNSAVED))).toList();
    }

    static void register() {
        var rules = rules();
        if (rules.isEmpty()) return;
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> {
            var root = literal(ROOT).executes(ctx -> {
                rules.forEach(rule -> status(ctx.getSource(), rule));
                return 1;
            });
            // Fabric recognizes this particular result and falls through to server aliases.
            root.then(argument("server_arguments", StringArgumentType.greedyString())
                .executes(ctx -> { throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand().create(); }));
            for (var rule : rules) {
                root.then(literal(rule.name()).executes(ctx -> status(ctx.getSource(), rule))
                    .then(literal("set").then(argument("value", BoolArgumentType.bool())
                        .executes(ctx -> {
                            boolean saved = rule.save().test(BoolArgumentType.getBool(ctx, "value"));
                            status(ctx.getSource(), rule);
                            if (!saved) ctx.getSource().sendError(Component.translatable(UNSAVED));
                            return saved ? 1 : 0;
                        }))));
            }
            dispatcher.register(root);
        });
    }

    private static int status(FabricClientCommandSource source, Rule rule) {
        boolean enabled = rule.get().getAsBoolean();
        source.sendFeedback(Component.literal(rule.name() + " = " + enabled)
            .withStyle(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,
                "/" + ROOT + " " + rule.name() + " set " + !enabled))));
        return 1;
    }
}
