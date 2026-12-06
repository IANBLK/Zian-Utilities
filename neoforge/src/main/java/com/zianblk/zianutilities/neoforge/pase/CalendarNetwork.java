package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.pase.CalendarEngine;
import com.zianblk.zianutilities.core.pase.PaseScreenModel;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Reward;
import com.zianblk.zianutilities.core.pase.PaseSession;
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
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * The calendar screen. Same pattern as the pass screen: the server opens a session (a token the client echoes, 2 minutes of life, one action every 250 ms) and
 * answers each action with the whole small state (at most 28 days, 4 prizes each, never a command). The claim runs the same server path whatever the client says it clicked.
 */
public final class CalendarNetwork {
  private static final Map<UUID, PaseSession> sessions = new HashMap<>();
  static final int NOTICE = 600;

  private CalendarNetwork() {}

  /** {@code state} is the ordinal of CalendarEngine.SlotState. */
  public record Slot(int day, byte state, boolean big, List<Reward> rewards) {}

  /** {@code notice} is a Tr.enc text answering the last action (empty = nothing to say); {@code ok} false means it was refused. */
  public record State(boolean open, String session, int cycleDays, int cycle, int claimed, boolean claimedToday, boolean canClaim, int minutesLeft, int minRequired, int pending, int review,
      int streak, boolean streakOn, boolean streakLost, boolean completed, long resetSeconds, List<Slot> slots, String notice, boolean ok) implements CustomPacketPayload {
    public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "calendar_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(State::write, State::read);

    private static void write(RegistryFriendlyByteBuf b, State s) {
      b.writeBoolean(s.open);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.session, 36);
      b.writeVarInt(s.cycleDays);
      b.writeVarInt(s.cycle);
      b.writeVarInt(s.claimed);
      b.writeBoolean(s.claimedToday);
      b.writeBoolean(s.canClaim);
      b.writeVarInt(s.minutesLeft);
      b.writeVarInt(s.minRequired);
      b.writeVarInt(s.pending);
      b.writeVarInt(s.review);
      b.writeVarInt(s.streak);
      b.writeBoolean(s.streakOn);
      b.writeBoolean(s.streakLost);
      b.writeBoolean(s.completed);
      b.writeVarLong(s.resetSeconds);
      b.writeVarInt(s.slots.size());
      for (Slot d : s.slots) {
        b.writeVarInt(d.day);
        b.writeByte(d.state);
        b.writeBoolean(d.big);
        b.writeVarInt(d.rewards.size());
        for (Reward r : d.rewards) PaseNetwork.State.writeReward(b, r);
      }
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.notice, NOTICE);
      b.writeBoolean(s.ok);
    }

    private static State read(RegistryFriendlyByteBuf b) {
      boolean open = b.readBoolean();
      String session = b.readUtf(36);
      int cycleDays = b.readVarInt(), cycle = b.readVarInt(), claimed = b.readVarInt();
      boolean claimedToday = b.readBoolean(), canClaim = b.readBoolean();
      int minutesLeft = b.readVarInt(), minRequired = b.readVarInt(), pending = b.readVarInt(), review = b.readVarInt(), streak = b.readVarInt();
      boolean streakOn = b.readBoolean(), streakLost = b.readBoolean(), completed = b.readBoolean();
      long reset = b.readVarLong();
      int n = PaseNetwork.bounded(b.readVarInt(), 28);
      List<Slot> slots = new ArrayList<>();
      for (int i = 0; i < n; i++) {
        int day = b.readVarInt();
        byte st = b.readByte();
        boolean big = b.readBoolean();
        int rn = PaseNetwork.bounded(b.readVarInt(), PaseScreenModel.MAX_REWARDS);
        List<Reward> rewards = new ArrayList<>();
        for (int k = 0; k < rn; k++) rewards.add(PaseNetwork.State.readReward(b));
        slots.add(new Slot(day, st, big, List.copyOf(rewards)));
      }
      return new State(open, session, cycleDays, cycle, claimed, claimedToday, canClaim, minutesLeft, minRequired, pending, review, streak, streakOn, streakLost, completed, reset, List.copyOf(slots), b.readUtf(NOTICE), b.readBoolean());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** {@code kind}: 1 refresh, 2 claim, 3 close. */
  public static final byte KIND_REFRESH = 1, KIND_CLAIM = 2, KIND_CLOSE = 3;

  public record Action(String session, byte kind) implements CustomPacketPayload {
    public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "calendar_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of((b, a) -> {
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, a.session, 36);
      b.writeByte(a.kind);
    }, b -> new Action(b.readUtf(36), b.readByte()));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  public static void register(RegisterPayloadHandlersEvent event) {
    var r = event.registrar("calendar-1").executesOn(net.neoforged.neoforge.network.registration.HandlerThread.MAIN);
    r.playToClient(State.TYPE, State.CODEC, (state, ctx) -> com.zianblk.zianutilities.neoforge.pase.client.CalendarScreen.receive(state));
    r.playToServer(Action.TYPE, Action.CODEC, CalendarNetwork::handle);
  }

  public static void send(String session, byte kind) { PacketDistributor.sendToServer(new Action(session, kind)); }

  /** Opens the screen (the command and the hub card). */
  public static void open(ServerPlayer p) {
    try {
      if (!CalendarModule.active()) {
        p.sendSystemMessage(Messages.format(CalendarMessages.off()));
        return;
      }
      if (!UtilitiesPermissions.allows(p, "calendario.use", false)) {
        p.sendSystemMessage(Messages.format(CalendarMessages.noPermission()));
        return;
      }
      if (!NetworkRegistry.hasChannel(p.connection, State.TYPE.id())) {
        p.sendSystemMessage(Messages.format(Tr.c("zianutilities.calendar.msg.client_missing", "Instala Zian Utilities también en el cliente para abrir el Diario del entrenador.")));
        return;
      }
      sessions.keySet().removeIf(id -> CalendarModule.server.getPlayerList().getPlayer(id) == null);
      var s = new PaseSession(System.currentTimeMillis());
      sessions.put(p.getUUID(), s);
      p.closeContainer();
      PacketDistributor.sendToPlayer(p, view(p, s, true, "", true));
    } catch (RuntimeException failure) {
      CalendarModule.LOG.error("No se pudo abrir el calendario para {}", p.getGameProfile().getName(), failure);
    }
  }

  private static void handle(Action a, IPayloadContext ctx) {
    if (!(ctx.player() instanceof ServerPlayer p)) return;
    PaseSession s = sessions.get(p.getUUID());
    long now = System.currentTimeMillis();
    if (s == null || !s.accept(a.session, now)) {
      sessions.remove(p.getUUID());
      p.sendSystemMessage(Messages.format(Tr.c("zianutilities.calendar.msg.session_expired", "La sesión venció; abre de nuevo el Diario del entrenador.")));
      return;
    }
    if (a.kind == KIND_CLOSE) {
      sessions.remove(p.getUUID());
      return;
    }
    if (s.throttled(now)) return;
    try {
      if (!CalendarModule.active() || !UtilitiesPermissions.allows(p, "calendario.use", false)) {
        sessions.remove(p.getUUID());
        return;
      }
      String notice = "";
      boolean ok = true;
      switch (a.kind) {
        case KIND_REFRESH -> { }
        case KIND_CLAIM -> {
          var out = CalendarModule.claim(p);
          notice = out.notice();
          ok = out.ok();
        }
        default -> throw new IllegalArgumentException("kind " + a.kind);
      }
      PacketDistributor.sendToPlayer(p, view(p, s, false, notice, ok));
    } catch (RuntimeException invalid) {
      sessions.remove(p.getUUID());
      CalendarModule.LOG.warn("Acción de calendario inválida de {}: {}", p.getGameProfile().getName(), invalid.toString());
    }
  }

  static State view(ServerPlayer p, PaseSession s, boolean open, String notice, boolean ok) {
    var c = CalendarModule.store.get(p.getUUID());
    var v = CalendarEngine.view(c, CalendarModule.config, CalendarModule.today(), CalendarModule.alive.days());
    List<Slot> slots = new ArrayList<>();
    for (var d : v.slots()) {
      List<Reward> rewards = new ArrayList<>();
      for (var r : d.rewards()) rewards.add(PaseScreenModel.reward(r));
      slots.add(new Slot(d.day(), (byte) d.state().ordinal(), d.big(), rewards));
    }
    return new State(open, s.token.toString(), v.cycleDays(), v.cycle(), v.claimed(), v.claimedToday(), v.canClaim(), v.minutesLeft(), v.minRequired(), v.pending(), v.review(), v.streak(), v.streakOn(), v.streakLost(), v.completed(),
        CalendarModule.secondsToReset(), List.copyOf(slots), notice, ok);
  }
}
