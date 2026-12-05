package com.zianblk.zianutilities.neoforge.pase.client;

import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.PaseScreenModel;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Cell;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.CellState;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Kind;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Reward;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Row;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.client.ResponsiveScreen;
import com.zianblk.zianutilities.neoforge.client.ZianTheme;
import com.zianblk.zianutilities.neoforge.pase.PaseEditorNetwork;
import com.zianblk.zianutilities.neoforge.pase.PaseNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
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
 * The pass screen: level, XP, today's cap, the free and paid tracks by pages, the daily missions and the claim button. It only
 * draws what the server sent and asks for pages or a claim; every rule lives in PaseScreenModel and the server.
 */
public final class PaseScreen extends ResponsiveScreen {
  static final int VIEW_W = 520, VIEW_H = 352, MARGIN = 6, FOOT_H = 18, HEAD_H = 18, NAVBAR = 22, NAV_BTN_H = 18;
  private static final int EDIT_W = 64, NAV_MINE_W = 110, NAV_FIRST_W = 190, CLAIM_W = 140, DELIVER_W = 52, ROW_H = 22, ROW_STEP = 24, SECTION_HEAD = 28, SECTION_GAP = 8, NAV_W = 76, PROG_Y = 28, PROG_H = 44, PANEL_Y = 78, PAD = 4, LABEL_W = 50, GAP = 4, CARD_H = 88, HDR_GAP = 8, GOTO_W = 70, START_W = 52, LAST_W = 52;
  // Colors of the reference render that ZianTheme does not have yet (violet = premium track, orange = pending, green = claimed). Kept here: a new token means a new ZianTheme version in every mod.
  private static final int LILAC = 0xFFB590E8, ORANGE = 0xFFE8A33D, GREEN = 0xFF88D5AD, CLAIMED_SCRIM = 0x66000000;

  /** The roulette over the screen: the server already decided and delivered (or kept pending) the prize, this only shows it. */
  private static final long SPIN_NANOS = 3_000_000_000L;
  private static final int ROULETTE_W = 440, ROULETTE_SPIN_H = 108, ROULETTE_END_H = 132, STRIP_H = 52, SLOT_W = 58;
  private PaseScreenModel.Roulette roulette;
  private long rouletteStart;
  private boolean rouletteSkipped;

  private EditBox gotoBox;
  private PaseNetwork.State state;
  private int tab; // 0 pass, 1 missions
  private final int[] lastPage = new int[2];
  private long received = System.nanoTime();
  private int ticks;

  private PaseScreen(PaseNetwork.State state) {
    super(Component.translatableWithFallback("zianutilities.pase.ui.title", "Pase de batalla"));
    this.state = state;
    lastPage[state.season()] = state.page().index();
  }

  public static void receive(PaseNetwork.State state) {
    Minecraft mc = Minecraft.getInstance();
    mc.execute(() -> {
      if (state.open()) mc.setScreen(new PaseScreen(state));
      else if (mc.screen instanceof PaseScreen old && old.state.session().equals(state.session())) {
        old.state = state;
        if (!state.roulette().isEmpty()) old.showRoulette(state.roulette().get(0));
        old.lastPage[state.season()] = state.page().index();
        old.received = System.nanoTime();
        old.rebuildWidgets();
      }
    });
  }

  /** A result arrives: it spins unless there is nothing to spin, or the player already saw this prize as pending (a retry only updates it). */
  private void showRoulette(PaseScreenModel.Roulette next) {
    boolean seen = roulette != null && roulette.level() == next.level();
    roulette = next;
    rouletteSkipped = seen || next.fillers().isEmpty();
    rouletteStart = System.nanoTime();
  }

  private boolean spinning() { return roulette != null && !rouletteSkipped && System.nanoTime() - rouletteStart < SPIN_NANOS; }

  /** The server decides (admin.pase, OP only); the client only hides the button from players who cannot be OP. */
  private static boolean canEdit() {
    var player = Minecraft.getInstance().player;
    return player != null && player.hasPermissions(2);
  }

  private int cw() { return VIEW_W - 2 * MARGIN; }

  private int left() { return (width - cw()) / 2; }

  /** The content block is VIEW_W x VIEW_H and sits in the middle of a bigger canvas. */
  private int oy() { return Math.max(0, (height - VIEW_H) / 2); }

  private int footY() { return oy() + VIEW_H - MARGIN - FOOT_H; }

  private int panelBottom() { return footY() - MARGIN; }

  /** The pass tab has a row of navigation buttons above its panel; the missions tab uses that room. */
  private int panelTop() { return oy() + PANEL_Y + (tab == 0 ? NAVBAR : 0); }

  private int cardW() { return (cw() - 2 * PAD - LABEL_W - GAP - 6 * GAP) / 7; }

  private int cardsX() { return left() + PAD + LABEL_W + GAP; }

  private void ask(byte kind, int season, int page) {
    PaseNetwork.send(state, kind, season, page);
  }

