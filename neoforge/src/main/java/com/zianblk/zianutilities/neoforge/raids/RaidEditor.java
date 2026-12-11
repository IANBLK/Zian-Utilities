package com.zianblk.zianutilities.neoforge.raids;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.config.ConfigHistory;
import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.pase.LootTable;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.pase.RaidExtraChecks;
import com.zianblk.zianutilities.neoforge.pase.RaidExtraTable;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * Server side of the raids editor, for the two files (config/zianutilities-raids.json and config/zianutilities-weekly-raids.json). Only OPs (admin.raid, a LuckPerms FALSE wins).
 * The client edits a draft and sends a whole document; here it is checked again from scratch (the shared field checks, the real parsers, and what needs the game: items,
 * species, loot tables, commands only for OP 4 and from the whitelist). A save writes atomically with a copy in config-backups and a line in changes.jsonl, loads it
 * back through the module's own reload, and puts the old file back if that fails. A file that changed on disk since the editor read it is never overwritten.
 * Nothing is saved while anything is wrong. Everything runs on the server thread.
 */
final class RaidEditor {
  private static final long TTL_MILLIS = 30 * 60_000L;
  private static final Map<UUID, Session> SESSIONS = new HashMap<>();

  private RaidEditor() {}

  private static final class Session {
    final UUID token = UUID.randomUUID();
    /** The files as they were read: a save refuses to overwrite a file somebody else changed meanwhile. */
    String raidsDisk = "", weeklyDisk = "";
    String raidsProblem = "", weeklyProblem = "";
    List<String> denied = List.of();
    long seen;
  }

  record Notice(String text, boolean ok, String path) {
    static final Notice NONE = new Notice("", true, "");

    static Notice ok(String key, String es, Object... args) { return new Notice(Tr.enc(key, es, args), true, ""); }

    static Notice fail(String path, String key, String es, Object... args) { return new Notice(Tr.enc(key, es, args), false, path); }

    static Notice fail(String path, Problem p) { return new Notice(Tr.enc(p.key(), p.es(), p.args().toArray()), false, path); }

    static Notice fail(RaidEditorChecks.Issue i) { return new Notice(Tr.enc(i.key(), i.es(), i.args().toArray()), false, i.path()); }
  }

  private static boolean allowed(ServerPlayer p) { return RaidsModule.server != null && UtilitiesPermissions.opOnly(p, "admin.raid"); }

  private static void tell(ServerPlayer p, net.minecraft.network.chat.Component c) { p.sendSystemMessage(Messages.format(c)); }

  static void open(ServerPlayer p) {
    try {
      if (!allowed(p)) {
        tell(p, Tr.c("zianutilities.raids.editor.no_permission", "Solo los OP pueden editar las raids.").withStyle(ChatFormatting.RED));
        return;
      }
      if (!NetworkRegistry.hasChannel(p.connection, RaidEditorNetwork.State.TYPE.id())) {
        tell(p, Tr.c("zianutilities.raids.editor.client_missing", "Instala Zian Utilities también en el cliente para abrir el editor de raids").withStyle(ChatFormatting.RED));
        return;
      }
      SESSIONS.keySet().removeIf(id -> RaidsModule.server.getPlayerList().getPlayer(id) == null);
      Session s = new Session();
      s.seen = System.currentTimeMillis();
      read(s);
      s.denied = denied();
      SESSIONS.put(p.getUUID(), s);
      p.closeContainer();
      RaidEditorNetwork.send(p, state(p, s, Notice.NONE));
      RaidsModule.LOG.info("[ZIAN-AUDIT] action=raid_editor_open admin={}", p.getUUID());
    } catch (RuntimeException failure) {
      RaidsModule.LOG.warn("No se pudo abrir el editor de raids para {}: {}", p.getGameProfile().getName(), failure.toString());
      tell(p, Tr.c("zianutilities.raids.editor.cannot_open", "No se puede abrir el editor de raids: %s", String.valueOf(failure.getMessage())).withStyle(ChatFormatting.RED));
    }
  }

