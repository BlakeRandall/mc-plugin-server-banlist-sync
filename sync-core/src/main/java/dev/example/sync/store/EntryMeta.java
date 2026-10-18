package dev.example.sync.store;

import java.util.Set;

/**
 * Bookkeeping fields every store maintains on every entry. Schemas must not
 * declare fields with these names.
 */
public final class EntryMeta {

    public static final String ACTIVE = "active";
    public static final String CHANGED_BY = "changedBy";
    public static final String CHANGE_SOURCE = "changeSource";
    public static final String UPDATED_AT = "updatedAt";
    public static final String REVISION = "revision";

    public static final Set<String> RESERVED = Set.of(
            ACTIVE,
            CHANGED_BY,
            CHANGE_SOURCE,
            UPDATED_AT,
            REVISION
    );

    private EntryMeta() {
    }
}
