package dev.example.sync.store.sql;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

class MariaDbStoreContractTest extends AbstractSqlStoreContractTest {

    @Override
    protected String type() {
        return "mariadb";
    }

    @Override
    protected String defaultPort() {
        return "3306";
    }

    @Override
    protected String jdbcUrl(String host, String port, String db) {
        return "jdbc:mariadb://" + host + ":" + port + "/" + db;
    }

    @Override
    protected String quoteChar() {
        return "`";
    }

    @Override
    protected void killOtherConnections(Connection admin) throws Exception {
        List<Long> ids = new ArrayList<>();

        // KILL cannot take a subquery, so list the ids first.
        try (Statement s = admin.createStatement(); ResultSet rs
                = s.executeQuery(
                        "SELECT id FROM information_schema.processlist "
                        + "WHERE user = SUBSTRING_INDEX(USER(), '@', 1) "
                        + "AND id <> CONNECTION_ID()"
                )) {
            while (rs.next()) {
                ids.add(rs.getLong(1));
            }
        }

        try (Statement s = admin.createStatement()) {
            for (long id : ids) {
                s.execute("KILL " + id);
            }
        }
    }
}
