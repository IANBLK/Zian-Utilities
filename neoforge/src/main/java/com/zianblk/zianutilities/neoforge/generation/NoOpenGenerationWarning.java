package com.zianblk.zianutilities.neoforge.generation;

import com.zianblk.zianutilities.core.generation.GenerationState;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** A fresh world has no open generation, so every natural spawn is cancelled: say so in the log and to OPs. */
public final class NoOpenGenerationWarning {
    private static final Logger LOGGER = LoggerFactory.getLogger("zianutilities");
    private static volatile MinecraftServer server;
    private static volatile boolean warn;

    private NoOpenGenerationWarning() {}

    static boolean needsWarning(GenerationState state) {
        return state.getEnabled().isEmpty();
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            server = e.getServer();
            warn = needsWarning(new NeoForgeGenerationStateStore(server).load());
            if (warn) LOGGER.warn("No generation is open: no wild Pokemon will spawn until you run /ZianUtilities generation enable gen1");
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> { server = null; warn = false; });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            MinecraftServer s = server;
            if (!warn || s == null || !(e.getEntity() instanceof ServerPlayer p) || !s.getPlayerList().isOp(p.getGameProfile())) return;
            /* Re-read: the OP may have opened a generation since the server started. */
            if (!needsWarning(new NeoForgeGenerationStateStore(s).load())) { warn = false; return; }
            p.sendSystemMessage(Messages.format(Tr.c("zianutilities.generation.none_open",
                "No aparecerán Pokémon salvajes hasta que abras una generación: /ZianUtilities generation enable gen1")));
        });
    }
}
