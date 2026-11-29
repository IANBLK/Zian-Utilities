package com.zianblk.zianutilities.neoforge;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Avisa a los administradores conectados (OP o nodo de LuckPerms) de un bloqueo que necesita revision. */
public final class OpAlerts {
    private OpAlerts() {}

    public static void alert(MinecraftServer server, String action, Component message) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers())
            if (UtilitiesPermissions.allows(p, action, true)) p.sendSystemMessage(Messages.format(message));
    }
}
