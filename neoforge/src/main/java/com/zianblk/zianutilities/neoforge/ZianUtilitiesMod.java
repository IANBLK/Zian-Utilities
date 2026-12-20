package com.zianblk.zianutilities.neoforge;

import com.zianblk.zianutilities.neoforge.generation.FishingSpawnGuard;
import com.zianblk.zianutilities.neoforge.generation.FinalSpawnDiagnostics;
import com.zianblk.zianutilities.neoforge.generation.GenerationCommands;
import com.zianblk.zianutilities.neoforge.generation.GenerationPreselectionFilter;
import com.zianblk.zianutilities.neoforge.generation.NaturalSpawnGuard;
import com.zianblk.zianutilities.neoforge.generation.PokeSnackSpawnGuard;
import com.zianblk.zianutilities.neoforge.hub.ZianHubCommands;
import com.zianblk.zianutilities.neoforge.hub.ZianHubNetwork;
import com.zianblk.zianutilities.neoforge.gacha.GachaNetwork;
import com.zianblk.zianutilities.neoforge.gacha.GachaCommands;
import com.zianblk.zianutilities.neoforge.gacha.GachaRuntime;
import com.zianblk.zianutilities.neoforge.equipment.ZianArmor;
import com.zianblk.zianutilities.neoforge.equipment.ZianEquipmentClient;
import com.zianblk.zianutilities.neoforge.equipment.PlaneMining;
import com.zianblk.zianutilities.neoforge.rewards.RewardCommands;
import com.zianblk.zianutilities.neoforge.quests.CaptureEventProbe;
import com.zianblk.zianutilities.neoforge.quests.CaptureTrialCommands;
import com.zianblk.zianutilities.neoforge.quests.CaptureTrialListener;
import com.zianblk.zianutilities.neoforge.quests.CaptureMissionCommands;
import com.zianblk.zianutilities.neoforge.quests.CaptureMissionListener;
import com.zianblk.zianutilities.neoforge.quests.CaptureCycleCommands;
import com.zianblk.zianutilities.neoforge.quests.CaptureCycleListener;
import com.zianblk.zianutilities.neoforge.quests.SharedCaptureMissionCommands;
import com.zianblk.zianutilities.neoforge.quests.SharedCaptureMissionListener;
import com.zianblk.zianutilities.neoforge.quests.GlobalQuestCommands;
import com.zianblk.zianutilities.neoforge.quests.GlobalQuestListener;
import com.zianblk.zianutilities.neoforge.quests.GlobalQuestNetwork;
import com.zianblk.zianutilities.neoforge.quests.ProgressionQuestNetwork;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;

@Mod(ZianUtilitiesMod.MOD_ID)
public final class ZianUtilitiesMod {
    public static final String MOD_ID = "zianutilities";
    public static final String COMMAND_ROOT = "ZianUtilities";

    public ZianUtilitiesMod(IEventBus modBus) {
        if(net.neoforged.fml.loading.FMLEnvironment.dist==net.neoforged.api.distmarker.Dist.CLIENT)ItemPresentation.register();
        ZianArmor.register(modBus);
        // Explicit registration also supports loaders predating automatic bus selection.
        // Do not load the class containing client item-rendering code on a dedicated server.
        if (FMLEnvironment.dist == Dist.CLIENT) ZianEquipmentClient.register(modBus);
        if (FMLEnvironment.dist == Dist.CLIENT) com.zianblk.zianutilities.neoforge.tragaperras.client.SlotClient.register(modBus);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent e)->com.zianblk.zianutilities.neoforge.references.References.clear());
        HybridPublicAccess.register();
        PlaneMining.install();
        com.zianblk.zianutilities.neoforge.breeding.BreedingRuntime.install();
        com.zianblk.zianutilities.neoforge.riding.RidingCommands.install();
        com.zianblk.zianutilities.neoforge.riding.RidingHookCheck.install();
        com.zianblk.zianutilities.neoforge.cobblenav.CobblenavHookCheck.install();
        modBus.addListener(com.zianblk.zianutilities.neoforge.riding.RidingNetwork::register);
        modBus.addListener(GlobalQuestNetwork::register);
        modBus.addListener(ProgressionQuestNetwork::register);
        modBus.addListener(ZianHubNetwork::register);
        modBus.addListener(GachaNetwork::register);
        com.zianblk.zianutilities.neoforge.tragaperras.SlotRegistry.register(modBus);
        modBus.addListener(com.zianblk.zianutilities.neoforge.tragaperras.SlotNetwork::register);
        modBus.addListener(com.zianblk.zianutilities.neoforge.breeding.BreedingNetwork::register);
        modBus.addListener(com.zianblk.zianutilities.neoforge.pase.PaseNetwork::register);
        modBus.addListener(com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork::register);
        modBus.addListener(com.zianblk.zianutilities.neoforge.raids.RaidEditorNetwork::register);
        modBus.addListener(com.zianblk.zianutilities.neoforge.breeding.BreedingEditorNetwork::register);
        modBus.addListener(com.zianblk.zianutilities.neoforge.pase.CalendarNetwork::register);
        NeoForge.EVENT_BUS.addListener(GenerationCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(RewardCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(CaptureTrialCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(CaptureMissionCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(CaptureCycleCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(SharedCaptureMissionCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(GlobalQuestCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(ZianHubCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(GachaCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(com.zianblk.zianutilities.neoforge.tragaperras.SlotCommands::onRegisterCommands);
        com.zianblk.zianutilities.neoforge.raids.RaidsModule.install(modBus);
        com.zianblk.zianutilities.neoforge.pase.PaseModule.install();
        com.zianblk.zianutilities.neoforge.pase.CalendarModule.install();
        GachaRuntime.installDeliveryScheduler();
        GenerationPreselectionFilter.install();
        com.zianblk.zianutilities.neoforge.generation.NoOpenGenerationWarning.install();
        NaturalSpawnGuard.install();
        FishingSpawnGuard.install();
        PokeSnackSpawnGuard.install();
        FinalSpawnDiagnostics.install();
        CaptureEventProbe.install();
        CaptureTrialListener.install();
        CaptureMissionListener.install();
        CaptureCycleListener.install();
        SharedCaptureMissionListener.install();
        GlobalQuestListener.install();
    }
}
