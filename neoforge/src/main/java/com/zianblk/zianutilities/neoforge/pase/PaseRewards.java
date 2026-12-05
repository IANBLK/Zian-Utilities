package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.config.ConfigHistory;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.PlayerPase;
import com.zianblk.zianutilities.core.pase.Prize;
import com.zianblk.zianutilities.core.pase.PrizeClaimer;
import com.zianblk.zianutilities.core.pase.PrizePlanner;
import com.zianblk.zianutilities.core.pase.SeasonRewards;
import com.zianblk.zianutilities.core.rewards.FileRewardClaimStore;
import com.zianblk.zianutilities.core.rewards.RewardClaimService;
import com.zianblk.zianutilities.core.rewards.EconomyRewardDelivery;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.economy.AvecoinsEconomyPort;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Rewards of the pass: loads the season files, turns progress into pending prizes, delivers them through the journal and
 * handles the Tebex premium. Fail closed: a season file that is missing, broken or names something that does not exist
 * gives no rewards for that season (nothing is delivered, the OPs are told, levels keep being earned and the prizes
 * are created and stay pending as soon as the file is valid). Everything here runs on the server thread.
 */
final class PaseRewards {
  static final String FIRST_SEASON = "temporada-1";
  private static final Map<String, SeasonRewards> LOADED = new HashMap<>();
  private static final Map<String, Throwable> FAILED = new LinkedHashMap<>();
  /** Items a season names that this server does not have (a removed mod): the season works, those prizes wait, and the OPs are told. */
  private static final Map<String, List<String>> UNAVAILABLE = new LinkedHashMap<>();
  private static Set<String> commands;
  private static Throwable commandsProblem;
  private static AvecoinsEconomyPort port;
  private static RewardClaimService coins;
  private static PaseTransactions transactions;

  private PaseRewards() {}

  // ---------------------------------------------------------------- files

  static Path seasonFile(String seasonId) { return FMLPaths.CONFIGDIR.get().resolve("zianutilities-pase-" + seasonId + ".json"); }

  static Path commandsFile() { return FMLPaths.CONFIGDIR.get().resolve("zianutilities-pase-commands.json"); }

  /** Forgets everything loaded (server start, stop and /pase admin recargar) so the next use reads the files again. */
  static void reset() {
    LOADED.clear();
    FAILED.clear();
    UNAVAILABLE.clear();
    commands = null;
    commandsProblem = null;
    port = null;
    coins = null;
    transactions = null;
  }

  static void writeNew(Path file, String text) throws IOException {
    StorageFiles.createDirectories(file.getParent());
    Path temp = StorageFiles.createTempFile(file.getParent(), "zianutilities-pase-", ".tmp");
    try {
      StorageFiles.writeString(temp, text);
      StorageFiles.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      StorageFiles.deleteIfExists(temp);
    }
  }

  /** The command templates a reward may run (empty when the file is missing, which is created empty). Never null. */
  static Set<String> commands() {
    if (commands != null) return commands;
    try {
      Path file = commandsFile();
      if (!StorageFiles.exists(file)) writeNew(file, PaseRewardJson.whitelistDefaultJson());
      commands = PaseRewardJson.parseWhitelist(StorageFiles.readString(file));
      commandsProblem = null;
    } catch (IOException | RuntimeException bad) {
      commands = Set.of();
      commandsProblem = bad;
      PaseModule.LOG.error("La lista blanca de comandos de premios ({}) no es válida; ningún premio de comando se entrega: {}", commandsFile().getFileName(), bad.toString());
    }
    return commands;
  }

  /** The command list as the file has it, in order; empty when the file is missing or invalid. */
  static List<String> commandList() {
    try {
      return readCommandList(commandsFile());
    } catch (IOException | RuntimeException bad) {
      return List.of();
    }
  }

  /** The list in the file; empty when there is no file. A file that exists and cannot be read throws, so a change is never written over it. */
  static List<String> readCommandList(Path file) throws IOException {
    return StorageFiles.exists(file) ? PaseRewardJson.parseWhitelistList(StorageFiles.readString(file)) : List.of();
  }

