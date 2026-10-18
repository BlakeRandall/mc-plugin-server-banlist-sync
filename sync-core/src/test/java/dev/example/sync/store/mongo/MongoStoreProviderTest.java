package dev.example.sync.store.mongo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.StoreException;
import dev.example.sync.store.StoreSettings;
import dev.example.sync.store.SyncStore;

class MongoStoreProviderTest {

    @Test
    void appendsPropertiesToMongoUri() {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put("appName", "mc plugin");
        properties.put("tls", "true");

        assertEquals(
                "mongodb://localhost/minecraft?"
                        + "appName=mc%20plugin&tls=true",
                MongoStoreProvider.withProperties(
                        "mongodb://localhost/minecraft",
                        properties
                )
        );
    }

    @Test
    void preservesExistingUriOptions() {
        assertEquals(
                "mongodb://localhost/minecraft?"
                        + "authSource=admin&appName=sync",
                MongoStoreProvider.withProperties(
                        "mongodb://localhost/minecraft?"
                                + "authSource=admin",
                        Map.of("appName", "sync")
                )
        );
    }

    @Test
    void leavesUriUnchangedWithoutProperties() {
        String uri = "mongodb://localhost/minecraft";

        assertEquals(
                uri,
                MongoStoreProvider.withProperties(uri, Map.of())
        );
    }

    @Test
    void readsMongoPropertiesFromSettings() throws StoreException {
        StoreSettings settings = StoreSettings.fromFlat(Map.of(
                "mongodb.uri", "mongodb://localhost",
                "mongodb.properties.appName", "sync"
        )).section("mongodb");

        SyncStore store = new MongoStoreProvider().create(
                settings,
                EntrySchema.builder("shared_bans", "key").build()
        );

        store.close();
    }

    @Test
    void rejectsInvalidMongoProperty() {
        StoreSettings settings = StoreSettings.fromFlat(Map.of(
                "mongodb.uri", "mongodb://localhost",
                "mongodb.properties.connectTimeoutMS", "bad"
        )).section("mongodb");

        assertThrows(StoreException.class, () -> new MongoStoreProvider()
                .create(
                        settings,
                        EntrySchema.builder("shared_bans", "key").build()
                ));
    }
}
