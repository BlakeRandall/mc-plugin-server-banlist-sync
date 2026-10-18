package dev.example.sync.store.mongo;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;

import org.bson.Document;

import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.StoreException;
import dev.example.sync.store.StoreProvider;
import dev.example.sync.store.StoreSettings;
import dev.example.sync.store.SyncStore;

/**
 * MongoDB provider. Reads {@code mongodb.uri, database, collection,
 * connect-timeout-ms, server-selection-timeout-ms} and any
 * {@code mongodb.properties.*} entries.
 */
public final class MongoStoreProvider implements StoreProvider {

    @Override
    public String type() {
        return "mongodb";
    }

    @Override
    public Set<String> aliases() {
        return Set.of("mongo");
    }

    @Override
    public SyncStore create(StoreSettings settings, EntrySchema schema)
            throws StoreException {
        String uri = settings.getString("uri", "");

        if (uri.isEmpty() || uri.contains("CHANGE_ME")) {
            throw new StoreException("Set mongodb.uri in config.yml first.");
        }

        String collectionName = settings.getString(
                "collection",
                schema.defaultName()
        );

        try {
            EntrySchema.requireValidStoreName(collectionName);
        } catch (IllegalArgumentException exception) {
            throw new StoreException(
                    "mongodb.collection: " + exception.getMessage(),
                    exception
            );
        }

        int connectTimeout = Math.max(
                1000,
                settings.getInt("connect-timeout-ms", 5000)
        );

        int selectionTimeout = Math.max(
                1000,
                settings.getInt("server-selection-timeout-ms", 5000)
        );

        MongoClient client = null;

        try {
            String connectionString = withProperties(
                    uri,
                    settings.getStringMap("properties")
            );

            MongoClientSettings clientSettings = MongoClientSettings.builder()
                    .applyConnectionString(new ConnectionString(connectionString))
                    .applyToSocketSettings(builder
                            -> builder.connectTimeout(
                                    connectTimeout,
                                    TimeUnit.MILLISECONDS
                            )
                    )
                    .applyToClusterSettings(builder
                            -> builder.serverSelectionTimeout(
                                    selectionTimeout,
                                    TimeUnit.MILLISECONDS
                            )
                    )
                    .build();

            client = MongoClients.create(clientSettings);

            MongoCollection<Document> collection = client
                    .getDatabase(settings.getString("database", "minecraft"))
                    .getCollection(collectionName);

            return new MongoSyncStore(client, collection, schema);
        } catch (RuntimeException exception) {
            if (client != null) {
                client.close();
            }

            throw new StoreException(
                    "mongodb: invalid configuration: "
                    + exception.getMessage(),
                    exception
            );
        }
    }

    static String withProperties(
            String uri,
            Map<String, String> properties
    ) {
        if (properties.isEmpty()) {
            return uri;
        }

        StringBuilder result = new StringBuilder(uri);
        boolean hasQuery = uri.indexOf('?') >= 0;

        if (!hasQuery) {
            result.append('?');
        } else if (!uri.endsWith("?") && !uri.endsWith("&")) {
            result.append('&');
        }

        boolean first = true;

        for (Map.Entry<String, String> entry : properties.entrySet()) {
            if (!first) {
                result.append('&');
            }

            result.append(encode(entry.getKey()))
                    .append('=')
                    .append(encode(entry.getValue()));
            first = false;
        }

        return result.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20");
    }
}
