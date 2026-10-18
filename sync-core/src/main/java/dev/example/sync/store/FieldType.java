package dev.example.sync.store;

/**
 * Portable column types. Each backend decides how to physically store them.
 *
 * <ul>
 * <li>{@link #SHORT_TEXT}: strings up to 255 characters (VARCHAR / BSON
 * string).</li>
 * <li>{@link #LONG_TEXT}: unbounded strings (TEXT / BSON string).</li>
 * <li>{@link #EPOCH_MILLIS}: a point in time as epoch milliseconds
 * ({@code Long} in Java; BIGINT in SQL; BSON date in MongoDB).</li>
 * </ul>
 */
public enum FieldType {
    SHORT_TEXT,
    LONG_TEXT,
    EPOCH_MILLIS
}
