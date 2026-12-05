package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.CalendarEngine;
import com.zianblk.zianutilities.core.pase.PlayerCalendar;
import com.zianblk.zianutilities.core.pase.PrizeClaimer;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;

/**
 * Calendar data on disk: players/&lt;uuid&gt;.json, one small file per player, created the first time they claim and written atomically.
 * Only players online are in memory. A file that cannot be read (broken or from a newer version) gives a locked record: that player gets nothing and the file is never touched.
 */
final class CalendarStore {
  static final int FORMAT_VERSION = 1;
  private final Path dir;
  private final Logger log;
  private final Map<UUID, PlayerCalendar> players = new HashMap<>();

  CalendarStore(Path dir, Logger log) {
    this.dir = dir;
    this.log = log;
  }

  Path playerFile(UUID id) { return dir.resolve("players").resolve(id + ".json"); }

  synchronized PlayerCalendar get(UUID id) {
    PlayerCalendar cached = players.get(id);
    if (cached != null) return cached;
    PlayerCalendar c;
    Path file = playerFile(id);
    try {
      c = StorageFiles.exists(file) ? read(StorageFiles.readString(file), id) : new PlayerCalendar(id);
      /* A crash left a prize half given: coins and Pokemon go back to pending (same ids, no duplicates), items and commands wait for an admin. */
      PrizeClaimer.recover(c.journal);
    } catch (IOException | RuntimeException bad) {
      log.error("El archivo del calendario de {} no se puede leer; ese jugador queda sin calendario hasta que se arregle y el archivo no se toca: {}", id, bad.toString());
      c = new PlayerCalendar(id);
      c.journal.locked = true;
    }
    players.put(id, c);
    return c;
  }

  static PlayerCalendar read(String text, UUID expected) {
    JsonObject o = JsonParser.parseString(text).getAsJsonObject();
    if (!o.has("formatVersion")) throw new IllegalArgumentException("falta formatVersion");
    int v = o.get("formatVersion").getAsInt();
    if (v > FORMAT_VERSION) throw new IllegalArgumentException("formatVersion " + v + " es de una versión más nueva que esta (" + FORMAT_VERSION + ")");
    if (v < 1) throw new IllegalArgumentException("formatVersion " + v + " no soportado");
    PlayerCalendar c = new PlayerCalendar(expected);
    c.cycle = Math.max(1, o.get("cycle").getAsInt());
    c.claimed = Math.max(0, o.get("claimed").getAsInt());
    c.lossTold = o.has("lossTold") && o.get("lossTold").getAsBoolean();
    c.streak = o.has("streak") ? Math.max(0, o.get("streak").getAsInt()) : 0;
    c.lastDay = o.has("lastDay") ? o.get("lastDay").getAsString() : "";
    c.onlineDay = o.has("onlineDay") ? o.get("onlineDay").getAsString() : "";
    c.onlineSeconds = o.has("onlineSeconds") ? Math.max(0, o.get("onlineSeconds").getAsInt()) : 0;
    var journal = PaseStateJson.readPlayer(o.get("journal").toString(), expected);
    c.journal.prizes.putAll(journal.prizes);
    return c;
  }

  static String write(PlayerCalendar c) {
    JsonObject o = new JsonObject();
    o.addProperty("formatVersion", FORMAT_VERSION);
    o.addProperty("cycle", c.cycle);
    o.addProperty("claimed", c.claimed);
    o.addProperty("streak", c.streak);
    o.addProperty("lossTold", c.lossTold);
    o.addProperty("lastDay", c.lastDay);
    o.addProperty("onlineDay", c.onlineDay);
    o.addProperty("onlineSeconds", c.onlineSeconds);
    o.add("journal", JsonParser.parseString(PaseStateJson.writePlayer(c.journal)));
    return new com.google.gson.GsonBuilder().disableHtmlEscaping().create().toJson(o) + "\n";
  }

  /** Writes one player now (the delivery journal needs this before a prize is given). Throws if it cannot, so nothing is given. */
  synchronized void saveNow(PlayerCalendar c) throws IOException { save(c, true); }

  /** {@code sync}: force the bytes to disk before the move (the claim and the journal need it; the slow autosave of the online minutes does not). */
  private void save(PlayerCalendar c, boolean sync) throws IOException {
    if (c.locked()) throw new IOException("el archivo del calendario de " + c.id + " está bloqueado");
    CalendarEngine.prune(c);
    atomic(playerFile(c.id), write(c), sync);
    c.journal.dirty = false;
    c.onlineChanged = false;
  }

  /** Writes every changed player. Returns false if any write failed (it stays dirty and is tried again). */
  synchronized boolean flush() { return flush(false); }

  /** {@code sync}: also force every file to disk (when the server stops). */
  synchronized boolean flush(boolean sync) {
    boolean ok = true;
    for (PlayerCalendar c : players.values()) if ((c.dirty() || c.onlineChanged) && !c.locked()) ok &= trySave(c, sync);
    return ok;
  }

  private boolean trySave(PlayerCalendar c, boolean sync) {
    try {
      save(c, sync);
      return true;
    } catch (IOException failure) {
      log.error("No se pudo guardar el calendario de {}; se reintentará", c.id, failure);
      return false;
    }
  }

  /** Saves one player and frees the memory when they leave. */
  synchronized void release(UUID id) {
    PlayerCalendar c = players.get(id);
    if (c == null) return;
    if ((c.dirty() || c.onlineChanged) && !c.locked() && !trySave(c, true)) return;
    players.remove(id);
  }

  private static void atomic(Path file, String text, boolean sync) throws IOException {
    StorageFiles.createDirectories(file.getParent());
    Path temp = StorageFiles.createTempFile(file.getParent(), "calendario-", ".tmp");
    try {
      StorageFiles.writeString(temp, text);
      if (sync) StorageFiles.force(temp);
      StorageFiles.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      StorageFiles.deleteIfExists(temp);
    }
  }
}