  /** The next read of the whitelist goes to the file again (the "Comandos permitidos" panel just wrote it). */
  static void forgetCommands() {
    commands = null;
    commandsProblem = null;
  }

  /** How many rewards of the seasons the pass has loaded run exactly this command (also inside random prizes). */
  static int commandUses(String command) {
    int n = CalendarModule.commandUses(command);
    for (String id : seasonIds()) {
      SeasonRewards s = rewardsOf(id);
      if (s == null) continue;
      for (var level : s.levels().values()) {
        for (PaseReward r : level.free()) n += uses(r, command);
        for (PaseReward r : level.premium()) n += uses(r, command);
      }
      for (var e : s.loot()) n += uses(e.reward(), command);
    }
    return n;
  }

  private static int uses(PaseReward r, String command) {
    int n = r.kind() == PaseReward.Kind.COMMAND && command.equals(r.command()) ? 1 : 0;
    for (var e : r.table()) n += uses(e.reward(), command);
    return n;
  }

  /** The rewards of a season, or null when its file is missing or invalid (the reason is in {@link #problem}). */
  static SeasonRewards rewardsOf(String seasonId) {
    if (seasonId == null || !PaseModule.active()) return null;
    SeasonRewards loaded = LOADED.get(seasonId);
    if (loaded != null) return loaded;
    if (FAILED.containsKey(seasonId)) return null;
    try {
      Path file = seasonFile(seasonId);
      if (!StorageFiles.exists(file)) {
        if (!FIRST_SEASON.equals(seasonId)) throw PaseRewardJson.bad("file_missing", "Falta el archivo config/%s", file.getFileName().toString());
        writeNew(file, PaseSeasonExample.json(PaseModule.config.rules().levels()));
        PaseModule.LOG.info("Creada la temporada de ejemplo {}", file.getFileName());
      }
      SeasonRewards parsed = PaseRewardJson.parseSeason(StorageFiles.readString(file), PaseModule.config.rules().levels());
      List<String> missing = new ArrayList<>();
      RuntimeException bad = validate(parsed, missing);
      if (bad != null) throw bad;
      if (!missing.isEmpty()) {
        UNAVAILABLE.put(seasonId, missing);
        parsed = parsed.withUnavailableLootOff(PaseRewards::itemUnavailable);
        PaseModule.LOG.warn("Premios de {} con ítems no disponibles (esos premios quedan pendientes, el resto funciona): {}", seasonId, String.join("; ", missing));
      }
      LOADED.put(seasonId, parsed);
      return parsed;
    } catch (IOException | RuntimeException bad) {
      FAILED.put(seasonId, bad);
      PaseModule.LOG.error("Premios de {} no disponibles (no se entrega nada de esa temporada hasta que el archivo sea válido; /ZianUtilities pase admin recargar): {}", seasonId, bad.toString());
      return null;
    }
  }

  /** The first reason a season of the pass has no rewards (a translatable exception, see PaseMessages.problem), or null. */
  static Throwable problem() {
    if (!PaseModule.active()) return null;
    var seasons = PaseModule.seasons;
    rewardsOf(seasons.current().id());
    if (seasons.previous() != null) rewardsOf(seasons.previous().id());
    if (commandsProblem != null) return PaseRewardJson.bad("commands_file", "Lista blanca de comandos (%s): %s", commandsFile().getFileName().toString(), commandsProblem);
    return FAILED.entrySet().stream().findFirst().map(e -> (Throwable) PaseRewardJson.bad("season_problem", "Temporada %s: %s", e.getKey(), e.getValue())).orElse(null);
  }

  /** The problem as plain text for the log. */
  static String problemText() {
    Throwable p = problem();
    return p == null ? null : PaseMessages.problem(p).getString();
  }

