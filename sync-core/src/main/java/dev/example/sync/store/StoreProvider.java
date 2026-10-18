package dev.example.sync.store;

import java.util.Set;

/**
 * Factory for one kind of backend. This is the extension point for adding new
 * databases.
 */
public interface StoreProvider {

    /**
     * @return canonical lower-case name. It is the value of
     * {@code database-type} in the config and also the name of the config
     * section the provider reads its settings from.
     */
    String type();

    /**
     * @return additional accepted values for {@code database-type}
     */
    default Set<String> aliases() {
        return Set.of();
    }

    /**
     * Creates a store. Must not block on the network if it can be avoided,
     * but may; callers treat any exception as a configuration/connection
     * error.
     *
     * @param settings settings scoped to this provider's config section
     */
    SyncStore create(StoreSettings settings, EntrySchema schema)
            throws StoreException;
}
