package dev.example.sync.store.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;

import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.FieldType;

class SqlDialectTest {

    private static final SqlTable TABLE = new SqlTable(
            "shared_bans",
            EntrySchema.builder("shared_bans", "key")
                    .field("reason", FieldType.LONG_TEXT)
                    .field("expiresAt", FieldType.EPOCH_MILLIS)
                    .build()
    );

    @Test
    void columnNamesAreSnakeCase() {
        assertEquals("expires_at", SqlTable.column("expiresAt"));
        assertEquals("change_source", SqlTable.column("changeSource"));
        assertEquals("uuid", SqlTable.column("uuid"));
        assertEquals(List.of("reason", "expires_at"), TABLE.fieldColumns());
    }

    @Test
    void mariaDbUpsert() {
        assertEquals(
                "INSERT INTO `shared_bans` (`key`, `expires_at`, `active`, "
                + "`changed_by`, `change_source`, `updated_at`, `revision`) "
                + "VALUES (?, ?, ?, ?, ?, ?, 1) "
                + "ON DUPLICATE KEY UPDATE "
                + "`expires_at` = VALUES(`expires_at`), "
                + "`active` = VALUES(`active`), "
                + "`changed_by` = VALUES(`changed_by`), "
                + "`change_source` = VALUES(`change_source`), "
                + "`updated_at` = VALUES(`updated_at`), "
                + "`revision` = `revision` + 1",
                new MariaDbDialect()
                        .upsertStatement(TABLE, List.of("expires_at"))
        );
    }

    @Test
    void mariaDbTombstoneUpsertWritesNoFieldColumns() {
        String sql = new MariaDbDialect().upsertStatement(TABLE, List.of());

        assertTrue(sql.startsWith(
                "INSERT INTO `shared_bans` (`key`, `active`, `changed_by`"
        ));
        assertTrue(sql.contains("VALUES (?, ?, ?, ?, ?, 1)"));
    }

    @Test
    void postgresUpsert() {
        assertEquals(
                "INSERT INTO \"shared_bans\" (\"key\", \"expires_at\", "
                + "\"active\", \"changed_by\", \"change_source\", "
                + "\"updated_at\", \"revision\") "
                + "VALUES (?, ?, ?, ?, ?, ?, 1) "
                + "ON CONFLICT (\"key\") DO UPDATE SET "
                + "\"expires_at\" = EXCLUDED.\"expires_at\", "
                + "\"active\" = EXCLUDED.\"active\", "
                + "\"changed_by\" = EXCLUDED.\"changed_by\", "
                + "\"change_source\" = EXCLUDED.\"change_source\", "
                + "\"updated_at\" = EXCLUDED.\"updated_at\", "
                + "\"revision\" = \"shared_bans\".\"revision\" + 1",
                new PostgresDialect()
                        .upsertStatement(TABLE, List.of("expires_at"))
        );
    }

    @Test
    void h2UpsertUsesMergeAndIncrementsRevision() {
        String sql = new H2Dialect()
                .upsertStatement(TABLE, List.of("expires_at"));

        assertEquals(
                "MERGE INTO \"shared_bans\" AS t USING (VALUES ("
                + "CAST(? AS VARCHAR(255)), CAST(? AS BIGINT), "
                + "CAST(? AS BOOLEAN), CAST(? AS VARCHAR(64)), "
                + "CAST(? AS VARCHAR(64)), CAST(? AS BIGINT))) AS s ("
                + "\"key\", \"expires_at\", \"active\", \"changed_by\", "
                + "\"change_source\", \"updated_at\") "
                + "ON t.\"key\" = s.\"key\" "
                + "WHEN MATCHED THEN UPDATE SET "
                + "\"expires_at\" = s.\"expires_at\", "
                + "\"active\" = s.\"active\", "
                + "\"changed_by\" = s.\"changed_by\", "
                + "\"change_source\" = s.\"change_source\", "
                + "\"updated_at\" = s.\"updated_at\", "
                + "\"revision\" = t.\"revision\" + 1 "
                + "WHEN NOT MATCHED THEN INSERT (\"key\", \"expires_at\", "
                + "\"active\", \"changed_by\", \"change_source\", "
                + "\"updated_at\", \"revision\") VALUES (s.\"key\", "
                + "s.\"expires_at\", s.\"active\", s.\"changed_by\", "
                + "s.\"change_source\", s.\"updated_at\", 1)",
                sql
        );
    }

