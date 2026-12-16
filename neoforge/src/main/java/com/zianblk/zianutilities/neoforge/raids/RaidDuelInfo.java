package com.zianblk.zianutilities.neoforge.raids;

import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * Tells each client from which tier a natural crystal is fought as a duel, so the Jade line works even when the
 * server has no Jade (Jade's server data only arrives from a server that has it). 0 = duels off.
 */
public final class RaidDuelInfo {
  private RaidDuelInfo() {}

  /** Client copy; 0 until the server says otherwise. */
  public static volatile int clientDuelFromTier;

  public record Info(int duelFromTier) implements CustomPacketPayload {
    public static final Type<Info> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "raid_duel_info"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Info> CODEC = StreamCodec.of((b, v) -> b.writeVarInt(v.duelFromTier), b -> new Info(b.readVarInt()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
  }

  static void register(RegisterPayloadHandlersEvent event) {
    event.registrar("raid-duel-info-1").optional().playToClient(Info.TYPE, Info.CODEC, (v, c) -> c.enqueueWork(() -> clientDuelFromTier = Math.max(0, v.duelFromTier())));
  }

  private static int current() {
    return RaidsModule.active() ? RaidsModule.config.duelFromTier() : 0;
  }

  static void send(ServerPlayer player) {
    if (player.connection != null && NetworkRegistry.hasChannel(player.connection, Info.TYPE.id())) PacketDistributor.sendToPlayer(player, new Info(current()));
  }

  static void sendAll() {
    if (RaidsModule.server != null) RaidsModule.server.getPlayerList().getPlayers().forEach(RaidDuelInfo::send);
  }
}
