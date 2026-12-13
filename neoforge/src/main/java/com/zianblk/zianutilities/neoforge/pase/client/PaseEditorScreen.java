package com.zianblk.zianutilities.neoforge.pase.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.MissionNames;
import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.RewardChecks;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.client.ResponsiveScreen;
import com.zianblk.zianutilities.neoforge.client.ZianTheme;
import com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork;
import com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork.LevelView;
import com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork.RowView;
import com.zianblk.zianutilities.neoforge.pase.RewardStacks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The rewards editor for OPs. It only draws the draft the server sent and sends small actions (add, remove, move, weight, quantity,
 * save, undo); every rule and every check is on the server. Rows show the real item with its tooltip; a row whose item does not exist
 * any more is marked as not valid. Layout: 520x352 canvas, 6 px side margin, every button 18 px high, lists scroll.
 */
public final class PaseEditorScreen extends ResponsiveScreen {
  private static final int VIEW_W = 520, VIEW_H = 352, MARGIN = 6, BTN_H = 18, GAP = 4, ROW_H = 22, ROW_STEP = 24, SIDE_W = 96, LEVEL_STEP = 22, VISIBLE_LEVELS = 7, BAR_GAP = 6, NUM_W = 60, ACTIVE_W = 60;
  private static final int RED = 0xFFFF6B6B, GREEN = 0xFF88D5AD;
  private static final boolean DEBUG_LAYOUT = Boolean.getBoolean("zian.gui.debugLayout");
  /** Test benches only: lets the command button be pressed without OP 4, to check that the server refuses it. */
  private static final boolean FORCE_COMMAND = Boolean.getBoolean("zian.editor.forceCommandButton");

  private enum Mode { NONE, ITEM, COIN, COMMAND, MADD, MEDIT, POKEMON, ALLOWED }

  private PaseEditorNetwork.State state;
  private int tab, level = 1, levelScroll, rowScroll, resultScroll;
  private Mode mode = Mode.NONE;
  private String query = "", command = "", localNotice;
  private EditBox box, gotoBox, numBox;
  /** The row whose number is being typed (-1 = none) and whether it is the weight (else the quantity). */
  private int editRow = -1;
  private boolean editWeight;
  /** The number being typed on a mission row or a setting: the field (weight, target, xp) or the setting name; empty for the rewards. */
  private String mField = "";
  /** The mission form (add or edit): what was typed and the row being edited. */
  private String fId = "", fFilter = "", fName = "", fTarget = "10", fXp = "300", fWeight = "10";
  private int fType, fDim, fIndex = -1;
  /** True from pressing Add or Apply until the server answers: an accepted mission closes the form, a refused one keeps it open with the reason. */
  private boolean submitting;
  private EditBox idBox, filterBox, nameBox, targetBox, xpBox, weightBox;
  /** The Pokémon form: random or one species, the filters and the numbers typed. */
  private boolean pkRandom = true, pkShiny, pkAlpha;
  private int pkLegend;
  private String pkSpecies = "", pkLevel = "30", pkIvMin = "0", pkIvMax = "31", pkPerfect = "0";
  private EditBox pkSpeciesBox;
  private List<String> speciesIds;
  /** The random prize being built (null = none): its options as reward JSON and their weights. The add buttons feed it instead of the level. */
  private List<JsonObject> rd;
  private List<Integer> rdWeights;
  private final List<AbstractButton> results = new ArrayList<>();
  private List<ResourceLocation> matches = List.of();

  private PaseEditorScreen(PaseEditorNetwork.State state) {
    super(Component.translatableWithFallback("zianutilities.pase.editor.title", "Editor de premios"));
    this.state = state;
    level = state.levels().isEmpty() ? 1 : state.levels().get(0).level();
    if (!state.active()) tab = 5;
  }

  public static void receive(PaseEditorNetwork.State state) {
    Minecraft mc = Minecraft.getInstance();
    mc.execute(() -> {
      if (mc.screen instanceof PaseEditorScreen old && old.state.session().equals(state.session())) {
        old.state = state;
        old.localNotice = null;
        if (state.ok() && state.notice().contains("cmdlist.added")) old.allowedAdd = "";
        if (old.editRow >= old.listSize()) old.editRow = -1;
        if (old.submitting) {
          old.submitting = false;
          if (state.ok()) {
            old.mode = Mode.NONE;
            old.rd = null;
          }
        }
        old.rebuildWidgets();
      } else mc.setScreen(new PaseEditorScreen(state));
    });
  }

  // ---------------------------------------------------------------- geometry

  private int cw() { return VIEW_W - 2 * MARGIN; }

  private int left() { return (width - cw()) / 2; }

  private int oy() { return Math.max(0, (height - VIEW_H) / 2); }

  private int headY() { return oy() + MARGIN; }

  private int noticeY() { return headY() + BTN_H + GAP; }

  private int tabY() { return noticeY() + BTN_H + GAP; }

  private int mainY() { return tabY() + BTN_H + GAP; }

  private int footY() { return oy() + VIEW_H - MARGIN - BTN_H; }

  /** The first row of the add buttons (rewards tabs only: they have two rows). */
  private int bar1Y() { return footY() - BTN_H - BAR_GAP; }

  private int mainBottom() { return (groupM() ? footY() : bar1Y()) - GAP - 2; }

  private boolean loot() { return tab == 2; }

  /** The missions, weekly challenges and settings tabs (the rest of the screen is the rewards). */
  private boolean groupM() { return tab >= 3 && tab != 6; }

  /** The Diario del entrenador tabs: its days (6, like a free track) and its settings (7). */
  private boolean cal() { return tab >= 6; }

  /** The missions tabs (3-5): the part of the screen the missions view belongs to. */
  private boolean mtab() { return groupM() && tab != 7; }

  private boolean levels() { return tab < 2 || tab == 6; }

  private PaseEditorNetwork.MissionsView mv() { return state.missions(); }

  private List<PaseEditorNetwork.MissionRow> mrows() { return tab == 3 ? mv().daily() : tab == 4 ? mv().weekly() : List.of(); }

  /** The number of rows the current tab scrolls over. */
  private int listSize() { return tab == 5 || tab == 7 ? settingRows().size() : groupM() ? mrows().size() : rows().size(); }

  /** The right-hand panel: next to the level column for the two tracks, the full width for the loot table, the missions and the settings. */
  private int panelX() { return levels() ? left() + SIDE_W + MARGIN : left(); }

  private int panelW() { return left() + cw() - panelX(); }

  private int rowsY() { return mainY() + BTN_H + GAP; }

  private int visibleRows() { return Math.max(1, (mainBottom() - rowsY() + GAP) / ROW_STEP); }

  private int visibleResults() { return Math.max(1, (mainBottom() - (rowsY() + BTN_H + GAP) + GAP) / ROW_STEP); }

  private List<RowView> rows() {
    if (loot()) return state.loot();
    for (LevelView l : state.levels()) if (l.level() == level) return tab != 1 ? l.free() : l.premium();
    return List.of();
  }

  private int count(int n) {
    for (LevelView l : state.levels()) if (l.level() == n) return (tab != 1 ? l.free() : l.premium()).size();
    return 0;
  }

  /** Tells the server which rows are on screen, so it sends the full stacks (with every component) only for those. */
  private void focus() {
    if (groupM()) {
      /* Tells the server a missions tab is open (it only builds that part of the state then) and clears its old notice. */
      PaseEditorNetwork.send(state.session(), PaseEditorNetwork.REFRESH, tab, 0, 0, 0, "");
      return;
    }
    PaseEditorNetwork.send(state.session(), PaseEditorNetwork.REFRESH, tab, loot() ? 0 : level, rowScroll, 0, "");
  }

  /** The stack of an item row: the one the server sent, or the plain item when the server left it out. */
  private static ItemStack iconOf(RowView r) {
    if (r.kind() == PaseEditorNetwork.POKEMON) {
      /* A Cobblemon Poke Ball when the mod is there, an egg otherwise. */
      ItemStack ball = RewardIcons.pokemon();
      return ball.isEmpty() ? new ItemStack(Items.EGG) : ball;
    }
    if (r.kind() == PaseEditorNetwork.COMMAND) return RewardIcons.command();
    if (r.kind() == PaseEditorNetwork.RANDOM) return RewardIcons.random();
    if (!r.stack().isEmpty() || r.kind() != PaseEditorNetwork.ITEM) return r.stack();
    return coinStack(r.text());
  }

  private void act(byte op, int index, long value, String text) {
    PaseEditorNetwork.send(state.session(), op, tab, loot() || groupM() ? 0 : level, index, value, text);
  }

  /** The x of every control of a row, right to left: remove, down, up, then quantity (items and coins) and weight and switch (loot). {@code nameRight} is where the name must stop. */
  private record Geo(int remove, int down, int up, int qPlus, int qBox, int qMinus, int wPlus, int wBox, int wMinus, int toggle, int nameRight, boolean quantity) {}

  private Geo geo(RowView r, int px, int pw) {
    int edge = px + pw - MARGIN;
    int remove = edge - 18;
    edge = remove - GAP;
    int down = edge - 18;
    edge = down - GAP;
    int up = edge - 18;
    edge = up - GAP;
    boolean quantity = r.kind() == PaseEditorNetwork.ITEM || r.kind() == PaseEditorNetwork.COINS;
    int wPlus = 0, wBox = 0, wMinus = 0, toggle = 0;
    /* The quantity slot is always reserved, so the weight and the switch line up in every row of the loot table. */
    int qPlus = edge - 18, qBox = qPlus - GAP - NUM_W, qMinus = qBox - GAP - 18;
    edge = qMinus - GAP;
    if (loot()) {
      wPlus = edge - 18;
      wBox = wPlus - GAP - NUM_W;
      wMinus = wBox - GAP - 18;
      toggle = wMinus - GAP - ACTIVE_W;
      edge = toggle - GAP;
    }
    return new Geo(remove, down, up, qPlus, qBox, qMinus, wPlus, wBox, wMinus, toggle, edge, quantity);
  }

  // ---------------------------------------------------------------- widgets

  @Override
  protected void init() {
    fitViewport(VIEW_W, VIEW_H);
    results.clear();
    int x = left(), w = cw(), hy = headY();
    int rx = x + w - 64;
    add(new Btn(rx, hy, 64, Tr.s("ui.zianutilities.4b0816bbd5e9", "Cerrar"), false, true, this::onClose, null));
    rx -= GAP + 80;
    List<Component> saveTip = null;
    boolean dirty = mtab() ? mv().dirty() : state.dirty();
    int invalid = mtab() ? mv().invalid() : state.invalid();
    if (invalid > 0) saveTip = List.of(Component.literal(Tr.s("zianutilities.pase.editor.save_blocked", "Corrige las filas no válidas para poder guardar")));
    else if (!dirty) saveTip = List.of(Component.literal(Tr.s("zianutilities.pase.editor.save_none", "No hay cambios que guardar")));
    add(new Btn(rx, hy, 80, Tr.s("zianutilities.pase.editor.save", "Guardar"), true, dirty && invalid == 0 && (state.active() || cal()), () -> act(PaseEditorNetwork.SAVE, 0, 0, ""), saveTip));
    rx -= GAP + 76;
    add(new Btn(rx, hy, 76, Tr.s("zianutilities.pase.editor.undo", "Deshacer"), false, state.active() || cal(), () -> act(PaseEditorNetwork.UNDO, 0, 0, ""),
        List.of(Component.literal(Tr.s("zianutilities.pase.editor.undo_tip", "Vuelve al archivo anterior al último guardado")))));
    int ty = tabY(), tx = x;
    String[] tabs = {Tr.s("zianutilities.pase.editor.tab_free", "Gratis"), Tr.s("zianutilities.pase.editor.tab_premium", "Premium"), Tr.s("zianutilities.pase.editor.tab_loot", "Extra (sorteo)"),
        Tr.s("zianutilities.pase.editor.tab_missions", "Misiones"), Tr.s("zianutilities.pase.editor.tab_weekly", "Semanales"), Tr.s("zianutilities.pase.editor.tab_settings", "Ajustes"), Tr.s("zianutilities.calendar.editor.tab", "Diario")};
    for (int i = 0; i < tabs.length; i++) {
      int t = i, tw = font.width(tabs[i]) + 2 * MARGIN + 4;
      add(new Btn(tx, ty, tw, tabs[i], tab == i || (i == 6 && tab == 7), i == 6 || (state.active() ? i < 3 || !has(mv().unavailable()) : i == 5), () -> {
        tab = t;
        rd = null;
        localNotice = null;
        editRow = -1;
        mField = "";
        mode = Mode.NONE;
        rowScroll = 0;
        rebuildWidgets();
        focus();
      }, null));
      tx += tw + GAP;
    }
    gotoBox = null;
    add(new Btn(x + w - 30, ty, 30, "▼", false, true, () -> scroll(1), null));
    add(new Btn(x + w - 2 * 30 - GAP, ty, 30, "▲", false, true, () -> scroll(-1), null));
    if (levels()) levelColumn();
    if (mode == Mode.NONE) {
      if (tab == 7) calSettingButtons();
      else if (tab == 5) settingButtons();
      else if (groupM()) missionButtons();
      else if (rd != null) draftButtons();
      else rowButtons();
    } else panelButtons();
    addBar();
    if (tab == 6 && mode == Mode.NONE && rd == null) add(new Btn(panelX() + panelW() - 94, mainY(), 94, Tr.s("zianutilities.calendar.editor.settings", "Opciones"), false, true, () -> switchTab(7),
        List.of(Component.literal(Tr.s("zianutilities.calendar.editor.settings_tip", "Interruptor, ciclo de 7 o 28 días, racha, qué pasa al terminar y minutos mínimos conectado")))));
    if (tab == 7) add(new Btn(panelX() + panelW() - 94, mainY(), 94, Tr.s("zianutilities.calendar.editor.days", "Días"), false, true, () -> switchTab(6), null));
  }

  private void switchTab(int t) {
    tab = t;
    rd = null;
    localNotice = null;
    editRow = -1;
    mField = "";
    mode = Mode.NONE;
    rowScroll = 0;
    rebuildWidgets();
    focus();
  }

  private void add(AbstractButton button) { addRenderableWidget(button); }

