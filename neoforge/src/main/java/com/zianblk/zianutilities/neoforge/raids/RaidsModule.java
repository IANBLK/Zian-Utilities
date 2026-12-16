package com.zianblk.zianutilities.neoforge.raids;

import com.zianblk.zianutilities.core.raids.DuelLog;
import com.zianblk.zianutilities.core.raids.RaidCooldowns;
import com.zianblk.zianutilities.core.config.ConfigHistory;
import java.nio.file.Path;
import java.time.Clock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Raid duels for Cobblemon Raid Dens (members are checked structurally at start, never by version number). Nothing in this package that touches Raid Dens is loaded unless the
 * mod is present, so without it Utilities behaves exactly as before. Off by default; fails closed on a bad config.
 */
public final class RaidsModule {
  static final Logger LOG = LoggerFactory.getLogger("ZianUtilities/Raids");
  static final String RAID_CHALLENGE = "com.necro.raid.dens.common.network.packets.RaidChallengePacket";
  static MinecraftServer server;
  static RaidsConfig config;
  static RaidCooldowns cooldowns;
  static DuelLog log;
  static com.zianblk.zianutilities.core.raids.PendingBossRestores bosses;
  static String problem = "not started";
  private static boolean subscribed;

  private RaidsModule() {}

  public static Path configPath() { return FMLPaths.CONFIGDIR.get().resolve("zianutilities-raids.json"); }

  static Path dataDir() { return server.getWorldPath(LevelResource.ROOT).resolve("data/zianutilities/raids_v1"); }

  static ConfigHistory history() {
    Path dir = dataDir();
    return new ConfigHistory(configPath(), dir.resolve("config-backups"), dir.resolve("changes.jsonl"), 10, Clock.systemUTC());
  }

  public static boolean raidDensLoaded() { return ModList.get().isLoaded(RaidsMixinPlugin.RAID_DENS); }

  /** True only when Raid Dens is present, the config loaded, it says enabled, and the journals are healthy. */
  public static boolean active() {
    return server != null && config != null && config.enabled() && cooldowns != null && log != null && bosses != null && !log.locked();
  }

  /** Raid Dens would run this boss as a duel (a weekly raid in DUEL mode, or a tier from duelFromTier with duels on): what Jade shows on the crystal. */
  public static boolean duelBoss(com.necro.raid.dens.common.data.raid.RaidBoss boss) {
    if (boss == null) return false;
    if (WeeklyBossFactory.isWeekly(boss)) return WeeklyRuntime.duelMode(boss);
    return active() && com.zianblk.zianutilities.core.raids.RaidTierPolicy.isDuel(com.zianblk.zianutilities.core.raids.RaidTierPolicy.tierOfOrdinal(boss.getTier().ordinal()), config.duelFromTier());
  }

  /** Journals and stores are healthy: what the weekly raid needs, whatever the duel config says. */
  static boolean infraReady() {
    return server != null && cooldowns != null && log != null && bosses != null && !log.locked();
  }