  @Override
  protected void init() {
    fitViewport(VIEW_W, VIEW_H);
    int x = left(), w = cw(), hy = oy() + MARGIN;
    // Header buttons, right-aligned: missions/pass toggle, previous/current season, close.
    int bw = 78, cl = 64, rx = x + w - cl;
    addRenderableWidget(new Btn(rx, hy, cl, HEAD_H, Tr.s("ui.zianutilities.4b0816bbd5e9", "Cerrar"), false, true, this::onClose));
    if (!state.previousId().isEmpty()) {
      boolean prev = state.season() == 1;
      rx -= GAP + bw;
      addRenderableWidget(new Btn(rx, hy, bw, HEAD_H, prev ? Tr.s("zianutilities.pase.ui.tab_current", "Actual") : Tr.s("zianutilities.pase.ui.tab_previous", "Anterior"), false, true, () -> {
        tab = 0;
        ask(PaseNetwork.KIND_PAGE, prev ? 0 : 1, lastPage[prev ? 0 : 1]);
      }));
    }
    rx -= GAP + bw;
    addRenderableWidget(new Btn(rx, hy, bw, HEAD_H, tab == 0 ? Tr.s("zianutilities.pase.ui.tab_missions", "Misiones") : Tr.s("zianutilities.pase.ui.tab_pass", "Pase"), false, true, () -> {
      tab = 1 - tab;
      rebuildWidgets();
    }));
    if (canEdit()) {
      rx -= GAP + EDIT_W;
      addRenderableWidget(new Btn(rx, hy, EDIT_W, HEAD_H, Tr.s("zianutilities.pase.ui.edit", "Editar"), false, true, PaseEditorNetwork::sendOpen,
          List.of(Component.literal(Tr.s("zianutilities.pase.ui.edit_tip", "Editar las recompensas del pase (solo OP)")))));
    }
    // Footer, right-aligned: previous page, next page, claim all. Missions have no pages.
    int pages = state.page().pages(), idx = state.page().index(), fy = footY();
    long n = state.claimable();
    rx = x + w - CLAIM_W;
    String claimLabel = n <= 0 ? Tr.s("zianutilities.pase.ui.claim_all_none", "Reclamar todo")
        : state.blocked() >= n ? Tr.s("zianutilities.pase.ui.retry_delivery", "Reintentar entrega (%s)", n) : Tr.s("zianutilities.pase.ui.claim_all", "Reclamar todo (%s)", n);
    addRenderableWidget(new Btn(rx, fy, CLAIM_W, FOOT_H, claimLabel, n > 0, n > 0, () -> ask(PaseNetwork.KIND_CLAIM, state.season(), idx)));
    if (tab == 1) {
      Geo geo = geo();
      deliverButtons(state.missions(), geo.dailyY(), geo);
      deliverButtons(state.weekly(), geo.weeklyY(), geo);
    }
    if (tab == 0) {
      int ny = oy() + PANEL_Y, mine = state.myPage(), first = state.firstClaimPage();
      addRenderableWidget(new Btn(x, ny, NAV_MINE_W, NAV_BTN_H, Tr.s("zianutilities.pase.ui.go_my_level", "Ir a mi nivel"), false, idx != mine, () -> ask(PaseNetwork.KIND_PAGE, state.season(), mine),
          List.of(Component.literal(idx == mine ? Tr.s("zianutilities.pase.ui.go_my_level_here", "Ya estás en la página de tu nivel") : Tr.s("zianutilities.pase.ui.go_my_level_tip", "Va a la página de tu nivel actual")))));
      addRenderableWidget(new Btn(x + NAV_MINE_W + GAP, ny, NAV_FIRST_W, NAV_BTN_H, Tr.s("zianutilities.pase.ui.go_first_claim", "Ir al primer premio reclamable"), false, first >= 0 && idx != first,
          () -> ask(PaseNetwork.KIND_PAGE, state.season(), first), List.of(Component.literal(first < 0 ? Tr.s("zianutilities.pase.ui.go_first_claim_none", "No hay premios reclamables en esta temporada")
              : idx == first ? Tr.s("zianutilities.pase.ui.go_first_claim_here", "Ya estás en la página del primer premio reclamable") : Tr.s("zianutilities.pase.ui.go_first_claim_tip", "Va a la página del primer premio reclamable")))));
      int gx = x + NAV_MINE_W + GAP + NAV_FIRST_W + GAP, lastPage = Math.max(0, (state.maxLevel() - 1) / PaseScreenModel.PAGE_SIZE);
      gotoBox = new EditBox(font, gx, ny, GOTO_W, NAV_BTN_H, Component.literal(""));
      gotoBox.setMaxLength(5);
      gotoBox.setFilter(txt -> txt.chars().allMatch(Character::isDigit));
      gotoBox.setHint(Component.literal(Tr.s("zianutilities.pase.ui.goto_hint", "Ir al nivel…")));
      addRenderableWidget(gotoBox);
      addRenderableWidget(new Btn(gx + GOTO_W + GAP, ny, START_W, NAV_BTN_H, Tr.s("zianutilities.pase.ui.go_start", "Inicio"), false, idx != 0, () -> ask(PaseNetwork.KIND_PAGE, state.season(), 0),
          List.of(Component.literal(Tr.s("zianutilities.pase.ui.go_start_tip", "Va a la primera página: el nivel 1")))));
      addRenderableWidget(new Btn(gx + GOTO_W + START_W + 2 * GAP, ny, LAST_W, NAV_BTN_H, Tr.s("zianutilities.pase.ui.go_last", "Último"), false, idx != lastPage, () -> ask(PaseNetwork.KIND_PAGE, state.season(), lastPage),
          List.of(Component.literal(Tr.s("zianutilities.pase.ui.go_last_tip", "Va a la página del último nivel: el %s", num(state.maxLevel()))))));
      rx -= GAP + NAV_W;
      addRenderableWidget(new Btn(rx, fy, NAV_W, FOOT_H, Tr.s("zianutilities.pase.ui.next_page", "Siguiente ▶"), false, idx + 1 < pages, () -> ask(PaseNetwork.KIND_PAGE, state.season(), idx + 1)));
      rx -= GAP + NAV_W;
      addRenderableWidget(new Btn(rx, fy, NAV_W, FOOT_H, Tr.s("zianutilities.pase.ui.prev_page", "◀ Anterior"), false, idx > 0, () -> ask(PaseNetwork.KIND_PAGE, state.season(), idx - 1)));
    }
  }

  @Override
  public void renderBackground(GuiGraphics g, int mx, int my, float partial) {}

  private static void box(GuiGraphics g, int x, int y, int w, int h) {
    g.fill(x, y, x + w, y + h, ZianTheme.BUTTON_GOLD);
    g.renderOutline(x, y, w, h, ZianTheme.BUTTON_DISABLED);
  }

  // ---------------------------------------------------------------- text helpers

  /** -Dzian.gui.debugLayout=true: every text drawn through these helpers is recorded, and each frame logs ZIAN-LAYOUT-OVERLAP when two overlap or one leaves its box. */
  private static final boolean DEBUG_LAYOUT = Boolean.getBoolean("zian.gui.debugLayout");
  private record TextRect(String text, int x, int y, int w, int h, int[] box) {}
  private final List<TextRect> rects = new ArrayList<>();
  /** false while drawing something a scissor clips on purpose. */
  private boolean trackOn = true;
  private final java.util.Set<String> reported = new java.util.HashSet<>();

  private void track(String text, int x, int y, int w, int h, int[] box) {
    if (DEBUG_LAYOUT && trackOn && !text.isBlank()) rects.add(new TextRect(text, x, y, w, h, box));
  }

  private void str(GuiGraphics g, String text, int x, int y, int color) { str(g, text, x, y, color, null); }

  private void str(GuiGraphics g, String text, int x, int y, int color, int[] box) {
    g.drawString(font, text, x, y, color);
    if (DEBUG_LAYOUT) track(text, x, y, font.width(text), 8, box);
  }

  private void cstr(GuiGraphics g, String text, int cx, int y, int color) { cstr(g, text, cx, y, color, null); }

  private void cstr(GuiGraphics g, String text, int cx, int y, int color, int[] box) {
    g.drawCenteredString(font, text, cx, y, color);
    if (DEBUG_LAYOUT) track(text, cx - font.width(text) / 2, y, font.width(text), 8, box);
  }

