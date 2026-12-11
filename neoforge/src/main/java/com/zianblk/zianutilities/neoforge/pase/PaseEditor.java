package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.config.ConfigHistory;
import com.zianblk.zianutilities.core.config.WeightedList;
import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.pase.CommandList;
import com.zianblk.zianutilities.core.pase.MissionsDraft;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.RewardChecks;
import com.zianblk.zianutilities.core.pase.SeasonDraft;
import com.zianblk.zianutilities.core.pase.SeasonDraft.Track;
import com.zianblk.zianutilities.core.pase.SeasonRewards;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.neoforge.LocalizedException;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork.LevelView;
import com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork.RowView;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * Server side of the pass editor (the missions and settings tabs are in PaseMissionsEditor): one draft per OP, validated and saved here. Only OPs (admin.pase); command rewards also need
 * OP level 4 and the command in the whitelist file, which is never edited from the game. A save writes the season file atomically
 * with a copy in config-backups (10 kept) and a line in changes.jsonl, reads it back, and puts the old file back if it is not valid.
 * Nothing is saved while anything in the draft is wrong. Everything runs on the server thread.
 */
final class PaseEditor {
  private static final long TTL_MILLIS = 30 * 60_000L;
  private static final Map<UUID, Session> SESSIONS = new HashMap<>();
  /** The last text the editor wrote for each season: undo refuses when the file on disk is no longer that (somebody edited it by hand). */
  private static final Map<String, String> LAST_WRITTEN = new HashMap<>();
  /** The item stacks (heavy: they carry every component) are sent only for the rows the screen is showing. */
  static final int STACK_WINDOW = 12;

  private PaseEditor() {}

  static final class Session {
    final UUID token = UUID.randomUUID();
    String seasonId;
    SeasonDraft draft;
    /** The file as it was read: a save refuses to overwrite a file somebody else changed meanwhile. */
    String fileText;
    Set<String> existingCommands;
    /** The missions and settings (config/zianutilities-pase.json) and the file text they were read from, with the same check against a file changed meanwhile. */
    MissionsDraft mdraft;
    String configText;
    /** Why the missions tabs are off (a Tr.enc text), empty when they work; the rewards editor opens anyway. */
    String mProblem = "";
    /** True while the screen shows a missions tab: only then is the missions view built and sent. */
    boolean missionsFocus;
    /** True while the "Comandos permitidos" panel is open: only then the list is sent. */
    boolean commandsFocus;
    /** What the last refused save asked to confirm (an immediate reset); only a second save of the very same draft goes through. */
    String confirmed;
    long seen;
    /** What the screen is showing: its stacks are the only ones sent. */
    Track focusTrack = Track.FREE;
    int focusLevel = 1, focusOffset;
    /** The calendar tabs: its draft, the file text it was read from, why it cannot be edited (a Tr.enc text) and whether the screen is showing it. */
    CalendarEditor.Draft cal;
    String calText;
    String calProblem = "";
    boolean calFocus;

    Session(String seasonId, long now) {
      this.seasonId = seasonId;
      this.seen = now;
    }
  }

  private static boolean allowed(ServerPlayer p) { return PaseModule.server != null && UtilitiesPermissions.opOnly(p, "admin.pase"); }

  static void tell(ServerPlayer p, net.minecraft.network.chat.Component c) { p.sendSystemMessage(Messages.format(c)); }

  static void open(ServerPlayer p) {
    try {
      if (!allowed(p)) {
        tell(p, Tr.c("zianutilities.pase.editor.no_permission", "Solo los OP pueden editar los premios del pase.").withStyle(ChatFormatting.RED));
        return;
      }
      if (!NetworkRegistry.hasChannel(p.connection, PaseEditorNetwork.State.TYPE.id())) {
        tell(p, Tr.c("zianutilities.pase.editor.client_missing", "Instala Zian Utilities también en el cliente para abrir el editor de premios").withStyle(ChatFormatting.RED));
        return;
      }
      SESSIONS.keySet().removeIf(id -> PaseModule.server.getPlayerList().getPlayer(id) == null);
      /* With the pass off the editor still opens: only the settings tab, to turn it on. */
      Session s = PaseModule.active() ? load(PaseModule.seasons.current().id()) : new Session("", System.currentTimeMillis());
      s.seen = System.currentTimeMillis();
      CalendarEditor.load(s);
      SESSIONS.put(p.getUUID(), s);
      p.closeContainer();
      PaseEditorNetwork.send(p, state(p, s, "", true));
      PaseModule.LOG.info("[ZIAN-AUDIT] action=pase_editor_open admin={} season={}", p.getUUID(), s.seasonId);
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.warn("No se pudo abrir el editor de premios para {}: {}", p.getGameProfile().getName(), failure.toString());
      tell(p, Tr.c("zianutilities.pase.editor.cannot_open", "No se puede abrir el editor de premios: %s", PaseMessages.problem(failure)).withStyle(ChatFormatting.RED));
    }
  }

