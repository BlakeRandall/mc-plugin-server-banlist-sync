package dev.example.sync.store;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Describes the shape of the records a plugin synchronizes.
 *
 * <p>
 * Every entry has a unique string key (stored under {@link #keyField()}), a
 * set of plugin-defined {@link #fields()}, and the bookkeeping fields from
 * {@link EntryMeta}. Backends derive their physical layout (MongoDB documents,
 * SQL tables) from this description, so a plugin never touches a database API
 * directly.
 *
 * @param defaultName collection/table name used when the config does not
 * override it
 * @param keyField name of the unique key field
 * @param fields plugin-defined fields, in a stable order
 */
public record EntrySchema(
        String defaultName,
        String keyField,
        List<FieldDef> fields
        ) {

    private static final Pattern FIELD_NAME
            = Pattern.compile("[a-z][A-Za-z0-9]{0,63}");

    private static final Pattern STORE_NAME
            = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");

    public EntrySchema {
        requireValidStoreName(defaultName);
        requireValidName(keyField);

        fields = List.copyOf(fields);

        Set<String> seen = new HashSet<>();
        seen.add(keyField);

        for (FieldDef field : fields) {
            if (!seen.add(field.name())) {
                throw new IllegalArgumentException(
                        "Duplicate field name: " + field.name()
                );
            }
        }
    }

    public static Builder builder(String defaultName, String keyField) {
        return new Builder(defaultName, keyField);
    }

    /**
     * @return the field with the given name, or {@code null}
     */
    public FieldDef field(String name) {
        for (FieldDef field : fields) {
            if (field.name().equals(name)) {
                return field;
            }
        }

        return null;
    }

    public FieldDef requireField(String name) {
        FieldDef field = field(name);

        if (field == null) {
            throw new IllegalArgumentException(
                    "Unknown field '" + name + "' for schema with key '"
                    + keyField + "'"
            );
        }

        return field;
    }

    static void requireValidName(String name) {
        if (name == null || !FIELD_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException(
                    "Invalid field name '" + name
                    + "': use lowerCamelCase letters and digits only"
            );
        }

        if (EntryMeta.RESERVED.contains(name)) {
            throw new IllegalArgumentException(
                    "Field name '" + name + "' is reserved"
            );
        }
    }

    /**
     * Validates a collection/table name. Names end up in SQL identifiers, so
     * only plain identifiers are accepted.
     */
    public static String requireValidStoreName(String name) {
        if (name == null || !STORE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException(
                    "Invalid collection/table name '" + name
                    + "': use letters, digits and underscores only, and do "
                    + "not start with a digit"
            );
        }

        return name;
    }

    public static final class Builder {

        private final String defaultName;
        private final String keyField;
        private final List<FieldDef> fields = new ArrayList<>();

        private Builder(String defaultName, String keyField) {
            this.defaultName = defaultName;
            this.keyField = keyField;
        }

        public Builder field(String name, FieldType type) {
            fields.add(new FieldDef(name, type));
            return this;
        }

        public EntrySchema build() {
            return new EntrySchema(defaultName, keyField, fields);
        }
    }
}
