package com.zianblk.zianutilities.neoforge.raids;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.battles.BattleFormat;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.mojang.authlib.GameProfile;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.necro.raid.dens.common.data.raid.RaidTier;
import com.necro.raid.dens.common.events.RewardPokemonEvent;
import com.necro.raid.dens.common.network.packets.RaidChallengePacket;
import com.necro.raid.dens.common.raids.RaidSession;
import com.necro.raid.dens.common.raids.RaidState;
import com.necro.raid.dens.common.raids.helpers.RaidHelper;
import com.necro.raid.dens.common.registry.CustomRaidRegistries;
import com.zianblk.zianutilities.core.raids.DuelEngine;
import com.zianblk.zianutilities.neoforge.delivery.PokemonDelivery;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Local server smoke with the real Raid Dens jar (ZIANUTILITIES_RAIDS_SMOKE=true, never packaged in the jar).
 * Opens a tier 5 raid by API with a fake player and plays two duels: a win, and a lethal hit with a totem held.
 * Writes raids-smoke-result.txt next to the server and halts it.
 */
public final class RaidSmoke {
  private static int step, wait, age, waited;
  private static ServerPlayer player;
  private static RaidSession session;
  private static PokemonEntity boss;
  private static Vec3 spot;
  private static final StringBuilder REPORT = new StringBuilder();

  private RaidSmoke() {}

  private static void check(boolean ok, String what) {
    REPORT.append(ok ? "PASS " : "FAIL ").append(what).append('\n');
    if (!ok) throw new IllegalStateException(what);
  }

