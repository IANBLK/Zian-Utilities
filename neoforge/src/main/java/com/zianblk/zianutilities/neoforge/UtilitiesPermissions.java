package com.zianblk.zianutilities.neoforge;
import com.zianblk.zianutilities.neoforge.breeding.LuckPermsLookup;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
public final class UtilitiesPermissions {
 private UtilitiesPermissions(){}
 public static boolean allows(ServerPlayer player,String action,boolean admin){return allows(player.createCommandSourceStack(),action,admin);}
 public static boolean allows(CommandSourceStack source,String action,boolean admin){
  if(source.getPlayer()==null)return source.hasPermission(2);
  try{var specific=LuckPermsLookup.lookup(source.getPlayer(),"zianutilities."+action);if(specific==LuckPermsLookup.Decision.FALSE)return false;
   var parent=admin?LuckPermsLookup.lookup(source.getPlayer(),"zianutilities.admin"):LuckPermsLookup.Decision.UNDEFINED;
   if(parent==LuckPermsLookup.Decision.FALSE)return false;if(specific==LuckPermsLookup.Decision.TRUE||parent==LuckPermsLookup.Decision.TRUE)return true;
   return !admin||source.hasPermission(2);
  }catch(Exception|LinkageError unavailable){return false;}
 }
 /** Como allows(admin=true) pero el respaldo sin LuckPerms es OP del nivel dado (la consola cuenta como OP). */
 public static boolean adminAtLevel(CommandSourceStack source,String action,int level){
  if(source.getPlayer()==null)return source.hasPermission(level);
  try{return decideAtLevel(source.hasPermission(level),LuckPermsLookup.lookupExact(source.getPlayer(),"zianutilities."+action),LuckPermsLookup.lookupExact(source.getPlayer(),"zianutilities.admin"));}
  catch(Exception|LinkageError unavailable){return false;}
 }
 static boolean decideAtLevel(boolean op,LuckPermsLookup.Decision specific,LuckPermsLookup.Decision parent){
  if(specific==LuckPermsLookup.Decision.FALSE||parent==LuckPermsLookup.Decision.FALSE)return false;
  return specific==LuckPermsLookup.Decision.TRUE||parent==LuckPermsLookup.Decision.TRUE||op;
 }
 /** Solo OP (nivel 2); un FALSE explicito de LuckPerms gana, un TRUE no concede nada. */
 public static boolean opOnly(ServerPlayer player,String action){return opOnly(player.createCommandSourceStack(),action);}
 public static boolean opOnly(CommandSourceStack source,String action){
  if(!source.hasPermission(2))return false;
  if(source.getPlayer()==null)return true;
  try{return decideOpOnly(true,LuckPermsLookup.lookup(source.getPlayer(),"zianutilities."+action),LuckPermsLookup.lookup(source.getPlayer(),"zianutilities.admin"));}
  catch(Exception|LinkageError unavailable){return false;}
 }
 static boolean decideOpOnly(boolean op,LuckPermsLookup.Decision specific,LuckPermsLookup.Decision parent){return op&&specific!=LuckPermsLookup.Decision.FALSE&&parent!=LuckPermsLookup.Decision.FALSE;}
}
