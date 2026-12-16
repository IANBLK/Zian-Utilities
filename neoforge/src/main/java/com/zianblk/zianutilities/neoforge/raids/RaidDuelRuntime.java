package com.zianblk.zianutilities.neoforge.raids;

import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.necro.raid.dens.common.network.packets.RaidChallengePacket;
import com.necro.raid.dens.common.raids.RaidInstance;
import com.necro.raid.dens.common.raids.RaidSession;
import com.necro.raid.dens.common.raids.RaidState;
import com.necro.raid.dens.common.raids.helpers.RaidHelper;
import com.necro.raid.dens.common.raids.helpers.RaidJoinHelper;
import com.necro.raid.dens.common.util.IRaidAccessor;
import com.necro.raid.dens.common.util.RaidUtils;
import com.zianblk.zianutilities.core.raids.AttackFx;
import com.zianblk.zianutilities.core.raids.DuelEngine;
import com.zianblk.zianutilities.core.raids.DuelParams;
import com.zianblk.zianutilities.core.raids.DuelResult;
import com.zianblk.zianutilities.core.raids.PendingBossRestores;
import com.zianblk.zianutilities.core.raids.RaidRewardPolicy;
import com.zianblk.zianutilities.core.raids.RaidTierPolicy;
import com.zianblk.zianutilities.core.raids.SafeSteps;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.breeding.LuckPermsLookup;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * The duel itself: a one-player scripted fight against the raid boss. The boss keeps noAI; this class moves it,
 * telegraphs and lands the area attacks, turns the player hits into Raid Dens damage records and closes the raid
 * through queueStopInstance. It never touches the player inventory, armor or Curios, and it never lets anyone die.
 */
public final class RaidDuelRuntime {
  static final class Duel {
    final UUID id = UUID.randomUUID();
    final UUID player;
    final int tier;
    final DuelParams params;
    final DuelEngine engine;
    final RaidSession session;
    final RaidInstance instance;
    final PokemonEntity boss;
    final UUID raidId;
    final ResourceKey<Level> entryDim;
    final Vec3 entryPos;
    final float yRot, xRot;
    final boolean bossWasInvulnerable;
    final float bossHealthBefore;
    final Vec3 bossHome;
    final float bossYRot;
    final ServerBossEvent bar;
    final float maxHealth;
    final boolean weekly;
    /** The duel is in a Raid Dens arena: Raid Dens brings the player back, so the withdraw does not teleport them itself. */
    final boolean arena;
    Vec3 strikeCenter;
    /** Attack effects: the boss particle (resolved once), what is left of the particle budget of this attack, the half-health cry and the lunge back. */
    net.minecraft.core.particles.ParticleOptions fxParticle;
    int ringPoints = 12;
    boolean cried50;
    Vec3 lungeBack;
    int lungeBackAt;
    AttackFx.Kind attackKind = AttackFx.Kind.AREA;
    int telegraphLeft;
    double telegraphRadius;
    double recorded;
    boolean withdrawing;
    boolean finished;
    /** The extra prizes of this duel's tier or weekly raid, frozen when it starts (a config edit or a rotation mid-duel does not change them). */
    java.util.List<com.zianblk.zianutilities.core.pase.LootTable.Entry> extras = java.util.List.of();
    String extraSource = "";
    /** False for the earlier fights of a Raid Dens adventure: the pass and the extra prizes pay once, on the crystal's own boss. */
    boolean lastFight = true;

    Duel(ServerPlayer p, int tier, DuelParams params, RaidSession session, RaidInstance instance, PokemonEntity boss, UUID raidId, boolean weekly) {
      this.weekly = weekly;
      this.arena = RaidUtils.isRaidDimension(p.level());
      this.player = p.getUUID();
      this.tier = tier;
      this.params = params;
      this.engine = new DuelEngine(params);
      this.session = session;
      this.instance = instance;
      this.boss = boss;
      this.raidId = raidId;
      this.entryDim = p.level().dimension();
      this.entryPos = p.position();
      this.yRot = p.getYRot();
      this.xRot = p.getXRot();
      this.bossWasInvulnerable = boss.isInvulnerable();
      this.bossHealthBefore = boss.getHealth();
      this.bossHome = boss.position();
      this.bossYRot = boss.getYRot();
      this.maxHealth = instance.getMaxHealth();
      this.bar = new ServerBossEvent(Component.literal(boss.getDisplayName().getString()), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);
    }
  }

  private static final Map<UUID, Duel> BY_PLAYER = new HashMap<>();
  private static final Map<UUID, Duel> BY_RAID = new HashMap<>();
  private static final Map<UUID, Long> LAST_BUSY_NOTICE = new HashMap<>();
  private static final Map<UUID, Integer> GRACE = new HashMap<>();
  private static final int GRACE_TICKS = 100;
  private static int ticks;

  private RaidDuelRuntime() {}

  // ---------------------------------------------------------------- events

