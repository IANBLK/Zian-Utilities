package com.zianblk.zianutilities.neoforge.pase;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.zianblk.zianutilities.core.pase.PlayerPase;
import com.zianblk.zianutilities.core.pase.Prize;
import com.zianblk.zianutilities.core.pase.PrizeClaimer;
import java.util.UUID;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.commands.arguments.UuidArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.zianblk.zianutilities.core.pase.Season;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * /ZianUtilities pase ver (permission zianutilities.pase.use, everybody unless LuckPerms denies it).
 * /ZianUtilities pase admin ... (zianutilities.admin.pase, OP only unless LuckPerms grants it): xp dar|quitar, nivel dar,
 * temporada ver|nueva, recargar, jugador reiniciar, premium dar|quitar (Tebex, works from the console) and premios ver|reentregar.
 * /ZianUtilities pase menu opens the pass screen. /ZianUtilities pase reclamar delivers the pending rewards of the player. Every admin node has its own .requires: under Youer the root is public.
 */
final class PaseCommands {
  private PaseCommands() {}

  private static boolean use(CommandSourceStack s) { return s.getPlayer() != null && UtilitiesPermissions.allows(s, "pase.use", false); }

  private static boolean admin(CommandSourceStack s) { return UtilitiesPermissions.allows(s, "admin.pase", true); }

  /** Tebex and refunds: only a real OP level 4 (the console always has it). LuckPerms nodes never grant these two. */
  private static boolean tebex(CommandSourceStack s) { return s.hasPermission(4); }

  /** The language of the sender for number formatting; the console gets Spanish. */
  private static String lang(CommandSourceStack s) {
    ServerPlayer p = s.getPlayer();
    return p == null ? "es_es" : PaseSources.lang(p);
  }

  private static void say(CommandSourceStack s, Component c) { s.sendSuccess(() -> Messages.format(c), false); }

  private static boolean ready(CommandSourceStack s) {
    if (PaseModule.active()) return true;
    s.sendFailure(Messages.format(PaseMessages.off(PaseModule.problem)));
    return false;
  }

  static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
    LiteralArgumentBuilder<CommandSourceStack> pase = Commands.literal("pase").requires(s -> true);
    pase.then(Commands.literal("ver").requires(PaseCommands::use).executes(c -> view(c.getSource())));
    pase.then(Commands.literal("menu").requires(PaseCommands::use).executes(c -> menu(c.getSource())));
    pase.then(Commands.literal("reclamar").requires(PaseCommands::use).executes(c -> claim(c.getSource())));
    pase.then(Commands.literal("misiones").requires(PaseCommands::admin).executes(c -> missions(c.getSource())));

