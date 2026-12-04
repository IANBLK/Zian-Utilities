package com.zianblk.zianutilities.core.pase;

/** Kinds of vanilla daily mission. DELIVER_ITEMS is paid by the Deliver button, never by an event. Only add at the end. */
public enum MissionType {
  BREAK_BLOCKS, HARVEST_CROPS, KILL_MOBS, BREED_ANIMALS, TRADE, EXPLORE, FISH, DELIVER_ITEMS;

  /** Whether {@code filter} (block, entity or item ids and #tags) means something for this kind. */
  public boolean takesFilter() { return this != TRADE && this != EXPLORE && this != FISH; }
}
