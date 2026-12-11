package com.zianblk.zianutilities.neoforge.breeding;

import com.zianblk.zianutilities.neoforge.PayloadSafe;
import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Channel of the breeding editor (OP only, own channel). The client keeps a draft and sends the whole document on a save; the server checks everything again.
 * The reply carries the document as the server has it now, the AveCoins currencies it knows (for the picker) and the answer to the last action.
 */
public final class BreedingEditorNetwork {
  static final int TEXT = 40_000, SHORT = 4000, ID = 100, MAX_NAMES = 256;
  public static final byte SAVE = 1, UNDO = 2, CLOSE = 3;

  private BreedingEditorNetwork() {}

  /** {@code problem}: a Tr.enc text when the file cannot be edited (then {@code doc} is empty); {@code notice}: a Tr.enc text answering the last action; {@code noticePath}: its field. */
  public record State(String session, String doc, String problem, String notice, boolean ok, String noticePath, List<String> currencies) implements CustomPacketPayload {
    public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "breeding_editor_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(State::write, State::read);

    private static void write(RegistryFriendlyByteBuf b, State s) {
      PayloadSafe.utf(b, s.session, 36);
      PayloadSafe.utf(b, s.doc, TEXT);
      PayloadSafe.utf(b, s.problem, SHORT);
      PayloadSafe.utf(b, s.notice, SHORT);
      b.writeBoolean(s.ok);
      PayloadSafe.utf(b, s.noticePath, 100);
      b.writeVarInt(s.currencies.size());
      for (String c : s.currencies) PayloadSafe.utf(b, c, ID);
    }

    private static State read(RegistryFriendlyByteBuf b) {
      String session = b.readUtf(36), doc = b.readUtf(TEXT), problem = b.readUtf(SHORT), notice = b.readUtf(SHORT);
      boolean ok = b.readBoolean();
      String path = b.readUtf(100);
      int n = b.readVarInt();
      if (n < 0 || n > MAX_NAMES) throw new IllegalArgumentException("Invalid breeding editor packet length");
      List<String> coins = new ArrayList<>();
      for (int i = 0; i < n; i++) coins.add(b.readUtf(ID));
      return new State(session, doc, problem, notice, ok, path, List.copyOf(coins));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  public record Open() implements CustomPacketPayload {
    public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "breeding_editor_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.unit(new Open());

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** {@code text} is the whole document for a save, empty otherwise. */
  public record Action(String session, byte op, String text) implements CustomPacketPayload {
    public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "breeding_editor_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of(
        (b, a) -> {
          PayloadSafe.utf(b, a.session, 36);
          b.writeByte(a.op);
          PayloadSafe.utf(b, a.text, MAX_SEND_CHARS);
        },
        b -> new Action(b.readUtf(36), b.readByte(), b.readUtf(MAX_SEND_CHARS)));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** The vanilla limit of a serverbound payload is 32 KiB; 128 rows of coins fit well inside. */
  public static final int MAX_SEND_CHARS = 20_000;

  public static void register(RegisterPayloadHandlersEvent event) {
    var r = event.registrar("breeding-editor-1").executesOn(net.neoforged.neoforge.network.registration.HandlerThread.MAIN);
    r.playToClient(State.TYPE, State.CODEC, (state, ctx) -> com.zianblk.zianutilities.neoforge.breeding.client.BreedingEditorScreen.receive(state));
    r.playToServer(Open.TYPE, Open.CODEC, (open, ctx) -> {
      if (ctx.player() instanceof ServerPlayer p) openFor(p);
    });
    r.playToServer(Action.TYPE, Action.CODEC, (a, ctx) -> {
      if (ctx.player() instanceof ServerPlayer p) BreedingEditor.handle(p, a);
    });
  }

  /** Same rule as the breeding-admin commands (LuckPerms first, then OP); checked again on every open and every action. */
  public static boolean canEdit(ServerPlayer p) { return BreedingEditor.allowed(p); }

  /** The hub card and the command: the server checks the permission again inside. */
  public static void openFor(ServerPlayer p) { BreedingEditor.open(p); }

  public static void send(String session, byte op, String text) { PacketDistributor.sendToServer(new Action(session, op, text)); }

  static void send(ServerPlayer p, State state) { PacketDistributor.sendToPlayer(p, state); }
}
