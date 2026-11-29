package com.zianblk.zianutilities.neoforge.quests;

import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.battles.model.actor.ActorType;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.api.events.battles.BattleVictoryEvent;
import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.zianblk.zianutilities.core.quests.GlobalQuestEventResult;
import com.zianblk.zianutilities.core.quests.GlobalQuestOffer;
import com.zianblk.zianutilities.core.quests.GlobalQuestProgress;
import com.zianblk.zianutilities.core.rewards.ClaimStatus;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.cobblemon.CobblemonGenerationResolver;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class GlobalQuestListener {
    private static final Logger LOGGER = LoggerFactory.getLogger("ZianUtilities/GlobalQuest");
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final CobblemonGenerationResolver RESOLVER = new CobblemonGenerationResolver(null);

    private GlobalQuestListener() {}

    public static void install() {
        if (!GlobalQuestRuntime.moduleEnabled() || !INSTALLED.compareAndSet(false, true)) return;
        CobblemonEvents.POKEMON_CAPTURED.subscribe(
            Priority.NORMAL, (Consumer<PokemonCapturedEvent>) GlobalQuestListener::onCaptured);
        CobblemonEvents.BATTLE_VICTORY.subscribe(
            Priority.NORMAL, (Consumer<BattleVictoryEvent>) GlobalQuestListener::onVictory);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p && p.getServer() != null) settle(p.getServer(), p.getUUID());
        });
        LOGGER.info("[ZIAN-GLOBAL-QUEST] enabled; battle victories and captures observed; reward flag={}",
            GlobalQuestRuntime.rewardsEnabled());
    }

    private static void onCaptured(PokemonCapturedEvent event) {
        ServerPlayer player = event.getPlayer();
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID pokemonId = event.getPokemon().getUuid();
        String species = event.getPokemon().getSpecies().getResourceIdentifier().toString();
        var generations = RESOLVER.resolve(event.getPokemon().getSpecies());
        server.execute(() -> {
            settle(server, player.getUUID());
            try {
                GlobalQuestOffer offer = GlobalQuestRuntime.offer(server);
                GlobalQuestEventResult result = GlobalQuestRuntime.service(server).capture(
                    player.getUUID(), offer, pokemonId, species, generations, GlobalQuestRuntime.enabled(server));
                if (result == GlobalQuestEventResult.COMPLETE) {
                    GlobalQuestProgress progress = GlobalQuestRuntime.service(server).inspect(player.getUUID(), offer);
                    ClaimStatus claim = GlobalQuestRuntime.pay(progress, "capture");
                    player.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(Tr.c("zianutilities.quests.msg.capture_done", "Objetivo de captura completado. Premio: %s", claimText(claim, "zianutilities.quests.msg.reward_disabled"))));
                    refresh(player);
                }
            } catch (Exception error) {
                LOGGER.error("[ZIAN-GLOBAL-QUEST] event=capture playerUuid={} result=error", player.getUUID(), error);
            }
            try {
                ProgressionQuestRuntime.capture(player, pokemonId, species, generations);
            } catch (Exception error) {
                LOGGER.error("[ZIAN-PROGRESSION-QUEST] event=capture playerUuid={} result=error", player.getUUID(), error);
            }
        });
    }

    private static void onVictory(BattleVictoryEvent event) {
        if (!event.getBattle().isPvW() || event.getWasWildCapture()
            || event.getLosers().stream().anyMatch(actor -> actor.getType() != ActorType.WILD)) return;
        UUID battleId = event.getBattle().getBattleId();
        for (var actor : event.getWinners()) {
            if (!(actor instanceof PlayerBattleActor winner)) continue;
            ServerPlayer player = winner.getEntity();
            if (player == null || player.getServer() == null) continue;
            MinecraftServer server = player.getServer();
            server.execute(() -> {
                settle(server, player.getUUID());
                try {
                    GlobalQuestOffer offer = GlobalQuestRuntime.offer(server);
                    GlobalQuestEventResult result = GlobalQuestRuntime.service(server)
                        .wildVictory(player.getUUID(), offer, battleId);
                    if (result == GlobalQuestEventResult.ADVANCED || result == GlobalQuestEventResult.COMPLETE) {
                        GlobalQuestProgress progress = GlobalQuestRuntime.service(server).inspect(player.getUUID(), offer);
                        ClaimStatus claim = result == GlobalQuestEventResult.COMPLETE
                            ? GlobalQuestRuntime.pay(progress, "battle") : null;
                        player.sendSystemMessage(com.zianblk.zianutilities.neoforge.Messages.format(Tr.c("zianutilities.quests.msg.battles_won", "Batallas salvajes ganadas: %s/5%s",
                            String.valueOf(progress.getBattleIds().size()),
                            result == GlobalQuestEventResult.COMPLETE
                                ? Tr.c("zianutilities.quests.msg.battles_prize", "; premio: %s",
                                    claimText(claim, "zianutilities.quests.msg.prize_disabled"))
                                : Component.empty())));
                        refresh(player);
                    }
                } catch (Exception error) {
                    LOGGER.error("[ZIAN-GLOBAL-QUEST] event=battle playerUuid={} battleId={} result=error",
                        player.getUUID(), battleId, error);
                }
                try {
                    ProgressionQuestRuntime.wildVictory(player, battleId);
                } catch (Exception error) {
                    LOGGER.error("[ZIAN-PROGRESSION-QUEST] event=battle playerUuid={} battleId={} result=error",
                        player.getUUID(), battleId, error);
                }
            });
        }
    }

    private static Component claimText(ClaimStatus claim, String disabledKey) {
        if (claim == null) return Tr.c(disabledKey, "desactivado");
        if (claim == ClaimStatus.RECOVERY_REQUIRED) {
            return Tr.c("zianutilities.quests.msg.reward_pending", "pendiente de pago");
        }
        return Component.literal(String.valueOf(claim));
    }

    private static void settle(MinecraftServer server, UUID player) {
        try {
            GlobalQuestRuntime.settlePending(server, player);
        } catch (Exception error) {
            LOGGER.error("[ZIAN-GLOBAL-QUEST] event=settle playerUuid={} result=error", player, error);
        }
    }

    private static void refresh(ServerPlayer player) {
        GlobalQuestNetwork.send(player, false);
    }
}
