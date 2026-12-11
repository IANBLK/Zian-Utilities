package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.economy.EconomyBalanceResult;
import com.zianblk.zianutilities.core.pase.CalendarConfig;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.PlayerCalendar;
import com.zianblk.zianutilities.core.pase.Prize;
import com.zianblk.zianutilities.neoforge.delivery.PokemonDelivery;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Local smoke of the connection calendar (phases 5 and 6 of the pass smoke runner, never packaged in the release jar). The pass is OFF in this world.
 * Phase 5: claim, a second claim the same day gives nothing, the next day gives the next prize (item, AveCoins, Pokemon in the PC), a full inventory leaves it
 * pending and the retry delivers it once, a missed day with the streak goes back to day 1, a day with the server off does not break it, the admin commands
 * and a player without OP. Phase 6 (after a restart): the claim of the day is still taken, and the next day works. Writes calendario-smoke-N.txt and halts.
 */
final class CalendarSmoke {
  private interface Step { boolean run() throws Exception; }

  private interface Action { void run() throws Exception; }

  private static final UUID ID1 = UUID.nameUUIDFromBytes("CalSmoke-P1".getBytes(StandardCharsets.UTF_8));
  private static final UUID ID2 = UUID.nameUUIDFromBytes("CalSmoke-P2".getBytes(StandardCharsets.UTF_8));
  private static final String COPPER = "avecoins:coppercoin";
  private static final StringBuilder REPORT = new StringBuilder();
  private static final List<Step> STEPS = new ArrayList<>();
  private static int index = -1, waited, phase, pcBefore;
  private static boolean finished;
  private static ServerPlayer p1, p2;

  private CalendarSmoke() {}

  private static void check(boolean ok, String what) {
    REPORT.append(ok ? "PASS " : "FAIL ").append(what).append('\n');
    if (!ok) throw new IllegalStateException(what);
  }

  private static int started;

  /** Called every tick by CalendarModule when ZIANUTILITIES_CALENDAR_SMOKE is 5 or 6 (the pass tick does not run with the pass off). */
  public static void tick() {
    if (finished || PaseModule.server == null || CalendarModule.store == null || CalendarModule.alive == null || ++started < 140) return;
    try {
      if (index < 0) {
        phase = Integer.parseInt(System.getenv().getOrDefault("ZIANUTILITIES_CALENDAR_SMOKE", "5"));
        if (phase == 5) phaseFive(); else phaseSix();
        index = 0;
      }
      if (STEPS.get(index).run()) {
        index++;
        waited = 0;
        if (index == STEPS.size()) finish(true);
      } else if (++waited > 1200) {
        throw new IllegalStateException("el paso " + index + " no terminó");
      }
    } catch (Throwable failure) {
      REPORT.append("ERROR ").append(failure).append('\n');
      CalendarModule.LOG.error("Calendar smoke failed", failure);
      finish(false);
    }
  }

  private static Step once(Action action) { return () -> { action.run(); return true; }; }

  // ---------------------------------------------------------------- helpers

  private static CommandSourceStack console() { return PaseModule.server.createCommandSourceStack(); }

  private static int run(String command, CommandSourceStack source) throws Exception { return PaseModule.server.getCommands().getDispatcher().execute(command, source); }

  private static PlayerCalendar data(UUID id) { return CalendarModule.store.get(id); }

  private static int countItem(ServerPlayer p, String item) {
    int n = 0;
    for (ItemStack s : p.getInventory().items) if (!s.isEmpty() && BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals(item)) n += s.getCount();
    return n;
  }

  private static long balance(UUID id, String currency) {
    var r = PaseRewards.economyPort().balance(id, currency);
    check(r instanceof EconomyBalanceResult.Available, "the AVECOINS wallet can be read");
    return ((EconomyBalanceResult.Available) r).getAmount();
  }

  private static int pcSize(ServerPlayer p) throws Exception {
    int n = 0;
    for (var ignored : PokemonDelivery.open(p).pc()) n++;
    return n;
  }

  private static long states(UUID id, Prize.State state) { return data(id).journal.prizes.values().stream().filter(z -> z.state == state).count(); }

