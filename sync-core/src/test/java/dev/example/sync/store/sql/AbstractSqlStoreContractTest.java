package dev.example.sync.store.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.StoreContractTest;
import dev.example.sync.store.StoreRegistry;
import dev.example.sync.store.StoreSettings;
import dev.example.sync.store.SyncEntry;
import dev.example.sync.store.SyncStore;

/**
 * Runs the shared contract against a real SQL server. Skipped unless the
 * {@code SYNC_TEST_<TYPE>_HOST} environment variable is set; see the README.
 *
 * <p>
 * Other variables: {@code _PORT}, {@code _DATABASE} (default minecraft),
 * {@code _USER} (default sync), {@code _PASSWORD} (default sync_pw).
 */
abstract class AbstractSqlStoreContractTest extends StoreContractTest {

    /**
     * @return {@code mariadb} or {@code postgresql}
     */
    protected abstract String type();

    protected abstract String defaultPort();

    protected abstract String jdbcUrl(String host, String port, String db);

    protected abstract String quoteChar();

    /**
     * Terminates every other session of the test user.
     */
    protected abstract void killOtherConnections(Connection admin)
            throws Exception;

    private String env(String name, String fallback) {
        String value = System.getenv(
                "SYNC_TEST_" + type().toUpperCase() + "_" + name
        );

        return value == null || value.isEmpty() ? fallback : value;
    }

    private Connection admin() throws Exception {
        return DriverManager.getConnection(
                jdbcUrl(
                        env("HOST", null),
                        env("PORT", defaultPort()),
                        env("DATABASE", "minecraft")
                ),
                env("USER", "sync"),
                env("PASSWORD", "sync_pw")
        );
    }

    @Override
    protected SyncStore openStore(String name, EntrySchema schema)
            throws Exception {
        Assumptions.assumeTrue(
                env("HOST", null) != null,
                "SYNC_TEST_" + type().toUpperCase() + "_HOST not set"
        );

        Map<String, Object> raw = new LinkedHashMap<>();

        raw.put("database-type", type());
        raw.put(type() + ".host", env("HOST", null));
        raw.put(type() + ".port", Integer.parseInt(
                env("PORT", defaultPort())));
        raw.put(type() + ".database", env("DATABASE", "minecraft"));
        raw.put(type() + ".username", env("USER", "sync"));
        raw.put(type() + ".password", env("PASSWORD", "sync_pw"));
        raw.put(type() + ".table", name);

        // Goes through the real registry so provider parsing is exercised.
        return StoreRegistry.withDefaults()
                .create(StoreSettings.fromFlat(raw), schema);
    }

    @Override
    protected void dropStore(String name) throws Exception {
        try (Connection c = admin(); Statement s = c.createStatement()) {
            s.execute("DROP TABLE IF EXISTS " + name);
        }
    }

    @Override
    protected boolean killStoreConnections() throws Exception {
        try (Connection c = admin()) {
            killOtherConnections(c);
        }

        Thread.sleep(300);

        return true;
    }

    private long revisionOf(String key) throws Exception {
        String q = quoteChar();

        try (Connection c = admin(); Statement s = c.createStatement(); ResultSet rs
                = s.executeQuery(
                        "SELECT revision FROM " + storeName
                        + " WHERE " + q + "key" + q + " = '" + key + "'"
                )) {
            rs.next();

            return rs.getLong(1);
        }
    }

    @Test
    void revisionStartsAtOneAndIncrementsOnEveryPublish() throws Exception {
        store.seedIfAbsent(
                List.of(new SyncEntry("seeded", Map.of("type", "PLAYER"))),
                10, SERVER, "startup-merge"
        );
        assertEquals(1L, revisionOf("seeded"));

        store.publish("seeded", Map.of(), false, SERVER, "local-change");
        store.publish("seeded", Map.of(), true, SERVER, "local-change");
        assertEquals(3L, revisionOf("seeded"));

        store.publish("fresh", Map.of("type", "IP"), true, SERVER, "x");
        assertEquals(1L, revisionOf("fresh"));
    }
}
