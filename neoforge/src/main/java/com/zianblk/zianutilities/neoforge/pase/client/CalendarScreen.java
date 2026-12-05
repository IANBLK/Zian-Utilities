package com.zianblk.zianutilities.neoforge.pase.client;

import com.zianblk.zianutilities.core.pase.CalendarEngine.SlotState;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Kind;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Reward;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.client.ResponsiveScreen;
import com.zianblk.zianutilities.neoforge.client.ZianTheme;
import com.zianblk.zianutilities.neoforge.pase.CalendarNetwork;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The connection calendar: a 7x4 grid of days with their state, the next-prize countdown and the claim button. It only draws what the server sent. */
public final class CalendarScreen extends ResponsiveScreen {
  /* The grid is 536 px wide whatever the screen: 7 cells of 72 px. Spare screen stays outside it. */
  static final int VIEW_W = 548, VIEW_H = 472, MARGIN = 6, HEAD_H = 26, GAP = 4, PAD = 4, CELL_H = 90, BTN_H = 18, CLAIM_W = 190;
  private static final int GREEN = 0xFF88D5AD, ORANGE = 0xFFE8A33D, CLAIMED_SCRIM = 0x66000000;

  private CalendarNetwork.State state;
  private long received = System.nanoTime();
  private int ticks;
  private static final int CLAIMED_FILL = 0xFF2B3A33;

  private CalendarScreen(CalendarNetwork.State state) {
    super(Component.translatableWithFallback("zianutilities.calendar.ui.title", "Diario del entrenador"));
    this.state = state;
  }

  public static void receive(CalendarNetwork.State state) {
    Minecraft mc = Minecraft.getInstance();
    mc.execute(() -> {
      if (state.open()) mc.setScreen(new CalendarScreen(state));
      else if (mc.screen instanceof CalendarScreen old && old.state.session().equals(state.session())) {
        old.state = state;
        old.received = System.nanoTime();
        old.rebuildWidgets();
      }
    });
  }

  private int cw() { return VIEW_W - 2 * MARGIN; }

  private int left() { return (width - cw()) / 2; }

  private int oy() { return Math.max(0, (height - VIEW_H) / 2); }

  private int headY() { return oy() + MARGIN; }

  private int infoY() { return headY() + HEAD_H + MARGIN; }

  private int panelY() { return infoY() + BTN_H + MARGIN; }

  private int cellW() { return (cw() - 2 * PAD - 6 * GAP) / 7; }

  private int panelH() { return 2 * PAD + 4 * CELL_H + 3 * GAP; }

  private int footY() { return panelY() + panelH() + MARGIN; }

  private int cellX(int i) { return left() + PAD + (i % 7) * (cellW() + GAP); }

  private int cellY(int i) { return panelY() + PAD + (i / 7) * (CELL_H + GAP); }

  private void ask(byte kind) { CalendarNetwork.send(state.session(), kind); }

  private boolean pendingOnly() { return !state.canClaim() && state.pending() > 0; }

  @Override
  protected void init() {
    fitViewport(VIEW_W, VIEW_H);
    int x = left(), w = cw();
    addRenderableWidget(new Btn(x + w - 56, headY(), 56, BTN_H, Tr.s("ui.zianutilities.4b0816bbd5e9", "Cerrar"), false, true, this::onClose, List.of()));
    String label;
    boolean enabled = state.canClaim() || pendingOnly();
    List<Component> tip = List.of();
    if (state.canClaim()) label = Tr.s("zianutilities.calendar.ui.claim", "Reclamar premio de hoy");
    else if (pendingOnly()) label = Tr.s("zianutilities.calendar.ui.retry", "Entregar lo pendiente");
    else if (state.completed()) label = Tr.s("zianutilities.calendar.ui.completed", "Calendario completado");
    else if (state.claimedToday()) label = Tr.s("zianutilities.calendar.ui.claimed_today", "Ya reclamado hoy");
    else label = Tr.s(state.minutesLeft() == 1 ? "zianutilities.calendar.ui.need_minutes.one" : "zianutilities.calendar.ui.need_minutes", state.minutesLeft() == 1 ? "Falta 1 min conectado" : "Faltan %s min conectado", PaseScreen.num(state.minutesLeft()));
    if (!state.canClaim() && state.minutesLeft() > 0) tip = List.of(Component.literal(Tr.s("zianutilities.calendar.ui.need_tip", "Necesitas estar conectado %s minutos en el día para poder reclamar.", PaseScreen.num(state.minRequired()))));
    addRenderableWidget(new Btn(x + (w - CLAIM_W) / 2, infoY(), CLAIM_W, BTN_H, label, state.canClaim(), enabled, () -> ask(CalendarNetwork.KIND_CLAIM), tip));
  }