  /** A new game day: the clock moves 24 hours; {@code alive} says whether the server "was running" that day (a day with the server off is not marked). */
  private static void nextDay(boolean alive) {
    PaseModule.CLOCK.advance(Duration.ofHours(24));
    if (alive) CalendarModule.alive.mark(CalendarModule.today());
  }

  private static CalendarModule.Outcome claim(ServerPlayer p) { return CalendarModule.claim(p); }

  private static CalendarConfig config() {
    Map<Integer, List<PaseReward>> days = new TreeMap<>();
    for (int d = 1; d <= 28; d++) days.put(d, List.of(PaseReward.item("minecraft:bread", 1, null).withId("base")));
    days.put(1, List.of(PaseReward.item("minecraft:bread", 3, null).withId("base")));
    days.put(2, List.of(PaseReward.coins(COPPER, 5).withId("coins")));
    days.put(3, List.of(PaseReward.pokemon(new PaseReward.PokemonSpec("pikachu", List.of(), PaseReward.Legendary.ANY, 5, -1, 0, false, false, false, false)).withId("mon")));
    days.put(4, List.of(PaseReward.item("minecraft:bread", 16, null).withId("base")));
    return new CalendarConfig(true, 28, CalendarConfig.DEFAULT_BIG, 0, true, false, CalendarConfig.wrap(days));
  }

  // ---------------------------------------------------------------- phase 5

  private static void phaseFive() {
    STEPS.add(once(CalendarSmoke::setup));
    STEPS.add(once(CalendarSmoke::dayOne));
    STEPS.add(once(CalendarSmoke::secondClaimSameDay));
    STEPS.add(once(CalendarSmoke::dayTwoCoins));
    STEPS.add(once(CalendarSmoke::dayThreeStart));
    STEPS.add(() -> data(ID1).journal.prizes.values().stream().filter(z -> z.reward.kind() == PaseReward.Kind.POKEMON).allMatch(z -> z.state == Prize.State.DELIVERED));
    STEPS.add(once(CalendarSmoke::dayThreeCheck));
    STEPS.add(once(CalendarSmoke::fullInventory));
    STEPS.add(once(CalendarSmoke::streakKept));
    STEPS.add(once(CalendarSmoke::streakLost));
    STEPS.add(once(CalendarSmoke::serverOffDay));
    STEPS.add(once(CalendarSmoke::adminCommands));
    STEPS.add(once(CalendarSmoke::holdWithStreak));
    STEPS.add(once(CalendarSmoke::leave));
  }

  private static void setup() throws Exception {
    check(!PaseModule.active(), "the pass is OFF in this world");
    check(CalendarModule.config != null && !CalendarModule.config.enabled(), "the example calendar was written and is off");
    Files.writeString(CalendarModule.configPath(), CalendarJson.toJson(config()));
    check(CalendarModule.reload() == null && CalendarModule.active(), "the calendar turns on with the pass off");
    new com.zianblk.zianutilities.neoforge.generation.NeoForgeGenerationStateStore(PaseModule.server).save(com.zianblk.zianutilities.core.generation.GenerationState.Companion.all());
    CalendarModule.alive.mark(CalendarModule.today());
    p1 = PaseSmoke.fake("CalSmoke1", ID1);
    p2 = PaseSmoke.fake("CalSmoke2", ID2);
    pcBefore = pcSize(p1);
  }

  private static void dayOne() throws Exception {
    var o = claim(p1);
    check(o.ok() && data(ID1).claimed == 1 && data(ID1).lastDay.equals(CalendarModule.today()), "claim: day 1");
    check(countItem(p1, "minecraft:bread") == 3 && states(ID1, Prize.State.DELIVERED) == 1, "the item arrived and the journal says DELIVERED");
    check(PaseSmoke.CHAT.stream().anyMatch(t -> t.matches("(?s).*(reclamado|claimed).*")), "the player was told in chat");
  }

  private static void secondClaimSameDay() throws Exception {
    int size = data(ID1).journal.prizes.size();
    for (int i = 0; i < 3; i++) check(!claim(p1).ok(), "claim " + (i + 2) + " the same day is refused");
    check(countItem(p1, "minecraft:bread") == 3 && data(ID1).claimed == 1 && data(ID1).journal.prizes.size() == size, "nothing was given twice");
  }

