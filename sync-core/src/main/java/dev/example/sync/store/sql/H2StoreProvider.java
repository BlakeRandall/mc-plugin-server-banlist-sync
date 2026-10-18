package dev.example.sync.store.sql;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;

import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.StoreException;
import dev.example.sync.store.StoreProvider;
import dev.example.sync.store.StoreSettings;
import dev.example.sync.store.SyncStore;

/**
 * Provider for embedded, file-based H2 databases. This is the default
 * backend: it needs no database server.
 *
 * <p>
 * Reads {@code h2.file} (path without extension; relative paths resolve
 * against the plugin's data folder, passed in as the root setting
 * {@link StoreSettings#DATA_DIRECTORY}), {@code h2.table}, {@code h2.username},
 * {@code h2.password}, {@code h2.auto-server} and any {@code h2.properties.*}
 * driver settings.
 *
 * <p>
 * An embedded H2 file can only be opened by one process at a time. With
 * {@code auto-server} (the default) the first process also starts a local TCP
 * listener, so several servers <em>on the same machine</em> can share one
 * file. Servers on different machines cannot share an H2 file; use MariaDB,
 * PostgreSQL or MongoDB for that.
 */
public final class H2StoreProvider implements StoreProvider {

    private final SqlDialect dialect = new H2Dialect();

    @Override
    public String type() {
        return dialect.name();
    }

    @Override
    public Set<String> aliases() {
        return Set.of();
    }

    @Override
    public SyncStore create(StoreSettings settings, EntrySchema schema)
            throws StoreException {
        String dataDirectory
                = settings.getString(StoreSettings.DATA_DIRECTORY, "");

        String fileSetting = settings.getString("file", schema.defaultName());

        if (fileSetting.isEmpty()
                || fileSetting.contains(";")
                || fileSetting.contains("\"")) {
            throw new StoreException(
                    "h2.file must be a plain file path without ';' or quotes."
            );
        }

        Path file = Path.of(fileSetting);

        if (!file.isAbsolute()) {
            file = Path.of(dataDirectory.isEmpty() ? "." : dataDirectory)
                    .resolve(file);
        }

        file = file.toAbsolutePath().normalize();

        try {
            Path parent = file.getParent();

            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException exception) {
            throw new StoreException(
                    "h2: cannot create directory for " + file + ": "
                    + exception.getMessage(),
                    exception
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
                    "h2.table: " + exception.getMessage(),
                    exception
            );
        }

        Properties properties = new Properties();
        properties.setProperty("user", settings.getString("username", "sa"));
        properties.setProperty("password", settings.getString("password", ""));

        // User-supplied driver settings win over the defaults.
        settings.getStringMap("properties").forEach(properties::setProperty);

        StringBuilder url = new StringBuilder("jdbc:h2:file:")
                .append(file.toString().replace('\\', '/'));

        if (settings.getBoolean("auto-server", true)
                && !properties.containsKey("AUTO_SERVER")) {
            url.append(";AUTO_SERVER=TRUE");
        }

        // Flush every commit to disk. H2's default delays flushing by up to
        // half a second, so a hard crash could lose the latest changes. The
        // write volume here is tiny, so durability costs nothing noticeable.
        if (!properties.containsKey("WRITE_DELAY")) {
            url.append(";WRITE_DELAY=0");
        }

        return new SqlStore(dialect, table, url.toString(), properties);
    }
}
