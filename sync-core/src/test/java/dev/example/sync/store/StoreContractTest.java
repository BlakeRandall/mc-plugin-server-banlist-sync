package dev.example.sync.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link SyncStore} backend must have. To validate a new
 * backend, extend this class and implement the three abstract hooks; no other
 * test code is needed.
 */
public abstract class StoreContractTest {

    protected static final String SERVER = "server-1";

    protected String storeName;
    protected EntrySchema schema;
    protected SyncStore store;

    /**
     * Opens a store for {@code name}, or skips the test (via
     * {@link Assumptions}) when the backend is not available.
     */
    protected abstract SyncStore openStore(String name, EntrySchema schema)
            throws Exception;

    /**
     * Removes everything created for {@code name}.
     */
    protected abstract void dropStore(String name) throws Exception;

    /**
     * Abruptly terminates the connections the store holds, or returns false
     * if the backend cannot do that.
     */
    protected boolean killStoreConnections() throws Exception {
        return false;
    }

    @BeforeEach
    void setUp() throws Exception {
        storeName = "sync_test_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        schema = EntrySchema.builder(storeName, "key")
                .field("type", FieldType.SHORT_TEXT)
                .field("reason", FieldType.LONG_TEXT)
                .field("expiresAt", FieldType.EPOCH_MILLIS)
                .build();

        store = openStore(storeName, schema);
        store.initialize();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (store != null) {
            store.close();
            dropStore(storeName);
        }
    }

    private static Map<String, Object> fields(
            String type,
            String reason,
            Long expiresAt
    ) {
        Map<String, Object> map = new HashMap<>();

        map.put("type", type);
        map.put("reason", reason);
        map.put("expiresAt", expiresAt);

        return map;
    }

    private Map<String, SyncEntry> active() throws StoreException {
        return store.fetchActive(100).stream().collect(
                Collectors.toMap(SyncEntry::key, entry -> entry)
        );
    }

    @Test
    void pingAndRepeatedInitializeSucceed() throws Exception {
        store.ping();
        store.initialize();
        store.initialize();
    }

    @Test
    void publishedEntriesComeBackWithAllFields() throws Exception {
        store.publish("a", fields("PLAYER", "griefing", 1_800_000_000_000L),
                true, SERVER, "local-change");

        SyncEntry entry = active().get("a");

        assertEquals("PLAYER", entry.getString("type"));
        assertEquals("griefing", entry.getString("reason"));
        assertEquals(1_800_000_000_000L, entry.getLong("expiresAt"));
    }

    @Test
    void emptyDatabaseHasNoActiveEntries() throws Exception {
        assertTrue(store.fetchActive(10).isEmpty());
    }

    @Test
    void tombstonesAreNotReturnedAndReactivationKeepsFields()
            throws Exception {
        store.publish("a", fields("IP", "spam", null),
                true, SERVER, "local-change");
        store.publish("a", Map.of(), false, SERVER, "local-change");

        assertTrue(active().isEmpty());

        // A bare re-activation must not have lost the earlier field values.
        store.publish("a", Map.of(), true, SERVER, "local-change");

        assertEquals("spam", active().get("a").getString("reason"));
    }

    @Test
    void tombstoneForUnknownKeyCreatesAnInactiveRecord() throws Exception {
        store.publish("ghost", Map.of(), false, SERVER, "local-change");

        assertTrue(active().isEmpty());
    }

    @Test
    void republishOverwritesOnlySuppliedFields() throws Exception {
        store.publish("a", fields("PLAYER", "first", 5L),
                true, SERVER, "local-change");
        store.publish("a", Map.of("reason", "second"),
                true, SERVER, "local-change");

        SyncEntry entry = active().get("a");

        assertEquals("second", entry.getString("reason"));
        assertEquals("PLAYER", entry.getString("type"));
        assertEquals(5L, entry.getLong("expiresAt"));
    }

    @Test
    void nullValuesLongTextAndUnicodeRoundTrip() throws Exception {
        String longText = "é漢字🙂 ".repeat(1500);

        store.publish("a", fields("PLAYER", longText, null),
                true, SERVER, "local-change");

        SyncEntry entry = active().get("a");

        assertEquals(longText, entry.getString("reason"));
        assertNull(entry.getLong("expiresAt"));
    }

    @Test
    void emptyStringsStayEmptyStrings() throws Exception {
        store.publish("a", fields("IP", "", null),
                true, SERVER, "local-change");

        assertEquals("", active().get("a").getString("reason"));
    }

