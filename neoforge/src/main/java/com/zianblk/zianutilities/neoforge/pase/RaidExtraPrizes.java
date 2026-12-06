package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.pase.CalendarEngine;
import com.zianblk.zianutilities.core.pase.LootTable;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.PlayerCalendar;
import com.zianblk.zianutilities.core.pase.Prize;
import com.zianblk.zianutilities.core.pase.PrizeClaimer;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The extra prizes of the raids (the "extraRewards" of a tier or weekly raid): one entry is drawn by weight per win and goes through the pass's safe delivery.
 * Each player has a journal file (the same PlayerCalendar/PlayerPase journal the Diario del entrenador uses, in its own folder): the prize is written BEFORE anything
 * is given, its id is fixed by the win (so the same win can never create two prizes), Pokemon and coins keep their fixed ids, items wait for room in the inventory,
 * and what cannot be given now (offline player, full bag, economy down) stays pending and is tried again on login. Nothing is given blindly in a catch.
 */
public final class RaidExtraPrizes {
  static final Logger LOG = LoggerFactory.getLogger("ZianUtilities/RaidsExtra");
  private static final long KEEP_DELIVERED_MILLIS = 90L * 24 * 3600 * 1000;
  private static final int BATTLE_WINDOW_TICKS = 200;
  private static CalendarStore store;
  private static MinecraftServer server;
  private static long ticks;
  private static final Map<UUID, Long> LAST_BATTLE = new HashMap<>();

  private RaidExtraPrizes() {}

  public static void start(MinecraftServer s, Path dir) {
    server = s;
    store = new CalendarStore(dir, LOG);
    ticks = 0;
    LAST_BATTLE.clear();
  }

  public static void stop() {
    try {
      if (store != null) store.flush(true);
    } catch (RuntimeException failure) {
      LOG.error("No se pudieron guardar los premios extra de raids al parar", failure);
    }
    store = null;
    server = null;
  }

  public static boolean ready() { return store != null && server != null; }

  /** For the OPs' join warning and the tests. */
  public static boolean failed() { return store == null; }

