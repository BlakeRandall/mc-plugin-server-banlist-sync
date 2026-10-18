package dev.example.sync.store;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Backend-neutral shared storage for synchronized entries.
 *
 * <p>
 * Implementations are used from a single dedicated worker thread and may block.
 * They must never be called from the Bukkit main thread. {@link #close()} may
 * be called from any thread.
 *
 * <p>
 * Entries are never physically deleted. Removing an entry publishes a
 * <em>tombstone</em> ({@code active = false}) so that other servers can observe
 * the removal.
 *
 * <p>
 * To add a new database, implement this interface and a
 * {@link StoreProvider}, then register the provider with
 * {@link StoreRegistry#register(StoreProvider)}.
 */
public interface SyncStore extends AutoCloseable {

    /**
     * @return canonical backend name, e.g. {@code mongodb}
     */
    String type();

    /**
     * Creates the collection/table and indexes if missing. Must be idempotent.
     */
    void initialize() throws StoreException;

    /**
     * Cheap round trip proving the database is reachable.
     */
    void ping() throws StoreException;

    /**
     * @return every entry whose {@code active} flag is set
     */
    List<SyncEntry> fetchActive(int batchSize) throws StoreException;

    /**
     * Upserts an entry. Only the supplied {@code fields} are written; other
     * fields of an existing entry are left alone. Atomically sets
     * {@code active}, {@code changedBy}, {@code changeSource},
     * {@code updatedAt} and increments {@code revision} (starting at 1 for a
     * new entry).
     *
     * <p>
     * Publishing a tombstone is {@code publish(key, Map.of(), false, ...)}.
     */
    void publish(
            String key,
            Map<String, Object> fields,
            boolean active,
            String changedBy,
            String changeSource
    ) throws StoreException;

    /**
     * Inserts entries that do not exist yet (as active, revision 1) and leaves
     * existing entries untouched.
     */
    void seedIfAbsent(
            Collection<SyncEntry> entries,
            int batchSize,
            String changedBy,
            String changeSource
    ) throws StoreException;

    @Override
    void close();
}