  private void scroll(int dir) {
    if (mode == Mode.ALLOWED) {
      resultScroll = Math.max(0, Math.min(Math.max(0, state.commands().size() - visibleResults()), resultScroll + dir * 3));
      rebuildWidgets();
    } else if (mode == Mode.ITEM) {
      resultScroll = Math.max(0, Math.min(Math.max(0, matches.size() - visibleResults()), resultScroll + dir * 3));
      showResults();
    } else if (mode == Mode.NONE) {
      rowScroll = Math.max(0, Math.min(Math.max(0, listSize() - visibleRows()), rowScroll + dir * 3));
      rebuildWidgets();
      focus();
    }
  }

  private void levelColumn() {
    int x = left(), y = mainY();
    int max = Math.max(0, state.levelCap() - VISIBLE_LEVELS);
    levelScroll = Math.max(0, Math.min(max, levelScroll));
    add(new Btn(x, y, SIDE_W, "▲", false, levelScroll > 0, () -> {
      levelScroll = Math.max(0, levelScroll - VISIBLE_LEVELS);
      rebuildWidgets();
    }, null));
    for (int i = 0; i < VISIBLE_LEVELS && levelScroll + i < state.levelCap(); i++) {
      int n = levelScroll + i + 1, c = count(n);
      add(new Btn(x, y + BTN_H + GAP + i * LEVEL_STEP, SIDE_W, (tab == 6 ? Tr.s("zianutilities.calendar.editor.day", "Día %s", n) + (state.cal().bigDays().contains(n) ? " ★" : "") : Tr.s("zianutilities.pase.editor.level", "Nivel %s", n)) + (c > 0 ? " · " + c : ""), n == level, true, () -> {
        level = n;
        rd = null;
        editRow = -1;
        rowScroll = 0;
        mode = Mode.NONE;
        rebuildWidgets();
        focus();
      }, null));
    }
    add(new Btn(x, y + BTN_H + GAP + VISIBLE_LEVELS * LEVEL_STEP, SIDE_W, "▼", false, levelScroll < max, () -> {
      levelScroll = Math.min(max, levelScroll + VISIBLE_LEVELS);
      rebuildWidgets();
    }, null));
    gotoBox = new EditBox(font, x, y + 2 * (BTN_H + GAP) + VISIBLE_LEVELS * LEVEL_STEP, SIDE_W, BTN_H, Component.literal(""));
    gotoBox.setMaxLength(4);
    gotoBox.setFilter(t -> t.chars().allMatch(Character::isDigit));
    addRenderableWidget(gotoBox);
    setInitialFocus(gotoBox);
  }

  /** Enter in the level box: shows that level, scrolling the column to it. */
  private void goTo() {
    String text = gotoBox == null ? "" : gotoBox.getValue().trim();
    int n = text.isEmpty() ? 0 : Integer.parseInt(text);
    if (n < 1 || n > state.levelCap()) {
      localNotice = Tr.s("zianutilities.pase.editor.number_range", "Escribe un número entre %s y %s", num(1), num(state.levelCap()));
      return;
    }
    level = n;
    levelScroll = Math.max(0, Math.min(state.levelCap() - VISIBLE_LEVELS, n - 1 - VISIBLE_LEVELS / 2));
    rowScroll = 0;
    mode = Mode.NONE;
    editRow = -1;
    localNotice = null;
    rebuildWidgets();
    focus();
  }

  private void startEdit(int idx, boolean weight) {
    startEdit(idx, weight, "");
  }

  private void startEdit(int idx, boolean weight, String field) {
    editRow = idx;
    editWeight = weight;
    mField = field;
    localNotice = null;
    rebuildWidgets();
  }

  /** Enter in the number box: checks the range here (the server checks it again) and sends the value. */
  private void commitNumber() {
    if (groupM()) {
      commitMNumber();
      return;
    }
    List<RowView> rows = rows();
    if (editRow < 0 || editRow >= rows.size()) return;
    RowView r = rows.get(editRow);
    long lo = 1, hi = editWeight || r.kind() == PaseEditorNetwork.COINS ? 1_000_000 : 6400;
    String text = numBox == null ? "" : numBox.getValue().trim();
    long v = text.isEmpty() ? -1 : Long.parseLong(text);
    if (v < lo || v > hi) {
      localNotice = Tr.s("zianutilities.pase.editor.number_range", "Escribe un número entre %s y %s", num(lo), num(hi));
      return;
    }
    int idx = editRow;
    editRow = -1;
    act(editWeight ? PaseEditorNetwork.WEIGHT : PaseEditorNetwork.QUANTITY, idx, v, "");
  }

  private void rowButtons() {
    int px = panelX(), pw = panelW(), y = rowsY();
    List<RowView> rows = rows();
    rowScroll = Math.max(0, Math.min(Math.max(0, rows.size() - visibleRows()), rowScroll));
    for (int i = rowScroll; i < rows.size() && i < rowScroll + visibleRows(); i++) {
      RowView r = rows.get(i);
      Geo geo = geo(r, px, pw);
      int idx = i, by = y + (i - rowScroll) * ROW_STEP + (ROW_H - BTN_H) / 2;
      add(new Btn(geo.remove, by, 18, "✕", false, true, () -> act(PaseEditorNetwork.REMOVE, idx, 0, ""), List.of(Component.literal(Tr.s("zianutilities.pase.editor.remove", "Quitar de la lista")))));
      add(new Btn(geo.down, by, 18, "▼", false, i + 1 < rows.size(), () -> act(PaseEditorNetwork.MOVE, idx, 1, ""), List.of(Component.literal(Tr.s("zianutilities.pase.editor.move_down_tip", "Baja esta entrada una posición")))));
      add(new Btn(geo.up, by, 18, "▲", false, i > 0, () -> act(PaseEditorNetwork.MOVE, idx, -1, ""), List.of(Component.literal(Tr.s("zianutilities.pase.editor.move_up_tip", "Sube esta entrada una posición")))));
      if (geo.quantity) {
        if (editRow == idx && !editWeight) numBox = numField(geo.qBox, by);
        else add(new Btn(geo.qBox, by, NUM_W, "x" + num(r.quantity()), false, true, () -> startEdit(idx, false), List.of(Component.literal(Tr.s("zianutilities.pase.editor.number_tip", "Clic para escribir el número")))));
        add(new Btn(geo.qPlus, by, 18, "+", false, true, () -> act(PaseEditorNetwork.QUANTITY, idx, r.quantity() + stepNow(r), ""), null));
        add(new Btn(geo.qMinus, by, 18, "-", false, r.quantity() > 1, () -> act(PaseEditorNetwork.QUANTITY, idx, Math.max(1, r.quantity() - stepNow(r)), ""), null));
      }
      if (loot()) {
        if (editRow == idx && editWeight) numBox = numField(geo.wBox, by);
        else add(new Btn(geo.wBox, by, NUM_W, Tr.s("zianutilities.pase.editor.weight", "Peso %s", num(r.weight())), false, true, () -> startEdit(idx, true), List.of(Component.literal(Tr.s("zianutilities.pase.editor.number_tip", "Clic para escribir el número")),
            Component.literal(r.active() && r.weight() > 0 ? Tr.s("zianutilities.pase.editor.weight_chance", "Probabilidad: %s %%", percent(r.weight(), lootTotal(rows))) : Tr.s("zianutilities.pase.editor.weight_chance_off", "No sale en el sorteo")).withStyle(net.minecraft.ChatFormatting.GRAY))));
        add(new Btn(geo.wPlus, by, 18, "+", false, true, () -> act(PaseEditorNetwork.WEIGHT, idx, r.weight() + (hasShiftDown() ? 10 : 1), ""), List.of(Component.literal(Tr.s("zianutilities.pase.editor.weight_plus_tip", "Sube el peso en 1 (10 con Mayús): más probabilidad de salir")))));
        add(new Btn(geo.wMinus, by, 18, "-", false, true, () -> act(PaseEditorNetwork.WEIGHT, idx, r.weight() - (hasShiftDown() ? 10 : 1), ""), List.of(Component.literal(Tr.s("zianutilities.pase.editor.weight_minus_tip", "Baja el peso en 1 (10 con Mayús): menos probabilidad de salir")))));
        add(new Btn(geo.toggle, by, ACTIVE_W, r.active() ? Tr.s("zianutilities.pase.editor.on", "Activa") : Tr.s("zianutilities.pase.editor.off", "Inactiva"), r.active(), true,
            () -> act(PaseEditorNetwork.ACTIVE, idx, r.active() ? 0 : 1, ""), List.of(Component.literal(Tr.s("zianutilities.pase.editor.active_tip", "Una entrada inactiva se queda en el archivo pero no sale en el sorteo")))));
      }
    }
  }

  /** Sum of the weights that count in the draw (active rows only, as the server does). */
  private static long lootTotal(List<RowView> rows) {
    long total = 0;
    for (RowView v : rows) if (v.active() && v.weight() > 0) total += v.weight();
    return total;
  }

  private EditBox numField(int x, int y) { return numField(x, y, NUM_W); }

  private EditBox numField(int x, int y, int w) {
    EditBox b = new EditBox(font, x, y, w, BTN_H, Component.literal(""));
    b.setMaxLength(7);
    b.setFilter(t -> t.chars().allMatch(Character::isDigit));
    if (!mField.isEmpty()) b.setValue(Long.toString(currentNumber()));
    else b.setValue(Long.toString(editWeight ? rows().get(editRow).weight() : rows().get(editRow).quantity()));
    addRenderableWidget(b);
    setInitialFocus(b);
    return b;
  }

  private static long stepNow(RowView r) { return (r.kind() == PaseEditorNetwork.COINS ? 10 : 1) * (hasShiftDown() ? 10 : 1); }

  private void addBar() {
    int x = left(), y = footY(), bw = (cw() - 3 * BAR_GAP) / 4;
    if (groupM()) {
      if (tab != 5 && tab != 7 && mode == Mode.NONE) add(new Btn(x, y, bw, tab == 4 ? Tr.s("zianutilities.pase.editor.add_challenge", "+ Reto") : Tr.s("zianutilities.pase.editor.add_mission", "+ Misión"), mode == Mode.MADD, true, this::openForm,
          List.of(Component.literal(Tr.s("zianutilities.pase.editor.add_mission_tip", "Añade una misión al pool; se usa desde el próximo sorteo")))));
      return;
    }
    y = bar1Y();
    add(new Btn(x, y, bw, Tr.s("zianutilities.pase.editor.add_hand", "+ Ítem de la mano"), false, true, this::addHand,
        List.of(Component.literal(Tr.s("zianutilities.pase.editor.add_hand_tip", "Añade el ítem que llevas en la mano, con nombre, lore y todos sus componentes")))));
    add(new Btn(x + (bw + BAR_GAP), y, bw, Tr.s("zianutilities.pase.editor.add_item", "+ Ítem por id"), mode == Mode.ITEM, true, () -> open(Mode.ITEM), null));
    add(new Btn(x + 2 * (bw + BAR_GAP), y, bw, Tr.s("zianutilities.pase.editor.add_coin", "+ Moneda"), mode == Mode.COIN, true, () -> open(Mode.COIN), null));
    boolean cmd = state.op4() || FORCE_COMMAND;
    add(new Btn(x + 3 * (bw + BAR_GAP), y, bw, Tr.s("zianutilities.pase.editor.add_command", "+ Comando"), mode == Mode.COMMAND, cmd, () -> open(Mode.COMMAND),
        cmd ? null : List.of(Component.literal(Tr.s("zianutilities.pase.editor.command_op4", "Los comandos exigen OP de nivel 4")))));
    y = footY();
    add(new Btn(x, y, bw, Tr.s("zianutilities.pase.editor.add_pokemon", "+ Pokémon"), mode == Mode.POKEMON, true, () -> open(Mode.POKEMON),
        List.of(Component.literal(Tr.s("zianutilities.pase.editor.add_pokemon_tip", "Añade un Pokémon: una especie concreta o uno al azar con filtros (legendario, shiny, alfa, nivel, IV)")))));
    add(new Btn(x + 2 * (bw + BAR_GAP), y, bw, Tr.s("zianutilities.pase.editor.allowed_button", "Comandos permitidos"), mode == Mode.ALLOWED, rd == null, this::openAllowed,
        List.of(Component.literal(Tr.s("zianutilities.pase.editor.allowed_tip", "La lista de comandos que un premio puede ejecutar. Solo un OP de nivel 4 la cambia")))));
    if (tab == 6 && rd == null) {
      boolean isBig = state.cal().bigDays().contains(level);
      add(new Btn(x + 3 * (bw + BAR_GAP), y, bw, Tr.s(isBig ? "zianutilities.calendar.editor.big_on" : "zianutilities.calendar.editor.big_off", isBig ? "Día grande: sí" : "Día grande: no"), isBig, true,
          () -> act(PaseEditorNetwork.C_BIG, 0, 0, ""), List.of(Component.literal(Tr.s("zianutilities.calendar.editor.big_tip", "Un día grande se destaca en la pantalla del jugador con borde dorado y la etiqueta «Premio grande». Ej.: 7, 14, 21 y 28")))));
    }
    if (rd == null) {
      boolean can = tab < 2 || tab == 6;
      add(new Btn(x + (bw + BAR_GAP), y, bw, Tr.s("zianutilities.pase.editor.add_random", "+ Premio aleatorio"), false, can, () -> {
        rd = new ArrayList<>();
        rdWeights = new ArrayList<>();
        mode = Mode.NONE;
        localNotice = null;
        rebuildWidgets();
      }, List.of(Component.literal(can ? Tr.s("zianutilities.pase.editor.add_random_tip", "Un premio que se sortea entre varias opciones con pesos cuando el jugador alcanza el nivel")
          : Tr.s("zianutilities.pase.editor.add_random_loot", "El sorteo de los niveles extra ya es aleatorio: solo en las pistas gratis y premium")))));
    } else {
      add(new Btn(x + (bw + BAR_GAP), y, bw, Tr.s("zianutilities.pase.editor.random_create", "Crear premio"), true, !rd.isEmpty(), this::submitRandom,
          List.of(Component.literal(Tr.s("zianutilities.pase.editor.random_create_tip", "Añade el premio aleatorio a este nivel con las opciones de la lista")))));
      add(new Btn(x + 3 * (bw + BAR_GAP), y, bw, Tr.s("zianutilities.pase.editor.random_cancel", "Cancelar premio"), false, true, () -> {
        rd = null;
        mode = Mode.NONE;
        rebuildWidgets();
      }, null));
    }
  }

  private void open(Mode next) {
    if (mode == Mode.ALLOWED && next != Mode.ALLOWED) PaseEditorNetwork.send(state.session(), PaseEditorNetwork.CMD_VIEW, tab, 0, 0, 0, "");
    mode = next;
    resultScroll = 0;
    rebuildWidgets();
  }

