package dev.example.sync.store.sql;

import java.sql.Connection;
import java.sql.Statement;

class PostgresStoreContractTest extends AbstractSqlStoreContractTest {

    @Override
    protected String type() {
        return "postgresql";
    }

    @Override
    protected String defaultPort() {
        return "5432";
    }

    @Override
    protected String jdbcUrl(String host, String port, String db) {
        return "jdbc:postgresql://" + host + ":" + port + "/" + db;
    }

    @Override
    protected String quoteChar() {
        return "\"";
    }

    @Override
    protected void killOtherConnections(Connection admin) throws Exception {
        try (Statement s = admin.createStatement()) {
            s.execute(
                    "SELECT pg_terminate_backend(pid) FROM pg_stat_activity "
                    + "WHERE application_name = 'mc-plugin-server-sync' "
                    + "AND pid <> pg_backend_pid()"
            );
        }
    }
}
