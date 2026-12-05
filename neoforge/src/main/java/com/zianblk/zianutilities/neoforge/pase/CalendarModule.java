package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.config.ConfigHistory;
import com.zianblk.zianutilities.core.pase.CalendarConfig;
import com.zianblk.zianutilities.core.pase.CalendarEngine;
import com.zianblk.zianutilities.core.pase.PaseRules;
import com.zianblk.zianutilities.core.pase.PaseScreenModel;
import com.zianblk.zianutilities.core.pase.PlayerCalendar;
import com.zianblk.zianutilities.core.pase.PrizeClaimer;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The connection calendar. Independent of the pass: its own switch (enabled in config/zianutilities-calendario.json, off until an OP turns it on),
 * its own data, and it works with the pass off. It only borrows the game day (the reset hour of the pass), the clock and the safe delivery journal.
 * Fail closed: a bad file leaves it off and is never overwritten.
 */
public final class CalendarModule {
  static final Logger LOG = LoggerFactory.getLogger("ZianUtilities/Calendario");
  static MinecraftServer server;
  static CalendarConfig config;
  static CalendarStore store;
  static CalendarAlive alive;
  static String problem = "not started";
  private static long ticks;
  private static boolean installed;
  private static boolean warnedRules;

  private CalendarModule() {}

  static Path configPath() { return FMLPaths.CONFIGDIR.get().resolve("zianutilities-calendario.json"); }

  static Path dataDir() { return server.getWorldPath(LevelResource.ROOT).resolve("data/zianutilities/calendario_v1"); }

  static ConfigHistory history() {
    Path dir = dataDir();
    return new ConfigHistory(configPath(), dir.resolve("config-backups"), dir.resolve("changes.jsonl"), 10, Clock.systemUTC());
  }

  /** True when the file loaded and the switch is on. */
  public static boolean active() { return server != null && config != null && config.enabled() && store != null; }

