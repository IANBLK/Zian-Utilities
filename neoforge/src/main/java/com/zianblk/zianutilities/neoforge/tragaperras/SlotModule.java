package com.zianblk.zianutilities.neoforge.tragaperras;

import com.zianblk.zianutilities.core.config.ConfigHistory;
import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.core.tragaperras.SlotConfig;
import com.zianblk.zianutilities.core.tragaperras.SlotProfile;
import com.zianblk.zianutilities.neoforge.LocalizedException;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.pase.SlotChecks;
import com.zianblk.zianutilities.neoforge.pase.SlotPrizes;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The slot machine module: loads config/zianutilities-tragaperras.json (a file that is broken or from a newer version closes the module and is never
 * touched), keeps the profiles, and writes the editor's changes atomically with a copy, an undo and a line in changes.jsonl.
 */
public final class SlotModule {
  static final Logger LOG = LoggerFactory.getLogger("ZianUtilities/Tragaperras");
  private static MinecraftServer server;
  private static volatile SlotConfig config;
  private static volatile String problem = "";
  private static boolean future;
  /** Profiles that parse but cannot work in this game (unknown item or species): they never spin. */
  private static final Map<String, String> BLOCKED = new HashMap<>();
  private static boolean installed;

  private SlotModule() {}

  public static Path configPath() { return FMLPaths.CONFIGDIR.get().resolve("zianutilities-tragaperras.json"); }

  static Path dataDir() { return server.getWorldPath(LevelResource.ROOT).resolve("data/zianutilities/tragaperras_v1"); }

  static ConfigHistory history() {
    Path dir = FMLPaths.CONFIGDIR.get().resolve("zianutilities");
    return new ConfigHistory(configPath(), dir.resolve("tragaperras-backups"), dir.resolve("tragaperras-changes.jsonl"), 10, Clock.systemUTC());
  }

  /** Null when the file is closed (broken, future version or not loaded yet). */
  public static SlotConfig config() { return config; }

  public static String problem() { return problem; }

  public static boolean futureVersion() { return future; }

  public static SlotProfile profile(String id) { return config == null || id == null ? null : config.profile(id); }

  /** Why this profile cannot spin in this game (empty when it can). */
  public static String blockedReason(String id) { return BLOCKED.getOrDefault(id, ""); }

