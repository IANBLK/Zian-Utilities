package com.zianblk.zianutilities.neoforge.raids;

import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.zianblk.zianutilities.core.generation.SpawnDecision;
import com.zianblk.zianutilities.neoforge.cobblemon.CobblemonGenerationResolver;
import com.zianblk.zianutilities.neoforge.generation.GenerationEnforcement;
import com.zianblk.zianutilities.neoforge.generation.NeoForgeGenerationStateStore;

/** Raid bosses and rewards obey the Generation Control filter, like breeding does. */
final class RaidGenerationFilter {
  private static final CobblemonGenerationResolver RESOLVER = new CobblemonGenerationResolver(null);

  private RaidGenerationFilter() {}

  static boolean enabled() { return applies(RaidsModule.config, RaidsModule.server != null); }

  /** Depends only on respectGenerationFilter, never on the duel switch; a config that did not load keeps the filter on (fails closed). */
  static boolean applies(RaidsConfig config, boolean serverUp) { return RaidsConfig.filterApplies(config, serverUp); }

  private static boolean warned;

  /** No generation is open at all (Generation Control was never set up): the raids are not filtered, everything is allowed. Said once in the log. */
  static boolean unconfigured() {
    if (RaidsModule.server == null) return false;
    boolean none = openNone(new NeoForgeGenerationStateStore(RaidsModule.server).load());
    if (none && !warned) {
      warned = true;
      RaidsModule.LOG.warn("[ZIAN-AUDIT] Generation filter not set up (no generation is open): raids are not filtered. Open a generation to filter them.");
    }
    return none;
  }

  static boolean openNone(com.zianblk.zianutilities.core.generation.GenerationState state) { return RaidsConfig.noGenerationOpen(state); }

  static boolean deniedSpecies(String speciesId) {
    if (!enabled() || speciesId == null || unconfigured()) return false;
    return GenerationEnforcement.decide(RESOLVER.resolve(speciesId), new NeoForgeGenerationStateStore(RaidsModule.server).load())
        instanceof SpawnDecision.Deny;
  }

  /** The weekly raid obeys the filter whatever the duel config says (unless no generation is set up at all). */
  static boolean deniedWeekly(RaidBoss boss) {
    return boss != null && deniedWeeklySpecies(boss.getBossProperties().getSpecies());
  }

  static boolean deniedWeeklySpecies(String speciesId) {
    if (speciesId == null || RaidsModule.server == null || unconfigured()) return false;
    return GenerationEnforcement.decide(RESOLVER.resolve(speciesId), new NeoForgeGenerationStateStore(RaidsModule.server).load())
        instanceof SpawnDecision.Deny;
  }

  static boolean denied(RaidBoss boss) {
    return boss != null && deniedSpecies(boss.getBossProperties().getSpecies());
  }
}
