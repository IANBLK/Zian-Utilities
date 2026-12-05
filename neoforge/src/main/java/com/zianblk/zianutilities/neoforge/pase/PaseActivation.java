package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.config.ConfigHistory;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.neoforge.pase.PaseEditor.Notice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Turns the pass on or off from the game: rewrites only "enabled" in config/zianutilities-pase.json (atomic, copy in config-backups, line in changes.jsonl),
 * reloads the module and puts the old file back if the reload fails. Turning it off keeps every player's data; they just stop earning XP.
 */
final class PaseActivation {
  private PaseActivation() {}

  /** The caller has already checked OP and, when turning off, the confirmation. */
  static Notice set(boolean on, UUID who, String name) {
    if (PaseModule.server == null) return Notice.fail("zianutilities.pase.activation.no_server", "El servidor todavía no ha arrancado el pase");
    if (PaseModule.active() == on) return Notice.ok(on ? "zianutilities.pase.activation.already_on" : "zianutilities.pase.activation.already_off", on ? "El pase ya estaba activo" : "El pase ya estaba apagado");
    Path file = PaseModule.configPath();
    try {
      String onDisk = StorageFiles.readString(file);
      String text = PaseConfig.withEnabled(onDisk, on);
      PaseConfig.parse(text);
      String saveProblem = null;
      if (!on) {
        try {
          PaseModule.saveAll();
        } catch (IOException | RuntimeException failure) {
          PaseModule.LOG.warn("No se pudo guardar el pase antes de apagarlo", failure);
          saveProblem = String.valueOf(failure.getMessage());
        }
      }
      ConfigHistory history = PaseModule.history();
      Path backup = history.backupIfChanged();
      try {
        PaseConfig.writeAtomic(file, text);
        String error = PaseModule.reload();
        if (error != null) throw new IllegalStateException(error);
      } catch (IOException | RuntimeException failure) {
        PaseModule.LOG.error("No se pudo {} el pase; se restaura el archivo anterior: {}", on ? "activar" : "desactivar", failure.toString());
        try {
          PaseConfig.writeAtomic(file, onDisk);
        } catch (IOException | RuntimeException worse) {
          PaseModule.LOG.error("[ZIAN-AUDIT] No se pudo restaurar {}: la copia anterior está en config-backups", file, worse);
        }
        history.discard(backup);
        return Notice.fail("zianutilities.pase.activation.failed", "No se pudo cambiar el pase: se conserva el archivo anterior (%s)", String.valueOf(failure.getMessage()));
      }
      String summary = on ? "pase activado" : "pase desactivado";
      try {
        history.record(who, name, "pase", summary);
      } catch (IOException | RuntimeException failure) {
        PaseModule.LOG.warn("[ZIAN-AUDIT] No se pudo escribir changes.jsonl", failure);
      }
      PaseModule.LOG.info("[ZIAN-AUDIT] action=pase_{} admin={} name={}", on ? "activar" : "desactivar", who, name);
      if (saveProblem != null) return Notice.ok("zianutilities.pase.activation.off_unsaved", "Pase apagado, pero no se pudo guardar el progreso de los jugadores (%s): revisa el log del servidor", saveProblem);
      return on ? Notice.ok("zianutilities.pase.activation.on", "Pase activado: los jugadores ya ganan XP")
          : Notice.ok("zianutilities.pase.activation.off", "Pase apagado: nadie gana XP; los datos de los jugadores se conservan");
    } catch (IOException | RuntimeException failure) {
      return Notice.fail("zianutilities.pase.activation.failed", "No se pudo cambiar el pase: se conserva el archivo anterior (%s)", String.valueOf(failure.getMessage()));
    }
  }
}