  public static void install() {
    if (installed) return;
    installed = true;
    NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> start(e.getServer()));
    NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> stop());
    NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> { if (server != null) tick(); });
    NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> CalendarCommands.register(e.getDispatcher()));
    NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
      if (e.getEntity() instanceof ServerPlayer player) onLogin(player);
    });
    NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
      if (store != null) store.release(e.getEntity().getUUID());
    });
  }

  static boolean avecoins() {
    try {
      return net.neoforged.fml.ModList.get().isLoaded("avecoins");
    } catch (RuntimeException | LinkageError unknown) {
      return false;
    }
  }

  /** How many rewards of the calendar run exactly this command (also inside random prizes). */
  static int commandUses(String command) {
    if (config == null) return 0;
    int n = 0;
    for (var level : config.rewards().levels().values()) for (var r : level.free()) n += uses(r, command);
    return n;
  }

  private static int uses(com.zianblk.zianutilities.core.pase.PaseReward r, String command) {
    int n = r.kind() == com.zianblk.zianutilities.core.pase.PaseReward.Kind.COMMAND && command.equals(r.command()) ? 1 : 0;
    for (var e : r.table()) n += uses(e.reward(), command);
    return n;
  }

  /** Reads the file (writes the example the first time). Throws when it cannot be read: the caller keeps what it had. */
  static CalendarConfig load() throws IOException {
    Path file = configPath();
    if (!StorageFiles.exists(file)) PaseRewards.writeNew(file, CalendarExample.json(avecoins()));
    return CalendarJson.parse(StorageFiles.readString(file));
  }

  static void start(MinecraftServer s) {
    server = s;
    config = null;
    store = null;
    ticks = 0;
    try {
      store = new CalendarStore(dataDir(), LOG);
      alive = new CalendarAlive(dataDir().resolve("alive.json"));
      config = load();
      problem = config.enabled() ? "" : "disabled in config";
      LOG.info("Calendario listo: enabled={}, ciclo={}", config.enabled(), config.cycleDays());
    } catch (Exception | LinkageError failure) {
      config = null;
      store = null;
      problem = String.valueOf(failure.getMessage());
      LOG.error("Calendario no disponible (queda apagado y no toca nada): {}", failure.toString());
    }
  }

  static void stop() {
    try {
      if (store != null) store.flush(true);
    } catch (RuntimeException failure) {
      LOG.error("No se pudo guardar el calendario al parar", failure);
    }
    store = null;
    alive = null;
    config = null;
    server = null;
  }

  /** Reads the file again; on failure the previous configuration stays and the reason is returned. */
  static String reload() {
    try {
      CalendarConfig next = load();
      config = next;
      if (store == null && server != null) store = new CalendarStore(dataDir(), LOG);
      if (alive == null && server != null) alive = new CalendarAlive(dataDir().resolve("alive.json"));
      problem = next.enabled() ? "" : "disabled in config";
      return null;
    } catch (Exception | LinkageError failure) {
      return String.valueOf(failure.getMessage());
    }
  }

  /** The rules that decide the game day: the pass's reset hour, also with the pass off; defaults if its file could not be read. */
  static PaseRules rules() {
    if (PaseModule.config != null) return PaseModule.config.rules();
    if (!warnedRules) {
      warnedRules = true;
      LOG.warn("No se pudo leer la configuración del pase: el calendario usa la hora de reinicio por defecto");
    }
    return PaseRules.defaults();
  }

  static String today() { return CalendarEngine.dayOf(rules(), PaseModule.CLOCK.instant()); }

  static long secondsToReset() { return PaseScreenModel.secondsToReset(rules(), PaseModule.CLOCK.instant()); }

  static String clock(long seconds) { return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 3600, seconds / 60 % 60); }

  private static boolean smokeChecked;
  private static String smokeClass;

  /** Local-only fixture (present in the server copy built with -PkeepPaseSmoke, absent from the release jar). */
  private static void smokeTick() {
    if (!smokeChecked) {
      smokeChecked = true;
      String phase = System.getenv("ZIANUTILITIES_CALENDAR_SMOKE");
      if (phase != null && !phase.isEmpty()) smokeClass = "com.zianblk.zianutilities.neoforge.pase.CalendarSmoke";
    }
    if (smokeClass == null) return;
    try {
      Class.forName(smokeClass).getDeclaredMethod("tick").invoke(null);
    } catch (ReflectiveOperationException unavailable) {
      smokeClass = null;
      LOG.error("Calendar smoke fixture unavailable", unavailable);
    }
  }

  private static void tick() {
    ticks++;
    if (store == null) return;
    smokeTick();
    if (!active()) return;
    /* Only the days the calendar was on are remembered: a day with the journal off can never break a streak. */
    if (ticks % 200 == 1) guard("calendar-alive", () -> alive.mark(today()));
    String today = ticks % 20 == 0 || ticks % 40 == 0 ? today() : "";
    for (ServerPlayer p : new java.util.ArrayList<>(server.getPlayerList().getPlayers())) {
      guard("calendar-player", () -> {
        PlayerCalendar c = store.get(p.getUUID());
        if (ticks % 20 == 0 && config.minOnlineMinutes() > 0 && !c.locked() && !today.equals(c.lastDay) && CalendarEngine.addOnline(c, today, 1)) {
          /* Not saved every minute: it is written when the player claims or leaves, and by the slow autosave below. */
          c.onlineChanged = true;
        }
        if (ticks % 40 == 0 && c.journal.prizes.values().stream().anyMatch(z -> z.state == com.zianblk.zianutilities.core.pase.Prize.State.DELIVERING)) PaseDelivery.proveFor(p, c.journal, z -> store.saveNow(c));
      });
    }
    if (ticks % 1200 == 0) guard("calendar-flush", () -> store.flush());
  }

  private static void guard(String key, Runnable task) {
    try {
      task.run();
    } catch (RuntimeException | LinkageError failure) {
      PaseModule.throttled(key, "Tarea periódica del calendario fallida", failure);
    }
  }

  /** One line when the player joins: a prize to claim, or one waiting to be delivered. */
  static void onLogin(ServerPlayer player) {
    if (!active() || !UtilitiesPermissions.allows(player, "calendario.use", false)) return;
    try {
      PlayerCalendar c = store.get(player.getUUID());
      if (c.locked()) return;
      var view = CalendarEngine.view(c, config, today(), alive.days());
      if (view.streakLost() && !c.lossTold) {
        /* Told once per loss (saved with the file), not at every join. */
        player.sendSystemMessage(Messages.format(CalendarMessages.streakLost()));
        c.lossTold = true;
        c.markDirty();
      }
      if (view.canClaim()) player.sendSystemMessage(Messages.format(CalendarMessages.available()));
      else if (view.pending() > 0) player.sendSystemMessage(Messages.format(CalendarMessages.pendingLogin()));
    } catch (RuntimeException | LinkageError failure) {
      LOG.error("Revisión del calendario al entrar fallida para {}", player.getGameProfile().getName(), failure);
    }
  }

  /** What a claim ended as, for the screen's one-line notice (a Tr.enc text, empty when there is nothing to say) and whether it was a refusal. */
  record Outcome(String notice, boolean ok, PrizeClaimer.Report report) {}

  /**
   * The one claim path (the command and the screen both end here): claims today's day if allowed, saves the claim and its prizes BEFORE giving anything,
   * then delivers through the pass's journal. Prizes that could not be given stay pending and are tried again on the next press, also on a day already claimed.
   */
  static Outcome claim(ServerPlayer player) {
    if (!active()) return new Outcome(Tr.enc("zianutilities.calendar.msg.off", "El Diario del entrenador está apagado en este servidor."), false, null);
    if (!UtilitiesPermissions.allows(player, "calendario.use", false)) return new Outcome(Tr.enc("zianutilities.calendar.msg.no_permission", "No tienes permiso para usar el Diario del entrenador."), false, null);
    PlayerCalendar c = store.get(player.getUUID());
    boolean told = c.lossTold;
    var r = CalendarEngine.claim(c, config, today(), PaseModule.CLOCK.millis(), alive.days());
    switch (r.status()) {
      case LOCKED -> {
        return new Outcome(Tr.enc("zianutilities.calendar.msg.locked", "Tu archivo del Diario del entrenador no se puede leer: avisa a un administrador."), false, null);
      }
      case DISABLED -> {
        return new Outcome(Tr.enc("zianutilities.calendar.msg.off", "El Diario del entrenador está apagado en este servidor."), false, null);
      }
      case COMPLETED -> {
        return new Outcome(Tr.enc("zianutilities.calendar.msg.completed", "Diario del entrenador completado: no hay más premios hasta que un administrador lo reinicie."), false, null);
      }
      case TOO_SOON -> {
        return new Outcome(tooSoonEnc(r.minutesLeft()), false, null);
      }
      case ALREADY -> {
        var again = deliver(player, c);
        String clock = clock(secondsToReset());
        if (again == null || again.empty()) return new Outcome(Tr.enc("zianutilities.calendar.msg.already", "Ya has reclamado el premio de hoy. El siguiente estará disponible en %s.", clock), false, again);
        return new Outcome("", true, again);
      }
      default -> { }
    }
    try {
      store.saveNow(c);
    } catch (IOException failure) {
      CalendarEngine.revert(c, r);
      LOG.error("No se pudo guardar la reclamación del calendario de {}; no se entrega nada: {}", player.getGameProfile().getName(), failure.toString());
      return new Outcome(Tr.enc("zianutilities.calendar.msg.save_failed", "No se pudo guardar tu reclamación y no se ha entregado nada. Inténtalo de nuevo."), false, null);
    }
    LOG.info("[ZIAN-AUDIT] action=calendar_claim player={} cycle={} day={} streak={} prizes={}", player.getUUID(), c.cycle, r.day(), c.streak, r.added().size());
    if (r.streakLost() && !told) player.sendSystemMessage(Messages.format(CalendarMessages.streakLost()));
    player.sendSystemMessage(Messages.format(CalendarMessages.claimed(r.day())));
    return new Outcome("", true, deliver(player, c));
  }

  private static String tooSoonEnc(int minutes) {
    return minutes == 1 ? Tr.enc("zianutilities.calendar.msg.too_soon.one", "Te falta 1 minuto conectado hoy para reclamar.")
        : Tr.enc("zianutilities.calendar.msg.too_soon", "Te faltan %s minutos conectado hoy para reclamar.", minutes);
  }

  /** Delivers the pending prizes of this player's calendar through the shared journal and tells them what happened. */
  static PrizeClaimer.Report deliver(ServerPlayer player, PlayerCalendar c) {
    if (c.journal.prizes.values().stream().noneMatch(z -> z.state == com.zianblk.zianutilities.core.pase.Prize.State.PENDING)) return null;
    var report = PrizeClaimer.claim(c.journal, new PaseDelivery(player), z -> store.saveNow(c), LOG::warn, PaseModule.CLOCK.millis(), PrizeClaimer.BATCH);
    long review = c.journal.prizes.values().stream().filter(z -> z.state == com.zianblk.zianutilities.core.pase.Prize.State.UNCERTAIN).count();
    if (!report.empty() || review > 0) PaseRewards.tell(player, report, review);
    return report;
  }

  static void audit(net.minecraft.commands.CommandSourceStack s, String what) {
    LOG.info("[ZIAN-AUDIT] calendario admin {} by {}", what, s.getTextName());
    try {
      ServerPlayer p = s.getPlayer();
      history().record(p == null ? new UUID(0, 0) : p.getUUID(), s.getTextName(), "calendario", what);
    } catch (Exception failure) {
      LOG.warn("Change log write failed", failure);
    }
  }
}
