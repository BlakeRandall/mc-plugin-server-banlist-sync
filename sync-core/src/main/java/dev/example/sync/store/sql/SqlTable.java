package dev.example.sync.store.sql;

import java.util.ArrayList;
import java.util.List;

import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.EntryMeta;
import dev.example.sync.store.FieldDef;

/**
 * Physical SQL layout derived from an {@link EntrySchema}.
 *
 * <p>
 * Column names are the snake_case form of the field names
 * ({@code expiresAt} becomes {@code expires_at}) so they are pleasant to query
 * by hand and need no case-sensitive quoting rules.
 */
public record SqlTable(String name, EntrySchema schema) {

    public static final String ACTIVE = column(EntryMeta.ACTIVE);
    public static final String CHANGED_BY = column(EntryMeta.CHANGED_BY);
    public static final String CHANGE_SOURCE
            = column(EntryMeta.CHANGE_SOURCE);
    public static final String UPDATED_AT = column(EntryMeta.UPDATED_AT);
    public static final String REVISION = column(EntryMeta.REVISION);

    public SqlTable {
        EntrySchema.requireValidStoreName(name);
    }

    public static String column(String fieldName) {
        StringBuilder result = new StringBuilder(fieldName.length() + 4);

        for (char c : fieldName.toCharArray()) {
            if (Character.isUpperCase(c)) {
                result.append('_').append(Character.toLowerCase(c));
            } else {
                result.append(c);
            }
        }

        return result.toString();
    }

    public String keyColumn() {
        return column(schema.keyField());
    }

    /**
     * @return columns of the plugin-defined fields, in schema order
     */
    public List<String> fieldColumns() {
        List<String> columns = new ArrayList<>(schema.fields().size());

        for (FieldDef field : schema.fields()) {
            columns.add(column(field.name()));
        }

        return columns;
    }
}