  /** Checks that every item, species and command named in the season exists or is allowed, so a typo is caught on load and not at claim time. */
  private static RuntimeException validate(SeasonRewards s, List<String> missing) {
    var registries = PaseModule.server.registryAccess();
    for (var e : new java.util.TreeMap<>(s.levels()).entrySet()) {
      for (PaseReward r : e.getValue().free()) { RuntimeException bad = PaseDelivery.validate(r, registries, commands()); if (bad != null) { if (r.kind() != PaseReward.Kind.ITEM) return PaseRewardJson.bad("at", "Nivel %s, pista %s: %s", e.getKey(), "free", bad); missing.add("nivel " + e.getKey() + " gratis: " + r.item()); } }
      for (PaseReward r : e.getValue().premium()) { RuntimeException bad = PaseDelivery.validate(r, registries, commands()); if (bad != null) { if (r.kind() != PaseReward.Kind.ITEM) return PaseRewardJson.bad("at", "Nivel %s, pista %s: %s", e.getKey(), "premium", bad); missing.add("nivel " + e.getKey() + " premium: " + r.item()); } }
    }
    for (var e : new java.util.TreeMap<>(s.levels()).entrySet()) {
      for (PaseReward r : e.getValue().free()) if (r.kind() == PaseReward.Kind.RANDOM && r.table().stream().noneMatch(t -> t.enabled())) missing.add("nivel " + e.getKey() + " gratis: premio aleatorio sin opciones activas");
      for (PaseReward r : e.getValue().premium()) if (r.kind() == PaseReward.Kind.RANDOM && r.table().stream().noneMatch(t -> t.enabled())) missing.add("nivel " + e.getKey() + " premium: premio aleatorio sin opciones activas");
    }
    for (var entry : s.loot()) { RuntimeException bad = PaseDelivery.validate(entry.reward(), registries, commands()); if (bad != null) { if (entry.reward().kind() != PaseReward.Kind.ITEM) return PaseRewardJson.bad("in_loot", "En extra.loot: %s", bad); missing.add("sorteo: " + entry.reward().item()); } }
    return null;
  }

  /** An item reward whose item (or components) this server cannot build; it is never given and never drawn. */
  static boolean itemUnavailable(PaseReward r) {
    return r.kind() == PaseReward.Kind.ITEM && PaseDelivery.validate(r, PaseModule.server.registryAccess(), commands()) != null;
  }

  /** The items of the current and previous season that are not available, as short texts (empty when none). */
  static List<String> unavailableItems() {
    if (!PaseModule.active()) return List.of();
    for (String id : seasonIds()) rewardsOf(id);
    List<String> out = new ArrayList<>();
    UNAVAILABLE.values().forEach(out::addAll);
    return out;
  }

  /** The reload command: forgets what was loaded, reads the current and previous season again and copies good files to the history. */
  static String reload() {
    reset();
    String problem = problemText();
    if (problem == null) {
      for (String id : seasonIds()) {
        try {
          Path dir = PaseModule.dataDir();
          new ConfigHistory(seasonFile(id), dir.resolve("config-backups"), dir.resolve("changes.jsonl"), 10, Clock.systemUTC()).backupIfChanged();
        } catch (Exception failure) {
          PaseModule.LOG.warn("No se pudo copiar los premios de {} al historial", id, failure);
        }
      }
    }
    return problem;
  }

  /**
   * Reads one season again without copying it to the history (the editor already made its own copy, and a second one would
   * become the "last" copy that undo restores). Returns why it is not usable, or null.
   */
  static Throwable reloadSeason(String seasonId) {
    reset();
    return rewardsOf(seasonId) != null ? null : FAILED.get(seasonId);
  }

  static List<String> seasonIds() {
    List<String> ids = new ArrayList<>();
    if (PaseModule.seasons == null) return ids;
    if (PaseModule.seasons.previous() != null) ids.add(PaseModule.seasons.previous().id());
    ids.add(PaseModule.seasons.current().id());
    return ids;
  }

  // ---------------------------------------------------------------- economy and transactions

  static AvecoinsEconomyPort economyPort() {
    if (port == null) {
      try {
        port = new AvecoinsEconomyPort();
      } catch (RuntimeException | LinkageError unavailable) {
        PaseModule.LOG.warn("AVECOINS no está disponible: los premios de monedas quedan pendientes: {}", unavailable.toString());
        return null;
      }
    }
    return port;
  }