  public static void install() {
    NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, RaidDuelRuntime::onIncoming);
    NeoForge.EVENT_BUS.addListener(DuelEffects::onJoin);
    NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, RaidDuelRuntime::onPre);
    NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, RaidDuelRuntime::onDeath);
    NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent e) -> {
      if (e.getLevel().isClientSide() || RaidsModule.bosses == null) return;
      UUID id = e.getEntity().getUUID();
      var entry = RaidsModule.bosses.get(id);
      if (entry == null || isDuelBoss(id)) return;
      SafeSteps.guard(() -> {
        applyEntry(e.getEntity(), entry);
        RaidsModule.bosses.remove(id);
        RaidsModule.LOG.info("[ZIAN-AUDIT] raid boss {} restored when it loaded after a shutdown", id);
      }, failure -> RaidsModule.LOG.error("Boss restore on join failed {}", id, failure));
    });
    NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
      if (e.getEntity() instanceof ServerPlayer p && BY_PLAYER.get(p.getUUID()) instanceof Duel d) finish(d, DuelResult.SURRENDERED, false);
      if (e.getEntity() instanceof ServerPlayer p) WeeklyRuntime.onLogout(p.getUUID());
    });
    NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
      if (e.getEntity() instanceof ServerPlayer p && BY_PLAYER.get(p.getUUID()) instanceof Duel d && !d.withdrawing && e.getTo() != d.entryDim)
        finish(d, DuelResult.SURRENDERED, false);
    });
    CobblemonEvents.BATTLE_STARTED_PRE.subscribe(Priority.HIGHEST, event -> {
      for (var p : event.getBattle().getPlayers())
        if (BY_PLAYER.containsKey(p.getUUID())) {
          event.cancel();
          p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.no_battle_in_duel", "No puedes iniciar otra batalla mientras estás en un duelo de raid.")));
          return;
        }
    });
  }

  /** Hit on the boss: the real damage is cancelled and becomes duel damage. Damage on the player: nobody dies. */
  private static void onIncoming(LivingIncomingDamageEvent e) {
    LivingEntity victim = e.getEntity();
    if (victim instanceof ServerPlayer sp) {
      Duel d = BY_PLAYER.get(sp.getUUID());
      if (d == null) {
        if (inGrace(sp) && !e.getSource().is(DamageTypes.GENERIC_KILL) && e.getSource().is(DamageTypeTags.BYPASSES_ARMOR)
            && DuelEngine.isLethal(sp.getHealth() + sp.getAbsorptionAmount(), e.getAmount())) e.setCanceled(true);
        return;
      }
      if (protectedUntilFinish(d)) { e.setCanceled(true); return; }
      DamageSource s = e.getSource();
      if (s.is(DamageTypes.GENERIC_KILL)) return;
      if (s.is(DamageTypeTags.BYPASSES_ARMOR) && d.engine.incomingDamage(sp.getHealth() + sp.getAbsorptionAmount(), e.getAmount())) {
        d.withdrawing = true;
        e.setCanceled(true);
      }
      return;
    }
    if (victim instanceof PokemonEntity boss && boss instanceof IRaidAccessor acc && acc.crd_isRaidBoss()) {
      Duel d = BY_RAID.get(acc.crd_getRaidId());
      if (d == null) return;
      e.setCanceled(true);
      Entity attacker = e.getSource().getEntity();
      if (attacker instanceof ServerPlayer p && p.getUUID().equals(d.player)) hit(d, p, e.getAmount());
    }
  }

  /** After armor and effects: the exact damage. Setting it to zero before health changes is what keeps the totem unspent. */
  private static void onPre(LivingDamageEvent.Pre e) {
    if (!(e.getEntity() instanceof ServerPlayer sp)) return;
    Duel d = BY_PLAYER.get(sp.getUUID());
    if (d == null) {
      if (inGrace(sp) && !e.getSource().is(DamageTypes.GENERIC_KILL) && DuelEngine.isLethal(sp.getHealth() + sp.getAbsorptionAmount(), e.getNewDamage())) e.setNewDamage(0);
      return;
    }
    if (protectedUntilFinish(d)) { e.setNewDamage(0); return; }
    if (e.getSource().is(DamageTypes.GENERIC_KILL)) return;
    if (d.engine.incomingDamage(sp.getHealth() + sp.getAbsorptionAmount(), e.getNewDamage())) {
      d.withdrawing = true;
      e.setNewDamage(0);
    }
  }

  /** Once the duel is decided (lost, won, withdrawing) the player takes no damage until finish() has moved them out. */
  private static boolean protectedUntilFinish(Duel d) {
    return d.withdrawing || d.finished || d.engine.state() == DuelEngine.State.ENDED;
  }

  private static boolean inGrace(ServerPlayer p) {
    Integer until = GRACE.get(p.getUUID());
    if (until == null) return false;
    if (RaidsModule.server == null || RaidsModule.server.getTickCount() > until) { GRACE.remove(p.getUUID()); return false; }
    return true;
  }

  /** Cooldown bypass only with an explicit LuckPerms TRUE: no default for OPs. */
  private static boolean bypassesCooldown(ServerPlayer p) {
    try {
      return LuckPermsLookup.explicit(p, "zianutilities.raid.bypass_cooldown") == LuckPermsLookup.Decision.TRUE;
    } catch (Exception | LinkageError unavailable) {
      return false;
    }
  }

  private static void onDeath(LivingDeathEvent e) {
    if (!(e.getEntity() instanceof ServerPlayer sp)) return;
    Duel d = BY_PLAYER.get(sp.getUUID());
    if (d == null || d.finished) return;
    if (e.getSource().is(DamageTypes.GENERIC_KILL)) {
      d.engine.playerDied();
      return;
    }
    // Safety net only: a death that slipped past both damage hooks. The totem may already be spent at this point.
    e.setCanceled(true);
    sp.setHealth(1.0F);
    d.engine.incomingDamage(0, 1);
    d.withdrawing = true;
  }

  // ---------------------------------------------------------------- start

  /** Called from the mixin at the head of RaidChallengePacket.handle. True means the packet is handled here. */
  public static boolean intercept(RaidChallengePacket packet, ServerPlayer player) {
    try {
      if (!(player.level().getEntity(packet.targetedEntityId()) instanceof PokemonEntity boss)) return pass("target is not a Pokemon entity");
      if (!(boss instanceof IRaidAccessor acc) || !acc.crd_isRaidBoss()) return pass("not a raid boss");
      if (BY_PLAYER.containsKey(player.getUUID())) {
        /* A second press during the duel must not open another one: consumed, with one short notice per 2 seconds. */
        long now = System.currentTimeMillis();
        if (now - LAST_BUSY_NOTICE.getOrDefault(player.getUUID(), 0L) > 2000) {
          LAST_BUSY_NOTICE.put(player.getUUID(), now);
          player.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.err.already_dueling", "Ya estás en un duelo.")));
        }
        return true;
      }
      RaidSession owner = RaidHelper.ACTIVE_RAIDS.get(acc.crd_getRaidId());
      if (owner != null && WeeklyRuntime.owns(owner.boss())) return weekly(player, boss, acc.crd_getRaidId());
      if (!RaidsModule.active()) return false;
      if (acc.crd_getRaidState() == RaidState.FAILED) return pass("state=FAILED");
      if (!RaidJoinHelper.isParticipating(player, false) && RaidUtils.isRaidDimension(player.level())) return pass("raid dimension without participation");
      RaidSession session = RaidHelper.ACTIVE_RAIDS.get(acc.crd_getRaidId());
      if (session == null || session.getActive() == null || session.hasFailed(player)) return pass("no session/instance or player failed");
      int tier = RaidTierPolicy.tierOfOrdinal(session.boss().getTier().ordinal());
      if (!RaidTierPolicy.isDuel(tier, RaidsModule.config.duelFromTier())) return pass("tier " + tier + " is a normal battle");
      String refusal = refusal(player, session, boss, tier, false);
      if (refusal != null) {
        RaidsModule.LOG.debug("Duel refused for {}: {}", player.getGameProfile().getName(), Tr.decS(refusal));
        player.sendSystemMessage(Messages.format(Tr.dec(refusal)));
        return true;
      }
      start(player, session, boss, tier, acc.crd_getRaidId(), RaidsModule.config.paramsFor(tier), false);
    } catch (Exception | LinkageError failure) {
      RaidsModule.LOG.error("Duel could not start; nothing was spent", failure);
      player.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.err.start_failed", "No se pudo iniciar el duelo; no se ha gastado el intento.")));
    }
    return true;
  }

  /** The fixed weekly raid on the pedestal: limits and the waiting line first, then the duel here or Raid Dens' own battle. */
  private static boolean weekly(ServerPlayer player, PokemonEntity boss, UUID raidId) {
    try {
      RaidSession session = RaidHelper.ACTIVE_RAIDS.get(raidId);
      if (session == null) return true;
      switch (WeeklyRuntime.gate(player, session, boss)) {
        case BATTLE -> { return false; }
        case DUEL -> start(player, session, boss, WeeklyRuntime.tier(), raidId, WeeklyRuntime.duelParams(), true);
        case HANDLED -> { }
      }
    } catch (Exception | LinkageError failure) {
      RaidsModule.LOG.error("Weekly duel could not start; nothing was spent", failure);
      SafeSteps.guard(() -> WeeklyRuntime.startFailed(player), f -> RaidsModule.LOG.error("Weekly queue release failed", f));
      player.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.err.start_failed", "No se pudo iniciar el duelo; no se ha gastado el intento.")));
    }
    return true;
  }

  private static boolean pass(String why) {
    RaidsModule.LOG.debug("Duel hook passes the challenge to Raid Dens: {}", why);
    return false;
  }

  /** What the player lacks to start this duel (minimum XP level, armor points), as an encoded text; null when they meet it. Checked before anything is spent. */
  static String requirement(ServerPlayer p, DuelParams params) {
    return switch (com.zianblk.zianutilities.core.raids.DuelRules.missing(params, p.experienceLevel, p.getArmorValue())) {
      case NONE -> null;
      case LEVEL -> Tr.enc("zianutilities.raids.err.min_level", "Necesitas al menos el nivel de experiencia %s para este duelo (tienes %s). No se ha gastado el intento.", params.minPlayerLevel(), p.experienceLevel);
      case ARMOR -> Tr.enc("zianutilities.raids.err.min_armor", "Necesitas al menos %s puntos de armadura para este duelo (tienes %s). No se ha gastado el intento.", params.minArmor(), p.getArmorValue());
    };
  }

  private static String refusal(ServerPlayer p, RaidSession session, PokemonEntity boss, int tier, boolean arrived) {
    if (!UtilitiesPermissions.allows(p, "raid.use", false))
      return Tr.enc("zianutilities.raids.err.no_permission", "No tienes permiso para los duelos de raid.");
    if (BY_PLAYER.containsKey(p.getUUID()))
      return Tr.enc("zianutilities.raids.err.already_dueling", "Ya estás en un duelo.");
    if (BY_RAID.containsKey(session.getRaid()) || !session.getActive().getBattles().isEmpty())
      return Tr.enc("zianutilities.raids.err.raid_busy", "Otro jugador está en duelo con este jefe. Espera tu turno.");
    if (BattleRegistry.getBattleByParticipatingPlayer(p) != null)
      return Tr.enc("zianutilities.raids.err.in_battle", "No puedes iniciar un duelo durante una batalla.");
    if (!arrived && p.distanceTo(boss) > 24)
      return Tr.enc("zianutilities.raids.err.too_far", "Estás demasiado lejos del jefe.");
    if (RaidGenerationFilter.denied(session.boss()))
      return Tr.enc("zianutilities.raids.err.generation_denied", "Este jefe pertenece a una generación desactivada.");
    String need = requirement(p, RaidsModule.config.paramsFor(tier));
    if (need != null) return need;
    /* The next fight of an adventure the player is already in: the wait was checked when they joined (RAID_JOIN). */
    if (session.isAdventure() && session.isPlayerIn(p)) return null;
    long left = RaidsModule.cooldowns.remainingMillis(p.getUUID(), tier, session.getRaid(), System.currentTimeMillis());
    if (left > 0 && !bypassesCooldown(p))
      return Tr.enc("zianutilities.raids.err.cooldown_crystal", "Debes esperar %s para volver a intentar este cristal. Los demás cristales están libres.", RaidCommands.duration(left));
    return null;
  }

  /** What start() changed, so a failed start can put exactly that back. */
  private static final class Undo {
    boolean addedPlayer, removedBar, touchedCooldown, logged, bossEntry;
    long previousCooldownMillis;
  }

  private static void start(ServerPlayer p, RaidSession session, PokemonEntity boss, int tier, UUID raidId, DuelParams params, boolean weekly) throws Exception {
    if (BY_PLAYER.containsKey(p.getUUID()) || BY_RAID.containsKey(raidId)) {
      RaidsModule.LOG.warn("Duel start ignored: the player or the raid already has a duel player={} raid={}", p.getUUID(), raidId);
      return;
    }
    long now = System.currentTimeMillis();
    var log = RaidsModule.log;
    Duel d = null;
    Undo undo = new Undo();
    try {
      if (!session.isPlayerIn(p)) { session.addPlayer(p); undo.addedPlayer = true; }
      d = new Duel(p, tier, params, session, session.getActive(), boss, raidId, weekly);
      if (weekly) {
        var raid = WeeklyRuntime.active;
        if (raid != null) { d.extras = raid.extraRewards(); d.extraSource = "weekly-" + raid.id(); }
      } else if (RaidsModule.config != null) {
        d.extras = RaidsModule.config.extraFor(tier);
        d.extraSource = "tier-" + tier;
      }
      d.lastFight = !session.isAdventure() || session.currentNode() instanceof com.necro.raid.dens.common.raids.adventure.BossNode;
      RaidsModule.bosses.put(boss.getUUID(), new PendingBossRestores.Entry(d.bossWasInvulnerable, d.bossHome.x, d.bossHome.y, d.bossHome.z, d.bossYRot, d.bossHealthBefore));
      undo.bossEntry = true;
      log.started(d.id, p.getUUID(), tier, weekly ? WeeklyRuntime.JOURNAL_PREFIX + raidId : raidId.toString(), String.valueOf(session.boss().getId()), now + params.timeLimitSeconds() * 1000L,
          boss.getUUID(), d.bossWasInvulnerable, d.bossHome.x, d.bossHome.y, d.bossHome.z);
      undo.logged = true;
      if (!weekly && params.cooldownMinutes() > 0 && !bypassesCooldown(p)) {
        undo.previousCooldownMillis = RaidsModule.cooldowns.remainingMillis(p.getUUID(), tier, raidId, now);
        undo.touchedCooldown = true;
        RaidsModule.cooldowns.start(p.getUUID(), tier, raidId, now + params.cooldownMinutes() * 60_000L);
      }
      d.instance.removeFromBossEvent(p);
      undo.removedBar = true;
      boss.setInvulnerable(false);
      d.engine.start();
      if (params.attackAnimations()) DuelFx.animate(boss, AttackFx.cry());
      d.bar.addPlayer(p);
      BY_PLAYER.put(p.getUUID(), d);
      BY_RAID.put(raidId, d);
      p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 40, 10));
      p.connection.send(new ClientboundSetTitleTextPacket(Tr.c("zianutilities.raids.title.start", "¡Duelo!")));
      p.connection.send(new ClientboundSetSubtitleTextPacket(Tr.c("zianutilities.raids.subtitle.start", "Esquiva los ataques y golpea al jefe con tu equipo")));
      if (session.isAdventure()) {
        int phase = session.nodes().indexOf(session.currentNode()) + 1, phases = session.nodes().size();
        p.sendSystemMessage(Messages.format(d.lastFight
            ? Tr.c("zianutilities.raids.msg.phase_boss", "Pelea por fases · fase %s de %s: ¡el jefe del cristal!", phase, phases)
            : Tr.c("zianutilities.raids.msg.phase", "Pelea por fases · fase %s de %s", phase, phases)));
      }
      p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.start", "Duelo iniciado: esquiva las zonas marcadas y golpea al jefe. Tienes %s segundos.", params.timeLimitSeconds())));
      RaidsModule.LOG.info("[ZIAN-AUDIT] raid duel started duel={} player={} tier={} raid={}", d.id, p.getUUID(), tier, raidId);
    } catch (Exception | LinkageError failure) {
      rollbackStart(d, undo, p, tier, raidId, session, now);
      throw failure;
    }
  }

  /**
   * A start that failed half way is closed ABORTED and put back as it was: journal ended, boss restored, the player
   * removed from the Raid Dens session only if we added them, their Raid Dens bar returned, and the previous cooldown
   * (not a blank one) restored.
   */
  private static void rollbackStart(Duel d, Undo undo, ServerPlayer p, int tier, UUID raidId, RaidSession session, long now) {
    BY_PLAYER.remove(p.getUUID());
    BY_RAID.remove(raidId);
    if (d != null) d.finished = true;
    var failures = SafeSteps.runAll(
        () -> { if (d != null) d.bar.removeAllPlayers(); },
        () -> { if (d != null) restoreBossAndEntry(d); },
        () -> { if (d != null && undo.logged) RaidsModule.log.ended(d.id, DuelResult.ABORTED, 0); },
        () -> {
          if (!undo.touchedCooldown) return;
          if (undo.previousCooldownMillis > 0) RaidsModule.cooldowns.start(p.getUUID(), tier, raidId, now + undo.previousCooldownMillis);
          else RaidsModule.cooldowns.reset(p.getUUID(), tier, raidId);
        },
        () -> { if (undo.removedBar) session.getActive().addToBossEvent(p); },
        () -> { if (undo.addedPlayer) session.removePlayer(p); });
    failures.forEach(f -> RaidsModule.LOG.error("Duel start rollback step failed raid={}", raidId, f));
  }

  private static boolean isDuelBoss(UUID entity) {
    for (Duel d : BY_PLAYER.values()) if (d.boss.getUUID().equals(entity)) return true;
    return false;
  }

  private static void applyEntry(Entity boss, PendingBossRestores.Entry e) {
    boss.setInvulnerable(e.invulnerable());
    boss.moveTo(e.x(), e.y(), e.z(), e.yRot(), 0);
    if (e.healthBefore() > 0 && boss instanceof LivingEntity living && living.isAlive()) living.setHealth(Math.min(e.healthBefore(), living.getMaxHealth()));
  }

  /** Boss goes back to the exact state and place it had before the duel, and its pending entry is closed. */
  private static void restoreBossAndEntry(Duel d) throws java.io.IOException {
    restoreBoss(d);
    if (RaidsModule.bosses != null) RaidsModule.bosses.remove(d.boss.getUUID());
  }

  /** Boss goes back to the exact state and place it had before the duel. */
  private static void restoreBoss(Duel d) {
    d.boss.setInvulnerable(d.bossWasInvulnerable);
    if (d.boss.isAlive() && !d.boss.isRemoved()) d.boss.setHealth(Math.min(d.bossHealthBefore, d.boss.getMaxHealth()));
    if (d.boss.isAlive() && !d.boss.isRemoved()) d.boss.moveTo(d.bossHome.x, d.bossHome.y, d.bossHome.z, d.bossYRot, 0);
  }

  // ---------------------------------------------------------------- automatic start in the arena

  /** raid + player already tried (a refused or failed start is not retried every tick), and the tick at which an arrival was first seen. */
  private static final java.util.Set<String> AUTO_TRIED = new java.util.HashSet<>();
  private static final Map<String, Integer> AUTO_SEEN = new HashMap<>();

  /**
   * A player who has just arrived in the arena of a duel raid (a natural den of duel tier, or the weekly crystal in DUEL
   * mode) starts the duel a tick later, without pressing the boss. It goes through the same refusal checks and start()
   * as the challenge, so nothing changes in what is spent. Off when this Raid Dens lacks the members it needs (WeeklyCrystal.missing).
   */
  private static void autoStart() {
    if (RaidHelper.ACTIVE_RAIDS.isEmpty() || RaidsModule.server == null || WeeklyCrystal.missing == null || !WeeklyCrystal.missing.isEmpty()) {
      if (!AUTO_TRIED.isEmpty() || !AUTO_SEEN.isEmpty()) { AUTO_TRIED.clear(); AUTO_SEEN.clear(); }
      return;
    }
    int now = RaidsModule.server.getTickCount();
    if (now % 200 == 0) {
      AUTO_TRIED.removeIf(k -> !RaidHelper.ACTIVE_RAIDS.containsKey(UUID.fromString(k.substring(0, 36))));
      AUTO_SEEN.keySet().removeIf(k -> !RaidHelper.ACTIVE_RAIDS.containsKey(UUID.fromString(k.substring(0, 36))));
    }
    for (RaidSession session : new ArrayList<>(RaidHelper.ACTIVE_RAIDS.values())) {
      if (session.isFinished() || session.getActive() == null || session.getActive().getBossEntity() == null) continue;
      boolean weekly = WeeklyBossFactory.isWeekly(session.boss());
      if (weekly ? !(WeeklyRuntime.ready() && WeeklyRuntime.crystalMode() && WeeklyRuntime.duelMode(session.boss())) : !(RaidsModule.active() && isDuelTier(session.boss()))) continue;
      if (BY_RAID.containsKey(session.getRaid())) continue;
      for (ServerPlayer p : new ArrayList<>(session.activePlayers())) {
        if (!RaidUtils.isRaidDimension(p.level()) || BY_PLAYER.containsKey(p.getUUID()) || session.hasFailed(p)) continue;
        String key = session.getRaid() + ":" + p.getUUID();
        if (AUTO_TRIED.contains(key)) continue;
        int seen = AUTO_SEEN.computeIfAbsent(key, k -> now);
        if (now <= seen) continue;
        AUTO_TRIED.add(key);
        autoStartOne(p, session, weekly);
        break;
      }
    }
  }

  private static boolean isDuelTier(com.necro.raid.dens.common.data.raid.RaidBoss boss) {
    return RaidTierPolicy.isDuel(RaidTierPolicy.tierOfOrdinal(boss.getTier().ordinal()), RaidsModule.config.duelFromTier());
  }

  private static void autoStartOne(ServerPlayer p, RaidSession session, boolean weekly) {
    PokemonEntity boss = session.getActive().getBossEntity();
    try {
      if (weekly) {
        weekly(p, boss, session.getRaid());
        /* Refused or failed before the duel existed: nothing was spent, Raid Dens brings the player back out. */
        if (!BY_PLAYER.containsKey(p.getUUID())) session.getActive().queueStopInstance(false);
        return;
      }
      int tier = RaidTierPolicy.tierOfOrdinal(session.boss().getTier().ordinal());
      String refusal = refusal(p, session, boss, tier, true);
      if (refusal != null) {
        p.sendSystemMessage(Messages.format(Tr.dec(refusal)));
        RaidsModule.LOG.info("[ZIAN-AUDIT] automatic duel start refused for {}: {}", p.getUUID(), Tr.decS(refusal));
        return;
      }
      start(p, session, boss, tier, session.getRaid(), RaidsModule.config.paramsFor(tier), false);
    } catch (Exception | LinkageError failure) {
      RaidsModule.LOG.error("Automatic duel start failed; nothing was spent", failure);
      p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.err.start_failed", "No se pudo iniciar el duelo; no se ha gastado el intento.")));
    }
  }

  /** Before the player is let into a den of duel tier (RAID_JOIN): what would stop the duel is said now, while nothing has been spent. Null = nothing stops it. */
  static net.minecraft.network.chat.Component joinRefusal(ServerPlayer p, com.necro.raid.dens.common.data.raid.RaidBoss boss, boolean host) {
    if (!RaidsModule.active() || WeeklyBossFactory.isWeekly(boss) || !isDuelTier(boss)) return null;
    int tier = RaidTierPolicy.tierOfOrdinal(boss.getTier().ordinal());
    if (!host) return Tr.c("zianutilities.raids.err.raid_busy", "Otro jugador está en duelo con este jefe. Espera tu turno.");
    if (!UtilitiesPermissions.allows(p, "raid.use", false)) return Tr.c("zianutilities.raids.err.no_permission", "No tienes permiso para los duelos de raid.");
    if (BY_PLAYER.containsKey(p.getUUID())) return Tr.c("zianutilities.raids.err.already_dueling", "Ya estás en un duelo.");
    String need = requirement(p, RaidsModule.config.paramsFor(tier));
    if (need != null) return Tr.dec(need);
    /* RAID_JOIN does not say which crystal: the host is standing at it, so the nearest crystal with this boss is the one. refusal() checks again before the duel. */
    long now = System.currentTimeMillis();
    if (bypassesCooldown(p)) return null;
    long left = RaidsModule.cooldowns.tierWide(p.getUUID(), tier, now) ? RaidsModule.cooldowns.remainingMillis(p.getUUID(), tier, now) : 0;
    UUID crystal = nearestCrystal(p, boss);
    if (crystal != null) left = Math.max(left, RaidsModule.cooldowns.remainingMillis(p.getUUID(), tier, crystal, now));
    return left > 0 ? Tr.c("zianutilities.raids.err.cooldown_crystal", "Debes esperar %s para volver a intentar este cristal. Los demás cristales están libres.", RaidCommands.duration(left)) : null;
  }

  /** The Raid Dens crystal with this boss closest to the player within 6 blocks, or null. */
  private static UUID nearestCrystal(ServerPlayer p, com.necro.raid.dens.common.data.raid.RaidBoss boss) {
    UUID best = null;
    double bestDist = Double.MAX_VALUE;
    for (var pos : net.minecraft.core.BlockPos.betweenClosed(p.blockPosition().offset(-6, -6, -6), p.blockPosition().offset(6, 6, 6))) {
      if (!(p.level().getBlockEntity(pos) instanceof com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity c) || c.getRaidBoss() == null || !c.getRaidBoss().getId().equals(boss.getId())) continue;
      double d = pos.distSqr(p.blockPosition());
      if (d < bestDist) { bestDist = d; best = c.getUuid(); }
    }
    return best;
  }

  // ---------------------------------------------------------------- tick

  static void tick() {
    DuelEffects.tick();
    SafeSteps.guard(RaidDuelRuntime::autoStart, failure -> RaidsModule.LOG.error("Automatic duel start failed", failure));
    if (BY_PLAYER.isEmpty()) return;
    ticks++;
    for (Duel d : new ArrayList<>(BY_PLAYER.values())) {
      if (d.finished) continue;
      SafeSteps.guard(() -> tickOne(d), failure -> {
        RaidsModule.LOG.error("Duel tick failed; closing it as ABORTED without spending the attempt duel={}", d.id, failure);
        finish(d, DuelResult.ABORTED, true);
      });
    }
  }

  private static void tickOne(Duel d) {
    ServerPlayer p = RaidsModule.server.getPlayerList().getPlayer(d.player);
    if (p == null) { finish(d, DuelResult.SURRENDERED, false); return; }
    if (d.engine.state() == DuelEngine.State.ENDED) { finish(d, d.engine.result(), false); return; }
    if (d.boss.isRemoved() || !d.boss.isAlive()) { finish(d, DuelResult.ABORTED, true); return; }
    if (p.level().dimension() != d.entryDim || p.distanceTo(d.boss) > 64) { finish(d, DuelResult.SURRENDERED, false); return; }
    for (var event : d.engine.tick()) {
      if (event instanceof DuelEngine.Telegraph t) telegraph(d, p, t);
      else if (event instanceof DuelEngine.Strike s) strike(d, p, s);
    }
    if (d.telegraphLeft > 0) {
      d.telegraphLeft--;
      /* With the attack animations the ring is redrawn every 4 ticks inside the particle budget of the attack and the boss keeps facing the player. */
      if (d.params.attackAnimations()) {
        if (d.telegraphLeft % 4 == 0) ring(d);
        if (d.telegraphLeft % 5 == 0) face(d, p);
      } else if (ticks % 3 == 0) ring(d);
    }
    if (d.lungeBack != null && ticks >= d.lungeBackAt) returnFromLunge(d);
    if (ticks % 10 == 0) updateBar(d);
    /* Raid Dens puts its own bar back on the player now and then; the duel has its own, so it goes again. */
    if (d.arena && ticks % 20 == 0) d.instance.removeFromBossEvent(p);
    if (d.engine.state() == DuelEngine.State.ENDED) finish(d, d.engine.result(), false);
  }

  private static void telegraph(Duel d, ServerPlayer p, DuelEngine.Telegraph t) {
    ServerLevel level = (ServerLevel) p.level();
    Vec3 target = p.position();
    Vec3 away = d.boss.position().subtract(target);
    Vec3 dir = away.horizontalDistanceSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : new Vec3(away.x, 0, away.z).normalize();
    if (away.horizontalDistance() > 7) d.boss.moveTo(target.x + dir.x * 4, target.y, target.z + dir.z * 4);
    returnFromLunge(d);
    face(d, p);
    d.attackKind = AttackFx.kindOf(t.attackNo());
    d.ringPoints = AttackFx.ringPoints(t.delayTicks());
    if (d.params.attackAnimations()) DuelFx.animate(d.boss, AttackFx.animations(d.attackKind));
    d.strikeCenter = target;
    d.telegraphLeft = t.delayTicks();
    d.telegraphRadius = t.radius();
    level.playSound(null, target.x, target.y, target.z, SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.HOSTILE, 1.0F, 1.0F);
    ring(d);
  }

  private static void face(Duel d, ServerPlayer p) {
    d.boss.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, p.getEyePosition());
    d.boss.setYHeadRot(d.boss.getYRot());
    d.boss.setYBodyRot(d.boss.getYRot());
  }

  /** The melee lunge ends a few ticks after the strike: the boss goes back to where it was. */
  private static void returnFromLunge(Duel d) {
    Vec3 back = d.lungeBack;
    d.lungeBack = null;
    if (back != null && d.boss.isAlive() && !d.boss.isRemoved()) d.boss.moveTo(back.x, back.y, back.z, d.boss.getYRot(), d.boss.getXRot());
  }

  private static void ring(Duel d) {
    if (d.strikeCenter == null || !(d.boss.level() instanceof ServerLevel level)) return;
    if (d.params.attackAnimations()) {
      int count = d.ringPoints;
      if (d.fxParticle == null) d.fxParticle = DuelFx.particleOf(d.boss);
      var watchers = DuelFx.watchers(level, d.strikeCenter);
      if (watchers.isEmpty()) return;
      for (int i = 0; i < count; i++) {
        double a = Math.PI * 2 * i / count;
        DuelFx.particle(level, watchers, d.fxParticle, d.strikeCenter.x + Math.cos(a) * d.telegraphRadius, d.strikeCenter.y + 0.1, d.strikeCenter.z + Math.sin(a) * d.telegraphRadius, 1, 0);
      }
      return;
    }
    int points = Math.max(12, (int) (d.telegraphRadius * 8));
    for (int i = 0; i < points; i++) {
      double a = Math.PI * 2 * i / points;
      level.sendParticles(ParticleTypes.FLAME, d.strikeCenter.x + Math.cos(a) * d.telegraphRadius, d.strikeCenter.y + 0.1, d.strikeCenter.z + Math.sin(a) * d.telegraphRadius, 1, 0, 0, 0, 0);
    }
  }

  static final net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> RAID_BOSS_DAMAGE = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DAMAGE_TYPE, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("zianutilities", "raid_boss"));

  private static void strike(Duel d, ServerPlayer p, DuelEngine.Strike s) {
    Vec3 c = d.strikeCenter;
    d.strikeCenter = null;
    d.telegraphLeft = 0;
    if (c == null || !(p.level() instanceof ServerLevel level)) return;
    level.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y + 0.5, c.z, 6, s.radius() / 3, 0.2, s.radius() / 3, 0);
    if (d.params.attackAnimations()) SafeSteps.guard(() -> strikeFx(d, p, level, c, s.radius()), failure -> RaidsModule.LOG.warn("Duel strike effects failed", failure));
    level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.0F, 1.2F);
    double dx = p.getX() - c.x, dz = p.getZ() - c.z;
    boolean reached = dx * dx + dz * dz <= s.radius() * s.radius() && Math.abs(p.getY() - c.y) < 3.0;
    float before = p.getHealth();
    boolean hurt = false;
    float damage = (float) s.damage();
    /* Creative and spectator players take nothing, as with any mob. */
    if (reached && !p.isCreative() && !p.isSpectator()) {
      /* Raid Dens (player_invulnerability) refuses every damage to a player in its dimension unless the source bypasses invulnerability.
         The duel's own damage has its own type (zianutilities:raid_boss, tagged bypasses_invulnerability and bypasses_armor), with the armor applied here,
         so nothing else of Raid Dens becomes able to hurt the player. */
      var type = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE).getHolderOrThrow(RAID_BOSS_DAMAGE);
      var source = new net.minecraft.world.damagesource.DamageSource(type, d.boss, d.boss);
      damage = net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(p, damage, source, (float) p.getArmorValue(), (float) p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS));
      /* A lethal hit is stopped by a totem if the player carries one (the tag bypasses_invulnerability makes vanilla skip it, so it is asked for here with a plain mob attack). */
      /* The armor wears as with any mob hit (bypasses_armor skips vanilla's wear): same amount and NeoForge armor-hurt event as LivingEntity.doHurtEquipment. */
      net.neoforged.neoforge.common.CommonHooks.onArmorHurt(source, ARMOR_SLOTS, Math.max(1.0F, (float) s.damage() / 4.0F), p);
      if (!totemSaves(p, level.damageSources().mobAttack(d.boss), damage)) hurt = p.hurt(source, damage);
      else RaidsModule.LOG.info("[ZIAN-AUDIT] duel attack {} stopped by a totem of undying player={}", s.attackNo(), p.getUUID());
    }
    var line = "[ZIAN-AUDIT] duel attack {} center={} radius={} distance={} reached={} damage={} applied={} health {} -> {}";
    if (reached) RaidsModule.LOG.info(line, s.attackNo(), c, s.radius(), Math.sqrt(dx * dx + dz * dz), reached, damage, hurt, before, p.getHealth());
    else RaidsModule.LOG.debug(line, s.attackNo(), c, s.radius(), Math.sqrt(dx * dx + dz * dz), reached, damage, hurt, before, p.getHealth());
  }

  private static final net.minecraft.world.entity.EquipmentSlot[] ARMOR_SLOTS = {net.minecraft.world.entity.EquipmentSlot.FEET, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.HEAD};

  private static java.lang.reflect.Method totemMethod;
  private static boolean totemMissing;

  /** True when the hit would kill (damage >= health + absorption) and the player's totem of undying took it (vanilla's own totem check, which consumes the totem and keeps the player alive). */
  static boolean totemSaves(ServerPlayer p, DamageSource source, float damage) {
    if (totemMissing || damage < p.getHealth() + p.getAbsorptionAmount()) return false;
    try {
      if (totemMethod == null) {
        totemMethod = net.minecraft.world.entity.LivingEntity.class.getDeclaredMethod("checkTotemDeathProtection", DamageSource.class);
        totemMethod.setAccessible(true);
      }
      return (boolean) totemMethod.invoke(p, source);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      totemMissing = true;
      RaidsModule.LOG.warn("The totem check of the duel is not available ({}); a lethal hit withdraws the player as before (logged once)", unavailable.toString());
      return false;
    }
  }

  /** The burst of the boss type at the zone (inside the budget of the attack) and, for a melee attack, the short lunge toward it. */
  private static void strikeFx(Duel d, ServerPlayer p, ServerLevel level, Vec3 c, double radius) {
    int count = AttackFx.BURST;
    {
      if (d.fxParticle == null) d.fxParticle = DuelFx.particleOf(d.boss);
      var watchers = DuelFx.watchers(level, c);
      if (!watchers.isEmpty()) DuelFx.particle(level, watchers, d.fxParticle, c.x, c.y + 0.4, c.z, count, radius / 2);
    }
    if (d.attackKind != AttackFx.Kind.MELEE || d.lungeBack != null) return;
    Vec3 to = DuelFx.lungeEnd(d.boss, d.bossHome, c, p, 2.5, 6.0);
    if (to == null) return;
    d.lungeBack = d.boss.position();
    d.lungeBackAt = ticks + 8;
    d.boss.moveTo(to.x, to.y, to.z, d.boss.getYRot(), d.boss.getXRot());
  }

  private static void hit(Duel d, ServerPlayer p, float rawDamage) {
    double before = d.engine.bossHpFraction();
    double applied = d.engine.hit(rawDamage);
    if (applied <= 0) return;
    /* The real hit is cancelled, so vanilla skips the weapon wear and the red hurt flash: both are done here as in Player.attack. */
    SafeSteps.guard(() -> {
      net.minecraft.world.item.ItemStack weapon = p.getMainHandItem();
      if (!weapon.isEmpty() && weapon.hurtEnemy(d.boss, p)) weapon.postHurtEnemy(d.boss, p);
      if (p.level() instanceof ServerLevel level) level.broadcastDamageEvent(d.boss, level.damageSources().playerAttack(p));
    }, failure -> RaidsModule.LOG.warn("Duel hit feedback failed", failure));
    if (d.params.attackAnimations() && !d.cried50 && AttackFx.crossedHalf(before, d.engine.bossHpFraction())) {
      d.cried50 = true;
      DuelFx.animate(d.boss, AttackFx.cry());
    }
    double target = d.engine.state() == DuelEngine.State.ENDED && d.engine.result() == DuelResult.WON ? 1.0 : d.engine.dealtRatio();
    double add = Math.max(0, target - d.recorded);
    d.recorded = target;
    d.session.getDamageRecord(p).addDamage((float) (add * d.maxHealth));
    updateBar(d);
    SafeSteps.guard(() -> DuelEffects.hit(d.boss, p, applied, d.params.bossHealth(), d.engine.bossHpFraction(), d.engine.state() == DuelEngine.State.ENDED), failure -> RaidsModule.LOG.error("Duel hit effects failed", failure));
  }

  private static void updateBar(Duel d) {
    d.bar.setProgress((float) Math.max(0, Math.min(1, d.engine.bossHpFraction())));
    int secs = d.engine.ticksLeft() / 20;
    d.bar.setName(Component.literal(d.boss.getDisplayName().getString() + "  " + (int) Math.ceil(d.engine.bossHpFraction() * 100) + "%  " + (secs / 60) + ":" + String.format("%02d", secs % 60)));
  }

  // ---------------------------------------------------------------- finish

  /**
   * Closes a duel. refund releases the cooldown (server crash, admin cancel); otherwise the attempt stays spent.
   * Every step runs in its own try, boss first, so one failure never leaves the boss changed or the raid open.
   */
  static void finish(Duel d, DuelResult result, boolean refund) {
    if (d.finished) return;
    d.finished = true;
    BY_PLAYER.remove(d.player);
    BY_RAID.remove(d.raidId);
    ServerPlayer p = RaidsModule.server == null ? null : RaidsModule.server.getPlayerList().getPlayer(d.player);
    double ratio = d.engine.dealtRatio();
    double need = 0;
    try {
      Float required = d.session.boss().getRequiredDamage();
      need = required == null ? 0 : required;
    } catch (Throwable unreadable) {
      RaidsModule.LOG.error("requiredDamage unreadable duel={}", d.id, unreadable);
    }
    final double required = need;
    boolean success = RaidRewardPolicy.closeAsSuccess(result, ratio, required);
    var failures = SafeSteps.runAll(
        () -> restoreBossAndEntry(d),
        () -> d.bar.removeAllPlayers(),
        () -> RaidsModule.log.ended(d.id, result, ratio),
        () -> { if (refund && !d.weekly) RaidsModule.cooldowns.reset(d.player, d.tier, d.raidId); },
        () -> {
          if (success && p != null && result == DuelResult.WON) {
            double missing = Math.max(0, 1.0 - d.recorded);
            if (missing > 0) d.session.getDamageRecord(p).addDamage((float) (missing * d.maxHealth));
          }
        },
        () -> d.instance.queueStopInstance(success),
        () -> { if (d.weekly) WeeklyRuntime.onDuelFinished(d.player, success, refund); },
        () -> { if (result == DuelResult.WON && d.lastFight) com.zianblk.zianutilities.neoforge.pase.PaseApi.raidWon(d.player, d.weekly); },
        () -> { if (success && d.lastFight && !d.extras.isEmpty()) com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.award(d.player, d.extraSource, d.tier, "duel-" + d.id, d.extras); },
        () -> { if (p != null) notifyEnd(d, p, result, success); });
    failures.forEach(f -> RaidsModule.LOG.error("Duel close step failed duel={}", d.id, f));
    RaidsModule.LOG.info("[ZIAN-AUDIT] raid duel ended duel={} player={} result={} ratio={} required={} success={} refund={} failures={}", d.id, d.player, result, ratio, required, success, refund, failures.size());
  }

  private static void notifyEnd(Duel d, ServerPlayer p, DuelResult result, boolean success) {
    if (d.engine.lethalCapped()) {
      ServerLevel home = d.arena ? null : RaidsModule.server.getLevel(d.entryDim);
      if (home != null && p.isAlive()) p.teleportTo(home, d.entryPos.x, d.entryPos.y, d.entryPos.z, d.yRot, d.xRot);
      p.clearFire();
      p.resetFallDistance();
      for (MobEffectInstance effect : new ArrayList<>(p.getActiveEffects()))
        if (effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) p.removeEffect(effect.getEffect());
      GRACE.put(p.getUUID(), RaidsModule.server.getTickCount() + GRACE_TICKS);
      p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 70, 20));
      p.connection.send(new ClientboundSetTitleTextPacket(Tr.c("zianutilities.raids.title.withdraw", "Tu derrota era inminente...")));
      p.connection.send(new ClientboundSetSubtitleTextPacket(Tr.c("zianutilities.raids.subtitle.withdraw", "Te retiras del combate para luchar otro día")));
      p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.withdraw", "Tu derrota era inminente... Te retiras del combate para luchar otro día. Vuelve a intentarlo en otra ocasión.")));
      if (success)
        p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.withdraw_reward", "Como llegaste al daño mínimo, aun así ganas tu recompensa.")));
      return;
    }
    switch (result) {
      case WON -> {
        p.connection.send(new ClientboundSetTitleTextPacket(Tr.c("zianutilities.raids.title.won", "¡Victoria!")));
        p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.won", "¡Has derrotado al jefe!")));
      }
      case TIMEOUT -> {
        p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.timeout", "Se acabó el tiempo.")));
        rewardNote(p, success);
      }
      case SURRENDERED, LOST -> {
        p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.lost", "Has perdido el duelo.")));
        rewardNote(p, success);
      }
      case ABORTED -> p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.aborted", "El duelo se ha cancelado.")));
    }
  }

  private static void rewardNote(ServerPlayer p, boolean success) {
    if (success) p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.reward_note", "Llegaste al daño mínimo: ganas tu recompensa.")));
  }

  // ---------------------------------------------------------------- recovery and admin

  /**
   * Duels still open in the journal were cut by a crash: they close as ABORTED and the cooldown is released. Bosses
   * still waiting in pending-bosses are restored now if loaded, and otherwise the moment they load (EntityJoinLevelEvent).
   */
  static void recover() throws Exception {
    for (var open : RaidsModule.log.unfinished().values()) {
      RaidsModule.log.ended(open.duelId(), DuelResult.ABORTED, 0);
      if (!open.raidId().startsWith(WeeklyRuntime.JOURNAL_PREFIX)) {
        try { RaidsModule.cooldowns.reset(open.player(), open.tier(), java.util.UUID.fromString(open.raidId())); }
        catch (IllegalArgumentException bad) { RaidsModule.LOG.error("[ZIAN-AUDIT] raid duel {} has a bad raid id '{}' in the journal; its cooldown was left as it is", open.duelId(), open.raidId(), bad); }
      }
      RaidsModule.LOG.warn("[ZIAN-AUDIT] raid duel {} of {} was cut by a shutdown: closed as ABORTED, cooldown released", open.duelId(), open.player());
    }
    for (var pending : RaidsModule.bosses.all().entrySet())
      for (ServerLevel level : RaidsModule.server.getAllLevels()) {
        Entity boss = level.getEntity(pending.getKey());
        if (boss == null) continue;
        applyEntry(boss, pending.getValue());
        RaidsModule.bosses.remove(pending.getKey());
        RaidsModule.LOG.warn("[ZIAN-AUDIT] raid boss {} restored at startup", pending.getKey());
        break;
      }
    if (!RaidsModule.bosses.all().isEmpty())
      RaidsModule.LOG.warn("{} raid boss(es) not loaded yet: they are restored when they load", RaidsModule.bosses.all().size());
  }

  static void abortAll() {
    for (Duel d : new ArrayList<>(BY_PLAYER.values())) {
      d.finished = true;
      var failures = SafeSteps.runAll(
          () -> d.bar.removeAllPlayers(),
          () -> restoreBossAndEntry(d),
          () -> RaidsModule.log.ended(d.id, DuelResult.ABORTED, d.engine.dealtRatio()),
          () -> { if (!d.weekly) RaidsModule.cooldowns.reset(d.player, d.tier, d.raidId); });
      failures.forEach(f -> RaidsModule.LOG.error("Duel abort on shutdown failed duel={}", d.id, f));
    }
    BY_PLAYER.clear();
    BY_RAID.clear();
    GRACE.clear();
    DuelEffects.clear();
  }

  static boolean cancel(UUID player) {
    Duel d = BY_PLAYER.get(player);
    if (d == null) return false;
    d.engine.abort();
    finish(d, DuelResult.ABORTED, true);
    return true;
  }

  static boolean inDuel(UUID player) { return BY_PLAYER.containsKey(player); }

  /** Boss health fraction left in the player's duel, -1 when there is none (the server smoke reads it). */
  static double bossHpFraction(UUID player) {
    Duel d = BY_PLAYER.get(player);
    return d == null ? -1 : d.engine.bossHpFraction();
  }

  /** The id of the player's duel (null if none), and how many duels and boss bars players are in (the server smoke reads them). */
  static UUID duelId(UUID player) {
    Duel d = BY_PLAYER.get(player);
    return d == null ? null : d.id;
  }

  static int duelCount() { return BY_PLAYER.size(); }

  static int barPlayers(UUID player) {
    Duel d = BY_PLAYER.get(player);
    return d == null ? -1 : d.bar.getPlayers().size();
  }
}
