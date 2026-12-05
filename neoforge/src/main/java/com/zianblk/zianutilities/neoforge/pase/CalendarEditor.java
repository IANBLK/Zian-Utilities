package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.config.ConfigHistory;
import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.pase.CalendarConfig;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.RewardChecks;
import com.zianblk.zianutilities.core.pase.SeasonDraft;
import com.zianblk.zianutilities.core.pase.SeasonDraft.Track;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.neoforge.LocalizedException;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.pase.PaseEditor.Notice;
import com.zianblk.zianutilities.neoforge.pase.PaseEditor.Session;
import com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork.LevelView;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.server.level.ServerPlayer;

/**
 * The calendar tabs of the pass editor (same session, same rows, same checks as the rewards: OP only, commands need OP 4 and the whitelist). The days are the
 * {@code free} list of a {@link SeasonDraft} of 28 levels; the settings are plain fields. Nothing is saved while anything is wrong; a save writes the file
 * atomically with a copy in config-backups and a line in changes.jsonl, reloads the module and puts the old file back if that fails. The calendar works with the pass off.
 */
final class CalendarEditor {
  private static String lastWritten;

  private CalendarEditor() {}

  static final class Draft {
    SeasonDraft rewards;
    boolean enabled, streak, hold;
    int cycle, minOnline;
    final TreeSet<Integer> big = new TreeSet<>();
    final List<String> notes = new ArrayList<>();
    /** Commands the file already had: a reward that uses one is not refused again if it left the whitelist. */
    final Set<String> existing = new java.util.HashSet<>();

    boolean dirty() { return !notes.isEmpty() || !rewards.changes().isEmpty(); }

    CalendarConfig toConfig() { return new CalendarConfig(enabled, cycle, big, minOnline, streak, hold, rewards.toRewards()); }

    List<String> changes() {
      List<String> all = new ArrayList<>(notes);
      all.addAll(rewards.changes());
      return all;
    }
  }

  /** Reads the file as it is on disk (without checking items: the editor has to show the broken ones). A file it cannot read is never overwritten. */
  static void load(Session s) {
    try {
      Path file = CalendarModule.configPath();
      if (!StorageFiles.exists(file)) CalendarModule.load();
      String text = StorageFiles.readString(file);
      CalendarConfig c = CalendarJson.parse(text);
      int biggest = 0;
      for (var l : c.rewards().levels().values()) biggest = Math.max(biggest, l.free().size());
      if (biggest > PaseEditorNetwork.MAX_ROWS) throw PaseRewardJson.bad("editor_too_big", "El archivo tiene demasiadas entradas para el editor (máximo %s por lista); recórtalo a mano", PaseEditorNetwork.MAX_ROWS);
      Draft d = new Draft();
      d.rewards = SeasonDraft.of(c.rewards(), CalendarConfig.MAX_DAYS);
      d.enabled = c.enabled();
      d.streak = c.streak();
      d.hold = c.hold();
      d.cycle = c.cycleDays();
      d.minOnline = c.minOnlineMinutes();
      d.big.addAll(c.bigDays());
      for (var l : c.rewards().levels().values()) for (PaseReward r : l.free()) commands(d.existing, r);
      s.cal = d;
      s.calText = text;
      s.calProblem = "";
    } catch (IOException | RuntimeException bad) {
      CalendarModule.LOG.warn("El editor abre sin la pestaña del Diario del entrenador: {}", bad.toString());
      s.cal = null;
      s.calProblem = Tr.errEnc(bad);
    }
  }

  private static void commands(Set<String> out, PaseReward r) {
    if (r.kind() == PaseReward.Kind.COMMAND) out.add(r.command());
    for (var e : r.table()) commands(out, e.reward());
  }

  static PaseEditorNetwork.CalView view(Session s) {
    if (s.cal == null) return new PaseEditorNetwork.CalView(false, 28, true, false, 0, List.of(), s.calProblem.isEmpty() ? Tr.enc("zianutilities.calendar.editor.unavailable", "El Diario del entrenador no está disponible") : s.calProblem);
    Draft d = s.cal;
    return new PaseEditorNetwork.CalView(d.enabled, d.cycle, d.streak, d.hold, d.minOnline, List.copyOf(d.big), "");
  }

  private static Notice problem(Session s) {
    return new Notice(s.calProblem.isEmpty() ? Tr.enc("zianutilities.calendar.editor.unavailable", "El Diario del entrenador no está disponible") : s.calProblem, false);
  }

