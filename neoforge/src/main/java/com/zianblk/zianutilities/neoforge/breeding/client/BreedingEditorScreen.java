package com.zianblk.zianutilities.neoforge.breeding.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.breeding.BreedingConfig;
import com.zianblk.zianutilities.neoforge.breeding.BreedingEditorChecks;
import com.zianblk.zianutilities.neoforge.breeding.BreedingEditorNetwork;
import com.zianblk.zianutilities.neoforge.client.ResponsiveScreen;
import com.zianblk.zianutilities.neoforge.client.ZianTheme;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * The breeding editor for OPs. The screen edits a draft of the document (the fields of zianutilities-breeding.json; the times in hours, the alpha chance in percent, the
 * coins as rows) and sends the whole document when the OP presses Save; every rule is checked again on the server (the red marks here come from the same pure checks).
 * Tabs: General and Coins. Layout: 520x352 canvas, 6 px side margin, every button 18 px high, same height of every row, the lists scroll.
 */
public final class BreedingEditorScreen extends ResponsiveScreen {
  private static final int VIEW_W = 520, VIEW_H = 352, MARGIN = 6, BTN_H = 18, GAP = 4, ROW_H = 22, ROW_STEP = 24, NOTICE_H = 26, LABEL_W = 206;
  private static final int RED = 0xFFFF6B6B, GREEN = 0xFF88D5AD;
  private static final boolean DEBUG_LAYOUT = Boolean.getBoolean("zian.gui.debugLayout");
  private static final int GENERAL_ROWS = 9;

  private BreedingEditorNetwork.State state;
  private JsonObject draft;
  private int tab, scroll;
  private boolean closeArmed, dragging, noticeLive = true, noticeCut;
  private String localNotice, badPath = "", noticeFull = "";
  private List<BreedingEditorChecks.Issue> issues = List.of();

  /** {@code suffix}: text after the control (units), asked on every frame because it follows what is typed. */
  private record Row(String label, String help, String path, IntConsumer build, int boxW, Supplier<String> suffix) {}

  private BreedingEditorScreen(BreedingEditorNetwork.State state) {
    super(Component.translatableWithFallback("zianutilities.breeding.editor.title", "Editor de crianza"));
    this.state = state;
    resetDraft();
  }

  public static void receive(BreedingEditorNetwork.State state) {
    Minecraft mc = Minecraft.getInstance();
    mc.execute(() -> {
      if (mc.screen instanceof BreedingEditorScreen old && old.state.session().equals(state.session())) {
        old.state = state;
        old.localNotice = null;
        old.closeArmed = false;
        old.noticeLive = true;
        old.badPath = state.ok() ? "" : state.noticePath();
        if (state.ok() || state.notice().contains("file_changed")) old.resetDraft();
        old.rebuildWidgets();
      } else mc.setScreen(new BreedingEditorScreen(state));
    });
  }

  private void resetDraft() {
    draft = parse(state.doc());
    scroll = 0;
    refreshIssues();
  }

  private static JsonObject parse(String text) {
    try {
      return text.isEmpty() ? new JsonObject() : JsonParser.parseString(text).getAsJsonObject();
    } catch (RuntimeException broken) {
      return new JsonObject();
    }
  }

  private boolean problemOpen() { return !state.problem().isEmpty(); }

  private void refreshIssues() { issues = state.doc().isEmpty() ? List.of() : BreedingEditorChecks.check(draft); }

  private boolean dirty() { return !draft.equals(parse(state.doc())); }

  private JsonArray coins() { return draft.getAsJsonArray("currencies"); }

  // ---------------------------------------------------------------- geometry

  private int cw() { return VIEW_W - 2 * MARGIN; }

  private int left() { return (width - cw()) / 2; }

  private int oy() { return Math.max(0, (height - VIEW_H) / 2); }

  private int headY() { return oy() + MARGIN; }

  private int noticeY() { return headY() + BTN_H + GAP; }

  private int tabY() { return noticeY() + NOTICE_H + GAP; }

  private int listTop() { return tabY() + BTN_H + GAP; }

  private int footY() { return oy() + VIEW_H - MARGIN - BTN_H; }

  private int listBottom() { return footY() - GAP - 2; }

  private int visibleRows() { return Math.max(1, (listBottom() - listTop() + GAP) / ROW_STEP); }

