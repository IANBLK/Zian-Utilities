package com.zianblk.zianutilities.neoforge.breeding;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.config.ConfigHistory;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.economy.AvecoinsContractProbe;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server side of the breeding editor for zianutilities-breeding.json. Same permission as the breeding-admin commands (BreedingPermissions admin: LuckPerms first, then OP),
 * checked on open and on every action. A save checks the whole document again, writes atomically with a copy in config-backups and a line in changes.jsonl, and applies it
 * with the very reload of /ZianUtilities breeding-admin reload; if that fails the old file is put back. A file that changed on disk since the editor read it is never overwritten.
 * Jobs already running keep the base and minimum time they started with (BreedingJob stores them), so a change only affects crianzas started afterwards.
 */
final class BreedingEditor {
  private static final Logger LOG = LoggerFactory.getLogger("ZianUtilities/Breeding");
  private static final long TTL_MILLIS = 30 * 60_000L;
  private static final Map<UUID, Session> SESSIONS = new HashMap<>();
  private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

  private BreedingEditor() {}

  private static final class Session {
    final UUID token = UUID.randomUUID();
    /** The file as it was read: a save refuses to overwrite a file somebody else changed meanwhile ("" = no file yet). */
    String disk = "";
    String problem = "";
    long seen;
  }

  record Notice(String text, boolean ok, String path) {
    static final Notice NONE = new Notice("", true, "");

    static Notice ok(String key, String es, Object... args) { return new Notice(Tr.enc(key, es, args), true, ""); }

    static Notice fail(String path, String key, String es, Object... args) { return new Notice(Tr.enc(key, es, args), false, path); }

    static Notice fail(BreedingEditorChecks.Issue i) { return new Notice(Tr.enc(i.key(), i.es(), i.args().toArray()), false, i.path()); }
  }

  static boolean allowed(ServerPlayer p) { return BreedingRuntime.server != null && BreedingPermissions.allows(p, "admin", true); }

  private static void tell(ServerPlayer p, net.minecraft.network.chat.Component c) { p.sendSystemMessage(Messages.format(c)); }

  static Path configPath() { return FMLPaths.CONFIGDIR.get().resolve("zianutilities-breeding.json"); }

  private static ConfigHistory history() {
    Path dir = BreedingRuntime.server.getWorldPath(LevelResource.ROOT).resolve("data/zianutilities/breeding_v1");
    return new ConfigHistory(configPath(), dir.resolve("config-backups"), dir.resolve("changes.jsonl"), 10, Clock.systemUTC());
  }

  static void open(ServerPlayer p) {
    try {
      if (!allowed(p)) {
        tell(p, Tr.c("zianutilities.breeding.editor.no_permission", "Solo los OP pueden editar la crianza.").withStyle(ChatFormatting.RED));
        return;
      }
      if (!NetworkRegistry.hasChannel(p.connection, BreedingEditorNetwork.State.TYPE.id())) {
        tell(p, Tr.c("zianutilities.breeding.editor.client_missing", "Instala Zian Utilities también en el cliente para abrir el editor de crianza").withStyle(ChatFormatting.RED));
        return;
      }
      Session s = begin(p);
      p.closeContainer();
      BreedingEditorNetwork.send(p, state(s, Notice.NONE));
      LOG.info("[ZIAN-AUDIT] action=breeding_editor_open admin={}", p.getUUID());
    } catch (RuntimeException failure) {
      LOG.warn("No se pudo abrir el editor de crianza para {}: {}", p.getGameProfile().getName(), failure.toString());
      tell(p, Tr.c("zianutilities.breeding.editor.cannot_open", "No se puede abrir el editor de crianza: %s", String.valueOf(failure.getMessage())).withStyle(ChatFormatting.RED));
    }
  }

  private static Session begin(ServerPlayer p) {
    SESSIONS.keySet().removeIf(id -> BreedingRuntime.server.getPlayerList().getPlayer(id) == null);
    Session s = new Session();
    s.seen = System.currentTimeMillis();
    read(s);
    SESSIONS.put(p.getUUID(), s);
    return s;
  }

  /** Smoke only: when set, replies go here instead of the network (a fake player has no channel). */
  static java.util.function.Consumer<BreedingEditorNetwork.State> spy;

  /** Smoke only: a session without the channel check; returns its token. */
  static String beginForSmoke(ServerPlayer p) { return begin(p).token.toString(); }

  private static String unreadable(Exception bad) {
    return Tr.enc("zianutilities.breeding.editor.file_unreadable", "El archivo de crianza no se puede leer, así que no se edita desde aquí hasta que se arregle (%s)", String.valueOf(bad.getMessage()));
  }