  private static void dayTwoCoins() throws Exception {
    long before = balance(ID1, COPPER);
    nextDay(true);
    check(claim(p1).ok() && data(ID1).claimed == 2, "the next game day gives day 2");
    check(balance(ID1, COPPER) == before + 5, "AveCoins: 5 copper coins arrived once");
    check(!claim(p1).ok() && balance(ID1, COPPER) == before + 5, "and not again the same day");
  }

  private static void dayThreeStart() throws Exception {
    nextDay(true);
    check(claim(p1).ok() && data(ID1).claimed == 3, "day 3 (a Pokemon)");
  }

  private static void dayThreeCheck() throws Exception {
    check(pcSize(p1) == pcBefore + 1, "the Pokemon is in the PC exactly once");
    check(!claim(p1).ok() && pcSize(p1) == pcBefore + 1, "claiming again never inserts it twice");
  }

  private static void fullInventory() throws Exception {
    nextDay(true);
    for (int i = 0; i < p1.getInventory().items.size(); i++) p1.getInventory().items.set(i, new ItemStack(Items.STONE, 64));
    int bread = countItem(p1, "minecraft:bread");
    check(claim(p1).ok() && data(ID1).claimed == 4, "day 4 is claimed with a full inventory");
    check(states(ID1, Prize.State.PENDING) == 1 && countItem(p1, "minecraft:bread") == bread, "the prize stays PENDING, nothing is dropped or lost");
    claim(p1);
    check(states(ID1, Prize.State.PENDING) == 1 && countItem(p1, "minecraft:bread") == bread, "the retry with the inventory still full keeps it pending");
    for (int i = 0; i < p1.getInventory().items.size(); i++) p1.getInventory().items.set(i, ItemStack.EMPTY);
    claim(p1);
    check(states(ID1, Prize.State.PENDING) == 0 && countItem(p1, "minecraft:bread") == bread + 16, "after freeing space the retry delivers it once");
    claim(p1);
    check(countItem(p1, "minecraft:bread") == bread + 16, "and a further press gives nothing more");
  }

  private static void streakKept() throws Exception {
    nextDay(true);
    check(claim(p1).ok() && data(ID1).claimed == 5 && data(ID1).streak == 5, "day 5, streak 5");
  }

  private static void streakLost() throws Exception {
    nextDay(true);
    nextDay(true);
    var view = com.zianblk.zianutilities.core.pase.CalendarEngine.view(data(ID1), CalendarModule.config, CalendarModule.today(), CalendarModule.alive.days());
    check(view.streakLost() && view.streak() == 0, "a whole game day missed with the streak on: the screen already shows the loss");
    check(claim(p1).ok() && data(ID1).claimed == 1 && data(ID1).cycle == 2 && data(ID1).streak == 1, "the next claim is day 1 of a new cycle");
    check(states(ID1, Prize.State.UNCERTAIN) == 0, "nothing delivered was lost or reopened");
  }

  private static void serverOffDay() throws Exception {
    nextDay(false);
    nextDay(true);
    check(claim(p1).ok() && data(ID1).claimed == 2 && data(ID1).streak == 2, "a game day with the server off did not break the streak");
  }

  private static void adminCommands() throws Exception {
    check(run("ZianUtilities calendario ver CalSmoke1", console()) == 1, "calendario ver (console)");
    check(run("ZianUtilities calendario poner CalSmoke1 10", console()) == 1 && data(ID1).claimed == 9, "calendario poner: the next prize is day 10");
    check(claim(p1).ok() && data(ID1).claimed == 10, "and it can be claimed today");
    check(run("ZianUtilities calendario reiniciar CalSmoke1", console()) == 0 && data(ID1).claimed == 10, "reiniciar asks to confirm and changes nothing");
    check(run("ZianUtilities calendario reiniciar CalSmoke1 confirmar", console()) == 1 && data(ID1).claimed == 0, "reiniciar confirmar starts over");
    check(claim(p1).ok() && data(ID1).claimed == 1, "day 1 again");
    int denied = 0;
    for (String c : new String[] {"calendario ver CalSmoke1", "calendario poner CalSmoke1 3", "calendario reiniciar CalSmoke1 confirmar"}) {
      try {
        run("ZianUtilities " + c, p2.createCommandSourceStack());
      } catch (com.mojang.brigadier.exceptions.CommandSyntaxException expected) {
        denied++;
      }
    }
    check(denied == 3 && data(ID1).claimed == 1, "a player without OP cannot run any admin command");
  }

