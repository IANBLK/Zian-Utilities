package com.zianblk.zianutilities.neoforge.raids;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;

/**
 * D-R6: when Raid Dens is loaded and the duel hook is not exactly where we expect it, the server must not start.
 * Unlike the riding hook this throws instead of warning.
 */
public final class RaidDuelHookCheck {
  private RaidDuelHookCheck() {}

  /** Installed Raid Dens version for messages only; never compared. */
  static String installedVersion() {
    try {
      return net.neoforged.fml.ModList.get().getModContainerById("cobblemonraiddens")
          .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
    } catch (Throwable t) {
      return "?";
    }
  }

  /** Returns "mixin" if the marker is missing and the target method if it is absent or has another signature. */
  public static List<String> missing(Class<?> target) {
    var out = new ArrayList<String>();
    if (!RaidDuelHooked.class.isAssignableFrom(target)) out.add("mixin");
    boolean found = false;
    for (Method m : target.getDeclaredMethods())
      if (m.getName().equals("handle")
          && m.getParameterCount() == 1
          && m.getParameterTypes()[0] == ServerPlayer.class
          && m.getReturnType() == void.class) found = true;
    if (!found) out.add("handle(ServerPlayer)");
    return out;
  }

  /** Same check for the reward mixin: the marker on RaidBoss and getRewardPokemon(ServerPlayer) returning a Pokemon. */
  public static List<String> rewardMissing(Class<?> target) {
    var out = new ArrayList<String>();
    if (!RaidRewardHooked.class.isAssignableFrom(target)) out.add("mixin");
    boolean found = false;
    for (Method m : target.getDeclaredMethods())
      if (m.getName().equals("getRewardPokemon") && m.getParameterCount() == 1 && m.getParameterTypes()[0] == ServerPlayer.class && m.getReturnType().getSimpleName().equals("Pokemon")) found = true;
    if (!found) out.add("getRewardPokemon(ServerPlayer)");
    return out;
  }

  public static void verifyRewardOrThrow(Class<?> target) {
    var missing = rewardMissing(target);
    if (!missing.isEmpty())
      throw new IllegalStateException(
          "Zian Utilities (raids): el premio alfa/shiny no encaja con la version instalada de Cobblemon Raid Dens (" + installedVersion() + "). Faltan: "
              + missing + ". El servidor no arranca; actualiza Zian Utilities o quita Raid Dens.");
  }

  private static final String P = "com.necro.raid.dens.common.";
  private static final String RL = "net.minecraft.resources.ResourceLocation";
  private static final String SP = "net.minecraft.server.level.ServerPlayer";
  /** Class#member(parameter types) of every Raid Dens member the weekly crystal and the automatic duel start use; "F:" marks a static field. */
  static final List<String> CRYSTAL_MEMBERS = List.of(
      "blocks.entity.RaidCrystalBlockEntity#setRaidBoss(" + RL + ",long)",
      "blocks.entity.RaidCrystalBlockEntity#setWishesLeft(int)",
      "blocks.entity.RaidCrystalBlockEntity#getRaidBossLocation()",
      "blocks.entity.RaidCrystalBlockEntity#getRaidBoss()",
      "blocks.entity.RaidCrystalBlockEntity#isInProgress()",
      "blocks.entity.RaidCrystalBlockEntity#getPlayerCount()",
      "blocks.entity.RaidCrystalBlockEntity#isAtMaxClears()",
      "blocks.entity.RaidCrystalBlockEntity#resetClears()",
      "blocks.ModBlocks#F:RAID_CRYSTAL_BLOCK",
      "blocks.block.RaidCrystalBlock#F:RAID_TYPE", "blocks.block.RaidCrystalBlock#F:RAID_TIER", "blocks.block.RaidCrystalBlock#F:ACTIVE",
      "blocks.block.RaidCrystalBlock#F:CAN_RESET", "blocks.block.RaidCrystalBlock#F:CYCLE_MODE", "blocks.block.RaidCrystalBlock#F:IS_ADVENTURE",
      "blocks.block.RaidCrystalBlock#F:IS_NATURAL",
      "events.RaidEvents#F:RAID_DEN_SPAWN", "events.RaidEvents#F:RAID_DEN_LOAD", "events.RaidEvents#F:SET_RAID",
      "events.RaidDenSpawnEvent#getRaid()", "events.RaidDenSpawnEvent#getLevel()", "events.RaidDenSpawnEvent#getBlockPos()",
      "events.RaidJoinEvent#isHost()", "events.RaidJoinEvent#getPlayer()", "events.RaidJoinEvent#getRaid()",
      "raids.RaidSession#activePlayers()", "raids.RaidSession#getActive()", "raids.RaidSession#isFinished()", "raids.RaidSession#getRaid()", "raids.RaidSession#boss()",
      "raids.RaidInstance#getBossEntity()", "raids.RaidInstance#getBattles()", "raids.RaidInstance#queueStopInstance(boolean)",
      "raids.RaidInstance#removeFromBossEvent(" + SP + ")",
      "util.RaidUtils#isRaidDimension(net.minecraft.world.level.Level)");

  /**
   * Members of the crystal flow that this Raid Dens does not have (empty = all there). Unlike the duel hook this does not
   * stop the server: the weekly raid falls back to its pedestal, the duel starts when the player challenges the boss, and the log says why.
   */
  public static List<String> crystalMissing(ClassLoader loader) {
    var out = new ArrayList<String>();
    for (String entry : CRYSTAL_MEMBERS) {
      try {
        int hash = entry.indexOf('#');
        Class<?> type = Class.forName(P + entry.substring(0, hash), false, loader);
        String member = entry.substring(hash + 1);
        if (member.startsWith("F:")) {
          var field = type.getField(member.substring(2));
          if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) out.add(entry);
          continue;
        }
        int open = member.indexOf('(');
        String list = member.substring(open + 1, member.length() - 1);
        var params = list.isEmpty() ? new Class<?>[0] : java.util.Arrays.stream(list.split(",")).map(n -> primitive(n, loader)).toArray(Class<?>[]::new);
        type.getMethod(member.substring(0, open), params);
      } catch (ReflectiveOperationException | LinkageError | RuntimeException gone) {
        out.add(entry);
      }
    }
    return out;
  }

  private static Class<?> primitive(String name, ClassLoader loader) {
    try {
      return switch (name) {
        case "int" -> int.class;
        case "long" -> long.class;
        case "boolean" -> boolean.class;
        default -> Class.forName(name, false, loader);
      };
    } catch (ClassNotFoundException gone) {
      throw new IllegalStateException(gone);
    }
  }

  public static void verifyOrThrow(Class<?> target) {
    var missing = missing(target);
    if (!missing.isEmpty())
      throw new IllegalStateException(
          "Zian Utilities (raids): el duelo no encaja con la version instalada de Cobblemon Raid Dens (" + installedVersion() + "). Faltan: "
              + missing + ". El servidor no arranca; actualiza Zian Utilities o quita Raid Dens.");
  }
}
