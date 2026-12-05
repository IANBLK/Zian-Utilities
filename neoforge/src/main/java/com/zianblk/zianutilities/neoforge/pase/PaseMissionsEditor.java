package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.config.ConfigHistory;
import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.config.WeightedList.Row;
import com.zianblk.zianutilities.core.pase.MissionDef;
import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.MissionsDraft;
import com.zianblk.zianutilities.core.pase.MissionsDraft.Mission;
import com.zianblk.zianutilities.core.pase.MissionsDraft.Pool;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.pase.PaseEditor.Notice;
import com.zianblk.zianutilities.neoforge.pase.PaseEditor.Session;
import com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork.MissionRow;
import com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork.MissionsView;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server side of the missions and settings tabs of the pass editor: the same session, the same rules as the rewards (only OPs, everything checked
 * here, nothing saved while anything is wrong). A save writes config/zianutilities-pase.json atomically with a copy in config-backups and a line in
 * changes.jsonl, reloads the pass and puts the old file back if the reload fails. The reload keeps today's and this week's missions (PaseModule.reload
 * pins them), so nobody loses progress: the new pool is used from the next draw.
 */
final class PaseMissionsEditor {
  static final String ERR_FILTER = "zianutilities.editor.err.m_filter", ES_FILTER = "«%s» no existe en este servidor (bloque, ítem, entidad o etiqueta)";
  /** The last text the editor wrote: undo refuses when the file on disk is no longer that (somebody edited it by hand). */
  private static String lastWritten;

  private PaseMissionsEditor() {}

  /** The checks only the running server can make: the dimensions it has and the registries (and tags) of blocks, items and entities. */
  static MissionsDraft.Checks checks() {
    return new MissionsDraft.Checks() {
      @Override
      public boolean dimensionKnown(String dimension) { return PaseModule.knownDimension(dimension); }

      @Override
      public Problem filter(MissionType type, String entry) {
        Registry<?> registry = switch (type) {
          case BREAK_BLOCKS, HARVEST_CROPS -> BuiltInRegistries.BLOCK;
          case KILL_MOBS, BREED_ANIMALS -> BuiltInRegistries.ENTITY_TYPE;
          case DELIVER_ITEMS -> BuiltInRegistries.ITEM;
          default -> null;
        };
        if (registry == null) return null;
        boolean tag = entry.startsWith("#");
        ResourceLocation id = ResourceLocation.tryParse(tag ? entry.substring(1) : entry);
        boolean exists = id != null && (tag ? hasTag(registry, id) : registry.containsKey(id));
        return exists ? null : new Problem(-1, ERR_FILTER, ES_FILTER, List.of(entry));
      }
    };
  }

  private static <T> boolean hasTag(Registry<T> registry, ResourceLocation id) { return registry.getTag(net.minecraft.tags.TagKey.create(registry.key(), id)).isPresent(); }

  private static Pool pool(byte track) {
    return switch (track) {
      case PaseEditorNetwork.DAILY -> Pool.DAILY;
      case PaseEditorNetwork.WEEKLY -> Pool.WEEKLY;
      case PaseEditorNetwork.SETTINGS -> Pool.SETTINGS;
      default -> throw new IllegalArgumentException("track " + track);
    };
  }

  /** A mission as the screen sends it; null when it is not even a JSON object with the fields (a wrong value is reported by the checks, not here). */
  private static Mission parse(String text) {
    try {
      JsonObject o = JsonParser.parseString(text).getAsJsonObject();
      List<String> filter = new ArrayList<>();
      if (o.has("filter")) for (JsonElement f : o.getAsJsonArray("filter")) filter.add(f.getAsString().trim());
      String dim = o.has("requiresDimension") ? o.get("requiresDimension").getAsString().trim() : "";
      return new Mission(o.get("id").getAsString().trim(), o.get("type").getAsString().trim(), filter, o.get("target").getAsInt(), o.get("xp").getAsInt(), dim.isEmpty() ? MissionDef.OVERWORLD : dim,
          o.has("name") ? o.get("name").getAsString().trim() : "");
    } catch (RuntimeException invalid) {
      return null;
    }
  }

