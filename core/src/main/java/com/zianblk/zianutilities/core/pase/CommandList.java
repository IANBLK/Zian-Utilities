package com.zianblk.zianutilities.core.pase;

import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import java.util.List;

/**
 * The rules for changing the whitelist of commands a reward may run, with no Minecraft: only an OP of level 4 can add or remove, a command is one line of at most 256
 * characters, and a command a reward still uses cannot be removed (the season would stop loading). The server checks this on every action, never the screen.
 */
public final class CommandList {
  public static final int MAX = 200, MAX_LENGTH = 256;
  public static final String ERR_OP4 = "zianutilities.pase.cmdlist.op4", ES_OP4 = "Solo un OP de nivel 4 puede cambiar la lista de comandos permitidos";
  public static final String ERR_BAD = "zianutilities.pase.cmdlist.bad", ES_BAD = "El comando debe tener entre 1 y 256 caracteres, en una sola línea y sin la barra del principio";
  public static final String ERR_DUP = "zianutilities.pase.cmdlist.duplicate", ES_DUP = "El comando «%s» ya está en la lista";
  public static final String ERR_FULL = "zianutilities.pase.cmdlist.full", ES_FULL = "La lista ya tiene el máximo de comandos (%s)";
  public static final String ERR_MISSING = "zianutilities.pase.cmdlist.missing", ES_MISSING = "El comando «%s» no está en la lista";
  public static final String ERR_USED = "zianutilities.pase.cmdlist.used", ES_USED = "No se puede quitar «%s»: lo usan %s premios; quítalo antes de esos premios";

  private CommandList() {}

  /** What the editor stores: no spaces around it and no leading slash. */
  public static String normalize(String command) {
    String c = command == null ? "" : command.trim();
    return c.startsWith("/") ? c.substring(1).trim() : c;
  }

  public static Problem checkAdd(List<String> current, String command, boolean op4) {
    if (!op4) return new Problem(-1, ERR_OP4, ES_OP4, List.of());
    String c = normalize(command);
    if (c.isEmpty() || c.length() > MAX_LENGTH || c.indexOf('\n') >= 0 || c.indexOf('\r') >= 0) return new Problem(-1, ERR_BAD, ES_BAD, List.of());
    if (current.contains(c)) return new Problem(-1, ERR_DUP, ES_DUP, List.of(c));
    if (current.size() >= MAX) return new Problem(-1, ERR_FULL, ES_FULL, List.of(MAX));
    return null;
  }

  /** {@code usedBy}: how many rewards of the loaded seasons run this command. */
  public static Problem checkRemove(List<String> current, String command, boolean op4, int usedBy) {
    if (!op4) return new Problem(-1, ERR_OP4, ES_OP4, List.of());
    String c = normalize(command);
    if (!current.contains(c)) return new Problem(-1, ERR_MISSING, ES_MISSING, List.of(c));
    if (usedBy > 0) return new Problem(-1, ERR_USED, ES_USED, List.of(c, usedBy));
    return null;
  }

  /** Every translatable text of this class, so a test can compare them with the language files. */
  public static final List<String[]> TEXTS = List.of(new String[] {ERR_OP4, ES_OP4}, new String[] {ERR_BAD, ES_BAD}, new String[] {ERR_DUP, ES_DUP}, new String[] {ERR_FULL, ES_FULL},
      new String[] {ERR_MISSING, ES_MISSING}, new String[] {ERR_USED, ES_USED});
}