  private int controlX() { return left() + LABEL_W; }

  private int itemCount() { return problemOpen() ? 0 : tab == 0 ? GENERAL_ROWS : Math.max(1, coins().size()); }

  // ---------------------------------------------------------------- the rows

  private static String show(JsonElement e) { return e == null || e.isJsonNull() ? "" : e.isJsonPrimitive() ? e.getAsString() : e.toString(); }

  private static void put(JsonObject o, String key, String text) {
    String t = text.trim().replace(',', '.');
    try {
      o.addProperty(key, Long.parseLong(t));
    } catch (NumberFormatException notWhole) {
      try {
        double d = Double.parseDouble(t);
        if (Double.isNaN(d) || Double.isInfinite(d)) throw new NumberFormatException();
        o.addProperty(key, d);
      } catch (NumberFormatException notANumber) {
        o.addProperty(key, text);
      }
    }
  }

  private void changed() {
    closeArmed = false;
    localNotice = null;
    noticeLive = false;
    badPath = "";
    refreshIssues();
  }

  private EditBox box(int x, int y, int w, int max, String value, String hint, Consumer<String> responder) {
    EditBox b = new EditBox(font, x, y, w, BTN_H, Component.literal(""));
    b.setMaxLength(max);
    b.setValue(value);
    if (hint != null) b.setHint(Component.literal(hint).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    b.setResponder(v -> {
      responder.accept(v);
      changed();
    });
    addRenderableWidget(b);
    return b;
  }

  private Row boolRow(String field, String label, String help) {
    boolean on = draft.has(field) && draft.get(field).isJsonPrimitive() && draft.get(field).getAsJsonPrimitive().isBoolean() && draft.get(field).getAsBoolean();
    return new Row(label, help, field, y -> addRenderableWidget(new Btn(controlX(), y + (ROW_H - BTN_H) / 2, 110, on ? Tr.s("zianutilities.breeding.editor.yes", "Sí") : Tr.s("zianutilities.breeding.editor.no", "No"), on, () -> true, () -> {
      draft.addProperty(field, !on);
      changed();
      rebuildWidgets();
    }, List.of(Component.literal(help)))), 0, () -> "");
  }

  /** Thousands separated the way the game language writes them (dot in Spanish, comma otherwise). */
  private static String num(long n) {
    String s = String.format(Locale.ROOT, "%,d", n);
    String lang = Minecraft.getInstance().options.languageCode;
    return lang != null && lang.toLowerCase(Locale.ROOT).startsWith("es") ? s.replace(',', '.') : s;
  }

  private static String minutesText(JsonElement e) { return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? BreedingEditorChecks.showHours(e.getAsLong()) : show(e); }

  private Row hoursRow(String field, String label, String help) {
    Supplier<String> suffix = () -> {
      JsonElement e = draft.get(field);
      String hours = Tr.s("zianutilities.breeding.editor.unit_hours", "horas");
      return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? hours + Tr.s("zianutilities.breeding.editor.minutes_equal", " (= %s min)", num(e.getAsLong())) : hours;
    };
    return new Row(label, help, field, y -> box(controlX(), y + (ROW_H - BTN_H) / 2, 70, 12, minutesText(draft.get(field)), null, v -> {
      Long m = BreedingEditorChecks.hoursToMinutes(v);
      if (m != null) draft.addProperty(field, m);
      else draft.addProperty(field, v);
    }), 70, suffix);
  }

  private Row intRow(String field, String label, String help) {
    return new Row(label, help, field, y -> box(controlX(), y + (ROW_H - BTN_H) / 2, 56, 3, show(draft.get(field)), null, v -> put(draft, field, v)), 56, () -> "");
  }

  private Row percentRow(String field, String label, String help) {
    JsonElement e = draft.get(field);
    String shown = e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? BreedingEditorChecks.showPercent(e.getAsDouble()) : show(e);
    return new Row(label, help, field, y -> box(controlX(), y + (ROW_H - BTN_H) / 2, 70, 8, shown, null, v -> {
      Double f = BreedingEditorChecks.percentToFraction(v);
      if (f != null) draft.addProperty(field, f);
      else draft.addProperty(field, v);
    }), 70, () -> "%");
  }

  private List<Row> generalRows() {
    List<Row> out = new ArrayList<>();
    out.add(boolRow("enabled", Tr.s("zianutilities.breeding.editor.f.enabled", "Crianza activada"),
        Tr.s("zianutilities.breeding.editor.help.enabled", "Activa o desactiva la crianza en todo el servidor. Apagada, los jugadores no pueden empezar ni recoger crianzas y las que están en curso esperan (no se pierden). Ej.: Sí")));
    out.add(boolRow("respectGenerationRestrictions", Tr.s("zianutilities.breeding.editor.f.respectGenerationRestrictions", "Respetar generaciones activas"),
        Tr.s("zianutilities.breeding.editor.help.respectGenerationRestrictions", "Si está en Sí, no nacen crías de generaciones cerradas con el control de generaciones. En No, la crianza ignora ese control. Ej.: No")));
    out.add(hoursRow("baseMinutes", Tr.s("zianutilities.breeding.editor.f.baseMinutes", "Tiempo base de crianza"),
        Tr.s("zianutilities.breeding.editor.help.baseMinutes", "Horas que tarda una crianza sin acelerar; admite decimales. Las crianzas ya empezadas conservan el tiempo con el que empezaron. Ej.: 12 = medio día, 1,5 = hora y media")));
    out.add(hoursRow("minimumMinutes", Tr.s("zianutilities.breeding.editor.f.minimumMinutes", "Tiempo mínimo con aceleración"),
        Tr.s("zianutilities.breeding.editor.help.minimumMinutes", "Horas que siempre hay que esperar aunque se acelere con monedas. Mínimo 2 horas y no puede pasar del tiempo base. Ej.: 2")));
    out.add(intRow("defaultSlots", Tr.s("zianutilities.breeding.editor.f.defaultSlots", "Ranuras normales"),
        Tr.s("zianutilities.breeding.editor.help.defaultSlots", "Crianzas a la vez que puede tener un jugador normal (de 1 a 8). Ej.: 1")));
    out.add(intRow("vipSlots", Tr.s("zianutilities.breeding.editor.f.vipSlots", "Ranuras VIP"),
        Tr.s("zianutilities.breeding.editor.help.vipSlots", "Crianzas a la vez para quien tenga el permiso de ranuras VIP; entre las normales y las máximas. Ej.: 2")));
    out.add(intRow("maxSlots", Tr.s("zianutilities.breeding.editor.f.maxSlots", "Ranuras máximas"),
        Tr.s("zianutilities.breeding.editor.help.maxSlots", "Tope absoluto de ranuras, aunque un permiso dé más (máximo 8). Ej.: 8")));
    out.add(percentRow("alphaChance", Tr.s("zianutilities.breeding.editor.f.alphaChance", "Probabilidad de alfa"),
        Tr.s("zianutilities.breeding.editor.help.alphaChance", "Probabilidad, de 0 a 100 %%, de que una cría salga alfa. Ej.: 5 = una de cada 20")));
    out.add(new Row(Tr.s("zianutilities.breeding.editor.f.balanceRevision", "Revisión del equilibrio"),
        Tr.s("zianutilities.breeding.editor.help.balanceRevision", "Número interno del equilibrio. El servidor lo usa para saber si debe actualizar valores de fábrica antiguos; no se edita aquí para no romper esa migración."),
        "balanceRevision", y -> {}, 0, () -> ""));
    return out;
  }

  // ---------------------------------------------------------------- coins

  private static String niceName(String id) {
    ResourceLocation rl = ResourceLocation.tryParse(id);
    if (rl != null) {
      var item = BuiltInRegistries.ITEM.getOptional(rl);
      if (item.isPresent()) return item.get().getDefaultInstance().getHoverName().getString();
    }
    String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
    return path.isEmpty() ? id : Character.toUpperCase(path.charAt(0)) + path.substring(1).replace('_', ' ');
  }

  private static ItemStack iconOf(String id) {
    ResourceLocation rl = ResourceLocation.tryParse(id);
    return rl == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(rl).map(i -> i.getDefaultInstance()).orElse(ItemStack.EMPTY);
  }

  private String coinId(int i) { return show(coins().get(i).getAsJsonObject().get("id")).trim(); }

  private List<String> knownSorted() {
    List<String> known = new ArrayList<>(state.currencies());
    java.util.Collections.sort(known);
    return known;
  }

  /** The known coins one after another with a click (skipping those another row already uses). */
  private void nextCoin(int i) {
    List<String> known = knownSorted();
    Set<String> used = new HashSet<>();
    for (int k = 0; k < coins().size(); k++) if (k != i) used.add(coinId(k));
    int at = known.indexOf(coinId(i));
    for (int step = 1; step <= known.size(); step++) {
      String candidate = known.get((at + step + known.size()) % known.size());
      if (!used.contains(candidate)) {
        coins().get(i).getAsJsonObject().addProperty("id", candidate);
        break;
      }
    }
    changed();
    rebuildWidgets();
  }

  private void addCoin() {
    Set<String> used = new HashSet<>();
    for (int k = 0; k < coins().size(); k++) used.add(coinId(k));
    JsonObject row = new JsonObject();
    row.addProperty("id", knownSorted().stream().filter(c -> !used.contains(c)).findFirst().orElse(""));
    row.addProperty("minutes", 10);
    coins().add(row);
    scroll = Math.max(0, coins().size() - visibleRows());
    changed();
    rebuildWidgets();
  }

  private void coinWidgets(int i, int y) {
    int px = left(), pw = cw(), by = y + (ROW_H - BTN_H) / 2;
    JsonObject row = coins().get(i).getAsJsonObject();
    String id = coinId(i);
    if (!state.currencies().isEmpty()) {
      addRenderableWidget(new Btn(px + 24, by, 210, id.isEmpty() ? Tr.s("zianutilities.breeding.editor.pick_coin", "Elige una moneda") : niceName(id), false, () -> true, () -> nextCoin(i),
          List.of(Component.literal(Tr.s("zianutilities.breeding.editor.help.coin", "Moneda de AveCoins que sirve para acelerar la crianza. Clic para pasar a la siguiente; el id técnico sale aquí abajo")),
              Component.literal(id.isEmpty() ? "-" : id).withStyle(net.minecraft.ChatFormatting.GRAY))));
    } else {
      box(px + 24, by, 210, 100, id, "avecoins:goldcoin", v -> row.addProperty("id", v.trim()));
    }
    box(px + 240, by, 60, 6, show(row.get("minutes")), null, v -> put(row, "minutes", v));
    addRenderableWidget(new Btn(px + pw - MARGIN - 22, by, 22, "×", false, () -> true, () -> {
      coins().remove(i);
      changed();
      rebuildWidgets();
    }, List.of(Component.literal(Tr.s("zianutilities.breeding.editor.remove_coin_tip", "Quita esta moneda: los jugadores dejarán de poder acelerar con ella")))));
  }

  // ---------------------------------------------------------------- widgets

  @Override
  protected void init() {
    fitViewport(VIEW_W, VIEW_H);
    int x = left(), w = cw(), hy = headY();
    int rx = x + w - 64;
    addRenderableWidget(new Btn(rx, hy, 64, Tr.s("ui.zianutilities.4b0816bbd5e9", "Cerrar"), false, () -> true, this::onClose,
        List.of(Component.literal(Tr.s("zianutilities.breeding.editor.close_tip", "Cierra el editor. Si hay cambios sin guardar, pide pulsar Cerrar otra vez para descartarlos")))));
    rx -= GAP + 80;
    addRenderableWidget(new Btn(rx, hy, 80, Tr.s("zianutilities.breeding.editor.save", "Guardar"), true, () -> !problemOpen() && dirty() && issues.isEmpty(), this::save,
        List.of(Component.literal(!issues.isEmpty() ? Tr.s("zianutilities.breeding.editor.save_blocked", "Corrige lo marcado en rojo para poder guardar") : Tr.s("zianutilities.breeding.editor.save_tip", "Comprueba todo en el servidor, guarda con copia de seguridad y lo aplica sin reiniciar")))));
    rx -= GAP + 76;
    addRenderableWidget(new Btn(rx, hy, 76, Tr.s("zianutilities.breeding.editor.undo", "Deshacer"), false, () -> !problemOpen(), () -> BreedingEditorNetwork.send(state.session(), BreedingEditorNetwork.UNDO, ""),
        List.of(Component.literal(Tr.s("zianutilities.breeding.editor.undo_tip", "Vuelve al archivo anterior al último guardado y lo aplica sin reiniciar")))));
    String[] names = {Tr.s("zianutilities.breeding.editor.tab_general", "General"), Tr.s("zianutilities.breeding.editor.tab_coins", "Monedas")};
    int tx = x;
    for (int i = 0; i < names.length; i++) {
      int t = i;
      int tw = font.width(names[i]) + 2 * MARGIN + 4;
      addRenderableWidget(new Btn(tx, tabY(), tw, names[i], tab == i, () -> true, () -> {
        tab = t;
        scroll = 0;
        localNotice = null;
        rebuildWidgets();
      }, null));
      tx += tw + GAP;
    }
    if (problemOpen()) return;
    addRenderableWidget(new Btn(x, footY(), 170, Tr.s("zianutilities.breeding.editor.defaults", "Valores por defecto"), false, () -> true, () -> {
      draft = BreedingEditorChecks.docOf(new BreedingConfig());
      draft.add("balanceRevision", parse(state.doc()).get("balanceRevision"));
      changed();
      scroll = 0;
      rebuildWidgets();
    }, List.of(Component.literal(Tr.s("zianutilities.breeding.editor.defaults_tip", "Pone en pantalla los valores de fábrica de todo el editor. No se guarda hasta que pulses Guardar")))));
    if (tab == 1) addRenderableWidget(new Btn(x + 170 + GAP, footY(), 130, Tr.s("zianutilities.breeding.editor.add_coin", "+ Moneda"), true, () -> coins().size() < BreedingEditorChecks.MAX_COINS, this::addCoin,
        List.of(Component.literal(Tr.s("zianutilities.breeding.editor.add_coin_tip", "Añade una moneda con la que los jugadores podrán acelerar una crianza")))));
    scroll = Math.max(0, Math.min(Math.max(0, itemCount() - visibleRows()), scroll));
    if (tab == 0) {
      List<Row> rows = generalRows();
      for (int i = scroll; i < rows.size() && i < scroll + visibleRows(); i++) rows.get(i).build().accept(listTop() + (i - scroll) * ROW_STEP);
    } else for (int i = scroll; i < coins().size() && i < scroll + visibleRows(); i++) coinWidgets(i, listTop() + (i - scroll) * ROW_STEP);
  }

  private void save() {
    String text = draft.toString();
    if (text.length() > BreedingEditorNetwork.MAX_SEND_CHARS) {
      localNotice = Tr.s("zianutilities.breeding.editor.too_big", "El documento es demasiado grande para enviarlo: quita monedas");
      return;
    }
    BreedingEditorNetwork.send(state.session(), BreedingEditorNetwork.SAVE, text);
  }

  private void scrollBy(int dir) {
    scroll = Math.max(0, Math.min(Math.max(0, itemCount() - visibleRows()), scroll + dir * 2));
    rebuildWidgets();
  }

  // ---------------------------------------------------------------- input

  private int barX() { return left() + cw() + 2; }

  private boolean scrollable() { return itemCount() > visibleRows(); }

  private int[] thumb() {
    int top = listTop(), track = listBottom() - top, total = itemCount(), vis = visibleRows();
    int len = Math.max(14, track * vis / total);
    int at = top + (track - len) * scroll / Math.max(1, total - vis);
    return new int[] {at, len};
  }

  private void scrollToBar(double y) {
    int top = listTop(), track = listBottom() - top, total = itemCount(), vis = visibleRows(), len = thumb()[1];
    double frac = Math.max(0, Math.min(1, (y - top - len / 2.0) / Math.max(1, track - len)));
    int next = (int) Math.round(frac * (total - vis));
    if (next != scroll) {
      scroll = next;
      rebuildWidgets();
    }
  }

  @Override
  protected boolean canvasMouseClicked(double x, double y, int button) {
    if (button == 0 && scrollable() && x >= barX() - 2 && x <= barX() + 5 && y >= listTop() && y <= listBottom()) {
      dragging = true;
      scrollToBar(y);
      return true;
    }
    return super.canvasMouseClicked(x, y, button);
  }

  @Override
  protected boolean canvasMouseDragged(double x, double y, int button, double dx, double dy) {
    if (dragging) {
      scrollToBar(y);
      return true;
    }
    return super.canvasMouseDragged(x, y, button, dx, dy);
  }

  @Override
  protected boolean canvasMouseReleased(double x, double y, int button) {
    dragging = false;
    return super.canvasMouseReleased(x, y, button);
  }

  @Override
  protected boolean canvasMouseScrolled(double x, double y, double dx, double dy) {
    scrollBy(dy < 0 ? 1 : -1);
    return true;
  }

  /** With unsaved changes the first press only warns; pressing Cerrar (or Esc) again drops them. */
  @Override
  public void onClose() {
    if (!problemOpen() && dirty() && !closeArmed) {
      closeArmed = true;
      noticeLive = false;
      localNotice = Tr.s("zianutilities.breeding.editor.close_confirm", "Hay cambios sin guardar. Pulsa Cerrar otra vez para descartarlos, o Guardar para conservarlos");
      return;
    }
    super.onClose();
  }

  @Override
  public void removed() { BreedingEditorNetwork.send(state.session(), BreedingEditorNetwork.CLOSE, ""); }

  @Override
  public boolean isPauseScreen() { return false; }

  // ---------------------------------------------------------------- layout debug

  private record TextRect(String text, int x, int y, int w, int h, int[] box) {}

  private final List<TextRect> rects = new ArrayList<>();
  private List<Component> tip = List.of();
  private int[] tipBox;
  private final Set<String> reported = new HashSet<>();

  private void str(GuiGraphics g, String text, int x, int y, int color, int[] box) {
    g.drawString(font, text, x, y, color);
    if (DEBUG_LAYOUT && !text.isBlank()) rects.add(new TextRect(text, x, y, font.width(text), 8, box));
  }

  private String ellipsize(String text, int w) {
    if (font.width(text) <= w) return text;
    return font.plainSubstrByWidth(text, Math.max(1, w - font.width("…"))) + "…";
  }

  /** Texts must not overlap, leave their box, or come within 2 px of its edge (accents rise 2 px). */
  private void checkLayout() {
    if (!DEBUG_LAYOUT) return;
    for (int i = 0; i < rects.size(); i++) {
      TextRect a = rects.get(i);
      int[] box = a.box() == null ? new int[] {0, 0, width, height} : a.box();
      if (a.x() < box[0] || a.y() < box[1] || a.x() + a.w() > box[2] || a.y() + a.h() > box[3]) report("fuera de su caja", a, null);
      else if (a.x() - box[0] < 2 || a.y() - 2 - box[1] < 2 || box[2] - (a.x() + a.w()) < 2 || box[3] - (a.y() + a.h()) < 2) report("a menos de 2 px del borde", a, null);
      for (int j = i + 1; j < rects.size(); j++) {
        TextRect b = rects.get(j);
        if (a.x() < b.x() + b.w() && b.x() < a.x() + a.w() && a.y() < b.y() + b.h() && b.y() < a.y() + a.h()) report("solapado", a, b);
      }
    }
    rects.clear();
  }

  private void report(String why, TextRect a, TextRect b) {
    String key = why + "|" + a.text() + "|" + (b == null ? "" : b.text());
    if (reported.add(key)) org.slf4j.LoggerFactory.getLogger("ZianUtilities/BreedingEditorScreen").error("ZIAN-LAYOUT-OVERLAP {} '{}' [{},{} {}x{}]{}", why, a.text(), a.x(), a.y(), a.w(), a.h(),
        b == null ? "" : " con '" + b.text() + "' [" + b.x() + "," + b.y() + " " + b.w() + "x" + b.h() + "]");
  }

  // ---------------------------------------------------------------- drawing

  @Override
  public void renderBackground(GuiGraphics g, int mx, int my, float partial) {}

  private boolean bad(String path) {
    for (BreedingEditorChecks.Issue i : issues) if (i.path().equals(path)) return true;
    return path.equals(badPath);
  }

  private String firstIssue() {
    var i = issues.get(0);
    return Tr.decS(Tr.enc(i.key(), i.es(), i.args().toArray()));
  }

  @Override
  protected void renderCanvas(GuiGraphics g, int mx, int my, float partial) {
    g.fill(0, 0, width, height, ZianTheme.PANEL);
    int x = left(), w = cw(), hy = headY();
    int room = w - 64 - 80 - 76 - 3 * GAP;
    str(g, ellipsize(Tr.s("zianutilities.breeding.editor.title", "Editor de crianza"), room - 6), x + 2, hy + (BTN_H - 8) / 2, ZianTheme.GOLD, new int[] {x, hy, x + room, hy + BTN_H});
    drawNotice(g, x, w);
    tip = List.of();
    tipBox = null;
    int px = left(), pw = cw();
    if (problemOpen()) {
      str(g, ellipsize(Tr.decS(state.problem()), pw - 12), px + 6, listTop() + 6, RED, new int[] {px, listTop(), px + pw, listTop() + ROW_H});
    } else if (tab == 0) {
      List<Row> rows = generalRows();
      for (int i = scroll; i < rows.size() && i < scroll + visibleRows(); i++) drawRow(g, px, pw, listTop() + (i - scroll) * ROW_STEP, rows.get(i), mx, my);
    } else {
      if (coins().isEmpty())
        str(g, ellipsize(Tr.s("zianutilities.breeding.editor.empty_coins", "Sin monedas: nadie podrá acelerar una crianza. Añade una con «+ Moneda»"), pw - 12), px + 6, listTop() + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, listTop(), px + pw, listTop() + ROW_H});
      for (int i = scroll; i < coins().size() && i < scroll + visibleRows(); i++) drawCoinRow(g, px, pw, listTop() + (i - scroll) * ROW_STEP, i, mx, my);
    }
    super.renderCanvas(g, mx, my, partial);
    if (scrollable()) {
      int[] th = thumb();
      g.fill(barX(), listTop(), barX() + 3, listBottom(), ZianTheme.BUTTON);
      g.fill(barX(), th[0], barX() + 3, th[0] + th[1], dragging ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
    }
    if (tip.isEmpty() && noticeCut && my >= noticeY() && my < noticeY() + NOTICE_H && mx >= left() && mx < left() + cw()) {
      tip = List.of(Component.literal(noticeFull));
      tipBox = new int[] {left(), noticeY(), cw(), NOTICE_H};
    }
    if (!tip.isEmpty()) {
      if (tipBox == null) queueTooltip(tip);
      else queueTooltip(tip, tipBox[0], tipBox[1], tipBox[2], tipBox[3]);
    }
    checkLayout();
  }

  private void drawRow(GuiGraphics g, int px, int pw, int ry, Row r, int mx, int my) {
    boolean bad = bad(r.path());
    boolean info = r.path().equals("balanceRevision");
    g.fill(px, ry, px + pw, ry + ROW_H, ZianTheme.BUTTON_GOLD);
    g.renderOutline(px, ry, pw, ROW_H, bad ? RED : ZianTheme.GOLD_DARK);
    str(g, ellipsize(r.label(), LABEL_W - 12), px + 6, ry + (ROW_H - 8) / 2, bad ? RED : ZianTheme.TEXT, new int[] {px, ry, px + LABEL_W - 4, ry + ROW_H});
    int cx = px + LABEL_W;
    if (info) str(g, show(draft.get("balanceRevision")), cx + 6, ry + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {cx, ry, cx + 110, ry + ROW_H});
    String suffix = r.suffix().get();
    if (!suffix.isEmpty()) {
      int sx = cx + r.boxW() + 8;
      str(g, ellipsize(suffix, px + pw - sx - 6), sx, ry + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {sx - 2, ry, px + pw, ry + ROW_H});
    }
    boolean overLabel = mx >= px && mx < px + LABEL_W - 4 && my >= ry && my < ry + ROW_H;
    if (overLabel || (info && mx >= px && mx < px + pw && my >= ry && my < ry + ROW_H)) {
      tipBox = new int[] {px, ry, pw, ROW_H};
      tip = java.util.Arrays.stream(r.help().split("\n")).map(Component::literal).map(c -> (Component) c).toList();
    }
  }

  private void drawCoinRow(GuiGraphics g, int px, int pw, int ry, int i, int mx, int my) {
    boolean bad = bad("currency." + i);
    g.fill(px, ry, px + pw, ry + ROW_H, ZianTheme.BUTTON_GOLD);
    g.renderOutline(px, ry, pw, ROW_H, bad ? RED : ZianTheme.GOLD_DARK);
    ItemStack icon = iconOf(coinId(i));
    if (!icon.isEmpty()) g.renderItem(icon, px + 4, ry + (ROW_H - 16) / 2);
    int sx = px + 306, end = px + pw - MARGIN - 22 - GAP;
    str(g, ellipsize(Tr.s("zianutilities.breeding.editor.per_unit", "min por unidad"), end - sx - 4), sx, ry + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {sx - 2, ry, end, ry + ROW_H});
    if (mx >= sx - 4 && mx < end && my >= ry && my < ry + ROW_H) {
      tipBox = new int[] {sx - 4, ry, end - sx + 4, ROW_H};
      tip = List.of(Component.literal(Tr.s("zianutilities.breeding.editor.help.coin_minutes", "Minutos que quita cada unidad gastada de esta moneda (de 1 a 525.600). El tiempo mínimo siempre se respeta. Ej.: 10")));
    }
  }

  private void drawNotice(GuiGraphics g, int x, int w) {
    int y = noticeY();
    String text;
    int color;
    if (localNotice != null) {
      text = localNotice;
      color = RED;
    } else if (noticeLive && !state.notice().isEmpty()) {
      text = Tr.decS(state.notice());
      color = state.ok() ? GREEN : RED;
    } else if (problemOpen()) {
      text = Tr.decS(state.problem());
      color = RED;
    } else if (!issues.isEmpty()) {
      text = Tr.s("zianutilities.breeding.editor.invalid", "Corrige para guardar (%s): %s", issues.size(), firstIssue());
      color = RED;
    } else if (dirty()) {
      text = Tr.s("zianutilities.breeding.editor.dirty", "Hay cambios sin guardar");
      color = ZianTheme.GOLD_TEXT;
    } else {
      text = Tr.s("zianutilities.breeding.editor.hint", "Lo que cambies vale desde que guardes, sin reiniciar el servidor. Las crianzas en curso conservan sus tiempos");
      color = ZianTheme.TEXT_MUTED;
    }
    g.fill(x, y, x + w, y + NOTICE_H, ZianTheme.BUTTON);
    g.renderOutline(x, y, w, NOTICE_H, ZianTheme.GOLD_DARK);
    noticeFull = text;
    /* Up to two lines; what does not fit is cut with an ellipsis and read whole in the tooltip. */
    var lines = font.getSplitter().splitLines(text, w - 12, net.minecraft.network.chat.Style.EMPTY);
    String first = lines.isEmpty() ? "" : lines.get(0).getString();
    String second = lines.size() < 2 ? "" : ellipsize(text.substring(Math.min(text.length(), first.length())).trim(), w - 12);
    noticeCut = lines.size() > 2;
    int top = second.isEmpty() ? (NOTICE_H - 8) / 2 : 4;
    int[] box = {x, y, x + w, y + NOTICE_H};
    str(g, first, x + 6, y + top, color, box);
    if (!second.isEmpty()) str(g, second, x + 6, y + top + 9, color, box);
  }

  /** Same look as the pass and raids editor button; {@code enabled} is asked on every frame (the draft changes while typing). Its label is checked by the layout debug too. */
  private final class Btn extends AbstractButton {
    private final Runnable action;
    private final boolean gold;
    private final BooleanSupplier enabled;
    private final List<Component> tip;

    Btn(int x, int y, int w, String label, boolean gold, BooleanSupplier enabled, Runnable action, List<Component> tip) {
      super(x, y, w, BTN_H, Component.literal(label));
      this.gold = gold;
      this.enabled = enabled;
      this.action = action;
      this.tip = tip;
      this.active = enabled.getAsBoolean();
    }

    @Override
    public void onPress() { action.run(); }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }

    @Override
    protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
      active = enabled.getAsBoolean();
      boolean hot = isHovered && active;
      g.fill(getX(), getY(), getX() + width, getY() + height, !active ? ZianTheme.PANEL : gold ? (hot ? ZianTheme.BUTTON_GOLD_HOVER : ZianTheme.BUTTON_GOLD) : (hot ? ZianTheme.BUTTON_HOVER : ZianTheme.BUTTON));
      g.renderOutline(getX(), getY(), width, height, !active ? ZianTheme.BUTTON_DISABLED : gold || hot ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
      String label = ellipsize(getMessage().getString(), width - 12);
      int tx = getX() + (width - font.width(label)) / 2, ty = getY() + (height - 8) / 2;
      g.drawString(font, label, tx, ty, active ? ZianTheme.TEXT : ZianTheme.TEXT_DISABLED);
      if (DEBUG_LAYOUT) rects.add(new TextRect(label, tx, ty, font.width(label), 8, new int[] {getX(), getY(), getX() + width, getY() + height}));
      if (isHovered && tip != null) queueTooltip(tip, getX(), getY(), width, height);
    }
  }
}
