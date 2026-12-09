package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Channel of the pass editor (rewards, missions and settings; OP only, own channel so the pass screen's does not change).
 * pase-editor-2: the state also carries the missions, the weekly pool and the settings (pase-editor-1 only had the rewards). The server keeps the draft and the
 * client sends small actions; it answers each one with the whole draft. Whatever the client sends is checked again on the server.
 */
public final class PaseEditorNetwork {
  static final int MAX_LEVELS = 10_000, MAX_ROWS = 200, TEXT = 8000, ID = 64;
  public static final byte ADD = 1, REMOVE = 2, MOVE = 3, WEIGHT = 4, ACTIVE = 5, QUANTITY = 6, SAVE = 7, UNDO = 8, DISCARD = 9, CLOSE = 10, REFRESH = 11, ENABLE = 12, CMD_VIEW = 13, CMD_ADD = 14, CMD_REMOVE = 15;
  /** Calendar actions: C_ENABLE and C_STREAK take 0/1 in {@code value}, C_CYCLE 7 or 28, C_FINISH 0 restart / 1 hold, C_BIG toggles the day in {@code level}, C_MINUTES takes the minutes. */
  public static final byte C_ENABLE = 30, C_CYCLE = 31, C_BIG = 32, C_MINUTES = 33, C_STREAK = 34, C_FINISH = 35;
  /** The tracks of an action: the ordinal of SeasonDraft.Track. */
  public static final byte FREE = 0, PREMIUM = 1, LOOT = 2, DAILY = 3, WEEKLY = 4, SETTINGS = 5;
  /** The calendar tabs of the editor: its days (like a free track) and its settings. */
  public static final byte CAL_DAYS = 6, CAL_SET = 7;
  /** Mission and settings actions (the track says which pool). M_ADD/M_EDIT: {@code text} is the mission as JSON; M_NUM: {@code text} is the field (weight, target, xp); M_SETTING: {@code text} is the name in the file; M_DIM: {@code text} is the dimension, {@code value} 1 = open. */
  public static final byte M_REMOVE = 20, M_NUM = 21, M_ACTIVE = 22, M_SETTING = 23, M_DIM = 24, M_ADD = 25, M_EDIT = 26;
  /** The kind of a row: the ordinal of PaseReward.Kind (ITEM, COINS, POKEMON, COMMAND, RANDOM). For POKEMON and RANDOM {@code text} is the reward as light JSON (no components). */
  public static final byte ITEM = 0, COINS = 1, POKEMON = 2, COMMAND = 3, RANDOM = 4;

  private PaseEditorNetwork() {}

  /** {@code text}: the item id, the currency, the command or a summary of the Pokemon. {@code problem} is a Tr.enc text, empty when the row is valid. */
  public record RowView(String id, byte kind, ItemStack stack, String text, long quantity, int weight, boolean active, String problem) {}

  public record LevelView(int level, List<RowView> free, List<RowView> premium) {}

  /** A mission of a pool. {@code type} is the ordinal of MissionType, -1 for a name this version does not know; {@code filter} is the entries joined by a space; {@code problem} is a Tr.enc text or empty. */
  public record MissionRow(String id, byte type, String filter, int target, int xp, int weight, boolean active, String dimension, String name, String problem) {}

  /** The missions and settings. {@code settingProblems} holds one Tr.enc text (or empty) for perDay, perWeek, dailyCap, weeklyCap, resetHour, resetDay and the dimensions, in that order. */
  public record MissionsView(List<MissionRow> daily, List<MissionRow> weekly, int perDay, int perWeek, int dailyCap, int dailyCapMax, int weeklyCap, int resetHour, int resetMinute, int resetDay,
      boolean roulette, List<String> unlocked, List<String> known, int eligibleDaily, int eligibleWeekly, boolean dirty, int invalid, String firstProblem, List<String> settingProblems, String unavailable) {}

  /** The calendar draft's settings. {@code problem} is a Tr.enc text, empty when the calendar file can be edited. */
  public record CalView(boolean enabled, int cycleDays, boolean streak, boolean hold, int minOnline, List<Integer> bigDays, String problem) {
    public static final CalView NONE = new CalView(false, 28, true, false, 0, List.of(7, 14, 21, 28), "");
  }

  /** {@code notice} is a Tr.enc text answering the last action ({@code ok} false = it was refused); {@code invalid} counts the rows that stop a save. */
  public record State(String session, String seasonId, int levelCap, int extraEvery, boolean op4, boolean dirty, List<LevelView> levels, List<RowView> loot,
      int invalid, String firstProblem, String notice, boolean ok, MissionsView missions, boolean active, List<String> commands, CalView cal) implements CustomPacketPayload {
    public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "pase_editor_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(State::write, State::read);

    private static void write(RegistryFriendlyByteBuf b, State s) {
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.session, 36);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.seasonId, ID);
      b.writeVarInt(s.levelCap);
      b.writeVarInt(s.extraEvery);
      b.writeBoolean(s.op4);
      b.writeBoolean(s.dirty);
      b.writeVarInt(s.levels.size());
      for (LevelView l : s.levels) {
        b.writeVarInt(l.level);
        writeRows(b, l.free);
        writeRows(b, l.premium);
      }
      writeRows(b, s.loot);
      b.writeVarInt(s.invalid);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.firstProblem, TEXT);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.notice, TEXT);
      b.writeBoolean(s.ok);
      writeMissions(b, s.missions);
      b.writeBoolean(s.active);
      writeStrings(b, s.commands);
      b.writeBoolean(s.cal.enabled);
      b.writeVarInt(s.cal.cycleDays);
      b.writeBoolean(s.cal.streak);
      b.writeBoolean(s.cal.hold);
      b.writeVarInt(s.cal.minOnline);
      b.writeVarInt(s.cal.bigDays.size());
      for (int d : s.cal.bigDays) b.writeVarInt(d);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.cal.problem, TEXT);
    }

    private static void writeMissions(RegistryFriendlyByteBuf b, MissionsView m) {
      writeMissionRows(b, m.daily);
      writeMissionRows(b, m.weekly);
      for (int v : new int[] {m.perDay, m.perWeek, m.dailyCap, m.dailyCapMax, m.weeklyCap, m.resetHour, m.resetMinute, m.resetDay}) b.writeVarInt(v);
      b.writeBoolean(m.roulette);
      writeStrings(b, m.unlocked);
      writeStrings(b, m.known);
      b.writeVarInt(m.eligibleDaily);
      b.writeVarInt(m.eligibleWeekly);
      b.writeBoolean(m.dirty);
      b.writeVarInt(m.invalid);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, m.firstProblem, TEXT);
      writeStrings(b, m.settingProblems);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, m.unavailable, TEXT);
    }

    private static void writeStrings(RegistryFriendlyByteBuf b, List<String> list) {
      b.writeVarInt(list.size());
      for (String s : list) com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s, TEXT);
    }

    private static List<String> readStrings(RegistryFriendlyByteBuf b) {
      int n = bounded(b.readVarInt(), MAX_ROWS);
      List<String> out = new ArrayList<>();
      for (int i = 0; i < n; i++) out.add(b.readUtf(TEXT));
      return List.copyOf(out);
    }

    private static void writeMissionRows(RegistryFriendlyByteBuf b, List<MissionRow> rows) {
      b.writeVarInt(rows.size());
      for (MissionRow r : rows) {
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, r.id, ID);
        b.writeByte(r.type);
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, r.filter, TEXT);
        b.writeVarInt(r.target);
        b.writeVarInt(r.xp);
        b.writeVarInt(r.weight);
        b.writeBoolean(r.active);
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, r.dimension, 128);
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, r.name, 128);
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, r.problem, TEXT);
      }
    }

    private static List<MissionRow> readMissionRows(RegistryFriendlyByteBuf b) {
      int n = bounded(b.readVarInt(), MAX_ROWS);
      List<MissionRow> rows = new ArrayList<>();
      for (int i = 0; i < n; i++) rows.add(new MissionRow(b.readUtf(ID), b.readByte(), b.readUtf(TEXT), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readUtf(128), b.readUtf(128), b.readUtf(TEXT)));
      return List.copyOf(rows);
    }

    private static MissionsView readMissions(RegistryFriendlyByteBuf b) {
      List<MissionRow> daily = readMissionRows(b), weekly = readMissionRows(b);
      int perDay = b.readVarInt(), perWeek = b.readVarInt(), dailyCap = b.readVarInt(), dailyCapMax = b.readVarInt(), weeklyCap = b.readVarInt(), hour = b.readVarInt(), minute = b.readVarInt(), day = b.readVarInt();
      boolean roulette = b.readBoolean();
      List<String> unlocked = readStrings(b), known = readStrings(b);
      int eligibleDaily = b.readVarInt(), eligibleWeekly = b.readVarInt();
      boolean dirty = b.readBoolean();
      int invalid = b.readVarInt();
      String first = b.readUtf(TEXT);
      return new MissionsView(daily, weekly, perDay, perWeek, dailyCap, dailyCapMax, weeklyCap, hour, minute, day, roulette, unlocked, known, eligibleDaily, eligibleWeekly, dirty, invalid, first, readStrings(b), b.readUtf(TEXT));
    }

    private static CalView readCal(RegistryFriendlyByteBuf b) {
      boolean enabled = b.readBoolean();
      int cycle = b.readVarInt();
      boolean streak = b.readBoolean(), hold = b.readBoolean();
      int minutes = b.readVarInt(), n = bounded(b.readVarInt(), 28);
      List<Integer> big = new ArrayList<>();
      for (int i = 0; i < n; i++) big.add(b.readVarInt());
      return new CalView(enabled, cycle, streak, hold, minutes, List.copyOf(big), b.readUtf(TEXT));
    }

    private static State read(RegistryFriendlyByteBuf b) {
      String session = b.readUtf(36), seasonId = b.readUtf(ID);
      int cap = b.readVarInt(), every = b.readVarInt();
      boolean op4 = b.readBoolean(), dirty = b.readBoolean();
      int n = bounded(b.readVarInt(), MAX_LEVELS);
      List<LevelView> levels = new ArrayList<>();
      for (int i = 0; i < n; i++) levels.add(new LevelView(b.readVarInt(), readRows(b), readRows(b)));
      List<RowView> loot = readRows(b);
      return new State(session, seasonId, cap, every, op4, dirty, List.copyOf(levels), loot, b.readVarInt(), b.readUtf(TEXT), b.readUtf(TEXT), b.readBoolean(), readMissions(b), b.readBoolean(), readStrings(b), readCal(b));
    }

    private static void writeRows(RegistryFriendlyByteBuf b, List<RowView> rows) {
      b.writeVarInt(rows.size());
      for (RowView r : rows) {
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, r.id, ID);
        b.writeByte(r.kind);
        com.zianblk.zianutilities.neoforge.PayloadSafe.stack(b, r.stack);
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, r.text, TEXT);
        b.writeVarLong(r.quantity);
        b.writeVarInt(r.weight);
        b.writeBoolean(r.active);
        com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, r.problem, TEXT);
      }
    }

    private static List<RowView> readRows(RegistryFriendlyByteBuf b) {
      int n = bounded(b.readVarInt(), MAX_ROWS);
      List<RowView> rows = new ArrayList<>();
      for (int i = 0; i < n; i++) rows.add(new RowView(b.readUtf(ID), b.readByte(), ItemStack.OPTIONAL_STREAM_CODEC.decode(b), b.readUtf(TEXT), b.readVarLong(), b.readVarInt(), b.readBoolean(), b.readUtf(TEXT)));
      return List.copyOf(rows);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** The player asks for the editor (the button of the pass screen). */
  public record Open() implements CustomPacketPayload {
    public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "pase_editor_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.unit(new Open());

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** {@code text} is a reward as the season file writes it (ADD only); {@code value} is the weight, the delta, the quantity or 0/1. */
  public record Action(String session, byte op, byte track, int level, int index, long value, String text) implements CustomPacketPayload {
    public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "pase_editor_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of(
        (b, a) -> {
          com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, a.session, 36);
          b.writeByte(a.op);
          b.writeByte(a.track);
          b.writeVarInt(a.level);
          b.writeVarInt(a.index);
          b.writeVarLong(a.value);
          com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, a.text, TEXT);
        },
        b -> new Action(b.readUtf(36), b.readByte(), b.readByte(), b.readVarInt(), b.readVarInt(), b.readVarLong(), b.readUtf(TEXT)));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  static int bounded(int n, int max) {
    if (n < 0 || n > max) throw new IllegalArgumentException("Invalid pase editor packet length");
    return n;
  }

  public static void register(RegisterPayloadHandlersEvent event) {
    var r = event.registrar("pase-editor-4").executesOn(net.neoforged.neoforge.network.registration.HandlerThread.MAIN);
    r.playToClient(State.TYPE, State.CODEC, (state, ctx) -> com.zianblk.zianutilities.neoforge.pase.client.PaseEditorScreen.receive(state));
    r.playToServer(Open.TYPE, Open.CODEC, (open, ctx) -> {
      if (ctx.player() instanceof ServerPlayer p) PaseEditor.open(p);
    });
    r.playToServer(Action.TYPE, Action.CODEC, (a, ctx) -> {
      if (ctx.player() instanceof ServerPlayer p) PaseEditor.handle(p, a);
    });
  }

  public static void send(String session, byte op, int track, int level, int index, long value, String text) {
    PacketDistributor.sendToServer(new Action(session, op, (byte) track, level, index, value, text));
  }

  public static void sendOpen() { PacketDistributor.sendToServer(new Open()); }

  /** The hub button: the same as the command. */
  public static void openFor(ServerPlayer p) { PaseEditor.open(p); }

  static void send(ServerPlayer p, State state) { PacketDistributor.sendToPlayer(p, state); }
}