    @Test
    void keysAreCaseSensitive() throws Exception {
        store.publish("IP:ab::1", fields("IP", "lower", null),
                true, SERVER, "local-change");
        store.publish("IP:AB::1", fields("IP", "upper", null),
                true, SERVER, "local-change");

        Map<String, SyncEntry> entries = active();

        assertEquals(2, entries.size());
        assertEquals("lower", entries.get("IP:ab::1").getString("reason"));
        assertEquals("upper", entries.get("IP:AB::1").getString("reason"));
    }

    @Test
    void seedInsertsOnlyMissingEntriesInBatches() throws Exception {
        store.publish("existing", fields("PLAYER", "kept", null),
                true, SERVER, "local-change");

        List<SyncEntry> seeds = new java.util.ArrayList<>();
        seeds.add(new SyncEntry("existing",
                fields("PLAYER", "SHOULD NOT OVERWRITE", null)));

        for (int i = 0; i < 5; i++) {
            seeds.add(new SyncEntry("new-" + i,
                    fields("PLAYER", "seeded", (long) i)));
        }

        store.seedIfAbsent(seeds, 2, SERVER, "startup-merge");

        Map<String, SyncEntry> entries = active();

        assertEquals(6, entries.size());
        assertEquals("kept", entries.get("existing").getString("reason"));
        assertEquals(3L, entries.get("new-3").getLong("expiresAt"));
    }

    @Test
    void seedingTwiceIsHarmless() throws Exception {
        List<SyncEntry> seeds = List.of(
                new SyncEntry("x", fields("PLAYER", "r", null))
        );

        store.seedIfAbsent(seeds, 10, SERVER, "startup-merge");
        store.seedIfAbsent(seeds, 10, SERVER, "startup-merge");

        assertEquals(1, active().size());
    }

    @Test
    void seedDoesNotResurrectTombstones() throws Exception {
        store.publish("gone", fields("PLAYER", "r", null),
                true, SERVER, "local-change");
        store.publish("gone", Map.of(), false, SERVER, "local-change");

        store.seedIfAbsent(
                List.of(new SyncEntry("gone", fields("PLAYER", "r", null))),
                10, SERVER, "startup-merge"
        );

        assertTrue(active().isEmpty());
    }

    @Test
    void seedWithNoEntriesIsANoOp() throws Exception {
        store.seedIfAbsent(List.of(), 10, SERVER, "startup-merge");

        assertTrue(active().isEmpty());
    }

    @Test
    void unknownFieldsAreRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> store.publish("a", Map.of("bogus", "x"),
                        true, SERVER, "local-change")
        );
    }

    /**
     * Several servers restarting together all initialise the same table or
     * collection at once; none of them may fail.
     */
    @Test
    void simultaneousInitializeFromManyServersSucceeds() throws Exception {
        int servers = 8;
        String freshName = storeName + "_c";
        EntrySchema freshSchema = EntrySchema
                .builder(freshName, "key")
                .field("type", FieldType.SHORT_TEXT)
                .build();

        java.util.concurrent.CyclicBarrier gate
                = new java.util.concurrent.CyclicBarrier(servers);
        java.util.concurrent.ExecutorService pool
                = java.util.concurrent.Executors.newFixedThreadPool(servers);
        List<SyncStore> stores = new java.util.ArrayList<>();

        try {
            List<java.util.concurrent.Future<?>> results
                    = new java.util.ArrayList<>();

            for (int i = 0; i < servers; i++) {
                SyncStore each = openStore(freshName, freshSchema);
                stores.add(each);

                results.add(pool.submit(() -> {
                    gate.await();
                    each.initialize();
                    return null;
                }));
            }

            for (java.util.concurrent.Future<?> result : results) {
                result.get(30, java.util.concurrent.TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            stores.forEach(SyncStore::close);
            dropStore(freshName);
        }
    }

    @Test
    void recoversAfterTheConnectionIsLost() throws Exception {
        store.publish("a", fields("PLAYER", "r", null),
                true, SERVER, "local-change");

        Assumptions.assumeTrue(
                killStoreConnections(),
                "backend cannot kill its connections"
        );

        // The first call after a drop may fail; the store must heal itself
        // so that a retry (the next sync cycle) succeeds.
        try {
            store.ping();
        } catch (StoreException expected) {
            // acceptable
        }

        store.ping();
        assertEquals(1, active().size());
    }
}
