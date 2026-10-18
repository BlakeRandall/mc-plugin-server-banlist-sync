package dev.example.sync.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

class StoreRegistryTest {

    private static final EntrySchema SCHEMA
            = EntrySchema.builder("things", "id").build();

    private static StoreSettings settings(Object... pairs) {
        Map<String, Object> raw = new java.util.LinkedHashMap<>();

        for (int i = 0; i < pairs.length; i += 2) {
            raw.put((String) pairs[i], pairs[i + 1]);
        }

        return StoreSettings.fromFlat(raw);
    }

    @Test
    void builtInBackendsAreRegistered() {
        assertEquals(
                Set.of("h2", "mongodb", "mariadb", "postgresql"),
                StoreRegistry.withDefaults().supportedTypes()
        );
    }

    @Test
    void unknownTypeListsTheSupportedOnes() {
        StoreException exception = assertThrows(
                StoreException.class,
                () -> StoreRegistry.withDefaults().create(
                        settings("database-type", "oracle"),
                        SCHEMA
                )
        );

        assertTrue(exception.getMessage().contains("oracle"));
        assertTrue(exception.getMessage().contains("postgresql"));
    }

    @Test
    void missingTypeDefaultsToEmbeddedH2() throws Exception {
        java.nio.file.Path dir
                = java.nio.file.Files.createTempDirectory("registry-test");

        try (SyncStore store = StoreRegistry.withDefaults().create(
                settings("data-directory", dir.toString()),
                SCHEMA
        )) {
            assertEquals("h2", store.type());
            store.initialize();
            store.ping();
        }
    }

    @Test
    void aliasesResolveToTheCanonicalSection() {
        // "mysql" is an alias of mariadb and so reads the mariadb section.
        StoreException exception = assertThrows(
                StoreException.class,
                () -> StoreRegistry.withDefaults().create(
                        settings(
                                "database-type", "MySQL",
                                "mariadb.username", "u",
                                "mariadb.password", "CHANGE_ME"
                        ),
                        SCHEMA
                )
        );

        assertTrue(exception.getMessage().contains("mariadb.password"));
    }

    @Test
    void customBackendsPlugInWithoutTouchingExistingCode() throws Exception {
        AtomicReference<StoreSettings> received = new AtomicReference<>();

        SyncStore fake = new SyncStore() {
            public String type() {
                return "fake";
            }

            public void initialize() {
            }

            public void ping() {
            }

            public List<SyncEntry> fetchActive(int batchSize) {
                return List.of();
            }

            public void publish(String k, Map<String, Object> f, boolean a,
                    String by, String src) {
            }

            public void seedIfAbsent(Collection<SyncEntry> e, int b,
                    String by, String src) {
            }

            public void close() {
            }
        };

        StoreRegistry registry = StoreRegistry.withDefaults()
                .register(new StoreProvider() {
                    public String type() {
                        return "fake";
                    }

                    public Set<String> aliases() {
                        return Set.of("fk");
                    }

                    public SyncStore create(StoreSettings s, EntrySchema sc) {
                        received.set(s);
                        return fake;
                    }
                });

        assertTrue(registry.supportedTypes().contains("fake"));

        SyncStore created = registry.create(
                settings("database-type", "FK", "fake.answer", 42),
                SCHEMA
        );

        assertSame(fake, created);
        assertEquals(42, received.get().getInt("answer", 0));
    }

    @Test
    void duplicateRegistrationIsRejected() {
        StoreRegistry registry = StoreRegistry.withDefaults();

        assertThrows(
                IllegalArgumentException.class,
                () -> registry.register(new StoreProvider() {
                    public String type() {
                        return "mysql"; // already an alias of mariadb
                    }

                    public SyncStore create(StoreSettings s, EntrySchema sc) {
                        return null;
                    }
                })
        );
    }
}
