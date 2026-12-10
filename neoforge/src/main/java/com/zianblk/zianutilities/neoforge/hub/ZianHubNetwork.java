package com.zianblk.zianutilities.neoforge.hub;

import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import com.zianblk.zianutilities.neoforge.quests.GlobalQuestNetwork;
import com.zianblk.zianutilities.neoforge.quests.GlobalQuestRuntime;
import com.zianblk.zianutilities.neoforge.gacha.GachaNetwork;
import com.zianblk.zianutilities.neoforge.gacha.GachaRuntime;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** The hub is navigation only; all quest and gacha mutations remain server-owned. */
public final class ZianHubNetwork {
    private ZianHubNetwork() {}
    private static final com.zianblk.zianutilities.neoforge.ReadThrottle READS = new com.zianblk.zianutilities.neoforge.ReadThrottle(250);

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("zian-hub-6");
        registrar.playToClient(State.TYPE, State.CODEC, ZianHubNetwork::onState);
        registrar.playToServer(Navigate.TYPE, Navigate.CODEC, ZianHubNetwork::onNavigate);
    }

    public static boolean hasClient(ServerPlayer player) {
        return NetworkRegistry.hasChannel(player.connection, State.TYPE.id())
            && NetworkRegistry.hasChannel(player.connection, Navigate.TYPE.id());
    }

    public static void open(ServerPlayer player) {
        if (!hasClient(player)) {
            player.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(Tr.c("zianutilities.hub.msg.install_client", "Instala la misma versión de Zian Utilities en tu cliente.")));
            return;
        }
        PacketDistributor.sendToPlayer(player, new State(GlobalQuestRuntime.moduleEnabled(),
            gachaAllowed(player), com.zianblk.zianutilities.neoforge.breeding.BreedingRuntime.enabled(), com.zianblk.zianutilities.neoforge.pase.PaseModule.active(), calendarAllowed(player),
            com.zianblk.zianutilities.neoforge.UtilitiesPermissions.opOnly(player, "admin.pase"), com.zianblk.zianutilities.neoforge.UtilitiesPermissions.opOnly(player, "admin.raid"),
            com.zianblk.zianutilities.neoforge.breeding.BreedingEditorNetwork.canEdit(player)));
    }

    // Mismo nodo que /zianutilities gacha: una denegación de LuckPerms también cierra el atajo del hub.
    private static boolean gachaAllowed(ServerPlayer player) {
        return GachaRuntime.enabled()
            && com.zianblk.zianutilities.neoforge.UtilitiesPermissions.allows(player, "gacha.use", false);
    }

    private static boolean calendarAllowed(ServerPlayer player) {
        return com.zianblk.zianutilities.neoforge.pase.CalendarModule.active()
            && com.zianblk.zianutilities.neoforge.UtilitiesPermissions.allows(player, "calendario.use", false);
    }

    private static void onState(State state, IPayloadContext context) {
        com.zianblk.zianutilities.neoforge.hub.client.ZianHubScreen.receive(state);
    }

    private static void onNavigate(Navigate request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !READS.tryAcquire(player.getUUID())) return;
        switch (request.destination()) {
            case 0 -> open(player);
            case 1 -> {
                if (!GlobalQuestRuntime.moduleEnabled()) {
                    open(player);
                    return;
                }
                GlobalQuestNetwork.send(player, true);
            }
            case 2 -> {
                if (gachaAllowed(player)) GachaNetwork.send(player, true);
            }
            case 3 -> com.zianblk.zianutilities.neoforge.breeding.BreedingMenu.open(player);
            case 4 -> {
                if (com.zianblk.zianutilities.neoforge.pase.PaseModule.active()) com.zianblk.zianutilities.neoforge.pase.PaseNetwork.open(player);
                else open(player);
            }
            /* The server checks OP again inside open(). */
            case 5 -> com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork.openFor(player);
            case 6 -> com.zianblk.zianutilities.neoforge.pase.CalendarNetwork.open(player);
            /* The server checks OP again inside open(). */
            case 7 -> com.zianblk.zianutilities.neoforge.raids.RaidEditorNetwork.openFor(player);
            /* The server checks the breeding-admin permission again inside open(). */
            case 8 -> com.zianblk.zianutilities.neoforge.breeding.BreedingEditorNetwork.openFor(player);
            default -> { }
        }
    }

    public record State(boolean questsEnabled, boolean gachasEnabled, boolean breedingEnabled, boolean paseEnabled, boolean calendarEnabled, boolean canEditPase, boolean canEditRaids, boolean canEditBreeding) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            ZianUtilitiesMod.MOD_ID, "hub_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
            (buffer, value) -> {
                buffer.writeBoolean(value.questsEnabled);
                buffer.writeBoolean(value.gachasEnabled);
                buffer.writeBoolean(value.breedingEnabled);
                buffer.writeBoolean(value.paseEnabled);
                buffer.writeBoolean(value.calendarEnabled);
                buffer.writeBoolean(value.canEditPase);
                buffer.writeBoolean(value.canEditRaids);
                buffer.writeBoolean(value.canEditBreeding);
            },
            buffer -> new State(buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean()));

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Navigate(byte destination) implements CustomPacketPayload {
        public static final Type<Navigate> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            ZianUtilitiesMod.MOD_ID, "hub_navigate"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Navigate> CODEC = StreamCodec.of(
            (buffer, value) -> buffer.writeByte(value.destination),
            buffer -> new Navigate(buffer.readByte()));

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void requestHub() { PacketDistributor.sendToServer(new Navigate((byte) 0)); }

    public static void requestQuests() { PacketDistributor.sendToServer(new Navigate((byte) 1)); }
    public static void requestPase() { PacketDistributor.sendToServer(new Navigate((byte) 4)); }

    public static void requestCalendar() { PacketDistributor.sendToServer(new Navigate((byte) 6)); }

    public static void requestBreedingEditor() { PacketDistributor.sendToServer(new Navigate((byte) 8)); }

    public static void requestRaidEditor() { PacketDistributor.sendToServer(new Navigate((byte) 7)); }

    public static void requestPaseEditor() { PacketDistributor.sendToServer(new Navigate((byte) 5)); }

    public static void requestBreeding() { PacketDistributor.sendToServer(new Navigate((byte) 3)); }
    public static void requestGachas() { PacketDistributor.sendToServer(new Navigate((byte) 2)); }
}
