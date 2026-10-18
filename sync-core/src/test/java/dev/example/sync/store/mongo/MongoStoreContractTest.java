package dev.example.sync.store.mongo;

import java.util.Map;

import org.junit.jupiter.api.Assumptions;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;

import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.StoreContractTest;
import dev.example.sync.store.StoreRegistry;
import dev.example.sync.store.StoreSettings;
import dev.example.sync.store.SyncStore;

/**
 * Runs the shared contract against a real MongoDB. Skipped unless
 * {@code SYNC_TEST_MONGODB_URI} is set, e.g. {@code mongodb://localhost:27017}.
 * Each test uses its own randomly named collection in the {@code
 * sync_test} database and drops it afterwards.
 */
class MongoStoreContractTest extends StoreContractTest {

    private static final String DATABASE = "sync_test";

    private static String uri() {
        String value = System.getenv("SYNC_TEST_MONGODB_URI");

        return value == null || value.isBlank() ? null : value;
    }

    @Override
    protected SyncStore openStore(String name, EntrySchema schema)
            throws Exception {
        Assumptions.assumeTrue(
                uri() != null,
                "SYNC_TEST_MONGODB_URI not set"
        );

        StoreSettings settings = StoreSettings.fromFlat(Map.of(
                "database-type", "mongodb",
                "mongodb.uri", uri(),
                "mongodb.database", DATABASE,
                "mongodb.collection", name
        ));

        return StoreRegistry.withDefaults().create(settings, schema);
    }

    @Override
    protected void dropStore(String name) {
        try (MongoClient client = MongoClients.create(uri())) {
            client.getDatabase(DATABASE).getCollection(name).drop();
        }
    }
}
