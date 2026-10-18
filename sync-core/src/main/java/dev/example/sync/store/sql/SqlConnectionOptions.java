package dev.example.sync.store.sql;

/**
 * Validated connection settings handed to a {@link SqlDialect}.
 */
public record SqlConnectionOptions(
        String host,
        int port,
        String database,
        String username,
        String password,
        int connectTimeoutMs,
        int socketTimeoutMs
        ) {

}
