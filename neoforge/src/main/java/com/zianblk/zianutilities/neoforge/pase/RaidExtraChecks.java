package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.neoforge.LocalizedException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;

/** What the raids editor needs from the pass editor's checks: the same rules for a reward row (OP 4 and the whitelist for commands, items, coins, species). */
public final class RaidExtraChecks {
  private RaidExtraChecks() {}

  /** The reason a reward cannot be saved now, or null. {@code existing} are the commands already in the files (an OP below 4 may keep them, never add). */
  public static Problem check(ServerPlayer p, PaseReward r, Set<String> existing) { return PaseEditor.check(p, null, r, existing); }

  /** For a NEW row only: a species the generation filter has closed, or filters that leave no species. Null when fine. */
  public static Problem speciesProblem(PaseReward r) {
    RuntimeException bad = PaseDelivery.speciesProblem(r);
    if (bad == null) return null;
    if (bad instanceof LocalizedException.Info info) {
      List<Object> args = new ArrayList<>();
      for (Object o : info.args()) args.add(o instanceof Number ? o : String.valueOf(o));
      return new Problem(-1, info.key(), info.es(), args);
    }
    return new Problem(-1, "zianutilities.pase.problem.generic", "%s", List.of(String.valueOf(bad.getMessage())));
  }

  public static boolean speciesExists(String id) { return PaseDelivery.species(id) != null; }

  /** A reward problem raised while reading (a LocalizedException), as a Problem; null for anything else. */
  public static Problem of(RuntimeException failure) {
    if (!(failure instanceof LocalizedException.Info info)) return null;
    List<Object> args = new ArrayList<>();
    for (Object o : info.args()) args.add(o instanceof Number ? o : String.valueOf(o));
    return new Problem(-1, info.key(), info.es(), args);
  }
}
