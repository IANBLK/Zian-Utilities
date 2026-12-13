package com.zianblk.zianutilities.core.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.Function;

/**
 * Editable list of rows with a type, a weight, an active flag and a min/max, shared by every in-game editor (pass rewards, and
 * later raids, quests and gacha). Pure data: no Minecraft. {@code P} is what the row carries (a reward, a pool entry...).
 * Validation returns translatable {@link Problem}s and never throws: whoever saves must refuse while the list is not empty.
 */
public final class WeightedList<P> {
  /** {@code type} is free text of the caller; {@code min}/{@code max} are unused (0) when the rows have no range. */
  public record Row<P>(String type, int weight, boolean active, int min, int max, P payload) {
    public Row<P> withWeight(int w) { return new Row<>(type, w, active, min, max, payload); }
    public Row<P> withActive(boolean a) { return new Row<>(type, weight, a, min, max, payload); }
    public Row<P> withRange(int lo, int hi) { return new Row<>(type, weight, active, lo, hi, payload); }
    public Row<P> withPayload(P p) { return new Row<>(type, weight, active, min, max, p); }
  }

  /** A translatable reason a row cannot be saved. Args are only String or Number. {@code row} is 0-based, -1 for the whole list. */
  public record Problem(int row, String key, String es, List<Object> args) {
    public Problem {
      args = List.copyOf(args);
    }
  }

  public static final String ERR_WEIGHT = "zianutilities.editor.err.weight", ERR_RANGE = "zianutilities.editor.err.range";
  public static final String ES_WEIGHT = "El peso debe ser mayor que 0 (es %s)", ES_RANGE = "El mínimo (%s) no puede superar el máximo (%s)";

  private final boolean weighted;
  private final List<Row<P>> rows = new ArrayList<>();

  public WeightedList(boolean weighted, List<Row<P>> rows) {
    this.weighted = weighted;
    this.rows.addAll(rows);
  }

  public boolean weighted() { return weighted; }

  public List<Row<P>> rows() { return Collections.unmodifiableList(rows); }

  public int size() { return rows.size(); }

  public Row<P> get(int i) { return rows.get(i); }

  public void add(Row<P> row) { rows.add(row); }

  /** Replaces a row; false when the index does not exist. */
  public boolean set(int i, Row<P> row) {
    if (i < 0 || i >= rows.size()) return false;
    rows.set(i, row);
    return true;
  }

  public boolean remove(int i) {
    if (i < 0 || i >= rows.size()) return false;
    rows.remove(i);
    return true;
  }

  /** Moves a row {@code delta} places (negative = up); false when it would leave the list. */
  public boolean move(int i, int delta) {
    int to = i + delta;
    if (i < 0 || i >= rows.size() || to < 0 || to >= rows.size() || delta == 0) return false;
    rows.add(to, rows.remove(i));
    return true;
  }

  public WeightedList<P> copy() { return new WeightedList<>(weighted, rows); }

  /** Every problem of the list: weight <= 0 (weighted lists), min > max, and whatever {@code payloadCheck} reports (null = fine). */
  public List<Problem> validate(Function<Row<P>, Problem> payloadCheck) {
    List<Problem> out = new ArrayList<>();
    for (int i = 0; i < rows.size(); i++) {
      Row<P> r = rows.get(i);
      if (weighted && r.weight() <= 0) out.add(new Problem(i, ERR_WEIGHT, ES_WEIGHT, List.of(r.weight())));
      if (r.min() > r.max()) out.add(new Problem(i, ERR_RANGE, ES_RANGE, List.of(r.min(), r.max())));
      Problem p = payloadCheck == null ? null : payloadCheck.apply(r);
      if (p != null) out.add(new Problem(i, p.key(), p.es(), p.args()));
    }
    return out;
  }

  /** Chance in percent (0-100) of a row with {@code weight} among rows whose weights add up to {@code total} (only the active ones count, as in {@link #draw}); 0 when it cannot be drawn. */
  public static double percent(long weight, long total) {
    return weight <= 0 || total <= 0 ? 0 : 100.0 * weight / total;
  }

  /** Weighted pick of an active row; rows with weight <= 0 or inactive never count, so a bad row cannot break the roll. Null when nothing can be drawn. */
  public P draw(long seed) {
    long total = 0;
    for (Row<P> r : rows) if (r.active() && r.weight() > 0) total += r.weight();
    if (total <= 0) return null;
    long roll = new SplittableRandom(seed).nextLong(total);
    for (Row<P> r : rows) {
      if (!r.active() || r.weight() <= 0) continue;
      roll -= r.weight();
      if (roll < 0) return r.payload();
    }
    return null;
  }
}