  public static void install(IEventBus modBus) {
    if (!raidDensLoaded()) return;
    modBus.addListener(RaidDuelInfo::register);
    modBus.addListener((FMLCommonSetupEvent e) -> {
      try {
        Class<?> challenge = Class.forName(RAID_CHALLENGE);
        RaidDuelHookCheck.verifyOrThrow(challenge);
        RaidDuelHookCheck.verifyRewardOrThrow(Class.forName("com.necro.raid.dens.common.data.raid.RaidBoss"));
        WeeklyCrystal.check(challenge.getClassLoader());
      } catch (ClassNotFoundException missing) {
        throw new IllegalStateException("Zian Utilities (raids): Raid Dens esta cargado pero falta " + RAID_CHALLENGE, missing);
      }
    });
    NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> start(e.getServer()));
    NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> stop());
    NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> { if (server != null) { RaidDuelRuntime.tick(); RaidPendingRewards.tick(); WeeklyRuntime.tick(); com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.tick(); smokeTick(); } });
    NeoForge.EVENT_BUS.addListener(RaidsModule::registerCommands);
    NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) -> {
      if (server != null && e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) { com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.onLogin(p); RaidDuelInfo.send(p); }
    });
    NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent e) -> {
      if (server != null) com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.onLogout(e.getEntity().getUUID());
    });
    NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) -> {
      if (server == null || !(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p)
          || !com.zianblk.zianutilities.neoforge.UtilitiesPermissions.allows(p, "admin.raid", true)) return;
      if (WeeklyCrystal.missing != null && !WeeklyCrystal.missing.isEmpty()) p.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(com.zianblk.zianutilities.neoforge.Tr.c(
          "zianutilities.raids.alert.crystal_off", "Esta versión de Raid Dens no encaja con el cristal semanal ni con el inicio automático del duelo: la raid semanal usa el pedestal. Mira el log del servidor.")));
      if (RaidGenerationFilter.unconfigured()) p.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(com.zianblk.zianutilities.neoforge.Tr.c(
          "zianutilities.raids.alert.filter_unconfigured", "Filtro de generación sin configurar: las raids no se filtran.")));
      if (!infraReady()) p.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(com.zianblk.zianutilities.neoforge.Tr.c(
          "zianutilities.raids.alert.blocked", "Raids bloqueadas: %s. Mira el log del servidor.", String.valueOf(problem))));
      if (com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.failed()) p.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(com.zianblk.zianutilities.neoforge.Tr.c(
          "zianutilities.raids.alert.extra_failed", "El diario de premios extra de raids no arrancó: no se dan premios extra. Mira el log del servidor.")));
      WeeklyRuntime.disabledRaids.forEach((id, why) -> p.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(com.zianblk.zianutilities.neoforge.Tr.c(
          "zianutilities.raids.weekly.alert.raid_off", "Raid semanal %s desactivada: %s", id, why))));
      if (WeeklyRuntime.paused()) p.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(com.zianblk.zianutilities.neoforge.Tr.c(
          "zianutilities.raids.weekly.alert.blocked", "Raid semanal pausada: %s. Mira el log del servidor.", String.valueOf(WeeklyRuntime.problem))));
    });
    RaidDuelRuntime.install();
  }

  private static boolean smokeChecked;
  private static String smokeClass;

  /** Local-only fixture: present in the server copy built with -PkeepRaidSmoke, absent from the release jar. */
  private static void smokeTick() {
    if (!smokeChecked) {
      smokeChecked = true;
      String mode = System.getenv("ZIANUTILITIES_RAIDS_SMOKE");
      if ("true".equals(mode)) smokeClass = "com.zianblk.zianutilities.neoforge.raids.RaidSmoke";
      else if (mode != null && mode.startsWith("weekly")) smokeClass = "com.zianblk.zianutilities.neoforge.raids.RaidSmokeWeekly";
    }
    if (smokeClass == null) return;
    try {
      Class.forName(smokeClass).getDeclaredMethod("tick").invoke(null);
    } catch (ReflectiveOperationException unavailable) {
      smokeClass = null;
      LOG.error("Raid smoke fixture unavailable", unavailable);
    }
  }

  private static void registerCommands(RegisterCommandsEvent e) { RaidCommands.register(e.getDispatcher()); }

  static void start(MinecraftServer s) {
    server = s;
    config = null;
    cooldowns = null;
    log = null;
    bosses = null;
    try {
      try {
        config = RaidsConfig.load(configPath());
        problem = config.enabled() ? "" : "disabled in config";
      } catch (Exception | LinkageError badConfig) {
        config = null;
        problem = String.valueOf(badConfig.getMessage());
        LOG.error("Raid duel config unusable (duels stay off, the weekly raid does not depend on it): {}", badConfig.toString());
      }
      Path dir = dataDir();
      cooldowns = RaidCooldowns.load(dir.resolve("cooldowns.properties"));
      try {
        int pruned = cooldowns.prune(System.currentTimeMillis());
        if (pruned > 0) LOG.info("[ZIAN-AUDIT] {} expired raid cooldowns removed", pruned);
      } catch (Exception failure) {
        LOG.warn("Expired raid cooldowns could not be pruned; they stay as they are: {}", failure.toString());
      }
      try {
        if (DuelLog.rotateIfIdle(dir.resolve("duels.wal"), 4L << 20, 5)) LOG.info("[ZIAN-AUDIT] duels.wal rotated (no open duels); the last 5 files are kept");
      } catch (Exception failure) {
        LOG.warn("duels.wal could not be rotated; it stays as it is: {}", failure.toString());
      }
      log = new DuelLog(dir.resolve("duels.wal"));
      bosses = com.zianblk.zianutilities.core.raids.PendingBossRestores.load(dir.resolve("pending-bosses.properties"));
      RaidDuelRuntime.recover();
      RaidPendingRewards.load();
      if (!subscribed) { RaidDensEvents.install(); subscribed = true; }
      LOG.info("Raids ready: duels enabled={}", config != null && config.enabled());
    } catch (Exception | LinkageError failure) {
      config = null;
      cooldowns = null;
      log = null;
      bosses = null;
      problem = String.valueOf(failure.getMessage());
      LOG.error("Raids unavailable (module stays off, Raid Dens runs untouched): {}", failure.toString(), failure);
    }
    try {
      com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.start(s, dataDir().resolve("extra-prizes"));
    } catch (Throwable failure) {
      LOG.error("Extra raid prizes unavailable (no extra prize is given until the next start)", failure);
    }
    try {
      WeeklyRuntime.start();
    } catch (Throwable failure) {
      LOG.error("Weekly raid failed to start; it stays off", failure);
    }
  }

  static void stop() {
    /* Each step has its own try: one failure must not leave the next ones (journals, duels, boss restore) undone. */
    try {
      WeeklyRuntime.stop();
    } catch (Throwable failure) {
      LOG.error("Weekly raid shutdown failed", failure);
    }
    try {
      com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.stop();
    } catch (Throwable failure) {
      LOG.error("Extra raid prizes shutdown failed", failure);
    }
    try {
      RaidDuelRuntime.abortAll();
    } catch (Throwable failure) {
      LOG.error("Raid duels abort failed", failure);
    }
    try {
      if (log != null) log.close();
    } catch (Throwable failure) {
      LOG.error("Raid journal close failed", failure);
    }
    log = null;
    server = null;
  }

  /** Reads the config again; on failure the previous one is kept and the error is returned. */
  static String reload() {
    try {
      var next = RaidsConfig.load(configPath());
      config = next;
      problem = next.enabled() ? "" : "disabled in config";
      RaidDuelInfo.sendAll();
      return null;
    } catch (Exception failure) {
      return failure.getMessage();
    }
  }
}
