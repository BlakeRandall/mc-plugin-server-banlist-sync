package dev.example.sync.store;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Read-only, Bukkit-independent view of the plugin configuration.
 *
 * <p>
 * Values are held as a flat map keyed by dotted path ({@code mariadb.host}).
 * Build one from Bukkit with
 * {@code StoreSettings.fromFlat(getConfig().getValues(true))}.
 */
public final class StoreSettings {

    /**
     * Root setting naming the plugin's data folder. The registry makes it
     * visible inside every provider's section, so file-based backends can
     * resolve relative paths.
     */
    public static final String DATA_DIRECTORY = "data-directory";

    private final Map<String, Object> values;

    private StoreSettings(Map<String, Object> values) {
        this.values = values;
    }

    /**
     * Builds settings from a flat path-to-value map. Only scalar values
     * (strings, numbers, booleans) are kept; configuration sections and other
     * object values are ignored.
     */
    public static StoreSettings fromFlat(Map<String, ?> raw) {
        Map<String, Object> copy = new LinkedHashMap<>();

        raw.forEach((key, value) -> {
            if (value instanceof String
                    || value instanceof Number
                    || value instanceof Boolean) {
                copy.put(key, value);
            }
        });

        return new StoreSettings(copy);
    }

    /**
     * @return the settings under {@code name.}, with that prefix removed
     */
    public StoreSettings section(String name) {
        String prefix = name + ".";
        Map<String, Object> scoped = new LinkedHashMap<>();

        values.forEach((key, value) -> {
            if (key.startsWith(prefix)) {
                scoped.put(key.substring(prefix.length()), value);
            }
        });

        return new StoreSettings(scoped);
    }

    /**
     * @return a copy with one more value
     */
    public StoreSettings with(String key, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(values);
        copy.put(key, value);

        return new StoreSettings(copy);
    }

    public String getString(String key, String defaultValue) {
        Object value = values.get(key);

        return value == null ? defaultValue : value.toString().trim();
    }

    public int getInt(String key, int defaultValue) {
        Object value = values.get(key);

        if (value instanceof Number number) {
            return number.intValue();
        }

        if (value instanceof String text) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }

        return defaultValue;
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        Object value = values.get(key);

        if (value instanceof Boolean flag) {
            return flag;
        }

        if (value instanceof String text) {
            return Boolean.parseBoolean(text.trim());
        }

        return defaultValue;
    }

    /**
     * @return all values under {@code prefix.} as strings, keyed by the
     * remainder of the path
     */
    public Map<String, String> getStringMap(String prefix) {
        Map<String, String> result = new LinkedHashMap<>();

        section(prefix).values.forEach(
                (key, value) -> result.put(key, value.toString())
        );

        return result;
    }
}