  private void panelButtons() {
    int px = panelX(), pw = panelW(), y = mainY();
    add(new Btn(px + pw - 90, y, 90, Tr.s("zianutilities.pase.editor.cancel", "Cancelar"), false, true, () -> open(Mode.NONE), null));
    int fy = rowsY();
    switch (mode) {
      case ITEM -> {
        box = new EditBox(font, px, fy, pw, BTN_H, Component.literal(""));
        box.setMaxLength(60);
        box.setValue(query);
        box.setHint(Component.literal(Tr.s("zianutilities.pase.editor.search_hint", "Escribe parte del id o del nombre")));
        box.setResponder(text -> {
          query = text;
          resultScroll = 0;
          refreshMatches();
          showResults();
        });
        addRenderableWidget(box);
        setInitialFocus(box);
        refreshMatches();
        showResults();
      }
      case COIN -> {
        int i = 0;
        for (String coin : RewardChecks.COINS) add(new ItemBtn(px, fy + i++ * ROW_STEP, pw, coin, coinStack(coin), () -> addJson(coinJson(coin), 10)));
      }
      case COMMAND -> {
        box = new EditBox(font, px, fy, pw, BTN_H, Component.literal(""));
        box.setMaxLength(256);
        box.setValue(command);
        box.setHint(Component.literal(Tr.s("zianutilities.pase.editor.command_hint", "Comando de la lista blanca, sin barra")));
        box.setResponder(text -> command = text);
        addRenderableWidget(box);
        setInitialFocus(box);
        boolean cmd = state.op4() || FORCE_COMMAND;
        add(new Btn(px, fy + BTN_H + GAP, 120, Tr.s("zianutilities.pase.editor.add_confirm", "Añadir"), true, cmd, () -> addJson(commandJson(command.trim()), 10), null));
        boolean unlisted = state.op4() && !command.isBlank() && state.notice().contains("zianutilities.editor.err.command_list");
        if (unlisted) add(new Btn(px + 124, fy + BTN_H + GAP, 170, Tr.s("zianutilities.pase.editor.add_to_list", "Añadir a la lista"), true, true, () -> act(PaseEditorNetwork.CMD_ADD, 0, 0, command.trim()),
            List.of(Component.literal(Tr.s("zianutilities.pase.editor.add_to_list_tip", "Permite este comando en los premios. Pide confirmar y queda en el registro de cambios")))));
        int ey = fy + 3 * (BTN_H + GAP);
        String[] examples = {"give {player} minecraft:diamond 5", "xp add {player} 5 levels", "lp user {player} permission set zian.vip true", "eco give {player} 100"};
        for (int i = 0; i < examples.length; i++) {
          String example = examples[i];
          add(new Btn(px, ey + (i + 1) * (BTN_H + GAP), pw, example, false, true, () -> {
            command = example;
            rebuildWidgets();
          }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.example_tip", "Clic para usar este ejemplo")), Component.literal(placeholders()).withStyle(net.minecraft.ChatFormatting.GRAY))));
        }
      }
      case MADD, MEDIT -> formButtons();
      case POKEMON -> pokemonButtons();
      case ALLOWED -> allowedButtons();
      default -> {}
    }
  }

  private void refreshMatches() {
    String q = query.trim().toLowerCase(Locale.ROOT);
    List<ResourceLocation> out = new ArrayList<>();
    for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
      var item = BuiltInRegistries.ITEM.get(id);
      if (item == Items.AIR) continue;
      if (q.isEmpty() || id.toString().contains(q) || item.getDescription().getString().toLowerCase(Locale.ROOT).contains(q)) out.add(id);
    }
    out.sort(null);
    matches = out;
  }

  /** The result buttons change with every letter typed, so they are swapped without rebuilding the screen (that would drop the text box focus). */
  private void showResults() {
    for (AbstractButton b : results) removeWidget(b);
    results.clear();
    int px = panelX(), pw = panelW(), y = rowsY() + BTN_H + GAP;
    for (int i = 0; i < visibleResults() && resultScroll + i < matches.size(); i++) {
      ResourceLocation id = matches.get(resultScroll + i);
      ItemBtn b = new ItemBtn(px, y + i * ROW_STEP, pw, id.toString(), new ItemStack(BuiltInRegistries.ITEM.get(id)), () -> addJson(itemJson(id.toString(), 1, null), 10));
      results.add(b);
      addRenderableWidget(b);
    }
  }

  // ---------------------------------------------------------------- missions and settings

  private record MGeo(int remove, int toggle, int weight, int xp, int target, int nameRight) {}

  private MGeo mgeo(int px, int pw) {
    int remove = px + pw - MARGIN - 18, toggle = remove - GAP - ACTIVE_W, weight = toggle - GAP - NUM_W, xp = weight - GAP - NUM_W, target = xp - GAP - NUM_W;
    return new MGeo(remove, toggle, weight, xp, target, target - GAP);
  }

  private static String typeLabel(int type) {
    return switch (type) {
      case 0 -> Tr.s("zianutilities.pase.mission_short.break_blocks", "Minar bloques");
      case 1 -> Tr.s("zianutilities.pase.mission_short.harvest_crops", "Cosechar cultivos");
      case 2 -> Tr.s("zianutilities.pase.mission_short.kill_mobs", "Matar monstruos");
      case 3 -> Tr.s("zianutilities.pase.mission_short.breed_animals", "Criar animales");
      case 4 -> Tr.s("zianutilities.pase.mission_short.trade", "Comerciar");
      case 5 -> Tr.s("zianutilities.pase.mission_short.explore", "Descubrir biomas o estructuras");
      case 6 -> Tr.s("zianutilities.pase.mission_short.fish", "Pescar");
      case 7 -> Tr.s("zianutilities.pase.mission_short.deliver", "Entregar objetos");
      case 8 -> Tr.s("zianutilities.pase.mission_short.travel", "Recorrer bloques");
      default -> "?";
    };
  }

  /** What a mission of this kind and target says on its own, with the figure: "Recorre 500 bloques", "Descubre 3 biomas o estructuras nuevos"; the other kinds read as their short name. */
  private static String autoDesc(int type, long target) {
    return switch (type) {
      case 5 -> target == 1 ? Tr.s("zianutilities.pase.mission.explore.one", "Descubre 1 bioma o estructura nuevo") : Tr.s("zianutilities.pase.mission.explore", "Descubre %s biomas o estructuras nuevos", num(target));
      case 8 -> target == 1 ? Tr.s("zianutilities.pase.mission.travel.one", "Recorre 1 bloque") : Tr.s("zianutilities.pase.mission.travel", "Recorre %s bloques", num(target));
      default -> typeLabel(type);
    };
  }

  /** The label of the target field: it says what the number counts for this kind. */
  private static String targetLabel(int type) {
    return switch (type) {
      case 5 -> Tr.s("zianutilities.pase.editor.form_target_explore", "Biomas/estructuras");
      case 8 -> Tr.s("zianutilities.pase.editor.form_target_travel", "Distancia (bloques)");
      default -> Tr.s("zianutilities.pase.editor.form_target", "Objetivo");
    };
  }

  /** Kinds that take a block, item or entity filter (the others ignore it). */
  private static boolean takesFilter(int type) { return type != 4 && type != 5 && type != 6 && type != 8; }

  /** What the target means for a kind of mission (the tooltip of the target field). */
  private static String targetTip(int type) {
    return switch (type) {
      case 5 -> Tr.s("zianutilities.pase.editor.target_explore_tip", "Biomas o estructuras nuevos que hay que descubrir. Ej.: 3");
      case 8 -> Tr.s("zianutilities.pase.editor.target_travel_tip", "Bloques a recorrer a pie, a caballo o con élitros (sin AFK ni vehículos). Ej.: 1.000");
      default -> Tr.s("zianutilities.pase.editor.form_target_tip", "Cuántas veces o unidades hay que hacer. Ej.: 32");
    };
  }

  /** The readable name of a vanilla dimension; any other keeps its id (the id is always in the tooltip). */
  private static String dimName(String dim) {
    return switch (dim) {
      case "minecraft:overworld" -> Tr.s("zianutilities.pase.editor.dim_overworld", "Mundo normal");
      case "minecraft:the_nether" -> Tr.s("zianutilities.pase.editor.dim_nether", "Nether");
      case "minecraft:the_end" -> Tr.s("zianutilities.pase.editor.dim_end", "End");
      default -> dim;
    };
  }

  private String missionText(PaseEditorNetwork.MissionRow r) {
    /* The readable name when the mission has one; the technical id is in the tooltip. */
    String text = (r.name().isEmpty() ? "" : r.name() + " · ") + autoDesc(r.type(), r.target());
    if (!r.filter().isEmpty()) text += " · " + r.filter();
    if (!r.dimension().equals("minecraft:overworld")) text += " · " + dimName(r.dimension());
    return text;
  }

  private List<Component> missionTip(PaseEditorNetwork.MissionRow r) {
    List<Component> tip = new ArrayList<>();
    if (has(r.problem())) tip.add(Tr.dec(r.problem()).withStyle(net.minecraft.ChatFormatting.RED));
    tip.add(Component.literal(r.id() + " · " + typeLabel(r.type())));
    if (!r.name().isEmpty()) tip.add(Component.literal(r.name()).withStyle(net.minecraft.ChatFormatting.GRAY));
    if (!r.name().isEmpty() && (r.type() == 5 || r.type() == 8)) tip.add(Component.literal(autoDesc(r.type(), r.target())).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    if (!r.filter().isEmpty()) tip.add(Component.literal(r.filter()).withStyle(net.minecraft.ChatFormatting.GRAY));
    tip.add(Component.literal(dimName(r.dimension()) + " (" + r.dimension() + ")").withStyle(net.minecraft.ChatFormatting.GRAY));
    tip.add(Component.literal(Tr.s("zianutilities.pase.editor.edit_tip", "Clic para editar la misión")).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    return tip;
  }

  private void missionButtons() {
    int px = panelX(), pw = panelW(), y = rowsY();
    List<PaseEditorNetwork.MissionRow> rows = mrows();
    rowScroll = Math.max(0, Math.min(Math.max(0, rows.size() - visibleRows()), rowScroll));
    MGeo geo = mgeo(px, pw);
    for (int i = rowScroll; i < rows.size() && i < rowScroll + visibleRows(); i++) {
      PaseEditorNetwork.MissionRow r = rows.get(i);
      int idx = i, ry = y + (i - rowScroll) * ROW_STEP, by = ry + (ROW_H - BTN_H) / 2;
      add(new NameBtn(px, ry, geo.nameRight - px, ellipsize(missionText(r), geo.nameRight - px - 2 * MARGIN), has(r.problem()), () -> openEdit(idx), missionTip(r)));
      numberCell(geo.target, by, idx, "target", "x" + num(r.target()));
      numberCell(geo.xp, by, idx, "xp", Tr.s("zianutilities.pase.editor.xp", "XP %s", num(r.xp())));
      numberCell(geo.weight, by, idx, "weight", Tr.s("zianutilities.pase.editor.weight", "Peso %s", num(r.weight())));
      add(new Btn(geo.toggle, by, ACTIVE_W, r.active() ? Tr.s("zianutilities.pase.editor.on", "Activa") : Tr.s("zianutilities.pase.editor.off", "Inactiva"), r.active(), true,
          () -> act(PaseEditorNetwork.M_ACTIVE, idx, r.active() ? 0 : 1, ""),
          List.of(Component.literal(Tr.s("zianutilities.pase.editor.mission_active_tip", "Una misión inactiva se queda en el archivo pero no sale en el sorteo")))));
      add(new Btn(geo.remove, by, 18, "✕", false, true, () -> act(PaseEditorNetwork.M_REMOVE, idx, 0, ""),
          List.of(Component.literal(Tr.s("zianutilities.pase.editor.mission_remove_tip", "Quitar del pool (quien ya la tiene hoy la conserva hasta el reinicio)")))));
    }
  }

  /** A number that is typed with a click: the button, or the box while it is being edited. */
  private void numberCell(int x, int y, int idx, String field, String label) {
    String tip = switch (field) {
      case "target" -> targetTip(mrows().get(idx).type()) + " · " + Tr.s("zianutilities.pase.editor.number_tip", "Clic para escribir el número");
      case "xp" -> Tr.s("zianutilities.pase.editor.cell_xp_tip", "XP que paga al completarla. Ej.: 300. Clic para escribir el número");
      default -> Tr.s("zianutilities.pase.editor.cell_weight_tip", "Peso en el sorteo; 0 no sale. Ej.: 10. Clic para escribir el número");
    };
    if (editRow == idx && mField.equals(field)) numBox = numField(x, y);
    else add(new Btn(x, y, NUM_W, label, false, true, () -> startEdit(idx, false, field), List.of(Component.literal(tip))));
  }

  /** {@code def}: the value the pass starts with (-1 = none, the row has no default button). */
  private record SRow(String label, int kind, String key, long value, String text, String problem, String tip, long def) {}

  private String dayName(int day) {
    String lang = Minecraft.getInstance().options.languageCode;
    Locale locale = lang == null ? Locale.ENGLISH : Locale.forLanguageTag(lang.replace('_', '-'));
    String name = java.time.DayOfWeek.of(Math.max(1, Math.min(7, day))).getDisplayName(java.time.format.TextStyle.FULL, locale);
    return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(locale) + name.substring(1);
  }

  private List<SRow> settingRows() {
    if (tab == 7) return calRows();
    var m = mv();
    List<String> pr = m.settingProblems();
    String tipDay = Tr.s("zianutilities.pase.editor.set_per_day_tip", "Cuántas misiones diarias recibe cada jugador. Ej.: 4");
    List<SRow> out = new ArrayList<>();
    out.add(new SRow(Tr.s("zianutilities.pase.editor.set_enabled", "Pase activo"), 4, "enabled", state.active() ? 1 : 0,
        state.active() ? Tr.s("zianutilities.pase.editor.pass_on", "Encendido") : Tr.s("zianutilities.pase.editor.pass_off_label", "Apagado"), "",
        Tr.s("zianutilities.pase.editor.set_enabled_tip", "Enciende o apaga el pase. Apagado, nadie gana XP ni premios, pero los datos de los jugadores se conservan. Apagarlo pide confirmar"), -1));
    if (!state.active()) return out;
    out.add(new SRow(Tr.s("zianutilities.pase.editor.set_per_day", "Misiones diarias por día"), 0, "perDay", m.perDay(), num(m.perDay()), pr.get(0), tipDay, 4));
    out.add(new SRow(Tr.s("zianutilities.pase.editor.set_per_week", "Retos semanales por semana"), 0, "perWeek", m.perWeek(), num(m.perWeek()), pr.get(1),
        Tr.s("zianutilities.pase.editor.set_per_week_tip", "Cuántos retos semanales recibe cada jugador. Ej.: 3"), 3));
    out.add(new SRow(Tr.s("zianutilities.pase.editor.set_daily_cap", "Tope diario de misiones (XP)"), 0, "dailyCap", m.dailyCap(), num(m.dailyCap()), pr.get(2),
        Tr.s("zianutilities.pase.editor.set_daily_cap_tip", "XP máxima al día por misiones; como mucho %s. Ej.: 1.400", num(m.dailyCapMax())), 1400));
    out.add(new SRow(Tr.s("zianutilities.pase.editor.set_weekly_cap", "Tope semanal de retos (XP)"), 0, "weeklyCap", m.weeklyCap(), num(m.weeklyCap()), pr.get(3),
        Tr.s("zianutilities.pase.editor.set_weekly_cap_tip", "XP máxima a la semana por retos semanales. Ej.: 3.000"), 3000));
    out.add(new SRow(Tr.s("zianutilities.pase.editor.set_reset_hour", "Hora de reinicio diario (0-23)"), 0, "resetHour", m.resetHour(), String.format("%02d:%02d", m.resetHour(), m.resetMinute()), pr.get(4),
        Tr.s("zianutilities.pase.editor.set_reset_hour_tip", "Hora (0-23) en que empieza el día de misiones. Ej.: 4 = 04:00. Adelantarla reinicia ya (se pide confirmar)"), 4));
    out.add(new SRow(Tr.s("zianutilities.pase.editor.set_reset_day", "Día de reinicio semanal"), 1, "resetDay", m.resetDay(), dayName(m.resetDay()), pr.get(5),
        Tr.s("zianutilities.pase.editor.set_reset_day_tip", "Clic para pasar al día siguiente"), 1));
    out.add(new SRow(Tr.s("zianutilities.pase.editor.set_roulette", "Ruleta de los niveles extra"), 2, "rouletteEnabled", m.roulette() ? 1 : 0,
        m.roulette() ? Tr.s("zianutilities.pase.editor.on", "Activa") : Tr.s("zianutilities.pase.editor.off", "Inactiva"), "",
        Tr.s("zianutilities.pase.editor.set_roulette_tip", "Muestra la ruleta al reclamar un premio de nivel extra"), 1));
    for (String dim : m.known()) {
      boolean open = m.unlocked().contains(dim);
      String bad = pr.get(6).contains(dim) ? pr.get(6) : "";
      out.add(new SRow(Tr.s("zianutilities.pase.editor.set_dimension", "Dimensión %s", dimName(dim)), 3, dim, open ? 1 : 0, open ? Tr.s("zianutilities.pase.editor.dim_open", "Abierta") : Tr.s("zianutilities.pase.editor.dim_closed", "Cerrada"),
          bad, dim + " · " + Tr.s("zianutilities.pase.editor.set_dimension_tip", "Las misiones de una dimensión cerrada no salen en el sorteo"), -1));
    }
    return out;
  }

  private static final int[] CAL_DEFAULT = {0, 28, 1, 0, 0};

  private List<SRow> calRows() {
    var c = state.cal();
    String on = Tr.s("zianutilities.calendar.editor.on", "Activado"), off = Tr.s("zianutilities.calendar.editor.off", "Desactivado");
    List<SRow> out = new ArrayList<>();
    out.add(new SRow(Tr.s("zianutilities.calendar.editor.set_enabled", "Diario activo"), 2, "enabled", c.enabled() ? 1 : 0, c.enabled() ? on : off, "",
        Tr.s("zianutilities.calendar.editor.set_enabled_tip", "Enciende o apaga el Diario del entrenador. Funciona aunque el pase esté apagado. Se aplica al guardar"), 0));
    out.add(new SRow(Tr.s("zianutilities.calendar.editor.set_cycle", "Duración del ciclo"), 5, "cycle", c.cycleDays(), Tr.s("zianutilities.calendar.editor.cycle_days", "%s días", c.cycleDays()), "",
        Tr.s("zianutilities.calendar.editor.set_cycle_tip", "7 o 28 días; clic para cambiar. Los premios de los días que sobran se conservan. Si un jugador ya ha reclamado más días que el ciclo nuevo, empieza otro ciclo el día siguiente"), 28));
    out.add(new SRow(Tr.s("zianutilities.calendar.editor.set_streak", "Perder el progreso al faltar un día"), 2, "streak", c.streak() ? 1 : 0, c.streak() ? on : off, "",
        Tr.s("zianutilities.calendar.editor.set_streak_tip", "Con el interruptor activo, quien deja pasar un día de juego completo vuelve a la casilla 1. Lo ya entregado o pendiente no se pierde. Los días con el servidor apagado no cuentan"), 1));
    out.add(new SRow(Tr.s("zianutilities.calendar.editor.set_finish", "Al reclamar el último día"), 6, "finish", c.hold() ? 1 : 0,
        c.hold() ? Tr.s("zianutilities.calendar.editor.finish_hold", "Quedarse") : Tr.s("zianutilities.calendar.editor.finish_restart", "Reiniciar"), "",
        Tr.s("zianutilities.calendar.editor.set_finish_tip", "Reiniciar: empieza un ciclo nuevo al día siguiente. Quedarse: no da más premios hasta que un admin reinicie el diario"), 0));
    out.add(new SRow(Tr.s("zianutilities.calendar.editor.set_minutes", "Minutos conectado para reclamar"), 0, "minOnline", c.minOnline(), num(c.minOnline()), "",
        Tr.s("zianutilities.calendar.editor.set_minutes_tip", "Minutos que el jugador debe llevar conectado ese día antes de reclamar. 0 = sin mínimo. Ej.: 10"), 0));
    return out;
  }

  private void calSettingButtons() {
    int px = panelX(), pw = panelW(), y = rowsY();
    List<SRow> rows = calRows();
    int x = px + pw - MARGIN - SET_W;
    for (int i = 0; i < rows.size() && i < visibleRows(); i++) {
      SRow r = rows.get(i);
      int idx = i, by = y + i * ROW_STEP + (ROW_H - BTN_H) / 2;
      List<Component> tip = List.of(Component.literal(r.tip));
      add(new Btn(x - GAP - 24, by, 24, "«", false, r.value != CAL_DEFAULT[i], () -> calAct(r.key, CAL_DEFAULT[idx]), List.of(Component.literal(Tr.s("zianutilities.pase.editor.reset_tip", "Volver al valor por defecto: %s", Long.toString(CAL_DEFAULT[idx]))))));
      switch (r.kind) {
        case 0 -> {
          if (editRow == idx && mField.equals(r.key)) numBox = numField(x, by, SET_W);
          else add(new Btn(x, by, SET_W, r.text, false, true, () -> startEdit(idx, false, r.key), List.of(Component.literal(r.tip), Component.literal(Tr.s("zianutilities.pase.editor.number_tip", "Clic para escribir el número")))));
        }
        case 5 -> add(new Btn(x, by, SET_W, r.text, false, true, () -> calAct(r.key, r.value == 28 ? 7 : 28), tip));
        default -> add(new Btn(x, by, SET_W, r.text, r.value != 0, true, () -> calAct(r.key, r.value != 0 ? 0 : 1), tip));
      }
    }
  }

  private void calAct(String key, long value) {
    byte op = switch (key) {
      case "enabled" -> PaseEditorNetwork.C_ENABLE;
      case "cycle" -> PaseEditorNetwork.C_CYCLE;
      case "streak" -> PaseEditorNetwork.C_STREAK;
      case "finish" -> PaseEditorNetwork.C_FINISH;
      default -> PaseEditorNetwork.C_MINUTES;
    };
    act(op, 0, value, "");
  }

  private static final int SET_W = 100;

  private void settingButtons() {
    int px = panelX(), pw = panelW(), y = rowsY();
    List<SRow> rows = settingRows();
    rowScroll = Math.max(0, Math.min(Math.max(0, rows.size() - visibleRows()), rowScroll));
    int x = px + pw - MARGIN - SET_W;
    for (int i = rowScroll; i < rows.size() && i < rowScroll + visibleRows(); i++) {
      SRow r = rows.get(i);
      int idx = i, by = y + (i - rowScroll) * ROW_STEP + (ROW_H - BTN_H) / 2;
      List<Component> tip = List.of(Component.literal(r.tip));
      if (r.def >= 0) {
        /* Back to the default value: disabled while the setting already has it. */
        String shown = r.kind == 2 ? (r.def != 0 ? Tr.s("zianutilities.pase.editor.on", "Activa") : Tr.s("zianutilities.pase.editor.off", "Inactiva")) : r.kind == 1 ? dayName((int) r.def)
            : r.key.equals("resetHour") ? String.format("%02d:00", r.def) : num(r.def);
        add(new Btn(x - GAP - 24, by, 24, "«", false, r.value != r.def, () -> act(PaseEditorNetwork.M_SETTING, 0, r.def, r.key),
            List.of(Component.literal(Tr.s("zianutilities.pase.editor.reset_tip", "Volver al valor por defecto: %s", shown)))));
      }
      switch (r.kind) {
        case 0 -> {
          if (editRow == idx && mField.equals(r.key)) numBox = numField(x, by, SET_W);
          else add(new Btn(x, by, SET_W, r.text, false, true, () -> startEdit(idx, false, r.key), List.of(Component.literal(r.tip), Component.literal(Tr.s("zianutilities.pase.editor.number_tip", "Clic para escribir el número")))));
        }
        case 1 -> add(new Btn(x, by, SET_W, r.text, false, true, () -> act(PaseEditorNetwork.M_SETTING, 0, r.value % 7 + 1, r.key), tip));
        case 2 -> add(new Btn(x, by, SET_W, r.text, r.value != 0, true, () -> act(PaseEditorNetwork.M_SETTING, 0, r.value != 0 ? 0 : 1, r.key), tip));
        case 4 -> add(new Btn(x, by, SET_W, r.text, r.value != 0, true, () -> act(PaseEditorNetwork.ENABLE, 0, r.value != 0 ? 0 : 1, ""), tip));
        default -> add(new Btn(x, by, SET_W, r.text, r.value != 0, true, () -> act(PaseEditorNetwork.M_DIM, 0, r.value != 0 ? 0 : 1, r.key), tip));
      }
    }
  }

  private long currentNumber() {
    if (tab == 5 || tab == 7) {
      for (SRow r : settingRows()) if (r.key.equals(mField)) return r.value;
      return 0;
    }
    PaseEditorNetwork.MissionRow r = mrows().get(editRow);
    return switch (mField) {
      case "target" -> r.target();
      case "xp" -> r.xp();
      default -> r.weight();
    };
  }

  /** Enter in the number box of a mission or a setting: the range is checked here for the message (the server checks it again) and the value is sent. */
  private void commitMNumber() {
    if (editRow < 0 || mField.isEmpty()) return;
    long lo = 1, hi = 10_000_000;
    switch (mField) {
      case "weight" -> {
        lo = 0;
        hi = 100_000;
      }
      case "target" -> hi = 1_000_000;
      case "xp" -> lo = 0;
      case "perDay", "perWeek" -> {
        lo = 0;
        hi = 8;
      }
      case "minOnline" -> {
        lo = 0;
        hi = 1440;
      }
      case "dailyCap" -> hi = Math.max(1, mv().dailyCapMax());
      case "resetHour" -> {
        lo = 0;
        hi = 23;
      }
      default -> {}
    }
    String text = numBox == null ? "" : numBox.getValue().trim();
    long v = text.isEmpty() ? -1 : Long.parseLong(text);
    if (v < lo || v > hi) {
      long example = switch (mField) {
        case "target" -> 32;
        case "xp" -> 300;
        case "weight" -> 10;
        case "perDay" -> 4;
        case "perWeek" -> 3;
        case "dailyCap" -> Math.min(hi, 1400);
        case "weeklyCap" -> 3000;
        case "minOnline" -> 10;
        case "resetHour" -> 4;
        default -> lo;
      };
      localNotice = Tr.s("zianutilities.pase.editor.number_range_ex", "Escribe un número entre %s y %s (por ejemplo %s)", num(lo), num(hi), num(example));
      return;
    }
    int idx = editRow;
    String field = mField;
    editRow = -1;
    mField = "";
    if (tab == 7) act(PaseEditorNetwork.C_MINUTES, idx, v, field);
    else if (tab == 5) act(PaseEditorNetwork.M_SETTING, idx, v, field);
    else act(PaseEditorNetwork.M_NUM, idx, v, field);
  }

  /** The dimensions the form can pick: the ones the server knows, then any a mission names that it does not. */
  private List<String> dimChoices() {
    List<String> out = new ArrayList<>(mv().known());
    for (var r : tab == 4 ? mv().weekly() : mv().daily()) if (!out.contains(r.dimension())) out.add(r.dimension());
    return out;
  }

  private void openForm() {
    fId = "";
    fType = 0;
    fFilter = "";
    fName = "";
    fTarget = Integer.toString(MissionNames.defaultTarget(MissionType.BREAK_BLOCKS));
    fXp = tab == 4 ? "1000" : "300";
    fWeight = "10";
    fDim = Math.max(0, dimChoices().indexOf("minecraft:overworld"));
    fIndex = -1;
    localNotice = null;
    open(Mode.MADD);
  }

  private void openEdit(int idx) {
    var r = mrows().get(idx);
    fId = r.id();
    fType = Math.max(0, r.type());
    fFilter = r.filter();
    fName = r.name();
    fTarget = Integer.toString(r.target());
    fXp = Integer.toString(r.xp());
    fWeight = Integer.toString(r.weight());
    fDim = Math.max(0, dimChoices().indexOf(r.dimension()));
    fIndex = idx;
    localNotice = null;
    open(Mode.MEDIT);
  }

  /** Another kind: the target goes back to the default of the new kind if it was still the old default, and the name follows the kind unless the admin wrote their own (then they are told). */
  private void changeType(int next) {
    MissionType[] kinds = MissionType.values();
    long target = digits(fTarget, -1);
    if (target < 0 || target == MissionNames.defaultTarget(kinds[fType])) fTarget = Integer.toString(MissionNames.defaultTarget(kinds[next]));
    boolean auto = MissionNames.automatic(fName, List.of(autoDesc(fType, target), typeLabel(fType)));
    if (auto) {
      fName = "";
      localNotice = null;
    } else localNotice = Tr.s("zianutilities.pase.editor.name_mismatch", "El nombre «%s» no coincide con el tipo. Vacíalo para usar: %s", fName.trim(), autoDesc(next, digits(fTarget, 1)));
    fType = next;
    if (!takesFilter(fType)) fFilter = "";
  }

  private EditBox formBox(int x, int y, int w, int max, String value, java.util.function.Consumer<String> responder, boolean digits) {
    EditBox b = new EditBox(font, x, y, w, BTN_H, Component.literal(""));
    b.setMaxLength(max);
    if (digits) b.setFilter(t -> t.chars().allMatch(Character::isDigit));
    b.setValue(value);
    b.setResponder(responder);
    addRenderableWidget(b);
    return b;
  }

  private int formX() { return panelX() + 120; }

  private int formLine(int n) { return rowsY() + n * (BTN_H + GAP); }

  private void formButtons() {
    int fx = formX(), fw = panelX() + panelW() - MARGIN - fx;
    boolean add = mode == Mode.MADD;
    idBox = formBox(fx, formLine(0), 220, 48, fId, t -> fId = t, false);
    idBox.setEditable(add);
    List<String> dims = dimChoices();
    add(new Btn(fx, formLine(1), 220, typeLabel(fType), false, true, () -> {
      changeType((fType + 1) % MissionType.values().length);
      rebuildWidgets();
    }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.form_type_tip", "Qué hay que hacer. Clic para cambiar el tipo")))));
    add(new Btn(fx, formLine(2), 220, dims.isEmpty() ? "" : dimName(dims.get(Math.min(fDim, dims.size() - 1))), false, true, () -> {
      fDim = (fDim + 1) % Math.max(1, dims.size());
      rebuildWidgets();
    }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.form_dim_tip", "Dimensión donde cuenta la misión, ej.: minecraft:the_nether. Clic para cambiarla")),
        Component.literal(dims.isEmpty() ? "" : dims.get(Math.min(fDim, dims.size() - 1))).withStyle(net.minecraft.ChatFormatting.GRAY))));
    filterBox = formBox(fx, formLine(3), fw, 400, fFilter, t -> {
      fFilter = t;
      showSuggestions();
    }, false);
    filterBox.setEditable(takesFilter(fType));
    filterBox.setHint(Component.literal(Tr.s("zianutilities.pase.editor.form_filter_hint", "Ids o #etiquetas separados por espacio; vacío = cualquiera")));
    nameBox = formBox(fx, formLine(4), fw, 64, fName, t -> fName = t, false);
    nameBox.setHint(Component.literal(Tr.s("zianutilities.pase.editor.form_name_hint", "Opcional: nombre que verán los jugadores")));
    int last = 5;
    if (add) {
      targetBox = formBox(fx, formLine(5), 90, 7, fTarget, t -> fTarget = t, true);
      xpBox = formBox(fx, formLine(6), 90, 7, fXp, t -> fXp = t, true);
      weightBox = formBox(fx, formLine(7), 90, 6, fWeight, t -> fWeight = t, true);
      last = 8;
    } else {
      targetBox = null;
      xpBox = null;
      weightBox = null;
    }
    setInitialFocus(add ? idBox : filterBox);
    add(new Btn(fx, formLine(last), 120, add ? Tr.s("zianutilities.pase.editor.add_confirm", "Añadir") : Tr.s("zianutilities.pase.editor.apply", "Aplicar"), true, true, this::submitForm, null));
    showSuggestions();
  }

  private final List<AbstractButton> suggestions = new ArrayList<>();

  /** What the filter can be for the current type: ids of blocks, items or entities, and #tags; matched against the word being typed. */
  private List<String> candidates(String token) {
    net.minecraft.core.Registry<?> registry = switch (fType) {
      case 0, 1 -> BuiltInRegistries.BLOCK;
      case 2, 3 -> BuiltInRegistries.ENTITY_TYPE;
      case 7 -> BuiltInRegistries.ITEM;
      default -> null;
    };
    String q = token.toLowerCase(Locale.ROOT);
    if (registry == null || q.isEmpty()) return List.of();
    boolean tag = q.startsWith("#");
    String needle = tag ? q.substring(1) : q;
    List<String> ids = new ArrayList<>(), tags = new ArrayList<>();
    if (!tag) registry.keySet().forEach(id -> ids.add(id.toString()));
    registry.getTagNames().forEach(k -> tags.add("#" + k.location()));
    List<String> out = new ArrayList<>(), tagOut = new ArrayList<>();
    for (String c : ids) if (c.toLowerCase(Locale.ROOT).contains(needle)) out.add(c);
    for (String c : tags) if (c.toLowerCase(Locale.ROOT).contains(needle)) tagOut.add(c);
    out.sort(java.util.Comparator.comparing((String c) -> c.startsWith("minecraft:") || c.startsWith("#minecraft:") ? 0 : 1).thenComparing((String c) -> {
      String bare = c.startsWith("#") ? c.substring(1) : c;
      return bare.substring(bare.indexOf(':') + 1).startsWith(needle) || bare.startsWith(needle) ? 0 : 1;
    }).thenComparing(c -> c));
    /* Without a leading # the ids come first and the tags that contain the text after them. */
    tagOut.sort(java.util.Comparator.comparing((String c) -> c.startsWith("#minecraft:") ? 0 : 1).thenComparing(c -> c));
    out.addAll(tagOut);
    return out.subList(0, Math.min(5, out.size()));
  }

  /** Up to three suggestions under the filter box; a click puts one in place of the word being typed. They change with every letter, so they are swapped without rebuilding the screen. */
  private void showSuggestions() {
    for (AbstractButton b : suggestions) removeWidget(b);
    suggestions.clear();
    if (mode != Mode.MADD && mode != Mode.MEDIT || !takesFilter(fType)) return;
    int cut = Math.max(fFilter.lastIndexOf(' '), fFilter.lastIndexOf(','));
    String head = fFilter.substring(0, cut + 1), token = fFilter.substring(cut + 1);
    int sx = formX() + 130, sw = panelX() + panelW() - MARGIN - sx;
    int i = 0;
    for (String c : candidates(token)) {
      Btn b = new Btn(sx, formLine(5 + i++), sw, c, false, true, () -> {
        filterBox.setValue(head + c + " ");
        setFocused(filterBox);
      }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.suggest_tip", "Clic para usar esta sugerencia"))));
      suggestions.add(b);
      addRenderableWidget(b);
    }
  }

  private List<Component> formTip(int mx, int my) {
    String[] tips = {Tr.s("zianutilities.pase.editor.form_id_tip", "Nombre técnico único, sin espacios. Ej.: mine-iron"), null, null,
        Tr.s("zianutilities.pase.editor.form_filter_tip", "Bloque, ítem, entidad o etiqueta (#) según el tipo; vacío = cualquiera. Ej.: #minecraft:iron_ores"),
        Tr.s("zianutilities.pase.editor.form_name_tip", "Nombre que verán los jugadores (opcional). Ej.: Minar hierro"),
        targetTip(fType),
        Tr.s("zianutilities.pase.editor.form_xp_tip", "XP que paga al completarla. Ej.: 300"),
        Tr.s("zianutilities.pase.editor.form_weight_tip", "Probabilidad relativa en el sorteo; 0 no sale. Ej.: 10")};
    int fx = formX();
    for (int i = 0; i < (mode == Mode.MADD ? 8 : 5); i++) {
      int ly = formLine(i);
      boolean onBox = i >= 5 ? mx >= fx && mx < fx + 90 : mx >= fx;
      if (tips[i] != null && my >= ly && my < ly + BTN_H && mx >= panelX() && (mx < fx || onBox)) {
        tipBox = new int[] {panelX(), ly, panelW(), BTN_H};
        return List.of(Component.literal(tips[i]));
      }
    }
    return List.of();
  }

  private static long digits(String text, long fallback) {
    try {
      return text == null || text.isBlank() ? fallback : Long.parseLong(text.trim());
    } catch (NumberFormatException tooBig) {
      return fallback;
    }
  }

  private void submitForm() {
    long target = digits(fTarget, -1), xp = digits(fXp, -1), weight = digits(fWeight, -1);
    if (mode == Mode.MADD && (target < 1 || target > 1_000_000)) {
      localNotice = Tr.s("zianutilities.pase.editor.number_range", "Escribe un número entre %s y %s", num(1), num(1_000_000));
      return;
    }
    if (mode == Mode.MADD && (xp < 0 || weight < 1 || weight > 100_000)) {
      localNotice = Tr.s("zianutilities.pase.editor.number_range", "Escribe un número entre %s y %s", num(weight < 1 || weight > 100_000 ? 1 : 0), num(weight < 1 || weight > 100_000 ? 100_000 : 10_000_000));
      return;
    }
    JsonObject o = new JsonObject();
    o.addProperty("id", fId.trim());
    o.addProperty("type", MissionType.values()[fType].key());
    com.google.gson.JsonArray filter = new com.google.gson.JsonArray();
    if (takesFilter(fType)) for (String f : fFilter.trim().split("[\\s,]+")) if (!f.isEmpty()) filter.add(f);
    o.add("filter", filter);
    o.addProperty("target", target);
    o.addProperty("xp", xp);
    List<String> dims = dimChoices();
    o.addProperty("requiresDimension", dims.isEmpty() ? "" : dims.get(Math.min(fDim, dims.size() - 1)));
    o.addProperty("name", fName.trim());
    localNotice = null;
    submitting = true;
    act(mode == Mode.MADD ? PaseEditorNetwork.M_ADD : PaseEditorNetwork.M_EDIT, fIndex, weight, o.toString());
  }



  // ---------------------------------------------------------------- allowed commands

  private String placeholders() {
    return Tr.s("zianutilities.pase.editor.placeholders", "{player}: el nombre del jugador que recibe el premio. {uuid}: su UUID. Ej.: give {player} minecraft:diamond 5");
  }

  private void openAllowed() {
    resultScroll = 0;
    PaseEditorNetwork.send(state.session(), PaseEditorNetwork.CMD_VIEW, tab, 0, 0, 1, "");
    open(Mode.ALLOWED);
  }

  private String allowedAdd = "";

  private void allowedButtons() {
    int px = panelX(), pw = panelW(), fy = rowsY();
    boolean op4 = state.op4();
    box = new EditBox(font, px, fy, pw - 124, BTN_H, Component.literal(""));
    box.setMaxLength(256);
    box.setValue(allowedAdd);
    box.setEditable(op4);
    box.setHint(Component.literal(op4 ? Tr.s("zianutilities.pase.editor.allowed_hint", "Comando nuevo, sin barra") : Tr.s("zianutilities.pase.editor.command_op4", "Los comandos exigen OP de nivel 4")));
    box.setResponder(t -> allowedAdd = t);
    addRenderableWidget(box);
    add(new Btn(px + pw - 120, fy, 120, Tr.s("zianutilities.pase.editor.add_confirm", "Añadir"), true, op4, () -> act(PaseEditorNetwork.CMD_ADD, 0, 0, allowedAdd.trim()),
        List.of(Component.literal(op4 ? Tr.s("zianutilities.pase.editor.allowed_add_tip", "Añade el comando a la lista. Pide confirmar y queda en el registro de cambios") : Tr.s("zianutilities.pase.editor.command_op4", "Los comandos exigen OP de nivel 4")))));
    int y = fy + BTN_H + GAP;
    List<String> list = state.commands();
    resultScroll = Math.max(0, Math.min(Math.max(0, list.size() - visibleResults()), resultScroll));
    for (int i = 0; i < visibleResults() && resultScroll + i < list.size(); i++) {
      String c = list.get(resultScroll + i);
      int ry = y + i * ROW_STEP + (ROW_H - BTN_H) / 2;
      add(new Btn(px, ry, pw - 22, c, false, true, () -> {}, List.of(Component.literal(c), Component.literal(placeholders()).withStyle(net.minecraft.ChatFormatting.GRAY))));
      add(new Btn(px + pw - 18, ry, 18, "✕", false, op4, () -> act(PaseEditorNetwork.CMD_REMOVE, 0, 0, c),
          List.of(Component.literal(op4 ? Tr.s("zianutilities.pase.editor.allowed_remove_tip", "Quitar de la lista. Pide confirmar; no se puede si algún premio lo usa") : Tr.s("zianutilities.pase.editor.command_op4", "Los comandos exigen OP de nivel 4")))));
    }
  }

  private List<Component> cmdTip(int mx, int my) {
    int fy = rowsY();
    if (my >= fy && my < fy + BTN_H && mx >= panelX()) {
      tipBox = new int[] {panelX(), fy, panelW(), BTN_H};
      return List.of(Component.literal(placeholders()));
    }
    return List.of();
  }

  // ---------------------------------------------------------------- Pokémon and random prizes

  private int pkLine(int n) { return rowsY() + n * (BTN_H + GAP); }

  /** The first line after the species block: 2 for a random species (one filter line), 4 for a concrete one (three suggestions). */
  private int pkNext() { return pkRandom ? 2 : 4; }

  private static String nice(String id) {
    String s = id.substring(id.indexOf(':') + 1).replace('_', ' ');
    return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  private List<String> species() {
    if (speciesIds == null) {
      try {
        speciesIds = com.zianblk.zianutilities.neoforge.pase.PaseMons.speciesIds();
      } catch (RuntimeException | LinkageError unavailable) {
        speciesIds = List.of();
      }
    }
    return speciesIds;
  }

  /** {label, tip} of the lines of the Pokémon form, indexed by line number (null = the line has no label). */
  private String[][] pkLabels() {
    String[][] lines = new String[pkNext() + 5][];
    lines[0] = new String[] {Tr.s("zianutilities.pase.editor.pk_label_species", "Especie"), Tr.s("zianutilities.pase.editor.pk_mode_tip", "Aleatoria: el servidor sortea la especie entre las que cumplan los filtros. Concreta: una especie que eliges. Clic para cambiar")};
    if (pkRandom) lines[1] = new String[] {Tr.s("zianutilities.pase.editor.pk_label_legend", "Legendario"), Tr.s("zianutilities.pase.editor.pk_legend_tip", "Qué especies pueden salir: cualquiera, solo legendarios y míticos, o ninguno. Clic para cambiar")};
    int n = pkNext();
    lines[n] = new String[] {Tr.s("zianutilities.pase.editor.pk_label_shiny", "Shiny y alfa"), Tr.s("zianutilities.pase.editor.pk_shiny_tip", "Si el Pokémon sale shiny. Clic para cambiar")};
    lines[n + 1] = new String[] {Tr.s("zianutilities.pase.editor.pk_label_level", "Nivel"), Tr.s("zianutilities.pase.editor.pk_level_tip", "Nivel del Pokémon (1-100); no pasa del tope de nivel del jugador. Ej.: 30")};
    lines[n + 2] = new String[] {Tr.s("zianutilities.pase.editor.pk_label_iv", "Rango de IV"), Tr.s("zianutilities.pase.editor.pk_iv_tip", "IV mínimo y máximo de cada stat (0-31); cada stat sale al azar dentro del rango. Ej.: 20 y 31")};
    lines[n + 3] = new String[] {Tr.s("zianutilities.pase.editor.pk_label_perfect", "IV perfectos"), Tr.s("zianutilities.pase.editor.pk_perfect_tip", "Cuántos stats salen con 31 como mínimo (0-6); pide un IV máximo de 31. Ej.: 3")};
    return lines;
  }

  private void drawPokemonForm(GuiGraphics g, int px, int py, int pw) {
    str(g, ellipsize(Tr.s("zianutilities.pase.editor.pick_pokemon", "Nuevo Pokémon: especie y filtros"), pw - 94 - 12), px + 6, py + (BTN_H - 8) / 2, ZianTheme.GOLD, new int[] {px, py, px + pw - 94, py + BTN_H});
    String[][] lines = pkLabels();
    for (int i = 0; i < lines.length; i++) {
      if (lines[i] == null) continue;
      int ly = pkLine(i);
      str(g, ellipsize(lines[i][0], 106), px + 6, ly + (BTN_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, ly, px + 114, ly + BTN_H});
    }
  }

  /** Box (canvas coordinates) of the line or row an area tooltip is about: the tooltip goes under it. */
  private int[] tipBox;

  private List<Component> pkTip(int mx, int my) {
    String[][] lines = pkLabels();
    int fx = formX();
    for (int i = 0; i < lines.length; i++) {
      int ly = pkLine(i);
      boolean box = i == pkNext() + 1 ? mx < fx + 60 : i >= pkNext() + 2 ? mx < fx + (i == pkNext() + 2 ? 110 : 50) : false;
      if (lines[i] != null && my >= ly && my < ly + BTN_H && mx >= panelX() && (mx < fx || box)) {
        tipBox = new int[] {panelX(), ly, panelW(), BTN_H};
        return List.of(Component.literal(lines[i][1]));
      }
    }
    return List.of();
  }

  private String legendLabel(int v) {
    return switch (v) {
      case 1 -> Tr.s("zianutilities.pase.editor.pk_legend_only", "Solo legendarios");
      case 2 -> Tr.s("zianutilities.pase.editor.pk_legend_none", "Sin legendarios");
      default -> Tr.s("zianutilities.pase.editor.pk_legend_any", "Cualquiera");
    };
  }

  private String yesNo(boolean v) { return v ? Tr.s("zianutilities.pase.editor.yes", "Sí") : Tr.s("zianutilities.pase.editor.no", "No"); }

  private void pokemonButtons() {
    int fx = formX(), fw = panelX() + panelW() - MARGIN - fx;
    add(new Btn(fx, pkLine(0), 110, pkRandom ? Tr.s("zianutilities.pase.editor.pk_random", "Aleatoria") : Tr.s("zianutilities.pase.editor.pk_fixed", "Concreta"), false, true, () -> {
      pkRandom = !pkRandom;
      rebuildWidgets();
    }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.pk_mode_tip", "Aleatoria: el servidor sortea la especie entre las que cumplan los filtros. Concreta: una especie que eliges. Clic para cambiar")))));
    pkSpeciesBox = null;
    if (!pkRandom) {
      pkSpeciesBox = formBox(fx + 114, pkLine(0), fw - 114, 64, pkSpecies, t -> {
        pkSpecies = t;
        showPkSuggestions();
      }, false);
      pkSpeciesBox.setHint(Component.literal(Tr.s("zianutilities.pase.editor.pk_species_hint", "Escribe parte del nombre, ej.: pika")));
      setInitialFocus(pkSpeciesBox);
    } else {
      add(new Btn(fx, pkLine(1), 220, legendLabel(pkLegend), false, true, () -> {
        pkLegend = (pkLegend + 1) % 3;
        rebuildWidgets();
      }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.pk_legend_tip", "Qué especies pueden salir: cualquiera, solo legendarios y míticos, o ninguno. Clic para cambiar")))));
    }
    int n = pkNext();
    add(new Btn(fx, pkLine(n), 108, Tr.s("zianutilities.pase.editor.pk_shiny", "Shiny: %s", yesNo(pkShiny)), pkShiny, true, () -> {
      pkShiny = !pkShiny;
      rebuildWidgets();
    }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.pk_shiny_tip", "Si el Pokémon sale shiny. Clic para cambiar")))));
    add(new Btn(fx + 112, pkLine(n), 108, Tr.s("zianutilities.pase.editor.pk_alpha", "Alfa: %s", yesNo(pkAlpha)), pkAlpha, true, () -> {
      pkAlpha = !pkAlpha;
      rebuildWidgets();
    }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.pk_alpha_tip", "Si el Pokémon sale alfa. Clic para cambiar")))));
    formBox(fx, pkLine(n + 1), 60, 3, pkLevel, t -> pkLevel = t, true);
    EditBox min = formBox(fx, pkLine(n + 2), 50, 2, pkIvMin, t -> pkIvMin = t, true);
    min.setHint(Component.literal(Tr.s("zianutilities.pase.editor.pk_iv_min_hint", "mín")));
    EditBox max = formBox(fx + 56, pkLine(n + 2), 50, 2, pkIvMax, t -> pkIvMax = t, true);
    max.setHint(Component.literal(Tr.s("zianutilities.pase.editor.pk_iv_max_hint", "máx")));
    formBox(fx, pkLine(n + 3), 50, 1, pkPerfect, t -> pkPerfect = t, true);
    add(new Btn(fx, pkLine(n + 4), 120, rd != null ? Tr.s("zianutilities.pase.editor.pk_to_list", "Añadir a la lista") : Tr.s("zianutilities.pase.editor.add_confirm", "Añadir"), true, true, this::submitPokemon, null));
    showPkSuggestions();
  }

  /** Up to three species that contain what was typed (the ones that start with it first); a click puts one in the box. */
  private void showPkSuggestions() {
    for (AbstractButton b : suggestions) removeWidget(b);
    suggestions.clear();
    if (mode != Mode.POKEMON || pkRandom) return;
    String q = pkSpecies.trim().toLowerCase(Locale.ROOT);
    if (q.isEmpty()) return;
    List<String> starts = new ArrayList<>(), contains = new ArrayList<>();
    for (String id : species()) {
      String bare = id.substring(id.indexOf(':') + 1);
      if (id.equals(q) || bare.equals(q)) continue;
      if (bare.startsWith(q)) starts.add(id);
      else if (id.contains(q)) contains.add(id);
    }
    starts.addAll(contains);
    int fx = formX(), fw = panelX() + panelW() - MARGIN - fx;
    for (int i = 0; i < Math.min(3, starts.size()); i++) {
      String id = starts.get(i);
      Btn b = new Btn(fx, pkLine(1 + i), fw, nice(id) + " · " + id, false, true, () -> {
        pkSpecies = id;
        pkSpeciesBox.setValue(id);
        setFocused(pkSpeciesBox);
      }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.suggest_tip", "Clic para usar esta sugerencia"))));
      suggestions.add(b);
      addRenderableWidget(b);
    }
  }

  private String pkRangeError(long level, long min, long max, long perfect) {
    if (level < 1 || level > 100) return Tr.s("zianutilities.pase.editor.number_range_ex", "Escribe un número entre %s y %s (por ejemplo %s)", num(1), num(100), num(30));
    if (min < 0 || min > 31 || max < 0 || max > 31) return Tr.s("zianutilities.pase.editor.number_range_ex", "Escribe un número entre %s y %s (por ejemplo %s)", num(0), num(31), num(31));
    if (min > max) return Tr.s("zianutilities.pase.editor.pk_iv_order", "El IV mínimo no puede ser mayor que el máximo");
    if (perfect < 0 || perfect > 6) return Tr.s("zianutilities.pase.editor.number_range_ex", "Escribe un número entre %s y %s (por ejemplo %s)", num(0), num(6), num(0));
    if (perfect > 0 && max < 31) return Tr.s("zianutilities.pase.editor.pk_perfect_conflict", "Los IV perfectos piden un IV máximo de 31");
    if (!pkRandom && pkSpecies.isBlank()) return Tr.s("zianutilities.pase.editor.pk_need_species", "Escribe la especie o elige «Aleatoria»");
    return null;
  }

  private void submitPokemon() {
    long level = digits(pkLevel, -1), min = digits(pkIvMin, -1), max = digits(pkIvMax, -1), perfect = digits(pkPerfect, -1);
    String bad = pkRangeError(level, min, max, perfect);
    if (bad != null) {
      localNotice = bad;
      rebuildWidgets();
      return;
    }
    JsonObject o = new JsonObject();
    o.addProperty("type", "pokemon");
    if (!pkRandom) o.addProperty("species", pkSpecies.trim().toLowerCase(Locale.ROOT));
    o.addProperty("legendary", pkRandom ? new String[] {"any", "only", "none"}[pkLegend] : "any");
    o.addProperty("level", level);
    o.addProperty("shiny", pkShiny);
    o.addProperty("alpha", pkAlpha);
    if (min > 0) o.addProperty("iv_min", min);
    if (max < 31) o.addProperty("iv_max", max);
    if (perfect > 0) o.addProperty("min_perfect_ivs", perfect);
    addJson(o.toString(), 10);
  }

  /** A one-line text of a reward given as the season file writes it (the editor's rows and the options of a random prize). */
  private String describeJson(JsonObject o) {
    String type = o.has("type") ? o.get("type").getAsString() : "";
    switch (type) {
      case "item" -> {
        String id = o.get("item").getAsString();
        ItemStack s = RewardIcons.item(id);
        return (s.isEmpty() ? nice(id) : s.getHoverName().getString()) + (o.has("count") && o.get("count").getAsInt() > 1 ? " x" + num(o.get("count").getAsInt()) : "");
      }
      case "coins" -> {
        ItemStack coin = coinStack(o.get("currency").getAsString());
        return num(o.get("amount").getAsLong()) + " " + (coin.isEmpty() ? nice(o.get("currency").getAsString()) : coin.getHoverName().getString());
      }
      case "command" -> {
        return Tr.s("zianutilities.pase.editor.command_row", "Comando: /%s", o.get("command").getAsString());
      }
      case "pokemon" -> {
        return pokemonSummary(o);
      }
      default -> {
        return type;
      }
    }
  }

  private String pokemonSummary(JsonObject o) {
    List<String> parts = new ArrayList<>();
    parts.add(o.has("species") ? Tr.s("zianutilities.pase.editor.pokemon_row", "Pokémon: %s", nice(o.get("species").getAsString())) : Tr.s("zianutilities.pase.editor.pokemon_any", "Pokémon aleatorio"));
    String legend = o.has("legendary") ? o.get("legendary").getAsString() : "any";
    if (legend.equals("only")) parts.add(legendLabel(1));
    else if (legend.equals("none")) parts.add(legendLabel(2));
    parts.add(Tr.s("zianutilities.pase.editor.pk_level", "Nv %s", o.has("level") ? o.get("level").getAsInt() : 1));
    if (o.has("shiny") && o.get("shiny").getAsBoolean()) parts.add("Shiny");
    if (o.has("alpha") && o.get("alpha").getAsBoolean()) parts.add(Tr.s("zianutilities.pase.editor.pk_alpha_short", "Alfa"));
    int min = o.has("iv_min") ? o.get("iv_min").getAsInt() : 0, max = o.has("iv_max") ? o.get("iv_max").getAsInt() : 31;
    if (o.has("ivs")) parts.add(Tr.s("zianutilities.pase.editor.pk_iv_fixed", "IV %s", o.get("ivs").getAsInt()));
    else if (min > 0 || max < 31) parts.add(Tr.s("zianutilities.pase.editor.pk_iv_range", "IV %s-%s", min, max));
    if (o.has("min_perfect_ivs")) parts.add(Tr.s("zianutilities.pase.editor.pk_perfect", "%s IV perfectos mín.", o.get("min_perfect_ivs").getAsInt()));
    return String.join(" · ", parts);
  }

  private static JsonObject parseObject(String text) {
    try {
      return JsonParser.parseString(text).getAsJsonObject();
    } catch (RuntimeException broken) {
      return null;
    }
  }

  /** What the row shows for a Pokémon or random reward: the server sends it as light JSON. */
  private String rowSummary(RowView r) {
    JsonObject o = parseObject(r.text());
    try {
      if (o == null) return r.text();
      if (r.kind() == PaseEditorNetwork.POKEMON) return pokemonSummary(o);
      return Tr.s("zianutilities.pase.editor.random_row", "Premio aleatorio · %s opciones", o.getAsJsonArray("table").size());
    } catch (RuntimeException broken) {
      return r.text();
    }
  }

  private static String percent(long weight, long total) {
    double pct = com.zianblk.zianutilities.core.config.WeightedList.percent(weight, total);
    String s = String.format(Locale.ROOT, pct < 10 && pct != Math.rint(pct) ? "%.1f" : "%.0f", pct);
    String lang = Minecraft.getInstance().options.languageCode;
    return lang != null && lang.toLowerCase(Locale.ROOT).startsWith("es") ? s.replace('.', ',') : s;
  }

  /** The options of a random reward with their chance, as tooltip lines. */
  private List<Component> randomTip(JsonArray table) {
    List<Component> tip = new ArrayList<>();
    tip.add(Component.literal(Tr.s("zianutilities.pase.editor.random_tip_head", "Premio aleatorio: el servidor sortea una opción al reclamar")));
    long total = 0;
    for (var e : table) total += e.getAsJsonObject().get("weight").getAsLong();
    for (var e : table) {
      JsonObject entry = e.getAsJsonObject();
      tip.add(Component.literal(Tr.s("zianutilities.pase.ui.random_chance", "  %s %% · %s", percent(entry.get("weight").getAsLong(), total), describeJson(entry.getAsJsonObject("reward")))).withStyle(net.minecraft.ChatFormatting.GRAY));
    }
    return tip;
  }

  private void draftButtons() {
    int px = panelX(), pw = panelW(), y = rowsY();
    for (int i = 0; i < rd.size(); i++) {
      int idx = i, by = y + i * ROW_STEP + (ROW_H - BTN_H) / 2, remove = px + pw - MARGIN - 18, plus = remove - GAP - 18, box = plus - GAP - 110, minus = box - GAP - 18;
      add(new Btn(remove, by, 18, "✕", false, true, () -> {
        rd.remove(idx);
        rdWeights.remove(idx);
        rebuildWidgets();
      }, List.of(Component.literal(Tr.s("zianutilities.pase.editor.remove", "Quitar de la lista")))));
      add(new Btn(plus, by, 18, "+", false, true, () -> {
        rdWeights.set(idx, Math.min(1_000_000, rdWeights.get(idx) + (hasShiftDown() ? 10 : 1)));
        rebuildWidgets();
      }, null));
      long total = 0;
      for (int w : rdWeights) total += w;
      add(new Btn(box, by, 110, Tr.s("zianutilities.pase.editor.random_weight", "Peso %s · %s %%", num(rdWeights.get(i)), percent(rdWeights.get(i), total)), false, true, () -> {},
          List.of(Component.literal(Tr.s("zianutilities.pase.editor.random_weight_tip", "Peso en el sorteo y probabilidad de esta opción. Con Mayús los botones + y - suman 10")))));
      add(new Btn(minus, by, 18, "-", false, rdWeights.get(i) > 1, () -> {
        rdWeights.set(idx, Math.max(1, rdWeights.get(idx) - (hasShiftDown() ? 10 : 1)));
        rebuildWidgets();
      }, null));
    }
  }

  private void drawDraft(GuiGraphics g, int px, int pw) {
    if (rd.isEmpty()) {
      String empty = Tr.s("zianutilities.pase.editor.random_empty", "Añade las opciones del sorteo con los botones de abajo (ítem, moneda, comando o Pokémon)");
      str(g, ellipsize(empty, pw - 12), px + 6, rowsY() + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, rowsY(), px + pw, rowsY() + ROW_H});
    }
    int nameRight = px + pw - MARGIN - 18 - GAP - 18 - GAP - 110 - GAP - 18 - GAP;
    for (int i = 0; i < rd.size(); i++) {
      int ry = rowsY() + i * ROW_STEP;
      g.fill(px, ry, px + pw, ry + ROW_H, ZianTheme.BUTTON_GOLD);
      g.renderOutline(px, ry, pw, ROW_H, ZianTheme.GOLD_DARK);
      ItemStack icon = draftIcon(rd.get(i));
      if (!icon.isEmpty()) g.renderItem(icon, px + 4, ry + (ROW_H - 16) / 2);
      str(g, ellipsize(describeJson(rd.get(i)), nameRight - px - 28), px + 26, ry + (ROW_H - 8) / 2, ZianTheme.TEXT, new int[] {px + 24, ry, nameRight, ry + ROW_H});
    }
  }

  private ItemStack draftIcon(JsonObject o) {
    return switch (o.get("type").getAsString()) {
      case "item" -> RewardIcons.item(o.get("item").getAsString());
      case "coins" -> coinStack(o.get("currency").getAsString());
      case "command" -> RewardIcons.command();
      default -> RewardIcons.pokemon().isEmpty() ? new ItemStack(Items.EGG) : RewardIcons.pokemon();
    };
  }

  private void submitRandom() {
    JsonArray table = new JsonArray();
    for (int i = 0; i < rd.size(); i++) {
      JsonObject entry = new JsonObject();
      entry.addProperty("weight", rdWeights.get(i));
      entry.add("reward", rd.get(i));
      table.add(entry);
    }
    JsonObject o = new JsonObject();
    o.addProperty("type", "random");
    o.add("table", table);
    localNotice = null;
    submitting = true;
    act(PaseEditorNetwork.ADD, 0, 10, o.toString());
  }

  // ---------------------------------------------------------------- adding

  private void addHand() {
    var player = Minecraft.getInstance().player;
    ItemStack held = player == null ? ItemStack.EMPTY : player.getMainHandItem();
    if (held.isEmpty()) {
      localNotice = Tr.s("zianutilities.pase.editor.hold_item", "Sostén en la mano el ítem que quieras añadir");
      return;
    }
    String components = RewardStacks.components(held, Minecraft.getInstance().level.registryAccess());
    if (components != null && components.length() > 6000) {
      localNotice = Tr.s("zianutilities.pase.editor.too_big", "Ese ítem lleva demasiados datos para guardarlo como recompensa");
      return;
    }
    addJson(itemJson(BuiltInRegistries.ITEM.getKey(held.getItem()).toString(), Math.min(held.getCount(), 6400), components), 10);
  }

  private static String itemJson(String id, int count, String components) {
    JsonObject o = new JsonObject();
    o.addProperty("type", "item");
    o.addProperty("item", id);
    o.addProperty("count", count);
    if (components != null) o.addProperty("components", components);
    return o.toString();
  }

  private static String coinJson(String currency) {
    JsonObject o = new JsonObject();
    o.addProperty("type", "coins");
    o.addProperty("currency", currency);
    o.addProperty("amount", 10);
    return o.toString();
  }

  private static String commandJson(String command) {
    JsonObject o = new JsonObject();
    o.addProperty("type", "command");
    o.addProperty("command", command);
    return o.toString();
  }

  private void addJson(String json, int lootWeight) {
    if (rd != null) {
      if (rd.size() >= com.zianblk.zianutilities.core.pase.PaseReward.MAX_TABLE) {
        localNotice = Tr.s("zianutilities.pase.editor.random_full", "Un premio aleatorio admite como mucho %s opciones", com.zianblk.zianutilities.core.pase.PaseReward.MAX_TABLE);
      } else {
        rd.add(parseObject(json));
        rdWeights.add(10);
        localNotice = null;
      }
      mode = Mode.NONE;
      rebuildWidgets();
      return;
    }
    mode = Mode.NONE;
    rebuildWidgets();
    act(PaseEditorNetwork.ADD, 0, lootWeight, json);
  }

  private static ItemStack coinStack(String coin) {
    var id = ResourceLocation.tryParse(coin);
    return new ItemStack(id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id));
  }

  // ---------------------------------------------------------------- input

  @Override
  protected boolean canvasMouseScrolled(double x, double y, double dx, double dy) {
    if (mode == Mode.COIN || mode == Mode.COMMAND) return true;
    if (levels() && mode == Mode.NONE && x < left() + SIDE_W + MARGIN / 2.0) {
      int max = Math.max(0, state.levelCap() - VISIBLE_LEVELS);
      levelScroll = Math.max(0, Math.min(max, levelScroll - (int) Math.signum(dy) * 3));
      rebuildWidgets();
    } else scroll(dy < 0 ? 1 : -1);
    return true;
  }

  /** A number being typed is sent when the player clicks anywhere else (Save included), not only with Enter: nobody loses what they typed. */
  @Override
  protected boolean canvasMouseClicked(double x, double y, int button) {
    if (editRow >= 0 && numBox != null && !(x >= numBox.getX() && x < numBox.getX() + numBox.getWidth() && y >= numBox.getY() && y < numBox.getY() + numBox.getHeight())) commitNumber();
    return super.canvasMouseClicked(x, y, button);
  }

  @Override
  public boolean keyPressed(int key, int scan, int modifiers) {
    if (key == 256 && editRow >= 0) {
      editRow = -1;
      localNotice = null;
      rebuildWidgets();
      return true;
    }
    if ((key == 257 || key == 335) && getFocused() != null) {
      if (editRow >= 0 && getFocused() == numBox) {
        commitNumber();
        return true;
      }
      if (getFocused() == gotoBox && gotoBox != null) {
        goTo();
        return true;
      }
    }
    if (key == 256 && mode != Mode.NONE) {
      open(Mode.NONE);
      return true;
    }
    return super.keyPressed(key, scan, modifiers);
  }

  @Override
  public void removed() {
    PaseEditorNetwork.send(state.session(), PaseEditorNetwork.CLOSE, 0, 0, 0, 0, "");
  }

  @Override
  public boolean isPauseScreen() { return false; }

  // ---------------------------------------------------------------- layout debug

  private record TextRect(String text, int x, int y, int w, int h, int[] box) {}

  private final List<TextRect> rects = new ArrayList<>();
  private final java.util.Set<String> reported = new java.util.HashSet<>();

  private void str(GuiGraphics g, String text, int x, int y, int color, int[] box) {
    g.drawString(font, text, x, y, color);
    if (DEBUG_LAYOUT && !text.isBlank()) rects.add(new TextRect(text, x, y, font.width(text), 8, box));
  }

  private String ellipsize(String text, int w) {
    if (font.width(text) <= w) return text;
    return font.plainSubstrByWidth(text, Math.max(1, w - font.width("…"))) + "…";
  }

  /** Same rule as the pass screen: texts must not overlap, leave their box, or come within 2 px of its edge (accents rise 2 px). */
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
    if (reported.add(key)) org.slf4j.LoggerFactory.getLogger("ZianUtilities/PaseEditorScreen").error("ZIAN-LAYOUT-OVERLAP {} '{}' [{},{} {}x{}]{}", why, a.text(), a.x(), a.y(), a.w(), a.h(),
        b == null ? "" : " con '" + b.text() + "' [" + b.x() + "," + b.y() + " " + b.w() + "x" + b.h() + "]");
  }

  // ---------------------------------------------------------------- drawing

  @Override
  public void renderBackground(GuiGraphics g, int mx, int my, float partial) {}

  private static String num(long n) {
    String s = String.format(Locale.ROOT, "%,d", n);
    String lang = Minecraft.getInstance().options.languageCode;
    return lang != null && lang.toLowerCase(Locale.ROOT).startsWith("es") ? s.replace(',', '.') : s;
  }

  private static boolean has(String text) { return text != null && !text.isEmpty(); }

  @Override
  protected void renderCanvas(GuiGraphics g, int mx, int my, float partial) {
    g.fill(0, 0, width, height, ZianTheme.PANEL);
    int x = left(), w = cw(), hy = headY();
    int room = w - 64 - 80 - 76 - 3 * GAP;
    String title = cal() ? Tr.s("zianutilities.calendar.editor.title", "Editor del Diario del entrenador") : !state.active() ? Tr.s("zianutilities.pase.editor.title_off", "Editor del pase · apagado") : groupM() ? Tr.s("zianutilities.pase.editor.title_pase", "Editor del pase · %s", state.seasonId()) : Tr.s("zianutilities.pase.editor.title_season", "Editor de premios · %s", state.seasonId());
    str(g, ellipsize(title, room - 6), x + 2, hy + (BTN_H - 8) / 2, ZianTheme.GOLD, new int[] {x, hy, x + room, hy + BTN_H});
    drawNotice(g, x, w);
    int px = panelX(), pw = panelW(), py = mainY();
    List<Component> tip = List.of();
    tipBox = null;
    ItemStack tipStack = ItemStack.EMPTY;
    if (mode == Mode.NONE) {
      drawPanelHead(g, px, py, pw);
      List<RowView> rows = groupM() || rd != null ? List.of() : rows();
      if (groupM()) tip = drawMissionArea(g, mx, my, px, pw);
      else if (rd != null) drawDraft(g, px, pw);
      else if (rows.isEmpty()) {
        String empty = Tr.s("zianutilities.pase.editor.empty", "Sin recompensas aquí; añade una con los botones de abajo");
        str(g, ellipsize(empty, pw - 12), px + 6, rowsY() + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, rowsY(), px + pw, rowsY() + ROW_H});
      }
      for (int i = rowScroll; i < rows.size() && i < rowScroll + visibleRows(); i++) {
        int ry = rowsY() + (i - rowScroll) * ROW_STEP;
        RowView r = rows.get(i);
        Geo geo = geo(r, px, pw);
        boolean bad = has(r.problem());
        g.fill(px, ry, px + pw, ry + ROW_H, ZianTheme.BUTTON_GOLD);
        g.renderOutline(px, ry, pw, ROW_H, bad ? RED : ZianTheme.GOLD_DARK);
        ItemStack icon = r.kind() == PaseEditorNetwork.COINS ? coinStack(r.text()) : iconOf(r);
        if (!icon.isEmpty()) g.renderItem(icon, px + 4, ry + (ROW_H - 16) / 2);
        String name = rowName(r);
        str(g, ellipsize(name, geo.nameRight - GAP - px - 28), px + 26, ry + (ROW_H - 8) / 2, bad ? RED : ZianTheme.TEXT, new int[] {px + 24, ry, geo.nameRight - GAP + 2, ry + ROW_H});
        if (mx >= px && mx < geo.nameRight && my >= ry && my < ry + ROW_H) {
          tipBox = new int[] {px, ry, pw, ROW_H};
          if (bad) tip = List.of(Tr.dec(r.problem()), Component.literal(r.text()).withStyle(net.minecraft.ChatFormatting.GRAY));
          else if (r.kind() == PaseEditorNetwork.RANDOM && parseObject(r.text()) != null && parseObject(r.text()).has("table")) tip = randomTip(parseObject(r.text()).getAsJsonArray("table"));
          else if (!r.stack().isEmpty()) tipStack = r.stack();
          else tip = List.of(Component.literal(name));
        }
      }
    } else {
      drawPickerHead(g, px, py, pw);
      if (mode == Mode.MADD || mode == Mode.MEDIT) tip = formTip(mx, my);
      else if (mode == Mode.POKEMON) tip = pkTip(mx, my);
      else if (mode == Mode.COMMAND) tip = cmdTip(mx, my);
    }
    super.renderCanvas(g, mx, my, partial);
    /* The hint is drawn here because the box hides its own while it has the focus, which is the normal state of this one. */
    if (gotoBox != null && levels() && gotoBox.getValue().isEmpty())
      g.drawString(font, (tab == 6 ? Tr.s("zianutilities.calendar.editor.goto", "Ir al día…") : Tr.s("zianutilities.pase.editor.goto", "Ir al nivel…")), gotoBox.getX() + 4, gotoBox.getY() + (BTN_H - 8) / 2, ZianTheme.TEXT_DISABLED);
    for (AbstractButton b : results) if (b instanceof ItemBtn ib && ib.isHovered()) tipStack = ib.stack;
    if (tip.isEmpty() && tipStack.isEmpty() && font.width(noticeFull) > cw() - 12 && my >= noticeY() && my < noticeY() + BTN_H && mx >= left() && mx < left() + cw()) tip = List.of(Component.literal(noticeFull));
    if (!tipStack.isEmpty()) queueItemTooltip(tipStack);
    else if (!tip.isEmpty()) {
      if (tipBox == null) queueTooltip(tip);
      else queueTooltip(tip, tipBox[0], tipBox[1], tipBox[2], tipBox[3]);
    }
    checkLayout();
  }

  private String rowName(RowView r) {
    return switch (r.kind()) {
      case PaseEditorNetwork.ITEM -> iconOf(r).isEmpty() ? r.text() : iconOf(r).getHoverName().getString();
      case PaseEditorNetwork.COINS -> {
        ItemStack coin = coinStack(r.text());
        yield coin.isEmpty() ? r.text() : coin.getHoverName().getString();
      }
      case PaseEditorNetwork.COMMAND -> Tr.s("zianutilities.pase.editor.command_row", "Comando: /%s", r.text());
      default -> rowSummary(r);
    };
  }

  /** The settings rows (the missions are buttons that draw themselves); returns the tooltip of the row under the mouse. */
  private List<Component> drawMissionArea(GuiGraphics g, int mx, int my, int px, int pw) {
    List<Component> tip = List.of();
    if (tab != 5 && tab != 7) {
      if (mrows().isEmpty()) {
        String empty = Tr.s("zianutilities.pase.editor.empty_missions", "Sin misiones aquí; añade una con el botón de abajo");
        str(g, ellipsize(empty, pw - 12), px + 6, rowsY() + (ROW_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, rowsY(), px + pw, rowsY() + ROW_H});
      }
      return tip;
    }
    List<SRow> rows = settingRows();
    int right = px + pw - MARGIN - SET_W - GAP - 24 - GAP;
    for (int i = rowScroll; i < rows.size() && i < rowScroll + visibleRows(); i++) {
      int ry = rowsY() + (i - rowScroll) * ROW_STEP;
      SRow r = rows.get(i);
      boolean bad = has(r.problem);
      g.fill(px, ry, px + pw, ry + ROW_H, ZianTheme.BUTTON_GOLD);
      g.renderOutline(px, ry, pw, ROW_H, bad ? RED : ZianTheme.GOLD_DARK);
      str(g, ellipsize(r.label, right - px - 2 * MARGIN), px + MARGIN + 2, ry + (ROW_H - 8) / 2, bad ? RED : ZianTheme.TEXT, new int[] {px + MARGIN, ry, right, ry + ROW_H});
      if (mx >= px && mx < right && my >= ry && my < ry + ROW_H) tipBox = new int[] {px, ry, pw, ROW_H};
      if (mx >= px && mx < right && my >= ry && my < ry + ROW_H) tip = bad ? List.of(Tr.dec(r.problem)) : List.of(Component.literal(r.tip));
    }
    return tip;
  }

  private void drawPanelHead(GuiGraphics g, int px, int py, int pw) {
    String what;
    if (tab == 3) what = Tr.s("zianutilities.pase.editor.head_daily", "Misiones diarias · en el pool: %s · disponibles: %s · por día: %s", num(mv().daily().size()), num(mv().eligibleDaily()), num(mv().perDay()));
    else if (tab == 4) what = Tr.s("zianutilities.pase.editor.head_weekly", "Retos semanales · en el pool: %s · disponibles: %s · por semana: %s", num(mv().weekly().size()), num(mv().eligibleWeekly()), num(mv().perWeek()));
    else if (tab == 7) what = Tr.s("zianutilities.calendar.editor.head_settings", "Ajustes del Diario del entrenador · valen desde que guardes");
    else if (tab == 6) what = Tr.s("zianutilities.calendar.editor.head_day", "Día %s%s · %s de 4", level, state.cal().bigDays().contains(level) ? " ★" : "", rows().size());
    else if (tab == 5) what = state.active() ? Tr.s("zianutilities.pase.editor.head_settings", "Ajustes de misiones y reinicios · el pool y los topes cuentan desde el próximo sorteo")
        : Tr.s("zianutilities.pase.editor.head_settings_off", "Ajustes · el resto de pestañas se activa con el pase");
    else if (rd != null) what = Tr.s("zianutilities.pase.editor.head_random", "Premio aleatorio · nivel %s · opciones: %s de %s", level, rd.size(), com.zianblk.zianutilities.core.pase.PaseReward.MAX_TABLE);
    else if (loot()) what = Tr.s("zianutilities.pase.editor.head_loot", "Sorteo de los niveles extra · intervalo: %s · entradas: %s", state.extraEvery(), num(state.loot().size()));
    else if (tab == 0) what = Tr.s("zianutilities.pase.editor.head_free", "Nivel %s · pista gratis · %s de 4", level, rows().size());
    else what = Tr.s("zianutilities.pase.editor.head_premium", "Nivel %s · pista premium · %s de 4", level, rows().size());
    int headW = cal() && rd == null ? pw - 94 - GAP : pw;
    str(g, ellipsize(what, headW - 12), px + 6, py + (BTN_H - 8) / 2, ZianTheme.GOLD, new int[] {px, py, px + headW, py + BTN_H});
  }

  private void drawForm(GuiGraphics g, int px, int py, int pw) {
    String title = mode == Mode.MADD ? (tab == 4 ? Tr.s("zianutilities.pase.editor.form_new_challenge", "Nuevo reto") : Tr.s("zianutilities.pase.editor.form_new", "Nueva misión")) : Tr.s("zianutilities.pase.editor.form_edit", "Editar misión %s", fId);
    str(g, ellipsize(title, pw - 94 - 12), px + 6, py + (BTN_H - 8) / 2, ZianTheme.GOLD, new int[] {px, py, px + pw - 94, py + BTN_H});
    String[] labels = {Tr.s("zianutilities.pase.editor.form_id", "Id"), Tr.s("zianutilities.pase.editor.form_type", "Tipo"), Tr.s("zianutilities.pase.editor.form_dim", "Dimensión"),
        Tr.s("zianutilities.pase.editor.form_filter", "Filtro"), Tr.s("zianutilities.pase.editor.form_name", "Nombre"), targetLabel(fType),
        Tr.s("zianutilities.pase.editor.form_xp", "XP"), Tr.s("zianutilities.pase.editor.form_weight", "Peso")};
    for (int i = 0; i < (mode == Mode.MADD ? 8 : 5); i++) {
      int ly = formLine(i);
      str(g, ellipsize(labels[i], 106), px + 6, ly + (BTN_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, ly, px + 114, ly + BTN_H});
    }
  }

  private void drawPickerHead(GuiGraphics g, int px, int py, int pw) {
    if (mode == Mode.MADD || mode == Mode.MEDIT) {
      drawForm(g, px, py, pw);
      return;
    }
    if (mode == Mode.POKEMON) {
      drawPokemonForm(g, px, py, pw);
      return;
    }
    String title;
    if (mode == Mode.ITEM) title = Tr.s("zianutilities.pase.editor.pick_item", "Elige un ítem (de cualquier mod) · resultados: %s", num(matches.size()));
    else if (mode == Mode.COIN) title = Tr.s("zianutilities.pase.editor.pick_coin", "Elige una moneda de AveCoins");
    else if (mode == Mode.POKEMON) title = Tr.s("zianutilities.pase.editor.pick_pokemon", "Nuevo Pokémon: especie y filtros");
    else if (mode == Mode.ALLOWED) title = Tr.s("zianutilities.pase.editor.allowed_title", "Comandos permitidos (%s)", num(state.commands().size()));
    else title = Tr.s("zianutilities.pase.editor.pick_command", "Escribe el comando");
    str(g, ellipsize(title, pw - 94 - 12), px + 6, py + (BTN_H - 8) / 2, ZianTheme.GOLD, new int[] {px, py, px + pw - 94, py + BTN_H});
    if (mode == Mode.COMMAND) {
      String hint;
      if (state.op4() || FORCE_COMMAND) hint = Tr.s("zianutilities.pase.editor.command_note", "Solo se aceptan comandos de config/zianutilities-pase-commands.json");
      else hint = Tr.s("zianutilities.pase.editor.command_op4", "Los comandos exigen OP de nivel 4");
      int hy = rowsY() + 2 * (BTN_H + GAP);
      str(g, ellipsize(hint, pw - 12), px + 6, hy + (BTN_H - 8) / 2, ZianTheme.TEXT_MUTED, new int[] {px, hy, px + pw, hy + BTN_H});
      int ey = rowsY() + 3 * (BTN_H + GAP);
      str(g, ellipsize(Tr.s("zianutilities.pase.editor.examples", "Ejemplos (clic para usar uno; {player} es el jugador que recibe el premio)"), pw - 12), px + 6, ey + (BTN_H - 8) / 2, ZianTheme.GOLD, new int[] {px, ey, px + pw, ey + BTN_H});
    }
  }

  /** The whole notice, shown as a tooltip when the bar had to cut it. */
  private String noticeFull = "";

  private void drawNotice(GuiGraphics g, int x, int w) {
    int y = noticeY();
    String text;
    int color;
    int invalid = mtab() ? mv().invalid() : state.invalid();
    String first = mtab() ? mv().firstProblem() : state.firstProblem();
    if (localNotice != null) {
      text = localNotice;
      color = RED;
    } else if (has(state.notice())) {
      text = Tr.decS(state.notice());
      color = state.ok() ? GREEN : RED;
    } else if (cal() && has(state.cal().problem())) {
      text = Tr.decS(state.cal().problem());
      color = RED;
    } else if (!state.active() && !cal()) {
      text = Tr.s("zianutilities.pase.editor.pass_off_notice", "El pase está apagado: nadie gana XP. Actívalo aquí para editar premios y misiones");
      color = ZianTheme.GOLD_TEXT;
    } else if (invalid > 0) {
      text = Tr.s("zianutilities.pase.editor.invalid", "Corrige para guardar (%s): %s", invalid, Tr.decS(first));
      color = RED;
    } else if (mtab() ? mv().dirty() : state.dirty()) {
      text = Tr.s("zianutilities.pase.editor.dirty", "Hay cambios sin guardar");
      color = ZianTheme.GOLD_TEXT;
    } else if (cal()) {
      text = Tr.s("zianutilities.calendar.editor.hint", "Lo que cambies solo afecta a lo que se reclame desde que guardes");
      color = ZianTheme.TEXT_MUTED;
    } else if (has(mv().unavailable())) {
      text = Tr.s("zianutilities.pase.editor.missions_unavailable", "Las pestañas de misiones no están disponibles: el archivo del pase no se puede editar aquí");
      color = RED;
    } else if (groupM()) {
      text = Tr.s("zianutilities.pase.editor.hint_missions", "Lo sorteado se queda hasta el reinicio, salvo si adelantas la hora o el día");
      color = ZianTheme.TEXT_MUTED;
    } else {
      text = Tr.s("zianutilities.pase.editor.hint", "Lo que cambies solo afecta a lo que se gane desde que guardes");
      color = ZianTheme.TEXT_MUTED;
    }
    g.fill(x, y, x + w, y + BTN_H, ZianTheme.BUTTON);
    g.renderOutline(x, y, w, BTN_H, ZianTheme.GOLD_DARK);
    noticeFull = text;
    str(g, ellipsize(text, w - 12), x + 6, y + (BTN_H - 8) / 2, color, new int[] {x, y, x + w, y + BTN_H});
  }

  // ---------------------------------------------------------------- widgets

  /** Same look as the pass screen button. Its label is checked by the layout debug too. */
  private final class Btn extends AbstractButton {
    private final Runnable action;
    private final boolean gold;
    private final List<Component> tip;

    Btn(int x, int y, int w, String label, boolean gold, boolean enabled, Runnable action, List<Component> tip) {
      super(x, y, w, BTN_H, Component.literal(label));
      this.gold = gold;
      this.action = action;
      this.tip = tip;
      this.active = enabled;
    }

    @Override
    public void onPress() { action.run(); }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }

    @Override
    protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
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

  /** A pickable item: icon, name and id on one row; the button text is the id, so a test can find it. */
  private final class ItemBtn extends AbstractButton {
    final ItemStack stack;
    private final Runnable action;
    private final String id;

    ItemBtn(int x, int y, int w, String id, ItemStack stack, Runnable action) {
      super(x, y, w, ROW_H, Component.literal(id));
      this.id = id;
      this.stack = stack;
      this.action = action;
    }

    @Override
    public void onPress() { action.run(); }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }

    @Override
    protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
      g.fill(getX(), getY(), getX() + width, getY() + height, isHovered ? ZianTheme.BUTTON_HOVER : ZianTheme.BUTTON);
      g.renderOutline(getX(), getY(), width, height, isHovered ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
      if (!stack.isEmpty()) g.renderItem(stack, getX() + 4, getY() + (height - 16) / 2);
      String name = stack.isEmpty() ? "" : stack.getHoverName().getString() + " · ";
      String label = ellipsize(name + id, width - 28 - MARGIN);
      int ty = getY() + (height - 8) / 2;
      g.drawString(font, label, getX() + 26, ty, ZianTheme.TEXT);
      if (DEBUG_LAYOUT) rects.add(new TextRect(label, getX() + 26, ty, font.width(label), 8, new int[] {getX() + 24, getY(), getX() + width, getY() + height}));
    }
  }

  /** A mission row: its text on the left of the row, red when the server found a problem in it; clicking it opens the editing form. */
  private final class NameBtn extends AbstractButton {
    private final Runnable action;
    private final boolean bad;
    private final List<Component> tip;

    NameBtn(int x, int y, int w, String label, boolean bad, Runnable action, List<Component> tip) {
      super(x, y, w, ROW_H, Component.literal(label));
      this.bad = bad;
      this.action = action;
      this.tip = tip;
    }

    @Override
    public void onPress() { action.run(); }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }

    @Override
    protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
      g.fill(getX(), getY(), getX() + width, getY() + height, isHovered ? ZianTheme.BUTTON_HOVER : ZianTheme.BUTTON_GOLD);
      g.renderOutline(getX(), getY(), width, height, bad ? RED : isHovered ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
      String label = ellipsize(getMessage().getString(), width - 2 * MARGIN);
      int tx = getX() + MARGIN, ty = getY() + (height - 8) / 2;
      g.drawString(font, label, tx, ty, bad ? RED : ZianTheme.TEXT);
      if (DEBUG_LAYOUT) rects.add(new TextRect(label, tx, ty, font.width(label), 8, new int[] {getX(), getY(), getX() + width, getY() + height}));
      if (isHovered && tip != null) queueTooltip(tip, getX(), getY(), width, height);
    }
  }
}
