package dev.example.sync.store.sql;

import java.util.Properties;
import java.util.Set;

import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.StoreException;
import dev.example.sync.store.StoreProvider;
import dev.example.sync.store.StoreSettings;
import dev.example.sync.store.SyncStore;

/**
 * Provider for every network SQL database; one instance per
 * {@link ServerSqlDialect}.
 *
 * <p>
 * Reads {@code <dialect name>.host, port, database, username, password, table,
 * connect-timeout-ms, socket-timeout-ms} and any {@code properties.*} entries,
 * which are passed straight to the JDBC driver.
 */
public final class SqlStoreProvider implements StoreProvider {

    private final ServerSqlDialect dialect;
    private final Set<String> aliases;

    public SqlStoreProvider(ServerSqlDialect dialect, Set<String> aliases) {
        this.dialect = dialect;
        this.aliases = Set.copyOf(aliases);
    }

    @Override
    public String type() {
        return dialect.name();
    }

    @Override
    public Set<String> aliases() {
        return aliases;
    }

    @Override
    public SyncStore create(StoreSettings settings, EntrySchema schema)
            throws StoreException {
        String section = dialect.name();

        String username = settings.getString("username", "");
        String password = settings.getString("password", "");

        if (username.isEmpty() || password.contains("CHANGE_ME")) {
            throw new StoreException(
                    "Set " + section + ".username and " + section
                    + ".password in config.yml first."
            );
        }

        String host = settings.getString("host", "127.0.0.1");

        if (host.isEmpty()) {
            throw new StoreException(section + ".host must not be empty.");
        }

        String database = settings.getString("database", "minecraft");

        if (database.isEmpty()) {
            throw new StoreException(
                    section + ".database must not be empty."
            );
        }

        int port = settings.getInt("port", dialect.defaultPort());

        if (port < 1 || port > 65535) {
            throw new StoreException(
                    section + ".port must be between 1 and 65535."
            );
        }

        SqlTable table;

        try {
            table = new SqlTable(
                    settings.getString("table", schema.defaultName()),
                    schema
            );
        } catch (IllegalArgumentException exception) {
            throw new StoreException(
                    section + ".table: " + exception.getMessage(),
                    exception
            );
        }

        SqlConnectionOptions options = new SqlConnectionOptions(
                host,
                port,
                database,
                username,
                password,
                Math.max(1000, settings.getInt("connect-timeout-ms", 5000)),
                Math.max(1000, settings.getInt("socket-timeout-ms", 30000))
        );

        Properties properties = new Properties();
        dialect.configure(properties, options);

        // User-supplied driver properties win over the defaults.
        settings.getStringMap("properties").forEach(properties::setProperty);

        // The connection is opened lazily by the first operation, which runs
        // on the worker thread, so creating a store never blocks on I/O.
        return new SqlStore(
                dialect,
                table,
                dialect.jdbcUrl(options),
                properties
        );
    }
}
