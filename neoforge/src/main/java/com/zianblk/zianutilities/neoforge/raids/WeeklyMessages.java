package com.zianblk.zianutilities.neoforge.raids;

import com.zianblk.zianutilities.core.raids.weekly.WeeklyCounts;
import com.zianblk.zianutilities.neoforge.Tr;
import net.minecraft.network.chat.Component;

/**
 * Messages of the raids module that take typed values. Translatable arguments must be a Component, Number, Boolean or
 * String: an enum or an id there makes the client throw when it draws the text. Everything with such arguments is
 * built here so WeeklyMessagesTest can build and render all of it.
 */
final class WeeklyMessages {
  private WeeklyMessages() {}

  /** Why a module is off, as translatable text. Unknown reasons (an error message) are shown as they are. */
  static Component problem(String problem) {
    return switch (problem == null ? "" : problem) {
      case "disabled in config" -> Tr.c("zianutilities.raids.problem.disabled", "desactivada en la configuración");
      case "not started" -> Tr.c("zianutilities.raids.problem.not_started", "todavía no ha arrancado");
      default -> Component.literal(problem == null ? "" : problem);
    };
  }

  /** Same, as plain text for the network-safe encoded messages. */
  static String problemText(String problem) { return problem(problem).getString(); }

  /** "Weekly raid not active" for the network: one key per known reason, so each client shows it in its own language. */
  static String unavailableEnc(String problem) {
    return switch (problem == null ? "" : problem) {
      case "disabled in config" -> Tr.enc("zianutilities.raids.weekly.err.unavailable_disabled", "La raid semanal no está activa (desactivada en la configuración).");
      case "not started" -> Tr.enc("zianutilities.raids.weekly.err.unavailable_not_started", "La raid semanal no está activa (todavía no ha arrancado).");
      default -> Tr.enc("zianutilities.raids.weekly.err.unavailable", "La raid semanal no está activa (%s).", problem == null ? "" : problem);
    };
  }

  static Component mode(WeeklyConfig.Mode mode) {
    return mode == WeeklyConfig.Mode.DUEL
        ? Tr.c("zianutilities.raids.weekly.mode.duel", "duelo")
        : Tr.c("zianutilities.raids.weekly.mode.battle", "batalla Pokémon");
  }

  static Component unavailable(String problem) {
    return Tr.c("zianutilities.raids.weekly.err.unavailable", "La raid semanal no está activa (%s).", problem(problem));
  }

  static Component blocked(String boss) {
    return Tr.c("zianutilities.raids.weekly.msg.blocked_ops", "La raid semanal está bloqueada: el filtro de generaciones no permite a %s. Activa su generación o cambia de raid.", boss);
  }

  static Component off(String problem) {
    return Tr.c("zianutilities.raids.weekly.status.off", "La raid semanal no está activa (%s).", problem(problem));
  }

  static Component raidLine(WeeklyConfig.Raid raid) {
    return Tr.c("zianutilities.raids.weekly.status.raid", "Raid semanal: %s %s", raid.displayName(),
        Tr.c("zianutilities.raids.weekly.status.raid_detail", "(%s, tier %s)", mode(raid.mode()), raid.tier()));
  }

  static Component newRaid(WeeklyConfig.Raid raid) {
    return Tr.c("zianutilities.raids.weekly.msg.new_raid", "Nueva raid semanal: %s (%s, tier %s). ¡Desafíala en el spawn!", raid.displayName(), mode(raid.mode()), raid.tier());
  }

  private static Component limit(int limit) {
    return limit <= 0 ? Tr.c("zianutilities.raids.weekly.status.unlimited", "sin límite") : Component.literal(String.valueOf(limit));
  }

  static Component attempts(WeeklyCounts.Count count, WeeklyConfig.Raid raid) {
    return Tr.c("zianutilities.raids.weekly.status.attempts", "Tus intentos: %s de %s. Tus premios: %s de %s.",
        count.attempts(), limit(raid.attemptsPerWeek()), count.rewards(), limit(raid.rewardsPerWeek()));
  }

  static Component queueLine(int waiting, boolean busy) {
    return Tr.c("zianutilities.raids.weekly.status.queue", "En la cola: %s. %s", waiting,
        busy ? Tr.c("zianutilities.raids.weekly.status.busy", "Hay alguien jugando.") : Tr.c("zianutilities.raids.weekly.status.free", "La raid está libre."));
  }
}