    @Test
    void h2InsertIfAbsentHasNoUpdateBranch() {
        String sql = new H2Dialect().insertIfAbsentStatement(TABLE);

        assertTrue(sql.contains("CAST(? AS VARCHAR(1000000))"));
        assertTrue(sql.contains("WHEN NOT MATCHED THEN INSERT"));
        assertTrue(!sql.contains("WHEN MATCHED"));
    }

    @Test
    void insertIfAbsentNeverOverwrites() {
        String maria = new MariaDbDialect().insertIfAbsentStatement(TABLE);
        String pg = new PostgresDialect().insertIfAbsentStatement(TABLE);

        assertTrue(maria.endsWith("ON DUPLICATE KEY UPDATE `key` = `key`"));
        assertTrue(pg.endsWith("ON CONFLICT (\"key\") DO NOTHING"));
        assertTrue(maria.contains("`reason`, `expires_at`"));
        assertTrue(pg.contains("\"reason\", \"expires_at\""));
    }

    @Test
    void schemaStatementsAreIdempotentAndDialectSpecific() {
        List<String> maria = new MariaDbDialect().createSchemaStatements(TABLE);
        List<String> pg = new PostgresDialect().createSchemaStatements(TABLE);

        assertEquals(1, maria.size());
        assertTrue(maria.get(0).startsWith(
                "CREATE TABLE IF NOT EXISTS `shared_bans` ("
        ));
        assertTrue(maria.get(0).contains("COLLATE utf8mb4_bin"));
        assertTrue(maria.get(0).contains("KEY `active_lookup`"));

        assertEquals(2, pg.size());
        assertTrue(pg.get(0).startsWith(
                "CREATE TABLE IF NOT EXISTS \"shared_bans\" ("
        ));
        assertEquals(
                "CREATE INDEX IF NOT EXISTS \"shared_bans_active_lookup\" "
                + "ON \"shared_bans\" (\"active\")",
                pg.get(1)
        );
    }

    @Test
    void urlsAndPropertiesAreBuiltPerDialect() {
        SqlConnectionOptions options = new SqlConnectionOptions(
                "::1", 3307, "my db", "u", "p@ss:word/?", 5000, 30000
        );

        assertEquals(
                "jdbc:mariadb://[::1]:3307/my%20db",
                new MariaDbDialect().jdbcUrl(options)
        );
        assertEquals(
                "jdbc:postgresql://[::1]:3307/my%20db",
                new PostgresDialect().jdbcUrl(options)
        );

        Properties maria = new Properties();
        new MariaDbDialect().configure(maria, options);
        assertEquals("p@ss:word/?", maria.getProperty("password"));
        assertEquals("5000", maria.getProperty("connectTimeout"));

        Properties pg = new Properties();
        new PostgresDialect().configure(pg, options);
        assertEquals("5", pg.getProperty("connectTimeout"));
        assertEquals("30", pg.getProperty("socketTimeout"));
    }

    @Test
    void onlyPostgresSerialisesSchemaCreation() {
        assertEquals(null, new MariaDbDialect().schemaLockStatement(TABLE));
        assertEquals(
                "SELECT pg_advisory_xact_lock(hashtext("
                + "'mc-plugin-server-sync:shared_bans'))",
                new PostgresDialect().schemaLockStatement(TABLE)
        );
    }

    @Test
    void identifiersAreEscaped() {
        assertEquals("`a``b`", new MariaDbDialect().quote("a`b"));
        assertEquals("\"a\"\"b\"", new PostgresDialect().quote("a\"b"));
    }
}
