package com.zianblk.zianutilities.neoforge.storage;
import com.zianblk.zianutilities.neoforge.Tr;

import com.zianblk.zianutilities.core.storage.StorageFiles;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.util.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@EventBusSubscriber(modid="zianutilities")
public final class StorageHooks {
  @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) { track(event); }
  @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { track(event); }
  private static void track(PlayerEvent event) {
    if(event.getEntity() instanceof ServerPlayer player)try{
      StorageFiles.touchOwner(player.server.getWorldPath(LevelResource.ROOT),player.getUUID());
    }catch(Exception error){org.slf4j.LoggerFactory.getLogger("ZianStorage").error("SQLite activity tracking unavailable; cleanup will remain conservative",error);}
  }
  @SubscribeEvent(priority=EventPriority.LOWEST) public static void stop(ServerStoppedEvent event) {
    try{StorageFiles.closeAll();}catch(Exception error){org.slf4j.LoggerFactory.getLogger("ZianStorage").error("SQLite close failed",error);}
  }
  /* Nodo zianutilities.admin.storage; sin LuckPerms vale OP 3 como antes. */
  private static boolean allowed(net.minecraft.commands.CommandSourceStack source){return com.zianblk.zianutilities.neoforge.UtilitiesPermissions.adminAtLevel(source,"admin.storage",3);}
  @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
    var command=Commands.literal(StorageFiles.MOD).requires(StorageHooks::allowed);
    command.then(Commands.literal("status").executes(c->{try{String status=StorageFiles.status(c.getSource().getServer().getWorldPath(LevelResource.ROOT));c.getSource().sendSuccess(()->Component.literal(status),false);return 1;}catch(Exception error){c.getSource().sendFailure(error.getMessage()==null?Tr.c("zianutilities.storage.err.unavailable","Almacenamiento no disponible."):Component.literal(error.getMessage()));return 0;}}));
    command.then(Commands.literal("retention").then(Commands.argument("historyDays",IntegerArgumentType.integer(7,3650)).then(Commands.argument("inactiveDays",IntegerArgumentType.integer(1,3650)).executes(c->{try{
      Path directory=c.getSource().getServer().getWorldPath(LevelResource.ROOT).resolve("zian-storage");
      Path file=directory.resolve("storage.properties");Properties properties=new Properties();
      if(!Files.isRegularFile(file)){c.getSource().sendFailure(Tr.c("zianutilities.storage.err.not_configured","SQLite no está configurado."));return 0;}
      try(var reader=Files.newBufferedReader(file)){properties.load(reader);}
      properties.setProperty(StorageFiles.MOD+".history-days",Integer.toString(IntegerArgumentType.getInteger(c,"historyDays")));
      properties.setProperty(StorageFiles.MOD+".inactive-days",Integer.toString(IntegerArgumentType.getInteger(c,"inactiveDays")));
      Path temporary=Files.createTempFile(directory,"retention-",".tmp");
      try{try(var writer=Files.newBufferedWriter(temporary)){properties.store(writer,"Zian retention; pending receipts and progression are protected");}try(var channel=FileChannel.open(temporary,StandardOpenOption.WRITE)){channel.force(true);}Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(temporary);}
      c.getSource().sendSuccess(()->Tr.c("zianutilities.storage.msg.retention_saved", "Retención guardada para %s. La limpieza se ejecuta con el servidor detenido y respaldo.", String.valueOf(StorageFiles.MOD)),false);return 1;
    }catch(Exception error){c.getSource().sendFailure(error.getMessage()==null?Tr.c("zianutilities.storage.err.config_failed","No se pudo guardar la configuración del almacenamiento."):Component.literal(error.getMessage()));return 0;}}))));
    event.getDispatcher().register(Commands.literal("zianstorage").requires(source->{var node=event.getDispatcher().getRoot().getChild("zianstorage");return node!=null&&node.getChildren().stream().anyMatch(child->child.canUse(source));}).then(command));
  }
}
