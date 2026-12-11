package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.CalendarEngine;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.TreeSet;

/**
 * The game days the server was alive (at least one tick), the last {@link CalendarEngine#ALIVE_DAYS}: a day with the server off never breaks a streak.
 * A file that cannot be read starts an empty set and is overwritten only by a valid, newer one (it holds nothing that cannot be rebuilt).
 */
final class CalendarAlive {
  private final Path file;
  private final TreeSet<String> days = new TreeSet<>();

  CalendarAlive(Path file) {
    this.file = file;
    try {
      if (StorageFiles.exists(file)) {
        JsonObject o = JsonParser.parseString(StorageFiles.readString(file)).getAsJsonObject();
        if (o.get("formatVersion").getAsInt() <= 1) for (var e : o.getAsJsonArray("days")) days.add(e.getAsString());
      }
    } catch (IOException | RuntimeException bad) {
      CalendarModule.LOG.warn("alive.json del calendario no se puede leer; se empieza de cero: {}", bad.toString());
      days.clear();
    }
  }

  Set<String> days() { return java.util.Collections.unmodifiableSet(days); }

  /** Marks {@code today}; writes the file only when it was new. */
  void mark(String today) {
    if (days.contains(today)) return;
    days.add(today);
    while (days.size() > CalendarEngine.ALIVE_DAYS) days.pollFirst();
    JsonObject o = new JsonObject();
    o.addProperty("formatVersion", 1);
    JsonArray a = new JsonArray();
    days.forEach(a::add);
    o.add("days", a);
    try {
      StorageFiles.createDirectories(file.getParent());
      Path temp = StorageFiles.createTempFile(file.getParent(), "alive-", ".tmp");
      try {
        StorageFiles.writeString(temp, o.toString());
        StorageFiles.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } finally {
        StorageFiles.deleteIfExists(temp);
      }
    } catch (IOException failure) {
      CalendarModule.LOG.warn("No se pudo guardar alive.json del calendario: {}", failure.toString());
    }
  }
}
