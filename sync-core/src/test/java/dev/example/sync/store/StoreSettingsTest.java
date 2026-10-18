package dev.example.sync.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class StoreSettingsTest {

    private static StoreSettings sample() {
        Map<String, Object> raw = new LinkedHashMap<>();

        raw.put("database-type", " MariaDB ");
        raw.put("mariadb", new Object());            // a "section": ignored
        raw.put("mariadb.host", "db.local");
        raw.put("mariadb.port", 3307);
        raw.put("mariadb.flag", "true");
        raw.put("mariadb.properties.useSsl", true);
        raw.put("mariadb.properties.sslMode", "trust");
        raw.put("mongodb.uri", "mongodb://x");

        return StoreSettings.fromFlat(raw);
    }

    @Test
    void readsTypedValuesAndTrims() {
        StoreSettings root = sample();

        assertEquals("MariaDB", root.getString("database-type", "x"));
        assertEquals("dflt", root.getString("missing", "dflt"));
        assertEquals(3307, root.section("mariadb").getInt("port", 1));
        assertEquals(9, root.section("mariadb").getInt("host", 9));
        assertTrue(root.section("mariadb").getBoolean("flag", false));
        assertFalse(root.section("mariadb").getBoolean("none", false));
    }

    @Test
    void sectionsAreScopedAndIgnoreSectionObjects() {
        StoreSettings mariadb = sample().section("mariadb");

        assertEquals("db.local", mariadb.getString("host", ""));
        assertEquals("", mariadb.getString("uri", ""));
        assertEquals("", sample().getString("mariadb", ""));
    }

    @Test
    void collectsPropertyMaps() {
        Map<String, String> props
                = sample().section("mariadb").getStringMap("properties");

        assertEquals(
                Map.of("useSsl", "true", "sslMode", "trust"),
                props
        );
    }
}