  /** The claim journal shared with the other modules (/ZianUtilities reward inspect reads it). */
  static RewardClaimService coins() {
    var economy = economyPort();
    if (economy == null) return null;
    if (coins == null) coins = new RewardClaimService(new FileRewardClaimStore(PaseModule.dataDir().getParent().resolve("reward_claims")), new EconomyRewardDelivery(economy));
    return coins;
  }

  static PaseTransactions transactions() {
    if (transactions == null) transactions = new PaseTransactions(PaseModule.dataDir().resolve("transactions.json"));
    return transactions;
  }

  // ---------------------------------------------------------------- prizes

  /** Creates the prizes the player has earned and does not have yet. Returns how many were added. */
  static int sync(PlayerPase p) {
    if (!PaseModule.active() || p.locked) return 0;
    List<String> seasons = seasonIds();
    int added = PrizePlanner.sync(p, PaseModule.config.rules(), seasons, PaseRewards::rewardsOf, PaseModule.CLOCK.millis());
    PrizePlanner.prune(p, seasons);
    // The level events were only a trigger: the prizes come from the XP, so they can go once the current season has its rewards.
    if (!p.events.isEmpty() && rewardsOf(PaseModule.seasons.current().id()) != null) {
      p.events.clear();
      p.dirty = true;
    }
    return added;
  }

  /** Called when a player reaches levels: the new prizes wait for /pase reclamar. Never throws into the game. */
  static void onLevels(ServerPlayer player) {
    try {
      PlayerPase p = PaseModule.store.get(player.getUUID());
      int added = sync(p);
      if (added > 0) tellPending(player, p);
    } catch (RuntimeException | LinkageError failure) {
      PaseModule.LOG.error("No se pudieron crear los premios de {}; quedan para la próxima vez", player.getGameProfile().getName(), failure);
    }
  }

  /** When a player joins: new prizes, a word about pending ones, and the OPs hear if the rewards are closed. */
  static void onLogin(ServerPlayer player) {
    if (!PaseModule.active()) return;
    try {
      PlayerPase p = PaseModule.store.get(player.getUUID());
      sync(p);
      tellPending(player, p);
      if (UtilitiesPermissions.allows(player, "admin.pase", true)) {
        Throwable problem = problem();
        if (problem != null) player.sendSystemMessage(Messages.format(PaseMessages.rewardsInvalid(PaseMessages.problem(problem))));
        for (String w : PaseModule.warnings.subList(0, Math.min(3, PaseModule.warnings.size()))) player.sendSystemMessage(Messages.format(PaseMessages.configWarning(w)));
        var missing = unavailableItems();
        if (!missing.isEmpty()) player.sendSystemMessage(Messages.format(PaseMessages.itemsUnavailable(missing.size() <= 5 ? String.join(", ", missing) : String.join(", ", missing.subList(0, 5)) + " (+" + (missing.size() - 5) + ")")));
        var stuck = pendingTransactions();
        if (!stuck.isEmpty()) player.sendSystemMessage(Messages.format(PaseMessages.tebexPending(stuck.size() <= 5 ? String.join(", ", stuck) : String.join(", ", stuck.subList(0, 5)) + " (+" + (stuck.size() - 5) + ")")));
      }
    } catch (RuntimeException | LinkageError failure) {
      PaseModule.LOG.error("Revisión de premios al entrar fallida para {}", player.getGameProfile().getName(), failure);
    }
  }

  static void tellPending(ServerPlayer player, PlayerPase p) {
    long pending = PrizePlanner.pending(p);
    if (pending > 0) player.sendSystemMessage(Messages.format(PaseMessages.rewardsPending(pending, PaseSources.lang(player))));
  }

  /** Delivers everything pending to an online player and tells them what happened. */
  static PrizeClaimer.Report claim(ServerPlayer player) { return claim(player, z -> true); }

