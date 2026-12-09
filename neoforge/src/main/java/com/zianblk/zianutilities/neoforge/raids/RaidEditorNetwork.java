package com.zianblk.zianutilities.neoforge.raids;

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
 * Channel of the raids editor (OP only, own channel). The server keeps what was on disk when the editor opened and the client keeps the draft: it sends the whole
 * document of ONE file on a save and the server checks everything again (the screen's checks are only a help). The reply carries both documents as the server has them now.
 */
public final class RaidEditorNetwork {
  static final int TEXT = 200_000, SHORT = 8000, ID = 64, MAX_NAMES = 1500;
  /** The most the client may send in one document: the vanilla limit of a serverbound payload is 32 KiB. */
  public static final int MAX_SEND_BYTES = 30_000;
  public static final byte SAVE_RAIDS = 1, SAVE_WEEKLY = 2, UNDO_RAIDS = 3, UNDO_WEEKLY = 4, REFRESH = 5, FIX = 6, CLOSE = 7;

  private RaidEditorNetwork() {}

  /**
   * {@code raids}/{@code weekly}: the documents as compact JSON, empty when the file cannot be edited (and then {@code raidsProblem}/{@code weeklyProblem} is a Tr.enc text).
   * {@code notice} answers the last action (a Tr.enc text; {@code ok} false = refused) and {@code noticePath} is the field it is about. {@code denied} are the species the
   * generation filter has closed. {@code activeId}/{@code activeUntil} describe the raid on the pedestal now (empty when none).
   */
  public record State(String session, String raids, String raidsProblem, String weekly, String weeklyProblem, boolean op4, String notice, boolean ok, String noticePath,
      String activeId, String activeUntil, List<String> denied) implements CustomPacketPayload {
    public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "raid_editor_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(State::write, State::read);

    private static void write(RegistryFriendlyByteBuf b, State s) {
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.session, 36);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.raids, TEXT);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.raidsProblem, SHORT);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.weekly, TEXT);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.weeklyProblem, SHORT);
      b.writeBoolean(s.op4);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.notice, SHORT);
      b.writeBoolean(s.ok);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.noticePath, 200);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.activeId, ID);
      com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, s.activeUntil, 100);
      b.writeVarInt(s.denied.size());
      for (String d : s.denied) com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, d, ID);
    }

    private static State read(RegistryFriendlyByteBuf b) {
      String session = b.readUtf(36), raids = b.readUtf(TEXT), raidsProblem = b.readUtf(SHORT), weekly = b.readUtf(TEXT), weeklyProblem = b.readUtf(SHORT);
      boolean op4 = b.readBoolean();
      String notice = b.readUtf(SHORT);
      boolean ok = b.readBoolean();
      String path = b.readUtf(200), activeId = b.readUtf(ID), until = b.readUtf(100);
      int n = b.readVarInt();
      if (n < 0 || n > MAX_NAMES) throw new IllegalArgumentException("Invalid raid editor packet length");
      List<String> denied = new ArrayList<>();
      for (int i = 0; i < n; i++) denied.add(b.readUtf(ID));
      return new State(session, raids, raidsProblem, weekly, weeklyProblem, op4, notice, ok, path, activeId, until, List.copyOf(denied));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** The player asks for the editor (the hub card). */
  public record Open() implements CustomPacketPayload {
    public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "raid_editor_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.unit(new Open());

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** {@code text} is the whole document for a save, the raid id for FIX, empty otherwise. */
  public record Action(String session, byte op, String text) implements CustomPacketPayload {
    public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "raid_editor_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of(
        (b, a) -> {
          com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, a.session, 36);
          b.writeByte(a.op);
          com.zianblk.zianutilities.neoforge.PayloadSafe.utf(b, a.text, MAX_SEND_BYTES);
        },
        b -> new Action(b.readUtf(36), b.readByte(), b.readUtf(MAX_SEND_BYTES)));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  /** Registered always (the client needs the channel to open the screen); the server side does nothing unless Raid Dens is loaded and the player is an OP. */
  public static void register(RegisterPayloadHandlersEvent event) {
    var r = event.registrar("raid-editor-1").executesOn(net.neoforged.neoforge.network.registration.HandlerThread.MAIN);
    r.playToClient(State.TYPE, State.CODEC, (state, ctx) -> com.zianblk.zianutilities.neoforge.raids.client.RaidEditorScreen.receive(state));
    r.playToServer(Open.TYPE, Open.CODEC, (open, ctx) -> {
      if (ctx.player() instanceof ServerPlayer p) openFor(p);
    });
    r.playToServer(Action.TYPE, Action.CODEC, (a, ctx) -> {
      if (ctx.player() instanceof ServerPlayer p && RaidsModule.raidDensLoaded()) RaidEditor.handle(p, a);
    });
  }

  /** The hub card and the command: the server checks OP again inside. */
  public static void openFor(ServerPlayer p) {
    if (RaidsModule.raidDensLoaded()) RaidEditor.open(p);
    else p.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(com.zianblk.zianutilities.neoforge.Tr.c("zianutilities.raids.editor.no_raid_dens", "Las raids necesitan el mod Cobblemon Raid Dens, que no está instalado en este servidor.")));
  }

  public static void send(String session, byte op, String text) { PacketDistributor.sendToServer(new Action(session, op, text)); }

  static void send(ServerPlayer p, State state) { PacketDistributor.sendToPlayer(p, state); }
}
