package com.zianblk.zianutilities.neoforge.raids;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.net.messages.client.animation.PlayPosableAnimationPacket;
import com.zianblk.zianutilities.core.raids.AttackFx;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * The look of the boss attacks: Cobblemon animations, a lunge and particles of the boss type. All of it is cosmetic and best effort (a failure here never ends
 * a duel), sent only to players closer than {@link AttackFx#RANGE} blocks, with a fixed number of particles per attack and nothing every tick without a limit.
 */
final class DuelFx {
  private static boolean warned;

  private DuelFx() {}

  private static List<ServerPlayer> near(ServerLevel level, Vec3 at) {
    double max = AttackFx.RANGE * AttackFx.RANGE;
    return level.players().stream().filter(p -> p.distanceToSqr(at) <= max).toList();
  }

  /** Asks the clients near the boss for the first animation of the chain its model has. */
  static void animate(PokemonEntity boss, List<String> chain) {
    try {
      if (!(boss.level() instanceof ServerLevel level)) return;
      var players = near(level, boss.position());
      if (!players.isEmpty()) new PlayPosableAnimationPacket(boss.getId(), new LinkedHashSet<>(chain), List.of()).sendToPlayers(players);
    } catch (RuntimeException | LinkageError failure) {
      warn(failure);
    }
  }

  /** The particle of the main type of the boss; the default one when the type is unknown or not a simple particle. */
  static ParticleOptions particleOf(PokemonEntity boss) {
    String type = null;
    try {
      type = boss.getPokemon().getPrimaryType().getName();
    } catch (RuntimeException | LinkageError unknown) {
      warn(unknown);
    }
    ResourceLocation id = ResourceLocation.tryParse(AttackFx.particleFor(type));
    var found = id == null ? null : BuiltInRegistries.PARTICLE_TYPE.get(id);
    return found instanceof SimpleParticleType simple ? simple : ParticleTypes.CRIT;
  }

  /** One particle at a point for every player in range; returns how many were sent (the caller keeps the budget of the attack). */
  static int particle(ServerLevel level, List<ServerPlayer> players, ParticleOptions options, double x, double y, double z, int count, double spread) {
    for (ServerPlayer p : players) level.sendParticles(p, options, true, x, y, z, count, spread, spread / 2, spread, 0.02);
    return count;
  }

  static List<ServerPlayer> watchers(ServerLevel level, Vec3 at) { return near(level, at); }

  /**
   * Where a lunge toward {@code target} ends: up to {@code reach} blocks from the boss, never closer than a body width and a block to the player,
   * never more than {@code leash} blocks from its home (the arena), on solid ground and with room for its body and nobody inside it. Null when it cannot.
   */
  static Vec3 lungeEnd(PokemonEntity boss, Vec3 home, Vec3 target, Player player, double reach, double leash) {
    Vec3 from = boss.position();
    Vec3 away = new Vec3(target.x - from.x, 0, target.z - from.z);
    double dist = away.length();
    double gap = boss.getBbWidth() / 2 + 1.0;
    double go = Math.min(reach, dist - gap);
    if (go < 0.4 || dist < 1.0E-3) return null;
    Vec3 to = from.add(away.scale(go / dist));
    if (to.distanceTo(home) > leash) return null;
    var level = boss.level();
    var moved = boss.getBoundingBox().move(to.subtract(from));
    if (!level.noCollision(boss, moved)) return null;
    /* A wall between the boss and the zone: the body fits at the end but the way there is blocked. */
    if (level.clip(new net.minecraft.world.level.ClipContext(from.add(0, 0.5, 0), to.add(0, 0.5, 0), net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, boss)).getType() != net.minecraft.world.phys.HitResult.Type.MISS) return null;
    if (level.getBlockState(BlockPos.containing(to.x, to.y - 0.5, to.z)).isAir()) return null;
    if (!level.getEntitiesOfClass(Player.class, moved.inflate(0.4)).isEmpty()) return null;
    return to;
  }

  private static void warn(Throwable failure) {
    if (warned) return;
    warned = true;
    RaidsModule.LOG.warn("Duel attack effects are not available ({}); duels continue without them (logged once)", failure.toString());
  }
}
