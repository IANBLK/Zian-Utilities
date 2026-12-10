package com.zianblk.zianutilities.neoforge.raids;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.zianblk.zianutilities.core.raids.DuelVisuals;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/**
 * What a duel hit looks like. The real damage is cancelled (the duel owns the boss health), so the hurt flash, sound,
 * particles, knockback, the entity health and a short-lived floating number are done here.
 */
final class DuelEffects {
  /** Tag of every damage number: one that comes back from disk (the server stopped within its second of life) is never let in. */
  static final String TAG = "zianutilities_dmg";
  private static final int NUMBER_TICKS = 24;
  private static int lastVetoWarn = -100_000;
  /** A glyph is 0.2 blocks tall at scale 1; raid bosses are big, so the number is made a little larger to be read from where the player stands. */
  private static final float NUMBER_SCALE = 2.0F;
  private static final List<Number> NUMBERS = new ArrayList<>();
  private static int ticks;

  private record Number(Entity entity, int until) {}

  private DuelEffects() {}

  static void hit(PokemonEntity boss, ServerPlayer attacker, double removedFraction, double bossHealth, double hpFraction, boolean win) {
    if (!(boss.level() instanceof ServerLevel level) || !boss.isAlive()) return;
    double x = boss.getX(), y = boss.getY() + boss.getBbHeight() * 0.6, z = boss.getZ();
    level.broadcastEntityEvent(boss, (byte) 2);
    boss.setHealth(DuelVisuals.visibleHealth(boss.getMaxHealth(), hpFraction));
    boss.knockback(0.25, attacker.getX() - x, attacker.getZ() - z);
    boss.hurtMarked = true;
    level.playSound(null, x, y, z, win ? SoundEvents.PLAYER_ATTACK_CRIT : SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1.0F, 1.0F);
    level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, x, y, z, 4, 0.25, 0.25, 0.25, 0.1);
    level.sendParticles(ParticleTypes.CRIT, x, y, z, 8, 0.3, 0.3, 0.3, 0.2);
    /* Between the player and the boss, at the height of the player's eyes: in front of the boss body and inside the view of whoever hit it. */
    double dx = attacker.getX() - x, dz = attacker.getZ() - z, len = Math.max(1.0E-3, Math.sqrt(dx * dx + dz * dz));
    double out = Math.max(0.5, Math.min(boss.getBbWidth() * 0.5 + 0.4, len * 0.6));
    number(level, x + dx / len * out + (level.random.nextDouble() - 0.5) * 0.8, attacker.getEyeY() + 0.1 + level.random.nextDouble() * 0.5, z + dz / len * out, DuelVisuals.damageText(removedFraction, bossHealth));
  }

  /** A text_display entity: it always faces the player and is removed after a second. */
  private static void number(ServerLevel level, double x, double y, double z, String text) {
    CompoundTag tag = new CompoundTag();
    tag.putString("id", "minecraft:text_display");
    ListTag tags = new ListTag();
    tags.add(net.minecraft.nbt.StringTag.valueOf(TAG));
    tag.put("Tags", tags);
    tag.putString("text", Component.Serializer.toJson(Component.literal(text).withStyle(Style.EMPTY.withColor(0xFF5555).withBold(true)), level.registryAccess()));
    tag.putString("billboard", "center");
    /* Vanilla decodes "alignment" even when absent and logs "Display entity: Not a string" on every number. */
    tag.putString("alignment", "center");
    tag.putInt("background", 0);
    tag.putBoolean("shadow", true);
    tag.putBoolean("see_through", true);
    tag.putFloat("view_range", 0.5F);
    ListTag pos = new ListTag();
    pos.add(DoubleTag.valueOf(x));
    pos.add(DoubleTag.valueOf(y));
    pos.add(DoubleTag.valueOf(z));
    tag.put("Pos", pos);
    CompoundTag transformation = new CompoundTag();
    transformation.put("translation", floats(0, 0, 0));
    transformation.put("scale", floats(NUMBER_SCALE, NUMBER_SCALE, NUMBER_SCALE));
    transformation.put("left_rotation", floats(0, 0, 0, 1));
    transformation.put("right_rotation", floats(0, 0, 0, 1));
    tag.put("transformation", transformation);
    Entity number = EntityType.create(tag, level).orElse(null);
    if (number == null) return;
    number.setPos(x, y, z);
    if (level.addFreshEntity(number)) NUMBERS.add(new Number(number, ticks + NUMBER_TICKS));
    else if (ticks - lastVetoWarn >= 1200) {
      lastVetoWarn = ticks;
      RaidsModule.LOG.warn("Damage number not added to the world (another mod vetoed it); the hit still counts (logged once a minute)");
    }
  }

  private static ListTag floats(float... values) {
    ListTag list = new ListTag();
    for (float v : values) list.add(net.minecraft.nbt.FloatTag.valueOf(v));
    return list;
  }

  /** A damage number loaded from disk is an orphan: it is cancelled before it joins the world. */
  static void onJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e) {
    if (e.loadedFromDisk() && e.getEntity().getTags().contains(TAG)) e.setCanceled(true);
  }

  static void tick() {
    ticks++;
    if (NUMBERS.isEmpty()) return;
    NUMBERS.removeIf(n -> {
      if (n.entity.isRemoved()) { n.entity.discard(); return true; }
      if (ticks < n.until) { n.entity.setPos(n.entity.getX(), n.entity.getY() + 0.02, n.entity.getZ()); return false; }
      n.entity.discard();
      return true;
    });
  }

  static void clear() {
    for (Number n : NUMBERS) n.entity.discard();
    NUMBERS.clear();
  }
}