  private void checkLayout() {
    if (!DEBUG_LAYOUT) return;
    for (int i = 0; i < rects.size(); i++) {
      TextRect a = rects.get(i);
      int[] box = a.box() == null ? new int[] {0, 0, width, height} : a.box();
      if (a.x() < box[0] || a.y() < box[1] || a.x() + a.w() > box[2] || a.y() + a.h() > box[3]) report("fuera de su caja", a, null);
      /* Accents and capital Ñ rise 2 px above the line: the text, with that room, must stay at least 2 px from the edge of its box. */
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
    if (reported.add(key)) org.slf4j.LoggerFactory.getLogger("ZianUtilities/PaseScreen").error("ZIAN-LAYOUT-OVERLAP {} '{}' [{},{} {}x{}]{}", why, a.text(), a.x(), a.y(), a.w(), a.h(),
        b == null ? "" : " con '" + b.text() + "' [" + b.x() + "," + b.y() + " " + b.w() + "x" + b.h() + "]");
  }

  private String ellipsize(String text, int w) {
    if (font.width(text) <= w) return text;
    return font.plainSubstrByWidth(text, Math.max(1, w - font.width("…"))) + "…";
  }

  /** One centered line, one size: a text that does not fit ends in an ellipsis (the tooltip has the whole text). */
  private void line(GuiGraphics g, String text, int cx, int y, int w, int color, int[] box) {
    cstr(g, ellipsize(text, w), cx, y, color, box);
  }

  /** Words packed in lines of at most {@code w}; a word wider than that is cut with an ellipsis, and the last line ends in one when more text follows. */
  private List<String> wrapLines(String text, int w, int max) {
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
    String last = out.get(max - 1);
    /* Whole words go before a word is cut: "Moneda…", not "Moneda d…". */
    while (font.width(last + "…") > w && last.contains(" ")) last = last.substring(0, last.lastIndexOf(' '));
    out.set(max - 1, ellipsize(last + "…", w));
    return out;
  }

  private void nameLines(GuiGraphics g, String text, int cx, int y, int w, int color, int max, int[] box) {
    List<String> lines = wrapLines(text, w, max);
    for (int i = 0; i < lines.size(); i++) cstr(g, lines.get(i), cx, y + i * 10, color, box);
  }

  @Override
  protected void renderCanvas(GuiGraphics g, int mx, int my, float partial) {
    g.fill(0, 0, width, height, ZianTheme.PANEL);
    int x = left(), w = cw(), top = oy();
    // The title never runs under the header buttons (a season id can be long).
    int room = w - 64 - (state.previousId().isEmpty() ? 1 : 2) * (GAP + 78) - GAP - (canEdit() ? GAP + EDIT_W : 0);
    str(g, font.plainSubstrByWidth(Tr.s("zianutilities.pase.ui.title_season", "Pase de batalla · %s", state.seasonId()), room), x, top + MARGIN + (HEAD_H - 8) / 2, ZianTheme.GOLD);
    drawProgress(g, x, top + PROG_Y, w);
    int py = panelTop(), pb = panelBottom();
    box(g, x, py, w, pb - py);
    List<Component> tip = List.of();
    hoverRect = null;
    if (tab == 0) tip = drawPass(g, py, mx, my);
    else drawMissions(g, x + PAD + 2, w - 2 * PAD - 4);
    super.renderCanvas(g, mx, my, partial);
    if (tab == 0) drawNotice(g, x, w);
    if (roulette != null) {
      rects.clear();
      g.pose().pushPose();
      g.pose().translate(0, 0, 300);
      drawRoulette(g, mx, my);
      g.pose().popPose();
      checkLayout();
      return;
    }
    checkLayout();
    for (var child : children()) if (child instanceof Btn b && !b.tip.isEmpty() && mx >= b.getX() && mx < b.getX() + b.getWidth() && my >= b.getY() && my < b.getY() + b.getHeight()) {
      tip = b.tip;
      hoverRect = new int[] {b.getX(), b.getY(), b.getWidth(), b.getHeight()};
    }
    if (!tip.isEmpty()) {
      if (hoverRect == null) queueTooltip(tip);
      else queueTooltip(tip, hoverRect[0], hoverRect[1], hoverRect[2], hoverRect[3]);
    }
  }

  private void drawProgress(GuiGraphics g, int x, int y, int w) {
    box(g, x, y, w, PROG_H);
    boolean complete = state.level() >= state.maxLevel();
    int cy = y + PROG_H / 2, ix = x + 8;
    // Big level, left.
    String lvl = Tr.s("zianutilities.pase.ui.level_big", "Nivel %s", state.level());
    g.pose().pushPose();
    g.pose().translate(ix, cy - 8, 0);
    g.pose().scale(2f, 2f, 1f);
    g.drawString(font, lvl, 0, 0, ZianTheme.GOLD);
    if (DEBUG_LAYOUT) track(lvl, ix, cy - 8, font.width(lvl) * 2, 16, null);
    g.pose().popPose();
    // Right: two lines, right aligned.
    int rw = 200, rr = x + w - 8;
    String days = Tr.s("zianutilities.pase.ui.days_left", "Quedan %s días", state.daysLeft()) + " · ";
    String prem = state.premium() ? Tr.s("zianutilities.pase.ui.premium_on", "Premium activo") : Tr.s("zianutilities.pase.ui.premium_off", "Tienda");
    int pw = font.width(prem);
    str(g, prem, rr - pw, cy - 10, state.premium() ? LILAC : ZianTheme.TEXT_MUTED);
    str(g, days, rr - pw - font.width(days), cy - 10, ZianTheme.TEXT);
    String today = Tr.s("zianutilities.pase.ui.today_xp", "XP de hoy: %s / %s", num(state.today()), num(state.capTotal())) + " · ";
    String boost = state.boost() ? Tr.s("zianutilities.pase.ui.boost_on", "x2 activo") : Tr.s("zianutilities.pase.ui.boost_off", "x2 inactivo");
    int bw = font.width(boost);
    str(g, boost, rr - bw, cy + 2, state.boost() ? ZianTheme.GOLD : ZianTheme.TEXT_MUTED);
    str(g, today, rr - bw - font.width(today), cy + 2, ZianTheme.TEXT);
    // Center: bar with the XP text under it.
    int bx = ix + 8 + font.width(lvl) * 2, bwid = rr - rw - 8 - bx, by = cy - 9;
    long into = complete ? state.extraInto() : state.xpInto(), per = complete ? state.extraXp() : state.xpPerLevel();
    g.fill(bx, by, bx + bwid, by + 10, ZianTheme.BUTTON);
    g.fill(bx, by, bx + (int) (bwid * Math.min(1.0, per == 0 ? 0 : (double) into / per)), by + 10, ZianTheme.GOLD_DARK);
    g.renderOutline(bx, by, bwid, 10, ZianTheme.GOLD_DARK);
    String xp = complete
        ? Tr.s("zianutilities.pase.ui.xp_extra", "%s / %s XP para el extra %s", num(into), num(per), state.extra() + 1)
        : Tr.s("zianutilities.pase.ui.xp_next", "%s / %s XP para el nivel %s", num(into), num(per), state.level() + 1);
    cstr(g, xp, bx + bwid / 2, by + 14, ZianTheme.TEXT);
  }

  /** {x, y, w, h, level, track} of the cards drawn this frame that a click can claim (track: 0 free, 1 premium, 2 extra). */
  private final List<int[]> claimable = new ArrayList<>();

  /** Box of the hovered card (canvas coordinates): its tooltip goes under it. */
  private int[] hoverRect;

  private List<Component> drawPass(GuiGraphics g, int py, int mx, int my) {
    claimable.clear();
    boolean extra = state.page().extra();
    int cw = cardW(), x0 = cardsX();
    int curLevel = extra ? state.extra() : state.level();
    List<Row> rows = state.page().rows();
    /* The header is as tall as its tallest column (level, "(tú)", "hito"), plus a small gap; the block is centered in the panel. */
    int hdrLines = 1;
    for (Row r : rows) hdrLines = Math.max(hdrLines, 1 + (r.level() == curLevel && curLevel > 0 ? 1 : 0) + (!extra && r.level() % 10 == 0 ? 1 : 0));
    int hdrH = hdrLines * 9, block = hdrH + HDR_GAP + CARD_H + (extra ? 0 : GAP + CARD_H);
    int hy = py + Math.max(PAD, (panelBottom() - py - block) / 2), fy = hy + hdrH + HDR_GAP, sy = fy + CARD_H + GAP;
    for (int i = 0; i < rows.size(); i++) {
      Row row = rows.get(i);
      int cx = x0 + i * (cw + GAP) + cw / 2;
      boolean hito = !extra && row.level() % 10 == 0, you = row.level() == curLevel && curLevel > 0;
      String h = extra ? Tr.s("zianutilities.pase.ui.hdr_extra", "Extra %s", row.level()) : Tr.s("zianutilities.pase.ui.hdr_level", "Nivel %s", row.level());
      int color = you || hito ? ZianTheme.GOLD : ZianTheme.TEXT_MUTED, ly = hy + 1;
      // The level, then (you) and milestone each on their own line so no word is split.
      line(g, h, cx, ly, cw, color, null);
      if (you) line(g, Tr.s("zianutilities.pase.ui.hdr_you", "(tú)"), cx, ly += 9, cw, color, null);
      if (hito) line(g, Tr.s("zianutilities.pase.ui.hdr_milestone", "hito"), cx, ly + 9, cw, color, null);
    }
    int lx = left() + PAD + LABEL_W / 2, paidY = extra ? fy : sy;
    if (!extra) cstr(g, Tr.s("zianutilities.pase.ui.row_free", "GRATIS"), lx, fy + CARD_H / 2 - 4, ZianTheme.GOLD);
    cstr(g, Tr.s("zianutilities.pase.ui.row_premium", "PREMIUM"), lx, paidY + CARD_H / 2 - 4, LILAC);
    List<Component> tip = List.of();
    for (int i = 0; i < rows.size(); i++) {
      Row row = rows.get(i);
      int cx = x0 + i * (cw + GAP);
      boolean hito = !extra && row.level() % 10 == 0;
      if (!extra) tip = merge(tip, card(g, row.free(), row.level(), false, hito, cx, fy, cw, mx, my));
      tip = merge(tip, card(g, row.paid(), row.level(), true, hito, cx, paidY, cw, mx, my));
    }
    return tip;
  }

  /** The notice sits in the footer, left of the buttons, and wraps to two lines at most. */
  private void drawNotice(GuiGraphics g, int x, int w) {
    int pending = 0;
    for (Row r : state.page().rows()) {
      if (r.free().state() == CellState.REVIEW) pending++;
      if (r.paid().state() == CellState.REVIEW) pending++;
    }
    String text;
    if (!state.page().available()) text = Tr.s("zianutilities.pase.ui.notice_unavailable", "Los premios de esta temporada aún no están disponibles");
    else if (pending > 0) text = pending == 1 ? Tr.s("zianutilities.pase.ui.pending_one", "1 recompensa pendiente: un admin la está revisando") : Tr.s("zianutilities.pase.ui.pending_many", "%s recompensas pendientes: un admin las está revisando", pending);
    else if (state.page().extra()) text = Tr.s("zianutilities.pase.ui.notice_extra", "Los niveles extra son solo del pase de pago");
    else if (!state.premium()) text = Tr.s("zianutilities.pase.ui.notice_buy", "La pista de pago se compra en la tienda del servidor");
    else return;
    var lines = font.split(Component.literal(text), w - CLAIM_W - 2 * NAV_W - 4 * GAP - 8);
    int n = Math.min(2, lines.size()), ty = footY() + (FOOT_H - (n * 9 - 1)) / 2;
    for (int i = 0; i < n; i++) {
      g.drawString(font, lines.get(i), x, ty + i * 9, ORANGE);
      if (DEBUG_LAYOUT) track(text + "#" + i, x, ty + i * 9, font.width(lines.get(i)), 8, null);
    }
  }

  private static List<Component> merge(List<Component> a, List<Component> b) { return b.isEmpty() ? a : b; }

  private List<Component> card(GuiGraphics g, Cell c, int level, boolean paid, boolean hito, int x, int y, int w, int mx, int my) {
    boolean extraPage = state.page().extra();
    int h = CARD_H, track = paid ? LILAC : ZianTheme.GOLD;
    CellState st = c.state();
    if (st == CellState.NONE) {
      g.renderOutline(x, y, w, h, ZianTheme.BUTTON);
      return List.of();
    }
    if (st == CellState.AVAILABLE || st == CellState.RETRY) claimable.add(new int[] {x, y, w, h, level, !paid ? 0 : extraPage ? 2 : 1});
    int border = switch (st) {
      case AVAILABLE -> ZianTheme.GOLD;
      case REVIEW, RETRY -> ORANGE;
      default -> hito ? track : ZianTheme.BUTTON_DISABLED;
    };
    g.fill(x, y, x + w, y + h, ZianTheme.BUTTON);
    g.renderOutline(x, y, w, h, border);
    if (hito) g.renderOutline(x + 1, y + 1, w - 2, h - 2, border);
    g.fill(x, y, x + w, y + 3, track);
    int cx = x + w / 2, inner = w - 6;
    int[] box = {x, y, x + w, y + h};
    boolean dim = st == CellState.CLAIMED || st == CellState.FUTURE || st == CellState.LOCKED;
    /* Fixed zones that never touch: number, icon, name (2 lines at most), status (1 line). */
    cstr(g, String.valueOf(level), cx, y + 5, hito ? ZianTheme.GOLD : ZianTheme.TEXT_MUTED, box);
    int bx = cx - 10, by = y + 15;
    g.fill(bx, by, bx + 20, by + 20, ZianTheme.PANEL);
    g.renderOutline(bx, by, 20, 20, ZianTheme.BUTTON_DISABLED);
    Reward first = c.rewards().get(0);
    ItemStack stack = RewardIcons.of(first.kind(), first.text());
    if (!stack.isEmpty()) g.renderItem(stack, bx + 2, by + 2);
    else cstr(g, RewardIcons.glyph(first.kind()), cx, by + 6, ZianTheme.GOLD, box);
    for (Reward r : c.rewards()) {
      if (r.kind() != Kind.POKEMON) continue;
      if (r.has(Reward.SHINY)) cstr(g, "★", x + w - 8, y + 15, ZianTheme.GOLD, box);
      if (r.has(Reward.ALPHA)) cstr(g, "α", x + w - 8, y + 26, ORANGE, box);
      if (r.has(Reward.LEGENDARY_ONLY)) cstr(g, "L", x + 8, y + 15, LILAC, box);
    }
    String name = shortName(first, stack) + (c.rewards().size() > 1 ? " +" + (c.rewards().size() - 1) : "");
    nameLines(g, name, cx, y + 40, inner, dim ? ZianTheme.TEXT_MUTED : ZianTheme.TEXT, 2, box);
    if (st == CellState.CLAIMED) g.fill(x + 1, y + 3, x + w - 1, y + h - 1, CLAIMED_SCRIM);
    int sc = switch (st) {
      case CLAIMED -> GREEN;
      case AVAILABLE -> ZianTheme.GOLD;
      case REVIEW, RETRY -> ORANGE;
      default -> ZianTheme.TEXT_MUTED;
    };
    long missing = st == CellState.FUTURE ? missing(level, extraPage) : 0;
    String label = switch (st) {
      case CLAIMED -> Tr.s("zianutilities.pase.ui.card_claimed", "Reclamada");
      case AVAILABLE -> Tr.s("zianutilities.pase.ui.card_available", "Disponible");
      case REVIEW, RETRY -> Tr.s("zianutilities.pase.ui.card_pending", "Pendiente");
      case LOCKED -> Tr.s("zianutilities.pase.ui.card_store", "Tienda");
      default -> Tr.s("zianutilities.pase.ui.card_locked", "Bloqueada");
    };
    if (missing > 0) label = missingLabel(missing, inner);
    line(g, label, cx, y + h - 13, inner, sc, box);
    if (mx < x || mx >= x + w || my < y || my >= y + h) return List.of();
    hoverRect = new int[] {x, y, w, h};
    List<Component> tip = new ArrayList<>();
    for (Reward r : c.rewards()) {
      tip.add(Component.literal(describe(r)));
      if (r.kind() == Kind.POKEMON) tip.add(Component.literal(pokemonFilters(r)).withStyle(ChatFormatting.GRAY));
      if (r.kind() == Kind.RANDOM) tip.addAll(chances(r));
    }
    if (st == CellState.LOCKED) {
      tip.add(Component.literal(Tr.s("zianutilities.pase.ui.state_locked_head", "Requiere Pase Premium")).withStyle(ChatFormatting.LIGHT_PURPLE));
      tip.add(Component.literal(Tr.s("zianutilities.pase.ui.state_locked_shop", "Se compra en la tienda del servidor")).withStyle(ChatFormatting.GRAY));
    } else if (missing > 0) {
      tip.add(Component.literal(Tr.s(missing == 1 ? "zianutilities.pase.ui.tip_missing_one" : "zianutilities.pase.ui.tip_missing_many", missing == 1 ? "Falta %s XP para alcanzar: %s" : "Faltan %s XP para alcanzar: %s", num(missing),
          extraPage ? Tr.s("zianutilities.pase.ui.hdr_extra", "Extra %s", level) : Tr.s("zianutilities.pase.ui.hdr_level", "Nivel %s", level))).withStyle(ChatFormatting.GOLD));
      tip.add(Component.literal(Tr.s("zianutilities.pase.ui.tip_missing_now", "Ahora: %s / %s XP del nivel", num(extraPage ? state.extraInto() : state.xpInto()), num(extraPage ? state.extraXp() : state.xpPerLevel()))).withStyle(ChatFormatting.GRAY));
      tip.add(Component.literal(stateText(st)).withStyle(ChatFormatting.GRAY));
    } else tip.add(Component.literal(stateText(st)));
    if (st == CellState.AVAILABLE || st == CellState.RETRY) tip.add(Component.literal(Tr.s("zianutilities.pase.ui.tip_click_claim", "Clic para reclamar")).withStyle(ChatFormatting.GREEN));
    return tip;
  }

  /** XP the player still needs to reach {@code level} of this page (normal or extra), from the numbers the server sent. */
  private long missing(int level, boolean extra) {
    return PaseScreenModel.xpMissing(state.maxLevel(), state.xpPerLevel(), state.extraXp(), extra, level, state.level(), state.xpInto(), state.extra(), state.extraInto());
  }

  /** "Faltan 1.200 XP" when it fits the card, else "1.200 XP", else "1,2k XP": one size, one line (the tooltip has the exact figure). */
  private String missingLabel(long missing, int w) {
    String full = Tr.s(missing == 1 ? "zianutilities.pase.ui.card_missing_full_one" : "zianutilities.pase.ui.card_missing_full_many", missing == 1 ? "Falta %s XP" : "Faltan %s XP", num(missing));
    if (font.width(full) <= w) return full;
    String shortForm = Tr.s("zianutilities.pase.ui.card_missing_short", "Faltan %s", num(missing));
    if (font.width(shortForm) <= w) return shortForm;
    String compact = missing >= 1_000_000 ? String.format(Locale.ROOT, "%.1fM", missing / 1_000_000.0) : String.format(Locale.ROOT, "%.1fk", missing / 1000.0);
    String lang = Minecraft.getInstance().options.languageCode;
    if (lang != null && lang.toLowerCase(Locale.ROOT).startsWith("es")) compact = compact.replace('.', ',');
    return ellipsize(Tr.s("zianutilities.pase.ui.card_missing_short", "Faltan %s", compact), w);
  }

  private static String shortName(Reward r, ItemStack stack) {
    return switch (r.kind()) {
      case ITEM -> (stack.isEmpty() ? nice(r.text()) : stack.getHoverName().getString()) + (r.amount() > 1 ? " ×" + r.amount() : "");
      case COINS -> num(r.amount()) + " " + itemName(r.text());
      case POKEMON -> r.text().isEmpty() ? Tr.s("zianutilities.pase.ui.pokemon_random", "Pokémon al azar") : nice(r.text());
      case HIDDEN -> Tr.s("zianutilities.pase.ui.reward_hidden", "Premio sorpresa");
      case RANDOM -> Tr.s("zianutilities.pase.ui.reward_random", "Premio aleatorio");
    };
  }

  /** The tooltip lines of a random prize: every possible result and its chance, in the order of the file. */
  private static List<Component> chances(Reward r) {
    long total = 0;
    for (PaseScreenModel.Choice c : r.choices()) total += Math.max(0, c.weight());
    List<Component> out = new ArrayList<>();
    for (PaseScreenModel.Choice c : r.choices()) {
      double pct = total <= 0 ? 0 : 100.0 * c.weight() / total;
      String chance = String.format(Locale.ROOT, pct < 10 && pct != Math.rint(pct) ? "%.1f" : "%.0f", pct);
      String lang = Minecraft.getInstance().options.languageCode;
      if (lang != null && lang.toLowerCase(Locale.ROOT).startsWith("es")) chance = chance.replace('.', ',');
      out.add(Component.literal(Tr.s("zianutilities.pase.ui.random_chance", "  %s %% · %s", chance, describe(c.reward()))).withStyle(ChatFormatting.GRAY));
    }
    return out;
  }

  /** "Aleatorio · solo legendarios · shiny · IV 20-31 · nivel 30": what the Pokemon of a card can be. */
  private static String pokemonFilters(Reward r) {
    List<String> parts = new ArrayList<>();
    parts.add(r.text().isEmpty() ? Tr.s("zianutilities.pase.ui.pk_random", "Aleatorio") : nice(r.text()));
    if (r.has(Reward.LEGENDARY_ONLY)) parts.add(Tr.s("zianutilities.pase.ui.pk_legend_only", "solo legendarios"));
    if (r.has(Reward.LEGENDARY_NONE)) parts.add(Tr.s("zianutilities.pase.ui.pk_legend_none", "sin legendarios"));
    if (r.has(Reward.SHINY)) parts.add(Tr.s("zianutilities.pase.ui.pk_shiny", "shiny"));
    if (r.has(Reward.ALPHA)) parts.add(Tr.s("zianutilities.pase.ui.pk_alpha", "alfa"));
    if (r.ivMin() > 0 || r.ivMax() < 31) parts.add(Tr.s("zianutilities.pase.ui.pk_iv", "IV %s-%s", r.ivMin(), r.ivMax()));
    parts.add(Tr.s("zianutilities.pase.ui.pk_level", "nivel %s", r.amount()));
    return String.join(" · ", parts);
  }

  private static ItemStack item(String id) {
    ResourceLocation key = ResourceLocation.tryParse(id);
    return key == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(key).map(ItemStack::new).orElse(ItemStack.EMPTY);
  }

  private static String describe(Reward r) {
    return switch (r.kind()) {
      case ITEM -> {
        ItemStack s = item(r.text());
        yield (r.amount() > 1 ? r.amount() + "x " : "") + (s.isEmpty() ? nice(r.text()) : s.getHoverName().getString());
      }
      case COINS -> num(r.amount()) + " " + itemName(r.text());
      case POKEMON -> (r.text().isEmpty() ? Tr.s("zianutilities.pase.ui.pokemon_random", "Pokémon al azar") : nice(r.text())) + " " + Tr.s("zianutilities.pase.ui.pokemon_level", "(nivel %s)", r.amount());
      case HIDDEN -> Tr.s("zianutilities.pase.ui.reward_hidden", "Premio sorpresa");
      case RANDOM -> Tr.s("zianutilities.pase.ui.reward_random", "Premio aleatorio");
    };
  }

  /** The client's translated item name (AveCoins: "Moneda de Cobre"), or the id made readable if the item is unknown. */
  private static String itemName(String id) {
    ItemStack s = item(id);
    return s.isEmpty() ? nice(id) : s.getHoverName().getString();
  }

  private static String nice(String id) {
    String s = id.substring(id.indexOf(':') + 1).replace('_', ' ');
    return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  private static String stateText(CellState s) {
    return switch (s) {
      case AVAILABLE -> Tr.s("zianutilities.pase.ui.state_available", "Listo para reclamar");
      case CLAIMED -> Tr.s("zianutilities.pase.ui.state_claimed", "Reclamado");
      case FUTURE -> Tr.s("zianutilities.pase.ui.state_future", "Aún no alcanzado");
      case LOCKED -> Tr.s("zianutilities.pase.ui.state_locked", "Pista de pago: se compra en la tienda");
      case REVIEW -> Tr.s("zianutilities.pase.ui.state_review", "En revisión por un admin");
      case RETRY -> Tr.s("zianutilities.pase.ui.state_retry", "No se pudo entregar (¿inventario lleno?): libera espacio y reclama otra vez");
      case NONE -> "";
    };
  }

  private int missionsTop() { return oy() + PANEL_Y + PAD + 2; }

  /**
   * Where the rows of the missions tab sit: a daily block, then (when there are any) the weekly block. Every row is ROW_H tall (a standard 18 px
   * button plus 2 px each side), never squeezed; when the blocks do not fit the panel they scroll with the mouse wheel.
   */
  private record Geo(int dailyY, int weeklyHeadY, int weeklyY, int viewTop, int viewBottom, int maxScroll) {}

  private int scroll;

  private Geo geo() {
    int nd = Math.max(1, state.missions().size()), nw = state.weekly().size();
    int viewTop = missionsTop(), viewBottom = panelBottom() - PAD;
    int content = SECTION_HEAD + nd * ROW_STEP + (nw == 0 ? 0 : SECTION_GAP + SECTION_HEAD + nw * ROW_STEP);
    int max = Math.max(0, content - (viewBottom - viewTop));
    scroll = Math.max(0, Math.min(scroll, max));
    int dailyY = viewTop + SECTION_HEAD - scroll, headY = dailyY + nd * ROW_STEP + SECTION_GAP;
    return new Geo(dailyY, headY, headY + SECTION_HEAD, viewTop, viewBottom, max);
  }

  @Override
  protected boolean canvasMouseScrolled(double x, double y, double dx, double dy) {
    if (roulette == null && tab == 1 && geo().maxScroll() > 0) {
      scroll = Math.max(0, Math.min(geo().maxScroll(), scroll - (int) Math.signum(dy) * ROW_STEP));
      rebuildWidgets();
      return true;
    }
    return super.canvasMouseScrolled(x, y, dx, dy);
  }

  private void deliverButtons(List<PaseNetwork.Mission> list, int top, Geo geo) {
    int y = top;
    for (PaseNetwork.Mission m : list) {
      if (m.type() == MissionType.DELIVER_ITEMS && !m.done()) {
        int[] b = deliverBox(y, ROW_H);
        if (b[1] >= geo.viewTop() && b[1] + b[3] <= geo.viewBottom()) addRenderableWidget(new Btn(b[0], b[1], b[2], b[3], deliverLabel(), true, true, () -> PaseNetwork.send(state, PaseNetwork.KIND_DELIVER, state.season(), state.page().index(), m.id())));
      }
      y += ROW_STEP;
    }
  }

  private String deliverLabel() { return Tr.s("zianutilities.pase.ui.deliver", "Entregar"); }

  /** {x, y, w, h} of the Deliver button of a row of height {@code h}: the text plus 6 px a side (at least DELIVER_W), centered in the row, 6 px from the bar. */
  private int[] deliverBox(int rowY, int h) {
    int w = Math.max(DELIVER_W, font.width(deliverLabel()) + 12), bh = Math.min(FOOT_H, h - 4);
    return new int[] {missionBarX() - 6 - w, rowY + (h - bh) / 2, w, bh};
  }

  /** Left edge of the progress bar; the Deliver button sits to its left. */
  private int missionBarX() {
    int x = left() + PAD + 2, w = cw() - 2 * PAD - 4;
    return x + w - 6 - font.width(Tr.s("zianutilities.pase.ui.mission_xp", "+%s XP", num(9_999))) - 8 - Math.max(40, w / 3);
  }

  private static String clock(long seconds) {
    long d = seconds / 86400;
    String hms = String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600 % 24, seconds / 60 % 60, seconds % 60);
    return d > 0 ? d + "d " + hms : hms;
  }

  private void drawMissions(GuiGraphics g, int x, int w) {
    long since = (System.nanoTime() - received) / 1_000_000_000L;
    Geo geo = geo();
    int cx = width / 2, top = geo.dailyY() - SECTION_HEAD;
    canvasScissor(g, x - 1, geo.viewTop() - 2, x + w + 1, geo.viewBottom() + 2);
    sectionHead(g, geo, top, Tr.s("zianutilities.pase.ui.missions_title", "Misiones de hoy"), Tr.s("zianutilities.pase.ui.reset", "Reinicio en %s", clock(Math.max(0, state.resetSeconds() - since))));
    if (state.missions().isEmpty()) cstr(g, Tr.s("zianutilities.pase.ui.no_missions", "Hoy no hay misiones."), cx, geo.dailyY() + 6, ZianTheme.TEXT_MUTED);
    missionRows(g, x, w, geo.dailyY(), state.missions(), geo);
    if (!state.weekly().isEmpty()) {
      String reset = Tr.s("zianutilities.pase.ui.weekly_reset", "Se reinicia en %s", clock(Math.max(0, state.weekResetSeconds() - since)));
      String earned = Tr.s("zianutilities.pase.ui.weekly_xp", "XP de la semana: %s / %s", num(state.weeklyXp()), num(state.weeklyCap()));
      sectionHead(g, geo, geo.weeklyHeadY(), Tr.s("zianutilities.pase.ui.weekly_title", "Retos de la semana"), reset + " · " + earned);
      missionRows(g, x, w, geo.weeklyY(), state.weekly(), geo);
    }
    g.disableScissor();
    if (geo.maxScroll() > 0) {
      int trackH = geo.viewBottom() - geo.viewTop(), thumb = Math.max(12, trackH * trackH / (trackH + geo.maxScroll()));
      int ty = geo.viewTop() + (trackH - thumb) * scroll / geo.maxScroll();
      g.fill(x + w + 3, ty, x + w + 5, ty + thumb, ZianTheme.GOLD_DARK);
    }
  }

  private void sectionHead(GuiGraphics g, Geo geo, int y, String title, String sub) {
    trackOn = y >= geo.viewTop() - 2 && y + 20 <= geo.viewBottom();
    cstr(g, title, width / 2, y, ZianTheme.GOLD);
    cstr(g, sub, width / 2, y + 11, ZianTheme.TEXT_MUTED);
    trackOn = true;
  }

  private void missionRows(GuiGraphics g, int x, int w, int top, List<PaseNetwork.Mission> list, Geo geo) {
    int y = top;
    for (PaseNetwork.Mission m : list) {
      int h = ROW_H;
      /* Texts of a row that the scroll cuts are not checked (the scissor clips them on purpose). */
      trackOn = y >= geo.viewTop() && y + h <= geo.viewBottom();
      int[] row = {x, y, x + w, y + h};
      g.fill(x, y, x + w, y + h, ZianTheme.BUTTON);
      g.renderOutline(x, y, w, h, m.done() ? ZianTheme.GOLD : ZianTheme.BUTTON_DISABLED);
      int ty = y + (h - 8) / 2;
      String xp = Tr.s("zianutilities.pase.ui.mission_xp", "+%s XP", num(m.xp()));
      int xpW = font.width(xp), barW = Math.max(40, w / 3), barX = missionBarX();
      boolean deliver = m.type() == MissionType.DELIVER_ITEMS && !m.done();
      int[] db = deliver ? deliverBox(y, h) : null;
      if (deliver) track("[" + deliverLabel() + "]", db[0], db[1], db[2], db[3], null);
      int nameRoom = (deliver ? db[0] : barX) - 6 - (x + 6);
      String name = ellipsize(m.name().getString(), nameRoom);
      str(g, name, x + 6, ty, m.done() ? ZianTheme.GOLD_TEXT : ZianTheme.TEXT, row);
      g.fill(barX, y + h / 2 - 5, barX + barW, y + h / 2 + 5, ZianTheme.PANEL);
      g.fill(barX, y + h / 2 - 5, barX + barW * Math.min(m.progress(), m.target()) / Math.max(1, m.target()), y + h / 2 + 5, ZianTheme.GOLD_DARK);
      String prog = m.done() ? "✔" : num(m.progress()) + "/" + num(m.target());
      cstr(g, prog, barX + barW / 2, ty, ZianTheme.TEXT, row);
      str(g, xp, x + w - 6 - xpW, ty, ZianTheme.GOLD, row);
      y += ROW_STEP;
    }
    trackOn = true;
  }

  private static String num(long n) {
    String lang = Minecraft.getInstance().options.languageCode;
    String s = String.format(Locale.ROOT, "%,d", n);
    return lang != null && lang.toLowerCase(Locale.ROOT).startsWith("es") ? s.replace(',', '.') : s;
  }

  // ---------------------------------------------------------------- roulette

  private int rouletteX() { return (width - ROULETTE_W) / 2; }

  private int rouletteH() { return spinning() ? ROULETTE_SPIN_H : ROULETTE_END_H; }

  private int rouletteY() { return oy() + (VIEW_H - rouletteH()) / 2; }

  /** {close x, retry x or -1, y, close w, retry w}: the buttons under the result, centered together. */
  private int[] rouletteButtons() {
    int closeW = 90, retryW = 150, y = rouletteY() + rouletteH() - 28;
    boolean retry = !roulette.delivered();
    int total = closeW + (retry ? GAP * 2 + retryW : 0), x = width / 2 - total / 2;
    return new int[] {x, retry ? x + closeW + GAP * 2 : -1, y, closeW, retryW};
  }

  private void button(GuiGraphics g, int x, int y, int w, String label, boolean gold, int mx, int my) {
    boolean hot = mx >= x && mx < x + w && my >= y && my < y + NAV_BTN_H;
    g.fill(x, y, x + w, y + NAV_BTN_H, gold ? (hot ? ZianTheme.BUTTON_GOLD_HOVER : ZianTheme.BUTTON_GOLD) : (hot ? ZianTheme.BUTTON_HOVER : ZianTheme.BUTTON));
    g.renderOutline(x, y, w, NAV_BTN_H, gold || hot ? ZianTheme.GOLD : ZianTheme.GOLD_DARK);
    cstr(g, label, x + w / 2, y + (NAV_BTN_H - 8) / 2, ZianTheme.TEXT);
  }

  private void slot(GuiGraphics g, Reward r, int x, int y, int w) {
    g.fill(x + 1, y, x + w - 1, y + STRIP_H, ZianTheme.BUTTON);
    g.renderOutline(x + 1, y, w - 2, STRIP_H, ZianTheme.BUTTON_DISABLED);
    ItemStack stack = RewardIcons.of(r.kind(), r.text());
    int cx = x + w / 2;
    if (!stack.isEmpty()) g.renderItem(stack, cx - 8, y + 6);
    else g.drawCenteredString(font, RewardIcons.glyph(r.kind()), cx, y + 10, ZianTheme.GOLD);
    List<String> names = wrapLines(shortName(r, stack), w - 6, 2);
    for (int i = 0; i < names.size(); i++) g.drawCenteredString(font, names.get(i), cx, y + 27 + i * 10, ZianTheme.TEXT);
  }

  private void drawRoulette(GuiGraphics g, int mx, int my) {
    g.fill(0, 0, width, height, 0xCC000000);
    int bx = rouletteX(), by = rouletteY(), cx = width / 2, sy = by + 24;
    box(g, bx, by, ROULETTE_W, rouletteH());
    cstr(g, Tr.s("zianutilities.pase.ui.roulette_title", "Ruleta de premios · Nivel extra %s", roulette.level()), cx, by + 8, ZianTheme.GOLD);
    if (spinning()) {
      double t = Math.min(1.0, (System.nanoTime() - rouletteStart) / (double) SPIN_NANOS), eased = 1 - Math.pow(1 - t, 3);
      List<Reward> strip = new ArrayList<>(roulette.fillers());
      int at = strip.size();
      strip.add(roulette.result());
      for (int i = 0; i < 4 && i < roulette.fillers().size(); i++) strip.add(roulette.fillers().get(i));
      int sx = bx + 10, sw = ROULETTE_W - 20;
      double x0 = sx + sw / 2.0 - eased * (at + 0.5) * SLOT_W;
      canvasScissor(g, sx, sy, sx + sw, sy + STRIP_H);
      for (int i = 0; i < strip.size(); i++) {
        int x = (int) Math.round(x0 + i * SLOT_W);
        if (x + SLOT_W >= sx && x <= sx + sw) slot(g, strip.get(i), x, sy, SLOT_W);
      }
      g.disableScissor();
      g.fill(cx - 1, sy - 4, cx + 1, sy + STRIP_H + 4, ZianTheme.GOLD);
      cstr(g, Tr.s("zianutilities.pase.ui.roulette_skip", "Haz clic o pulsa Esc para saltar"), cx, by + rouletteH() - 20, ZianTheme.TEXT_MUTED);
      return;
    }
    Reward r = roulette.result();
    ItemStack stack = RewardIcons.of(r.kind(), r.text());
    g.pose().pushPose();
    g.pose().translate(cx - 16, sy + 2, 0);
    g.pose().scale(2f, 2f, 1f);
    if (!stack.isEmpty()) g.renderItem(stack, 0, 0);
    else cstr(g, RewardIcons.glyph(r.kind()), 8, 4, ZianTheme.GOLD);
    g.pose().popPose();
    String name = describe(r);
    cstr(g, font.plainSubstrByWidth(name, ROULETTE_W - 24), cx, sy + 40, ZianTheme.TEXT);
    String status = roulette.delivered() ? Tr.s("zianutilities.pase.ui.roulette_delivered", "Entregado") : Tr.s("zianutilities.pase.ui.roulette_pending", "Pendiente: no se pudo entregar. Libera espacio en el inventario y pulsa Reintentar entrega.");
    var lines = font.split(Component.literal(status), ROULETTE_W - 24);
    for (int i = 0; i < Math.min(2, lines.size()); i++) {
      g.drawCenteredString(font, lines.get(i), cx, sy + 54 + i * 10, roulette.delivered() ? GREEN : ORANGE);
      if (DEBUG_LAYOUT) track(status + "#" + i, cx - font.width(lines.get(i)) / 2, sy + 54 + i * 10, font.width(lines.get(i)), 8, null);
    }
    int[] b = rouletteButtons();
    button(g, b[0], b[2], b[3], Tr.s("ui.zianutilities.4b0816bbd5e9", "Cerrar"), false, mx, my);
    if (b[1] >= 0) button(g, b[1], b[2], b[4], Tr.s("zianutilities.pase.ui.retry_delivery_btn", "Reintentar entrega"), true, mx, my);
  }

  @Override
  protected boolean canvasMouseClicked(double x, double y, int button) {
    if (roulette == null) {
      if (super.canvasMouseClicked(x, y, button)) return true;
      if (tab == 0 && button == 0)
        for (int[] c : claimable)
          if (x >= c[0] && x < c[0] + c[2] && y >= c[1] && y < c[1] + c[3]) {
            PaseNetwork.sendClaimOne(state, state.season(), state.page().index(), c[5], c[4]);
            return true;
          }
      return false;
    }
    if (spinning()) {
      rouletteSkipped = true;
      return true;
    }
    int[] b = rouletteButtons();
    boolean row = y >= b[2] && y < b[2] + NAV_BTN_H;
    if (row && x >= b[0] && x < b[0] + b[3]) roulette = null;
    else if (row && b[1] >= 0 && x >= b[1] && x < b[1] + b[4]) ask(PaseNetwork.KIND_CLAIM, state.season(), state.page().index());
    return true;
  }

  /** Enter in the level box: the page of that level; a number out of range is moved into 1..last level. */
  private void goTo() {
    String text = gotoBox == null ? "" : gotoBox.getValue().trim();
    if (text.isEmpty()) return;
    int level = (int) Math.max(1, Math.min(state.maxLevel(), Long.parseLong(text.length() > 9 ? "999999999" : text)));
    ask(PaseNetwork.KIND_PAGE, state.season(), (level - 1) / PaseScreenModel.PAGE_SIZE);
  }

  @Override
  public boolean keyPressed(int key, int scan, int modifiers) {
    if (roulette == null && gotoBox != null && gotoBox.isFocused() && (key == 257 || key == 335)) {
      goTo();
      return true;
    }
    if (roulette != null && key == 256) {
      if (spinning()) rouletteSkipped = true;
      else roulette = null;
      return true;
    }
    return roulette != null || super.keyPressed(key, scan, modifiers);
  }

  @Override
  public void tick() {
    super.tick();
    if (++ticks % 200 == 0) ask(PaseNetwork.KIND_PAGE, state.season(), state.page().index());
  }

  @Override
  public void onClose() {
    ask(PaseNetwork.KIND_CLOSE, state.season(), 0);
    super.onClose();
  }

  @Override
  public boolean isPauseScreen() { return false; }

  private static final class Btn extends AbstractButton {
    private final Runnable action;
    private final boolean gold;
    /** Shown while the pointer is over it (also when it is disabled: it says why). */
    final List<Component> tip;

    Btn(int x, int y, int w, int h, String label, boolean gold, boolean enabled, Runnable action) {
      this(x, y, w, h, label, gold, enabled, action, List.of());
    }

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
