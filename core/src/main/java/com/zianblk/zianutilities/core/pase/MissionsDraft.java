package com.zianblk.zianutilities.core.pase;

import com.zianblk.zianutilities.core.config.WeightedList;
import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.config.WeightedList.Row;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What an OP is editing of the pass configuration besides the rewards: the daily and weekly mission pools (kept as {@link WeightedList}s),
 * the open dimensions and the settings (missions per day and week, the two caps, the reset hour and day, the roulette). Pure data: the
 * server validates the draft with {@link #validate} and writes the file; nothing here touches it. A draft is only ever a proposal: players
 * keep today's and this week's drawn missions until the next reset (see {@link BoardPins}), so editing never takes progress away.
 */
public final class MissionsDraft {
  public enum Pool { DAILY, WEEKLY, SETTINGS }

  /** One row of a pool. {@code type} is the name in the file (an unknown one is reported, never thrown); weight and active live in the list row. */
  public record Mission(String id, String type, List<String> filter, int target, int xp, String dimension, String name) {
    public Mission {
      filter = List.copyOf(filter);
    }

    public static Mission of(MissionDef d) { return new Mission(d.id(), d.type().key(), d.filter(), d.target(), d.xp(), d.dimension(), d.name()); }
  }

  /** The numbers and switches. {@code resetDay} is ISO (1 = Monday ... 7 = Sunday). */
  public record Settings(int perDay, int perWeek, int dailyCap, int weeklyCap, int resetHour, int resetMinute, int resetDay, boolean roulette) {}

  public record Located(Pool pool, Problem problem) {}

  /** What only the server knows: which dimensions exist and whether a block, item or entity id (or #tag) exists for a kind of mission. Null = fine. */
  public interface Checks {
    boolean dimensionKnown(String dimension);

    Problem filter(MissionType type, String entry);
  }

  /** The {@code row} of a settings problem says which setting it is about. */
  public static final int S_PER_DAY = 0, S_PER_WEEK = 1, S_DAILY_CAP = 2, S_WEEKLY_CAP = 3, S_HOUR = 4, S_DAY = 5, S_DIMENSIONS = 6, SETTING_COUNT = 7;
  public static final int MAX_ROWS = 200, MAX_TARGET = 1_000_000, MAX_FILTER = 16, MAX_NAME = 64, MAX_WEEKLY_CAP = 10_000_000;
  public static final String ERR_ID_EMPTY = "zianutilities.editor.err.m_id_empty", ERR_ID = "zianutilities.editor.err.m_id", ERR_ID_DUP = "zianutilities.editor.err.m_id_dup",
      ERR_WEIGHT_MAX = "zianutilities.editor.err.m_weight_max", ERR_TARGET = "zianutilities.editor.err.m_target", ERR_XP = "zianutilities.editor.err.m_xp",
      ERR_TYPE = "zianutilities.editor.err.m_type", ERR_FILTER_TYPE = "zianutilities.editor.err.m_filter_type", ERR_FILTER_MANY = "zianutilities.editor.err.m_filter_many",
      ERR_FILTER_SYNTAX = "zianutilities.editor.err.m_filter_syntax", ERR_DIM_BAD = "zianutilities.editor.err.m_dim_bad", ERR_DIM = "zianutilities.editor.err.m_dim",
      ERR_NAME = "zianutilities.editor.err.m_name", ERR_PER_DAY = "zianutilities.editor.err.per_day", ERR_PER_WEEK = "zianutilities.editor.err.per_week",
      ERR_PER_RANGE = "zianutilities.editor.err.per_range", ERR_DAILY_CAP = "zianutilities.editor.err.daily_cap", ERR_WEEKLY_CAP = "zianutilities.editor.err.weekly_cap",
      ERR_HOUR = "zianutilities.editor.err.reset_hour", ERR_DAY = "zianutilities.editor.err.reset_day";
  public static final String ES_ID_EMPTY = "Falta el id de la misión; escribe uno, por ejemplo mine-iron", ES_ID = "El id «%s» no es válido; usa 1-48 letras, números, . - _ (ej.: mine-iron)",
      ES_ID_DUP = "El id «%s» ya existe; elige otro (ni entre diarias y semanales)", ES_WEIGHT_MAX = "El peso no puede pasar de %s (es %s); pon por ejemplo 10",
      ES_TARGET = "El objetivo debe ser de 1 a %s (es %s); pon por ejemplo 32", ES_XP = "La XP debe ser de 0 a %s (es %s); pon por ejemplo 300", ES_TYPE = "El tipo «%s» no existe; elige uno con el botón Tipo",
      ES_FILTER_TYPE = "El tipo «%s» no admite filtro; déjalo vacío", ES_FILTER_MANY = "El filtro lleva demasiadas entradas (máximo %s); quita alguna",
      ES_FILTER_SYNTAX = "«%s» no es un id ni una etiqueta; ej.: minecraft:stone o #minecraft:iron_ores", ES_DIM_BAD = "«%s» no es una dimensión válida; ej.: minecraft:the_nether", ES_DIM = "La dimensión «%s» no existe en este servidor; elige otra con el botón",
      ES_NAME = "El nombre no puede pasar de %s caracteres; acórtalo", ES_PER_DAY = "Hay más misiones por día (%s) que disponibles (%s); baja el número o activa más",
      ES_PER_WEEK = "Hay más retos por semana (%s) que disponibles (%s); baja el número o activa más", ES_PER_RANGE = "Debe ser de %s a %s (es %s); pon por ejemplo 4",
      ES_DAILY_CAP = "El tope diario de misiones debe ser de 1 a %s (es %s); pon por ejemplo 1400", ES_WEEKLY_CAP = "El tope semanal debe ser de 1 a %s (es %s); pon por ejemplo 3000",
      ES_HOUR = "La hora de reinicio debe ser de 0 a 23 (es %s); pon por ejemplo 4", ES_DAY = "El día de reinicio no es válido (es %s); elige uno con el botón";

  private final WeightedList<Mission> daily, weekly;
  private final List<String> unlocked = new ArrayList<>();
  private final List<String> changes = new ArrayList<>();
  private final int xpDailyCap;
  private Settings settings;

  public MissionsDraft(List<Row<Mission>> daily, List<Row<Mission>> weekly, List<String> unlocked, Settings settings, int xpDailyCap) {
    this.daily = new WeightedList<>(true, daily);
    this.weekly = new WeightedList<>(true, weekly);
    this.unlocked.addAll(unlocked);
    this.settings = settings;
    this.xpDailyCap = xpDailyCap;
  }

  public static Row<Mission> row(Mission m, int weight, boolean active) { return new Row<>(m.type(), weight, active, 0, 0, m); }

  public WeightedList<Mission> list(Pool pool) { return pool == Pool.WEEKLY ? weekly : daily; }

  public List<String> unlocked() { return List.copyOf(unlocked); }

  public Settings settings() { return settings; }

  public int xpDailyCap() { return xpDailyCap; }

  /** The most the daily missions may bring in one day: the share of the daily cap the engine allows. */
  public int dailyCapMax() { return (int) Math.floor(PaseRules.MISSION_SHARE * xpDailyCap); }

  /** What was done in this draft, one short text per change (the summary of the change log). */
  public List<String> changes() { return List.copyOf(changes); }

  /** Rows that can be drawn: active, with weight and in an open dimension. */
  public int eligible(Pool pool) {
    int n = 0;
    for (Row<Mission> r : list(pool).rows()) if (r.active() && r.weight() > 0 && unlocked.contains(dimensionOf(r.payload()))) n++;
    return n;
  }

  private static String dimensionOf(Mission m) {
    try {
      return MissionDef.dimensionId(m.dimension());
    } catch (IllegalArgumentException bad) {
      return m.dimension();
    }
  }

  // ------------------------------------------------------------------ edits

  public boolean add(Pool pool, Mission m, int weight) {
    if (pool == Pool.SETTINGS || list(pool).size() >= MAX_ROWS) return false;
    list(pool).add(row(m, weight, true));
    changes.add("añadir " + name(pool) + " " + m.id());
    return true;
  }

  /** Replaces the content of a row (not its id: the progress of the players is keyed by it) keeping its weight and switch. */
  public boolean replace(Pool pool, int index, Mission m) {
    if (pool == Pool.SETTINGS || index < 0 || index >= list(pool).size() || !list(pool).get(index).payload().id().equals(m.id())) return false;
    Row<Mission> old = list(pool).get(index);
    list(pool).set(index, new Row<>(m.type(), old.weight(), old.active(), 0, 0, m));
    changes.add("editar " + name(pool) + " " + m.id());
    return true;
  }

  public boolean remove(Pool pool, int index) {
    if (pool == Pool.SETTINGS || index < 0 || index >= list(pool).size()) return false;
    changes.add("quitar " + name(pool) + " " + list(pool).get(index).payload().id());
    return list(pool).remove(index);
  }

  /** The value is stored as sent: a weight of 0 or less (on an active row), a target below 1 or a negative XP stop the save with a message, never a silent fix. */
  public boolean setNumber(Pool pool, int index, String field, long value) {
    if (pool == Pool.SETTINGS || index < 0 || index >= list(pool).size()) return false;
    Row<Mission> r = list(pool).get(index);
    Mission m = r.payload();
    int v = (int) Math.max(Integer.MIN_VALUE / 2, Math.min(Integer.MAX_VALUE / 2, value));
    switch (field) {
      case "weight" -> list(pool).set(index, r.withWeight(v));
      case "target" -> list(pool).set(index, r.withPayload(new Mission(m.id(), m.type(), m.filter(), v, m.xp(), m.dimension(), m.name())));
      case "xp" -> list(pool).set(index, r.withPayload(new Mission(m.id(), m.type(), m.filter(), m.target(), v, m.dimension(), m.name())));
      default -> {
        return false;
      }
    }
    changes.add(field + " " + name(pool) + " " + m.id() + " = " + v);
    return true;
  }

  public boolean setActive(Pool pool, int index, boolean active) {
    if (pool == Pool.SETTINGS || index < 0 || index >= list(pool).size()) return false;
    list(pool).set(index, list(pool).get(index).withActive(active));
    changes.add((active ? "activar " : "desactivar ") + name(pool) + " " + list(pool).get(index).payload().id());
    return true;
  }

  /** Settings by their name in the file; false for an unknown name. Values are stored as sent and judged by {@link #validate}. */
  public boolean setSetting(String key, long value) {
    int v = (int) Math.max(Integer.MIN_VALUE / 2, Math.min(Integer.MAX_VALUE / 2, value));
    Settings s = settings;
    settings = switch (key) {
      case "perDay" -> new Settings(v, s.perWeek, s.dailyCap, s.weeklyCap, s.resetHour, s.resetMinute, s.resetDay, s.roulette);
      case "perWeek" -> new Settings(s.perDay, v, s.dailyCap, s.weeklyCap, s.resetHour, s.resetMinute, s.resetDay, s.roulette);
      case "dailyCap" -> new Settings(s.perDay, s.perWeek, v, s.weeklyCap, s.resetHour, s.resetMinute, s.resetDay, s.roulette);
      case "weeklyCap" -> new Settings(s.perDay, s.perWeek, s.dailyCap, v, s.resetHour, s.resetMinute, s.resetDay, s.roulette);
      case "resetHour" -> new Settings(s.perDay, s.perWeek, s.dailyCap, s.weeklyCap, v, s.resetMinute, s.resetDay, s.roulette);
      case "resetDay" -> new Settings(s.perDay, s.perWeek, s.dailyCap, s.weeklyCap, s.resetHour, s.resetMinute, v, s.roulette);
      case "rouletteEnabled" -> new Settings(s.perDay, s.perWeek, s.dailyCap, s.weeklyCap, s.resetHour, s.resetMinute, s.resetDay, value != 0);
      default -> null;
    };
    if (settings == null) {
      settings = s;
      return false;
    }
    changes.add(key + " = " + value);
    return true;
  }

  /** Opens or closes a dimension (canonical id). False when nothing changes or the id is malformed. */
  public boolean setDimension(String dimension, boolean open) {
    String dim;
    try {
      dim = MissionDef.dimensionId(dimension);
    } catch (IllegalArgumentException bad) {
      return false;
    }
    if (open == unlocked.contains(dim)) return false;
    if (open) unlocked.add(dim);
    else unlocked.remove(dim);
    changes.add((open ? "abrir " : "cerrar ") + dim);
    return true;
  }

  /** Identifies this exact draft (every change and every value): a save that asked for a confirmation only goes through for the same signature. */
  public String signature() { return String.join("|", changes) + "#" + settings + "#" + unlocked + "#" + daily.rows() + "#" + weekly.rows(); }

  /**
   * Whether moving the reset to the new hour and day starts a new game day and/or week right now (the new key is later than the current one):
   * the counters of every player are wiped by their next action. {daily, weekly}.
   */
  public static boolean[] resetsNow(java.time.Instant now, java.time.ZoneId zone, java.time.LocalTime oldTime, java.time.DayOfWeek oldDay, java.time.LocalTime newTime, java.time.DayOfWeek newDay) {
    java.time.LocalDate oldDate = dayKey(now, zone, oldTime), newDate = dayKey(now, zone, newTime);
    boolean weekly = newDate.with(java.time.temporal.TemporalAdjusters.previousOrSame(newDay)).isAfter(oldDate.with(java.time.temporal.TemporalAdjusters.previousOrSame(oldDay)));
    return new boolean[] {newDate.isAfter(oldDate), weekly};
  }

  private static java.time.LocalDate dayKey(java.time.Instant now, java.time.ZoneId zone, java.time.LocalTime reset) {
    return now.atZone(zone).toLocalDateTime().minusHours(reset.getHour()).minusMinutes(reset.getMinute()).toLocalDate();
  }

  private static String name(Pool pool) { return pool == Pool.WEEKLY ? "semanal" : "diaria"; }

  // ------------------------------------------------------------------ validation

  private static Problem p(int row, String key, String es, Object... args) { return new Problem(row, key, es, List.of(args)); }

  /** The first reason this mission cannot be saved (everything but its weight), or null. {@code maxXp} is the cap its pool allows per mission. */
  public static Problem check(Mission m, int row, int maxXp, Checks checks) {
    if (m.id() == null || m.id().isEmpty()) return p(row, ERR_ID_EMPTY, ES_ID_EMPTY);
    if (!MissionDef.ID.matcher(m.id()).matches()) return p(row, ERR_ID, ES_ID, m.id());
    MissionType type = MissionType.ofKey(m.type());
    if (type == null) return p(row, ERR_TYPE, ES_TYPE, String.valueOf(m.type()));
    if (m.target() < 1 || m.target() > MAX_TARGET) return p(row, ERR_TARGET, ES_TARGET, MAX_TARGET, m.target());
    if (m.xp() < 0 || m.xp() > maxXp) return p(row, ERR_XP, ES_XP, maxXp, m.xp());
    if (!m.filter().isEmpty() && !type.takesFilter()) return p(row, ERR_FILTER_TYPE, ES_FILTER_TYPE, m.type());
    if (m.filter().size() > MAX_FILTER) return p(row, ERR_FILTER_MANY, ES_FILTER_MANY, MAX_FILTER);
    for (String f : m.filter()) {
      if (f == null || f.length() > 100 || !MissionDef.ENTRY.matcher(f).matches()) return p(row, ERR_FILTER_SYNTAX, ES_FILTER_SYNTAX, String.valueOf(f));
      Problem bad = checks.filter(type, f);
      if (bad != null) return new Problem(row, bad.key(), bad.es(), bad.args());
    }
    if (m.name() != null && m.name().length() > MAX_NAME) return p(row, ERR_NAME, ES_NAME, MAX_NAME);
    String dim;
    try {
      dim = MissionDef.dimensionId(m.dimension());
    } catch (IllegalArgumentException bad) {
      return p(row, ERR_DIM_BAD, ES_DIM_BAD, String.valueOf(m.dimension()));
    }
    if (!checks.dimensionKnown(dim)) return p(row, ERR_DIM, ES_DIM, dim);
    return null;
  }

  /** Problem of a mission about to be added (or edited at {@code replacing}, -1 for a new one): its own checks plus an id that is not used by any other row of either pool. */
  public Problem checkNew(Pool pool, Mission m, int replacing, Checks checks) {
    Problem bad = check(m, -1, pool == Pool.WEEKLY ? settings.weeklyCap : xpDailyCap, checks);
    if (bad != null) return bad;
    for (Pool other : new Pool[] {Pool.DAILY, Pool.WEEKLY}) {
      List<Row<Mission>> rows = list(other).rows();
      for (int i = 0; i < rows.size(); i++)
        if (rows.get(i).payload().id().equals(m.id()) && !(other == pool && i == replacing)) return p(-1, ERR_ID_DUP, ES_ID_DUP, m.id());
    }
    return null;
  }

  /** Every problem of the draft with where it is; empty means it can be saved. */
  public List<Located> validate(Checks checks) {
    List<Located> out = new ArrayList<>();
    Map<String, Integer> seen = new HashMap<>();
    for (Pool pool : new Pool[] {Pool.DAILY, Pool.WEEKLY}) {
      WeightedList<Mission> list = list(pool);
      int maxXp = pool == Pool.WEEKLY ? settings.weeklyCap : xpDailyCap;
      for (int i = 0; i < list.size(); i++) {
        Row<Mission> r = list.get(i);
        Mission m = r.payload();
        Problem bad = check(m, i, maxXp, checks);
        boolean repeated = seen.put(String.valueOf(m.id()), 1) != null;
        if (bad == null && repeated) bad = p(i, ERR_ID_DUP, ES_ID_DUP, m.id());
        if (bad == null) {
          if (r.weight() > MissionDef.MAX_WEIGHT || r.weight() < 0) bad = p(i, ERR_WEIGHT_MAX, ES_WEIGHT_MAX, MissionDef.MAX_WEIGHT, r.weight());
          else if (r.active() && r.weight() <= 0) bad = p(i, WeightedList.ERR_WEIGHT, WeightedList.ES_WEIGHT, r.weight());
        }
        if (bad != null) out.add(new Located(pool, bad));
      }
    }
    int cap = PaseRules.MAX_PER_DAY;
    if (settings.perDay < 0 || settings.perDay > cap) out.add(new Located(Pool.SETTINGS, p(S_PER_DAY, ERR_PER_RANGE, ES_PER_RANGE, 0, cap, settings.perDay)));
    else if (settings.perDay > eligible(Pool.DAILY)) out.add(new Located(Pool.SETTINGS, p(S_PER_DAY, ERR_PER_DAY, ES_PER_DAY, settings.perDay, eligible(Pool.DAILY))));
    if (settings.perWeek < 0 || settings.perWeek > cap) out.add(new Located(Pool.SETTINGS, p(S_PER_WEEK, ERR_PER_RANGE, ES_PER_RANGE, 0, cap, settings.perWeek)));
    else if (settings.perWeek > eligible(Pool.WEEKLY)) out.add(new Located(Pool.SETTINGS, p(S_PER_WEEK, ERR_PER_WEEK, ES_PER_WEEK, settings.perWeek, eligible(Pool.WEEKLY))));
    if (settings.dailyCap < 1 || settings.dailyCap > dailyCapMax()) out.add(new Located(Pool.SETTINGS, p(S_DAILY_CAP, ERR_DAILY_CAP, ES_DAILY_CAP, dailyCapMax(), settings.dailyCap)));
    if (settings.weeklyCap < 1 || settings.weeklyCap > MAX_WEEKLY_CAP) out.add(new Located(Pool.SETTINGS, p(S_WEEKLY_CAP, ERR_WEEKLY_CAP, ES_WEEKLY_CAP, MAX_WEEKLY_CAP, settings.weeklyCap)));
    if (settings.resetHour < 0 || settings.resetHour > 23) out.add(new Located(Pool.SETTINGS, p(S_HOUR, ERR_HOUR, ES_HOUR, settings.resetHour)));
    if (settings.resetDay < 1 || settings.resetDay > 7) out.add(new Located(Pool.SETTINGS, p(S_DAY, ERR_DAY, ES_DAY, settings.resetDay)));
    for (String dim : unlocked) {
      try {
        String canonical = MissionDef.dimensionId(dim);
        if (!checks.dimensionKnown(canonical)) out.add(new Located(Pool.SETTINGS, p(S_DIMENSIONS, ERR_DIM, ES_DIM, canonical)));
      } catch (IllegalArgumentException bad) {
        out.add(new Located(Pool.SETTINGS, p(S_DIMENSIONS, ERR_DIM_BAD, ES_DIM_BAD, dim)));
      }
    }
    return out;
  }
}