  public static void tick() {
    var server = RaidsModule.server;
    if (server == null || step < 0) return;
    age++;
    try {
      if (wait > 0) { wait--; return; }
      switch (step) {
        case 0 -> {
          if (age < 100) return;
          check(RaidsModule.active(), "module active with enabled:true config");
          GameProfile profile = new GameProfile(UUID.randomUUID(), "RaidSmoker");
          player = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault());
          player.connection = new net.minecraft.server.network.ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player, CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet, net.minecraft.network.PacketSendListener listener) {}
          };
          register(server.getPlayerList(), player);
          var spawnShield = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
          spawnShield.setAccessible(true);
          spawnShield.setInt(player, 0);
          player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
          spot = new Vec3(0.5, server.overworld().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, 0, 0) + 1, 0.5);
          step = 1;
        }
        case 1 -> {
          if (!findTierFive()) { wait = 20; if (age > 2000) check(false, "no tier 5 boss loaded"); return; }
          openRaid(); step = 11; waited = 0;
        }
        case 11 -> {
          if (!bossReady()) { if (++waited > 300) check(false, "boss entity never spawned by session.start"); return; }
          REPORT.append("boss ready after ").append(waited).append(" ticks\n");
          /* The tier asks for XP level 30: with 29 the challenge is refused and nothing is spent (no duel, no journal entry, no cooldown). */
          player.experienceLevel = 29;
          challenge();
          check(!RaidDuelRuntime.inDuel(player.getUUID()), "minPlayerLevel 30 refuses the duel at level 29");
          check(RaidsModule.log.unfinished().isEmpty(), "the refused duel wrote nothing in the journal");
          check(RaidsModule.cooldowns.remainingMillis(player.getUUID(), 5, System.currentTimeMillis()) == 0, "the refused duel did not spend the attempt (no cooldown)");
          player.experienceLevel = 30;
          challenge(); wait = 5; step = 20;
        }
        case 20 -> {
          check(RaidDuelRuntime.inDuel(player.getUUID()), "mixin applied: the duel took over the challenge packet");
          check(RaidsModule.log.unfinished().size() == 1, "duel STARTED in the journal");
          /* Pressing R again during the duel must not open another one nor add another boss bar. */
          var firstDuel = RaidDuelRuntime.duelId(player.getUUID());
          challenge(); challenge(); challenge();
          check(firstDuel != null && firstDuel.equals(RaidDuelRuntime.duelId(player.getUUID())) && RaidDuelRuntime.duelCount() == 1, "three more challenges during the duel keep the single duel (same id)");
          check(RaidsModule.log.unfinished().size() == 1, "no extra duel in the journal after the repeated challenges");
          check(RaidDuelRuntime.barPlayers(player.getUUID()) == 1, "one boss bar with one player after the repeated challenges");
          tierPrizeCheck();
          /* A counted hit on the boss wears the weapon as a normal hit would (the real hit is cancelled). */
          player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
          boss.hurt(player.damageSources().playerAttack(player), 1F);
          check(player.getMainHandItem().getDamageValue() > 0, "a hit on the boss wears the sword");
          player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
          /* The boss armor of the tier cuts a 10 point hit to exactly afterArmor(10, armor) / bossHealth of the boss health. */
          var tierParams = RaidsModule.config.paramsFor(5);
          check(tierParams.bossArmor() > 0, "the smoke config gives tier 5 a boss armor (" + tierParams.bossArmor() + ")");
          double hpBefore = RaidDuelRuntime.bossHpFraction(player.getUUID());
          boss.hurt(player.damageSources().playerAttack(player), 10F);
          double taken = hpBefore - RaidDuelRuntime.bossHpFraction(player.getUUID());
          double expected = DuelEngine.afterArmor(10, tierParams.bossArmor()) / tierParams.bossHealth();
          REPORT.append("armor ").append(tierParams.bossArmor()).append(": 10 damage took ").append(taken).append(" of the boss health, expected ").append(expected).append(" (no armor: ").append(10 / tierParams.bossHealth()).append(")\n");
          check(Math.abs(taken - expected) < 1e-6 && taken < 10 / tierParams.bossHealth(), "boss armor reduces a 10 point hit to exactly the armor formula");
          player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
          player.setHealth(player.getMaxHealth());
          waited = 0;
          step = 21;
        }
        case 21 -> {
          /* A real boss attack lands on the standing player: life goes down and the worn armor wears. */
          if (player.getHealth() >= player.getMaxHealth()) {
            if (++waited > 400) check(false, "no boss attack reached the player in 400 ticks (health " + player.getHealth() + ")");
            return;
          }
          var chest = player.getItemBySlot(EquipmentSlot.CHEST);
          REPORT.append("boss attack after ").append(waited).append(" ticks: health ").append(player.getHealth()).append("/").append(player.getMaxHealth()).append(", chestplate damage ").append(chest.getDamageValue()).append('\n');
          check(player.getHealth() < player.getMaxHealth() && player.isAlive() && RaidDuelRuntime.inDuel(player.getUUID()), "a real boss attack took health and the duel goes on");
          check(chest.is(Items.IRON_CHESTPLATE) && chest.getDamageValue() > 0, "the boss attack wore the iron chestplate");
          player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
          player.setHealth(player.getMaxHealth());
          step = 2;
        }
        case 2 -> {
          boss.hurt(player.damageSources().playerAttack(player), 200F);
          if (!RaidDuelRuntime.inDuel(player.getUUID())) {
            step = 3; wait = 5; waited = 0;
          } else if (age % 7 == 0) { REPORT.append("hit ").append(age).append('\n'); }
          if (age > 3000) check(false, "duel never ended by hits (boss invulnerable?)");
        }
        case 3 -> {
          var state = session.getActive() == null ? session.getRaidState() : session.getActive().getRaidState();
          /* queueStopInstance closes the raid asynchronously: wait for a final state instead of a fixed delay */
          if (state != RaidState.SUCCESS && state != RaidState.FAILED && session.getRaidState() != RaidState.SUCCESS && ++waited < 600) return;
          REPORT.append("after win raid state=").append(state).append('\n');
          check(state == RaidState.SUCCESS || session.getRaidState() == RaidState.SUCCESS, "win closed the raid as SUCCESS");
          check(RaidsModule.log.unfinished().isEmpty(), "journal ENDED written");
          check(RaidsModule.cooldowns.remainingMillis(player.getUUID(), 5, System.currentTimeMillis()) > 0, "cooldown stored for player and tier 5");
          RaidsModule.cooldowns.reset(player.getUUID(), 5);
          check(count(Items.DIAMOND) == 2, "the won duel gave its extra prize (2 diamonds) to the online player");
          step = 30;
        }
        case 30 -> extraPrizes();
        case 4 -> { openRaid(); step = 41; waited = 0; }
        case 41 -> {
          if (!bossReady()) { if (++waited > 300) check(false, "boss entity never spawned (2)"); return; }
          challenge(); wait = 5; step = 5;
        }
        case 5 -> {
          check(RaidDuelRuntime.inDuel(player.getUUID()), "second duel started");
          for (int i = 0; i < 3; i++) boss.hurt(player.damageSources().playerAttack(player), 200F);
          player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
          player.setHealth(2.0F);
          Vec3 before = player.position();
          player.invulnerableTime = 0;
          boolean applied = player.hurt(player.level().damageSources().mobAttack(boss), 10F);
          REPORT.append("hurt returned ").append(applied).append(" invulnerable=").append(player.isInvulnerable()).append(" withdrawing-engine-ended=").append(!RaidDuelRuntime.inDuel(player.getUUID())).append('\n');
          check(player.isAlive() && player.getHealth() == 2.0F, "lethal boss hit cancelled, player alive with the same health");
          check(player.getOffhandItem().is(Items.TOTEM_OF_UNDYING), "totem of undying not spent");
          wait = 10; step = 6;
          REPORT.append("entry=").append(before).append('\n');
        }
        case 6 -> {
          check(!RaidDuelRuntime.inDuel(player.getUUID()), "duel closed as a defeat after the lethal hit");
          check(player.isAlive() && player.getOffhandItem().is(Items.TOTEM_OF_UNDYING), "alive, totem still there");
          check(RaidsModule.cooldowns.remainingMillis(player.getUUID(), 5, System.currentTimeMillis()) > 0, "attempt spent after a defeat");
          wait = 100; step = 7;
        }
        case 7 -> {
          var state = session.getActive() == null ? session.getRaidState() : session.getActive().getRaidState();
          REPORT.append("after defeat raid state=").append(state).append(" required=").append(session.boss().getRequiredDamage()).append('\n');
          pendingReward();
        }
        case 8 -> proveReward();
        case 9 -> { totemSaves(); fullPcAndDuplicate(); }
        default -> { }
      }
    } catch (Throwable failure) {
      REPORT.append("ERROR ").append(failure).append('\n');
      RaidsModule.LOG.error("Raid smoke failed", failure);
      finish(false);
    }
  }

  /** The lethal hit of a duel attack spends a totem and leaves the player alive (the strike asks vanilla's totem check with a plain mob attack). */
  private static void totemSaves() {
    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
    player.setHealth(1.0F);
    boolean saved = RaidDuelRuntime.totemSaves(player, player.level().damageSources().mobAttack(boss), 10F);
    check(saved && player.isAlive() && player.getHealth() > 0 && player.getMainHandItem().isEmpty(), "a lethal duel hit spends the totem and the player lives");
    player.setHealth(player.getMaxHealth());
  }

  private static int count(net.minecraft.world.item.Item item) {
    int n = 0;
    for (ItemStack stack : player.getInventory().items) if (stack.is(item)) n += stack.getCount();
    return n;
  }

  /** The same win reported twice gives one prize; a full bag leaves the prize pending, and it is given once there is room. */
  private static void extraPrizes() {
    var table = RaidsModule.config.extraFor(5);
    check(!table.isEmpty(), "the smoke config has extra prizes for tier 5");
    int first = com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.awardBattle(player.getUUID(), "tier-5", 5, "smoke-den", table);
    int second = com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.awardBattle(player.getUUID(), "tier-5", 5, "smoke-den", table);
    check(first == 1 && second == 0, "a second event of the same win creates no second prize (" + first + "," + second + ")");
    check(count(Items.DIAMOND) == 4, "the battle win gave exactly one more prize (diamonds=" + count(Items.DIAMOND) + ")");
    player.getInventory().clearContent();
    for (int i = 0; i < player.getInventory().items.size(); i++) player.getInventory().items.set(i, new ItemStack(Items.COBBLESTONE, 64));
    int pending = com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.award(player.getUUID(), "tier-5", 5, "smoke-full-bag", table);
    check(pending == 1 && count(Items.DIAMOND) == 0, "with a full bag the prize is not given");
    check(com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.unfinished(player.getUUID()) == 1, "the prize stays pending in the journal");
    player.getInventory().items.set(0, ItemStack.EMPTY);
    com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.onLogin(player);
    check(count(Items.DIAMOND) == 2, "making room delivers the pending prize (diamonds=" + count(Items.DIAMOND) + ")");
    check(com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.unfinished(player.getUUID()) == 0, "nothing is left pending");
    com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.onLogin(player);
    check(count(Items.DIAMOND) == 2, "delivering again gives nothing twice");
    player.getInventory().clearContent();
    step = 4;
  }

  /** placeNewPlayer needs a real network channel; the fixture only needs the player to be findable by UUID. */
  @SuppressWarnings("unchecked")
  private static void register(net.minecraft.server.players.PlayerList list, ServerPlayer p) throws ReflectiveOperationException {
    var byUuid = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
    byUuid.setAccessible(true);
    ((java.util.Map<UUID, ServerPlayer>) byUuid.get(list)).put(p.getUUID(), p);
    byName(list, p, true);
  }

  /** Youer (Bukkit) resolves player names through playersByName, which vanilla 1.21.1 does not have; absent there, nothing to do. */
  @SuppressWarnings("unchecked")
  private static void byName(net.minecraft.server.players.PlayerList list, ServerPlayer p, boolean on) throws ReflectiveOperationException {
    java.lang.reflect.Field f;
    try { f = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByName"); } catch (NoSuchFieldException absent) { return; }
    f.setAccessible(true);
    var map = (java.util.Map<String, ServerPlayer>) f.get(list);
    String key = p.getGameProfile().getName().toLowerCase(java.util.Locale.ROOT);
    if (on) map.put(key, p); else map.remove(key);
  }

  private static RaidBoss tierFive;

  /** Raid Dens loads bosses asynchronously on the server thread: ask, then wait for the callbacks (join() would deadlock). */
  private static boolean findTierFive() {
    if (tierFive != null) return true;
    for (var id : CustomRaidRegistries.RAID_REGISTRY.getAll())
      CustomRaidRegistries.RAID_REGISTRY.requestRaidBoss(id, boss -> { if (boss != null && boss.getTier() == RaidTier.TIER_FIVE && tierFive == null) tierFive = boss; }, RaidsModule.server);
    return tierFive != null;
  }

  private static void openRaid() {
    var server = RaidsModule.server;
    RaidBoss chosen = tierFive;
    check(chosen != null, "a tier 5 raid boss exists in Raid Dens");
    UUID raidId = UUID.randomUUID();
    session = new RaidSession(player.getUUID(), raidId, chosen, spot.add(8, 0, 0), server.overworld());
    RaidHelper.ACTIVE_RAIDS.put(raidId, session);
    session.setFlags(true, true, true);
    session.start(server);
    boss = null;
    player.moveTo(spot.x, spot.y, spot.z, 0, 0);
    player.setHealth(player.getMaxHealth());
  }

  /** session.start spawns the boss a few ticks later; true once the entity is there. */
  private static boolean bossReady() {
    if (session.getActive() == null || session.getActive().getBossEntity() == null) return false;
    boss = session.getActive().getBossEntity();
    return true;
  }

  /** The prize of a normal tier: IV range, perfect IVs and the chance roll (0 sends the player to the loot list, 1 changes nothing). */
  private static void tierPrizeCheck() {
    var real = RaidsModule.config;
    try {
      var raidBoss = session.boss();
      var tiers = new java.util.TreeMap<>(real.rewards());
      tiers.put(5, new com.zianblk.zianutilities.core.raids.RewardSpec(1, 12, 12, 2, 0));
      RaidsModule.config = new RaidsConfig(real.enabled(), real.duelFromTier(), real.respectGenerationFilter(), real.safeRewardDelivery(), real.tiers(), real.extraRewards(), java.util.Map.copyOf(tiers));
      var reward = raidBoss.getRewardPokemon(player);
      int perfect = 0, twelve = 0;
      for (var stat : new com.cobblemon.mod.common.api.pokemon.stats.Stat[] {com.cobblemon.mod.common.api.pokemon.stats.Stats.HP, com.cobblemon.mod.common.api.pokemon.stats.Stats.ATTACK, com.cobblemon.mod.common.api.pokemon.stats.Stats.DEFENCE,
          com.cobblemon.mod.common.api.pokemon.stats.Stats.SPECIAL_ATTACK, com.cobblemon.mod.common.api.pokemon.stats.Stats.SPECIAL_DEFENCE, com.cobblemon.mod.common.api.pokemon.stats.Stats.SPEED}) {
        int v = reward.getIvs().getOrDefault(stat);
        if (v == 31) perfect++; else if (v == 12) twelve++;
      }
      check(perfect == 2 && twelve == 4, "tier prize: IVs 12 to 12 with 2 perfect give exactly 2x31 and 4x12 (perfect=" + perfect + " twelve=" + twelve + ")");
      check(RewardPolicy.split(raidBoss, java.util.List.of(player), java.util.List.of()) == null, "tier prize chance 100 % changes nothing");
      tiers.put(5, new com.zianblk.zianutilities.core.raids.RewardSpec(0, 0, 31, 0, 0));
      RaidsModule.config = new RaidsConfig(real.enabled(), real.duelFromTier(), real.respectGenerationFilter(), real.safeRewardDelivery(), real.tiers(), real.extraRewards(), java.util.Map.copyOf(tiers));
      var out = RewardPolicy.split(raidBoss, java.util.List.of(player), java.util.List.of());
      check(out != null && out.get(0).isEmpty() && out.get(1).contains(player), "tier prize chance 0 % sends the player to the loot list (Raid Dens' own fail list)");
    } finally {
      RaidsModule.config = real;
    }
  }

  private static void challenge() {
    var packet = new RaidChallengePacket(boss.getId(), UUID.randomUUID());
    check(((Object) packet) instanceof RaidDuelHooked, "RaidChallengePacket carries the hook marker");
    packet.handle(player);
  }

  private static void pendingReward() throws Exception {
    var pokemon = PokemonProperties.Companion.parse("bulbasaur level=5", " ", "=").create();
    RaidPendingRewards.onReward(new RewardPokemonEvent(player, pokemon));
    check(RaidPendingRewards.review().stream().anyMatch(l -> l.contains(pokemon.getUuid().toString())), "reward written to the pending journal before Raid Dens inserts it");
    Cobblemon.INSTANCE.getStorage().getPC(player).add(pokemon);
    rewardId = pokemon.getUuid().toString();
    step = 8;
    waited = 0;
  }

  private static String rewardId;

  /** Full PC: Raid Dens keeps the reward (event cancelled, no entry of ours). Same Pokemon twice: cancelled too. */
  private static void fullPcAndDuplicate() throws Exception {
    var pc = PokemonDelivery.open(player).pc();
    int added = 0;
    while (pc.getFirstAvailablePosition() != null && added < 3000) { pc.add(PokemonProperties.Companion.parse("rattata level=1", " ", "=").create()); added++; }
    check(pc.getFirstAvailablePosition() == null, "PC filled with " + added + " Pokemon");
    var extra = PokemonProperties.Companion.parse("pidgey level=5", " ", "=").create();
    var full = new RewardPokemonEvent(player, extra);
    RaidPendingRewards.onReward(full);
    check(full.isCanceled(), "full PC cancels the Raid Dens reward event");
    check(RaidPendingRewards.review().stream().noneMatch(l -> l.contains(extra.getUuid().toString())), "full PC creates no entry in our queue");
    var already = PokemonProperties.Companion.parse("pidgey level=5", " ", "=").create();
    pc.remove(pc.iterator().next());
    pc.add(already);
    var again = new RewardPokemonEvent(player, already);
    RaidPendingRewards.onReward(again);
    check(again.isCanceled(), "a Pokemon already in storage cancels the reward event");
    check(RaidPendingRewards.review().stream().noneMatch(l -> l.contains(already.getUuid().toString())), "duplicate creates no entry");
    finish(true);
  }

  /** The PC save is asynchronous: the journal entry must clear within a few seconds, never instantly and never by guessing. */
  private static void proveReward() throws Exception {
    RaidPendingRewards.run();
    if (RaidPendingRewards.review().stream().noneMatch(l -> l.contains(rewardId))) {
      check(true, "reward proven by reading the saved PC back (DELIVERED) after " + waited + " tries");
      check(PokemonDelivery.live(PokemonDelivery.open(player), java.util.UUID.fromString(rewardId)) != null, "Pokemon in the PC");
      step = 9;
      return;
    }
    wait = 10;
    if (++waited > 40) check(false, "reward never proven: " + RaidPendingRewards.review());
  }

  private static void finish(boolean ok) {
    step = -1;
    try {
      Path out = Path.of("raids-smoke-result.txt");
      Files.writeString(out, (ok ? "PASS\n" : "FAIL\n") + REPORT);
    } catch (Exception ignored) { }
    RaidsModule.LOG.info("RAID SMOKE {}\n{}", ok ? "PASS" : "FAIL", REPORT);
    RaidsModule.server.halt(false);
  }
}
