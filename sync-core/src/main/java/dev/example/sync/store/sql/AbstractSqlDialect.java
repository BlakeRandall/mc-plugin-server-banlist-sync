package dev.example.sync.store.sql;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import dev.example.sync.store.FieldDef;
import dev.example.sync.store.FieldType;

/**
 * Shared SQL text generation. Subclasses supply identifier quoting, column
 * types and the conflict-handling syntax.
 */
public abstract class AbstractSqlDialect implements SqlDialect {

    /**
     * @return column definition type for the key, without NOT NULL
     */
    protected abstract String keyColumnType();

    /**
     * @return text appended after the closing parenthesis of CREATE TABLE
     */
    protected String tableOptions() {
        return "";
    }

    /**
     * @return extra definitions placed inside CREATE TABLE after the primary
     * key (for databases that define indexes inline)
     */
    protected List<String> inlineIndexes(SqlTable table) {
        return List.of();
    }

    /**
     * @return statements run after CREATE TABLE (for databases that create
     * indexes separately)
     */
    protected List<String> postCreateStatements(SqlTable table) {
        return List.of();
    }

    protected String columnType(FieldType type) {
        return switch (type) {
            case SHORT_TEXT ->
                "VARCHAR(255)";
            case LONG_TEXT ->
                "TEXT";
            case EPOCH_MILLIS ->
                "BIGINT";
        };
    }

    @Override
    public List<String> createSchemaStatements(SqlTable table) {
        List<String> columns = new ArrayList<>();

        columns.add(
                quote(table.keyColumn()) + " " + keyColumnType() + " NOT NULL"
        );

        for (FieldDef field : table.schema().fields()) {
            columns.add(
                    quote(SqlTable.column(field.name()))
                    + " " + columnType(field.type()) + " NULL"
            );
        }

        columns.add(quote(SqlTable.ACTIVE) + " BOOLEAN NOT NULL");
        columns.add(quote(SqlTable.CHANGED_BY) + " VARCHAR(64) NULL");
        columns.add(quote(SqlTable.CHANGE_SOURCE) + " VARCHAR(64) NULL");
        columns.add(quote(SqlTable.UPDATED_AT) + " BIGINT NOT NULL");
        columns.add(quote(SqlTable.REVISION) + " BIGINT NOT NULL");
        columns.add("PRIMARY KEY (" + quote(table.keyColumn()) + ")");
        columns.addAll(inlineIndexes(table));

        List<String> statements = new ArrayList<>();

        statements.add(
                "CREATE TABLE IF NOT EXISTS " + quote(table.name())
                + " (" + String.join(", ", columns) + ")"
                + tableOptions()
        );

        statements.addAll(postCreateStatements(table));

        return Collections.unmodifiableList(statements);
    }

    /**
     * @return {@code INSERT INTO t (key, fields..., bookkeeping...) VALUES
     * (?, ..., 1)} without any conflict clause
     */
    protected String insertPrefix(SqlTable table, List<String> fieldColumns) {
        List<String> columns = new ArrayList<>();

        columns.add(table.keyColumn());
        columns.addAll(fieldColumns);
        columns.add(SqlTable.ACTIVE);
        columns.add(SqlTable.CHANGED_BY);
        columns.add(SqlTable.CHANGE_SOURCE);
        columns.add(SqlTable.UPDATED_AT);
        columns.add(SqlTable.REVISION);

        // Every column is a parameter except the trailing revision literal.
        String placeholders = columns.stream()
                .limit(columns.size() - 1L)
                .map(column -> "?")
                .collect(Collectors.joining(", "));

        return "INSERT INTO " + quote(table.name())
                + " (" + quoteAll(columns) + ")"
                + " VALUES (" + placeholders + ", 1)";
    }

    /**
     * @return bookkeeping assignments shared by every upsert, as
     * {@code column = <value expression>} fragments produced by the supplied
     * function from a column name to that column's "incoming value"
     * expression
     */
    protected List<String> bookkeepingAssignments(
            java.util.function.UnaryOperator<String> incoming
    ) {
        List<String> assignments = new ArrayList<>();

        for (String column : List.of(
                SqlTable.ACTIVE,
                SqlTable.CHANGED_BY,
                SqlTable.CHANGE_SOURCE,
                SqlTable.UPDATED_AT
        )) {
            assignments.add(quote(column) + " = " + incoming.apply(column));
        }

        return assignments;
    }

    protected String quoteAll(List<String> identifiers) {
        return identifiers.stream()
                .map(this::quote)
                .collect(Collectors.joining(", "));
    }

    /**
     * Brackets IPv6 literals so they are valid in a JDBC URL authority.
     */
    protected static String urlHost(String host) {
        if (host.contains(":") && !host.startsWith("[")) {
            return "[" + host + "]";
        }

        return host;
    }

    protected static String urlPathSegment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20");
    }
}
