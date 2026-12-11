package com.zianblk.zianutilities.neoforge.breeding;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zianblk.zianutilities.neoforge.Tr;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The checks of the breeding editor on the document it edits (pure, no Minecraft). The screen runs them to mark what is wrong and the server runs them again on
 * every save. The limits are the ones BreedingConfig.validate() already imposes, so nothing the editor accepts can make the real loader refuse the file.
 * The document has the fields of BreedingConfig except the currencies, which are a list of {id, minutes} rows (the file keeps a map).
 */
public final class BreedingEditorChecks {
  public record Issue(String path, String key, String es, List<Object> args) {
    public Issue {
      args = List.copyOf(args);
    }
  }

  public static final long MIN_FLOOR_MINUTES = 120, MAX_MINUTES = 525_600;
  public static final int MAX_SLOTS = 8, MAX_COINS = 128;
  static final Pattern COIN = Pattern.compile("[a-z0-9_.-]+(?::[a-z0-9/._-]+)?");
  /** Labels of the fields: key suffix and the Spanish text (also the wording of the screen rows). */
  static final Map<String, String> LABELS = Map.ofEntries(
      Map.entry("enabled", "Crianza activada"), Map.entry("respectGenerationRestrictions", "Respetar generaciones activas"),
      Map.entry("baseMinutes", "Tiempo base de crianza"), Map.entry("minimumMinutes", "Tiempo mínimo con aceleración"),
      Map.entry("defaultSlots", "Ranuras normales"), Map.entry("vipSlots", "Ranuras VIP"), Map.entry("maxSlots", "Ranuras máximas"),
      Map.entry("alphaChance", "Probabilidad de alfa"), Map.entry("balanceRevision", "Revisión del equilibrio"), Map.entry("coin", "Moneda"),
      Map.entry("coinMinutes", "Minutos que quita cada unidad"));

  private static final String P = "zianutilities.breeding.editor.err.";
  public static final String ERR_PARSE = P + "parse", ES_PARSE = "%s";

  private BreedingEditorChecks() {}

  static String label(String field) { return Tr.label("zianutilities.breeding.editor.f." + field, LABELS.get(field)); }

  // ---------------------------------------------------------------- units

