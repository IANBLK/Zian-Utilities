package com.zianblk.zianutilities.core.raids;

import com.zianblk.zianutilities.core.storage.StorageFiles;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/**
 * Cooldown per player and crystal (the Raid Dens crystal UUID, which is the raid id), grouped by tier for the
 * commands. Format 1 kept one wait per player and tier: those load as {@link #ANY_CRYSTAL} and keep blocking every
 * crystal of their tier until they end, so the migration frees nothing early. Kept in memory and written atomically after every change. A corrupt file or a
 * newer formatVersion makes load throw and is never overwritten, so a bad file cannot silently free every cooldown.
 */
public final class RaidCooldowns {
    public static final int FORMAT_VERSION = 2;
    /** A format-1 wait: it covers every crystal of its tier. */
    public static final String ANY_CRYSTAL = "*";
    private final Path file;
    private final Map<String, Long> until = new HashMap<>();

    private RaidCooldowns(Path file) { this.file = file; }

    public static RaidCooldowns load(Path file) throws IOException {
        RaidCooldowns out = new RaidCooldowns(file);
        if (!StorageFiles.exists(file)) return out;
        Properties p = new Properties();
        try (InputStream in = StorageFiles.newInputStream(file)) { p.load(in); }
        String version = p.getProperty("formatVersion");
        boolean legacy = "1".equals(version);
        if (!legacy && !String.valueOf(FORMAT_VERSION).equals(version)) throw new IOException("Unsupported raid cooldown formatVersion " + version);
        for (String key : p.stringPropertyNames()) {
            if (key.equals("formatVersion")) continue;
            String[] parts = key.split("\\.", -1);
            if (parts.length != (legacy ? 2 : 3)) throw new IOException("Bad raid cooldown key " + key);
            UUID.fromString(parts[0]);
            if (!RaidTierPolicy.validTier(Integer.parseInt(parts[1]))) throw new IOException("Bad raid cooldown tier " + key);
            if (!legacy && !parts[2].equals(ANY_CRYSTAL)) UUID.fromString(parts[2]);
            out.until.put(legacy ? key + "." + ANY_CRYSTAL : key, Long.parseLong(p.getProperty(key)));
        }
        return out;
    }

    private static String key(UUID player, int tier, String crystal) { return player + "." + tier + "." + crystal; }

    /** Wait before this player can try this crystal again (a format-1 wait of its tier counts too). */
    public long remainingMillis(UUID player, int tier, UUID crystal, long now) {
        long end = Math.max(until.getOrDefault(key(player, tier, crystal.toString()), 0L), until.getOrDefault(key(player, tier, ANY_CRYSTAL), 0L));
        return Math.max(0, end - now);
    }

    /** A format-1 wait is still running: it blocks every crystal of the tier, not just one. */
    public boolean tierWide(UUID player, int tier, long now) {
        return until.getOrDefault(key(player, tier, ANY_CRYSTAL), 0L) > now;
    }

    /** The longest wait the player has on any crystal of the tier (for the commands). */
    public long remainingMillis(UUID player, int tier, long now) {
        String prefix = player + "." + tier + ".";
        long end = 0;
        for (var e : until.entrySet()) if (e.getKey().startsWith(prefix)) end = Math.max(end, e.getValue());
        return Math.max(0, end - now);
    }

    public void start(UUID player, int tier, UUID crystal, long untilMillis) throws IOException {
        Map<String, Long> before = new HashMap<>(until);
        until.put(key(player, tier, crystal.toString()), untilMillis);
        save(before);
    }

    /** Clears this crystal's wait. Returns whether something was removed. */
    public boolean reset(UUID player, int tier, UUID crystal) throws IOException {
        Map<String, Long> before = new HashMap<>(until);
        boolean removed = until.remove(key(player, tier, crystal.toString())) != null;
        if (removed) save(before);
        return removed;
    }

    /** Clears every crystal of one tier, or of every tier when tier is 0. Returns whether something was removed. */
    public boolean reset(UUID player, int tier) throws IOException {
        Map<String, Long> before = new HashMap<>(until);
        String prefix = tier == 0 ? player + "." : player + "." + tier + ".";
        boolean removed = until.keySet().removeIf(k -> k.startsWith(prefix));
        if (removed) save(before);
        return removed;
    }

    /** Drops the cooldowns that already ended (they grant nothing). Returns how many; idempotent. */
    public int prune(long now) throws IOException {
        Map<String, Long> before = new HashMap<>(until);
        if (!until.values().removeIf(v -> v <= now)) return 0;
        save(before);
        return before.size() - until.size();
    }

    private void save(Map<String, Long> before) throws IOException {
        try {
            Properties p = new Properties();
            p.setProperty("formatVersion", String.valueOf(FORMAT_VERSION));
            until.forEach((k, v) -> p.setProperty(k, Long.toString(v)));
            StorageFiles.createDirectories(file.getParent());
            Path temp = StorageFiles.createTempFile(file.getParent(), "raid-cooldowns-", ".tmp");
            try {
                try (OutputStream out = StorageFiles.newOutputStream(temp)) { p.store(out, "Zian Utilities raid cooldowns"); }
                StorageFiles.force(temp);
                StorageFiles.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                StorageFiles.deleteIfExists(temp);
            }
        } catch (IOException | RuntimeException failure) {
            until.clear();
            until.putAll(before);
            throw failure;
        }
    }
}