  @Override
  public void renderBackground(GuiGraphics g, int mx, int my, float partial) {}

  // ---------------------------------------------------------------- text helpers (same debug rule as the pass screen)

  private static final boolean DEBUG_LAYOUT = Boolean.getBoolean("zian.gui.debugLayout");
  private record TextRect(String text, int x, int y, int w, int h, int[] box) {}
  private final List<TextRect> rects = new ArrayList<>();
  private final java.util.Set<String> reported = new java.util.HashSet<>();

  private void str(GuiGraphics g, String text, int x, int y, int color, int[] box) {
    g.drawString(font, text, x, y, color);
    if (DEBUG_LAYOUT && !text.isBlank()) rects.add(new TextRect(text, x, y, font.width(text), 8, box));
  }

  private void cstr(GuiGraphics g, String text, int cx, int y, int color, int[] box) { str(g, text, cx - font.width(text) / 2, y, color, box); }

  private String ellipsize(String text, int w) {
    if (font.width(text) <= w) return text;
    return font.plainSubstrByWidth(text, Math.max(1, w - font.width("…"))) + "…";
  }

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
    if (reported.add(key)) org.slf4j.LoggerFactory.getLogger("ZianUtilities/CalendarScreen").error("ZIAN-LAYOUT-OVERLAP {} '{}' [{},{} {}x{}]{}", why, a.text(), a.x(), a.y(), a.w(), a.h(),
        b == null ? "" : " con '" + b.text() + "' [" + b.x() + "," + b.y() + " " + b.w() + "x" + b.h() + "]");
  }

  // ---------------------------------------------------------------- drawing

  private long secondsLeft() { return Math.max(0, state.resetSeconds() - (System.nanoTime() - received) / 1_000_000_000L); }

  @Override
  protected void renderCanvas(GuiGraphics g, int mx, int my, float partial) {
    g.fill(0, 0, width, height, ZianTheme.PANEL);
    int x = left(), w = cw();
    /* Header: the title at 2x, centered, with a book on each side and a thin gold line under it. */
    int[] head = {x, headY(), x + w, headY() + HEAD_H};
    String title = Tr.s("zianutilities.calendar.ui.title", "Diario del entrenador");
    int tw = font.width(title) * 2, tx = x + (w - tw) / 2, ty = headY() + 4;
    g.pose().pushPose();
    g.pose().translate(tx, ty, 0);
    g.pose().scale(2f, 2f, 1f);
    g.drawString(font, title, 0, 0, ZianTheme.GOLD);
    g.pose().popPose();
    if (DEBUG_LAYOUT) rects.add(new TextRect(title, tx, ty, tw, 16, head));
    g.renderItem(new ItemStack(Items.WRITABLE_BOOK), tx - 22, ty);
    g.renderItem(new ItemStack(Items.WRITABLE_BOOK), tx + tw + 6, ty);
    g.fill(x + PAD, headY() + HEAD_H - 3, x + w - PAD, headY() + HEAD_H - 2, ZianTheme.GOLD);
    /* Left: cycle and progress. Right: the countdown. The claim button sits in the middle. */
    int sideW = (w - CLAIM_W) / 2 - 2 * MARGIN;
    int[] r = {x + (w + CLAIM_W) / 2 + 2, infoY(), x + w, infoY() + BTN_H};
    /* The cycle bar, in the style of the XP bar of the pass, with a gold mark on each big day. */
    int bx = x + PAD, bw = (w - CLAIM_W) / 2 - PAD - 2 * GAP, by = infoY();
    int[] bar = {bx, by, bx + bw, by + BTN_H};
    g.fill(bx, by, bx + bw, by + BTN_H, ZianTheme.BUTTON);
    g.fill(bx, by, bx + (int) (bw * Math.min(1.0, state.cycleDays() == 0 ? 0 : (double) state.claimed() / state.cycleDays())), by + BTN_H, ZianTheme.GOLD_DARK);
    g.renderOutline(bx, by, bw, BTN_H, ZianTheme.GOLD_DARK);
    for (var d : state.slots()) {
      if (!d.big()) continue;
      int mxk = Math.min(bx + bw - 2, bx + Math.round(bw * (float) d.day() / state.cycleDays()) - 1);
      g.fill(mxk, by + BTN_H - 4, mxk + 2, by + BTN_H - 1, ZianTheme.GOLD);
    }
    String progress = Tr.s("zianutilities.calendar.ui.cycle", "Ciclo %s · día %s de %s", state.cycle(), Math.min(state.cycleDays(), state.claimed() + (state.claimedToday() ? 0 : 1)), state.cycleDays());
    cstr(g, ellipsize(progress, bw - 8), bx + bw / 2, by + 5, ZianTheme.TEXT, bar);
    String next = Tr.s("zianutilities.calendar.ui.next_in", "Siguiente premio en %s", PaseScreen.clock(secondsLeft()));
    if (state.completed()) next = "";
    str(g, ellipsize(next, sideW), r[0] + MARGIN, infoY() + (BTN_H - 8) / 2, ZianTheme.TEXT_MUTED, r);
    int py = panelY();
    g.fill(x, py, x + w, py + panelH(), ZianTheme.BUTTON_GOLD);
    g.renderOutline(x, py, w, panelH(), ZianTheme.BUTTON_DISABLED);
    /* Gold corners on the frame of the panel. */
    int ph = panelH();
    for (int[] c : new int[][] {{x, py, 1, 1}, {x + w, py, -1, 1}, {x, py + ph, 1, -1}, {x + w, py + ph, -1, -1}}) {
      g.fill(Math.min(c[0], c[0] + 10 * c[2]), c[1] - (c[3] < 0 ? 2 : 0), Math.max(c[0], c[0] + 10 * c[2]), c[1] + (c[3] > 0 ? 2 : 0), ZianTheme.GOLD);
      g.fill(c[0] - (c[2] < 0 ? 2 : 0), Math.min(c[1], c[1] + 10 * c[3]), c[0] + (c[2] > 0 ? 2 : 0), Math.max(c[1], c[1] + 10 * c[3]), ZianTheme.GOLD);
    }
    List<Component> tip = List.of();
    int[] hover = null;
    for (int i = 0; i < state.slots().size(); i++) {
      var d = state.slots().get(i);
      int cx = cellX(i), cy = cellY(i);
      drawCell(g, d, cx, cy);
      if (mx >= cx && mx < cx + cellW() && my >= cy && my < cy + CELL_H) {
        tip = cellTip(d);
        hover = new int[] {cx, cy, cellW(), CELL_H};
      }
    }
    drawFoot(g, x, w);
    super.renderCanvas(g, mx, my, partial);
    for (var child : children()) {
      if (!(child instanceof Btn b)) continue;
      String label = b.getMessage().getString();
      if (DEBUG_LAYOUT) rects.add(new TextRect(label, b.getX() + (b.getWidth() - font.width(label)) / 2, b.getY() + (b.getHeight() - 8) / 2, font.width(label), 8, new int[] {b.getX(), b.getY(), b.getX() + b.getWidth(), b.getY() + b.getHeight()}));
      if (!b.tip.isEmpty() && mx >= b.getX() && mx < b.getX() + b.getWidth() && my >= b.getY() && my < b.getY() + b.getHeight()) {
        tip = b.tip;
        hover = new int[] {b.getX(), b.getY(), b.getWidth(), b.getHeight()};
      }
    }
    checkLayout();
    if (!tip.isEmpty() && hover != null) queueTooltip(tip, hover[0], hover[1], hover[2], hover[3]);
  }

  private void drawFoot(GuiGraphics g, int x, int w) {
    int y = footY();
    int[] box = {x, y, x + w, y + BTN_H};
    String notice = state.notice().isEmpty() ? "" : Tr.decS(state.notice());
    String left = notice;
    int color = state.ok() ? GREEN : ORANGE;
    if (left.isEmpty()) {
      if (state.streakOn() && !state.completed()) {
        left = Tr.s("zianutilities.calendar.ui.streak_warn", "Si faltas un día, vuelves al día 1");
        color = ZianTheme.TEXT_MUTED;
      } else if (state.pending() > 0) {
        left = Tr.s("zianutilities.calendar.ui.pending", "Tienes premios pendientes de entrega: libera espacio y pulsa el botón");
        color = ORANGE;
      }
    }
    String streak = state.streakOn() ? Tr.s("zianutilities.calendar.ui.streak", "Racha: %s días", PaseScreen.num(state.streak())) : "";
    int streakW = streak.isEmpty() ? 0 : font.width(streak) + 2 * MARGIN + 18;
    if (!streak.isEmpty()) {
      int sx = x + w - font.width(streak) - MARGIN;
      g.renderItem(new ItemStack(Items.BLAZE_POWDER), sx - 18, y + 1);
      str(g, streak, sx, y + (BTN_H - 8) / 2, ZianTheme.GOLD, box);
    }
    str(g, ellipsize(left, w - streakW - 2 * MARGIN), x + MARGIN, y + (BTN_H - 8) / 2, color, box);
  }

  /** Text at a smaller size (the label of a big day does not fit a 72 px cell at full size); tracked by the layout debug at its real size. */
  private void sstr(GuiGraphics g, String text, int cx, int y, int color, float scale, int[] box) {
    int w = Math.round(font.width(text) * scale);
    g.pose().pushPose();
    g.pose().translate(cx - w / 2f, y, 0);
    g.pose().scale(scale, scale, 1f);
    g.drawString(font, text, 0, 0, color);
    g.pose().popPose();
    if (DEBUG_LAYOUT) rects.add(new TextRect(text, cx - w / 2, y, w, Math.round(8 * scale), box));
  }

  /** Words packed in at most {@code max} lines of {@code w} px; the last one ends in an ellipsis when more text follows. */
  private List<String> wrap(String text, int w, int max) {
    List<String> all = new ArrayList<>();
    String cur = "";
    for (String word : text.split(" ")) {
      word = ellipsize(word, w);
      String t = cur.isEmpty() ? word : cur + " " + word;
      if (font.width(t) <= w) cur = t;
      else {
        all.add(cur);
        cur = word;
      }
    }
    all.add(cur);
    if (all.size() <= max) return all;
    List<String> out = new ArrayList<>(all.subList(0, max));
    out.set(max - 1, ellipsize(out.get(max - 1) + "…", w));
    return out;
  }

  private void drawCell(GuiGraphics g, CalendarNetwork.Slot d, int x, int y) {
    int w = cellW(), h = CELL_H, cx = x + w / 2;
    SlotState st = SlotState.values()[d.state()];
    int[] box = {x, y, x + w, y + h};
    boolean today = st == SlotState.TODAY, big = d.big();
    int border = today ? ZianTheme.GOLD : st == SlotState.PENDING || st == SlotState.REVIEW ? ORANGE : big ? ZianTheme.GOLD : ZianTheme.BUTTON_DISABLED;
    if (today) border = ((150 + (int) (105 * (0.5 + 0.5 * Math.sin(System.nanoTime() / 1e9 * 3)))) << 24) | (ZianTheme.GOLD & 0xFFFFFF);
    g.fill(x, y, x + w, y + h, st == SlotState.CLAIMED ? CLAIMED_FILL : ZianTheme.BUTTON);
    g.renderOutline(x, y, w, h, border);
    if (big || today) g.renderOutline(x + 1, y + 1, w - 2, h - 2, border);
    if (big) cstr(g, "★", x + w - 9, y + 4, ZianTheme.GOLD, box);
    boolean dim = st == SlotState.CLAIMED || st == SlotState.FUTURE || st == SlotState.NEXT;
    cstr(g, String.valueOf(d.day()), cx, y + 4, big ? ZianTheme.GOLD : ZianTheme.TEXT_MUTED, box);
    /* The prize icon at 2x (32 px) is what stands out in the cell. */
    int ix = cx - 16, iy = y + 15;
    if (!d.rewards().isEmpty()) {
      Reward first = d.rewards().get(0);
      ItemStack stack = RewardIcons.of(first.kind(), first.text());
      if (!stack.isEmpty()) {
        g.pose().pushPose();
        g.pose().translate(ix, iy, 0);
        g.pose().scale(2f, 2f, 1f);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
      } else {
        g.pose().pushPose();
        g.pose().translate(cx, iy + 4, 0);
        g.pose().scale(3f, 3f, 1f);
        g.drawCenteredString(font, RewardIcons.glyph(first.kind()), 0, 0, ZianTheme.GOLD);
        g.pose().popPose();
      }
      for (Reward r : d.rewards()) if (r.kind() == Kind.POKEMON && r.has(Reward.SHINY)) cstr(g, "★", x + w - 8, y + 15, ZianTheme.GOLD, box);
      /* The "+N" is never cut: the name is shortened to leave room for it on the last line. */
      String more = d.rewards().size() > 1 ? " +" + (d.rewards().size() - 1) : "";
      List<String> lines = new ArrayList<>(wrap(PaseScreen.shortName(first, stack), w - 8, big ? 1 : 2));
      if (!more.isEmpty()) {
        int last = lines.size() - 1;
        lines.set(last, ellipsize(lines.get(last), w - 8 - font.width(more)) + more);
      }
      for (int i = 0; i < lines.size(); i++) cstr(g, lines.get(i), cx, y + 51 + i * 10, dim ? ZianTheme.TEXT_MUTED : ZianTheme.TEXT, box);
    }
    if (big) sstr(g, Tr.s("zianutilities.calendar.ui.big", "Premio grande"), cx, y + 62, ZianTheme.GOLD, 0.85f, box);
    if (st == SlotState.NEXT) g.fill(x + 1, y + 1, x + w - 1, y + h - 1, CLAIMED_SCRIM);
    String label = switch (st) {
      case CLAIMED -> "✓ " + Tr.s("zianutilities.calendar.ui.cell_claimed", "Reclamado");
      case PENDING -> Tr.s("zianutilities.calendar.ui.cell_pending", "Pendiente");
      case REVIEW -> Tr.s("zianutilities.calendar.ui.cell_review", "En revisión");
      case TODAY -> Tr.s("zianutilities.calendar.ui.cell_today", "Reclamar");
      case WAITING -> Tr.s("zianutilities.calendar.ui.cell_today_wait", "Hoy");
      case NEXT -> Tr.s("zianutilities.calendar.ui.cell_next", "Mañana");
      case FUTURE -> "";
    };
    int color = switch (st) {
      case CLAIMED -> GREEN;
      case TODAY -> ZianTheme.GOLD;
      case PENDING, REVIEW -> ORANGE;
      default -> ZianTheme.TEXT_MUTED;
    };
    if (!label.isEmpty()) cstr(g, ellipsize(label, w - 8), cx, y + h - 13, color, box);
  }

  private List<Component> cellTip(CalendarNetwork.Slot d) {
    SlotState st = SlotState.values()[d.state()];
    List<Component> tip = new ArrayList<>();
    tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.tip_day", "Día %s", d.day())).withStyle(ChatFormatting.GOLD));
    if (d.big()) tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.big", "Premio grande")).withStyle(ChatFormatting.YELLOW));
    for (Reward r : d.rewards()) {
      tip.add(Component.literal(PaseScreen.describe(r)));
      if (r.kind() == Kind.POKEMON) tip.add(Component.literal(PaseScreen.pokemonFilters(r)).withStyle(ChatFormatting.GRAY));
      if (r.kind() == Kind.RANDOM) tip.addAll(PaseScreen.chances(r));
    }
    if (d.rewards().isEmpty()) tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.tip_empty", "Sin premio este día")).withStyle(ChatFormatting.GRAY));
    switch (st) {
      case CLAIMED -> tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.tip_claimed", "Reclamado ✓")).withStyle(ChatFormatting.GREEN));
      case TODAY -> tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.tip_today", "Clic para reclamar")).withStyle(ChatFormatting.GREEN));
      case WAITING -> tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.tip_wait", "Hoy: aún no puedes reclamar (mira el botón de arriba)")).withStyle(ChatFormatting.YELLOW));
      case NEXT -> tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.tip_next", "Disponible en el siguiente día de juego")).withStyle(ChatFormatting.GRAY));
      case PENDING -> tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.tip_pending", "No se pudo entregar (¿inventario lleno?): libera espacio y pulsa el botón")).withStyle(ChatFormatting.GOLD));
      case REVIEW -> tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.tip_review", "En revisión por un admin")).withStyle(ChatFormatting.GOLD));
      case FUTURE -> tip.add(Component.literal(Tr.s("zianutilities.calendar.ui.tip_future", "Aún no llegas a este día")).withStyle(ChatFormatting.GRAY));
    }
    return tip;
  }

  @Override
  protected boolean canvasMouseClicked(double mx, double my, int button) {
    if (button == 0) {
      for (int i = 0; i < state.slots().size(); i++) {
        SlotState st = SlotState.values()[state.slots().get(i).state()];
        if ((st == SlotState.TODAY || st == SlotState.PENDING) && mx >= cellX(i) && mx < cellX(i) + cellW() && my >= cellY(i) && my < cellY(i) + CELL_H) {
          ask(CalendarNetwork.KIND_CLAIM);
          return true;
        }
      }
    }
    return super.canvasMouseClicked(mx, my, button);
  }

  @Override
  public void tick() {
    super.tick();
    if (++ticks % 200 == 0) ask(CalendarNetwork.KIND_REFRESH);
    /* At 0 the day changes: ask for the new state (again every 2 s in case the server clock is a moment behind). */
    if (secondsLeft() == 0 && ticks % 40 == 0) ask(CalendarNetwork.KIND_REFRESH);
  }

  @Override
  public void onClose() {
    ask(CalendarNetwork.KIND_CLOSE);
    super.onClose();
  }

  @Override
  public boolean isPauseScreen() { return false; }

  private static final class Btn extends AbstractButton {
    private final Runnable action;
    private final boolean gold;
    final List<Component> tip;

    Btn(int x, int y, int w, int h, String label, boolean gold, boolean enabled, Runnable action, List<Component> tip) {
      super(x, y, w, h, Component.literal(label));
      this.tip = tip;
      this.gold = gold;
      this.action = action;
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
      var font = Minecraft.getInstance().font;
      String label = getMessage().getString();
      if (font.width(label) > width - 8) label = font.plainSubstrByWidth(label, Math.max(1, width - 16)) + "…";
      g.drawCenteredString(font, label, getX() + width / 2, getY() + (height - 8) / 2, active ? ZianTheme.TEXT : ZianTheme.TEXT_DISABLED);
    }
  }
}
