package dev.example.sync.store.sql;

import java.sql.Driver;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * MariaDB and MySQL, both served by the MariaDB Connector/J driver.
 */
public final class MariaDbDialect extends AbstractSqlDialect
        implements ServerSqlDialect {

    @Override
    public String name() {
        return "mariadb";
    }

    @Override
    public int defaultPort() {
        return 3306;
    }

    @Override
    public Driver driver() {
        return new org.mariadb.jdbc.Driver();
    }

    @Override
    public String jdbcUrl(SqlConnectionOptions options) {
        return "jdbc:mariadb://"
                + urlHost(options.host()) + ":" + options.port()
                + "/" + urlPathSegment(options.database());
    }

    @Override
    public void configure(Properties properties, SqlConnectionOptions options) {
        properties.setProperty("user", options.username());
        properties.setProperty("password", options.password());
        properties.setProperty(
                "connectTimeout",
                String.valueOf(options.connectTimeoutMs())
        );
        properties.setProperty(
                "socketTimeout",
                String.valueOf(options.socketTimeoutMs())
        );
    }

    @Override
    public String quote(String identifier) {
        return "`" + identifier.replace("`", "``") + "`";
    }

    @Override
    protected String keyColumnType() {
        // Binary collation: keys compare exactly, like MongoDB and PostgreSQL.
        return "VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin";
    }

    @Override
    protected String tableOptions() {
        return " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4";
    }

    @Override
    protected List<String> inlineIndexes(SqlTable table) {
        // MySQL has no CREATE INDEX IF NOT EXISTS, so define it inline.
        return List.of("KEY " + quote("active_lookup")
                + " (" + quote(SqlTable.ACTIVE) + ")");
    }

    @Override
    public String upsertStatement(SqlTable table, List<String> fieldColumns) {
        List<String> assignments = new ArrayList<>();

        for (String column : fieldColumns) {
            assignments.add(quote(column) + " = VALUES(" + quote(column) + ")");
        }

        assignments.addAll(bookkeepingAssignments(
                column -> "VALUES(" + quote(column) + ")"
        ));

        assignments.add(
                quote(SqlTable.REVISION) + " = " + quote(SqlTable.REVISION)
                + " + 1"
        );

        return insertPrefix(table, fieldColumns)
                + " ON DUPLICATE KEY UPDATE "
                + String.join(", ", assignments);
    }

    @Override
    public String insertIfAbsentStatement(SqlTable table) {
        // A self-assignment is a no-op that, unlike INSERT IGNORE, does not
        // also swallow unrelated errors such as data truncation.
        return insertPrefix(table, table.fieldColumns())
                + " ON DUPLICATE KEY UPDATE "
                + quote(table.keyColumn()) + " = " + quote(table.keyColumn());
    }
}
