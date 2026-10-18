package dev.example.sync.store;

/**
 * A single user-defined field of an entry.
 */
public record FieldDef(String name, FieldType type) {

    public FieldDef {
        EntrySchema.requireValidName(name);

        if (type == null) {
            throw new IllegalArgumentException("Field type must not be null");
        }
    }
}