  /** Reads both files as they are on disk. A file that cannot be read keeps its tab closed (with the reason) and is never overwritten. */
  private static void read(Session s) {
    s.raidsProblem = s.weeklyProblem = "";
    s.raidsDisk = s.weeklyDisk = "";
    try {
      s.raidsDisk = StorageFiles.readString(RaidsModule.configPath());
      RaidsConfig.parse(s.raidsDisk);
    } catch (IOException | RuntimeException bad) {
      s.raidsProblem = Tr.enc("zianutilities.raids.editor.file_unreadable", "El archivo no se puede leer, así que no se edita desde aquí hasta que se arregle (%s)", String.valueOf(bad.getMessage()));
    }
    try {
      s.weeklyDisk = StorageFiles.readString(WeeklyRuntime.configPath());
      WeeklyConfig.parse(s.weeklyDisk);
    } catch (IOException | RuntimeException bad) {
      s.weeklyProblem = Tr.enc("zianutilities.raids.editor.file_unreadable", "El archivo no se puede leer, así que no se edita desde aquí hasta que se arregle (%s)", String.valueOf(bad.getMessage()));
    }
  }

  /** The species the generation filter has closed, for the screen's autocomplete. */
  private static List<String> denied() {
    List<String> out = new ArrayList<>();
    try {
      for (String id : com.zianblk.zianutilities.neoforge.pase.PaseMons.speciesIds()) {
        if (out.size() >= RaidEditorNetwork.MAX_NAMES) break;
        if (RaidGenerationFilter.deniedWeeklySpecies(id)) out.add(id);
      }
    } catch (RuntimeException | LinkageError unavailable) {
      RaidsModule.LOG.warn("No se pudo leer el filtro de generaciones para el editor de raids: {}", unavailable.toString());
    }
    return out;
  }

  static void handle(ServerPlayer p, RaidEditorNetwork.Action a) {
    Session s = SESSIONS.get(p.getUUID());
    long now = System.currentTimeMillis();
    if (s == null || !s.token.toString().equals(a.session()) || now - s.seen > TTL_MILLIS || !allowed(p)) {
      SESSIONS.remove(p.getUUID());
      tell(p, Tr.c("zianutilities.raids.editor.session_expired", "La sesión del editor venció; ábrelo de nuevo").withStyle(ChatFormatting.RED));
      return;
    }
    s.seen = now;
    if (a.op() == RaidEditorNetwork.CLOSE) {
      SESSIONS.remove(p.getUUID());
      return;
    }
    try {
      Notice n = switch (a.op()) {
        case RaidEditorNetwork.SAVE_RAIDS -> save(p, s, false, a.text());
        case RaidEditorNetwork.SAVE_WEEKLY -> save(p, s, true, a.text());
        case RaidEditorNetwork.UNDO_RAIDS -> undo(p, s, false);
        case RaidEditorNetwork.UNDO_WEEKLY -> undo(p, s, true);
        case RaidEditorNetwork.FIX -> fix(p, s, a.text());
        case RaidEditorNetwork.REFRESH -> {
          read(s);
          yield Notice.ok("zianutilities.raids.editor.refreshed", "Archivos leídos de nuevo; los cambios sin guardar se han descartado");
        }
        default -> throw new IllegalArgumentException("op " + a.op());
      };
      RaidEditorNetwork.send(p, state(p, s, n));
    } catch (IOException | RuntimeException failure) {
      RaidsModule.LOG.warn("Acción inválida del editor de raids de {}: {}", p.getGameProfile().getName(), failure.toString());
      SESSIONS.remove(p.getUUID());
      tell(p, Tr.c("zianutilities.raids.editor.session_expired", "La sesión del editor venció; ábrelo de nuevo").withStyle(ChatFormatting.RED));
    }
  }

  // ---------------------------------------------------------------- the documents the screen gets

  private static String raidsDoc(Session s) {
    return s.raidsProblem.isEmpty() ? RaidsConfig.doc(RaidsConfig.parse(s.raidsDisk), true).toString() : "";
  }

