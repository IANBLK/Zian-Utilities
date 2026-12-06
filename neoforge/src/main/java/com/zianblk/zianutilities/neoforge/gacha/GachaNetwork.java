package com.zianblk.zianutilities.neoforge.gacha;
import com.zianblk.zianutilities.neoforge.LocalizedException;

import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class GachaNetwork {
    private static final Logger LOG = LoggerFactory.getLogger("ZianUtilities/Gacha");
    private GachaNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("gacha-ui-3");
        registrar.playToClient(State.TYPE, State.CODEC, GachaNetwork::onState);
        registrar.playToClient(RollResult.TYPE, RollResult.CODEC, GachaNetwork::onRollResult);
        registrar.playToServer(Action.TYPE, Action.CODEC, GachaNetwork::onAction);
    }

    public static boolean hasClient(ServerPlayer player) {
        return NetworkRegistry.hasChannel(player.connection, State.TYPE.id())
            && NetworkRegistry.hasChannel(player.connection, Action.TYPE.id())
            && NetworkRegistry.hasChannel(player.connection, RollResult.TYPE.id());
    }

    public static void send(ServerPlayer player, boolean open) {
        if (!hasClient(player)) return;
        try {
            GachaRuntime.View view = GachaRuntime.view(player);
            List<PoolView> pools = view.pools().stream().map(pool ->
                new PoolView(pool.id(), pool.name(), pool.ticket(), pool.cost(), pool.enabled(),
                    pool.prizes().stream().map(p -> new PrizeView(p.item(), p.weight())).toList(),pool.icon(),pool.description())).toList();
            List<PendingView> pending = view.pending().stream()
                .filter(p -> p.phase().equals("READY"))
                .map(p -> new PendingView(p.id().toString(), p.poolName(), p.item())).toList();
            PacketDistributor.sendToPlayer(player,
                new State(open, view.admin(), view.paymentEnabled(), pools, pending));
        } catch (Exception error) {
            LOG.error("[ZIAN-GACHA] action=sync playerUuid={} result=error", player.getUUID(), error);
            player.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(Tr.c("zianutilities.gacha.msg.load_failed", "No se pudo cargar Gachas; revisa la consola.")));
        }
    }

    private static void onState(State state, IPayloadContext context) {
        com.zianblk.zianutilities.neoforge.gacha.client.GachaScreen.receive(state);
    }

    private static void onRollResult(RollResult result, IPayloadContext context) {
        com.zianblk.zianutilities.neoforge.gacha.client.GachaScreen.receiveRollResult(result);
    }

    private static final com.zianblk.zianutilities.neoforge.ReadThrottle READS = new com.zianblk.zianutilities.neoforge.ReadThrottle(250);

    private static void onAction(Action action, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)
            || !GachaRuntime.enabled()
            || action.kind() == 0 && !READS.tryAcquire(player.getUUID())) return;
        try {
            if(!com.zianblk.zianutilities.neoforge.UtilitiesPermissions.allows(player,"gacha.use",false))throw new LocalizedException.State("zianutilities.gacha.err.no_access", "No tienes acceso a Gachas");
            switch (action.kind()) {
                case 0 -> { }
                case 1 -> GachaRuntime.create(player);
                case 2, 3, 4, 5, 6, 7, 8, 12, 13 -> GachaRuntime.edit(
                    player, action.poolId(), action.kind(), action.index(), action.text());
                case 9 -> {
                    ItemStack prize = GachaRuntime.roll(player, action.poolId());
                    send(player, false);
                    PacketDistributor.sendToPlayer(player, new RollResult(action.poolId(), prize));
                    return;
                }
                case 10 -> GachaRuntime.claim(player, UUID.fromString(action.text()));
                case 11 -> GachaRuntime.delete(player, action.poolId(), action.text());
                case 14 -> GachaRuntime.undo(player);
                default -> throw new LocalizedException.State("zianutilities.gacha.err.invalid_action", "Acción inválida");
            }
            send(player, false);
        } catch (Exception error) {
            if (error instanceof IllegalStateException
                && "No tienes tickets suficientes".equals(error.getMessage())) {
                LOG.info("[ZIAN-GACHA] action={} playerUuid={} result=insufficient_tickets",
                    action.kind(), player.getUUID());
            } else if (error instanceof IllegalStateException
                && error.getMessage() != null && error.getMessage().contains("pendiente de revisión")) {
                LOG.info("[ZIAN-GACHA] action={} playerUuid={} result=pending_review detail={}",
                    action.kind(), player.getUUID(), error.getMessage());
            } else {
                LOG.warn("[ZIAN-GACHA] action={} playerUuid={} result=error",
                    action.kind(), player.getUUID(), error);
            }
            player.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(error instanceof IllegalStateException
                ? Tr.err(error) : Tr.c("zianutilities.gacha.msg.save_failed", "No se pudo guardar la operación de gacha; revisa la consola.")));
            send(player, false);
            if (action.kind() == 9 && hasClient(player))
                PacketDistributor.sendToPlayer(player, new RollResult(action.poolId(), ItemStack.EMPTY));
        }
    }

    public record PrizeView(ItemStack item, int weight) {}
    public record PoolView(int id, String name, String ticket, int cost, boolean enabled,
                           List<PrizeView> prizes,ItemStack icon,String description) {public PoolView(int id,String name,String ticket,int cost,boolean enabled,List<PrizeView> prizes){this(id,name,ticket,cost,enabled,prizes,ItemStack.EMPTY,"");}}
    public record PendingView(String id, String pool, ItemStack item) {}

    /** A visual receipt only. The server has already charged and persisted the chosen prize. */
    public record RollResult(int poolId, ItemStack prize) implements CustomPacketPayload {
        public static final Type<RollResult> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            ZianUtilitiesMod.MOD_ID, "gacha_roll_result"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RollResult> CODEC = StreamCodec.of(
            (buffer, value) -> {
                buffer.writeVarInt(value.poolId);
                com.zianblk.zianutilities.neoforge.PayloadSafe.stack(buffer, value.prize);
            },
            buffer -> new RollResult(buffer.readVarInt(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record State(boolean open, boolean admin, boolean paymentEnabled,
                        List<PoolView> pools, List<PendingView> pending) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            ZianUtilitiesMod.MOD_ID, "gacha_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
            (buffer, value) -> {
                buffer.writeBoolean(value.open);
                buffer.writeBoolean(value.admin);
                buffer.writeBoolean(value.paymentEnabled);
                buffer.writeVarInt(value.pools.size());
                for (PoolView pool : value.pools) {
                    buffer.writeVarInt(pool.id);
                    com.zianblk.zianutilities.neoforge.PayloadSafe.utf(buffer, pool.name, 32);
                    com.zianblk.zianutilities.neoforge.PayloadSafe.utf(buffer, pool.ticket, 64);
                    buffer.writeVarInt(pool.cost);
                    buffer.writeBoolean(pool.enabled);
                    com.zianblk.zianutilities.neoforge.PayloadSafe.stack(buffer, pool.icon);
                    com.zianblk.zianutilities.neoforge.PayloadSafe.utf(buffer, pool.description,160);
                    buffer.writeVarInt(pool.prizes.size());
                    for (PrizeView prize : pool.prizes) {
                        com.zianblk.zianutilities.neoforge.PayloadSafe.stack(buffer, prize.item);
                        buffer.writeVarInt(prize.weight);
                    }
                }
                buffer.writeVarInt(value.pending.size());
                for (PendingView prize : value.pending) {
                    com.zianblk.zianutilities.neoforge.PayloadSafe.utf(buffer, prize.id, 36);
                    com.zianblk.zianutilities.neoforge.PayloadSafe.utf(buffer, prize.pool, 32);
                    com.zianblk.zianutilities.neoforge.PayloadSafe.stack(buffer, prize.item);
                }
            },
            buffer -> {
                boolean open = buffer.readBoolean();
                boolean admin = buffer.readBoolean();
                boolean payment = buffer.readBoolean();
                int poolCount = bounded(buffer.readVarInt(), 8);
                List<PoolView> pools = new ArrayList<>();
                for (int i = 0; i < poolCount; i++) {
                    int id = buffer.readVarInt();
                    String name = buffer.readUtf(32);
                    String ticket = buffer.readUtf(64);
                    int cost = buffer.readVarInt();
                    boolean enabled = buffer.readBoolean();
                    ItemStack icon=ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer);
                    String description=buffer.readUtf(160);
                    int prizeCount = bounded(buffer.readVarInt(), 12);
                    List<PrizeView> prizes = new ArrayList<>();
                    for (int j = 0; j < prizeCount; j++) {
                        prizes.add(new PrizeView(ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                            buffer.readVarInt()));
                    }
                    pools.add(new PoolView(id, name, ticket, cost, enabled, prizes,icon,description));
                }
                int pendingCount = bounded(buffer.readVarInt(), 50);
                List<PendingView> pending = new ArrayList<>();
                for (int i = 0; i < pendingCount; i++)
                    pending.add(new PendingView(buffer.readUtf(36), buffer.readUtf(32),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer)));
                return new State(open, admin, payment, pools, pending);
            });
        private static int bounded(int count, int max) {
            if (count < 0 || count > max) throw new IllegalArgumentException("Invalid gacha list size");
            return count;
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Action(byte kind, int poolId, int index, String text) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            ZianUtilitiesMod.MOD_ID, "gacha_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.of(
            (buffer, value) -> {
                buffer.writeByte(value.kind);
                buffer.writeVarInt(value.poolId);
                buffer.writeVarInt(value.index);
                com.zianblk.zianutilities.neoforge.PayloadSafe.utf(buffer, value.text, 160);
            },
            buffer -> new Action(buffer.readByte(), buffer.readVarInt(),
                buffer.readVarInt(), buffer.readUtf(160)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void request(int kind, int poolId, int index, String text) {
        PacketDistributor.sendToServer(new Action((byte) kind, poolId, index, text));
    }
}
