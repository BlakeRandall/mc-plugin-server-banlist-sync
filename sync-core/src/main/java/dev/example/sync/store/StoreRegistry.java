package dev.example.sync.store;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import dev.example.sync.store.mongo.MongoStoreProvider;
import dev.example.sync.store.sql.H2StoreProvider;
import dev.example.sync.store.sql.MariaDbDialect;
import dev.example.sync.store.sql.PostgresDialect;
import dev.example.sync.store.sql.SqlStoreProvider;

/**
 * Looks up {@link StoreProvider}s by {@code database-type} and creates stores.
 */
public final class StoreRegistry {

    /**
     * Value used when the config has no {@code database-type}.
     */
    public static final String DEFAULT_TYPE = "h2";

    private final Map<String, StoreProvider> byName = new LinkedHashMap<>();
    private final Map<String, StoreProvider> canonical
            = new LinkedHashMap<>();

    /**
     * @return a registry with every built-in backend registered
     */
    public static StoreRegistry withDefaults() {
        return new StoreRegistry()
                .register(new H2StoreProvider())
                .register(new MongoStoreProvider())
                .register(new SqlStoreProvider(
                        new MariaDbDialect(),
                        Set.of("mysql")
                ))
                .register(new SqlStoreProvider(
                        new PostgresDialect(),
                        Set.of("postgres", "pg")
                ));
    }

    public StoreRegistry register(StoreProvider provider) {
        String type = normalize(provider.type());

        if (byName.containsKey(type)) {
            throw new IllegalArgumentException(
                    "Database type already registered: " + type
            );
        }

        for (String alias : provider.aliases()) {
            if (byName.containsKey(normalize(alias))) {
                throw new IllegalArgumentException(
                        "Database type already registered: " + alias
                );
            }
        }

        byName.put(type, provider);
        canonical.put(type, provider);

        for (String alias : provider.aliases()) {
            byName.put(normalize(alias), provider);
        }

        return this;
    }

    /**
     * @return canonical names of all registered backends
     */
    public Set<String> supportedTypes() {
        return Set.copyOf(canonical.keySet());
    }

    /**
     * Creates a store for {@code database-type} read from the root settings.
     */
    public SyncStore create(StoreSettings root, EntrySchema schema)
            throws StoreException {
        String requested = normalize(
                root.getString("database-type", DEFAULT_TYPE)
        );

        StoreProvider provider = byName.get(requested);

        if (provider == null) {
            throw new StoreException(
                    "Unknown database-type '" + requested
                    + "'. Supported: " + String.join(", ", canonical.keySet())
            );
        }

        StoreSettings scoped = root.section(provider.type()).with(
                StoreSettings.DATA_DIRECTORY,
                root.getString(StoreSettings.DATA_DIRECTORY, "")
        );

        return provider.create(scoped, schema);
    }

    private static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }
}