  /** The weekly file as the screen edits it: every section written (defaults filled in) so what the admin sees is what runs; the raids stay as written. */
  static String weeklyDoc(String text) {
    WeeklyConfig cfg = WeeklyConfig.parse(text);
    JsonObject root = JsonParser.parseString(text).getAsJsonObject();
    root.addProperty("formatVersion", WeeklyConfig.FORMAT_VERSION);
    root.addProperty("enabled", cfg.enabled());
    JsonObject rot = section(root, "rotation");
    rot.addProperty("dayOfWeek", cfg.day().name());
    rot.addProperty("time", cfg.time().toString());
    if (!rot.has("zone")) rot.addProperty("zone", "");
    rot.addProperty("pickOrder", cfg.order().name());
    rot.addProperty("announce", cfg.announce());
    JsonObject ent = section(root, "entrance");
    ent.addProperty("dimension", cfg.entrance().dimension());
    RaidsConfig.putNum(ent, "x", cfg.entrance().x());
    RaidsConfig.putNum(ent, "y", cfg.entrance().y());
    RaidsConfig.putNum(ent, "z", cfg.entrance().z());
    RaidsConfig.putNum(ent, "yaw", cfg.entrance().yaw());
    JsonObject lim = section(root, "limits");
    lim.addProperty("attemptsPerWeek", cfg.attemptsPerWeek());
    lim.addProperty("rewardsPerWeek", cfg.rewardsPerWeek());
    JsonObject queue = section(root, "queue");
    queue.addProperty("turnSeconds", cfg.turnSeconds());
    queue.addProperty("maxTurnMinutes", cfg.maxTurnMinutes());
    JsonArray raids = root.has("raids") ? root.getAsJsonArray("raids") : new JsonArray();
    for (int i = 0; i < raids.size(); i++) {
      JsonObject r = raids.get(i).getAsJsonObject();
      r.addProperty("mode", cfg.raids().get(i).mode().name());
      r.addProperty("displayName", cfg.raids().get(i).displayName());
      var reward = cfg.raids().get(i).marks().reward();
      RaidsConfig.putNum(r, "rewardChance", reward.chance());
      r.addProperty("rewardIvMin", reward.ivMin());
      r.addProperty("rewardIvMax", reward.ivMax());
      r.addProperty("rewardPerfectIvs", reward.perfectIvs());
    }
    root.add("raids", raids);
    return root.toString();
  }

  private static JsonObject section(JsonObject root, String key) {
    if (!root.has(key)) root.add(key, new JsonObject());
    return root.getAsJsonObject(key);
  }

  private static RaidEditorNetwork.State state(ServerPlayer p, Session s, Notice n) {
    String weekly = "";
    if (s.weeklyProblem.isEmpty()) {
      try {
        weekly = weeklyDoc(s.weeklyDisk);
      } catch (RuntimeException bad) {
        s.weeklyProblem = Tr.enc("zianutilities.raids.editor.file_unreadable", "El archivo no se puede leer, así que no se edita desde aquí hasta que se arregle (%s)", String.valueOf(bad.getMessage()));
      }
    }
    boolean live = WeeklyRuntime.ready();
    return new RaidEditorNetwork.State(s.token.toString(), raidsDoc(s), s.raidsProblem, weekly, s.weeklyProblem, p.hasPermissions(4), n.text(), n.ok(), n.path(),
        live ? WeeklyRuntime.active.id() : "", live ? WeeklyRuntime.when(WeeklyRuntime.state.week.endsAt()) : "", s.denied);
  }

  // ---------------------------------------------------------------- saving

