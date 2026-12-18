package com.zianblk.zianutilities.neoforge.riding;
import com.zianblk.zianutilities.neoforge.LocalizedException;

import com.google.gson.*;
import java.nio.file.*;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.api.riding.behaviour.RidingBehaviourState;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Server-owned policy, mirrored to clients for the same riding physics. The speed and stamina limits apply to every ridden mount: flying, running and
 * swimming (formatVersion 2; the older file, without a version, had them for flight only and keeps the same numbers).
 */
public final class RidingPolicy {
 /** flightBlocked: mounts ride on land and water but never take off; a file without it (older) keeps flight on. */
 public record Settings(boolean enabled,int speedPercent,int staminaPercent,boolean flightBlocked){
  public Settings(boolean enabled,int speedPercent,int staminaPercent){this(enabled,speedPercent,staminaPercent,false);}
  public Settings{if(speedPercent<25||speedPercent>100||staminaPercent<20||staminaPercent>100)throw new LocalizedException.Argument("zianutilities.riding.err.range","Velocidad: 25–100; estamina: 20–100");}
 }
 private static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
 private static final Path FILE=FMLPaths.CONFIGDIR.get().resolve("zianutilities-riding.json");
 private static volatile Settings server=new Settings(true,65,60),client=new Settings(false,100,100);
 /** Air riding is off for this side (the client follows the server's snapshot). */
 public static boolean flightBlocked(net.minecraft.world.entity.Entity entity){return (entity.level().isClientSide()?client:server).flightBlocked();}
 private RidingPolicy(){}
 public static Settings server(){return server;}
 public static void client(Settings settings){client=settings;}
 public static final int FORMAT_VERSION=2;
 public static void load()throws Exception{if(Files.exists(FILE)){server=parse(Files.readString(FILE));}else save(server);}
 /** Reads the file; one without formatVersion (1) keeps its numbers, now applied to the three movement modes. A newer version is refused. */
 static Settings parse(String text){var o=JsonParser.parseString(text);if(o==null||!o.isJsonObject())throw new LocalizedException.Argument("zianutilities.riding.err.empty_config","Configuración vacía");int v=o.getAsJsonObject().has("formatVersion")?o.getAsJsonObject().get("formatVersion").getAsInt():1;if(v>FORMAT_VERSION)throw new IllegalArgumentException("zianutilities-riding.json formatVersion "+v+" es de una versión más nueva que esta ("+FORMAT_VERSION+")");var s=GSON.fromJson(o,Settings.class);if(s==null)throw new LocalizedException.Argument("zianutilities.riding.err.empty_config","Configuración vacía");return s;}
 static String write(Settings s){var o=GSON.toJsonTree(s).getAsJsonObject();o.addProperty("formatVersion",FORMAT_VERSION);return GSON.toJson(o);}
 public static void save(Settings next)throws Exception{
  Files.createDirectories(FILE.getParent());var temp=FILE.resolveSibling(FILE.getFileName()+".tmp");Files.writeString(temp,write(next));
  Files.move(temp,FILE,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);server=next;
 }
 /** Movement mode of a mount a player is steering; null when nobody steers it. */
 private static com.cobblemon.mod.common.api.riding.RidingStyle riddenStyle(PokemonEntity entity){var controller=entity.getRidingController();return entity.getControllingPassenger() instanceof Player&&controller!=null&&controller.getContext()!=null?controller.getContext().getStyle():null;}
 private static boolean flyingMount(PokemonEntity entity){return riddenStyle(entity)==com.cobblemon.mod.common.api.riding.RidingStyle.AIR;}
 /** Same limit for flying, running and swimming: the horizontal speed always; going up only in the air and in water (on land the jump and the fall stay intact). */
 static net.minecraft.world.phys.Vec3 scale(Settings s,com.cobblemon.mod.common.api.riding.RidingStyle style,net.minecraft.world.phys.Vec3 original){
  if(!s.enabled()||style==null)return original;
  double k=s.speedPercent()/100.;boolean up=style!=com.cobblemon.mod.common.api.riding.RidingStyle.LAND&&original.y>0;
  return new net.minecraft.world.phys.Vec3(original.x*k,up?original.y*k:original.y,original.z*k);
 }
 public static net.minecraft.world.phys.Vec3 velocity(PokemonEntity entity,net.minecraft.world.phys.Vec3 original){
  var s=entity.level().isClientSide()?client:server;
  /* Already in the air when flight was blocked (or a mount with no land behaviour): it only glides down. */
  if(s.flightBlocked()&&flyingMount(entity))return new net.minecraft.world.phys.Vec3(original.x*.5,Math.min(original.y,-.25),original.z*.5);
  return scale(s,riddenStyle(entity),original);
 }
 public static float stamina(PokemonEntity entity,RidingBehaviourState state,float original){
  var s=entity.level().isClientSide()?client:server;
  if(!s.enabled()||riddenStyle(entity)==null||!Float.isFinite(original))return original;
  float cap=s.staminaPercent()/100f;float bounded=original==-1f?cap:Math.max(0,Math.min(original,cap));
  if(bounded!=original)state.getStamina().set(bounded,true);
  return bounded;
 }
}