  /** The file parsed the way the loader does (and with its validation); the defaults when there is no file yet. */
  static BreedingConfig parse(String text) {
    if (text.isEmpty()) return new BreedingConfig();
    BreedingConfig c = new Gson().fromJson(text, BreedingConfig.class);
    if (c == null) throw new IllegalArgumentException("vacío");
    c.validate();
    return c;
  }

  private static void read(Session s) {
    s.problem = "";
    s.disk = "";
    try {
      Path file = configPath();
      s.disk = StorageFiles.exists(file) ? StorageFiles.readString(file) : "";
      parse(s.disk);
    } catch (IOException | RuntimeException bad) {
      s.problem = unreadable(bad);
    }
  }

  static void handle(ServerPlayer p, BreedingEditorNetwork.Action a) {
    Session s = SESSIONS.get(p.getUUID());
    long now = System.currentTimeMillis();
    if (s == null || !s.token.toString().equals(a.session()) || now - s.seen > TTL_MILLIS || !allowed(p)) {
      SESSIONS.remove(p.getUUID());
      tell(p, Tr.c("zianutilities.breeding.editor.session_expired", "La sesión del editor venció; ábrelo de nuevo").withStyle(ChatFormatting.RED));
      return;
    }
    s.seen = now;
    if (a.op() == BreedingEditorNetwork.CLOSE) {
      SESSIONS.remove(p.getUUID());
      return;
    }
    try {
      Notice n = switch (a.op()) {
        case BreedingEditorNetwork.SAVE -> save(p, s, a.text());
        case BreedingEditorNetwork.UNDO -> undo(p, s);
        default -> throw new IllegalArgumentException("op " + a.op());
      };
      var reply = state(s, n);
      if (spy != null) spy.accept(reply);
      else BreedingEditorNetwork.send(p, reply);
    } catch (IOException | RuntimeException failure) {
      LOG.warn("Acción inválida del editor de crianza de {}: {}", p.getGameProfile().getName(), failure.toString());
      SESSIONS.remove(p.getUUID());
      tell(p, Tr.c("zianutilities.breeding.editor.session_expired", "La sesión del editor venció; ábrelo de nuevo").withStyle(ChatFormatting.RED));
    }
  }

  private static List<String> knownCoins() {
    try {
      var probe = AvecoinsContractProbe.inspect();
      return probe.compatible() ? probe.currencies().stream().limit(BreedingEditorNetwork.MAX_NAMES).toList() : List.of();
    } catch (RuntimeException | LinkageError unavailable) {
      return List.of();
    }
  }

  private static BreedingEditorNetwork.State state(Session s, Notice n) {
    String doc = "";
    if (s.problem.isEmpty()) {
      try {
        doc = BreedingEditorChecks.docOf(parse(s.disk)).toString();
      } catch (RuntimeException bad) {
        s.problem = unreadable(bad);
      }
    }
    return new BreedingEditorNetwork.State(s.token.toString(), doc, s.problem, n.text(), n.ok(), n.path(), knownCoins());
  }

  // ---------------------------------------------------------------- saving

  private static Notice save(ServerPlayer p, Session s, String text) throws IOException {
    if (!s.problem.isEmpty()) return Notice.fail("", "zianutilities.breeding.editor.file_unreadable", "El archivo de crianza no se puede leer, así que no se edita desde aquí hasta que se arregle (%s)", "-");
    JsonObject doc;
    try {
      JsonElement parsed = JsonParser.parseString(text);
      if (!parsed.isJsonObject()) return Notice.fail("", BreedingEditorChecks.ERR_PARSE, BreedingEditorChecks.ES_PARSE, "El documento debe ser un objeto JSON");
      doc = parsed.getAsJsonObject();
    } catch (JsonParseException broken) {
      return Notice.fail("", BreedingEditorChecks.ERR_PARSE, BreedingEditorChecks.ES_PARSE, "JSON inválido");
    }
    Path file = configPath();
    String onDisk = StorageFiles.exists(file) ? StorageFiles.readString(file) : "";
    if (!onDisk.equals(s.disk)) {
      read(s);
      return Notice.fail("", "zianutilities.breeding.editor.file_changed", "El archivo cambió mientras editabas (otro OP o a mano); se ha vuelto a leer y tus cambios se han descartado");
    }
    var issues = BreedingEditorChecks.check(doc);
    if (!issues.isEmpty()) return Notice.fail(issues.get(0));
    BreedingConfig old = parse(onDisk);
    Notice unknown = unknownCoin(doc, old);
    if (unknown != null) return unknown;
    JsonObject before = BreedingEditorChecks.docOf(old);
    JsonObject target = onDisk.isEmpty() ? PRETTY.toJsonTree(new BreedingConfig()).getAsJsonObject() : JsonParser.parseString(onDisk).getAsJsonObject();
    BreedingEditorChecks.applyTo(doc, target);
    if (!target.has("balanceRevision")) target.addProperty("balanceRevision", BreedingRuntime.config == null ? old.balanceRevision : BreedingRuntime.config.balanceRevision);
    String written = PRETTY.toJson(target) + "\n";
    String summary;
    try {
      summary = BreedingEditorChecks.diff(before, BreedingEditorChecks.docOf(parse(written)));
    } catch (RuntimeException bad) {
      return Notice.fail("", BreedingEditorChecks.ERR_PARSE, BreedingEditorChecks.ES_PARSE, String.valueOf(bad.getMessage()));
    }
    if (summary.isEmpty()) return Notice.fail("", "zianutilities.breeding.editor.no_changes", "No hay cambios que guardar");
    ConfigHistory history = history();
    Path backup = history.backupIfChanged();
    String error = null;
    try {
      writeAtomic(file, written);
      BreedingRuntime.reload();
    } catch (Exception failure) {
      error = Tr.errEnc(failure);
    }
    if (error != null) {
      LOG.error("El editor de crianza no pudo guardar; se restaura el archivo anterior: {}", error);
      restore(file, onDisk);
      history.discard(backup);
      return Notice.fail("", "zianutilities.breeding.editor.save_failed", "No se pudo guardar: se conserva el archivo anterior (%s)", Tr.decS(error));
    }
    s.disk = StorageFiles.readString(file);
    record(history, p, "editor: " + summary);
    LOG.info("[ZIAN-AUDIT] action=breeding_editor_save admin={} summary={}", p.getUUID(), summary);
    return Notice.ok("zianutilities.breeding.editor.saved", "Guardado y aplicado: las crianzas nuevas usan estos valores; las que están en curso conservan los suyos");
  }

