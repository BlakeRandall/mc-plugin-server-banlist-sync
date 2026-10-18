package dev.example.sync.store.sql;

import java.sql.Driver;
import java.sql.SQLException;
import java.util.List;
import java.util.Properties;

/**
 * Everything that differs between SQL databases. {@link SqlStore} contains all
 * the logic that is the same everywhere; to support another SQL database,
 * implement this interface (extending {@link AbstractSqlDialect} saves most of
 * the work) and register it with
 * {@code new SqlStoreProvider(new MyDialect(), aliases)}.
 *
 * <h2>Statement parameter contract</h2>
 *
 * The statements returned by {@link #upsertStatement} and
 * {@link #insertIfAbsentStatement} are executed as prepared statements whose
 * positional parameters are, in order: the key, the listed field columns,
 * {@code active}, {@code changed_by}, {@code change_source}, and
 * {@code updated_at}. The revision is not a parameter: the statement inserts
 * {@code 1} for a new row and increments the stored value on conflict.
 */
public interface SqlDialect {

    /**
     * @return canonical name; also the config section name
     */
    String name();

    /**
     * @return a driver instance. Instantiated directly instead of through
     * {@code DriverManager}, which cannot see drivers inside a plugin's
     * class loader.
     */
    Driver driver();

    String quote(String identifier);

    /**
     * Optional statement run first, inside the same transaction as
     * {@link #createSchemaStatements}, that serialises schema creation across
     * servers starting at the same time. Needed where
     * {@code CREATE TABLE IF NOT EXISTS} is not safe under concurrency
     * (PostgreSQL). The lock must be released automatically at commit.
     *
     * @return the statement, or {@code null} if no lock is needed
     */
    default String schemaLockStatement(SqlTable table) {
        return null;
    }

    /**
     * @return idempotent statements creating the table and its indexes
     */
    List<String> createSchemaStatements(SqlTable table);

    /**
     * @return number of retries for a concurrent schema creation failure
     */
    default int schemaCreationRetryCount() {
        return 0;
    }

    /**
     * @return whether the exception is a recoverable concurrent schema
     * creation failure
     */
    default boolean isConcurrentSchemaCreationException(
            SQLException exception
    ) {
        return false;
    }

    /**
     * @return insert-or-update statement; on conflict it overwrites exactly
     * the given field columns, sets the bookkeeping columns and increments
     * {@code revision}
     */
    String upsertStatement(SqlTable table, List<String> fieldColumns);

    /**
     * @return insert statement that silently skips rows whose key exists,
     * binding every field column of the table in schema order
     */
    String insertIfAbsentStatement(SqlTable table);
}
