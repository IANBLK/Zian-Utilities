package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.PaseScreenModel;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Cell;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.CellState;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Kind;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Reward;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Row;
import com.zianblk.zianutilities.core.pase.PaseSession;
import com.zianblk.zianutilities.core.pase.PlayerPase;
import com.zianblk.zianutilities.core.pase.Season;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * The pass screen. Same pattern as the breeding screen: the server opens a session (a token the client must echo, 2 minutes
 * of life, one action every 250 ms) and answers every action with a compact state of one page. The client only asks for a
 * page of a season or to claim; the claim runs the same server path as /ZianUtilities pase reclamar.
 */
public final class PaseNetwork {
  private static final Map<UUID, PaseSession> sessions = new HashMap<>();
  private static final int MAX_MISSIONS = com.zianblk.zianutilities.core.pase.PaseRules.MAX_PER_DAY, ID_MAX = 48;

  private PaseNetwork() {}

  /** {@code name} is the translatable title the server built (the screen has no filter or registry to build it). */
  public record Mission(String id, MissionType type, Component name, int progress, int target, int xp, boolean done) {}

  /** {@code previousId} is empty when the previous season is not offered; {@code season} is 0 (current) or 1 (previous). */
  public record State(boolean open, String session, int season, String seasonId, String previousId, int level, long xpInto, int xpPerLevel, int maxLevel,
      int extra, int maxExtra, long extraInto, int extraXp, boolean premium, boolean boost, long today, long capTotal, long daysLeft, long resetSeconds,
      long claimable, PaseScreenModel.Page page, List<Mission> missions, List<Mission> weekly, long weekResetSeconds, long weeklyXp, long weeklyCap, int myPage,
      int firstClaimPage, long blocked, List<PaseScreenModel.Roulette> roulette, boolean canEdit) implements CustomPacketPayload {
    public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "pase_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(State::write, State::read);

    private static void write(RegistryFriendlyByteBuf b, State s) {
      b.writeBoolean(s.open);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.session, 36);
      b.writeVarInt(s.season);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.seasonId, 64);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.previousId, 64);
      b.writeVarInt(s.level);
      b.writeVarLong(s.xpInto);
      b.writeVarInt(s.xpPerLevel);
      b.writeVarInt(s.maxLevel);
      b.writeVarInt(s.extra);
      b.writeVarInt(s.maxExtra);
      b.writeVarLong(s.extraInto);
      b.writeVarInt(s.extraXp);
      b.writeBoolean(s.premium);
      b.writeBoolean(s.boost);
      b.writeVarLong(s.today);
      b.writeVarLong(s.capTotal);
      b.writeVarLong(s.daysLeft);
      b.writeVarLong(s.resetSeconds);
      b.writeVarLong(s.claimable);
      b.writeVarInt(s.page.index());
      b.writeVarInt(s.page.pages());
      b.writeBoolean(s.page.extra());
      b.writeBoolean(s.page.available());
      b.writeVarInt(s.page.rows().size());
      for (Row r : s.page.rows()) {
        b.writeVarInt(r.level());
        writeCell(b, r.free());
        writeCell(b, r.paid());
      }
      b.writeVarInt(s.missions.size());
      for (Mission m : s.missions) {
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, m.id, ID_MAX);
        b.writeVarInt(m.type.ordinal());
        ComponentSerialization.STREAM_CODEC.encode(b, m.name);
        b.writeVarInt(m.progress);
        b.writeVarInt(m.target);
        b.writeVarInt(m.xp);
        b.writeBoolean(m.done);
      }
      b.writeVarInt(s.weekly.size());
      for (Mission m : s.weekly) {
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, m.id, ID_MAX);
        b.writeVarInt(m.type.ordinal());
        ComponentSerialization.STREAM_CODEC.encode(b, m.name);
        b.writeVarInt(m.progress);
        b.writeVarInt(m.target);
        b.writeVarInt(m.xp);
        b.writeBoolean(m.done);
      }
      b.writeVarLong(s.weekResetSeconds);
      b.writeVarLong(s.weeklyXp);
      b.writeVarLong(s.weeklyCap);
      b.writeVarInt(s.myPage);
      b.writeVarInt(s.firstClaimPage + 1);
      b.writeVarLong(s.blocked);
      b.writeVarInt(s.roulette.size());
      for (PaseScreenModel.Roulette r : s.roulette) {
        b.writeVarInt(r.level());
        b.writeBoolean(r.delivered());
        writeReward(b, r.result());
        b.writeVarInt(r.fillers().size());
        for (Reward f : r.fillers()) writeReward(b, f);
      }
      b.writeBoolean(s.canEdit);
    }

    private static State read(RegistryFriendlyByteBuf b) {
      boolean open = b.readBoolean();
      String session = b.readUtf(36), seasonId;
      int season = bounded(b.readVarInt(), 1);
      seasonId = b.readUtf(64);
      String previousId = b.readUtf(64);
      int level = b.readVarInt();
      long xpInto = b.readVarLong();
      int xpPerLevel = b.readVarInt(), maxLevel = b.readVarInt(), extra = b.readVarInt(), maxExtra = b.readVarInt();
      long extraInto = b.readVarLong();
      int extraXp = b.readVarInt();
      boolean premium = b.readBoolean(), boost = b.readBoolean();
      long today = b.readVarLong(), capTotal = b.readVarLong(), daysLeft = b.readVarLong(), resetSeconds = b.readVarLong(), claimable = b.readVarLong();
      int index = b.readVarInt(), pages = b.readVarInt();
      boolean isExtra = b.readBoolean(), available = b.readBoolean();
      int n = bounded(b.readVarInt(), PaseScreenModel.PAGE_SIZE);
      List<Row> rows = new ArrayList<>();
      for (int i = 0; i < n; i++) rows.add(new Row(b.readVarInt(), readCell(b), readCell(b)));
      int m = bounded(b.readVarInt(), MAX_MISSIONS);
      MissionType[] types = MissionType.values();
      List<Mission> missions = new ArrayList<>();
      for (int i = 0; i < m; i++) missions.add(readMission(b, types));
      int w = bounded(b.readVarInt(), MAX_MISSIONS);
      List<Mission> weekly = new ArrayList<>();
      for (int i = 0; i < w; i++) weekly.add(readMission(b, types));
      long weekReset = b.readVarLong(), weeklyXp = b.readVarLong(), weeklyCap = b.readVarLong();
      int myPage = b.readVarInt(), firstClaim = b.readVarInt() - 1;
      long blocked = b.readVarLong();
      int rn = bounded(b.readVarInt(), 1);
      List<PaseScreenModel.Roulette> roulette = new ArrayList<>();
      for (int i = 0; i < rn; i++) {
        int rl = b.readVarInt();
        boolean rd = b.readBoolean();
        Reward result = readReward(b);
        int fn = bounded(b.readVarInt(), PaseScreenModel.MAX_FILLERS);
        List<Reward> fillers = new ArrayList<>();
        for (int k = 0; k < fn; k++) fillers.add(readReward(b));
        roulette.add(new PaseScreenModel.Roulette(rl, rd, result, fillers));
      }
      return new State(open, session, season, seasonId, previousId, level, xpInto, xpPerLevel, maxLevel, extra, maxExtra, extraInto, extraXp, premium, boost,
          today, capTotal, daysLeft, resetSeconds, claimable, new PaseScreenModel.Page(index, pages, isExtra, available, List.copyOf(rows)), List.copyOf(missions),
          List.copyOf(weekly), weekReset, weeklyXp, weeklyCap, myPage, firstClaim, blocked, List.copyOf(roulette), b.readBoolean());
    }

    private static Mission readMission(RegistryFriendlyByteBuf b, MissionType[] types) {
      return new Mission(b.readUtf(ID_MAX), types[bounded(b.readVarInt(), types.length - 1)], ComponentSerialization.STREAM_CODEC.decode(b), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readBoolean());
    }

    static void writeReward(RegistryFriendlyByteBuf b, Reward r) {
      b.writeVarInt(r.kind().ordinal());
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, r.text(), PaseScreenModel.MAX_TEXT);
      b.writeVarLong(r.amount());
      if (r.kind() == Kind.POKEMON) {
        b.writeVarInt(r.flags());
        b.writeVarInt(r.ivMin());
        b.writeVarInt(r.ivMax());
      }
      if (r.kind() != Kind.RANDOM) return;
      b.writeVarInt(r.choices().size());
      for (PaseScreenModel.Choice c : r.choices()) {
        writeReward(b, c.reward());
        b.writeVarInt(c.weight());
      }
    }

    static Reward readReward(RegistryFriendlyByteBuf b) {
      Kind kind = Kind.values()[bounded(b.readVarInt(), Kind.values().length - 1)];
      String text = b.readUtf(PaseScreenModel.MAX_TEXT);
      long amount = b.readVarLong();
      if (kind == Kind.POKEMON) return new Reward(kind, text, amount, List.of(), bounded(b.readVarInt(), 15), bounded(b.readVarInt(), 31), bounded(b.readVarInt(), 31));
      if (kind != Kind.RANDOM) return new Reward(kind, text, amount);
      int n = bounded(b.readVarInt(), PaseScreenModel.MAX_CHOICES);
      List<PaseScreenModel.Choice> choices = new ArrayList<>();
      for (int i = 0; i < n; i++) {
        Reward inner = readReward(b);
        if (inner.kind() == Kind.RANDOM) throw new IllegalArgumentException("Invalid pase packet: nested random prize");
        choices.add(new PaseScreenModel.Choice(inner, b.readVarInt()));
      }
      return new Reward(kind, text, amount, choices);
    }

    private static void writeCell(RegistryFriendlyByteBuf b, Cell c) {
      b.writeVarInt(c.state().ordinal());
      b.writeVarInt(c.rewards().size());
      for (Reward r : c.rewards()) writeReward(b, r);
    }

    private static Cell readCell(RegistryFriendlyByteBuf b) {
      CellState state = CellState.values()[bounded(b.readVarInt(), CellState.values().length - 1)];
      int n = bounded(b.readVarInt(), PaseScreenModel.MAX_REWARDS);
      List<Reward> rewards = new ArrayList<>();
      for (int i = 0; i < n; i++) rewards.add(readReward(b));
      return new Cell(state, rewards);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** KIND_PAGE also refreshes; the season is 0 (current) or 1 (previous). */
  public static final byte KIND_PAGE = 1, KIND_CLAIM = 2, KIND_CLOSE = 3, KIND_DELIVER = 4, KIND_CLAIM_ONE = 5;

  /** {@code track} (0 free, 1 premium, 2 extra) and {@code level} only matter for KIND_CLAIM_ONE. */
  public record Action(String session, byte kind, byte season, int page, String mission, byte track, int level) implements CustomPacketPayload {
    public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "pase_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of(
        (b, a) -> {
          com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, a.session, 36);
          b.writeByte(a.kind);
          b.writeByte(a.season);
          b.writeVarInt(a.page);
          com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, a.mission, ID_MAX);
          b.writeByte(a.track);
          b.writeVarInt(a.level);
        },
        b -> new Action(b.readUtf(36), b.readByte(), b.readByte(), b.readVarInt(), b.readUtf(ID_MAX), b.readByte(), b.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  static int bounded(int n, int max) {
    if (n < 0 || n > max) throw new IllegalArgumentException("Invalid pase packet length");
    return n;
  }

  public static void register(RegisterPayloadHandlersEvent event) {
    var r = event.registrar("pase-ui-5").executesOn(net.neoforged.neoforge.network.registration.HandlerThread.MAIN);
    r.playToClient(State.TYPE, State.CODEC, (state, ctx) -> com.zianblk.zianutilities.neoforge.pase.client.PaseScreen.receive(state));
    r.playToServer(Action.TYPE, Action.CODEC, PaseNetwork::handle);
  }

  public static void send(State state, byte kind, int season, int page) {
    send(state, kind, season, page, "");
  }

  public static void send(State state, byte kind, int season, int page, String mission) {
    PacketDistributor.sendToServer(new Action(state.session(), kind, (byte) season, page, mission, (byte) 0, 0));
  }

  /** Claims only the card of this track (0 free, 1 premium, 2 extra) and level. */
  public static void sendClaimOne(State state, int season, int page, int track, int level) {
    PacketDistributor.sendToServer(new Action(state.session(), KIND_CLAIM_ONE, (byte) season, page, "", (byte) track, level));
  }

  /** Opens the screen: same permission as /ZianUtilities pase ver. */
  public static void open(ServerPlayer p) {
    try {
      if (!PaseModule.active()) {
        p.sendSystemMessage(Messages.format(PaseMessages.off(PaseModule.problem)));
        return;
      }
      if (!UtilitiesPermissions.allows(p, "pase.use", false)) {
        p.sendSystemMessage(Messages.format(PaseMessages.noPermission()));
        return;
      }
      if (!NetworkRegistry.hasChannel(p.connection, State.TYPE.id())) {
        p.sendSystemMessage(Messages.format(Tr.c("zianutilities.pase.ui.client_missing", "Instala Zian Utilities también en el cliente para abrir el pase")));
        return;
      }
      sessions.keySet().removeIf(id -> PaseModule.server.getPlayerList().getPlayer(id) == null);
      var s = new PaseSession(System.currentTimeMillis());
      sessions.put(p.getUUID(), s);
      p.closeContainer();
      PacketDistributor.sendToPlayer(p, view(p, s, true, 0, 0, null));
    } catch (RuntimeException failure) {
      PaseModule.LOG.error("No se pudo abrir el pase para {}", p.getGameProfile().getName(), failure);
      p.sendSystemMessage(Messages.format(PaseMessages.failed(String.valueOf(failure.getMessage()))));
    }
  }

  private static void handle(Action a, IPayloadContext ctx) {
    if (!(ctx.player() instanceof ServerPlayer p)) return;
    PaseSession s = sessions.get(p.getUUID());
    long now = System.currentTimeMillis();
    if (s == null || !s.accept(a.session, now)) {
      sessions.remove(p.getUUID());
      p.sendSystemMessage(Messages.format(Tr.c("zianutilities.pase.ui.session_expired", "La sesión venció; abre de nuevo el pase")));
      return;
    }
    if (a.kind == KIND_CLOSE) {
      sessions.remove(p.getUUID());
      return;
    }
    if (s.throttled(now)) return;
    try {
      if (!PaseModule.active() || !UtilitiesPermissions.allows(p, "pase.use", false)) {
        sessions.remove(p.getUUID());
        return;
      }
      PaseScreenModel.Roulette roulette = null;
      switch (a.kind) {
        case KIND_PAGE -> {}
        case KIND_CLAIM -> {
          var report = PaseCommands.claimReport(p, failure -> p.sendSystemMessage(Messages.format(failure)));
          /* The prizes are already delivered or kept pending by the journal: the roulette only shows what the server decided. */
          if (report != null) roulette = PaseScreenModel.roulette(report, PaseRewards.rewardsOf(PaseModule.seasons.current().id()), PaseModule.config.rouletteEnabled());
        }
        case KIND_CLAIM_ONE -> {
          /* Season, track, level and premium are checked here, whatever the client says it clicked. */
          if (a.season != 0 && a.season != 1) throw new IllegalArgumentException("season " + a.season);
          Season prev = PaseModule.seasons.previous();
          if (a.season == 1 && !PaseScreenModel.previousOffered(PaseModule.store.get(p.getUUID()), PaseModule.config.rules(), prev)) throw new IllegalArgumentException("previous season not offered");
          String id = a.season == 0 ? PaseModule.seasons.current().id() : prev.id();
          var track = PaseScreenModel.checkClaim(PaseModule.config.rules(), a.season == 0, PaseModule.store.get(p.getUUID()).premium.contains(id), a.track, a.level);
          var report = PaseCommands.claimReport(p, failure -> p.sendSystemMessage(Messages.format(failure)), com.zianblk.zianutilities.core.pase.PrizeClaimer.only(id, track, a.level));
          if (report != null) roulette = PaseScreenModel.roulette(report, PaseRewards.rewardsOf(id), PaseModule.config.rouletteEnabled());
        }
        case KIND_DELIVER -> PaseSources.deliver(p, a.mission);
        default -> throw new IllegalArgumentException("kind " + a.kind);
      }
      PacketDistributor.sendToPlayer(p, view(p, s, false, a.season, a.page, roulette));
    } catch (RuntimeException invalid) {
      // A season or page the screen could never ask for: drop the session, the player reopens it.
      sessions.remove(p.getUUID());
      PaseModule.LOG.warn("Acción de pase inválida de {}: {}", p.getGameProfile().getName(), invalid.toString());
    }
  }

  /** The state of one page. On open the page is the one of the level the player is on; afterwards it is the page the client asked for. Runs on the server thread. */
  static State view(ServerPlayer p, PaseSession s, boolean open, int season, int page, PaseScreenModel.Roulette roulette) {
    if (season != 0 && season != 1) throw new IllegalArgumentException("season " + season);
    var rules = PaseModule.config.rules();
    var v = PaseModule.engine.view(p.getUUID());
    if (v == null) throw new IllegalStateException(PaseMessages.lockedFile().getString());
    PlayerPase pp = PaseModule.store.get(p.getUUID());
    PaseRewards.sync(pp);
    Season prev = PaseModule.seasons.previous();
    boolean offered = PaseScreenModel.previousOffered(pp, rules, prev);
    if (season == 1 && !offered) throw new IllegalArgumentException("previous season not offered");
    boolean current = season == 0;
    String id = current ? v.seasonId() : prev.id();
    long xp = pp.xp(id);
    int level = current ? v.level() : (int) (xp / rules.xpPerLevel());
    int shownPage = open ? PaseScreenModel.pageOfLevel(rules, level + 1) : page;
    var model = PaseScreenModel.page(pp, rules, PaseRewards.rewardsOf(id), id, current, shownPage);
    List<Mission> missions = new ArrayList<>();
    for (var m : v.missions()) if (missions.size() < MAX_MISSIONS) missions.add(new Mission(m.def().id(), m.type(), PaseMessages.missionTitle(m.def(), PaseSources.lang(p)), m.progress(), m.target(), m.xp(), m.done()));
    List<Mission> weekly = new ArrayList<>();
    var wv = PaseModule.engine.weekly(p.getUUID());
    if (wv != null) for (var m : wv.lines()) if (weekly.size() < MAX_MISSIONS) weekly.add(new Mission(m.def().id(), m.type(), PaseMessages.missionTitle(m.def(), PaseSources.lang(p)), m.progress(), m.target(), m.xp(), m.done()));
    var now = PaseModule.CLOCK.instant();
    return new State(open, s.token.toString(), season, id, offered ? prev.id() : "", level, current ? v.xpIntoLevel() : xp % rules.xpPerLevel(), rules.xpPerLevel(), rules.levels(),
        current ? v.extraLevels() : 0, current ? rules.maxExtraLevels() : 0, current ? v.extraIntoLevel() : 0, rules.extraLevelXp(), pp.premium.contains(id), v.boost(),
        v.capTotal() - v.capLeft(), v.capTotal(), v.daysLeft(), PaseScreenModel.secondsToReset(rules, PaseModule.CLOCK.instant()), PaseScreenModel.claimable(pp), model, List.copyOf(missions),
        List.copyOf(weekly), PaseScreenModel.secondsToWeeklyReset(rules, now), wv == null ? 0 : wv.xp(), wv == null ? 0 : wv.cap(), PaseScreenModel.myPage(rules, level, current ? v.extraLevels() : 0, current),
        PaseScreenModel.firstClaimablePage(pp, rules, id, current), PaseScreenModel.blocked(pp), roulette == null ? List.of() : List.of(roulette), UtilitiesPermissions.opOnly(p, "admin.pase"));
  }
}