    SuggestionProvider<CommandSourceStack> xpAmounts = (c, b) -> SharedSuggestionProvider.suggest(java.util.List.of("100", "800", "4000"), b);
    SuggestionProvider<CommandSourceStack> levelAmounts = (c, b) -> SharedSuggestionProvider.suggest(java.util.List.of("1", "5", "10"), b);
    LiteralArgumentBuilder<CommandSourceStack> admin = Commands.literal("admin").requires(PaseCommands::admin);
    admin.then(Commands.literal("xp").requires(PaseCommands::admin)
        .then(Commands.literal("dar").requires(PaseCommands::admin).then(Commands.argument("jugador", EntityArgument.player())
            .then(Commands.argument("cantidad", LongArgumentType.longArg(1, 10_000_000)).suggests(xpAmounts).executes(c -> giveXp(c.getSource(), EntityArgument.getPlayer(c, "jugador"), LongArgumentType.getLong(c, "cantidad"))))))
        .then(Commands.literal("quitar").requires(PaseCommands::admin).then(Commands.argument("jugador", EntityArgument.player())
            .then(Commands.argument("cantidad", LongArgumentType.longArg(1, 10_000_000)).suggests(xpAmounts).executes(c -> removeXp(c.getSource(), EntityArgument.getPlayer(c, "jugador"), LongArgumentType.getLong(c, "cantidad")))))));
    admin.then(Commands.literal("nivel").requires(PaseCommands::admin)
        .then(Commands.literal("dar").requires(PaseCommands::admin).then(Commands.argument("jugador", EntityArgument.player())
            .then(Commands.argument("niveles", IntegerArgumentType.integer(1, 10_000)).suggests(levelAmounts).executes(c -> giveLevels(c.getSource(), EntityArgument.getPlayer(c, "jugador"), IntegerArgumentType.getInteger(c, "niveles")))))));
    admin.then(Commands.literal("temporada").requires(PaseCommands::admin)
        .then(Commands.literal("ver").requires(PaseCommands::admin).executes(c -> seasonView(c.getSource())))
        .then(Commands.literal("nueva").requires(PaseCommands::admin).executes(c -> seasonNew(c.getSource()))));
    admin.then(Commands.literal("editor").requires(src -> UtilitiesPermissions.opOnly(src, "admin.pase")).executes(c -> editor(c.getSource())));
    admin.then(Commands.literal("activar").requires(src -> UtilitiesPermissions.opOnly(src, "admin.pase")).executes(c -> activation(c.getSource(), true, true)));
    admin.then(Commands.literal("desactivar").requires(src -> UtilitiesPermissions.opOnly(src, "admin.pase")).executes(c -> activation(c.getSource(), false, false))
        .then(Commands.literal("confirmar").requires(src -> UtilitiesPermissions.opOnly(src, "admin.pase")).executes(c -> activation(c.getSource(), false, true))));
    admin.then(Commands.literal("recargar").requires(PaseCommands::admin).executes(c -> reload(c.getSource())));
    SuggestionProvider<CommandSourceStack> dimensions = (c, b) -> SharedSuggestionProvider.suggest(
        c.getSource().getServer().levelKeys().stream().map(k -> k.location().toString()), b);
    admin.then(Commands.literal("dimension").requires(PaseCommands::admin)
        .then(Commands.literal("lista").requires(PaseCommands::admin).executes(c -> dimensionList(c.getSource())))
        .then(Commands.literal("abrir").requires(PaseCommands::admin).then(Commands.argument("dimension", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(dimensions)
            .executes(c -> dimension(c.getSource(), net.minecraft.commands.arguments.ResourceLocationArgument.getId(c, "dimension").toString(), true))))
        .then(Commands.literal("cerrar").requires(PaseCommands::admin).then(Commands.argument("dimension", net.minecraft.commands.arguments.ResourceLocationArgument.id()).suggests(dimensions)
            .executes(c -> dimension(c.getSource(), net.minecraft.commands.arguments.ResourceLocationArgument.getId(c, "dimension").toString(), false)))));
    admin.then(Commands.literal("jugador").requires(PaseCommands::admin)
        .then(Commands.literal("reiniciar").requires(PaseCommands::admin).then(Commands.argument("jugador", EntityArgument.player())
            .executes(c -> resetPlayer(c.getSource(), EntityArgument.getPlayer(c, "jugador"))))));
    SuggestionProvider<CommandSourceStack> seasons = (c, b) -> SharedSuggestionProvider.suggest(PaseModule.active() ? PaseRewards.seasonIds() : java.util.List.of(), b);
    SuggestionProvider<CommandSourceStack> players = (c, b) -> SharedSuggestionProvider.suggest(c.getSource().getServer().getPlayerList().getPlayers().stream().map(p -> p.getGameProfile().getName()), b);
    admin.then(Commands.literal("premium").requires(PaseCommands::tebex)
        .then(Commands.literal("dar").requires(PaseCommands::tebex).then(Commands.argument("jugador", StringArgumentType.word()).suggests(players)
            .then(Commands.argument("temporada", StringArgumentType.word()).suggests(seasons)
                .executes(c -> premiumGive(c.getSource(), StringArgumentType.getString(c, "jugador"), StringArgumentType.getString(c, "temporada"), manualTransaction()))
                .then(Commands.argument("transaction", StringArgumentType.word())
                    .executes(c -> premiumGive(c.getSource(), StringArgumentType.getString(c, "jugador"), StringArgumentType.getString(c, "temporada"), StringArgumentType.getString(c, "transaction")))))))
        .then(Commands.literal("quitar").requires(PaseCommands::tebex).then(Commands.argument("jugador", StringArgumentType.word()).suggests(players)
            .then(Commands.argument("temporada", StringArgumentType.word()).suggests(seasons)
                .executes(c -> premiumRemove(c.getSource(), StringArgumentType.getString(c, "jugador"), StringArgumentType.getString(c, "temporada")))))));
    admin.then(Commands.literal("premios").requires(PaseCommands::admin)
        .then(Commands.literal("ver").requires(PaseCommands::admin).then(Commands.argument("jugador", GameProfileArgument.gameProfile())
            .executes(c -> prizesView(c.getSource(), GameProfileArgument.getGameProfiles(c, "jugador").stream().toList()))))
        .then(Commands.literal("reentregar").requires(PaseCommands::admin).then(Commands.argument("jugador", GameProfileArgument.gameProfile())
            .executes(c -> prizesRedeliver(c.getSource(), GameProfileArgument.getGameProfiles(c, "jugador").stream().toList())))));
    pase.then(admin);
    dispatcher.register(Commands.literal(ZianUtilitiesMod.COMMAND_ROOT).requires(s -> true).then(pase));
  }

