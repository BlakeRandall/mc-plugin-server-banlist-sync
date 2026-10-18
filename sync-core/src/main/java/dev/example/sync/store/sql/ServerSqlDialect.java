package dev.example.sync.store.sql;

import java.util.Properties;

/**
 * A {@link SqlDialect} for databases reached over the network with a host,
 * port, user and password. Embedded databases (such as H2) implement plain
 * {@link SqlDialect} and supply their own provider instead.
 */
public interface ServerSqlDialect extends SqlDialect {

    int defaultPort();

    String jdbcUrl(SqlConnectionOptions options);

    /**
     * Fills in user, password, timeouts and other driver properties.
     */
    void configure(Properties properties, SqlConnectionOptions options);
}
