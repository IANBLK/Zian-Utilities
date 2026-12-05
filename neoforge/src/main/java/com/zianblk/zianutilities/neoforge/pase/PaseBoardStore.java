package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.BoardPins;
import com.zianblk.zianutilities.core.pase.MissionDef;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * boards.json of the pass data folder: the missions pinned for the current day and week ({@link BoardPins}), so a restart after the pool was edited
 * keeps what the players were given. formatVersion 1. Fail closed: a file that cannot be read, or that comes from a newer version, is ignored (the
 * boards are drawn again from the pool, and players keep any mission they started) and a newer one is never overwritten.
 */
final class PaseBoardStore {
  static final int FORMAT_VERSION = 1;

  private PaseBoardStore() {}

  static Path file(Path dir) { return dir.resolve("boards.json"); }

  /** Reads the pinned boards; returns false (and leaves {@code pins} empty) when there is no usable file. */
  static boolean load(Path dir, BoardPins pins) {
    Path file = file(dir);
    try {
      if (!StorageFiles.exists(file)) return true;
      JsonObject root = JsonParser.parseString(StorageFiles.readString(file)).getAsJsonObject();
      int found = root.get("formatVersion").getAsInt();
      if (found != FORMAT_VERSION) {
        PaseModule.LOG.warn("{} es de la versión {} y esta solo entiende la {}; se ignora y se sortea de nuevo", file.getFileName(), found, FORMAT_VERSION);
        return false;
      }
      pins.load(read(root.getAsJsonObject("days")), read(root.getAsJsonObject("weeks")));
      return true;
    } catch (IOException | RuntimeException bad) {
      PaseModule.LOG.warn("No se pudieron leer las misiones fijadas de {} (se sortean de nuevo): {}", file.getFileName(), bad.toString());
      pins.load(Map.of(), Map.of());
      return false;
    }
  }

  private static Map<LocalDate, List<MissionDef>> read(JsonObject o) {
    Map<LocalDate, List<MissionDef>> out = new LinkedHashMap<>();
    for (var e : o.entrySet()) out.put(LocalDate.parse(e.getKey()), PaseConfig.pool(e.getValue(), "boards", 10_000_000));
    return out;
  }

  /** Writes the pins atomically, unless the file on disk is a newer version. Never throws: a pin that is not saved only means a restart draws again. */
  static void save(Path dir, BoardPins pins) {
    Path file = file(dir);
    try {
      if (StorageFiles.exists(file)) {
        JsonElement old = JsonParser.parseString(StorageFiles.readString(file)).getAsJsonObject().get("formatVersion");
        if (old != null && old.getAsInt() > FORMAT_VERSION) return;
      }
    } catch (IOException | RuntimeException unreadable) {
      /* An unreadable file is replaced: it holds nothing that cannot be drawn again. */
    }
    try {
      var root = new LinkedHashMap<String, Object>();
      root.put("formatVersion", FORMAT_VERSION);
      root.put("days", write(pins.days()));
      root.put("weeks", write(pins.weeks()));
      PaseConfig.writeAtomic(file, new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n");
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.warn("No se pudieron guardar las misiones fijadas del pase: {}", failure.toString());
    }
  }

  private static Map<String, Object> write(Map<LocalDate, List<MissionDef>> boards) {
    Map<String, Object> out = new LinkedHashMap<>();
    boards.forEach((d, b) -> out.put(d.toString(), PaseConfig.poolJson(b)));
    return out;
  }
}