  private static String date(Instant at) {
    return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(PaseModule.config.rules().zone()).format(at);
  }

  private static int view(CommandSourceStack s) {
    if (!ready(s)) return 0;
    var v = PaseModule.engine.view(s.getPlayer().getUUID());
    if (v == null) {
      s.sendFailure(Messages.format(PaseMessages.failed(PaseMessages.lockedFile())));
      return 0;
    }
    var rules = PaseModule.config.rules();
    boolean first = true;
    for (Component line : PaseMessages.view(v, rules.resetTime().toString(), PaseSources.lang(s.getPlayer()))) {
      Component shown = first ? Messages.format(line) : line;
      s.sendSuccess(() -> shown, false);
      first = false;
    }
    return 1;
  }

  private static int menu(CommandSourceStack s) {
    if (!ready(s)) return 0;
    PaseNetwork.open(s.getPlayer());
    return 1;
  }

  private static int claim(CommandSourceStack s) {
    if (!ready(s)) return 0;
    return claimFor(s.getPlayer(), failure -> s.sendFailure(Messages.format(failure)));
  }

  /** The one claim path: the command and the pass screen both end here. */
  static int claimFor(ServerPlayer player, java.util.function.Consumer<Component> fail) {
    var report = claimReport(player, fail);
    return report == null ? 0 : report.delivered().size();
  }

  /** The same claim, giving back what it did (null if it failed): the pass screen builds the roulette from it. */
  static com.zianblk.zianutilities.core.pase.PrizeClaimer.Report claimReport(ServerPlayer player, java.util.function.Consumer<Component> fail) { return claimReport(player, fail, z -> true); }

  /** The same, only for the prizes {@code only} accepts (one card). */
  static com.zianblk.zianutilities.core.pase.PrizeClaimer.Report claimReport(ServerPlayer player, java.util.function.Consumer<Component> fail, java.util.function.Predicate<Prize> only) {
    try {
      return PaseRewards.claim(player, only);
    } catch (RuntimeException failure) {
      PaseModule.LOG.error("Reclamar premios falló para {}", player.getGameProfile().getName(), failure);
      fail.accept(PaseMessages.failed(String.valueOf(failure.getMessage())));
      return null;
    }
  }

  private static final java.util.regex.Pattern UUID_TEXT = java.util.regex.Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