  /** A coin that AveCoins does not manage would never charge anything: a NEW row must be one it knows (when it can be asked); rows already in the file are left alone. */
  private static Notice unknownCoin(JsonObject doc, BreedingConfig old) {
    List<String> known = knownCoins();
    if (known.isEmpty()) return null;
    for (JsonElement row : doc.getAsJsonArray("currencies")) {
      String id = row.getAsJsonObject().get("id").getAsString().trim();
      if (!known.contains(id) && !old.currencyReductionsMinutes.containsKey(id))
        return Notice.fail("currencies", "zianutilities.breeding.editor.unknown_currency", "La moneda «%s» no existe en AveCoins: elige una de la lista", id);
    }
    return null;
  }

  private static void restore(Path file, String text) {
    try {
      if (text.isEmpty()) StorageFiles.deleteIfExists(file);
      else writeAtomic(file, text);
      BreedingRuntime.reload();
    } catch (Exception worse) {
      LOG.error("[ZIAN-AUDIT] No se pudo restaurar {}: la copia anterior está en config-backups", file, worse);
    }
  }

  private static void writeAtomic(Path file, String text) throws IOException {
    StorageFiles.createDirectories(file.getParent());
    Path temp = StorageFiles.createTempFile(file.getParent(), "zianutilities-breeding-", ".tmp");
    try {
      StorageFiles.writeString(temp, text);
      StorageFiles.force(temp);
      StorageFiles.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      StorageFiles.deleteIfExists(temp);
    }
  }

  private static void record(ConfigHistory history, ServerPlayer p, String summary) {
    try {
      history.record(p.getUUID(), p.getGameProfile().getName(), "crianza", summary);
    } catch (IOException | RuntimeException failure) {
      LOG.warn("[ZIAN-AUDIT] No se pudo escribir changes.jsonl", failure);
    }
  }

  // ---------------------------------------------------------------- undo

  /** Goes back to the copy before the last change (keeping a copy of what is there now) and loads it; the reason (a Tr.enc text) when it cannot. */
  private static Notice undo(ServerPlayer p, Session s) throws IOException {
    Path file = configPath();
    String before = StorageFiles.exists(file) ? StorageFiles.readString(file) : "";
    ConfigHistory history = history();
    if (!history.undoSafely()) return Notice.fail("", "zianutilities.breeding.editor.nothing_to_undo", "No hay cambios que deshacer");
    try {
      BreedingRuntime.reload();
    } catch (Exception bad) {
      restore(file, before);
      read(s);
      return Notice.fail("", "zianutilities.breeding.editor.undo_failed", "La copia anterior ya no es válida (%s); se conserva el archivo actual", Tr.decS(Tr.errEnc(bad)));
    }
    read(s);
    record(history, p, "deshacer último cambio (editor)");
    LOG.info("[ZIAN-AUDIT] action=breeding_editor_undo admin={}", p.getUUID());
    return Notice.ok("zianutilities.breeding.editor.undone", "Último cambio deshecho y aplicado");
  }
}