  static Notice apply(ServerPlayer p, Session s, PaseEditorNetwork.Action a) throws IOException {
    if (s.mdraft == null && a.op() != PaseEditorNetwork.REFRESH) return Notice.fail("zianutilities.pase.editor.missions_unavailable", "Las pestañas de misiones no están disponibles: el archivo del pase no se puede editar aquí");
    switch (a.op()) {
      case PaseEditorNetwork.REFRESH -> {
        return Notice.NONE;
      }
      case PaseEditorNetwork.SAVE -> {
        return save(p, s);
      }
      case PaseEditorNetwork.UNDO -> {
        return undo(p, s);
      }
      case PaseEditorNetwork.DISCARD -> {
        reload(s);
        return Notice.ok("zianutilities.pase.editor.discarded", "Cambios descartados");
      }
      default -> {}
    }
    Pool pool = pool(a.track());
    var d = s.mdraft;
    switch (a.op()) {
      case PaseEditorNetwork.M_ADD -> {
        if (pool == Pool.SETTINGS) throw new IllegalArgumentException("add to settings");
        Mission m = parse(a.text());
        if (m == null) return Notice.fail("zianutilities.pase.editor.bad_mission", "La misión no es válida");
        Problem bad = d.checkNew(pool, m, -1, checks());
        if (bad != null) return Notice.fail(bad);
        int weight = (int) Math.max(1, Math.min(MissionDef.MAX_WEIGHT, a.value()));
        return d.add(pool, m, weight) ? Notice.ok("zianutilities.pase.editor.mission_added", "Misión añadida (sin guardar todavía)")
            : Notice.fail("zianutilities.pase.editor.list_full", "No caben más recompensas en esa lista");
      }
      case PaseEditorNetwork.M_EDIT -> {
        Mission m = parse(a.text());
        if (m == null) return Notice.fail("zianutilities.pase.editor.bad_mission", "La misión no es válida");
        Problem bad = d.checkNew(pool, m, a.index(), checks());
        if (bad != null) return Notice.fail(bad);
        return d.replace(pool, a.index(), m) ? Notice.ok("zianutilities.pase.editor.mission_edited", "Misión cambiada (sin guardar todavía)")
            : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.M_REMOVE -> {
        return d.remove(pool, a.index()) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.M_NUM -> {
        return d.setNumber(pool, a.index(), a.text(), a.value()) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.M_ACTIVE -> {
        return d.setActive(pool, a.index(), a.value() != 0) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.M_SETTING -> {
        if (pool != Pool.SETTINGS) throw new IllegalArgumentException("setting outside the settings");
        return d.setSetting(a.text(), a.value()) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.M_DIM -> {
        if (pool != Pool.SETTINGS) throw new IllegalArgumentException("dimension outside the settings");
        String dim;
        try {
          dim = MissionDef.dimensionId(a.text());
        } catch (IllegalArgumentException malformed) {
          return Notice.fail(MissionsDraft.ERR_DIM_BAD, MissionsDraft.ES_DIM_BAD, a.text());
        }
        if (a.value() != 0 && !PaseModule.knownDimension(dim)) return Notice.fail(MissionsDraft.ERR_DIM, MissionsDraft.ES_DIM, dim);
        if (a.value() == 0 && dim.equals(MissionDef.OVERWORLD) && d.unlocked().size() <= 1 && d.unlocked().contains(dim))
          return Notice.fail("zianutilities.pase.editor.overworld_last", "No se puede cerrar la Overworld si es la única dimensión abierta");
        return d.setDimension(dim, a.value() != 0) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.dim_same", "Esa dimensión ya estaba así");
      }
      default -> throw new IllegalArgumentException("op " + a.op());
    }
  }

  /** Reads the file again into the draft (after a save, an undo, a discard or when somebody else changed the file). */
  static void reload(Session s) throws IOException {
    String text = StorageFiles.readString(PaseModule.configPath());
    s.mdraft = PaseMissionsJson.read(text);
    s.configText = text;
  }

  private static Notice save(ServerPlayer p, Session s) throws IOException {
    var problems = s.mdraft.validate(checks());
    if (!problems.isEmpty()) return Notice.fail("zianutilities.pase.editor.not_saved", "No se ha guardado nada. Problemas por corregir: %s", problems.size());
    if (s.mdraft.changes().isEmpty()) return Notice.fail("zianutilities.pase.editor.no_changes", "No hay cambios que guardar");
    Path file = PaseModule.configPath();
    String onDisk = StorageFiles.readString(file);
    if (!onDisk.equals(s.configText)) {
      reload(s);
      return Notice.fail("zianutilities.pase.editor.file_changed", "El archivo cambió mientras editabas; se ha vuelto a leer y tus cambios se han descartado");
    }
    var rules = PaseModule.config.rules();
    var st = s.mdraft.settings();
    boolean[] reset = MissionsDraft.resetsNow(PaseModule.engine.now(), rules.zone(), rules.resetTime(), rules.weekly().resetDay(), java.time.LocalTime.of(st.resetHour(), st.resetMinute()), java.time.DayOfWeek.of(st.resetDay()));
    boolean immediate = reset[0] || reset[1];
    if (immediate && !s.mdraft.signature().equals(s.confirmed)) {
      s.confirmed = s.mdraft.signature();
      return reset[0] && reset[1] ? Notice.fail("zianutilities.pase.editor.confirm_reset_both", "Esto reinicia ya las misiones diarias y las semanales de todos; el progreso a medias de hoy y de esta semana se pierde. Pulsa Guardar otra vez para confirmar")
          : reset[0] ? Notice.fail("zianutilities.pase.editor.confirm_reset_daily", "Esto reinicia ya las misiones diarias de todos; el progreso a medias de hoy se pierde. Pulsa Guardar otra vez para confirmar")
          : Notice.fail("zianutilities.pase.editor.confirm_reset_weekly", "Esto reinicia ya los retos semanales de todos; el progreso a medias de esta semana se pierde. Pulsa Guardar otra vez para confirmar");
    }
    String text;
    try {
      text = PaseMissionsJson.write(onDisk, s.mdraft);
      PaseConfig.parse(text);
    } catch (RuntimeException invalid) {
      return Notice.fail("zianutilities.pase.editor.save_failed", "No se pudo guardar: se conserva el archivo anterior (%s)", String.valueOf(invalid.getMessage()));
    }
    ConfigHistory history = PaseModule.history();
    Path backup = history.backupIfChanged();
    var changes = s.mdraft.changes();
    String summary = "editor misiones: " + String.join("; ", changes.subList(0, Math.min(8, changes.size()))) + (changes.size() > 8 ? " (+" + (changes.size() - 8) + ")" : "")
        + (immediate ? " [reinicio inmediato: " + (reset[0] ? "diario " : "") + (reset[1] ? "semanal" : "") + "]" : "");
    try {
      PaseConfig.writeAtomic(file, text);
      String error = PaseModule.reload();
      if (error != null) throw new IllegalStateException(error);
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.error("El editor de misiones no pudo guardar; se restaura el archivo anterior: {}", failure.toString());
      try {
        PaseConfig.writeAtomic(file, onDisk);
      } catch (IOException | RuntimeException worse) {
        PaseModule.LOG.error("[ZIAN-AUDIT] No se pudo restaurar {}: la copia anterior está en config-backups", file, worse);
      }
      history.discard(backup);
      return Notice.fail("zianutilities.pase.editor.save_failed", "No se pudo guardar: se conserva el archivo anterior (%s)", String.valueOf(failure.getMessage()));
    }
    lastWritten = text;
    s.confirmed = null;
    PaseEditor.record(history, p, summary);
    PaseModule.LOG.info("[ZIAN-AUDIT] action=pase_editor_missions_save admin={} summary={}", p.getUUID(), summary);
    reload(s);
    if (immediate) return Notice.ok("zianutilities.pase.editor.missions_saved_reset", "Guardado. Las misiones y los retos con la hora o el día adelantados se han reiniciado ya");
    return Notice.ok("zianutilities.pase.editor.missions_saved", "Guardado. Las misiones de hoy y de esta semana no cambian hasta el próximo reinicio");
  }

  private static Notice undo(ServerPlayer p, Session s) throws IOException {
    Path file = PaseModule.configPath();
    String before = StorageFiles.readString(file);
    ConfigHistory known = PaseModule.history();
    if (lastWritten == null) {
      /* After a restart nothing is remembered: the newest copy is what the pass last loaded, so a file that differs was edited by hand since. */
      Path newest = known.latestBackup();
      if (newest != null) lastWritten = StorageFiles.readString(newest);
    }
    if (lastWritten != null && !lastWritten.equals(before))
      return Notice.fail("zianutilities.pase.editor.undo_hand_edit", "El archivo se editó a mano después del último guardado del editor; no se deshace para no perder esos cambios");
    ConfigHistory history = PaseModule.history();
    if (!history.undoSafely()) return Notice.fail("zianutilities.pase.editor.nothing_to_undo", "No hay cambios que deshacer");
    String error = PaseModule.reload();
    if (error != null) {
      try {
        PaseConfig.writeAtomic(file, before);
      } catch (IOException | RuntimeException worse) {
        PaseModule.LOG.error("[ZIAN-AUDIT] No se pudo restaurar {} tras un deshacer fallido: la copia está en config-backups", file, worse);
      }
      reload(s);
      return Notice.fail("zianutilities.pase.editor.undo_failed", "La copia anterior ya no es válida (%s); se conserva el archivo actual", error);
    }
    lastWritten = StorageFiles.readString(file);
    PaseEditor.record(history, p, "deshacer último cambio (editor misiones)");
    PaseModule.LOG.info("[ZIAN-AUDIT] action=pase_editor_missions_undo admin={}", p.getUUID());
    reload(s);
    return Notice.ok("zianutilities.pase.editor.undone", "Último cambio deshecho");
  }

  // ---------------------------------------------------------------- what the screen gets

  private static String enc(Problem p) { return Tr.enc(p.key(), p.es(), p.args().toArray()); }

  private static List<MissionRow> rows(MissionsDraft d, Pool pool, Map<String, Problem> problems) {
    List<MissionRow> out = new ArrayList<>();
    List<Row<Mission>> rows = d.list(pool).rows();
    for (int i = 0; i < rows.size(); i++) {
      Row<Mission> r = rows.get(i);
      Mission m = r.payload();
      MissionType type = MissionType.ofKey(m.type());
      Problem bad = problems.get(pool + "|" + i);
      out.add(new MissionRow(m.id(), (byte) (type == null ? -1 : type.ordinal()), String.join(" ", m.filter()), m.target(), m.xp(), r.weight(), r.active(), m.dimension(), m.name(),
          bad == null ? "" : enc(bad)));
    }
    return out;
  }

  private static final List<String> NO_PROBLEMS = java.util.Collections.nCopies(MissionsDraft.SETTING_COUNT, "");
  private static final MissionsView EMPTY = new MissionsView(List.of(), List.of(), 0, 0, 0, 0, 0, 0, 0, 1, false, List.of(), List.of(), 0, 0, false, 0, "", NO_PROBLEMS, "");

  static MissionsView view(Session s) {
    if (s.mdraft == null) return new MissionsView(List.of(), List.of(), 0, 0, 0, 0, 0, 0, 0, 1, false, List.of(), List.of(), 0, 0, false, 0, "", NO_PROBLEMS, s.mProblem.isEmpty() ? "-" : s.mProblem);
    if (!s.missionsFocus) return EMPTY;
    var d = s.mdraft;
    var found = d.validate(checks());
    Map<String, Problem> problems = new HashMap<>();
    String[] settingProblems = new String[MissionsDraft.SETTING_COUNT];
    java.util.Arrays.fill(settingProblems, "");
    for (var l : found) {
      if (l.pool() == Pool.SETTINGS) {
        if (settingProblems[l.problem().row()].isEmpty()) settingProblems[l.problem().row()] = enc(l.problem());
      } else problems.putIfAbsent(l.pool() + "|" + l.problem().row(), l.problem());
    }
    java.util.TreeSet<String> known = new java.util.TreeSet<>((x, y) -> {
      int rx = rank(x), ry = rank(y);
      return rx != ry ? Integer.compare(rx, ry) : x.compareTo(y);
    });
    for (var key : PaseModule.server.levelKeys()) known.add(key.location().toString());
    known.addAll(d.unlocked());
    String first = found.isEmpty() ? "" : enc(found.get(0).problem());
    var st = d.settings();
    return new MissionsView(rows(d, Pool.DAILY, problems), rows(d, Pool.WEEKLY, problems), st.perDay(), st.perWeek(), st.dailyCap(), d.dailyCapMax(), st.weeklyCap(), st.resetHour(), st.resetMinute(),
        st.resetDay(), st.roulette(), d.unlocked(), List.copyOf(known), d.eligible(Pool.DAILY), d.eligible(Pool.WEEKLY), !d.changes().isEmpty(), found.size(), first, List.of(settingProblems), "");
  }

  private static int rank(String dim) {
    return dim.equals(MissionDef.OVERWORLD) ? 0 : dim.equals("minecraft:the_nether") ? 1 : dim.equals("minecraft:the_end") ? 2 : 3;
  }
}