  private static Notice save(ServerPlayer p, Session s, boolean weekly, String text) throws IOException {
    if (!(weekly ? s.weeklyProblem : s.raidsProblem).isEmpty()) return Notice.fail("", "zianutilities.raids.editor.file_unreadable", "El archivo no se puede leer, así que no se edita desde aquí hasta que se arregle (%s)", "-");
    JsonObject doc;
    try {
      JsonElement parsed = JsonParser.parseString(text);
      if (!parsed.isJsonObject()) return Notice.fail("", RaidEditorChecks.ERR_PARSE, RaidEditorChecks.ES_PARSE, "El documento debe ser un objeto JSON");
      doc = parsed.getAsJsonObject();
    } catch (JsonParseException broken) {
      return Notice.fail("", RaidEditorChecks.ERR_PARSE, RaidEditorChecks.ES_PARSE, "JSON inválido");
    }
    doc.addProperty("formatVersion", weekly ? WeeklyConfig.FORMAT_VERSION : RaidsConfig.FORMAT_VERSION);
    String disk = weekly ? s.weeklyDisk : s.raidsDisk;
    Path file = weekly ? WeeklyRuntime.configPath() : RaidsModule.configPath();
    String onDisk = StorageFiles.exists(file) ? StorageFiles.readString(file) : "";
    if (!onDisk.equals(disk)) {
      read(s);
      return Notice.fail("", "zianutilities.raids.editor.file_changed", "El archivo cambió mientras editabas (otro OP o a mano); se ha vuelto a leer y tus cambios se han descartado");
    }
    List<RaidEditorChecks.Issue> issues = weekly ? RaidEditorChecks.weekly(doc) : RaidEditorChecks.raids(doc);
    if (!issues.isEmpty()) return Notice.fail(issues.get(0));
    Notice deep = weekly ? deepWeekly(p, doc, disk) : deepRaids(p, doc, disk);
    if (deep != null) return deep;
    String written = new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(doc) + "\n";
    try {
      if (weekly) WeeklyConfig.parse(written);
      else RaidsConfig.parse(written);
    } catch (RuntimeException bad) {
      return Notice.fail("", RaidEditorChecks.ERR_PARSE, RaidEditorChecks.ES_PARSE, String.valueOf(bad.getMessage()));
    }
    String summary = diff(normal(weekly, disk), normal(weekly, written));
    if (summary.isEmpty()) return Notice.fail("", "zianutilities.raids.editor.no_changes", "No hay cambios que guardar");
    ConfigHistory history = weekly ? WeeklyRuntime.history() : RaidsModule.history();
    Path backup = history.backupIfChanged();
    String error = null;
    try {
      writeAtomic(file, written);
      error = weekly ? WeeklyRuntime.reload() : RaidsModule.reload();
    } catch (IOException | RuntimeException failure) {
      error = String.valueOf(failure.getMessage());
    }
    if (error != null) {
      RaidsModule.LOG.error("El editor de raids no pudo guardar {}; se restaura el archivo anterior: {}", file.getFileName(), error);
      try {
        writeAtomic(file, onDisk);
      } catch (IOException | RuntimeException worse) {
        RaidsModule.LOG.error("[ZIAN-AUDIT] No se pudo restaurar {}: la copia anterior está en config-backups", file, worse);
      }
      if (weekly) WeeklyRuntime.reload();
      else RaidsModule.reload();
      history.discard(backup);
      return Notice.fail("", "zianutilities.raids.editor.save_failed", "No se pudo guardar: se conserva el archivo anterior (%s)", Tr.decS(error));
    }
    if (weekly) s.weeklyDisk = written;
    else s.raidsDisk = written;
    record(history, p, weekly ? "raids-semanal" : "raids", "editor: " + summary);
    RaidsModule.LOG.info("[ZIAN-AUDIT] action=raid_editor_save admin={} file={} summary={}", p.getUUID(), file.getFileName(), summary);
    if (weekly) return weeklySaved();
    return Notice.ok("zianutilities.raids.editor.saved", "Guardado y aplicado");
  }

  /** The crystal is moved to the saved entrance right away; if it cannot be, the OP is told why and what to do. */
  private static Notice weeklySaved() {
    String where = WeeklyRuntime.config == null ? "" : WeeklyRuntime.entranceText();
    return switch (WeeklyRuntime.placeNow()) {
      case "OK" -> Notice.ok("zianutilities.raids.editor.saved_weekly_crystal", "Guardado. El cristal semanal está en %s (el anterior se ha quitado). La raid en curso no cambia hasta la siguiente rotación", where);
      case "WAITING" -> Notice.ok("zianutilities.raids.editor.saved_weekly_waiting", "Guardado. Hay jugadores dentro del cristal anterior: se moverá a %s cuando salgan", where);
      case "FILTER" -> Notice.ok("zianutilities.raids.editor.saved_weekly_filter", "Guardado, pero el cristal no se coloca: el filtro de generación no permite al jefe de la semana. Abre su generación (ZianUtilities generation enable gen1) o elige otra raid");
      case "PEDESTAL" -> Notice.ok("zianutilities.raids.editor.saved_weekly_pedestal", "Guardado, pero esta versión de Raid Dens no encaja con el cristal: la raid usa el pedestal. Mira el log del servidor");
      case "NO_DIMENSION" -> Notice.ok("zianutilities.raids.editor.saved_weekly_dimension", "Guardado, pero la dimensión de la entrada no existe: usa «Usar mi ubicación» o escribe una dimensión válida");
      case "NOT_READY" -> Notice.ok("zianutilities.raids.editor.saved_weekly_off", "Guardado. El cristal semanal no se coloca porque la raid semanal está desactivada o pausada: actívala en Semanal o mira el log");
      default -> Notice.ok("zianutilities.raids.editor.saved_weekly_error", "Guardado, pero el cristal no se pudo colocar. Mira el log del servidor");
    };
  }