  /** Same journal path, only for the prizes {@code only} accepts (the card the player clicked). */
  static PrizeClaimer.Report claim(ServerPlayer player, java.util.function.Predicate<Prize> only) {
    PlayerPase p = PaseModule.store.get(player.getUUID());
    sync(p);
    var report = PrizeClaimer.claim(p, new PaseDelivery(player), PaseModule.store::saveNow, PaseModule.LOG::warn, PaseModule.CLOCK.millis(), PrizeClaimer.BATCH, only);
    tell(player, report, p.prizes.values().stream().filter(z -> z.state == Prize.State.UNCERTAIN).count());
    return report;
  }

  /** {@code review} is every prize of the player under review, not only the ones this claim touched. */
  static void tell(ServerPlayer player, PrizeClaimer.Report r, long review) {
    String lang = PaseSources.lang(player);
    if (r.delivered().size() > 8) player.sendSystemMessage(Messages.format(PaseMessages.rewardsClaimed(r.delivered().size(), lang)));
    else for (Prize z : r.delivered()) player.sendSystemMessage(Messages.format(PaseMessages.rewardClaimed(PaseDelivery.describe(z, player.registryAccess(), lang))));
    Map<String, Integer> blocked = new LinkedHashMap<>();
    for (Prize z : r.blocked()) blocked.merge(z.reason, 1, Integer::sum);
    blocked.forEach((reason, n) -> player.sendSystemMessage(Messages.format(PaseMessages.blocked(reason, n, lang))));
    if (review > 0) player.sendSystemMessage(Messages.format(PaseMessages.uncertain(review, lang)));
    if (!r.proving().isEmpty()) player.sendSystemMessage(Messages.format(PaseMessages.proof()));
    if (r.remaining() > 0) player.sendSystemMessage(Messages.format(PaseMessages.remaining(r.remaining(), lang)));
    if (r.empty() && review == 0) player.sendSystemMessage(Messages.format(PaseMessages.rewardsNone()));
  }

  // ---------------------------------------------------------------- Tebex premium

  enum Status { GIVEN, DUPLICATE, BAD_SEASON, BAD_TRANSACTION, LOCKED, TX_UNREADABLE, NOT_REGISTERED, FAILED }

  record PremiumResult(Status status, String detail) {}

  /** Tells every online player who may administer the pass (OP, or the LuckPerms admin node). */
  static void alertOps(Component message) {
    if (PaseModule.server == null) return;
    for (ServerPlayer p : PaseModule.server.getPlayerList().getPlayers())
      if (UtilitiesPermissions.allows(p, "admin.pase", true)) p.sendSystemMessage(Messages.format(message));
  }

  /** Tebex transactions written as PENDING that never finished (the server died between the two writes). */
  static List<String> pendingTransactions() {
    try {
      var tx = transactions();
      tx.load();
      return tx.pendingIds();
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.warn("No se pudo revisar las transacciones de Tebex pendientes: {}", failure.toString());
      return List.of();
    }
  }

  /** At start: lists the half-finished Tebex transactions in the log (the OPs are told when they join). */
  static void reportPendingTransactions() {
    var stuck = pendingTransactions();
    if (!stuck.isEmpty()) PaseModule.LOG.warn("[ZIAN-AUDIT] tebex transacciones sin completar tras una caída: {}. Repetir su comando las termina sin duplicar", String.join(", ", stuck));
  }

  /** The Tebex command. Every failure goes to the log and to the OPs online; the transaction is on disk as PENDING before the premium is given. */
  static PremiumResult premiumGive(UUID id, String season, String transaction) {
    PremiumResult r = premiumGive0(id, season, transaction);
    Component reason = switch (r.status()) {
      case BAD_SEASON -> PaseMessages.premiumBadSeason(PaseModule.seasons.current().id(), PaseModule.seasons.previous() == null ? null : PaseModule.seasons.previous().id());
      case BAD_TRANSACTION -> PaseMessages.premiumBadTransaction();
      case LOCKED -> PaseMessages.premiumLocked();
      case TX_UNREADABLE -> PaseMessages.premiumTxUnreadable();
      case NOT_REGISTERED -> PaseMessages.premiumNotRegistered();
      case FAILED -> Component.literal(r.detail().isEmpty() ? r.detail() : Character.toUpperCase(r.detail().charAt(0)) + r.detail().substring(1));
      default -> null;
    };
    if (reason != null) {
      PaseModule.LOG.warn("[ZIAN-AUDIT] tebex premium {} NO dado: jugador {}, temporada {}, transacción {} ({})", r.status(), id, season, transaction, reason.getString());
      alertOps(PaseMessages.tebexProblem(reason, transaction, id.toString()));
    }
    return r;
  }

