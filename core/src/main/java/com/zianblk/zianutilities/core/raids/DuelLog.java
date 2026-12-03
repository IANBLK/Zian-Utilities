package com.zianblk.zianutilities.core.raids;

import com.zianblk.zianutilities.core.breeding.BreedingJournal;

import com.zianblk.zianutilities.core.storage.StorageFiles;

import java.io.IOException;
import java.nio.file.StandardCopyOption;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Write-ahead log of duels and reward delivery phases, on the hash-chained journal Breeding already uses.
 * Lines are "TYPE|id|a|b|c...". A STARTED without ENDED at startup was cut by a crash.
 */
public final class DuelLog implements AutoCloseable {
    public record Open(UUID duelId, UUID player, int tier, String raidId, UUID bossEntity, boolean bossWasInvulnerable, double bossX, double bossY, double bossZ) {}

    private final BreedingJournal journal;
    private final Map<UUID, Open> open = new LinkedHashMap<>();

    public DuelLog(Path path) throws IOException {
        this.journal = BreedingJournal.open(path, this::replay);
    }

    /**
     * Rotates a big log into path.1 .. path.keep, only when no duel is open in it (call it before the log is in use).
     * Rotated files are never read again; the oldest beyond keep is the only thing dropped. Returns whether it rotated.
     */
    public static boolean rotateIfIdle(Path path, long maxBytes, int keep) throws IOException {
        if (keep < 1 || !StorageFiles.exists(path) || StorageFiles.size(path) < maxBytes) return false;
        try (DuelLog log = new DuelLog(path)) {
            if (!log.open.isEmpty() || log.locked()) return false;
        }
        StorageFiles.deleteIfExists(numbered(path, keep));
        for (int i = keep - 1; i >= 1; i--) {
            if (StorageFiles.exists(numbered(path, i))) StorageFiles.move(numbered(path, i), numbered(path, i + 1), StandardCopyOption.REPLACE_EXISTING);
        }
        StorageFiles.move(path, numbered(path, 1), StandardCopyOption.REPLACE_EXISTING);
        return true;
    }

    private static Path numbered(Path path, int n) { return path.resolveSibling(path.getFileName() + "." + n); }

    private void replay(String line) {
        String[] f = line.split("\\|", -1);
        if (f.length < 2) throw new IllegalArgumentException("Bad duel log line");
        UUID id = UUID.fromString(f[1]);
        switch (f[0]) {
            case "STARTED" -> open.put(id, new Open(id, UUID.fromString(f[2]), Integer.parseInt(f[3]), f[4],
                f.length > 8 ? UUID.fromString(f[7]) : null, f.length > 8 && Boolean.parseBoolean(f[8]),
                f.length > 11 ? Double.parseDouble(f[9]) : 0, f.length > 11 ? Double.parseDouble(f[10]) : 0, f.length > 11 ? Double.parseDouble(f[11]) : 0));
            case "ENDED" -> open.remove(id);
            default -> { }
        }
    }

    /** Duels begun and never ended: the server died in the middle of them. */
    public Map<UUID, Open> unfinished() { return Map.copyOf(open); }

    public void started(UUID duelId, UUID player, int tier, String raidId, String boss, long deadline,
                        UUID bossEntity, boolean bossWasInvulnerable, double bossX, double bossY, double bossZ) throws IOException {
        append("STARTED", duelId, player, tier, clean(raidId), clean(boss), deadline, bossEntity, bossWasInvulnerable, bossX, bossY, bossZ);
        open.put(duelId, new Open(duelId, player, tier, raidId, bossEntity, bossWasInvulnerable, bossX, bossY, bossZ));
    }

    public void ended(UUID duelId, DuelResult result, double ratio) throws IOException {
        append("ENDED", duelId, result, ratio);
        open.remove(duelId);
    }

    /** Free-form audit line (REWARD_QUEUED, REWARD_DELIVERED, ...). */
    public void note(String type, UUID id, Object... details) throws IOException { append(type, id, details); }

    private void append(String type, UUID id, Object... details) throws IOException {
        StringBuilder b = new StringBuilder(type).append('|').append(id);
        for (Object d : details) b.append('|').append(clean(String.valueOf(d)));
        journal.append(b.toString());
    }

    private static String clean(String s) { return s.replace('|', '/').replace('\n', ' ').replace('\r', ' '); }

    public boolean locked() { return journal.locked(); }

    @Override public void close() throws IOException { journal.close(); }
}