  /** A UUID (Tebex sends it) or the name of an online player (or any name on an offline-mode server); null when it is neither. */
  static UUID playerId(String text, java.util.function.Function<String, UUID> byName) {
    if (UUID_TEXT.matcher(text).matches()) return UUID.fromString(text);
    return byName.apply(text);
  }

  private static UUID playerId(CommandSourceStack s, String text) {
    var server = s.getServer();
    UUID id = playerId(text, name -> {
      ServerPlayer online = server.getPlayerList().getPlayerByName(name);
      if (online != null) return online.getUUID();
      /* No network on the main thread: an offline name only resolves on an offline-mode server (its UUID is derived from the name); otherwise the admin uses the UUID. */
      return server.usesAuthentication() ? null : net.minecraft.core.UUIDUtil.createOfflinePlayerUUID(name);
    });
    if (id == null) s.sendFailure(Messages.format(PaseMessages.playerUnknown(text)));
    return id;
  }

  /** The transaction of a premium given by hand: milliseconds plus a short random suffix, so two grants in the same second never collide (a repeated Tebex id stays idempotent). */
  static String manualTransaction() {
    return "manual-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmssSSS").withZone(java.time.ZoneOffset.UTC).format(PaseModule.CLOCK.instant()) + "-"
        + Integer.toHexString(java.util.concurrent.ThreadLocalRandom.current().nextInt(0x1000, 0x10000));
  }

  private static int premiumGive(CommandSourceStack s, String player, String season, String transaction) {
    UUID id = playerId(s, player);
    return id == null ? 0 : premiumGive(s, id, season, transaction);
  }

  private static int premiumRemove(CommandSourceStack s, String player, String season) {
    UUID id = playerId(s, player);
    return id == null ? 0 : premiumRemove(s, id, season);
  }

  private static int premiumGive(CommandSourceStack s, UUID id, String season, String transaction) {
    if (!ready(s)) return 0;
    var r = PaseRewards.premiumGive(id, season, transaction);
    String what = "premium dar " + id + " " + season + " " + transaction;
    switch (r.status()) {
      case GIVEN -> {
        done(s, what);
        say(s, PaseMessages.premiumGiven(season, id.toString(), transaction));
        return 1;
      }
      case DUPLICATE -> {
        done(s, what + " (repetida, ignorada)");
        say(s, PaseMessages.premiumDuplicate(transaction));
        return 1;
      }
      case BAD_SEASON -> s.sendFailure(Messages.format(PaseMessages.premiumBadSeason(PaseModule.seasons.current().id(), PaseModule.seasons.previous() == null ? null : PaseModule.seasons.previous().id())));
      case BAD_TRANSACTION -> s.sendFailure(Messages.format(PaseMessages.premiumBadTransaction()));
      case LOCKED -> s.sendFailure(Messages.format(PaseMessages.premiumFailed(PaseMessages.premiumLocked())));
      case NOT_REGISTERED -> s.sendFailure(Messages.format(PaseMessages.premiumFailed(PaseMessages.premiumNotRegistered())));
      case TX_UNREADABLE -> s.sendFailure(Messages.format(PaseMessages.premiumFailed(PaseMessages.premiumTxUnreadable())));
      default -> s.sendFailure(Messages.format(PaseMessages.premiumFailed(Component.literal(r.detail()))));
    }
    return 0;
  }

  private static int premiumRemove(CommandSourceStack s, UUID id, String season) {
    if (!ready(s)) return 0;
    var seasons = PaseModule.seasons;
    if (!season.equals(seasons.current().id()) && (seasons.previous() == null || !season.equals(seasons.previous().id()))) {
      s.sendFailure(Messages.format(PaseMessages.premiumBadSeason(seasons.current().id(), seasons.previous() == null ? null : seasons.previous().id())));
      return 0;
    }
    int dropped = PaseRewards.premiumRemove(id, season);
    if (dropped < 0) {
      s.sendFailure(Messages.format(PaseMessages.premiumRemoveFailed()));
      return 0;
    }
    done(s, "premium quitar " + id + " " + season);
    say(s, PaseMessages.premiumRemoved(season, id.toString(), dropped, lang(s)));
    return 1;
  }

  private static com.mojang.authlib.GameProfile single(CommandSourceStack s, java.util.List<com.mojang.authlib.GameProfile> profiles) {
    if (profiles.size() == 1) return profiles.get(0);
    s.sendFailure(Messages.format(PaseMessages.failed(PaseMessages.pickOne())));
    return null;
  }

  private static int prizesView(CommandSourceStack s, java.util.List<com.mojang.authlib.GameProfile> profiles) {
    if (!ready(s)) return 0;
    var profile = single(s, profiles);
    if (profile == null) return 0;
    boolean online = PaseModule.server.getPlayerList().getPlayer(profile.getId()) != null;
    PlayerPase p = PaseModule.store.get(profile.getId());
    try {
      if (p.locked) {
        s.sendFailure(Messages.format(PaseMessages.failed(PaseMessages.lockedFile())));
        return 0;
      }
      long pending = 0, delivered = 0, review = 0;
      for (Prize z : p.prizes.values()) {
        switch (z.state) {
          case DELIVERED -> delivered++;
          case UNCERTAIN -> review++;
          default -> pending++;
        }
      }
      say(s, PaseMessages.prizesHeader(profile.getName(), pending, delivered, review, lang(s)));
      int shown = 0;
      long open = pending + review;
      for (Prize z : p.prizes.values()) {
        if (z.state == Prize.State.DELIVERED) continue;
        if (shown >= 8) break;
        shown++;
        say(s, PaseMessages.prizesLine(z.id, PaseMessages.state(z.state), PaseMessages.reason(z.reason)));
      }
      if (open > shown) say(s, PaseMessages.prizesMore(open - shown, lang(s)));
      return 1;
    } finally {
      if (!online) PaseModule.store.release(profile.getId());
    }
  }

  private static int prizesRedeliver(CommandSourceStack s, java.util.List<com.mojang.authlib.GameProfile> profiles) {
    if (!ready(s)) return 0;
    var profile = single(s, profiles);
    if (profile == null) return 0;
    ServerPlayer online = PaseModule.server.getPlayerList().getPlayer(profile.getId());
    PlayerPase p = PaseModule.store.get(profile.getId());
    try {
      if (p.locked) {
        s.sendFailure(Messages.format(PaseMessages.failed(PaseMessages.lockedFile())));
        return 0;
      }
      int reopened = PrizeClaimer.reopen(p);
      PaseModule.store.saveNow(p);
      done(s, "premios reentregar " + profile.getName() + " (" + reopened + " reabiertos)");
      say(s, PaseMessages.prizesReopened(reopened, profile.getName(), lang(s)));
      if (online == null) {
        say(s, PaseMessages.prizesOffline());
        return 1;
      }
      return Math.max(1, PaseRewards.claim(online).delivered().size());
    } catch (java.io.IOException | RuntimeException failure) {
      PaseModule.LOG.error("Reentregar premios de {} falló", profile.getName(), failure);
      s.sendFailure(Messages.format(PaseMessages.failed(String.valueOf(failure.getMessage()))));
      return 0;
    } finally {
      if (online == null) PaseModule.store.release(profile.getId());
    }
  }

  private static int giveXp(CommandSourceStack s, ServerPlayer p, long xp) {
    if (!ready(s)) return 0;
    var g = PaseModule.engine.adminGrant(p.getUUID(), xp);
    if (!g.any()) {
      s.sendFailure(Messages.format(PaseMessages.xpNone(p.getGameProfile().getName())));
      return 0;
    }
    PaseSources.notify(p, g);
    done(s, "xp dar " + p.getGameProfile().getName() + " " + g.applied());
    say(s, PaseMessages.xpGiven(g.applied(), p.getGameProfile().getName(), PaseSources.lang(p)));
    return 1;
  }

  private static int removeXp(CommandSourceStack s, ServerPlayer p, long xp) {
    if (!ready(s)) return 0;
    long taken = PaseModule.engine.adminRemove(p.getUUID(), xp);
    done(s, "xp quitar " + p.getGameProfile().getName() + " " + taken);
    say(s, PaseMessages.xpRemoved(taken, p.getGameProfile().getName(), PaseSources.lang(p)));
    return 1;
  }

  private static int giveLevels(CommandSourceStack s, ServerPlayer p, int levels) {
    if (!ready(s)) return 0;
    var g = PaseModule.engine.adminGiveLevels(p.getUUID(), levels);
    if (!g.any()) {
      s.sendFailure(Messages.format(PaseMessages.xpNone(p.getGameProfile().getName())));
      return 0;
    }
    PaseSources.notify(p, g);
    done(s, "nivel dar " + p.getGameProfile().getName() + " " + levels);
    say(s, PaseMessages.levelsGiven(g.levels().size(), p.getGameProfile().getName()));
    return 1;
  }

  private static int seasonView(CommandSourceStack s) {
    if (!ready(s)) return 0;
    Season cur = PaseModule.seasons.current();
    say(s, PaseMessages.season(cur.id(), date(cur.start()), date(cur.end()), false));
    Season prev = PaseModule.seasons.previous();
    say(s, prev == null ? PaseMessages.noPreviousSeason() : PaseMessages.season(prev.id(), date(prev.start()), date(prev.end()), true));
    return 1;
  }

  private static int seasonNew(CommandSourceStack s) {
    if (!ready(s)) return 0;
    Season next = PaseModule.engine.newSeason();
    try {
      PaseModule.saveAll();
    } catch (java.io.IOException failure) {
      s.sendFailure(Messages.format(PaseMessages.failed(String.valueOf(failure.getMessage()))));
      return 0;
    }
    done(s, "temporada nueva " + next.id());
    say(s, PaseMessages.seasonStarted(next.id(), date(next.end())));
    return 1;
  }

  private static int editor(CommandSourceStack s) {
    ServerPlayer p = s.getPlayer();
    if (p == null) {
      s.sendFailure(Messages.format(Tr.c("zianutilities.pase.editor.player_only", "El editor de premios solo se abre desde el juego.")));
      return 0;
    }
    PaseEditor.open(p);
    return 1;
  }

  /** Turns the pass on or off. Turning it off asks to repeat the command with "confirmar", because the players stop earning XP. */
  private static int activation(CommandSourceStack s, boolean on, boolean confirmed) {
    if (!on && !confirmed) {
      s.sendFailure(Messages.format(Tr.c("zianutilities.pase.activation.confirm_cmd", "Los jugadores dejarán de ganar XP. Para apagar el pase escribe /ZianUtilities pase admin desactivar confirmar")));
      return 0;
    }
    ServerPlayer p = s.getPlayer();
    PaseEditor.Notice n = PaseActivation.set(on, p == null ? new java.util.UUID(0, 0) : p.getUUID(), s.getTextName());
    if (!n.ok()) {
      s.sendFailure(Messages.format(Tr.dec(n.text())));
      return 0;
    }
    say(s, Tr.dec(n.text()));
    return 1;
  }

  private static int reload(CommandSourceStack s) {
    String error = PaseModule.reload();
    if (error != null) {
      s.sendFailure(Messages.format(PaseMessages.reloadFailed(error)));
      return 0;
    }
    done(s, "recargar");
    say(s, PaseMessages.reloaded());
    return 1;
  }

  /** What the pass runs with now (settings, open dimensions, size of the pools) and the missions of today and this week, as they were drawn or pinned. */
  private static int missions(CommandSourceStack s) {
    if (!ready(s)) return 0;
    var rules = PaseModule.config.rules();
    var engine = PaseModule.engine;
    java.time.LocalDate day = engine.dayOf(engine.now()), week = engine.weekOf(engine.now());
    var today = engine.pins().day(day) != null ? engine.pins().day(day) : com.zianblk.zianutilities.core.pase.MissionBoard.forDay(day, rules);
    var thisWeek = engine.pins().week(week) != null ? engine.pins().week(week) : com.zianblk.zianutilities.core.pase.MissionBoard.forWeek(week, rules);
    java.util.function.Function<java.util.List<com.zianblk.zianutilities.core.pase.MissionDef>, String> ids = l -> l.isEmpty() ? "-"
        : String.join(", ", l.stream().map(com.zianblk.zianutilities.core.pase.MissionDef::id).toList());
    for (Component line : PaseMessages.missionsSummary(rules.missionsPerDay(), rules.weekly().perWeek(), rules.sourceCap(com.zianblk.zianutilities.core.pase.PaseRules.MISSION), rules.weekly().weeklyCap(),
        rules.resetTime().toString(), rules.weekly().resetDay().name(), PaseModule.config.rouletteEnabled(), String.join(", ", rules.unlockedDimensions()), rules.missions().size(), rules.weekly().pool().size(),
        ids.apply(today), ids.apply(thisWeek)))
      s.sendSuccess(() -> Messages.format(line), false);
    return 1;
  }

  private static int dimensionList(CommandSourceStack s) {
    if (!ready(s)) return 0;
    say(s, PaseMessages.dimensionList(String.join(", ", PaseModule.config.rules().unlockedDimensions())));
    return 1;
  }

  /** Opens or closes a dimension for the daily draw: the file is rewritten atomically (the previous one goes to the config history) and read back. */
  private static int dimension(CommandSourceStack s, String dim, boolean open) {
    if (!ready(s)) return 0;
    java.util.List<String> now = new java.util.ArrayList<>(PaseModule.config.rules().unlockedDimensions());
    if (open == now.contains(dim)) {
      say(s, PaseMessages.dimensionNoChange(dim, open));
      return 0;
    }
    if (open) now.add(dim);
    else now.remove(dim);
    try {
      try {
        PaseModule.history().backup();
      } catch (java.io.IOException | RuntimeException failure) {
        PaseModule.LOG.warn("No se pudo copiar la configuración del pase al historial; el cambio de dimensión se aborta", failure);
        s.sendFailure(Messages.format(PaseMessages.backupFailed(String.valueOf(failure.getMessage()))));
        return 0;
      }
      PaseConfig.saveUnlocked(PaseModule.configPath(), now);
    } catch (java.io.IOException | RuntimeException failure) {
      s.sendFailure(Messages.format(PaseMessages.dimensionFailed(String.valueOf(failure.getMessage()))));
      return 0;
    }
    String error = PaseModule.reload();
    if (error != null) {
      s.sendFailure(Messages.format(PaseMessages.reloadFailed(error)));
      return 0;
    }
    done(s, "dimension " + (open ? "abrir " : "cerrar ") + dim);
    say(s, PaseMessages.dimensionChanged(dim, open));
    if (open && !PaseModule.knownDimension(dim)) say(s, PaseMessages.dimensionUnknown(dim));
    return 1;
  }

  private static int resetPlayer(CommandSourceStack s, ServerPlayer p) {
    if (!ready(s)) return 0;
    PaseModule.engine.resetDaily(p.getUUID());
    done(s, "jugador reiniciar " + p.getGameProfile().getName());
    say(s, PaseMessages.playerReset(p.getGameProfile().getName()));
    return 1;
  }

  private static void done(CommandSourceStack s, String what) {
    PaseModule.audit(s, what);
    try {
      PaseModule.saveAll();
    } catch (java.io.IOException failure) {
      PaseModule.LOG.error("No se pudo guardar el pase tras una acción de admin", failure);
    }
  }
}
