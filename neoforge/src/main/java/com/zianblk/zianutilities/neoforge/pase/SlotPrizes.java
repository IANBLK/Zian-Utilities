package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.economy.EconomyBalanceResult;
import com.zianblk.zianutilities.core.economy.EconomyMutationResult;
import com.zianblk.zianutilities.core.economy.EconomyOperation;
import com.zianblk.zianutilities.core.pase.CalendarEngine;
import com.zianblk.zianutilities.core.pase.PlayerPase;
import com.zianblk.zianutilities.core.pase.Prize;
import com.zianblk.zianutilities.core.pase.PrizeClaimer;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import com.zianblk.zianutilities.core.tragaperras.SlotDraw;
import com.zianblk.zianutilities.core.tragaperras.SlotLedger;
import com.zianblk.zianutilities.core.tragaperras.SlotPrice;
import com.zianblk.zianutilities.core.tragaperras.SlotPrize;
import com.zianblk.zianutilities.core.tragaperras.SlotProfile;
import com.zianblk.zianutilities.core.tragaperras.SlotReels;
import com.zianblk.zianutilities.core.tragaperras.SlotRules;
import com.zianblk.zianutilities.neoforge.LocalizedException;
import com.zianblk.zianutilities.neoforge.OpAlerts;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.delivery.PokemonDelivery;
import com.zianblk.zianutilities.neoforge.economy.AvecoinsEconomyPort;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotJson;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The money and prizes of the slot machines. One file per player holds two things written together: the payment ledger ({@link SlotLedger}) and the prize
 * journal (the same {@link PlayerPase}/{@link PrizeClaimer} journal as the raid extras, so items, AveCoins and Pokémon use the pass's safe delivery).
 * A spin: the result is drawn, DEBIT_PENDING is written to disk, the payment is taken, and PAID plus the prize (id = the spin id, so it exists once) are
 * written in one file; only then is the prize delivered, after the animation. A crash before the payment is settled leaves DEBIT_PENDING, which the next
 * load turns into DEBIT_UNCERTAIN: no new spin until an admin resolves it. Nothing is given or charged blindly in a catch.
 */
public final class SlotPrizes {
  static final Logger LOG = LoggerFactory.getLogger("ZianUtilities/Tragaperras");
  public static final int ANIMATION_TICKS = 60;
  /** AveCoins prizes of this amount or more (and every Pokémon) are written to the audit log as big prizes. */
  public static final long AUDIT_COINS = 100;
  static final int FORMAT_VERSION = 1;
  private static final long KEEP_DELIVERED_MILLIS = 90L * 24 * 3600 * 1000;
  private static final SecureRandom RANDOM = new SecureRandom();

  public enum Status { OK, UNAVAILABLE, LOCKED, BLOCKED, COOLDOWN, BUSY, NO_FUNDS, NO_ECONOMY, BAD_PROFILE, PC_FULL, SAVE_FAILED, UNCERTAIN }

  /** {@code waitTicks} is the remaining ticks of a COOLDOWN. {@code prize} and {@code reels} only for OK. */
  public record Spin(Status status, long waitTicks, SlotPrize prize, int[] reels) {
    public static Spin fail(Status s) { return new Spin(s, 0, null, null); }
  }

  static final class Holder {
    final UUID id;
    final SlotLedger ledger = new SlotLedger();
    PlayerPase journal;
    long busyUntil, deliverAt;

    Holder(UUID id) {
      this.id = id;
      this.journal = new PlayerPase(id);
    }
  }

  private static MinecraftServer server;
  private static Path dir;
  private static final Map<UUID, Holder> PLAYERS = new HashMap<>();
  private static AvecoinsEconomyPort port;
  private static boolean portTried;
  private static long ticks;

  private SlotPrizes() {}

  public static void start(MinecraftServer s, Path folder) {
    server = s;
    dir = folder;
    PLAYERS.clear();
    port = null;
    portTried = false;
    ticks = 0;
  }

  public static void stop() {
    try {
      flush();
    } catch (RuntimeException failure) {
      LOG.error("No se pudieron guardar los diarios de la tragaperras al parar", failure);
    }
    PLAYERS.clear();
    server = null;
    dir = null;
  }

  public static boolean ready() { return server != null && dir != null; }

  static MinecraftServer server() { return server; }

  private static boolean smokeChecked;
  private static String smokeClass;

  /** Local-only fixture: present in the server copy built with -PkeepSlotSmoke, absent from the release jar. */
  private static void smokeTick() {
    if (!smokeChecked) {
      smokeChecked = true;
      if (System.getenv("ZIANUTILITIES_SLOT_SMOKE") != null) smokeClass = "com.zianblk.zianutilities.neoforge.pase.SlotSmoke";
    }
    if (smokeClass == null) return;
    try {
      Class.forName(smokeClass).getDeclaredMethod("tick").invoke(null);
    } catch (ReflectiveOperationException unavailable) {
      smokeClass = null;
      LOG.error("Slot smoke fixture unavailable", unavailable);
    }
  }

  private static AvecoinsEconomyPort economy() {
    if (!portTried) {
      portTried = true;
      port = PaseRewards.economyPort();
    }
    return port;
  }

  /** True when AveCoins can be used (machines that charge AveCoins only spin then). */
  public static boolean economyAvailable() { return economy() != null; }

  // ---------------------------------------------------------------- storage

  static Path file(UUID id) { return dir.resolve("players").resolve(id + ".json"); }

  static synchronized Holder get(UUID id) {
    Holder cached = PLAYERS.get(id);
    if (cached != null) return cached;
    Holder h = new Holder(id);
    Path file = file(id);
    try {
      if (StorageFiles.exists(file)) read(h, StorageFiles.readString(file));
      PrizeClaimer.recover(h.journal);
      if (h.ledger.recover() > 0) {
        h.journal.dirty = true;
        LOG.error("[ZIAN-AUDIT] action=slot_recover player={} result=DEBIT_UNCERTAIN: un cobro quedó a medias por una caída; el jugador no puede girar hasta que un admin lo resuelva", id);
        OpAlerts.alert(server, "admin.tragaperras", Tr.c("zianutilities.tragaperras.alert.recovered", "Tragaperras: tras una caída, una tirada de %s quedó con el cobro incierto y ese jugador no puede girar. Revísalo con /ZianUtilities tragaperras revisar.", id.toString()));
      }
    } catch (IOException | RuntimeException bad) {
      LOG.error("El archivo de la tragaperras de {} no se puede leer; ese jugador no puede girar y el archivo no se toca: {}", id, bad.toString());
      h = new Holder(id);
      h.journal.locked = true;
      OpAlerts.alert(server, "admin.tragaperras", Tr.c("zianutilities.tragaperras.alert.corrupt", "Tragaperras: el archivo del jugador %s no se puede leer; ese jugador no puede girar y el archivo no se toca. Mira el log del servidor.", id.toString()));
    }
    PLAYERS.put(id, h);
    return h;
  }

  static void read(Holder h, String text) {
    JsonObject o = JsonParser.parseString(text).getAsJsonObject();
    if (!o.has("formatVersion")) throw new IllegalArgumentException("falta formatVersion");
    int v = o.get("formatVersion").getAsInt();
    if (v > FORMAT_VERSION) throw new IllegalArgumentException("formatVersion " + v + " es de una versión más nueva que esta (" + FORMAT_VERSION + ")");
    if (v < 1) throw new IllegalArgumentException("formatVersion " + v + " no soportado");
    if (o.has("ledger"))
      for (JsonElement e : o.getAsJsonArray("ledger")) {
        JsonObject j = e.getAsJsonObject();
        SlotLedger.Entry entry = h.ledger.begin(UUID.fromString(j.get("id").getAsString()), j.get("profile").getAsString(), SlotJson.price(j.getAsJsonObject("price")), SlotJson.prize(j.getAsJsonObject("prize")), j.get("created").getAsLong());
        entry.phase = SlotLedger.Phase.valueOf(j.get("phase").getAsString());
        entry.reason = j.has("reason") ? j.get("reason").getAsString() : "";
      }
    /* Files written before the wait was saved have no lastSpinMillis: no wait pending. */
    h.ledger.lastSpinMillis = o.has("lastSpinMillis") ? Math.max(0, o.get("lastSpinMillis").getAsLong()) : 0;
    h.journal = PaseStateJson.readPlayer(o.get("journal").toString(), h.id);
  }

  static String write(Holder h) {
    JsonObject o = new JsonObject();
    o.addProperty("formatVersion", FORMAT_VERSION);
    JsonArray ledger = new JsonArray();
    for (SlotLedger.Entry e : h.ledger.entries()) {
      JsonObject j = new JsonObject();
      j.addProperty("id", e.id.toString());
      j.addProperty("profile", e.profileId);
      j.add("price", SlotJson.toJson(e.price));
      j.add("prize", SlotJson.toJson(e.prize));
      j.addProperty("created", e.created);
      j.addProperty("phase", e.phase.name());
      j.addProperty("reason", e.reason);
      ledger.add(j);
    }
    o.add("ledger", ledger);
    o.addProperty("lastSpinMillis", h.ledger.lastSpinMillis);
    o.add("journal", JsonParser.parseString(PaseStateJson.writePlayer(h.journal)));
    return new GsonBuilder().disableHtmlEscaping().create().toJson(o) + "\n";
  }

  /** Writes one player now and forces it to disk. Throws if it cannot (a locked file is never written). */
  private static synchronized void save(Holder h) throws IOException {
    if (h.journal.locked || dir == null) throw new IOException("el diario de " + h.id + " no se puede escribir");
    h.ledger.prune();
    Path file = file(h.id);
    StorageFiles.createDirectories(file.getParent());
    Path temp = StorageFiles.createTempFile(file.getParent(), "tragaperras-", ".tmp");
    try {
      StorageFiles.writeString(temp, write(h));
      StorageFiles.force(temp);
      StorageFiles.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      StorageFiles.deleteIfExists(temp);
    }
    h.journal.dirty = false;
  }

  private static synchronized void flush() {
    for (Holder h : PLAYERS.values()) if (h.journal.dirty && !h.journal.locked) trySave(h);
  }

  private static boolean trySave(Holder h) {
    try {
      save(h);
      return true;
    } catch (IOException failure) {
      LOG.error("No se pudo guardar el diario de la tragaperras de {}; se reintentará", h.id, failure);
      return false;
    }
  }

  // ---------------------------------------------------------------- ticks and players

  public static void tick() {
    if (!ready()) return;
    ticks++;
    smokeTick();
    for (Holder h : List.copyOf(PLAYERS.values())) {
      /* One player's failure never cuts the others. */
      try {
        ServerPlayer p = server.getPlayerList().getPlayer(h.id);
        /* A dead player gets nothing now: the prize stays pending (deliverAt is kept) until they respawn. */
        if (p == null || !p.isAlive()) continue;
        if (h.deliverAt > 0 && server.getTickCount() >= h.deliverAt) {
          h.deliverAt = 0;
          deliver(p, h, true);
        }
        if (ticks % 40 == 0 && h.journal.prizes.values().stream().anyMatch(z -> z.state == Prize.State.DELIVERING)) PaseDelivery.proveFor(p, h.journal, z -> save(h));
        if (ticks % 600 == 0) deliver(p, h, false);
      } catch (RuntimeException | LinkageError failure) {
        PaseModule.throttled("tragaperras", "Tarea periódica de la tragaperras fallida para " + h.id, failure);
      }
    }
    try {
      if (ticks % 1200 == 0) flush();
    } catch (RuntimeException | LinkageError failure) {
      PaseModule.throttled("tragaperras-flush", "Guardado periódico de la tragaperras fallido", failure);
    }
  }

  public static void onLogin(ServerPlayer p) {
    if (!ready()) return;
    try {
      Holder h = get(p.getUUID());
      if (h.journal.locked) return;
      deliver(p, h, true);
      if (h.ledger.blocked()) p.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(Tr.c("zianutilities.tragaperras.msg.review_pending", "Tienes una tirada de la tragaperras en revisión: un administrador debe resolverla antes de que puedas girar de nuevo.")));
    } catch (RuntimeException | LinkageError failure) {
      LOG.error("Revisión de la tragaperras fallida para {}", p.getGameProfile().getName(), failure);
    }
  }

  public static void onLogout(UUID id) {
    if (!ready()) return;
    PaseDelivery.forget(id);
    synchronized (SlotPrizes.class) {
      Holder h = PLAYERS.get(id);
      if (h == null) return;
      if (!h.journal.locked && h.journal.dirty && !trySave(h)) return;
      PLAYERS.remove(id);
    }
  }

  private static void deliver(ServerPlayer p, Holder h, boolean tellBlocked) {
    if (h.journal.locked || !p.isAlive() || h.journal.prizes.values().stream().noneMatch(z -> z.state == Prize.State.PENDING)) return;
    var report = PrizeClaimer.claim(h.journal, new PaseDelivery(p), z -> save(h), LOG::warn, PaseModule.CLOCK.millis(), PrizeClaimer.BATCH);
    long review = h.journal.prizes.values().stream().filter(z -> z.state == Prize.State.UNCERTAIN).count();
    boolean worth = !report.delivered().isEmpty() || !report.uncertain().isEmpty() || !report.proving().isEmpty() || tellBlocked && (!report.blocked().isEmpty() || review > 0);
    if (worth) PaseRewards.tell(p, report, review);
  }

  // ---------------------------------------------------------------- the spin

  /** The last prize this player was paid for (null when none). */
  public static SlotPrize lastPrize(UUID id) {
    if (!ready()) return null;
    SlotLedger.Entry e = get(id).ledger.lastPaid();
    return e == null ? null : e.prize;
  }

  /** The open (uncertain) payments of a player, for the admin. */
  public static List<SlotLedger.Entry> review(UUID id) {
    List<SlotLedger.Entry> out = new ArrayList<>();
    if (!ready()) return out;
    for (SlotLedger.Entry e : get(id).ledger.entries()) if (e.open()) out.add(e);
    return out;
  }

  /**
   * One spin of {@code profile} for {@code player}. Every refusal happens before anything is charged. Creative mode does not exempt. The caller has already
   * checked distance, permission and request rate; this checks everything that touches money.
   */
  public static synchronized Spin spin(ServerPlayer player, SlotProfile profile) {
    if (!ready()) return Spin.fail(Status.UNAVAILABLE);
    long now = server.getTickCount();
    Holder h = get(player.getUUID());
    if (h.journal.locked) return Spin.fail(Status.LOCKED);
    if (h.ledger.blocked()) return Spin.fail(Status.BLOCKED);
    if (now < h.busyUntil) return Spin.fail(Status.BUSY);
    long wait = h.ledger.waitTicks(System.currentTimeMillis(), profile.cooldownTicks());
    if (wait > 0) return new Spin(Status.COOLDOWN, wait, null, null);
    switch (SlotRules.spinBlock(profile, economyAvailable())) {
      case OK -> { }
      case NO_ECONOMY -> { return Spin.fail(Status.NO_ECONOMY); }
      default -> { return Spin.fail(Status.BAD_PROFILE); }
    }
    boolean pokemon = profile.prizes().stream().anyMatch(z -> z.kind() == SlotPrize.Kind.POKEMON);
    if (pokemon) {
      if (!SlotChecks.pokemonGiveable(profile)) return Spin.fail(Status.BAD_PROFILE);
      try {
        if (PokemonDelivery.open(player).pc().getFirstAvailablePosition() == null) return Spin.fail(Status.PC_FULL);
      } catch (ReflectiveOperationException | RuntimeException failure) {
        LOG.warn("No se pudo comprobar el PC de {}; la tirada no se hace: {}", player.getGameProfile().getName(), failure.toString());
        return Spin.fail(Status.UNAVAILABLE);
      }
    }
    if (!canPay(player, profile.price())) return Spin.fail(Status.NO_FUNDS);

    SlotPrize prize = profile.prizes().get(SlotDraw.choose(profile.prizes(), RANDOM));
    UUID id = UUID.randomUUID();
    SlotLedger.Entry entry = h.ledger.begin(id, profile.id(), profile.price(), prize, now);
    try {
      h.journal.dirty = true;
      save(h);
    } catch (IOException failure) {
      h.ledger.entries().remove(entry);
      LOG.error("[ZIAN-AUDIT] action=slot_spin player={} result=NOT_STARTED: no se pudo escribir el diario, no se cobra nada: {}", player.getUUID(), failure.toString());
      return Spin.fail(Status.SAVE_FAILED);
    }
    Status paid = debit(player, entry);
    if (paid != null) {
      trySave(h);
      return Spin.fail(paid);
    }
    h.ledger.lastSpinMillis = System.currentTimeMillis();
    /* The prize is built BEFORE the spin counts as paid: if it cannot be built the payment stays open for an admin, never PAID without its prize. */
    Prize built = null;
    if (prize.wins()) {
      try {
        built = buildPrize(entry);
      } catch (RuntimeException | LinkageError failure) {
        uncertain(player, entry, "PRIZE_BUILD " + failure);
        trySave(h);
        return Spin.fail(Status.UNCERTAIN);
      }
    }
    entry.phase = SlotLedger.Phase.PAID;
    if (built != null) addPrize(h, built);
    h.journal.dirty = true;
    if (!trySave(h))
      LOG.error("[ZIAN-AUDIT] action=slot_spin player={} operation={} result=PAID_NOT_SAVED: cobrado pero el diario no se pudo escribir; el premio no se entrega hasta que se guarde (si el servidor cae queda por revisar)", player.getUUID(), id);
    h.busyUntil = now + ANIMATION_TICKS;
    h.deliverAt = prize.wins() ? now + ANIMATION_TICKS : 0;
    LOG.info("[ZIAN-AUDIT] action=slot_spin player={} operation={} profile={} price={}x{} result={}", player.getUUID(), id, profile.id(), price(profile.price()), profile.price().amount(), prize.kind());
    if (prize.kind() == SlotPrize.Kind.POKEMON || prize.kind() == SlotPrize.Kind.AVECOINS && prize.amount() >= AUDIT_COINS)
      LOG.warn("[ZIAN-AUDIT] action=slot_big_prize player={} operation={} profile={} prize={} detail={}x{}", player.getUUID(), id, profile.id(), prize.kind(), prize.kind() == SlotPrize.Kind.POKEMON ? prize.species() : prize.currency(), prize.kind() == SlotPrize.Kind.POKEMON ? prize.level() : prize.amount());
    return new Spin(Status.OK, 0, prize, SlotReels.reels(prize.symbol(), RANDOM));
  }

  private static String price(SlotPrice p) { return p.kind() == SlotPrice.Kind.AVECOINS ? p.currency() : p.item(); }

  /** The prize of a paid spin goes to the journal with the spin id as its key, so the same spin can never create two. */
  static Prize buildPrize(SlotLedger.Entry e) {
    String key = e.id.toString();
    Prize z = new Prize(CalendarEngine.SLOT_PREFIX + e.profileId, Prize.Track.FREE, 1, key, SlotChecks.reward(e.prize).withId(key));
    z.updated = PaseModule.CLOCK.millis();
    return z;
  }

  static void addPrize(Holder h, Prize z) {
    h.journal.prizes.putIfAbsent(z.id, z);
    pruneDelivered(h.journal.prizes, z.updated);
  }

  /** Most delivered slot prizes kept in a journal (the oldest go first), on top of the age limit. Pending, delivering and uncertain prizes are never removed. */
  static final int KEEP_DELIVERED = 100;

  static void pruneDelivered(java.util.Map<String, Prize> prizes, long now) {
    prizes.values().removeIf(old -> old.state == Prize.State.DELIVERED && now - old.updated > KEEP_DELIVERED_MILLIS);
    long delivered = prizes.values().stream().filter(old -> old.state == Prize.State.DELIVERED && old.seasonId.startsWith(CalendarEngine.SLOT_PREFIX)).count();
    for (var it = prizes.values().iterator(); it.hasNext() && delivered > KEEP_DELIVERED; ) {
      Prize old = it.next();
      if (old.state == Prize.State.DELIVERED && old.seasonId.startsWith(CalendarEngine.SLOT_PREFIX)) {
        it.remove();
        delivered--;
      }
    }
  }

  private static boolean canPay(ServerPlayer player, SlotPrice price) {
    if (price.kind() == SlotPrice.Kind.ITEM) return count(player, price.item()) >= price.amount();
    var port = economy();
    return port != null && port.balance(player.getUUID(), price.currency()) instanceof EconomyBalanceResult.Available a && a.getAmount() >= price.amount();
  }

  /** Takes the payment. Null = paid for certain; otherwise the refusal. Rejected means nothing was taken; uncertain stays open for an admin. */
  private static Status debit(ServerPlayer player, SlotLedger.Entry e) {
    try {
      if (e.price.kind() == SlotPrice.Kind.ITEM) {
        if (remove(player, e.price.item(), e.price.amount())) return null;
        e.phase = SlotLedger.Phase.REJECTED;
        e.reason = "insufficient_items";
        return Status.NO_FUNDS;
      }
      EconomyMutationResult r = economy().debit(new EconomyOperation(e.id, player.getUUID(), e.price.currency(), e.price.amount()));
      if (r instanceof EconomyMutationResult.Applied) return null;
      if (r instanceof EconomyMutationResult.Rejected rejected) {
        e.phase = SlotLedger.Phase.REJECTED;
        e.reason = rejected.getReason();
        return "insufficient_funds".equals(rejected.getReason()) ? Status.NO_FUNDS : Status.BAD_PROFILE;
      }
      return uncertain(player, e, ((EconomyMutationResult.Uncertain) r).getReason());
    } catch (RuntimeException | LinkageError failure) {
      return uncertain(player, e, "EXCEPTION " + failure);
    }
  }

  private static Status uncertain(ServerPlayer player, SlotLedger.Entry e, String reason) {
    e.phase = SlotLedger.Phase.DEBIT_UNCERTAIN;
    e.reason = reason.length() > 160 ? reason.substring(0, 160) : reason;
    LOG.error("[ZIAN-AUDIT] action=slot_spin player={} operation={} result=DEBIT_UNCERTAIN reason={}", player.getUUID(), e.id, reason);
    OpAlerts.alert(server, "admin.tragaperras", Tr.c("zianutilities.tragaperras.alert.uncertain", "Tragaperras: el cobro de %s es incierto (tirada %s). Revísalo con /ZianUtilities tragaperras revisar.", player.getGameProfile().getName(), e.id.toString()));
    return Status.UNCERTAIN;
  }

  // ---------------------------------------------------------------- admin

  /**
   * The admin checked the wallet or inventory by hand and says whether the payment of an open spin was taken. Charged: the spin counts as paid and its prize is
   * created (and given if the player is online). Not charged: the spin is closed and nothing is owed either way.
   */
  public static synchronized void resolve(UUID player, UUID spin, boolean charged, String evidence, UUID admin) throws IOException {
    if (!ready()) throw new LocalizedException.State("zianutilities.tragaperras.err.unavailable", "La tragaperras no está disponible");
    String note = evidence == null ? "" : evidence.trim().replaceAll("\\p{Cntrl}", " ");
    if (note.isEmpty() || note.length() > 160) throw new LocalizedException.State("zianutilities.tragaperras.err.need_reference", "Escribe una referencia de verificación de hasta 160 caracteres");
    Holder h = get(player);
    if (h.journal.locked) throw new LocalizedException.State("zianutilities.tragaperras.err.locked_journal", "El diario de ese jugador no se puede leer");
    SlotLedger.Entry e = h.ledger.find(spin);
    if (e == null || !e.open()) throw new LocalizedException.State("zianutilities.tragaperras.err.no_open_spin", "No hay una tirada abierta con ese id");
    Prize built = charged && e.prize.wins() ? buildPrize(e) : null;
    e.phase = charged ? SlotLedger.Phase.PAID : SlotLedger.Phase.REJECTED;
    e.reason = charged ? "operator_confirmed_charged" : "operator_confirmed_not_charged";
    if (built != null) addPrize(h, built);
    h.journal.dirty = true;
    save(h);
    LOG.info("[ZIAN-AUDIT] action=slot_resolve admin={} player={} operation={} charged={} evidence={}", admin, player, spin, charged, note);
    ServerPlayer online = server.getPlayerList().getPlayer(player);
    if (online != null) deliver(online, h, true);
  }

  // ---------------------------------------------------------------- inventory payment

  private static boolean plain(ItemStack s, String item) {
    return !s.isEmpty() && s.getComponentsPatch().isEmpty() && BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(item);
  }

  /** Only plain stacks count: an enchanted, renamed or damaged item is never taken as payment. */
  static int count(ServerPlayer p, String item) {
    int n = 0;
    for (ItemStack s : p.getInventory().items) if (plain(s, item)) n += s.getCount();
    for (ItemStack s : p.getInventory().offhand) if (plain(s, item)) n += s.getCount();
    return n;
  }

  static boolean remove(ServerPlayer p, String item, int amount) {
    if (count(p, item) < amount) return false;
    int left = amount;
    for (var list : List.of(p.getInventory().items, p.getInventory().offhand))
      for (ItemStack s : list) {
        if (left <= 0 || !plain(s, item)) continue;
        int take = Math.min(left, s.getCount());
        s.shrink(take);
        left -= take;
      }
    p.getInventory().setChanged();
    return left == 0;
  }
}