  private static void writeAtomic(Path file, String text) throws IOException {
    StorageFiles.createDirectories(file.getParent());
    Path temp = StorageFiles.createTempFile(file.getParent(), "zianutilities-raids-", ".tmp");
    try {
      StorageFiles.writeString(temp, text);
      StorageFiles.force(temp);
      StorageFiles.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      StorageFiles.deleteIfExists(temp);
    }
  }

  private static void record(ConfigHistory history, ServerPlayer p, String module, String summary) {
    try {
      history.record(p.getUUID(), p.getGameProfile().getName(), module, summary);
    } catch (IOException | RuntimeException failure) {
      RaidsModule.LOG.warn("[ZIAN-AUDIT] No se pudo escribir changes.jsonl", failure);
    }
  }

  // ---------------------------------------------------------------- what needs the game

  /** The rewards of the extra lists already on disk, as JSON text: only a row that is not among them is a NEW row (old rows are not blocked by a filter that changed). */
  private static Set<String> knownRewards(String diskText) {
    Set<String> out = new HashSet<>();
    try {
      collect(JsonParser.parseString(diskText), out);
    } catch (RuntimeException unreadable) {
      /* nothing is known: every row counts as new */
    }
    return out;
  }

  private static void collect(JsonElement e, Set<String> out) {
    if (e.isJsonObject()) {
      for (var en : e.getAsJsonObject().entrySet()) {
        if (en.getKey().equals("extraRewards") && en.getValue().isJsonArray()) {
          for (JsonElement row : en.getValue().getAsJsonArray()) if (row.isJsonObject() && row.getAsJsonObject().has("reward")) out.add(row.getAsJsonObject().get("reward").toString());
        } else collect(en.getValue(), out);
      }
    } else if (e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) collect(x, out);
  }

  private static Set<String> commandsOf(Set<String> knownRewardJson) {
    Set<String> out = new HashSet<>();
    for (String json : knownRewardJson) {
      try {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        if (o.has("command")) out.add(o.get("command").getAsString());
      } catch (RuntimeException ignored) {
        /* a reward that does not read has no command to keep */
      }
    }
    return out;
  }

  /** Checks the extra rewards of one list: every row with the pass editor's rules. Null when fine. */
  private static Notice extra(ServerPlayer p, JsonObject owner, String path, Set<String> known, Set<String> existingCommands) {
    if (!owner.has("extraRewards")) return null;
    List<LootTable.Entry> rows;
    try {
      rows = RaidExtraTable.parse(owner.get("extraRewards"), path);
    } catch (RuntimeException bad) {
      Problem pr = RaidExtraChecks.of(bad);
      return pr != null ? Notice.fail(path, pr) : Notice.fail(path, RaidEditorChecks.ERR_PARSE, RaidEditorChecks.ES_PARSE, String.valueOf(bad.getMessage()));
    }
    var json = owner.getAsJsonArray("extraRewards");
    for (int i = 0; i < rows.size(); i++) {
      var reward = rows.get(i).reward();
      Problem bad = RaidExtraChecks.check(p, reward, existingCommands);
      if (bad == null && !known.contains(json.get(i).getAsJsonObject().get("reward").toString())) bad = RaidExtraChecks.speciesProblem(reward);
      if (bad != null) return Notice.fail(path + "." + i, bad);
    }
    return null;
  }

