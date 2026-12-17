package com.zianblk.zianutilities.core.tragaperras;

/** The fixed set of reel symbols; the id is what the config file stores. */
public enum SlotSymbol {
  SIETE("siete"), CAMPANA("campana"), CEREZA("cereza"), DIAMANTE("diamante"), BARRA("barra"), ESTRELLA("estrella");

  private final String id;

  SlotSymbol(String id) { this.id = id; }

  public String id() { return id; }

  /** Null when the id is not one of the symbols. */
  public static SlotSymbol of(String id) {
    for (SlotSymbol s : values()) if (s.id.equals(id)) return s;
    return null;
  }
}
