package dev.example.sync.store.sql;

import java.sql.Driver;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * PostgreSQL.
 */
public final class PostgresDialect extends AbstractSqlDialect
        implements ServerSqlDialect {

    @Override
    public String name() {
        return "postgresql";
    }

    @Override
    public int defaultPort() {
        return 5432;
    }

    @Override
    public Driver driver() {
        return new org.postgresql.Driver();
    }

    @Override
    public String jdbcUrl(SqlConnectionOptions options) {
        return "jdbc:postgresql://"
                + urlHost(options.host()) + ":" + options.port()
                + "/" + urlPathSegment(options.database());
    }

    @Override
    public void configure(Properties properties, SqlConnectionOptions options) {
        properties.setProperty("user", options.username());
        properties.setProperty("password", options.password());
        properties.setProperty("ApplicationName", "mc-plugin-server-sync");

        // The PostgreSQL driver takes whole seconds.
        properties.setProperty(
                "connectTimeout",
                String.valueOf(Math.max(1, options.connectTimeoutMs() / 1000))
        );
        properties.setProperty(
                "socketTimeout",
                String.valueOf(Math.max(1, options.socketTimeoutMs() / 1000))
        );
    }

    @Override
    public String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    @Override
    protected String keyColumnType() {
        return "VARCHAR(255)";
    }

    @Override
    public String schemaLockStatement(SqlTable table) {
        // Concurrent CREATE TABLE IF NOT EXISTS can fail with duplicate-key
        // errors on the system catalogs. A transaction-scoped advisory lock
        // makes servers that start together take turns. The table name is a
        // validated identifier, so embedding it is safe.
        return "SELECT pg_advisory_xact_lock(hashtext('mc-plugin-server-sync:"
                + table.name() + "'))";
    }

    @Override
    protected List<String> postCreateStatements(SqlTable table) {
        // Index names are schema-wide in PostgreSQL, so prefix the table.
        return List.of(
                "CREATE INDEX IF NOT EXISTS "
                + quote(table.name() + "_active_lookup")
                + " ON " + quote(table.name())
                + " (" + quote(SqlTable.ACTIVE) + ")"
        );
    }

    @Override
    public String upsertStatement(SqlTable table, List<String> fieldColumns) {
        List<String> assignments = new ArrayList<>();

        for (String column : fieldColumns) {
            assignments.add(quote(column) + " = EXCLUDED." + quote(column));
        }

        assignments.addAll(bookkeepingAssignments(
                column -> "EXCLUDED." + quote(column)
        ));

        assignments.add(
                quote(SqlTable.REVISION) + " = " + quote(table.name()) + "."
                + quote(SqlTable.REVISION) + " + 1"
        );

        return insertPrefix(table, fieldColumns)
                + " ON CONFLICT (" + quote(table.keyColumn())
                + ") DO UPDATE SET " + String.join(", ", assignments);
    }

    @Override
    public String insertIfAbsentStatement(SqlTable table) {
        return insertPrefix(table, table.fieldColumns())
                + " ON CONFLICT (" + quote(table.keyColumn())
                + ") DO NOTHING";
    }
}