  private static Notice deepRaids(ServerPlayer p, JsonObject doc, String disk) {
    /* The disk file may be an older format: its rewards are compared as the screen sends them back (the normalized document), not as written by hand. */
    String shown;
    try {
      shown = normal(false, disk);
    } catch (RuntimeException unreadable) {
      shown = disk;
    }
    Set<String> known = knownRewards(shown), commands = commandsOf(known);
    if (!doc.has("tiers") || !doc.get("tiers").isJsonObject()) return null;
    for (var e : doc.getAsJsonObject("tiers").entrySet()) {
      if (!e.getValue().isJsonObject()) continue;
      Notice n = extra(p, e.getValue().getAsJsonObject(), "tier." + e.getKey() + ".extra", known, commands);
      if (n != null) return n;
    }
    return null;
  }

  private static Notice deepWeekly(ServerPlayer p, JsonObject doc, String disk) {
    Set<String> known = knownRewards(disk), commands = commandsOf(known);
    Set<String> oldRaids = new HashSet<>();
    try {
      for (JsonElement r : JsonParser.parseString(disk).getAsJsonObject().getAsJsonArray("raids")) oldRaids.add(r.toString());
    } catch (RuntimeException unreadable) {
      /* every raid counts as changed */
    }
    if (doc.has("entrance") && doc.get("entrance").isJsonObject() && doc.getAsJsonObject("entrance").has("dimension")) {
      String dim = doc.getAsJsonObject("entrance").get("dimension").getAsString();
      boolean dimKnown = false;
      for (var key : RaidsModule.server.levelKeys()) if (key.location().toString().equals(dim)) dimKnown = true;
      if (!dimKnown) return Notice.fail("entrance.dimension", "zianutilities.raids.editor.err.dimension", "La dimensión «%s» no existe en este servidor", dim);
    }
    var raids = doc.has("raids") ? doc.getAsJsonArray("raids") : new JsonArray();
    Set<ResourceLocation> tables = null;
    for (int i = 0; i < raids.size(); i++) {
      JsonObject r = raids.get(i).getAsJsonObject();
      String path = "raid." + i;
      Notice n = extra(p, r, path + ".extra", known, commands);
      if (n != null) return n;
      if (oldRaids.contains(r.toString()) || !r.has("boss") || !r.get("boss").isJsonObject()) continue;
      JsonObject boss = r.getAsJsonObject("boss");
      String badItem = BossItems.unknown(boss);
      if (badItem != null) return Notice.fail(path + ".boss", "zianutilities.raids.editor.err.item", "El ítem «%s» del jefe no existe en este servidor", badItem);
      String species = boss.has("pokemon") && boss.get("pokemon").isJsonObject() && boss.getAsJsonObject("pokemon").has("species") ? boss.getAsJsonObject("pokemon").get("species").getAsString() : null;
      if (species != null) {
        if (!RaidExtraChecks.speciesExists(species)) return Notice.fail(path + ".boss.pokemon.species", "zianutilities.raids.editor.err.species", "Especie desconocida: %s", species);
        if (RaidGenerationFilter.deniedWeeklySpecies(species))
          return Notice.fail(path + ".boss.pokemon.species", "zianutilities.raids.editor.err.species_generation", "«%s» es de una generación cerrada en este servidor: actívala en el control de generaciones o elige otra especie", species);
      }
      if (boss.has("loot_table")) {
        if (tables == null) tables = new HashSet<>(RaidsModule.server.reloadableRegistries().getKeys(Registries.LOOT_TABLE));
        ResourceLocation id = ResourceLocation.tryParse(boss.get("loot_table").getAsString());
        if (id == null || !tables.contains(id))
          return Notice.fail(path + ".boss.loot_table", "zianutilities.raids.editor.err.loot_missing", "La tabla de botín «%s» no existe en este servidor (revisa el datapack de Raid Dens)", boss.get("loot_table").getAsString());
      }
    }
    return null;
  }

  // ---------------------------------------------------------------- undo and fix

