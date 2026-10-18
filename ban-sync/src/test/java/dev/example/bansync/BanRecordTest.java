package dev.example.bansync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.example.sync.store.FieldDef;
import dev.example.sync.store.FieldType;
import dev.example.sync.store.SyncEntry;

class BanRecordTest {

    private static final String UUID_TEXT
            = "123e4567-e89b-12d3-a456-426614174000";

    private static BanRecord player(String reason, Long expiresAt) {
        return new BanRecord(
                "PLAYER:" + UUID_TEXT, "PLAYER", "ExamplePlayer", UUID_TEXT,
                reason, "Moderator", expiresAt
        );
    }

    @Test
    void schemaDefinesTheSharedLayout() {
        assertEquals("key", BanRecord.SCHEMA.keyField());
        assertEquals("shared_bans", BanRecord.SCHEMA.defaultName());
        assertEquals(
                List.of("type", "target", "uuid", "reason", "source",
                        "expiresAt"),
                BanRecord.SCHEMA.fields().stream().map(FieldDef::name).toList()
        );
        assertEquals(
                FieldType.EPOCH_MILLIS,
                BanRecord.SCHEMA.field("expiresAt").type()
        );
    }

    @Test
    void roundTripsThroughAStoreEntry() {
        BanRecord original = player("griefing", 1_800_000_000_000L);

        assertEquals(original, BanRecord.fromEntry(original.toEntry()));
    }

    @Test
    void ipBansRoundTripWithEmptyUuidAndNoExpiry() {
        BanRecord ip = new BanRecord(
                "IP:10.0.0.1", "IP", "10.0.0.1", "", "spam", "console", null
        );

        BanRecord back = BanRecord.fromEntry(ip.toEntry());

        assertEquals(ip, back);
        assertNull(back.expiresAt());
    }

    @Test
    void missingOptionalTextBecomesEmpty() {
        BanRecord back = BanRecord.fromEntry(new SyncEntry(
                "IP:1.1.1.1",
                java.util.Map.of("type", "IP", "target", "1.1.1.1")
        ));

        assertEquals("", back.uuid());
        assertEquals("", back.reason());
        assertEquals("", back.source());
    }

    @Test
    void signatureDetectsRealChangesOnly() {
        assertEquals(
                player("a", 1L).signature(),
                player("a", 1L).signature()
        );
        assertNotEquals(
                player("a", 1L).signature(),
                player("b", 1L).signature()
        );
        assertNotEquals(
                player("a", 1L).signature(),
                player("a", 2L).signature()
        );
    }
}