  /** Minutes as the OP reads them, in hours ("12", "1.5", "1.683"); three decimals bring every whole minute back exactly. */
  public static String showHours(long minutes) {
    BigDecimal h = BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 3, RoundingMode.HALF_UP).stripTrailingZeros();
    return h.signum() == 0 ? "0" : h.toPlainString();
  }

  /** Hours typed by the OP (comma or point) as whole minutes; null when it is not a finite number. */
  public static Long hoursToMinutes(String text) {
    try {
      BigDecimal h = new BigDecimal(text.trim().replace(',', '.'));
      BigDecimal minutes = h.multiply(BigDecimal.valueOf(60)).setScale(0, RoundingMode.HALF_UP);
      return minutes.abs().compareTo(BigDecimal.valueOf(1_000_000_000L)) > 0 ? null : minutes.longValueExact();
    } catch (NumberFormatException | ArithmeticException notANumber) {
      return null;
    }
  }

  /** Fraction (0.05) as percent text ("5"), and back. */
  public static String showPercent(double fraction) { return com.zianblk.zianutilities.neoforge.raids.RaidUnits.PERCENT.show(fraction); }

  public static Double percentToFraction(String text) {
    try {
      double d = Double.parseDouble(text.trim().replace(',', '.'));
      return Double.isFinite(d) ? com.zianblk.zianutilities.neoforge.raids.RaidUnits.PERCENT.store(d) : null;
    } catch (NumberFormatException notANumber) {
      return null;
    }
  }

  public static boolean validCoinId(String id) { return id != null && id.length() <= 100 && COIN.matcher(id).matches(); }

  // ---------------------------------------------------------------- checks

  private static BigDecimal number(JsonObject doc, String key) {
    JsonElement e = doc.get(key);
    if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return null;
    return e.getAsBigDecimal();
  }

  /** The whole number of a field, or null after adding the issue (not a number / not whole / not in the range). */
  private static Long whole(JsonObject doc, String key, long min, long max, String rangeKey, String rangeEs, List<Issue> out) {
    BigDecimal n = number(doc, key);
    if (n == null) {
      out.add(new Issue(key, P + "number", "«%s» debe ser un número", List.of(label(key))));
      return null;
    }
    if (n.stripTrailingZeros().scale() > 0) {
      out.add(new Issue(key, P + "integer", "«%s» debe ser un número entero", List.of(label(key))));
      return null;
    }
    if (n.compareTo(BigDecimal.valueOf(min)) < 0 || n.compareTo(BigDecimal.valueOf(max)) > 0) {
      out.add(new Issue(key, rangeKey, rangeEs, List.of(label(key))));
      return null;
    }
    return n.longValueExact();
  }

  private static boolean bool(JsonObject doc, String key, List<Issue> out) {
    JsonElement e = doc.get(key);
    if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
      out.add(new Issue(key, P + "bool", "«%s» debe ser sí o no", List.of(label(key))));
      return false;
    }
    return true;
  }

  public static List<Issue> check(JsonObject doc) {
    List<Issue> out = new ArrayList<>();
    bool(doc, "enabled", out);
    bool(doc, "respectGenerationRestrictions", out);
    String timeKey = P + "minutes", timeEs = "«%s» debe estar entre 2 horas (120 minutos) y 8.760 horas (525.600 minutos)";
    Long base = whole(doc, "baseMinutes", MIN_FLOOR_MINUTES, MAX_MINUTES, timeKey, timeEs, out);
    Long min = whole(doc, "minimumMinutes", MIN_FLOOR_MINUTES, MAX_MINUTES, timeKey, timeEs, out);
    if (base != null && min != null && min > base)
      out.add(new Issue("minimumMinutes", P + "time_order", "El tiempo mínimo (%s h) no puede ser mayor que el tiempo base (%s h): sube el base o baja el mínimo", List.of(showHours(min), showHours(base))));
    String slotKey = P + "slots_range", slotEs = "«%s» debe estar entre 1 y 8";
    Long def = whole(doc, "defaultSlots", 1, MAX_SLOTS, slotKey, slotEs, out);
    Long vip = whole(doc, "vipSlots", 1, MAX_SLOTS, slotKey, slotEs, out);
    Long max = whole(doc, "maxSlots", 1, MAX_SLOTS, slotKey, slotEs, out);
    if (def != null && vip != null && max != null && !(def <= vip && vip <= max))
      out.add(new Issue(def > vip ? "vipSlots" : "maxSlots", P + "slots_order", "Las ranuras deben cumplir: normales ≤ VIP ≤ máximas (ahora %s, %s y %s)", List.of(def, vip, max)));
    BigDecimal alpha = number(doc, "alphaChance");
    if (alpha == null) out.add(new Issue("alphaChance", P + "number", "«%s» debe ser un número", List.of(label("alphaChance"))));
    else if (alpha.signum() < 0 || alpha.compareTo(BigDecimal.ONE) > 0) out.add(new Issue("alphaChance", P + "percent", "«%s» debe estar entre 0 y 100 %%", List.of(label("alphaChance"))));
    JsonElement coins = doc.get("currencies");
    if (coins == null || !coins.isJsonArray()) {
      out.add(new Issue("currencies", ERR_PARSE, ES_PARSE, List.of("currencies")));
      return out;
    }
    JsonArray rows = coins.getAsJsonArray();
    if (rows.size() > MAX_COINS) out.add(new Issue("currencies", P + "too_many", "Máximo 128 monedas: quita alguna fila", List.of()));
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < rows.size(); i++) {
      String path = "currency." + i;
      if (!rows.get(i).isJsonObject()) {
        out.add(new Issue(path, ERR_PARSE, ES_PARSE, List.of("currencies[" + i + "]")));
        continue;
      }
      JsonObject row = rows.get(i).getAsJsonObject();
      String id = row.has("id") && row.get("id").isJsonPrimitive() ? row.get("id").getAsString().trim() : "";
      if (id.isEmpty()) out.add(new Issue(path, P + "coin_empty", "Elige una moneda en la fila %s o quítala", List.of(i + 1)));
      else if (!validCoinId(id)) out.add(new Issue(path, P + "coin_id", "La moneda «%s» no vale: escribe un id como avecoins:goldcoin (a-z, 0-9, _ . - / y :)", List.of(id)));
      else if (!seen.add(id)) out.add(new Issue(path, P + "coin_dup", "La moneda «%s» está repetida: deja una sola fila", List.of(id)));
      BigDecimal m = number(row, "minutes");
      if (m == null) out.add(new Issue(path, P + "number", "«%s» debe ser un número", List.of(label("coinMinutes"))));
      else if (m.stripTrailingZeros().scale() > 0) out.add(new Issue(path, P + "integer", "«%s» debe ser un número entero", List.of(label("coinMinutes"))));
      else if (m.compareTo(BigDecimal.ONE) < 0 || m.compareTo(BigDecimal.valueOf(MAX_MINUTES)) > 0)
        out.add(new Issue(path, P + "coin_minutes", "«%s» debe estar entre 1 y 525.600 minutos", List.of(label("coinMinutes"))));
    }
    return out;
  }

  // ---------------------------------------------------------------- document <-> config

  public static JsonObject docOf(BreedingConfig c) {
    JsonObject o = new JsonObject();
    o.addProperty("enabled", c.enabled);
    o.addProperty("respectGenerationRestrictions", c.respectGenerationRestrictions);
    o.addProperty("baseMinutes", c.baseMinutes);
    o.addProperty("minimumMinutes", c.minimumMinutes);
    o.addProperty("defaultSlots", c.defaultSlots);
    o.addProperty("vipSlots", c.vipSlots);
    o.addProperty("maxSlots", c.maxSlots);
    o.addProperty("alphaChance", c.alphaChance);
    o.addProperty("balanceRevision", c.balanceRevision);
    JsonArray rows = new JsonArray();
    for (var e : c.currencyReductionsMinutes.entrySet()) {
      JsonObject row = new JsonObject();
      row.addProperty("id", e.getKey());
      row.addProperty("minutes", e.getValue());
      rows.add(row);
    }
    o.add("currencies", rows);
    return o;
  }

  /** Writes the edited fields of a checked document over the file's own object; every other key of the file (balanceRevision, anything unknown) stays as it was. */
  public static void applyTo(JsonObject doc, JsonObject file) {
    file.add("enabled", doc.get("enabled"));
    file.add("respectGenerationRestrictions", doc.get("respectGenerationRestrictions"));
    for (String k : List.of("baseMinutes", "minimumMinutes", "defaultSlots", "vipSlots", "maxSlots")) file.addProperty(k, doc.get(k).getAsBigDecimal().longValueExact());
    file.addProperty("alphaChance", doc.get("alphaChance").getAsDouble());
    JsonObject map = new JsonObject();
    for (JsonElement row : doc.getAsJsonArray("currencies")) map.addProperty(row.getAsJsonObject().get("id").getAsString().trim(), row.getAsJsonObject().get("minutes").getAsLong());
    file.add("currencyReductionsMinutes", map);
  }

  /** "field: before→after" for what an OP changed between two documents (at most 8, then the count); empty when nothing did. */
  public static String diff(JsonObject before, JsonObject after) {
    List<String> changes = new ArrayList<>();
    for (String k : List.of("enabled", "respectGenerationRestrictions", "baseMinutes", "minimumMinutes", "defaultSlots", "vipSlots", "maxSlots", "alphaChance"))
      if (!java.util.Objects.equals(before.get(k), after.get(k))) changes.add(k + ": " + before.get(k) + "→" + after.get(k));
    Map<String, String> a = coins(before), b = coins(after);
    Set<String> ids = new java.util.TreeSet<>(a.keySet());
    ids.addAll(b.keySet());
    for (String id : ids) if (!java.util.Objects.equals(a.get(id), b.get(id))) changes.add("moneda " + id + ": " + (a.get(id) == null ? "-" : a.get(id)) + "→" + (b.get(id) == null ? "-" : b.get(id)));
    return String.join("; ", changes.subList(0, Math.min(8, changes.size()))) + (changes.size() > 8 ? " (+" + (changes.size() - 8) + ")" : "");
  }

  private static Map<String, String> coins(JsonObject doc) {
    Map<String, String> out = new java.util.TreeMap<>();
    for (JsonElement row : doc.getAsJsonArray("currencies")) out.put(row.getAsJsonObject().get("id").getAsString().trim(), row.getAsJsonObject().get("minutes").getAsString());
    return out;
  }
}