  /** Goes back to the copy before the last change of one file (it keeps a copy of what is there now, so nothing is lost) and loads it; null when done, else the reason (a Tr.enc text). */
  static String undoFile(boolean weekly) throws IOException {
    Path file = weekly ? WeeklyRuntime.configPath() : RaidsModule.configPath();
    String before = StorageFiles.readString(file);
    ConfigHistory history = weekly ? WeeklyRuntime.history() : RaidsModule.history();
    if (!history.undoSafely()) return Tr.enc("zianutilities.raids.editor.nothing_to_undo", "No hay cambios que deshacer");
    String error = weekly ? WeeklyRuntime.reload() : RaidsModule.reload();
    if (error != null) {
      writeAtomic(file, before);
      if (weekly) WeeklyRuntime.reload();
      else RaidsModule.reload();
      return Tr.enc("zianutilities.raids.editor.undo_failed", "La copia anterior ya no es válida (%s); se conserva el archivo actual", Tr.decS(error));
    }
    return null;
  }

  private static Notice undo(ServerPlayer p, Session s, boolean weekly) throws IOException {
    String error = undoFile(weekly);
    read(s);
    if (error != null) return new Notice(error, false, "");
    record(weekly ? WeeklyRuntime.history() : RaidsModule.history(), p, weekly ? "raids-semanal" : "raids", "deshacer último cambio (editor)");
    RaidsModule.LOG.info("[ZIAN-AUDIT] action=raid_editor_undo admin={} file={}", p.getUUID(), weekly ? "weekly" : "duels");
    return Notice.ok("zianutilities.raids.editor.undone", "Último cambio deshecho");
  }

  /** Pins a raid of the SAVED list as the active one (the same as the command); the raid in course keeps its frozen copy. */
  private static Notice fix(ServerPlayer p, Session s, String id) {
    String error = WeeklyRuntime.fix(id);
    if (error != null) return new Notice(error, false, "");
    record(WeeklyRuntime.history(), p, "raids-semanal", "fijar " + id);
    RaidsModule.LOG.info("[ZIAN-AUDIT] action=raid_editor_fix admin={} raid={}", p.getUUID(), id);
    return Notice.ok("zianutilities.raids.editor.fixed", "Raid semanal fijada: %s", id);
  }

  // ---------------------------------------------------------------- the change log line

  /** Both files as the screen shows them (every field written), so a change is told by what it changes and not by how the old file was written. */
  private static String normal(boolean weekly, String text) {
    return weekly ? weeklyDoc(text) : RaidsConfig.doc(RaidsConfig.parse(text), true).toString();
  }

  private static void flatten(String prefix, JsonElement e, Map<String, String> out) {
    if (e.isJsonObject()) for (var en : e.getAsJsonObject().entrySet()) flatten(prefix.isEmpty() ? en.getKey() : prefix + "." + en.getKey(), en.getValue(), out);
    else if (e.isJsonArray() && prefix.endsWith("raids")) {
      JsonArray a = e.getAsJsonArray();
      for (int i = 0; i < a.size(); i++) {
        String key = a.get(i).isJsonObject() && a.get(i).getAsJsonObject().has("id") ? a.get(i).getAsJsonObject().get("id").getAsString() : String.valueOf(i);
        flatten(prefix + "[" + key + "]", a.get(i), out);
      }
    } else out.put(prefix, e.toString());
  }

  /** "path: before→after" for what changed between two texts (at most 8, then the count); empty when nothing did. */
  static String diff(String before, String after) {
    Map<String, String> a = new TreeMap<>(), b = new TreeMap<>();
    try {
      flatten("", JsonParser.parseString(before), a);
      flatten("", JsonParser.parseString(after), b);
    } catch (RuntimeException unreadable) {
      return before.equals(after) ? "" : "archivo reescrito";
    }
    a.remove("formatVersion");
    b.remove("formatVersion");
    List<String> changes = new ArrayList<>();
    Set<String> keys = new java.util.TreeSet<>(a.keySet());
    keys.addAll(b.keySet());
    for (String k : keys) {
      String x = a.get(k), y = b.get(k);
      if (java.util.Objects.equals(x, y)) continue;
      changes.add(k + ": " + clip(x == null ? "-" : x) + "→" + clip(y == null ? "-" : y));
    }
    if (changes.isEmpty() && !before.equals(after) && !a.equals(b)) return "archivo reescrito";
    return String.join("; ", changes.subList(0, Math.min(8, changes.size()))) + (changes.size() > 8 ? " (+" + (changes.size() - 8) + ")" : "");
  }

  private static String clip(String text) { return text.length() > 60 ? text.substring(0, 57) + "..." : text; }
}
