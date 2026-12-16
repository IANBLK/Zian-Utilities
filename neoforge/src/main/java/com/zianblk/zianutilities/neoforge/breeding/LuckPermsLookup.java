package com.zianblk.zianutilities.neoforge.breeding;

import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/** Optional NeoForge/Youer integration. Installed but unavailable providers never grant access. */
public final class LuckPermsLookup {
  private LuckPermsLookup() {}

  public enum Decision {
    ABSENT,
    TRUE,
    FALSE,
    UNDEFINED
  }

  public static Decision lookup(ServerPlayer player, String node)
      throws ReflectiveOperationException {
    return lookup(player, node, false);
  }

  /**
   * Only what is really set in LuckPerms. On Bukkit/Youer, LuckPerms (enable-ops) answers TRUE to every node for an
   * online OP; nodes that must be given on purpose (bypasses, extra slots) ask without that OP option.
   */
  public static Decision explicit(ServerPlayer player, String node)
      throws ReflectiveOperationException {
    return lookup(player, node, true);
  }

  private static Decision lookup(ServerPlayer player, String node, boolean ignoreOp)
      throws ReflectiveOperationException {
    boolean modInstalled = ModList.get().isLoaded("luckperms");
    Object plugin = null;
    try {
      Class<?> bukkit = Class.forName("org.bukkit.Bukkit");
      Object manager = bukkit.getMethod("getPluginManager").invoke(null);
      plugin =
          Class.forName("org.bukkit.plugin.PluginManager")
              .getMethod("getPlugin", String.class)
              .invoke(manager, "LuckPerms");
    } catch (ClassNotFoundException ignored) {
      // Pure NeoForge has no Bukkit plugin manager.
    }
    if (!modInstalled && plugin == null) return Decision.ABSENT;
    ClassLoader loader =
        modInstalled ? LuckPermsLookup.class.getClassLoader() : plugin.getClass().getClassLoader();
    return lookup(player.getUUID(), loader, node, ignoreOp);
  }

  static Decision lookup(UUID playerId, ClassLoader loader, String node, boolean ignoreOp)
      throws ReflectiveOperationException {
    Class<?> apiClass = Class.forName("net.luckperms.api.LuckPerms", true, loader);
    Object api =
        Class.forName("net.luckperms.api.LuckPermsProvider", true, loader)
            .getMethod("get")
            .invoke(null);
    Object users = apiClass.getMethod("getUserManager").invoke(api);
    Object user =
        Class.forName("net.luckperms.api.model.user.UserManager", true, loader)
            .getMethod("getUser", UUID.class)
            .invoke(users, playerId);
    if (user == null) throw new IllegalStateException("LuckPerms user is unavailable");
    Object cached =
        Class.forName("net.luckperms.api.model.PermissionHolder", true, loader)
            .getMethod("getCachedData")
            .invoke(user);
    Class<?> dataManager = Class.forName("net.luckperms.api.cacheddata.CachedDataManager", true, loader);
    Object permissions;
    if (ignoreOp) {
      /* The player's contexts without the OP query option that Bukkit LuckPerms adds for online OPs. */
      Class<?> contexts = Class.forName("net.luckperms.api.context.ContextManager", true, loader);
      Class<?> userClass = Class.forName("net.luckperms.api.model.user.User", true, loader);
      Class<?> queryOptions = Class.forName("net.luckperms.api.query.QueryOptions", true, loader);
      Object manager = apiClass.getMethod("getContextManager").invoke(api);
      Object set = ((java.util.Optional<?>) contexts.getMethod("getContext", userClass).invoke(manager, user)).orElse(null);
      if (set == null) set = contexts.getMethod("getStaticContext").invoke(manager);
      Object options = queryOptions.getMethod("contextual", Class.forName("net.luckperms.api.context.ContextSet", true, loader)).invoke(null, set);
      permissions = dataManager.getMethod("getPermissionData", queryOptions).invoke(cached, options);
    } else {
      permissions = dataManager.getMethod("getPermissionData").invoke(cached);
    }
    Object value =
        Class.forName("net.luckperms.api.cacheddata.CachedPermissionData", true, loader)
            .getMethod("checkPermission", String.class)
            .invoke(permissions, node);
    return Decision.valueOf(value.toString());
  }
}