  /** A 7-day calendar that holds: after the last day, days missed with the streak on do not open a new cycle. */
  private static void holdWithStreak() throws Exception {
    var base = config();
    Files.writeString(CalendarModule.configPath(), CalendarJson.toJson(new CalendarConfig(true, 7, base.bigDays(), 0, true, true, base.rewards())));
    check(CalendarModule.reload() == null && CalendarModule.config.hold(), "the calendar now holds at the end (7 days)");
    for (int d = 1; d <= 7; d++) {
      nextDay(true);
      check(claim(p2).ok() && data(ID2).claimed == d, "p2 claims day " + d);
    }
    check(!claim(p2).ok() && data(ID2).claimed == 7, "the same day 7 gives nothing more");
    nextDay(true);
    nextDay(true);
    nextDay(true);
    int prizes = data(ID2).journal.prizes.size();
    int cycle = data(ID2).cycle;
    check(!claim(p2).ok() && data(ID2).claimed == 7 && data(ID2).cycle == cycle && data(ID2).journal.prizes.size() == prizes, "after missed days the finished calendar still holds: no new cycle, no prize");
    var view = com.zianblk.zianutilities.core.pase.CalendarEngine.view(data(ID2), CalendarModule.config, CalendarModule.today(), CalendarModule.alive.days());
    check(view.completed() && !view.canClaim(), "the screen says completed");
    check(run("ZianUtilities calendario reiniciar CalSmoke2 confirmar", console()) == 1 && data(ID2).claimed == 0, "an admin reset reopens it");
    Files.writeString(CalendarModule.configPath(), CalendarJson.toJson(base));
    check(CalendarModule.reload() == null, "the 28-day config is back");
  }

  private static void leave() throws Exception {
    CalendarModule.store.flush();
    check(Files.exists(CalendarModule.store.playerFile(ID1)), "the player file is on disk");
    check(Files.exists(CalendarModule.dataDir().resolve("alive.json")) && Files.exists(CalendarModule.dataDir().resolve("changes.jsonl")), "alive.json and the change log exist");
  }

  // ---------------------------------------------------------------- phase 6

  private static void phaseSix() {
    STEPS.add(once(() -> {
      check(CalendarModule.active() && !PaseModule.active(), "after the restart the calendar is on and the pass off");
      p1 = PaseSmoke.fake("CalSmoke1", ID1);
      var c = data(ID1);
      check(c.claimed == 1 && c.cycle == 4 && c.streak == 1 && !c.lastDay.isEmpty(), "the player's data survived: day 1, cycle 4, streak 1");
      int size = c.journal.prizes.size();
      check(!claim(p1).ok() && data(ID1).claimed == 1 && data(ID1).journal.prizes.size() == size, "a restart does not allow a second claim of the same day");
      PaseModule.CLOCK.advance(Duration.ofDays(30));
      CalendarModule.alive.mark(CalendarModule.today());
    }));
    STEPS.add(once(() -> {
      check(claim(p1).ok(), "after the days pass the claim works again");
      check(data(ID1).claimed == 1 && data(ID1).cycle == 5, "a month away breaks the streak: new cycle, day 1");
    }));
  }

  // ---------------------------------------------------------------- end

  private static void finish(boolean ok) {
    finished = true;
    try {
      for (ServerPlayer p : new ServerPlayer[] {p1, p2}) if (p != null) PaseSmoke.forget(p);
      Files.writeString(Path.of("calendario-smoke-" + phase + ".txt"), (ok ? "PASS\n" : "FAIL\n") + REPORT);
    } catch (Exception ignored) { }
    CalendarModule.LOG.info("CALENDAR SMOKE {} phase {}\n{}", ok ? "PASS" : "FAIL", phase, REPORT);
    try {
      if (CalendarModule.store != null) CalendarModule.store.flush();
    } catch (RuntimeException failure) {
      CalendarModule.LOG.error("No se pudo guardar al terminar el smoke", failure);
    }
    PaseModule.server.halt(false);
  }
}