  static Notice apply(ServerPlayer p, Session s, PaseEditorNetwork.Action a) throws IOException {
    if (a.op() >= PaseEditorNetwork.CMD_VIEW && a.op() <= PaseEditorNetwork.CMD_REMOVE) return PaseEditor.commands(p, s, a);
    if (s.cal == null) return a.op() == PaseEditorNetwork.REFRESH ? Notice.NONE : problem(s);
    Draft d = s.cal;
    s.focusTrack = Track.FREE;
    if (a.track() == PaseEditorNetwork.CAL_DAYS) s.focusLevel = Math.max(1, a.level());
    int day = Math.max(1, a.level());
    switch (a.op()) {
      case PaseEditorNetwork.REFRESH -> {
        s.focusOffset = Math.max(0, a.index());
        return Notice.NONE;
      }
      case PaseEditorNetwork.ADD -> {
        if (day > d.cycle) return Notice.fail("zianutilities.calendar.editor.bad_day", "Ese día no existe en el ciclo actual");
        PaseReward r = PaseEditor.parseNew(a.text());
        if (r == null) return Notice.fail("zianutilities.pase.editor.bad_reward", "La recompensa no es válida");
        /* A new row never gets the exception for commands already in the file: it would let an OP 2 duplicate one. */
        Problem bad = PaseEditor.check(p, s, r, Set.of());
        if (bad == null && r.kind() == PaseReward.Kind.COMMAND) bad = RewardChecks.checkForAdd(r, p.hasPermissions(4), PaseRewards.commands());
        if (bad == null && PaseDelivery.speciesProblem(r) instanceof LocalizedException.Info info)
          bad = new Problem(-1, info.key(), info.es(), java.util.Arrays.stream(info.args()).map(o -> o instanceof Number ? o : (Object) String.valueOf(o)).toList());
        if (bad != null) return Notice.fail(bad);
        return d.rewards.add(Track.FREE, day, r, 1) ? Notice.ok("zianutilities.pase.editor.added", "Recompensa añadida (sin guardar todavía)")
            : Notice.fail("zianutilities.pase.editor.list_full", "No caben más recompensas en esa lista");
      }
      case PaseEditorNetwork.REMOVE -> {
        return d.rewards.remove(Track.FREE, day, a.index()) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.MOVE -> {
        return d.rewards.move(Track.FREE, day, a.index(), (int) Math.max(-1, Math.min(1, a.value()))) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.QUANTITY -> {
        return d.rewards.setQuantity(Track.FREE, day, a.index(), a.value()) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_quantity", "Esa cantidad no es válida para la recompensa");
      }
      case PaseEditorNetwork.C_ENABLE -> {
        d.enabled = a.value() != 0;
        d.notes.add(d.enabled ? "activar el diario" : "apagar el diario");
        return Notice.NONE;
      }
      case PaseEditorNetwork.C_STREAK -> {
        d.streak = a.value() != 0;
        d.notes.add(d.streak ? "racha activada" : "racha apagada");
        return Notice.NONE;
      }
      case PaseEditorNetwork.C_FINISH -> {
        d.hold = a.value() != 0;
        d.notes.add(d.hold ? "al completar: quedarse" : "al completar: reiniciar");
        return Notice.NONE;
      }
      case PaseEditorNetwork.C_CYCLE -> {
        if (a.value() != 7 && a.value() != 28) return Notice.fail("zianutilities.calendar.editor.bad_cycle", "El ciclo debe ser de 7 o de 28 días");
        d.cycle = (int) a.value();
        d.notes.add("ciclo " + d.cycle);
        return Notice.NONE;
      }
      case PaseEditorNetwork.C_BIG -> {
        if (day > CalendarConfig.MAX_DAYS) return Notice.fail("zianutilities.calendar.editor.bad_day", "Ese día no existe en el ciclo actual");
        if (!d.big.remove(day)) d.big.add(day);
        d.notes.add("día grande " + day + (d.big.contains(day) ? " sí" : " no"));
        return Notice.NONE;
      }
      case PaseEditorNetwork.C_MINUTES -> {
        if (a.value() < 0 || a.value() > CalendarConfig.MAX_MINUTES) return Notice.fail("zianutilities.pase.editor.number_range", "Escribe un número entre %s y %s", 0, CalendarConfig.MAX_MINUTES);
        d.minOnline = (int) a.value();
        d.notes.add("minutos mínimos " + d.minOnline);
        return Notice.NONE;
      }
      case PaseEditorNetwork.SAVE -> {
        return save(p, s);
      }
      case PaseEditorNetwork.UNDO -> {
        return undo(p, s);
      }
      case PaseEditorNetwork.DISCARD -> {
        load(s);
        return Notice.ok("zianutilities.pase.editor.discarded", "Cambios descartados");
      }
      default -> throw new IllegalArgumentException("op " + a.op());
    }
  }

  private static ConfigHistory history() { return CalendarModule.history(); }

  private static Notice save(ServerPlayer p, Session s) throws IOException {
    Draft d = s.cal;
    var problems = d.rewards.validate(r -> PaseEditor.check(p, s, r, d.existing));
    if (!problems.isEmpty()) return Notice.fail("zianutilities.pase.editor.not_saved", "No se ha guardado nada. Problemas por corregir: %s", problems.size());
    if (!d.dirty()) return Notice.fail("zianutilities.pase.editor.no_changes", "No hay cambios que guardar");
    Path file = CalendarModule.configPath();
    String onDisk = StorageFiles.readString(file);
    if (!onDisk.equals(s.calText)) {
      load(s);
      return Notice.fail("zianutilities.pase.editor.file_changed", "El archivo cambió mientras editabas; se ha vuelto a leer y tus cambios se han descartado");
    }
    String text = CalendarJson.toJson(d.toConfig());
    CalendarJson.parse(text);
    ConfigHistory history = history();
    Path backup = history.backupIfChanged();
    List<String> changes = d.changes();
    String summary = "editor diario: " + String.join("; ", changes.subList(0, Math.min(8, changes.size()))) + (changes.size() > 8 ? " (+" + (changes.size() - 8) + ")" : "");
    CalendarConfig before = CalendarModule.config;
    try {
      PaseRewards.writeNew(file, text);
      String bad = CalendarModule.reload();
      if (bad != null) throw new IllegalStateException(bad);
    } catch (IOException | RuntimeException failure) {
      CalendarModule.LOG.error("El editor no pudo guardar el Diario del entrenador; se restaura el archivo anterior: {}", failure.toString());
      try {
        PaseRewards.writeNew(file, onDisk);
      } catch (IOException | RuntimeException worse) {
        CalendarModule.LOG.error("[ZIAN-AUDIT] No se pudo restaurar {}: la copia anterior está en config-backups", file, worse);
      }
      CalendarModule.reload();
      if (before != null) CalendarModule.config = before;
      history.discard(backup);
      return Notice.fail("zianutilities.pase.editor.save_failed", "No se pudo guardar: se conserva el archivo anterior (%s)", String.valueOf(failure.getMessage()));
    }
    lastWritten = text;
    PaseEditor.record(history, p, summary);
    CalendarModule.LOG.info("[ZIAN-AUDIT] action=calendar_editor_save admin={} summary={}", p.getUUID(), summary);
    load(s);
    return Notice.ok("zianutilities.calendar.editor.saved", "Guardado. Lo que los jugadores ya han reclamado no cambia");
  }

  private static Notice undo(ServerPlayer p, Session s) throws IOException {
    Path file = CalendarModule.configPath();
    String before = StorageFiles.readString(file);
    if (lastWritten != null && !lastWritten.equals(before)) return Notice.fail("zianutilities.pase.editor.undo_hand_edit", "El archivo se editó a mano después del último guardado del editor; no se deshace para no perder esos cambios");
    ConfigHistory history = history();
    if (!history.undoSafely()) return Notice.fail("zianutilities.pase.editor.nothing_to_undo", "No hay cambios que deshacer");
    String bad = CalendarModule.reload();
    if (bad != null) {
      PaseRewards.writeNew(file, before);
      CalendarModule.reload();
      load(s);
      return Notice.fail("zianutilities.pase.editor.undo_failed", "La copia anterior ya no es válida (%s); se conserva el archivo actual", bad);
    }
    lastWritten = StorageFiles.readString(file);
    PaseEditor.record(history, p, "deshacer último cambio (editor diario)");
    CalendarModule.LOG.info("[ZIAN-AUDIT] action=calendar_editor_undo admin={}", p.getUUID());
    load(s);
    return Notice.ok("zianutilities.pase.editor.undone", "Último cambio deshecho");
  }

  static PaseEditorNetwork.State state(ServerPlayer p, Session s, String notice, boolean ok) {
    boolean op4 = p.hasPermissions(4);
    List<String> commands = s.commandsFocus ? PaseRewards.commandList() : List.of();
    if (s.cal == null) return new PaseEditorNetwork.State(s.token.toString(), "", 0, 0, op4, false, List.of(), List.of(), 0, "", notice, ok, PaseMissionsEditor.view(s), PaseModule.active(), commands, view(s));
    Draft d = s.cal;
    var found = d.rewards.validate(r -> PaseEditor.check(p, s, r, d.existing));
    Map<String, Problem> problems = new HashMap<>();
    for (var l : found) problems.putIfAbsent(l.track() + "|" + l.level() + "|" + l.problem().row(), l.problem());
    List<LevelView> levels = new ArrayList<>();
    for (int n = 1; n <= d.cycle; n++) {
      var free = d.rewards.list(Track.FREE, n);
      if (free.size() > 0) levels.add(new LevelView(n, PaseEditor.views(free, Track.FREE, n, problems, p, s), List.of()));
    }
    String first = found.isEmpty() ? "" : PaseEditor.enc(found.get(0).problem());
    return new PaseEditorNetwork.State(s.token.toString(), "calendario", d.cycle, 0, op4, d.dirty(), List.copyOf(levels), List.of(), found.size(), first, notice, ok, PaseMissionsEditor.view(s),
        PaseModule.active(), commands, view(s));
  }
}
