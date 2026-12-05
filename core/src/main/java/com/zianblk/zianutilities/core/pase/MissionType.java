package com.zianblk.zianutilities.core.pase;

/** Kinds of vanilla daily mission. DELIVER_ITEMS is paid by the Deliver button, never by an event. Only add at the end. */
public enum MissionType {
  BREAK_BLOCKS, HARVEST_CROPS, KILL_MOBS, BREED_ANIMALS, TRADE, EXPLORE, FISH, DELIVER_ITEMS, TRAVEL;

  /** Whether {@code filter} (block, entity or item ids and #tags) means something for this kind. */
  public boolean takesFilter() { return this != TRADE && this != EXPLORE && this != FISH && this != TRAVEL; }

  /** The name of the kind in config/zianutilities-pase.json. */
  public String key() {
    return switch (this) {
      case BREAK_BLOCKS -> "breakBlocks";
      case HARVEST_CROPS -> "harvestCrops";
      case KILL_MOBS -> "killMobs";
      case BREED_ANIMALS -> "breedAnimals";
      case TRADE -> "trade";
      case EXPLORE -> "explore";
      case FISH -> "fish";
      case DELIVER_ITEMS -> "deliverItems";
      case TRAVEL -> "travel";
    };
  }

  /** The kind named {@code key} in the file, or null when there is none. */
  public static MissionType ofKey(String key) {
    for (MissionType t : values()) if (t.key().equals(key)) return t;
    return null;
  }
}