  public static void install() {
    if (installed) return;
    installed = true;
    NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> start(e.getServer()));
    NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> stop());
    NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> SlotPrizes.tick());
    NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
      if (!(e.getEntity() instanceof ServerPlayer p)) return;
      SlotPrizes.onLogin(p);
      if (config == null && UtilitiesPermissions.allows(p, "admin.tragaperras", true))
        p.sendSystemMessage(Messages.format(Tr.c("zianutilities.tragaperras.alert.closed", "Tragaperras cerrada: %s. Mira el log del servidor.", problem)));
    });
    NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> SlotPrizes.onLogout(e.getEntity().getUUID()));
    /* Only an admin breaks it (creative alone is not enough: a creative player without the permission is refused). */
    NeoForge.EVENT_BUS.addListener((BlockEvent.BreakEvent e) -> {
      if (e.getState().is(SlotRegistry.BLOCK.get()) && !(e.getPlayer() instanceof ServerPlayer p && UtilitiesPermissions.opOnly(p, "admin.tragaperras"))) e.setCanceled(true);
    });
  }

  static void start(MinecraftServer s) {
    server = s;
    try {
      SlotPrizes.start(s, dataDir());
    } catch (Throwable failure) {
      LOG.error("El diario de la tragaperras no arrancó: las máquinas no giran", failure);
    }
    String bad = load();
    if (bad != null) LOG.error("Tragaperras cerrada (las máquinas no giran y el archivo no se toca): {}", bad);
    else LOG.info("Tragaperras lista: {} perfiles", config.profiles().size());
  }

  static void stop() {
    try {
      SlotPrizes.stop();
    } catch (Throwable failure) {
      LOG.error("Cierre de la tragaperras fallido", failure);
    }
    config = null;
    server = null;
  }

  /** Reads the file (creating it with the defaults the first time). Null on success, otherwise why it is closed. */
  public static synchronized String load() {
    config = null;
    future = false;
    BLOCKED.clear();
    Path file = configPath();
    try {
      if (!StorageFiles.exists(file)) write(file, SlotJson.write(SlotConfig.defaults()));
      SlotConfig c = SlotJson.parse(StorageFiles.readString(file));
      List<Problem> bad = c.validate();
      if (!bad.isEmpty()) throw new IllegalArgumentException(describe(bad.get(0)) + (bad.size() > 1 ? " (+" + (bad.size() - 1) + " más)" : ""));
      for (SlotProfile p : c.profiles()) {
        List<Problem> game = SlotChecks.problems(p, false);
        if (!game.isEmpty()) {
          BLOCKED.put(p.id(), describe(game.get(0)));
          LOG.error("El perfil «{}» no puede girar en este servidor: {}", p.id(), describe(game.get(0)));
        }
      }
      config = c;
      problem = "";
      return null;
    } catch (SlotJson.FutureVersion newer) {
      future = true;
      problem = newer.getMessage();
    } catch (IOException | RuntimeException | LinkageError bad) {
      problem = String.valueOf(bad.getMessage() == null ? bad.toString() : bad.getMessage());
    }
    return problem;
  }

  static String describe(Problem p) { return String.format(java.util.Locale.ROOT, p.es(), p.args().toArray()); }

  private static void write(Path file, String text) throws IOException {
    StorageFiles.createDirectories(file.getParent());
    Path temp = StorageFiles.createTempFile(file.getParent(), "tragaperras-", ".tmp");
    try {
      StorageFiles.writeString(temp, text);
      StorageFiles.force(temp);
      StorageFiles.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      StorageFiles.deleteIfExists(temp);
    }
  }

  /** The current file as text for an editor that starts from a closed module: the defaults. */
  static SlotConfig editable() { return config != null ? config : SlotConfig.defaults(); }

  /**
   * Saves a new version of the whole config for an admin. Nothing is written while anything is wrong (core and game checks, including the generation filter of
   * Pokémon); the file is replaced atomically after a copy, reloaded, and the old file is put back if the reload refuses it. A file from a newer version is never replaced.
   */
  public static synchronized void save(ServerPlayer admin, SlotConfig draft, String summary) throws IOException {
    if (future) throw new LocalizedException.State("zianutilities.tragaperras.err.future", "El archivo es de una versión más nueva de este mod: no se sobrescribe");
    List<Problem> bad = draft.validate();
    if (bad.isEmpty()) bad = SlotChecks.problems(draft, true);
    if (!bad.isEmpty()) throw new LocalizedException.State(bad.get(0).key(), bad.get(0).es(), bad.get(0).args().toArray());
    Path file = configPath();
    String before = StorageFiles.exists(file) ? StorageFiles.readString(file) : null;
    ConfigHistory history = history();
    Path backup = history.backupIfChanged();
    try {
      write(file, SlotJson.write(draft));
      String why = load();
      if (why != null) throw new IllegalStateException(why);
    } catch (IOException | RuntimeException failure) {
      LOG.error("No se pudo guardar la tragaperras; se restaura el archivo anterior: {}", failure.toString());
      if (before != null) {
        try {
          write(file, before);
        } catch (IOException | RuntimeException worse) {
          LOG.error("[ZIAN-AUDIT] No se pudo restaurar {}: la copia anterior está en tragaperras-backups", file, worse);
        }
        load();
      }
      history.discard(backup);
      throw new LocalizedException.State("zianutilities.tragaperras.err.save_failed", "No se pudo guardar: se conserva el archivo anterior (%s)", String.valueOf(failure.getMessage()));
    }
    try {
      history.record(admin.getUUID(), admin.getGameProfile().getName(), "tragaperras", summary);
    } catch (IOException | RuntimeException failure) {
      LOG.warn("[ZIAN-AUDIT] No se pudo escribir el registro de cambios de la tragaperras", failure);
    }
    LOG.info("[ZIAN-AUDIT] action=slot_config_save admin={} summary={}", admin.getUUID(), summary);
  }

  /** Restores the previous version (never losing a hand edit: the current one is copied first). */
  public static synchronized void undo(ServerPlayer admin) throws IOException {
    if (future) throw new LocalizedException.State("zianutilities.tragaperras.err.future", "El archivo es de una versión más nueva de este mod: no se sobrescribe");
    Path file = configPath();
    String before = StorageFiles.exists(file) ? StorageFiles.readString(file) : null;
    ConfigHistory history = history();
    if (!history.undoSafely()) throw new LocalizedException.State("zianutilities.tragaperras.err.nothing_to_undo", "No hay cambios que deshacer");
    String why = load();
    if (why != null) {
      if (before != null) write(file, before);
      load();
      throw new LocalizedException.State("zianutilities.tragaperras.err.undo_failed", "La copia anterior ya no es válida (%s); se conserva el archivo actual", why);
    }
    try {
      history.record(admin.getUUID(), admin.getGameProfile().getName(), "tragaperras", "deshacer último cambio");
    } catch (IOException | RuntimeException failure) {
      LOG.warn("[ZIAN-AUDIT] No se pudo escribir el registro de cambios de la tragaperras", failure);
    }
    LOG.info("[ZIAN-AUDIT] action=slot_config_undo admin={}", admin.getUUID());
  }
}
