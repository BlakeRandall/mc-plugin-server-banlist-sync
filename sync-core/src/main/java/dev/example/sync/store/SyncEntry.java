package dev.example.sync.store;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One record exchanged with a {@link SyncStore}: its key plus the
 * plugin-defined field values. Bookkeeping fields are handled by the store.
 *
 * <p>
 * Values are {@code String} for the text types and {@code Long} for
 * {@link FieldType#EPOCH_MILLIS}; {@code null} is allowed.
 */
public record SyncEntry(String key, Map<String, Object> fields) {

    public SyncEntry {
        if (key == null) {
            throw new IllegalArgumentException("Entry key must not be null");
        }

        fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    public String getString(String name) {
        Object value = fields.get(name);

        return value == null ? null : value.toString();
    }

    public Long getLong(String name) {
        Object value = fields.get(name);

        return value instanceof Number number ? number.longValue() : null;
    }
}
