package io.github.harryhello.creativebackpack;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import io.github.harryhello.creativebackpack.api.BackpackId;
import io.github.harryhello.creativebackpack.core.BackpackInventory;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

/** One database per world. Server thread owns live ledgers; writer sees immutable change batches only. */
public final class SqliteBackpackStore implements AutoCloseable {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<MinecraftServer, SqliteBackpackStore> WORLDS = java.util.Collections.synchronizedMap(new WeakHashMap<>());
    private static final String DATABASE = "creative_backpack.sqlite3";
    private static final int SCHEMA = 1;
    private static final String ORDINARY = "ordinary_stock", INDEPENDENT = "independent_stock";
    private final Path file;
    private final HolderLookup.Provider registries;
    private final Connection reader;
    private final ExecutorService writerThread = Executors.newSingleThreadExecutor(r -> {
        var t = new Thread(r, "Creative Backpack SQLite writer");
        t.setDaemon(true);
        return t;
    });
    private final Map<BackpackId, BackpackStorage> loaded = new LinkedHashMap<>();
    private Connection writer;
    private Pending pending;
    private boolean closed;

    private record Row(String itemId, byte[] variant, String quantity) {}
    private record Write(String bagId, byte[] metadata, List<Row> stock) {}
    private record Ack(BackpackStorage bag, long metadataRevision, Map<StackKey, Long> rows) {}
    private record Pending(List<Ack> acknowledgments, CompletableFuture<Void> result) {}