  /** Every tick of the server: now and then, proves the Pokemon in flight and writes what changed. */
  public static void tick() {
    if (store == null || server == null) return;
    ticks++;
    try {
      if (ticks % 40 == 0)
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
          PlayerCalendar c = store.get(p.getUUID());
          if (c.journal.prizes.values().stream().anyMatch(z -> z.state == Prize.State.DELIVERING)) PaseDelivery.proveFor(p, c.journal, z -> store.saveNow(c));
        }
      if (ticks % 1200 == 0) store.flush();
    } catch (RuntimeException | LinkageError failure) {
      PaseModule.throttled("raid-extra", "Tarea periódica de los premios extra de raids fallida", failure);
    }
  }

  /** A player joined: what was left pending (offline win, full bag) is tried again. */
  public static void onLogin(ServerPlayer p) {
    if (store == null) return;
    try {
      PlayerCalendar c = store.get(p.getUUID());
      if (!c.locked()) deliver(p, c);
    } catch (RuntimeException | LinkageError failure) {
      LOG.error("Revisión de los premios extra de raids fallida para {}", p.getGameProfile().getName(), failure);
    }
  }

  public static void onLogout(UUID id) {
    if (store != null) store.release(id);
    PaseDelivery.forget(id);
    LAST_BATTLE.remove(id);
  }

  /**
   * A Raid Dens battle was won. Raid Dens can report the same win twice (and a duel closing reports it too), so a second call from the same player within
   * 10 seconds is ignored. Returns the prizes created (0 when none, -1 when the journal could not be written and nothing was given).
   */
  public static int awardBattle(UUID player, String source, int tier, String raidKey, List<LootTable.Entry> table) {
    if (table == null || table.isEmpty()) return 0;
    if (store == null) return unavailable(player, source);
    if (repeated(LAST_BATTLE, player, ticks)) return 0;
    /* The win is named by the raid (or den) it happened in and the server tick: two wins of the same player in the same raid can never share a key. */
    String key = "battle-" + raidKey.replaceAll("[^A-Za-z0-9_.-]", "_") + "-" + (server == null ? ticks : server.getTickCount());
    return award(player, source, tier, key, table);
  }

  private static long lastUnavailable = -1_000_000;

  /** The store is not there (it failed to start): nothing is given, and the log says so at most once a minute. */
  private static int unavailable(UUID player, String source) {
    long now = System.currentTimeMillis();
    if (now - lastUnavailable > 60_000) {
      lastUnavailable = now;
      LOG.error("[ZIAN-AUDIT] El diario de premios extra de raids no está disponible: el premio extra de {} para {} no se da", source, player);
    }
    return -1;
  }

  /** True when this player already won within the window (the map is updated either way). */
  static boolean repeated(Map<UUID, Long> last, UUID player, long now) {
    Long before = last.put(player, now);
    return before != null && now - before < BATTLE_WINDOW_TICKS;
  }

  /**
   * The journal step of a win, with no game objects: draws one entry (the same win always draws the same one), forgets old delivered prizes and adds the prize
   * unless that win already has one. Null when there is nothing to give or the win was already recorded.
   */
  static Prize plan(PlayerCalendar c, UUID player, String source, int tier, String winKey, List<LootTable.Entry> table, long now) {
    if (table == null || table.isEmpty()) return null;
    PaseReward drawn = LootTable.draw(table, LootTable.seed(player, "raidextra|" + source, winKey.hashCode()));
    if (drawn == null) return null;
    c.journal.prizes.values().removeIf(z -> z.state == Prize.State.DELIVERED && now - z.updated > KEEP_DELIVERED_MILLIS);
    Prize z = new Prize(CalendarEngine.RAID_PREFIX + source, Prize.Track.FREE, tier, winKey, drawn.withId(winKey));
    z.updated = now;
    if (c.journal.prizes.putIfAbsent(z.id, z) != null) return null;
    c.markDirty();
    return z;
  }

  /**
   * Creates the prize of a win and tries to give it. {@code winKey} identifies the win (a duel id): the same key never creates a second prize.
   * {@code source} names the list it came from (tier-5, weekly-semana-x) and is part of the prize id.
   */
  public static int award(UUID player, String source, int tier, String winKey, List<LootTable.Entry> table) {
    if (table == null || table.isEmpty()) return 0;
    if (store == null) return unavailable(player, source);
    try {
      PlayerCalendar c = store.get(player);
      if (c.locked()) {
        LOG.error("[ZIAN-AUDIT] El diario de premios extra de {} no se puede leer: el premio extra de {} no se da", player, source);
        return -1;
      }
      Prize z = plan(c, player, source, tier, winKey, table, PaseModule.CLOCK.millis());
      if (z == null) return 0;
      try {
        store.saveNow(c);
      } catch (IOException failure) {
        c.journal.prizes.remove(z.id);
        LOG.error("[ZIAN-AUDIT] No se pudo escribir el diario de premios extra de {}; no se da nada: {}", player, failure.toString());
        return -1;
      }
      LOG.info("[ZIAN-AUDIT] action=raid_extra_prize player={} source={} tier={} win={} kind={}", player, source, tier, winKey, z.reward.kind());
      ServerPlayer online = server.getPlayerList().getPlayer(player);
      if (online != null) deliver(online, c);
      return 1;
    } catch (RuntimeException | LinkageError failure) {
      LOG.error("El premio extra de raid de {} falló; queda lo que ya estuviera escrito en el diario", player, failure);
      return -1;
    }
  }

  private static void deliver(ServerPlayer p, PlayerCalendar c) {
    if (c.journal.prizes.values().stream().noneMatch(z -> z.state == Prize.State.PENDING)) return;
    var report = PrizeClaimer.claim(c.journal, new PaseDelivery(p), z -> store.saveNow(c), LOG::warn, PaseModule.CLOCK.millis(), PrizeClaimer.BATCH);
    long review = c.journal.prizes.values().stream().filter(z -> z.state == Prize.State.UNCERTAIN).count();
    if (!report.empty() || review > 0) PaseRewards.tell(p, report, review);
  }

  /** How many pending or uncertain extra prizes the player has (for the admin and the tests). */
  public static long unfinished(UUID player) {
    if (store == null) return 0;
    return store.get(player).journal.prizes.values().stream().filter(z -> z.state != Prize.State.DELIVERED).count();
  }
}
