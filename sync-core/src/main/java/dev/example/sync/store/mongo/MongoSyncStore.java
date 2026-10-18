package dev.example.sync.store.mongo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import com.mongodb.client.model.BulkWriteOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.Projections;
import com.mongodb.client.model.UpdateOneModel;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.WriteModel;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;

import org.bson.Document;
import org.bson.conversions.Bson;

import dev.example.sync.store.EntryMeta;
import dev.example.sync.store.EntrySchema;
import dev.example.sync.store.FieldDef;
import dev.example.sync.store.FieldType;
import dev.example.sync.store.StoreException;
import dev.example.sync.store.SyncEntry;
import dev.example.sync.store.SyncStore;

/**
 * {@link SyncStore} backed by a MongoDB collection.
 *
 * <p>
 * The key and fields sit at the top level of each document under their schema
 * names, timestamps are BSON dates and {@code revision} is a 64-bit integer.
 */
public final class MongoSyncStore implements SyncStore {

    private final MongoClient client;
    private final MongoCollection<Document> collection;
    private final EntrySchema schema;

    public MongoSyncStore(
            MongoClient client,
            MongoCollection<Document> collection,
            EntrySchema schema
    ) {
        this.client = client;
        this.collection = collection;
        this.schema = schema;
    }

    @Override
    public String type() {
        return "mongodb";
    }

    @Override
    public void initialize() throws StoreException {
        try {
            collection.createIndex(
                    Indexes.ascending(schema.keyField()),
                    new IndexOptions()
                            .unique(true)
                            .name("unique_" + schema.keyField())
            );

            collection.createIndex(
                    Indexes.ascending(EntryMeta.ACTIVE),
                    new IndexOptions().name("active_lookup")
            );
        } catch (MongoException exception) {
            throw failure("initialize indexes", exception);
        }
    }

    @Override
    public void ping() throws StoreException {
        try {
            collection.find().limit(1).first();
        } catch (MongoException exception) {
            throw failure("ping", exception);
        }
    }

    @Override
    public List<SyncEntry> fetchActive(int batchSize) throws StoreException {
        List<String> projected = new ArrayList<>();
        projected.add(schema.keyField());

        for (FieldDef field : schema.fields()) {
            projected.add(field.name());
        }

        List<SyncEntry> result = new ArrayList<>();

        try (MongoCursor<Document> cursor = collection
                .find(Filters.eq(EntryMeta.ACTIVE, true))
                .projection(Projections.fields(
                        Projections.include(projected),
                        Projections.excludeId()
                ))
                .batchSize(Math.max(1, batchSize))
                .iterator()) {

            while (cursor.hasNext()) {
                Document document = cursor.next();
                Object key = document.get(schema.keyField());

                if (key == null) {
                    continue;
                }

                Map<String, Object> fields = new LinkedHashMap<>();

                for (FieldDef field : schema.fields()) {
                    fields.put(
                            field.name(),
                            fromMongo(field, document.get(field.name()))
                    );
                }

                result.add(new SyncEntry(key.toString(), fields));
            }
        } catch (MongoException exception) {
            throw failure("read active entries", exception);
        }

        return result;
    }

    @Override
    public void publish(
            String key,
            Map<String, Object> fields,
            boolean active,
            String changedBy,
            String changeSource
    ) throws StoreException {
        List<Bson> updates = new ArrayList<>();

        fields.forEach((name, value) -> updates.add(
                Updates.set(name, toMongo(schema.requireField(name), value))
        ));

        updates.add(Updates.set(EntryMeta.ACTIVE, active));
        updates.add(Updates.set(EntryMeta.CHANGED_BY, changedBy));
        updates.add(Updates.set(EntryMeta.CHANGE_SOURCE, changeSource));
        updates.add(Updates.currentDate(EntryMeta.UPDATED_AT));
        updates.add(Updates.inc(EntryMeta.REVISION, 1L));

        try {
            collection.updateOne(
                    Filters.eq(schema.keyField(), key),
                    Updates.combine(updates),
                    new UpdateOptions().upsert(true)
            );
        } catch (MongoException exception) {
            throw failure("publish " + key, exception);
        }
    }

    @Override
    public void seedIfAbsent(
            Collection<SyncEntry> entries,
            int batchSize,
            String changedBy,
            String changeSource
    ) throws StoreException {
        int flushAt = Math.max(1, batchSize);
        List<WriteModel<Document>> batch = new ArrayList<>(flushAt);

        try {
            for (SyncEntry entry : entries) {
                List<Bson> updates = new ArrayList<>();

                updates.add(
                        Updates.setOnInsert(schema.keyField(), entry.key())
                );

                for (FieldDef field : schema.fields()) {
                    updates.add(Updates.setOnInsert(
                            field.name(),
                            toMongo(field, entry.fields().get(field.name()))
                    ));
                }

                updates.add(Updates.setOnInsert(EntryMeta.ACTIVE, true));
                updates.add(
                        Updates.setOnInsert(EntryMeta.CHANGED_BY, changedBy)
                );
                updates.add(Updates.setOnInsert(
                        EntryMeta.CHANGE_SOURCE,
                        changeSource
                ));
                updates.add(
                        Updates.setOnInsert(EntryMeta.UPDATED_AT, new Date())
                );
                updates.add(Updates.setOnInsert(EntryMeta.REVISION, 1L));

                batch.add(new UpdateOneModel<Document>(
                        Filters.eq(schema.keyField(), entry.key()),
                        Updates.combine(updates),
                        new UpdateOptions().upsert(true)
                ));

                if (batch.size() >= flushAt) {
                    collection.bulkWrite(
                            batch,
                            new BulkWriteOptions().ordered(false)
                    );
                    batch.clear();
                }
            }

            if (!batch.isEmpty()) {
                collection.bulkWrite(
                        batch,
                        new BulkWriteOptions().ordered(false)
                );
            }
        } catch (MongoException exception) {
            throw failure("seed entries", exception);
        }
    }

    @Override
    public void close() {
        client.close();
    }

    private static Object toMongo(FieldDef field, Object value) {
        if (value == null) {
            return null;
        }

        if (field.type() == FieldType.EPOCH_MILLIS) {
            return new Date(((Number) value).longValue());
        }

        return value.toString();
    }

    private static Object fromMongo(FieldDef field, Object value) {
        if (value == null) {
            return null;
        }

        if (field.type() == FieldType.EPOCH_MILLIS) {
            if (value instanceof Date date) {
                return Long.valueOf(date.getTime());
            }

            if (value instanceof Number number) {
                return Long.valueOf(number.longValue());
            }

            return null;
        }

        return value.toString();
    }

    private static StoreException failure(
            String action,
            MongoException exception
    ) {
        return new StoreException(
                "mongodb: failed to " + action + ": "
                + exception.getMessage(),
                exception
        );
    }
}
