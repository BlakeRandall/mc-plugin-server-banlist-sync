package dev.example.bansync;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;

import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import dev.example.sync.store.StoreException;
import dev.example.sync.store.StoreRegistry;
import dev.example.sync.store.StoreSettings;
import dev.example.sync.store.SyncEntry;
import dev.example.sync.store.SyncStore;

/**
 * Shares Paper's player and IP ban lists between servers through a database.
 *
 * <p>
 * Bukkit state is only touched on the main server thread. All database work
 * runs on one dedicated worker thread, through the backend-neutral
 * {@link SyncStore}; the concrete database is chosen by
 * {@code database-type} in config.yml.
 */
public final class BanSyncPlugin extends JavaPlugin {

    private final AtomicBoolean cycleRunning = new AtomicBoolean(false);
    private final AtomicLong lastSuccessfulSync = new AtomicLong(0L);
    private final StoreRegistry storeRegistry = StoreRegistry.withDefaults();

    private volatile Map<String, String> lastAppliedSharedSnapshot;
    private volatile String lastError = "Not connected yet";
    private volatile SyncStore store;
    private volatile boolean storeInitialized;

    private ExecutorService databaseExecutor;
    private BukkitTask pollTask;

    private String serverId;
    private int intervalSeconds;
    private boolean verbose;
    private String startupMode;
    private int dbBatchSize;
    private int applyBatchSize;
    private boolean syncPlayers;
    private boolean syncIps;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();

        databaseExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "BanSync-DB");
            thread.setDaemon(true);
            return thread;
        });

        connectStore();
        startPolling();

        getLogger().info(
                "BanSync enabled; initial sync will run shortly."
        );
    }

    @Override
    public void onDisable() {
        if (pollTask != null) {
            pollTask.cancel();
        }

        if (databaseExecutor != null) {
            databaseExecutor.shutdownNow();
        }

        SyncStore current = store;

        if (current != null) {
            current.close();
        }
    }

    private String loadOrCreateServerId() {
        String configuredId = getConfig()
                .getString("server-id", "")
                .trim();

        if (!configuredId.isEmpty()) {
            try {
                return UUID.fromString(configuredId).toString();
            } catch (IllegalArgumentException exception) {
                getLogger().warning(
                        "Invalid server-id in config.yml; generating a new ID."
                );
            }
        }

        String generatedId = UUID.randomUUID().toString();

        getConfig().set("server-id", generatedId);
        saveConfig();

        getLogger().info("Generated and saved server ID: " + generatedId);

        return generatedId;
    }

    private void loadSettings() {
        FileConfiguration config = getConfig();

        serverId = loadOrCreateServerId();

        intervalSeconds = Math.max(
                2,
                config.getInt("sync-interval-seconds", 5)
        );

        verbose = config.getBoolean("verbose-logging", true);

        startupMode = config.getString("startup-mode", "merge")
                .trim()
                .toLowerCase(Locale.ROOT);

        dbBatchSize = Math.max(
                100,
                config.getInt("db-batch-size", 1000)
        );

        applyBatchSize = Math.max(
                25,
                config.getInt("apply-batch-size", 200)
        );

        syncPlayers = config.getBoolean("sync-player-bans", true);
        syncIps = config.getBoolean("sync-ip-bans", true);

        if (!startupMode.equals("merge")) {
            getLogger().warning(
                    "Unknown startup-mode '" + startupMode
                    + "'; using merge."
            );
            startupMode = "merge";
        }
    }

    private StoreSettings storeSettings() {
        Map<String, Object> raw
                = new LinkedHashMap<>(getConfig().getValues(true));

        raw.put(
                StoreSettings.DATA_DIRECTORY,
                getDataFolder().getAbsolutePath()
        );

        return StoreSettings.fromFlat(raw);
    }

    /**
     * Creates the store selected by {@code database-type}. Never throws: on
     * failure the store stays {@code null} and is retried by the next sync
     * cycle.
     */
    private void connectStore() {
        SyncStore newStore = null;

        try {
            newStore = storeRegistry.create(
                    storeSettings(),
                    BanRecord.SCHEMA
            );

            SyncStore oldStore = store;

            store = newStore;
            storeInitialized = false;
            lastError = null;

            if (oldStore != null) {
                oldStore.close();
            }

            getLogger().info("Using the " + newStore.type() + " backend.");
        } catch (Exception exception) {
            SyncStore oldStore = store;

            store = null;
            lastError = exception.getMessage();

            if (oldStore != null) {
                oldStore.close();
            }

            getLogger().log(
                    Level.SEVERE,
                    "Database configuration error: "
                    + exception.getMessage(),
                    exception
            );
        }
    }


    private void startPolling() {
        if (pollTask != null) {
            pollTask.cancel();
        }

        long periodTicks = Math.max(
                40L,
                intervalSeconds * 20L
        );

        pollTask = Bukkit.getScheduler().runTaskTimer(
                this,
                this::beginSync,
                40L,
                periodTicks
        );
    }


    private void beginSync() {
        if (!cycleRunning.compareAndSet(false, true)) {
            return;
        }

        if (store == null) {
            connectStore();

            if (store == null) {
                cycleRunning.set(false);
                return;
            }
        }

        // Capture Bukkit state on the main server thread.
        Map<String, BanRecord> localSnapshot = currentBans();

        Map<String, String> baseline = lastAppliedSharedSnapshot == null
                ? null
                : new HashMap<>(lastAppliedSharedSnapshot);

        SyncStore db = store;

        try {
            databaseExecutor.execute(() -> {
                try {
                    if (!storeInitialized) {
                        db.initialize();
                        storeInitialized = true;
                    }

                    // Confirm database connectivity.
                    db.ping();

                    if (baseline == null && startupMode.equals("merge")) {
                        seedLocalBans(db, localSnapshot);
                    } else if (baseline != null) {
                        Set<String> keys = new HashSet<>(baseline.keySet());
                        keys.addAll(localSnapshot.keySet());

                        for (String key : keys) {
                            String previousSignature = baseline.get(key);
                            BanRecord localRecord = localSnapshot.get(key);

                            String currentSignature = localRecord == null
                                    ? null
                                    : localRecord.signature();

                            if (Objects.equals(
                                    previousSignature,
                                    currentSignature
                            )) {
                                continue;
                            }

                            if (localRecord == null) {
                                publishTombstone(
                                        db,
                                        key,
                                        "local-change"
                                );
                            } else {
                                publish(
                                        db,
                                        localRecord,
                                        true,
                                        "local-change"
                                );
                            }
                        }
                    }

                    Map<String, BanRecord> sharedActive
                            = fetchActiveBans(db);

                    Bukkit.getScheduler().runTask(this, ()
                            -> applySharedBans(sharedActive, () -> {
                                Map<String, String> applied = new HashMap<>();

                        sharedActive.forEach((key, record)
                                -> applied.put(
                                        key,
                                        record.signature()
                                )
                                );

                                lastAppliedSharedSnapshot = applied;
                                lastSuccessfulSync.set(
                                        System.currentTimeMillis()
                                );

                                lastError = null;
                                cycleRunning.set(false);
                            })
                    );
                } catch (Exception exception) {
                    // Re-create the schema on the next attempt; harmless if it
                    // exists, and heals a dropped table or a restored database.
                    storeInitialized = false;
                    lastError = exception.getMessage();

                    getLogger().log(
                            Level.WARNING,
                            "Database sync failed; local bans were not "
                            + "reconciled. Will retry. Cause: "
                            + exception.getMessage(),
                            exception
                    );

                    cycleRunning.set(false);
                }
            });
        } catch (RejectedExecutionException exception) {
            lastError = "Database executor is shutting down";
            cycleRunning.set(false);
        }
    }


    private Map<String, BanRecord> currentBans() {
        Map<String, BanRecord> result = new HashMap<>();

        if (syncPlayers) {
            BanList list = Bukkit.getBanList(BanList.Type.NAME);

            for (Object object : list.getBanEntries()) {
                org.bukkit.BanEntry entry
                        = (org.bukkit.BanEntry) object;

                String target = String.valueOf(entry.getTarget());
                UUID uuid;

                try {
                    uuid = UUID.fromString(target);
                } catch (IllegalArgumentException exception) {
                    OfflinePlayer player
                            = Bukkit.getOfflinePlayer(target);
                    uuid = player.getUniqueId();
                }

                String key = "PLAYER:" + uuid;

                result.put(
                        key,
                        new BanRecord(
                                key,
                                "PLAYER",
                                target,
                                uuid.toString(),
                                nullToEmpty(entry.getReason()),
                                nullToEmpty(entry.getSource()),
                                millis(entry.getExpiration())
                        )
                );
            }
        }

        if (syncIps) {
            BanList list = Bukkit.getBanList(BanList.Type.IP);

            for (Object object : list.getBanEntries()) {
                org.bukkit.BanEntry entry
                        = (org.bukkit.BanEntry) object;

                String target = String.valueOf(entry.getTarget());
                String key = "IP:" + target;

                result.put(
                        key,
                        new BanRecord(
                                key,
                                "IP",
                                target,
                                "",
                                nullToEmpty(entry.getReason()),
                                nullToEmpty(entry.getSource()),
                                millis(entry.getExpiration())
                        )
                );
            }
        }

        return result;
    }

    private void publish(
            SyncStore db,
            BanRecord record,
            boolean active,
            String source
    ) throws StoreException {
        db.publish(
                record.key(),
                record.fields(),
                active,
                serverId,
                source
        );

        if (verbose) {
            getLogger().info(
                    "Published "
                    + (active ? "ADD " : "REMOVE ")
                    + record.key()
                    + " to shared bans."
            );
        }
    }

    private void publishTombstone(
            SyncStore db,
            String key,
            String source
    ) throws StoreException {
        db.publish(key, Map.of(), false, serverId, source);

        if (verbose) {
            getLogger().info(
                    "Published REMOVE " + key + " to shared bans."
            );
        }
    }

    private Map<String, BanRecord> fetchActiveBans(SyncStore db)
            throws StoreException {
        Map<String, BanRecord> active = new HashMap<>();
        long now = System.currentTimeMillis();

        for (SyncEntry entry : db.fetchActive(dbBatchSize)) {
            String key = entry.key();
            String type = entry.getString("type");
            String target = entry.getString("target");

            if (type == null || target == null) {
                continue;
            }

            if (!type.equals(BanRecord.PLAYER)
                    && !type.equals(BanRecord.IP)) {
                getLogger().warning(
                        "Ignoring unknown ban type in database: "
                        + type + " (" + key + ")"
                );
                continue;
            }

            if (type.equals(BanRecord.PLAYER) && !syncPlayers) {
                continue;
            }

            if (type.equals(BanRecord.IP) && !syncIps) {
                continue;
            }

            Long expiration = entry.getLong("expiresAt");

            if (expiration != null && expiration <= now) {
                publishTombstone(db, key, "expired");
                continue;
            }

            if (type.equals(BanRecord.PLAYER)) {
                String uuid = nullToEmpty(entry.getString("uuid"));

                try {
                    UUID parsedUuid = UUID.fromString(uuid);

                    if (!key.equals("PLAYER:" + parsedUuid)) {
                        getLogger().warning(
                                "Ignoring inconsistent player-ban key: "
                                + key
                        );
                        continue;
                    }
                } catch (IllegalArgumentException exception) {
                    getLogger().warning(
                            "Ignoring malformed player-ban UUID: " + key
                    );
                    continue;
                }
            }

            active.put(key, BanRecord.fromEntry(entry));
        }

        return active;
    }


    private void applySharedBans(
            Map<String, BanRecord> shared,
            Runnable onSuccess
    ) {
        Map<String, BanRecord> local = currentBans();

        List<BanRecord> toAddOrUpdate = new ArrayList<>();
        List<String> toRemove = new ArrayList<>();

        for (Map.Entry<String, BanRecord> entry : shared.entrySet()) {
            String key = entry.getKey();
            BanRecord sharedRecord = entry.getValue();
            BanRecord localRecord = local.get(key);

            if (localRecord == null
                    || !Objects.equals(
                            localRecord.signature(),
                            sharedRecord.signature()
                    )) {
                toAddOrUpdate.add(sharedRecord);
            }
        }

        for (String key : local.keySet()) {
            if (!shared.containsKey(key)) {
                toRemove.add(key);
            }
        }

        List<Runnable> operations = new ArrayList<>(
                toAddOrUpdate.size() + toRemove.size()
        );

        for (BanRecord record : toAddOrUpdate) {
            operations.add(() -> applyBan(record));
        }

        for (String key : toRemove) {
            operations.add(() -> removeBan(key));
        }

        getLogger().info(
                "Ban reconciliation queued: add/update="
                + toAddOrUpdate.size()
                + ", remove="
                + toRemove.size()
        );

        applyBatch(operations, 0, onSuccess);
    }

    private void applyBan(BanRecord record) {
        Date expiration = record.expiresAt() == null
                ? null
                : new Date(record.expiresAt());

        if (record.type().equals("PLAYER") && syncPlayers) {
            UUID uuid = UUID.fromString(record.uuid());

            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            String name = player.getName();

            if (name == null || name.isBlank()) {
                name = record.target();
            }

            BanList list = Bukkit.getBanList(BanList.Type.NAME);

            list.pardon(name);
            list.pardon(uuid.toString());

            list.addBan(
                    name,
                    emptyToNull(record.reason()),
                    expiration,
                    emptyToNull(record.source())
            );
        } else if (record.type().equals("IP") && syncIps) {
            BanList list = Bukkit.getBanList(BanList.Type.IP);

            list.pardon(record.target());

            list.addBan(
                    record.target(),
                    emptyToNull(record.reason()),
                    expiration,
                    emptyToNull(record.source())
            );
        }
    }

    private void removeBan(String key) {
        if (key.startsWith("PLAYER:") && syncPlayers) {
            String uuid = key.substring("PLAYER:".length());
            String name = uuid;

            try {
                OfflinePlayer player = Bukkit.getOfflinePlayer(
                        UUID.fromString(uuid)
                );

                if (player.getName() != null
                        && !player.getName().isBlank()) {
                    name = player.getName();
                }
            } catch (IllegalArgumentException exception) {
                getLogger().warning(
                        "Cannot remove player ban with malformed UUID: "
                        + key
                );
                return;
            }

            BanList list = Bukkit.getBanList(BanList.Type.NAME);

            list.pardon(name);
            list.pardon(uuid);
        } else if (key.startsWith("IP:") && syncIps) {
            String ip = key.substring("IP:".length());

            Bukkit.getBanList(BanList.Type.IP).pardon(ip);
        }
    }

    private void applyBatch(
            List<Runnable> operations,
            int offset,
            Runnable onSuccess
    ) {
        try {
            int end = Math.min(
                    offset + applyBatchSize,
                    operations.size()
            );

            for (int i = offset; i < end; i++) {
                operations.get(i).run();
            }

            if (end < operations.size()) {
                Bukkit.getScheduler().runTask(
                        this,
                        () -> applyBatch(
                                operations,
                                end,
                                onSuccess
                        )
                );
            } else {
                onSuccess.run();
            }
        } catch (Exception exception) {
            lastError = exception.getMessage();
            cycleRunning.set(false);

            getLogger().log(
                    Level.WARNING,
                    "Ban batch failed; next sync will retry.",
                    exception
            );
        }
    }

    private void seedLocalBans(
            SyncStore db,
            Map<String, BanRecord> localSnapshot
    ) throws StoreException {
        List<SyncEntry> entries = new ArrayList<>(localSnapshot.size());

        for (BanRecord record : localSnapshot.values()) {
            entries.add(record.toEntry());
        }

        db.seedIfAbsent(entries, dbBatchSize, serverId, "startup-merge");

        getLogger().info(
                "Seeded local ban candidates: " + localSnapshot.size()
        );
    }


    private static Long millis(Date date) {
        return date == null ? null : date.getTime();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    public String statusText() {
        long last = lastSuccessfulSync.get();

        String age = last == 0L
                ? "never"
                : ((System.currentTimeMillis() - last) / 1000L)
                + "s ago";

        SyncStore current = store;

        return "backend="
                + (current == null ? "none" : current.type())
                + ", last-success="
                + age
                + ", interval="
                + intervalSeconds
                + "s, "
                + (lastError == null
                        ? "database=ok"
                        : "database/error=" + lastError);
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {
        if (!command.getName().equalsIgnoreCase("bansync")) {
            return false;
        }

        if (!sender.hasPermission("bansync.admin")) {
            sender.sendMessage(
                    "You do not have permission to use this command."
            );
            return true;
        }

        String subcommand = args.length == 0
                ? "status"
                : args[0].toLowerCase(Locale.ROOT);

        switch (subcommand) {
            case "status" ->
                sender.sendMessage(
                        "BanSync: " + statusText()
                );

            case "sync" -> {
                if (cycleRunning.get()) {
                    sender.sendMessage(
                            "BanSync: sync already running."
                    );
                } else {
                    Bukkit.getScheduler().runTask(
                            this,
                            this::beginSync
                    );
                    sender.sendMessage("BanSync: sync queued.");
                }
            }

            case "reload" -> {
                if (cycleRunning.get()) {
                    sender.sendMessage(
                            "BanSync: wait for the current sync "
                            + "to finish before reloading."
                    );
                    return true;
                }

                reloadConfig();
                loadSettings();
                connectStore();
                startPolling();

                sender.sendMessage(
                        "BanSync: configuration reloaded; "
                        + "database configuration valid: "
                        + (store != null)
                );
            }

            default ->
                sender.sendMessage(
                        "Usage: /bansync <sync|status|reload>"
                );
        }

        return true;
    }
}
