package com.zianblk.zianutilities.core.pase;

import java.util.List;

/** Mission names: an empty name means "the automatic one" (made from the kind and the target), and so does a name that is just that automatic text. */
public final class MissionNames {
  private MissionNames() {}

  /** What a new form starts with as the target: 1,000 blocks to travel, 3 biomes or structures to explore, 10 of anything else. */
  public static int defaultTarget(MissionType type) {
    return switch (type) {
      case TRAVEL -> 1000;
      case EXPLORE -> 3;
      default -> 10;
    };
  }

  /** True when {@code name} is empty or equals one of the texts the game would have made on its own ({@code autoTexts}): changing the kind may replace it. */
  public static boolean automatic(String name, List<String> autoTexts) {
    if (name == null || name.isBlank()) return true;
    String n = name.trim();
    for (String a : autoTexts) if (a != null && a.trim().equalsIgnoreCase(n)) return true;
    return false;
  }
}
