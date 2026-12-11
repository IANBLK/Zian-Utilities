package com.zianblk.zianutilities.neoforge.pase;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.zianblk.zianutilities.core.pase.CalendarEngine;
import com.zianblk.zianutilities.core.pase.PlayerCalendar;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;

/**
 * /ZianUtilities calendario opens the screen (permission zianutilities.calendario.use, everybody unless LuckPerms denies it).
 * /ZianUtilities calendario ver|poner|reiniciar ... (OP only: zianutilities.admin.calendario, a LuckPerms TRUE never opens it). Every node has its own .requires: under Youer the root is public.
 */
final class CalendarCommands {
  private CalendarCommands() {}

  private static boolean use(CommandSourceStack s) { return s.getPlayer() != null && UtilitiesPermissions.allows(s, "calendario.use", false); }

  private static boolean admin(CommandSourceStack s) { return UtilitiesPermissions.opOnly(s, "admin.calendario"); }

  private static void say(CommandSourceStack s, Component c) { s.sendSuccess(() -> Messages.format(c), false); }

  static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
    /* "diario" is the name the players know: the same tree under a second name, with the same checks. */
    for (String name : new String[] {"calendario", "diario"}) {
    LiteralArgumentBuilder<CommandSourceStack> cal = Commands.literal(name).requires(s -> true);
    cal.executes(c -> {
      if (!use(c.getSource())) {
        c.getSource().sendFailure(Messages.format(CalendarMessages.noPermission()));
        return 0;
      }
      CalendarNetwork.open(c.getSource().getPlayer());
      return 1;
    });
    SuggestionProvider<CommandSourceStack> days = (c, b) -> SharedSuggestionProvider.suggest(java.util.List.of("1", "7", "14", "21", "28"), b);
    cal.then(Commands.literal("ver").requires(CalendarCommands::admin)
        .then(Commands.argument("jugador", GameProfileArgument.gameProfile()).requires(CalendarCommands::admin).executes(c -> view(c.getSource(), GameProfileArgument.getGameProfiles(c, "jugador").stream().toList()))));
    cal.then(Commands.literal("poner").requires(CalendarCommands::admin)
        .then(Commands.argument("jugador", GameProfileArgument.gameProfile()).requires(CalendarCommands::admin)
            .then(Commands.argument("dia", IntegerArgumentType.integer(1, 28)).suggests(days).requires(CalendarCommands::admin)
                .executes(c -> set(c.getSource(), GameProfileArgument.getGameProfiles(c, "jugador").stream().toList(), IntegerArgumentType.getInteger(c, "dia"))))));
    cal.then(Commands.literal("reiniciar").requires(CalendarCommands::admin)
        .then(Commands.argument("jugador", GameProfileArgument.gameProfile()).requires(CalendarCommands::admin)
            .executes(c -> reset(c.getSource(), GameProfileArgument.getGameProfiles(c, "jugador").stream().toList(), false))
            .then(Commands.literal("confirmar").requires(CalendarCommands::admin).executes(c -> reset(c.getSource(), GameProfileArgument.getGameProfiles(c, "jugador").stream().toList(), true)))));
    dispatcher.register(Commands.literal(ZianUtilitiesMod.COMMAND_ROOT).requires(s -> true).then(cal));
    }
  }

  private static boolean ready(CommandSourceStack s) {
    if (CalendarModule.config != null && CalendarModule.store != null) return true;
    s.sendFailure(Messages.format(CalendarMessages.off()));
    return false;
  }

  /** Runs {@code action} on the saved calendar of each profile; a player who is not online is read from disk and freed afterwards. */
  private static int each(CommandSourceStack s, java.util.Collection<com.mojang.authlib.GameProfile> profiles, java.util.function.BiFunction<com.mojang.authlib.GameProfile, PlayerCalendar, Boolean> action) {
    if (!ready(s)) return 0;
    int done = 0;
    for (var profile : profiles) {
      UUID id = profile.getId();
      PlayerCalendar c = CalendarModule.store.get(id);
      try {
        if (c.locked()) {
          s.sendFailure(Messages.format(CalendarMessages.playerLocked(profile.getName())));
          continue;
        }
        if (action.apply(profile, c)) done++;
      } finally {
        if (CalendarModule.server.getPlayerList().getPlayer(id) == null) CalendarModule.store.release(id);
      }
    }
    return done;
  }

  private static int view(CommandSourceStack s, java.util.Collection<com.mojang.authlib.GameProfile> profiles) {
    return each(s, profiles, (profile, c) -> {
      var v = CalendarEngine.view(c, CalendarModule.config, CalendarModule.today(), CalendarModule.alive.days());
      say(s, CalendarMessages.view(profile.getName(), v.cycle(), v.claimed(), v.cycleDays(), c.lastDay, v.pending(), v.review()));
      return true;
    });
  }

  private static int set(CommandSourceStack s, java.util.Collection<com.mojang.authlib.GameProfile> profiles, int day) {
    if (!ready(s)) return 0;
    if (day > CalendarModule.config.cycleDays()) {
      s.sendFailure(Messages.format(CalendarMessages.badDay(CalendarModule.config.cycleDays())));
      return 0;
    }
    return each(s, profiles, (profile, c) -> change(s, profile, c, "poner " + day, () -> CalendarEngine.setDay(c, day), CalendarMessages.set(profile.getName(), day)));
  }

  private static int reset(CommandSourceStack s, java.util.Collection<com.mojang.authlib.GameProfile> profiles, boolean confirmed) {
    if (!confirmed) {
      if (!ready(s)) return 0;
      for (var profile : profiles) s.sendFailure(Messages.format(CalendarMessages.resetConfirm(profile.getName())));
      return 0;
    }
    return each(s, profiles, (profile, c) -> change(s, profile, c, "reiniciar", () -> CalendarEngine.reset(c), CalendarMessages.reset(profile.getName())));
  }

  /** Applies the change, saves it at once (a failed save puts the old state back) and logs who did it. */
  private static boolean change(CommandSourceStack s, com.mojang.authlib.GameProfile profile, PlayerCalendar c, String what, Runnable apply, Component done) {
    int cycle = c.cycle, claimed = c.claimed, streak = c.streak;
    String last = c.lastDay;
    apply.run();
    try {
      CalendarModule.store.saveNow(c);
    } catch (java.io.IOException failure) {
      c.cycle = cycle;
      c.claimed = claimed;
      c.streak = streak;
      c.lastDay = last;
      s.sendFailure(Messages.format(CalendarMessages.failed(String.valueOf(failure.getMessage()))));
      return false;
    }
    CalendarModule.audit(s, what + " " + profile.getName() + " (" + profile.getId() + ")");
    say(s, done);
    return true;
  }
}
