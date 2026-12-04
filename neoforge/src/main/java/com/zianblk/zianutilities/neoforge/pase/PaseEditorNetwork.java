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
 * Channel of the rewards editor (OP only, own channel so the pass screen's does not change). The server keeps the draft and the
 * client sends small actions; it answers each one with the whole draft. Whatever the client sends is checked again on the server.
 */
public final class PaseEditorNetwork {
  static final int MAX_LEVELS = 100, MAX_ROWS = 200, TEXT = 8000, ID = 64;
  public static final byte ADD = 1, REMOVE = 2, MOVE = 3, WEIGHT = 4, ACTIVE = 5, QUANTITY = 6, SAVE = 7, UNDO = 8, DISCARD = 9, CLOSE = 10, REFRESH = 11;
  /** The tracks of an action: the ordinal of SeasonDraft.Track. */
  public static final byte FREE = 0, PREMIUM = 1, LOOT = 2;
  /** The kind of a row: the ordinal of PaseReward.Kind (ITEM, COINS, POKEMON, COMMAND). */
  public static final byte ITEM = 0, COINS = 1, POKEMON = 2, COMMAND = 3;

  private PaseEditorNetwork() {}

  /** {@code text}: the item id, the currency, the command or a summary of the Pokemon. {@code problem} is a Tr.enc text, empty when the row is valid. */
  public record RowView(String id, byte kind, ItemStack stack, String text, long quantity, int weight, boolean active, String problem) {}

  public record LevelView(int level, List<RowView> free, List<RowView> premium) {}

  /** {@code notice} is a Tr.enc text answering the last action ({@code ok} false = it was refused); {@code invalid} counts the rows that stop a save. */
  public record State(String session, String seasonId, int levelCap, int extraEvery, boolean op4, boolean dirty, List<LevelView> levels, List<RowView> loot,
      int invalid, String firstProblem, String notice, boolean ok) implements CustomPacketPayload {
    public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "pase_editor_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(State::write, State::read);

    private static void write(RegistryFriendlyByteBuf b, State s) {
      b.writeUtf(s.session, 36);
      b.writeUtf(s.seasonId, ID);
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
      b.writeUtf(s.firstProblem, TEXT);
      b.writeUtf(s.notice, TEXT);
      b.writeBoolean(s.ok);
    }

    private static State read(RegistryFriendlyByteBuf b) {
      String session = b.readUtf(36), seasonId = b.readUtf(ID);
      int cap = b.readVarInt(), every = b.readVarInt();
      boolean op4 = b.readBoolean(), dirty = b.readBoolean();
      int n = bounded(b.readVarInt(), MAX_LEVELS);
      List<LevelView> levels = new ArrayList<>();
      for (int i = 0; i < n; i++) levels.add(new LevelView(b.readVarInt(), readRows(b), readRows(b)));
      List<RowView> loot = readRows(b);
      return new State(session, seasonId, cap, every, op4, dirty, List.copyOf(levels), loot, b.readVarInt(), b.readUtf(TEXT), b.readUtf(TEXT), b.readBoolean());
    }

    private static void writeRows(RegistryFriendlyByteBuf b, List<RowView> rows) {
      b.writeVarInt(rows.size());
      for (RowView r : rows) {
        b.writeUtf(r.id, ID);
        b.writeByte(r.kind);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(b, r.stack);
        b.writeUtf(r.text, TEXT);
        b.writeVarLong(r.quantity);
        b.writeVarInt(r.weight);
        b.writeBoolean(r.active);
        b.writeUtf(r.problem, TEXT);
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
          b.writeUtf(a.session, 36);
          b.writeByte(a.op);
          b.writeByte(a.track);
          b.writeVarInt(a.level);
          b.writeVarInt(a.index);
          b.writeVarLong(a.value);
          b.writeUtf(a.text, TEXT);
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
    var r = event.registrar("pase-editor-1").executesOn(net.neoforged.neoforge.network.registration.HandlerThread.MAIN);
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

  static void send(ServerPlayer p, State state) { PacketDistributor.sendToPlayer(p, state); }
}