    static SqliteBackpackStore of(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Call on the logical server thread");
        return WORLDS.computeIfAbsent(server, current -> new SqliteBackpackStore(
            current.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATABASE), current.registryAccess()));
    }

    public static void tick(MinecraftServer server) {
        var world = find(server);
        if (world != null && server.getTickCount() % 20 == 0) world.flush(false);
    }
    public static void save(MinecraftServer server, boolean blocking) {
        var world = find(server);
        if (world != null) world.flush(blocking);
    }
    public static void close(MinecraftServer server) {
        var world = find(server);
        if (world != null) {
            try { world.close(); }
            finally { WORLDS.remove(server); }
        }
    }

    private static SqliteBackpackStore find(MinecraftServer server) { return WORLDS.get(server); }

    SqliteBackpackStore(Path file, HolderLookup.Provider registries) {
        this.file = file;
        this.registries = registries;
        Connection connection = null;
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            connection = connect();
            initialize(connection);
            reader = connection;
        } catch (IOException | SQLException ex) {
            if (connection != null) try { connection.close(); } catch (SQLException close) { ex.addSuppressed(close); }
            writerThread.shutdown();
            throw failure("open", ex);
        }
    }

    private Connection connect() throws SQLException {
        var c = BackpackSqliteDriver.connect(file);
        try (var st = c.createStatement()) {
            st.execute("PRAGMA busy_timeout=2000");
            st.execute("PRAGMA foreign_keys=ON");
            st.execute("PRAGMA synchronous=FULL");
            return c;
        } catch (SQLException ex) {
            try { c.close(); } catch (SQLException close) { ex.addSuppressed(close); }
            throw ex;
        }
    }

    private static void initialize(Connection c) throws SQLException {
        try (var st = c.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            int schema;
            try (var versions = st.executeQuery("PRAGMA user_version")) {
                if (!versions.next()) throw new SQLException("Missing SQLite schema version");
                schema = versions.getInt(1);
            }
            if (schema == SCHEMA) return;
            if (schema != 0) throw new SQLException("Unsupported Creative Backpack schema " + schema);
            c.setAutoCommit(false);
            try {
                st.execute("CREATE TABLE IF NOT EXISTS bags (id TEXT PRIMARY KEY NOT NULL, metadata BLOB NOT NULL)");
                st.execute("CREATE TABLE IF NOT EXISTS ordinary_stock (bag TEXT NOT NULL REFERENCES bags(id), "
                    + "item TEXT NOT NULL, quantity TEXT NOT NULL, PRIMARY KEY(bag,item)) WITHOUT ROWID");
                st.execute("CREATE TABLE IF NOT EXISTS independent_stock (bag TEXT NOT NULL REFERENCES bags(id), "
                    + "item BLOB NOT NULL, quantity TEXT NOT NULL, PRIMARY KEY(bag,item))");
                st.execute("CREATE INDEX IF NOT EXISTS independent_stock_bag ON independent_stock(bag)");
                st.execute("PRAGMA user_version=" + SCHEMA);
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally { c.setAutoCommit(true); }
        }
    }

    private static String address(BackpackId id) {
        return (id.kind() == BackpackId.Kind.PERSONAL ? "player:" : "shared:") + id.uuid();
    }
    private static BackpackId parseAddress(String id) {
        var uuid = UUID.fromString(id.substring(id.indexOf(':') + 1));
        return id.startsWith("player:") ? BackpackId.personal(uuid) : BackpackId.shared(uuid);
    }

    BackpackStorage get(BackpackId id, boolean createPersonal) {
        var data = loaded.get(id);
        if (data != null) return data;
        String key = address(id);
        try (var stmt = reader.prepareStatement("SELECT metadata FROM bags WHERE id=?")) {
            stmt.setString(1, key);
            try (var result = stmt.executeQuery()) {
                if (result.next()) {
                    data = new BackpackStorage(BackpackSqliteNbt.decode(result.getBytes(1)),
                        ledger -> readStock(key, true, ledger));
                    data.linkIndependentTable(() -> independentPages(key), stockKey -> independentCount(key, stockKey));
                }
            }
            if (data != null) data.loadOrdinary(ledger -> readStock(key, false, ledger));
            else if (createPersonal && id.kind() == BackpackId.Kind.PERSONAL) data = new BackpackStorage();
            if (data != null) loaded.put(id, data);
            return data;
        } catch (SQLException | IOException ex) {
            throw failure("load bag " + key, ex);
        }
    }

    BackpackId createShared() {
        BackpackId id;
        do id = BackpackId.shared(UUID.randomUUID()); while (get(id, false) != null);
        var bag = new BackpackStorage();
        var data = new Write(address(id), BackpackSqliteNbt.encode(bag.metadata()), List.of());
        try {
            // The UUID can be bound to an upper-layer block immediately, so it must already exist on disk.
            write(reader, List.of(data));
        } catch (SQLException ex) {
            throw failure("create shared bag", ex);
        }
        bag.acknowledge(bag.metadataRevision(), Map.of());
        loaded.put(id, bag);
        return id;
    }

    List<BackpackId> addresses() {
        var result = new java.util.HashSet<>(loaded.keySet());
        try (var stmt = reader.createStatement(); var ids = stmt.executeQuery("SELECT id FROM bags")) {
            while (ids.next()) result.add(parseAddress(ids.getString(1)));
        } catch (SQLException ex) {
            throw failure("list bags", ex);
        }
        return result.stream().sorted(Comparator.comparing(BackpackId::kind).thenComparing(BackpackId::uuid)).toList();
    }

    private byte[] identity(StackKey key) {
        return BackpackSqliteNbt.encode((CompoundTag) key.stack(1).save(registries));
    }

    private BigInteger independentCount(String bag, StackKey key) {
        try (var query = reader.prepareStatement("SELECT quantity FROM independent_stock WHERE bag=? AND item=?")) {
            query.setString(1, bag);
            query.setBytes(2, identity(key));
            try (var result = query.executeQuery()) {
                return result.next() ? new BigInteger(result.getString(1)).max(BigInteger.ZERO) : BigInteger.ZERO;
            }
        } catch (SQLException ex) {
            throw failure("read independent count for " + bag, ex);
        }
    }

    private Iterable<Map.Entry<StackKey, BigInteger>> independentPages(String bag) {
        return () -> new java.util.Iterator<>() {
            private java.util.Iterator<Map.Entry<StackKey, BigInteger>> part = List.<Map.Entry<StackKey, BigInteger>>of().iterator();
            private long after;
            private boolean finished;
            @Override public boolean hasNext() {
                while (!part.hasNext() && !finished) {
                    var rows = new ArrayList<Map.Entry<StackKey, BigInteger>>();
                    int fetched = 0;
                    try (var query = reader.prepareStatement("SELECT rowid,item,quantity FROM independent_stock "
                            + "WHERE bag=? AND rowid>? ORDER BY rowid LIMIT 32")) {
                        query.setString(1, bag);
                        query.setLong(2, after);
                        try (var result = query.executeQuery()) {
                            while (result.next()) {
                                after = result.getLong(1);
                                fetched++;
                                var item = decodeVariant(bag, result.getBytes(2));
                                if (!item.isEmpty()) {
                                    try {
                                        var n = new BigInteger(result.getString(3));
                                        if (n.signum() > 0) rows.add(Map.entry(new StackKey(item), n));
                                    } catch (NumberFormatException ex) {
                                        LOGGER.warn("Unreadable independent quantity in {}, leaving its row untouched", bag);
                                    }
                                }
                            }
                        }
                    } catch (SQLException ex) {
                        throw failure("page independent stock for " + bag, ex);
                    }
                    finished = fetched < 32;
                    part = rows.iterator();
                }
                return part.hasNext();
            }
            @Override public Map.Entry<StackKey, BigInteger> next() {
                if (!hasNext()) throw new java.util.NoSuchElementException();
                return part.next();
            }
        };
    }

    private ItemStack decodeVariant(String bag, byte[] bytes) {
        try {
            return ItemStack.parse(registries, BackpackSqliteNbt.decode(bytes)).orElse(ItemStack.EMPTY);
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("Unreadable item in {}, leaving its row untouched", bag);
            return ItemStack.EMPTY;
        }
    }

    private void readStock(String key, boolean independent, BackpackInventory<StackKey> target) {
        var rows = new LinkedHashMap<StackKey, BigInteger>();
        try (var stmt = reader.prepareStatement("SELECT item, quantity FROM " + (independent ? INDEPENDENT : ORDINARY)
                + " WHERE bag=? ORDER BY " + (independent ? "rowid" : "item"))) {
            stmt.setString(1, key);
            try (var result = stmt.executeQuery()) {
                while (result.next()) {
                    ItemStack item;
                    if (independent) {
                        item = decodeVariant(key, result.getBytes(1));
                    } else {
                        var itemId = ResourceLocation.tryParse(result.getString(1));
                        var value = itemId == null ? null : BuiltInRegistries.ITEM.getOptional(itemId).orElse(null);
                        item = value == null ? ItemStack.EMPTY : new ItemStack(value);
                    }
                    if (item.isEmpty()) continue; // A temporarily missing mod does not delete its stored row.
                    try {
                        var n = new BigInteger(result.getString(2));
                        if (n.signum() > 0) rows.merge(new StackKey(item), n, BigInteger::add);
                    } catch (NumberFormatException ex) {
                        LOGGER.warn("Unreadable quantity in {}, leaving its row untouched", key);
                    }
                }
            }
        } catch (SQLException ex) {
            throw failure("read stock for " + key, ex);
        }
        rows.forEach(target::deposit);
    }

    void flush(boolean blocking) {
        if (closed) return;
        if (pending != null && (blocking || pending.result.isDone())) completePending(blocking);
        if (pending != null) return; // Never queue unbounded snapshots while the disk is busy.
        var writes = new ArrayList<Write>();
        var acks = new ArrayList<Ack>();
        loaded.forEach((id, bag) -> {
            if (!bag.isDirty()) return;
            var keys = bag.changes();
            long revision = bag.metadataRevision();
            byte[] metadata = bag.metadataDirty() ? BackpackSqliteNbt.encode(bag.metadata()) : null;
            var rows = new ArrayList<Row>();
            keys.forEach((key, version) -> {
                var item = key.stack(1);
                String quantity = bag.count(key).toString();
                if (key.individual()) rows.add(new Row(null,
                    identity(key), quantity));
                else rows.add(new Row(BuiltInRegistries.ITEM.getKey(item.getItem()).toString(), null, quantity));
            });
            writes.add(new Write(address(id), metadata, List.copyOf(rows)));
            acks.add(new Ack(bag, revision, keys));
        });
        if (writes.isEmpty()) return;
        var batch = List.copyOf(writes);
        var task = CompletableFuture.runAsync(() -> {
            try {
                if (writer == null || writer.isClosed()) writer = connect();
                write(writer, batch);
            } catch (SQLException ex) {
                if (writer != null) try { writer.close(); } catch (SQLException close) { ex.addSuppressed(close); }
                writer = null;
                throw failure("commit", ex);
            }
        }, writerThread);
        pending = new Pending(List.copyOf(acks), task);
        if (blocking) completePending(true);
    }

    private void completePending(boolean blocking) {
        var batch = pending;
        try {
            batch.result.get();
            batch.acknowledgments.forEach(a -> a.bag.acknowledge(a.metadataRevision, a.rows));
            pending = null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw failure("wait for save", ex);
        } catch (ExecutionException ex) {
            pending = null;
            // No acknowledged change is cleared; newer mutations supersede the failed snapshot.
            if (blocking) throw failure("save world", ex.getCause());
            LOGGER.error("Could not save Creative Backpack; keeping changes for retry", ex.getCause());
        }
    }

    private static void write(Connection c, List<Write> batch) throws SQLException {
        c.setAutoCommit(false);
        try (var metadata = c.prepareStatement("INSERT INTO bags VALUES (?,?) ON CONFLICT(id) DO UPDATE SET metadata=excluded.metadata");
             var plain = c.prepareStatement(upsert(ORDINARY)); var gear = c.prepareStatement(upsert(INDEPENDENT));
             var deletePlain = c.prepareStatement(delete(ORDINARY)); var deleteGear = c.prepareStatement(delete(INDEPENDENT))) {
            for (var bag : batch) if (bag.metadata != null) {
                metadata.setString(1, bag.bagId); metadata.setBytes(2, bag.metadata); metadata.addBatch();
            }
            metadata.executeBatch();
            for (var bag : batch) for (var row : bag.stock) {
                boolean empty = row.quantity.equals("0");
                boolean variant = row.variant != null;
                var stmt = empty ? (variant ? deleteGear : deletePlain) : (variant ? gear : plain);
                stmt.setString(1, bag.bagId);
                if (variant) stmt.setBytes(2, row.variant);
                else stmt.setString(2, row.itemId);
                if (!empty) stmt.setString(3, row.quantity);
                stmt.addBatch();
            }
            plain.executeBatch(); gear.executeBatch();
            deletePlain.executeBatch(); deleteGear.executeBatch();
            c.commit();
        } catch (SQLException | RuntimeException ex) {
            try { c.rollback(); } catch (SQLException rollback) { ex.addSuppressed(rollback); }
            throw ex;
        } finally { c.setAutoCommit(true); }
    }

    private static String upsert(String table) {
        return "INSERT INTO " + table + " VALUES (?,?,?) ON CONFLICT(bag,item) DO UPDATE SET quantity=excluded.quantity";
    }
    private static String delete(String table) { return "DELETE FROM " + table + " WHERE bag=? AND item=?"; }

    @Override public void close() {
        if (closed) return;
        try { flush(true); }
        finally {
            closed = true;
            var closing = CompletableFuture.runAsync(() -> {
                if (writer != null) try { writer.close(); } catch (SQLException ex) { LOGGER.warn("Could not close SQLite writer", ex); }
            }, writerThread);
            writerThread.shutdown();
            closing.join();
            try { reader.close(); } catch (SQLException ex) { LOGGER.warn("Could not close SQLite reader", ex); }
        }
    }

    private static IllegalStateException failure(String action, Throwable cause) {
        return new IllegalStateException("Creative Backpack SQLite: failed to " + action, cause);
    }
}