  /** Reads the season file as it is on disk, without validating items (the editor has to show the broken ones). Refuses a file it cannot read, so it never overwrites a newer format. */
  private static Session load(String seasonId) throws IOException {
    PaseRewards.rewardsOf(seasonId);
    Path file = PaseRewards.seasonFile(seasonId);
    if (!StorageFiles.exists(file)) throw PaseRewardJson.bad("file_missing", "Falta el archivo config/%s", file.getFileName().toString());
    String text = StorageFiles.readString(file);
    SeasonRewards parsed = PaseRewardJson.parseSeason(text, PaseModule.config.rules().levels());
    /* The screen packet bounds every list: refuse a hand-written file bigger than that instead of disconnecting the client. */
    int biggest = parsed.loot().size();
    for (var l : parsed.levels().values()) biggest = Math.max(biggest, Math.max(l.free().size(), l.premium().size()));
    if (parsed.loot().size() > SeasonDraft.MAX_LOOT || biggest > PaseEditorNetwork.MAX_ROWS)
      throw PaseRewardJson.bad("editor_too_big", "El archivo tiene demasiadas entradas para el editor (máximo %s por lista); recórtalo a mano", SeasonDraft.MAX_LOOT);
    Session s = new Session(seasonId, System.currentTimeMillis());
    s.fileText = text;
    s.draft = SeasonDraft.of(parsed, PaseModule.config.rules().levels());
    s.existingCommands = commandsOf(parsed);
    try {
      s.configText = StorageFiles.readString(PaseModule.configPath());
      s.mdraft = PaseMissionsJson.read(s.configText);
    } catch (IOException | RuntimeException bad) {
      PaseModule.LOG.warn("El editor del pase abre sin las pestañas de misiones: {}", bad.toString());
      s.mdraft = null;
      s.mProblem = Tr.errEnc(bad);
    }
    s.focusLevel = parsed.levels().isEmpty() ? 1 : new java.util.TreeMap<>(parsed.levels()).firstKey();
    return s;
  }

  private static Set<String> commandsOf(SeasonRewards s) {
    Set<String> out = new HashSet<>();
    s.levels().values().forEach(l -> {
      for (PaseReward r : l.free()) addCommands(out, r);
      for (PaseReward r : l.premium()) addCommands(out, r);
    });
    s.loot().forEach(e -> {
      addCommands(out, e.reward());
    });
    return out;
  }

  private static void addCommands(Set<String> out, PaseReward r) {
    if (r.kind() == PaseReward.Kind.COMMAND) out.add(r.command());
    for (var e : r.table()) addCommands(out, e.reward());
  }

  static void close(UUID id) { SESSIONS.remove(id); }

  static void handle(ServerPlayer p, PaseEditorNetwork.Action a) {
    Session s = SESSIONS.get(p.getUUID());
    long now = System.currentTimeMillis();
    if (s == null || !s.token.toString().equals(a.session()) || now - s.seen > TTL_MILLIS || !allowed(p)) {
      SESSIONS.remove(p.getUUID());
      tell(p, Tr.c("zianutilities.pase.editor.session_expired", "La sesión del editor venció; ábrelo de nuevo").withStyle(ChatFormatting.RED));
      return;
    }
    s.seen = now;
    if (a.op() == PaseEditorNetwork.CLOSE) {
      SESSIONS.remove(p.getUUID());
      return;
    }
    try {
      Notice n = apply(p, s, a);
      PaseEditorNetwork.send(p, state(p, s, n.text, n.ok));
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.warn("Acción del editor de premios inválida de {}: {}", p.getGameProfile().getName(), failure.toString());
      SESSIONS.remove(p.getUUID());
      if (failure instanceof IOException) tell(p, Tr.c("zianutilities.pase.editor.cannot_open", "No se puede abrir el editor de premios: %s", PaseMessages.problem(failure)).withStyle(ChatFormatting.RED));
      else tell(p, Tr.c("zianutilities.pase.editor.session_expired", "La sesión del editor venció; ábrelo de nuevo").withStyle(ChatFormatting.RED));
    }
  }

