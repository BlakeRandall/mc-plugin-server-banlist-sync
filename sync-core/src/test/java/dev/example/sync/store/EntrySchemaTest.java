package dev.example.sync.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EntrySchemaTest {

    @Test
    void buildsSchemaAndLooksUpFields() {
        EntrySchema schema = EntrySchema.builder("shared_bans", "key")
                .field("type", FieldType.SHORT_TEXT)
                .field("expiresAt", FieldType.EPOCH_MILLIS)
                .build();

        assertEquals("key", schema.keyField());
        assertEquals(2, schema.fields().size());
        assertNotNull(schema.field("expiresAt"));
        assertNull(schema.field("nope"));
        assertThrows(
                IllegalArgumentException.class,
                () -> schema.requireField("nope")
        );
    }

    @Test
    void rejectsReservedAndDuplicateNames() {
        assertThrows(
                IllegalArgumentException.class,
                () -> EntrySchema.builder("t", "key")
                        .field("active", FieldType.SHORT_TEXT)
                        .build()
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> EntrySchema.builder("t", "key")
                        .field("a", FieldType.SHORT_TEXT)
                        .field("a", FieldType.SHORT_TEXT)
                        .build()
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> EntrySchema.builder("t", "key")
                        .field("key", FieldType.SHORT_TEXT)
                        .build()
        );
    }

    @Test
    void rejectsNamesThatCouldInjectSql() {
        assertThrows(
                IllegalArgumentException.class,
                () -> EntrySchema.builder("bans; DROP TABLE x", "key").build()
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> EntrySchema.builder("t", "key")
                        .field("a\"b", FieldType.SHORT_TEXT)
                        .build()
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> EntrySchema.requireValidStoreName("1table")
        );
    }

    @Test
    void entryCopiesFieldsDefensively() {
        java.util.Map<String, Object> fields = new java.util.HashMap<>();
        fields.put("a", "x");
        fields.put("n", null);

        SyncEntry entry = new SyncEntry("k", fields);
        fields.put("a", "changed");

        assertEquals("x", entry.getString("a"));
        assertNull(entry.getLong("n"));
        assertNull(entry.getString("missing"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> entry.fields().put("b", "y")
        );
    }
}
