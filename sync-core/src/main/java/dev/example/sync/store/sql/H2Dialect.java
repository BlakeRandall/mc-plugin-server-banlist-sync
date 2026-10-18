package dev.example.sync.store.sql;

import java.sql.Driver;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import dev.example.sync.store.FieldDef;
import dev.example.sync.store.FieldType;

/**
 * H2 (embedded, file based).
 *
 * <p>
 * H2 has no {@code ON CONFLICT ... DO UPDATE}, so upserts use the standard
 * {@code MERGE ... USING}, which works in every H2 mode. Parameters inside the
 * {@code VALUES} row are cast explicitly because H2 cannot infer their types.
 */
public final class H2Dialect extends AbstractSqlDialect {

    private static final String TEXT_TYPE = "VARCHAR(1000000)";

    @Override
    public String name() {
        return "h2";
    }

    @Override
    public Driver driver() {
        return new org.h2.Driver();
    }

    @Override
    public String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    @Override
    public int schemaCreationRetryCount() {
        return 8;
    }

    @Override
    public boolean isConcurrentSchemaCreationException(
            SQLException exception
    ) {
        Throwable cause = exception;

        while (cause != null) {
            if (cause instanceof RuntimeException
                    && cause.getMessage() != null
                    && cause.getMessage().contains("object already exists")) {
                return true;
            }

            cause = cause.getCause();
        }

        return false;
    }

    @Override
    protected String keyColumnType() {
        return "VARCHAR(255)";
    }

    @Override
    protected String columnType(FieldType type) {
        return type == FieldType.LONG_TEXT ? TEXT_TYPE : super.columnType(type);
    }

    @Override
    protected List<String> postCreateStatements(SqlTable table) {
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
            assignments.add(quote(column) + " = s." + quote(column));
        }

        assignments.addAll(bookkeepingAssignments(
                column -> "s." + quote(column)
        ));

        assignments.add(
                quote(SqlTable.REVISION) + " = t." + quote(SqlTable.REVISION)
                + " + 1"
        );

        return merge(table, fieldColumns)
                + " WHEN MATCHED THEN UPDATE SET "
                + String.join(", ", assignments)
                + insertClause(table, fieldColumns);
    }

    @Override
    public String insertIfAbsentStatement(SqlTable table) {
        List<String> fieldColumns = table.fieldColumns();

        return merge(table, fieldColumns) + insertClause(table, fieldColumns);
    }

    /**
     * @return {@code MERGE INTO t USING (VALUES (...)) AS s (...) ON ...}
     */
    private String merge(SqlTable table, List<String> fieldColumns) {
        List<String> columns = new ArrayList<>();
        List<String> casts = new ArrayList<>();

        columns.add(table.keyColumn());
        casts.add("CAST(? AS " + keyColumnType() + ")");

        for (String column : fieldColumns) {
            columns.add(column);
            casts.add("CAST(? AS " + typeOf(table, column) + ")");
        }

        columns.add(SqlTable.ACTIVE);
        casts.add("CAST(? AS BOOLEAN)");
        columns.add(SqlTable.CHANGED_BY);
        casts.add("CAST(? AS VARCHAR(64))");
        columns.add(SqlTable.CHANGE_SOURCE);
        casts.add("CAST(? AS VARCHAR(64))");
        columns.add(SqlTable.UPDATED_AT);
        casts.add("CAST(? AS BIGINT)");

        return "MERGE INTO " + quote(table.name()) + " AS t"
                + " USING (VALUES (" + String.join(", ", casts) + ")) AS s ("
                + quoteAll(columns) + ")"
                + " ON t." + quote(table.keyColumn())
                + " = s." + quote(table.keyColumn());
    }

    private String insertClause(SqlTable table, List<String> fieldColumns) {
        List<String> columns = new ArrayList<>();
        columns.add(table.keyColumn());
        columns.addAll(fieldColumns);
        columns.add(SqlTable.ACTIVE);
        columns.add(SqlTable.CHANGED_BY);
        columns.add(SqlTable.CHANGE_SOURCE);
        columns.add(SqlTable.UPDATED_AT);

        List<String> values = new ArrayList<>();

        for (String column : columns) {
            values.add("s." + quote(column));
        }

        columns.add(SqlTable.REVISION);
        values.add("1");

        return " WHEN NOT MATCHED THEN INSERT (" + quoteAll(columns)
                + ") VALUES (" + String.join(", ", values) + ")";
    }

    private String typeOf(SqlTable table, String column) {
        for (FieldDef field : table.schema().fields()) {
            if (SqlTable.column(field.name()).equals(column)) {
                return columnType(field.type());
            }
        }

        throw new IllegalArgumentException("Unknown column: " + column);
    }
}