  private static PremiumResult premiumGive0(UUID id, String season, String transaction) {
    var seasons = PaseModule.seasons;
    boolean known = season.equals(seasons.current().id()) || (seasons.previous() != null && season.equals(seasons.previous().id()));
    if (!known) return new PremiumResult(Status.BAD_SEASON, "");
    if (!PaseTransactions.validId(transaction)) return new PremiumResult(Status.BAD_TRANSACTION, "");
    var tx = transactions();
    try {
      tx.load();
    } catch (IOException unreadable) {
      return new PremiumResult(Status.TX_UNREADABLE, String.valueOf(unreadable.getMessage()));
    }
    try {
      var seen = tx.get(transaction);
      if (seen != null && seen.state() == PaseTransactions.State.APPLIED) {
        PaseModule.LOG.warn("[ZIAN-AUDIT] tebex transacción repetida ignorada: {} (ya usada para {} en {})", transaction, seen.uuid(), seen.season());
        return new PremiumResult(Status.DUPLICATE, "");
      }
      if (seen != null && (!seen.uuid().equals(id.toString()) || !seen.season().equals(season))) {
        PaseModule.LOG.warn("[ZIAN-AUDIT] tebex transacción {} pendiente de {} en {} llegó con otros datos ({} {}): se ignora", transaction, seen.uuid(), seen.season(), id, season);
        return new PremiumResult(Status.DUPLICATE, "");
      }
      if (seen == null) tx.begin(transaction, id, season, PaseModule.CLOCK.millis());
      var player = PaseModule.server.getPlayerList().getPlayer(id);
      PlayerPase p = PaseModule.store.get(id);
      try {
        if (p.locked) return new PremiumResult(Status.LOCKED, "");
        PaseModule.engine.setPremium(id, season, true);
        PaseModule.store.saveNow(p);
        if (!p.premium.contains(season)) return new PremiumResult(Status.NOT_REGISTERED, "");
        tx.applied(transaction);
        sync(p);
        PaseModule.store.saveNow(p);
        if (player != null) {
          player.sendSystemMessage(Messages.format(PaseMessages.premiumOn(season)));
          tellPending(player, p);
        }
      } finally {
        if (player == null) PaseModule.store.release(id);
      }
      PaseModule.LOG.info("[ZIAN-AUDIT] tebex premium {} dado a {} (transacción {})", season, id, transaction);
      return new PremiumResult(Status.GIVEN, "");
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.error("Premium de la transacción {} sin completar (se puede repetir el mismo comando): {}", transaction, failure.toString());
      return new PremiumResult(Status.FAILED, String.valueOf(failure.getMessage()));
    }
  }

  /** Refund: takes the premium away and drops the paid prizes not delivered yet. Returns the number dropped, or -1 if it failed. */
  static int premiumRemove(UUID id, String season) {
    var player = PaseModule.server.getPlayerList().getPlayer(id);
    PlayerPase p = PaseModule.store.get(id);
    try {
      if (p.locked) return -1;
      PaseModule.engine.setPremium(id, season, false);
      long delivered = p.prizes.values().stream().filter(z -> z.seasonId.equals(season) && z.premiumOnly() && z.state == Prize.State.DELIVERED).count();
      int dropped = PrizePlanner.revokePremium(p, season);
      PaseModule.store.saveNow(p);
      PaseModule.LOG.info("[ZIAN-AUDIT] premium {} retirado a {}: {} premios de pago sin entregar anulados, {} ya entregados (siguen entregados)", season, id, dropped, delivered);
      return dropped;
    } catch (IOException | RuntimeException failure) {
      PaseModule.LOG.error("No se pudo retirar el premium de {} a {}", season, id, failure);
      return -1;
    } finally {
      if (player == null) PaseModule.store.release(id);
    }
  }
}
