package dev.example.sync.store.sql;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.StoreContractTest;
import dev.example.sync.store.StoreRegistry;
import dev.example.sync.store.StoreSettings;
import dev.example.sync.store.SyncStore;

/**
 * Runs the shared contract against an embedded H2 file. Needs no external
 * server, so it always runs.
 */
class H2StoreContractTest extends StoreContractTest {

    private Path directory;

    @Override
    protected SyncStore openStore(String name, EntrySchema schema)
            throws Exception {
        if (directory == null) {
            directory = Files.createTempDirectory("h2-contract");
        }

        // Several stores opened for the same name share one file, like
        // several servers on one machine.
        return StoreRegistry.withDefaults().create(
                StoreSettings.fromFlat(Map.of(
                        "database-type", "h2",
                        "data-directory", directory.toString(),
                        "h2.file", "contract"
                )),
                schema
        );
    }

    @Override
    protected void dropStore(String name) throws Exception {
        String file = directory.resolve("contract").toAbsolutePath()
                .toString().replace('\\', '/');

        try (java.sql.Connection connection = java.sql.DriverManager
                .getConnection(
                        "jdbc:h2:file:" + file + ";AUTO_SERVER=TRUE",
                        "sa",
                        ""
                ); java.sql.Statement statement
                = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS \"" + name + "\"");
        }
    }
}
