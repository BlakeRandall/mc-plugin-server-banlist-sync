# mc-plugin-server-banlist-sync

BanSync: a Paper plugin that keeps several Minecraft servers' player and IP bans (including unbans and expiry) in step through a
shared database.

Command: `/bansync <sync|status|reload>`

Supported databases (pick one with `database-type` in `config.yml`):

| `database-type` | Database | Aliases |
| --- | --- | --- |
| `h2` (default) | Embedded H2 file database, no server needed | |
| `mongodb` | MongoDB | `mongo` |
| `mariadb` | MariaDB **and** MySQL | `mysql` |
| `postgresql` | PostgreSQL | `postgres`, `pg` |

All drivers are bundled in each plugin jar, so switching database is a config
change only.

## Upgrading from the MongoDB-only versions

The default database is now **H2**, so an existing MongoDB install must opt in
explicitly by adding `database-type: "mongodb"` to its `config.yml`. Other
things that changed:

- `mongo-batch-size` is now `db-batch-size`; the old key is ignored.
- The unique index on the ban key is now named `unique_key`. Older BanSync
  versions named it `unique_ban_key`, and MongoDB refuses a second index on the
  same field under another name, so drop the old one once:
  `db.shared_bans.dropIndex("unique_ban_key")`.

Data is **not** migrated between database types. If you switch, the plugin
re-seeds the new database from each server's local state
(`startup-mode: merge`); unbans issued before the switch are not carried over.

## Configuration

Out of the box the plugin uses H2 and needs no configuration: the database is a
file in the plugin's data folder.

```yaml
database-type: "h2"

h2:
  file: "shared_bans"   # <file>.mv.db; relative to the plugin data folder
  table: "shared_bans"
  auto-server: true     # lets servers on this machine share the file
```

### Sharing an H2 database

An H2 file can only be opened by one process at a time. With `auto-server`
(the default), the first server to open the file also starts a local TCP
listener and the others connect through it, so **several servers on the same
machine share one database** if you give them the same *absolute* `h2.file`
path (for example `/srv/minecraft/shared/shared_bans`). If the server that owns
the listener stops or crashes, another one takes over automatically; commits are
flushed to disk immediately (`WRITE_DELAY=0`), so a hard kill does not lose
data.

H2 **cannot** be shared between different machines or over a network drive.
For that, use MongoDB, MariaDB/MySQL or PostgreSQL:

```yaml
database-type: "mariadb"

mariadb:
  host: "127.0.0.1"
  port: 3306
  database: "minecraft"
  username: "bansync_user"
  password: "..."
  table: "shared_bans"
  connect-timeout-ms: 5000
  socket-timeout-ms: 30000
  properties:            # optional, passed to the JDBC driver unchanged
    sslMode: "verify-full"
```

`postgresql:` takes the same keys (default port 5432). `mongodb:` takes `uri`,
`database`, `collection`, `connect-timeout-ms`, `server-selection-timeout-ms`,
and optional `properties` containing MongoDB URI options. Only the section for
the selected type is read. Every server sharing data must use the same database
and table/collection name. `h2.properties`, MongoDB URI options and JDBC
`<type>.properties` are passed to their drivers unchanged. Table names accept
letters, digits and underscores only.

### Database setup

The plugin creates its table (and indexes) on first connect, so the database
user needs `CREATE`/`INDEX` as well as `SELECT`/`INSERT`/`UPDATE`.

```sql
-- MariaDB / MySQL
CREATE DATABASE minecraft CHARACTER SET utf8mb4;
CREATE USER 'bansync_user'@'%' IDENTIFIED BY '...';
GRANT SELECT, INSERT, UPDATE, CREATE, INDEX ON minecraft.* TO 'bansync_user'@'%';

-- PostgreSQL
CREATE USER bansync_user WITH PASSWORD '...';
CREATE DATABASE minecraft OWNER bansync_user;
```

### Tables created (SQL backends, including H2)

Column names are snake_case. Entries are never deleted; a removal sets
`active = false` (a tombstone) so other servers see it, and `revision`
increments on every change. `updated_at` is epoch milliseconds from the
publishing server's clock (MongoDB uses the database server's clock).

```sql
-- MariaDB/MySQL
CREATE TABLE IF NOT EXISTS `shared_bans` (
  `key` VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  `type` VARCHAR(255) NULL,
  `target` VARCHAR(255) NULL,
  `uuid` VARCHAR(255) NULL,
  `reason` TEXT NULL,
  `source` TEXT NULL,
  `expires_at` BIGINT NULL,
  `active` BOOLEAN NOT NULL,
  `changed_by` VARCHAR(64) NULL,
  `change_source` VARCHAR(64) NULL,
  `updated_at` BIGINT NOT NULL,
  `revision` BIGINT NOT NULL,
  PRIMARY KEY (`key`), KEY `active_lookup` (`active`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

PostgreSQL and H2 get the same columns plus a separate `active` index.

## Project layout

```
sync-core/        database abstraction + backends (no Bukkit dependency)
  store/          SyncStore, EntrySchema, StoreRegistry, StoreProvider ...
  store/mongo/    MongoDB backend
  store/sql/      generic JDBC store + H2, MariaDB/MySQL and PostgreSQL dialects
ban-sync/         BanSync plugin
```

`sync-core` is shared with the sibling plugin repo (a vendored copy); the plugin never touches a database API. They describe their data as an
`EntrySchema` (a key plus typed fields) and talk to a `SyncStore`
(`initialize`, `ping`, `fetchActive`, `publish`, `seedIfAbsent`).

## Adding another database

**Another SQL database that is reached over the network** (SQL Server, ...):
implement `ServerSqlDialect` (extend `AbstractSqlDialect`; you supply identifier
quoting, the key column type, the upsert/insert-if-absent syntax, the JDBC URL
and connection properties), add the driver dependency to
`sync-core/build.gradle.kts`, and register it in `StoreRegistry.withDefaults()`:

```java
.register(new SqlStoreProvider(new MyDialect(), Set.of("alias")))
```

**An embedded SQL database** (SQLite, ...): implement `SqlDialect` and write a
small `StoreProvider` that builds the JDBC URL and returns a `SqlStore`; see
`H2StoreProvider`.

**A non-SQL database**: implement `SyncStore` and a `StoreProvider`. A
provider's `type()` is both the `database-type` value and the config section it
reads. Register it the same way.

Finally add one test class extending `StoreContractTest` (about 20 lines, see
`H2StoreContractTest`). It runs the shared behavioural suite -- tombstones,
partial updates, seeding, case-sensitive keys, unicode, connection loss,
simultaneous startup -- against your backend.

## Testing

`./gradlew test` runs the unit tests and the H2 backend tests, which need no
server. The contract tests for the other databases run against real servers and
are skipped for any that is not configured:

| Variable | Meaning |
| --- | --- |
| `SYNC_TEST_MARIADB_HOST` (+ optional `_PORT`, `_DATABASE`, `_USER`, `_PASSWORD`) | enables the MariaDB/MySQL tests |
| `SYNC_TEST_POSTGRESQL_HOST` (same optional suffixes) | enables the PostgreSQL tests |
| `SYNC_TEST_MONGODB_URI` | enables the MongoDB tests |

Defaults: database `minecraft`, user `sync`, password `sync_pw`. CI starts all
three databases as service containers.

## Building

```
./gradlew shadowJar
```

produces `ban-sync/build/libs/BanSync-<version>.jar`. Pass
`-PreleaseVersion=1.2.3` to set the version.
