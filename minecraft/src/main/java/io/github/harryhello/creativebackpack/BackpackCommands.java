package io.github.harryhello.creativebackpack;

import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import io.github.harryhello.creativebackpack.api.BackpackAccess;
import io.github.harryhello.creativebackpack.api.BackpackId;
import io.github.harryhello.creativebackpack.api.BackpackView;
import io.github.harryhello.creativebackpack.api.BackpackView.Permission;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class BackpackCommands {
    private static final DynamicCommandExceptionType ERROR =
        new DynamicCommandExceptionType(message -> Component.literal(String.valueOf(message)));
    private static final int PAGE_SIZE = 12;
    private static final String NAMESPACE = "creative_backpack:";
    private static final List<String> COMMAND_NAMES = List.of("list", "create", "inspect", "count", "add", "remove", "set",
        "rename", "clearname", "delete", "restore", "grant", "revoke", "permissions", "view");

    private BackpackCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext build) {
        var root = literal("creativebackpack");
        root.then(literal("list").executes(c -> list(c, 1))
            .then(argument("page", IntegerArgumentType.integer(1)).executes(c -> list(c, IntegerArgumentType.getInteger(c, "page")))));
        root.then(literal("create").executes(c -> create(c, ""))
            .then(argument("name", StringArgumentType.greedyString()).executes(c -> create(c, StringArgumentType.getString(c, "name")))));
        root.then(literal("inspect").then(argument("bag", StringArgumentType.word()).executes(c -> inspect(c, 1))
            .then(argument("page", IntegerArgumentType.integer(1)).executes(c -> inspect(c, IntegerArgumentType.getInteger(c, "page"))))));
        root.then(literal("count").then(argument("bag", StringArgumentType.word())
            .then(argument("item", ItemArgument.item(build)).executes(BackpackCommands::count))));
        for (String op : List.of("add", "remove", "set")) {
            root.then(literal(op).then(argument("bag", StringArgumentType.word())
                .then(argument("item", ItemArgument.item(build))
                    .then(argument("amount", StringArgumentType.word()).executes(c -> change(c, op))))));
        }
        root.then(literal("rename").then(argument("bag", StringArgumentType.word())
            .then(argument("name", StringArgumentType.greedyString()).executes(c -> rename(c, StringArgumentType.getString(c, "name"))))));
        root.then(literal("clearname").then(argument("bag", StringArgumentType.word()).executes(c -> rename(c, ""))));
        root.then(literal("delete").then(argument("bag", StringArgumentType.word())
            .then(literal("confirm").executes(c -> archive(c, true)))));
        root.then(literal("restore").then(argument("bag", StringArgumentType.word()).executes(c -> archive(c, false))));
        var grant = argument("player", GameProfileArgument.gameProfile());
        for (String mode : List.of("read", "insert", "extract", "both")) {
            grant.then(literal(mode).executes(c -> permission(c,
                new Permission(true, mode.equals("extract") || mode.equals("both"), mode.equals("insert") || mode.equals("both")))));
        }
        root.then(literal("grant").then(argument("bag", StringArgumentType.word()).then(grant)));
        root.then(literal("revoke").then(argument("bag", StringArgumentType.word())
            .then(argument("player", GameProfileArgument.gameProfile()).executes(c -> permission(c, Permission.HIDDEN)))));
        root.then(literal("permissions").then(argument("bag", StringArgumentType.word()).executes(c -> permissions(c, 1))
            .then(argument("page", IntegerArgumentType.integer(1)).executes(c -> permissions(c, IntegerArgumentType.getInteger(c, "page"))))));
        root.then(literal("view").then(argument("sources", StringArgumentType.greedyString()).executes(BackpackCommands::view)));
        for (var node : root.build().getChildren())
            dispatcher.register(named(NAMESPACE + node.getName(), node));
    }

    /** Call only for a live server command dispatcher, after loader registration has finished. */
    public static void registerAliases(CommandDispatcher<CommandSourceStack> dispatcher) {
        var tree = dispatcher.getRoot();
        // Presence of our namespaced tree is also a check for non-game dispatchers.
        if (tree.getChild(NAMESPACE + "create") == null) return;
        boolean needsLegacy = tree.getChild("creativebackpack") == null;
        var legacy = literal("creativebackpack").requires(BackpackCommands::admin);
        for (var name : COMMAND_NAMES) {
            var target = tree.getChild(NAMESPACE + name);
            if (target == null) continue;
            if (tree.getChild(name) == null) dispatcher.register(named(name, target));
            if (needsLegacy) legacy.then(named(name, target));
        }
        if (needsLegacy) dispatcher.register(legacy);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> named(String name, CommandNode<CommandSourceStack> target) {
        var command = literal(name).requires(BackpackCommands::admin);
        if (target.getCommand() != null) command.executes(target.getCommand());
        for (var child : target.getChildren()) command.then(child);
        return command;
    }

    private static boolean admin(CommandSourceStack source) {
        return source.hasPermission(net.minecraft.commands.Commands.LEVEL_ADMINS);
    }

    private static MinecraftServer server(CommandContext<CommandSourceStack> c) { return c.getSource().getServer(); }
    private static void tell(CommandContext<CommandSourceStack> c, Component text) {
        c.getSource().sendSuccess(() -> text, false);
    }
    private static void tell(CommandContext<CommandSourceStack> c, String text) { tell(c, Component.literal(text)); }

    private static BackpackId parse(String raw) throws CommandSyntaxException {
        try {
            if (raw.startsWith("player-") || raw.startsWith("player:")) return BackpackId.personal(UUID.fromString(raw.substring(7)));
            return BackpackId.shared(UUID.fromString(raw));
        } catch (IllegalArgumentException ex) {
            throw ERROR.create("Use a shared UUID or player-<uuid>.");
        }
    }
    private static BackpackId id(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        return parse(StringArgumentType.getString(c, "bag"));
    }
    private static String ref(BackpackId id) {
        return (id.kind() == BackpackId.Kind.PERSONAL ? "player-" : "") + id.uuid();
    }
    private static List<BackpackId> addresses(MinecraftServer server) throws CommandSyntaxException {
        try { return BackpackStorage.addresses(server); }
        catch (IOException ex) { throw ERROR.create("Could not list backpack files: " + ex.getMessage()); }
    }
    private static BackpackStorage bag(MinecraftServer server, BackpackId id, boolean includeArchive) throws CommandSyntaxException {
        var data = BackpackStorage.existingRaw(server, id);
        if (data == null && id.kind() == BackpackId.Kind.PERSONAL && addresses(server).contains(id))
            data = BackpackStorage.getRaw(server, id); // An address discovered in a legacy store.
        if (data == null || (!includeArchive && data.deleted())) throw ERROR.create("Backpack not found or archived: " + ref(id));
        return data;
    }
    private static int skip(int page) {
        return (int) Math.min(Integer.MAX_VALUE, ((long) page - 1) * PAGE_SIZE);
    }

    private static int list(CommandContext<CommandSourceStack> c, int page) throws CommandSyntaxException {
        var ids = addresses(server(c));
        tell(c, "Backpacks: " + ids.size() + " (page " + page + ")");
        for (var id : ids.stream().skip(skip(page)).limit(PAGE_SIZE).toList()) {
            var data = BackpackStorage.existingRaw(server(c), id);
            String label = data == null || data.displayName().isEmpty() ? "" : " · " + data.displayName();
            tell(c, ref(id) + label + (data != null && data.deleted() ? " [archived]" : ""));
        }
        return ids.size();
    }

    private static int create(CommandContext<CommandSourceStack> c, String name) {
        var server = server(c);
        var id = BackpackAccess.create(server);
        BackpackAccess.renameShared(server, id, name, () -> true);
        tell(c, "Created backpack " + ref(id));
        return 1;
    }

    private static int inspect(CommandContext<CommandSourceStack> c, int page) throws CommandSyntaxException {
        var id = id(c);
        var data = bag(server(c), id, true);
        var entries = data.ledger().snapshot();
        tell(c, ref(id) + " · " + data.displayName() + " · " + entries.size() + " variants"
            + (data.deleted() ? " [archived]" : "") + " (page " + page + ")");
        entries.entrySet().stream().skip(skip(page)).limit(PAGE_SIZE).forEach(entry ->
            tell(c, Component.literal(entry.getValue() + " × ").append(entry.getKey().stack(1).getDisplayName())));
        return entries.size();
    }

    private static StackKey key(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        return new StackKey(ItemArgument.getItem(c, "item").createItemStack(1, false));
    }
    private static int count(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var id = id(c);
        var current = bag(server(c), id, true).ledger().count(key(c));
        tell(c, ref(id) + ": " + current);
        return 1;
    }
    private static int change(CommandContext<CommandSourceStack> c, String op) throws CommandSyntaxException {
        var raw = StringArgumentType.getString(c, "amount");
        if (!raw.matches("[0-9]{1,128}")) throw ERROR.create("Amount must be a non-negative integer (up to 128 digits).");
        var amount = new BigInteger(raw);
        var server = server(c);
        var id = id(c);
        var data = bag(server, id, false);
        var key = key(c);
        var before = data.ledger().count(key);
        var after = switch (op) {
            case "add" -> before.add(amount);
            case "remove" -> before.subtract(amount);
            default -> amount;
        };
        if (after.signum() < 0) throw ERROR.create("Not enough stock; no items removed.");
        if (!after.equals(before)) {
            data.ledger().applyDeltas(Map.of(key, after.subtract(before)));
            data.setDirty();
            BackpackServer.adminChanged(server, id, data, key);
        }
        tell(c, ref(id) + ": " + before + " → " + after);
        return 1;
    }
    private static int rename(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        var id = id(c);
        var server = server(c);
        var data = bag(server, id, false);
        data.displayName(BackpackView.normalizeName(name));
        BackpackServer.adminChanged(server, id, data, null);
        tell(c, "Name: " + data.displayName());
        return 1;
    }
    private static int archive(CommandContext<CommandSourceStack> c, boolean archive) throws CommandSyntaxException {
        var id = id(c);
        var server = server(c);
        var data = bag(server, id, true);
        data.deleted(archive);
        BackpackServer.adminChanged(server, id, data, null);
        tell(c, (archive ? "Archived " : "Restored ") + ref(id));
        return 1;
    }
    private static int permission(CommandContext<CommandSourceStack> c, Permission permission) throws CommandSyntaxException {
        var id = id(c);
        if (id.kind() == BackpackId.Kind.PERSONAL) throw ERROR.create("Personal bags are restricted to their owner.");
        var server = server(c);
        var data = bag(server, id, false);
        var players = GameProfileArgument.getGameProfiles(c, "player");
        for (var player : players) data.permission(player.getId(), permission);
        BackpackServer.adminChanged(server, id, data, null);
        tell(c, "Updated ACL for " + players.size() + " player(s) on " + ref(id));
        return players.size();
    }
    private static int permissions(CommandContext<CommandSourceStack> c, int page) throws CommandSyntaxException {
        var id = id(c);
        if (id.kind() == BackpackId.Kind.PERSONAL) {
            tell(c, "Owner only: " + id.uuid());
            return 1;
        }
        var acl = bag(server(c), id, true).permissions();
        tell(c, "Explicit grants: " + acl.size() + " (page " + page + ")");
        acl.entrySet().stream().sorted(Map.Entry.comparingByKey()).skip(skip(page)).limit(PAGE_SIZE).forEach(entry -> {
            var p = entry.getValue();
            tell(c, entry.getKey() + " · read" + (p.insert() ? " + insert" : "") + (p.extract() ? " + extract" : ""));
        });
        return acl.size();
    }

    private static int view(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var player = c.getSource().getPlayerOrException();
        var args = StringArgumentType.getString(c, "sources").strip().split("\\s+");
        if (args.length == 0 || args.length > BackpackView.MAX_SOURCES)
            throw ERROR.create("List up to " + BackpackView.MAX_SOURCES + " sources.");
        var sources = new ArrayList<BackpackView.Source>();
        for (String arg : args) {
            var id = arg.equals("personal") ? BackpackId.personal(player.getUUID()) : parse(arg);
            sources.add(new BackpackView.Source(id, null, viewer -> BackpackAccess.storedPermission(viewer, id)));
        }
        var view = new BackpackView(sources, sources.getFirst().id());
        if (!BackpackAccess.openView(player, view, viewer -> viewer.hasPermissions(net.minecraft.commands.Commands.LEVEL_ADMINS)))
            throw ERROR.create("No visible source, or the current screen cannot open a view.");
        return 1;
    }
}
