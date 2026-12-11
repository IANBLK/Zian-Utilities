package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.neoforge.Tr;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/** Chat texts of the connection calendar. Colour is applied here in code (the lang files carry no section signs). */
final class CalendarMessages {
  private CalendarMessages() {}

  static Component off() { return Tr.c("zianutilities.calendar.msg.off", "El Diario del entrenador está apagado en este servidor.").withStyle(ChatFormatting.YELLOW); }

  static Component noPermission() { return Tr.c("zianutilities.calendar.msg.no_permission", "No tienes permiso para usar el Diario del entrenador.").withStyle(ChatFormatting.RED); }

  static Component locked() { return Tr.c("zianutilities.calendar.msg.locked", "Tu archivo del Diario del entrenador no se puede leer: avisa a un administrador.").withStyle(ChatFormatting.RED); }

  static Component saveFailed() { return Tr.c("zianutilities.calendar.msg.save_failed", "No se pudo guardar tu reclamación y no se ha entregado nada. Inténtalo de nuevo.").withStyle(ChatFormatting.RED); }

  static Component already(String clock) {
    return Tr.c("zianutilities.calendar.msg.already", "Ya has reclamado el premio de hoy. El siguiente estará disponible en %s.", clock).withStyle(ChatFormatting.YELLOW);
  }

  static Component tooSoon(long minutes, String lang) {
    String n = PaseMessages.num(minutes, lang).getString();
    return minutes == 1 ? Tr.c("zianutilities.calendar.msg.too_soon.one", "Te falta 1 minuto conectado hoy para reclamar.").withStyle(ChatFormatting.YELLOW)
        : Tr.c("zianutilities.calendar.msg.too_soon", "Te faltan %s minutos conectado hoy para reclamar.", n).withStyle(ChatFormatting.YELLOW);
  }

  static Component claimed(int day) { return Tr.c("zianutilities.calendar.msg.claimed", "Diario del entrenador: has reclamado el día %s.", day).withStyle(ChatFormatting.GREEN); }

  static Component streakLost() {
    return Tr.c("zianutilities.calendar.msg.streak_lost", "Faltaste un día: tu Diario del entrenador vuelve al día 1.").withStyle(ChatFormatting.RED);
  }

  static Component available() {
    return Tr.c("zianutilities.calendar.msg.available", "Tienes un premio en tu Diario del entrenador.").withStyle(ChatFormatting.GOLD);
  }

  static Component pendingLogin() {
    return Tr.c("zianutilities.calendar.msg.pending_login", "Tienes premios pendientes de entrega en tu Diario del entrenador.").withStyle(ChatFormatting.YELLOW);
  }

  static Component failed(String why) { return Tr.c("zianutilities.calendar.msg.failed", "No se pudo reclamar el Diario del entrenador: %s", why).withStyle(ChatFormatting.RED); }

  // ---------------------------------------------------------------- admin

  static Component view(String name, int cycle, int claimed, int cycleDays, String lastDay, int pending, int review) {
    return Tr.c("zianutilities.calendar.admin.view", "Diario del entrenador de %s: ciclo %s, %s de %s días reclamados, último reclamo %s, %s premios pendientes y %s en revisión.",
        name, cycle, claimed, cycleDays, lastDay.isEmpty() ? "-" : lastDay, pending, review).withStyle(ChatFormatting.GRAY);
  }

  static Component set(String name, int day) {
    return Tr.c("zianutilities.calendar.admin.set", "Diario del entrenador de %s: el siguiente premio será el del día %s (ya se puede reclamar hoy).", name, day).withStyle(ChatFormatting.GREEN);
  }

  static Component resetConfirm(String name) {
    return Tr.c("zianutilities.calendar.admin.reset_confirm", "Esto reinicia el Diario del entrenador de %s al día 1 (los premios pendientes se conservan). Repite el comando añadiendo «confirmar».", name).withStyle(ChatFormatting.YELLOW);
  }

  static Component reset(String name) { return Tr.c("zianutilities.calendar.admin.reset", "Diario del entrenador de %s reiniciado: el siguiente premio será el del día 1.", name).withStyle(ChatFormatting.GREEN); }

  static Component badDay(int max) { return Tr.c("zianutilities.calendar.admin.bad_day", "El día debe estar entre 1 y %s (el ciclo actual).", max).withStyle(ChatFormatting.RED); }

  static Component unknownPlayer() { return Tr.c("zianutilities.calendar.admin.unknown_player", "No hay ningún jugador con ese nombre.").withStyle(ChatFormatting.RED); }

  static Component playerLocked(String name) {
    return Tr.c("zianutilities.calendar.admin.player_locked", "El archivo del Diario del entrenador de %s no se puede leer; no se cambia nada hasta que se arregle.", name).withStyle(ChatFormatting.RED);
  }
}