  record Notice(String text, boolean ok) {
    static final Notice NONE = new Notice("", true);

    static Notice ok(String key, String es, Object... args) { return new Notice(Tr.enc(key, es, args), true); }

    static Notice fail(String key, String es, Object... args) { return new Notice(Tr.enc(key, es, args), false); }

    static Notice fail(Problem p) { return new Notice(Tr.enc(p.key(), p.es(), p.args().toArray()), false); }
  }

  private static Notice apply(ServerPlayer p, Session s, PaseEditorNetwork.Action a) throws IOException {
    s.calFocus = a.track() == PaseEditorNetwork.CAL_DAYS || a.track() == PaseEditorNetwork.CAL_SET;
    if (a.op() == PaseEditorNetwork.ENABLE) return enable(p, s, a.value() != 0);
    if (s.calFocus) return CalendarEditor.apply(p, s, a);
    if (!PaseModule.active() || s.draft == null) return a.op() == PaseEditorNetwork.REFRESH ? Notice.NONE : Notice.fail("zianutilities.pase.editor.pass_off", "El pase está apagado: actívalo en Ajustes para editar el resto");
    if (a.op() >= PaseEditorNetwork.CMD_VIEW && a.op() <= PaseEditorNetwork.CMD_REMOVE) return commands(p, s, a);
    s.missionsFocus = a.track() >= PaseEditorNetwork.DAILY;
    if (a.track() >= PaseEditorNetwork.DAILY || a.op() >= PaseEditorNetwork.M_REMOVE) return PaseMissionsEditor.apply(p, s, a);
    Track[] tracks = Track.values();
    if (a.track() < 0 || a.track() >= tracks.length) throw new IllegalArgumentException("track " + a.track());
    Track track = tracks[a.track()];
    var d = s.draft;
    int lv = a.level();
    s.focusTrack = track;
    if (track != Track.LOOT) s.focusLevel = lv;
    if (a.op() == PaseEditorNetwork.REFRESH) s.focusOffset = Math.max(0, a.index());
    switch (a.op()) {
      case PaseEditorNetwork.REFRESH -> {
        return Notice.NONE;
      }
      case PaseEditorNetwork.ADD -> {
        PaseReward r = parseNew(a.text());
        if (r == null) return Notice.fail("zianutilities.pase.editor.bad_reward", "La recompensa no es válida");
        if (r.kind() == PaseReward.Kind.RANDOM && track == Track.LOOT) return Notice.fail("zianutilities.pase.editor.random_in_loot", "El sorteo de los niveles extra no admite un premio aleatorio");
        /* A new row never gets the exception for commands already in the file: it would let an OP 2 duplicate one. */
        Problem bad = check(p, s, r, Set.of());
        if (bad == null && r.kind() == PaseReward.Kind.COMMAND) bad = RewardChecks.checkForAdd(r, p.hasPermissions(4), PaseRewards.commands());
        /* Only a new row must leave a species to give: the rows already in the file are not blocked for it (the generation filter can change). */
        if (bad == null && PaseDelivery.speciesProblem(r) instanceof LocalizedException.Info info) bad = new Problem(-1, info.key(), info.es(), java.util.Arrays.stream(info.args()).map(o -> o instanceof Number ? o : (Object) String.valueOf(o)).toList());
        if (bad != null) return Notice.fail(bad);
        /* A reward added now is not owed to players who already reached that level (rule 7): the planner compares this with the level event. */
        if (track != Track.LOOT) r = r.withAddedAt(PaseModule.CLOCK.millis());
        int weight = track == Track.LOOT ? (int) Math.max(1, Math.min(1_000_000, a.value())) : 1;
        return d.add(track, lv, r, weight) ? Notice.ok("zianutilities.pase.editor.added", "Recompensa añadida (sin guardar todavía)")
            : Notice.fail("zianutilities.pase.editor.list_full", "No caben más recompensas en esa lista");
      }
      case PaseEditorNetwork.REMOVE -> {
        return d.remove(track, lv, a.index()) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.MOVE -> {
        return d.move(track, lv, a.index(), (int) Math.max(-1, Math.min(1, a.value()))) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.WEIGHT -> {
        if (track != Track.LOOT) throw new IllegalArgumentException("weight outside the loot table");
        /* The weight is stored as sent, even when it is 0 or negative: the save refuses it with a message, never a silent fix. */
        return d.setWeight(a.index(), (int) Math.max(-1, Math.min(1_000_000, a.value()))) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.ACTIVE -> {
        if (track != Track.LOOT) throw new IllegalArgumentException("active outside the loot table");
        return d.setActive(a.index(), a.value() != 0) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_row", "Esa fila ya no existe");
      }
      case PaseEditorNetwork.QUANTITY -> {
        return d.setQuantity(track, lv, a.index(), a.value()) ? Notice.NONE : Notice.fail("zianutilities.pase.editor.bad_quantity", "Esa cantidad no es válida para la recompensa");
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
      default -> throw new IllegalArgumentException("op " + a.op());
    }
  }

  /** Turns the pass on or off. Turning it off needs a second press (the players stop earning XP); the editor then shows the new state. */
  private static Notice enable(ServerPlayer p, Session s, boolean on) throws IOException {
    if (!on && PaseModule.active() && !"off".equals(s.confirmed)) {
      s.confirmed = "off";
      return Notice.fail("zianutilities.pase.activation.confirm_off", "Los jugadores dejarán de ganar XP y no se reparten premios. Pulsa «Pase activo» otra vez para apagarlo");
    }
    s.confirmed = null;
    Notice n = PaseActivation.set(on, p.getUUID(), p.getGameProfile().getName());
    if (!n.ok()) return n;
    if (PaseModule.active()) {
      Session fresh = load(PaseModule.seasons.current().id());
      s.seasonId = fresh.seasonId;
      s.draft = fresh.draft;
      s.fileText = fresh.fileText;
      s.existingCommands = fresh.existingCommands;
      s.mdraft = fresh.mdraft;
      s.configText = fresh.configText;
      s.mProblem = fresh.mProblem;
      s.focusLevel = fresh.focusLevel;
    } else {
      s.draft = null;
      s.mdraft = null;
    }
    return n;
  }

  /**
   * The "Comandos permitidos" panel: anybody who can open the editor sees the list; only an OP of level 4 changes it, checked here on every action. The change needs the
   * same action twice (the first answer asks to confirm), is written atomically with a copy in config-backups and a line in changes.jsonl, and a command that rewards still use stays.
   */
  static Notice commands(ServerPlayer p, Session s, PaseEditorNetwork.Action a) throws IOException {
    if (a.op() == PaseEditorNetwork.CMD_VIEW) {
      s.commandsFocus = a.value() != 0;
      return Notice.NONE;
    }
    boolean add = a.op() == PaseEditorNetwork.CMD_ADD;
    List<String> current;
    try {
      current = PaseRewards.readCommandList(PaseRewards.commandsFile());
    } catch (IOException | RuntimeException unreadable) {
      /* Fail closed: an unreadable file is never overwritten with a list built from nothing. */
      PaseModule.LOG.error("[ZIAN-AUDIT] La lista de comandos permitidos no se puede leer y no se cambia nada: {}", unreadable.toString());
      return Notice.fail("zianutilities.pase.cmdlist.corrupt", "La lista de comandos permitidos no se puede leer (%s): no se cambia nada hasta que se arregle el archivo", String.valueOf(unreadable.getMessage()));
    }
    String command = CommandList.normalize(a.text());
    boolean op4 = p.hasPermissions(4);
    Problem bad = add ? CommandList.checkAdd(current, command, op4) : CommandList.checkRemove(current, command, op4, PaseRewards.commandUses(command));
    if (bad != null) {
      s.confirmed = null;
      return Notice.fail(bad);
    }
    String key = (add ? "add|" : "remove|") + command;
    if (!key.equals(s.confirmed)) {
      s.confirmed = key;
      return add ? Notice.fail("zianutilities.pase.cmdlist.confirm_add", "Se podrá ejecutar «%s» como premio. Pulsa otra vez para confirmar", command)
          : Notice.fail("zianutilities.pase.cmdlist.confirm_remove", "«%s» dejará de poder usarse como premio. Pulsa otra vez para confirmar", command);
    }
    s.confirmed = null;
    List<String> next = new ArrayList<>(current);
    if (add) next.add(command);
    else next.remove(command);
    Path file = PaseRewards.commandsFile();
    String onDisk = StorageFiles.exists(file) ? StorageFiles.readString(file) : PaseRewardJson.whitelistDefaultJson();
    String text = PaseRewardJson.whitelistToJson(next);
    PaseRewardJson.parseWhitelist(text);
    Path dir = PaseModule.dataDir();
    ConfigHistory history = new ConfigHistory(file, dir.resolve("config-backups"), dir.resolve("changes.jsonl"), 10, Clock.systemUTC());
    Path backup = history.backupIfChanged();
    try {
      PaseRewards.writeNew(file, text);
      PaseRewards.forgetCommands();
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.error("No se pudo guardar la lista de comandos permitidos; se restaura el archivo anterior: {}", failure.toString());
      try {
        PaseRewards.writeNew(file, onDisk);
      } catch (IOException | RuntimeException worse) {
        PaseModule.LOG.error("[ZIAN-AUDIT] No se pudo restaurar {}: la copia anterior está en config-backups", file, worse);
      }
      PaseRewards.forgetCommands();
      history.discard(backup);
      return Notice.fail("zianutilities.pase.editor.save_failed", "No se pudo guardar: se conserva el archivo anterior (%s)", String.valueOf(failure.getMessage()));
    }
    record(history, p, "comandos permitidos: " + (add ? "añadir " : "quitar ") + command);
    PaseModule.LOG.info("[ZIAN-AUDIT] action=pase_commands_{} admin={} command={}", add ? "add" : "remove", p.getUUID(), command);
    return add ? Notice.ok("zianutilities.pase.cmdlist.added", "«%s» añadido a la lista de comandos permitidos", command) : Notice.ok("zianutilities.pase.cmdlist.removed", "«%s» quitado de la lista", command);
  }

  /** Any kind of reward can be created from the screen; the reward comes as the season file writes it. */
  static PaseReward parseNew(String text) {
    try {
      return PaseRewardJson.reward(JsonParser.parseString(text).getAsJsonObject());
    } catch (RuntimeException invalid) {
      return null;
    }
  }

  /** The reason a reward cannot be saved now, or null. The server decides: OP level 4 and the whitelist for commands, the registries for items, the AveCoins list for coins. */
  private static Problem check(ServerPlayer p, Session s, PaseReward r) { return check(p, s, r, s.existingCommands); }

  static Problem check(ServerPlayer p, Session s, PaseReward r, Set<String> existing) {
    Set<String> whitelist = PaseRewards.commands();
    Problem bad = RewardChecks.check(r, p.hasPermissions(4), whitelist, existing);
    if (bad != null) return bad;
    if (r.kind() == PaseReward.Kind.ITEM) {
      ResourceLocation id = ResourceLocation.tryParse(r.item());
      if (id == null || !BuiltInRegistries.ITEM.containsKey(id) || BuiltInRegistries.ITEM.get(id) == Items.AIR) return new Problem(-1, RewardChecks.ERR_ITEM, RewardChecks.ES_ITEM, List.of(r.item()));
    }
    RuntimeException other = PaseDelivery.validate(r, p.registryAccess(), whitelist);
    if (other == null) return null;
    if (other instanceof LocalizedException.Info info) {
      List<Object> args = new ArrayList<>();
      for (Object o : info.args()) args.add(o instanceof Number ? o : String.valueOf(o));
      return new Problem(-1, info.key(), info.es(), args);
    }
    return new Problem(-1, "zianutilities.pase.problem.generic", "%s", List.of(String.valueOf(other.getMessage())));
  }

  private static void reload(Session s) throws IOException {
    Session fresh = load(s.seasonId);
    s.draft = fresh.draft;
    s.fileText = fresh.fileText;
    s.existingCommands = fresh.existingCommands;
  }

  private static ConfigHistory history(String seasonId) {
    Path dir = PaseModule.dataDir();
    return new ConfigHistory(PaseRewards.seasonFile(seasonId), dir.resolve("config-backups"), dir.resolve("changes.jsonl"), 10, Clock.systemUTC());
  }

  static void record(ConfigHistory history, ServerPlayer p, String summary) {
    try {
      history.record(p.getUUID(), p.getGameProfile().getName(), "pase", summary);
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.warn("[ZIAN-AUDIT] No se pudo escribir changes.jsonl", failure);
    }
  }

  private static Notice save(ServerPlayer p, Session s) throws IOException {
    var problems = s.draft.validate(r -> check(p, s, r));
    if (!problems.isEmpty()) return Notice.fail("zianutilities.pase.editor.not_saved", "No se ha guardado nada. Problemas por corregir: %s", problems.size());
    if (s.draft.changes().isEmpty()) return Notice.fail("zianutilities.pase.editor.no_changes", "No hay cambios que guardar");
    Path file = PaseRewards.seasonFile(s.seasonId);
    String onDisk = StorageFiles.readString(file);
    if (!onDisk.equals(s.fileText)) {
      reload(s);
      return Notice.fail("zianutilities.pase.editor.file_changed", "El archivo cambió mientras editabas; se ha vuelto a leer y tus cambios se han descartado");
    }
    String text = PaseRewardJson.toJson(s.draft.toRewards());
    PaseRewardJson.parseSeason(text, PaseModule.config.rules().levels());
    ConfigHistory history = history(s.seasonId);
    Path backup = history.backupIfChanged();
    String summary = "editor " + s.seasonId + ": " + String.join("; ", s.draft.changes().subList(0, Math.min(8, s.draft.changes().size()))) + (s.draft.changes().size() > 8 ? " (+" + (s.draft.changes().size() - 8) + ")" : "");
    try {
      PaseRewards.writeNew(file, text);
      Throwable bad = PaseRewards.reloadSeason(s.seasonId);
      if (bad != null) throw new IllegalStateException(String.valueOf(bad.getMessage()), bad);
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.error("El editor de premios no pudo guardar {}; se restaura el archivo anterior: {}", s.seasonId, failure.toString());
      try {
        PaseRewards.writeNew(file, onDisk);
      } catch (IOException | RuntimeException worse) {
        PaseModule.LOG.error("[ZIAN-AUDIT] No se pudo restaurar {}: la copia anterior está en config-backups", file, worse);
      }
      PaseRewards.reloadSeason(s.seasonId);
      history.discard(backup);
      return Notice.fail("zianutilities.pase.editor.save_failed", "No se pudo guardar: se conserva el archivo anterior (%s)", String.valueOf(failure.getMessage()));
    }
    LAST_WRITTEN.put(s.seasonId, text);
    record(history, p, summary);
    PaseModule.LOG.info("[ZIAN-AUDIT] action=pase_editor_save admin={} season={} summary={}", p.getUUID(), s.seasonId, summary);
    reload(s);
    return Notice.ok("zianutilities.pase.editor.saved", "Guardado. Los premios ya planificados no cambian");
  }

  private static Notice undo(ServerPlayer p, Session s) throws IOException {
    Path file = PaseRewards.seasonFile(s.seasonId);
    String before = StorageFiles.readString(file);
    String last = LAST_WRITTEN.get(s.seasonId);
    if (last != null && !last.equals(before)) return Notice.fail("zianutilities.pase.editor.undo_hand_edit", "El archivo se editó a mano después del último guardado del editor; no se deshace para no perder esos cambios");
    ConfigHistory history = history(s.seasonId);
    if (!history.undoSafely()) return Notice.fail("zianutilities.pase.editor.nothing_to_undo", "No hay cambios que deshacer");
    Throwable bad = PaseRewards.reloadSeason(s.seasonId);
    if (bad != null) {
      PaseRewards.writeNew(file, before);
      PaseRewards.reloadSeason(s.seasonId);
      reload(s);
      return Notice.fail("zianutilities.pase.editor.undo_failed", "La copia anterior ya no es válida (%s); se conserva el archivo actual", String.valueOf(bad.getMessage()));
    }
    LAST_WRITTEN.put(s.seasonId, StorageFiles.readString(file));
    record(history, p, "deshacer último cambio (editor " + s.seasonId + ")");
    PaseModule.LOG.info("[ZIAN-AUDIT] action=pase_editor_undo admin={} season={}", p.getUUID(), s.seasonId);
    reload(s);
    return Notice.ok("zianutilities.pase.editor.undone", "Último cambio deshecho");
  }

  // ---------------------------------------------------------------- what the screen gets

  static String enc(Problem p) { return Tr.enc(p.key(), p.es(), p.args().toArray()); }

  /** True when the screen showing {@code focus} needs the real stack of this row (the others get only the item id). */
  static boolean wantsStack(Track focusTrack, int focusLevel, int focusOffset, Track track, int level, int index) {
    if (track != focusTrack || (track != Track.LOOT && level != focusLevel)) return false;
    return index >= focusOffset && index < focusOffset + STACK_WINDOW;
  }

  private static RowView view(WeightedList.Row<PaseReward> row, Problem problem, ServerPlayer p, boolean stackWanted) {
    PaseReward r = row.payload();
    ItemStack stack = ItemStack.EMPTY;
    String text;
    long quantity = 0;
    switch (r.kind()) {
      case ITEM -> {
        text = r.item();
        quantity = r.count();
        try {
          if (stackWanted) stack = PaseDelivery.stack(r, p.registryAccess());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException missing) {
          /* An item that does not exist (a removed mod) has no stack: the row shows its id, marked as not valid. */
        }
      }
      case COINS -> {
        text = r.currency();
        quantity = r.amount();
      }
      case COMMAND -> text = r.command();
      default -> text = PaseRewardJson.toJsonLight(r).toString();
    }
    if (text.length() > 200 && r.kind() != PaseReward.Kind.POKEMON && r.kind() != PaseReward.Kind.RANDOM) text = text.substring(0, 200);
    else if (text.length() > 7000) text = text.substring(0, 7000);
    return new RowView(r.id() == null ? "" : r.id(), (byte) r.kind().ordinal(), stack, text, quantity, row.weight(), row.active(), problem == null ? "" : enc(problem));
  }

  static List<RowView> views(WeightedList<PaseReward> list, Track track, int level, Map<String, Problem> problems, ServerPlayer p, Session s) {
    List<RowView> out = new ArrayList<>();
    for (int i = 0; i < list.size(); i++) out.add(view(list.get(i), problems.get(track + "|" + level + "|" + i), p, wantsStack(s.focusTrack, s.focusLevel, s.focusOffset, track, level, i)));
    return out;
  }

  private static PaseEditorNetwork.State state(ServerPlayer p, Session s, String notice, boolean ok) {
    if (s.calFocus) return CalendarEditor.state(p, s, notice, ok);
    if (s.draft == null || !PaseModule.active()) return new PaseEditorNetwork.State(s.token.toString(), "", 0, 0, p.hasPermissions(4), false, List.of(), List.of(), 0, "", notice, ok, PaseMissionsEditor.view(s), false, List.of(), CalendarEditor.view(s));
    var found = s.draft.validate(r -> check(p, s, r));
    Map<String, Problem> problems = new HashMap<>();
    for (var l : found) problems.putIfAbsent(l.track() + "|" + l.level() + "|" + l.problem().row(), l.problem());
    List<LevelView> levels = new ArrayList<>();
    for (int n = 1; n <= s.draft.levelCap(); n++) {
      var free = s.draft.list(Track.FREE, n);
      var premium = s.draft.list(Track.PREMIUM, n);
      if (free.size() + premium.size() > 0) levels.add(new LevelView(n, views(free, Track.FREE, n, problems, p, s), views(premium, Track.PREMIUM, n, problems, p, s)));
    }
    String first = found.isEmpty() ? "" : enc(found.get(0).problem());
    return new PaseEditorNetwork.State(s.token.toString(), s.seasonId, s.draft.levelCap(), s.draft.extraEvery(), p.hasPermissions(4), !s.draft.changes().isEmpty(), List.copyOf(levels),
        views(s.draft.list(Track.LOOT, 0), Track.LOOT, 0, problems, p, s), found.size(), first, notice, ok, PaseMissionsEditor.view(s), true, s.commandsFocus ? PaseRewards.commandList() : List.of(), CalendarEditor.view(s));
  }
}
