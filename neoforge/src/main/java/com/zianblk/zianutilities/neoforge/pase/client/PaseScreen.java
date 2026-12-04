package com.zianblk.zianutilities.neoforge.pase.client;

import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Cell;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.CellState;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Kind;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Reward;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Row;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.client.ResponsiveScreen;
import com.zianblk.zianutilities.neoforge.client.ZianTheme;
import com.zianblk.zianutilities.neoforge.pase.PaseNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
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
  static final int VIEW_W = 520, VIEW_H = 330, MARGIN = 6, FOOT_H = 18, HEAD_H = 16;
  private static final int CLAIM_W = 112, DELIVER_W = 58, NAV_W = 76, PROG_Y = 28, PROG_H = 44, PANEL_Y = 78, PAD = 4, LABEL_W = 50, GAP = 4, CARD_H = 88;
  // Colors of the reference render that ZianTheme does not have yet (violet = premium track, orange = pending, green = claimed). Kept here: a new token means a new ZianTheme version in every mod.
  private static final int LILAC = 0xFFB590E8, ORANGE = 0xFFE8A33D, GREEN = 0xFF88D5AD, CLAIMED_SCRIM = 0x66000000;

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
        old.lastPage[state.season()] = state.page().index();
        old.received = System.nanoTime();
        old.rebuildWidgets();
      }
    });
  }

  private int cw() { return VIEW_W - 2 * MARGIN; }

  private int left() { return (width - cw()) / 2; }

  /** The content block is VIEW_W x VIEW_H and sits in the middle of a bigger canvas. */
  private int oy() { return Math.max(0, (height - VIEW_H) / 2); }

  private int footY() { return oy() + VIEW_H - MARGIN - FOOT_H; }

  private int panelBottom() { return footY() - MARGIN; }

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
    // Footer, right-aligned: previous page, next page, claim all. Missions have no pages.
    int pages = state.page().pages(), idx = state.page().index(), fy = footY();
    long n = state.claimable();
    rx = x + w - CLAIM_W;
    addRenderableWidget(new Btn(rx, fy, CLAIM_W, FOOT_H, n > 0 ? Tr.s("zianutilities.pase.ui.claim_all", "Reclamar todo (%s)", n) : Tr.s("zianutilities.pase.ui.claim_all_none", "Reclamar todo"), n > 0, n > 0,
        () -> ask(PaseNetwork.KIND_CLAIM, state.season(), idx)));
    if (tab == 1) {
      int y = missionsTop() + 28, step = missionStep(y);
      for (PaseNetwork.Mission m : state.missions()) {
        if (m.type() == MissionType.DELIVER_ITEMS && !m.done()) {
          int h = step - 4, bx = missionBarX() - GAP - DELIVER_W;
          addRenderableWidget(new Btn(bx, y + 3, DELIVER_W, h - 6, Tr.s("zianutilities.pase.ui.deliver", "Entregar"), true, true, () -> PaseNetwork.send(state, PaseNetwork.KIND_DELIVER, state.season(), state.page().index(), m.id())));
        }
        y += step;
      }
    }
    if (tab == 0) {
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

  /** Text wrapped to {@code w} and centered on {@code cx}, at most {@code lines} lines; a longer text ends in an ellipsis. */
  private void wrapped(GuiGraphics g, String text, int cx, int y, int w, int color, int lines) {
    /* A single word wider than the card (a currency name) is drawn smaller instead of being cut in the middle. */
    float scale = 1f;
    for (String word : text.split(" ")) scale = Math.min(scale, (float) w / Math.max(1, font.width(word)));
    if (scale >= 1f) {
      wrappedPlain(g, text, cx, y, w, color, lines);
      return;
    }
    scale = Math.max(0.6f, scale);
    g.pose().pushPose();
    g.pose().translate(cx, y, 0);
    g.pose().scale(scale, scale, 1f);
    wrappedPlain(g, text, 0, 0, (int) (w / scale), color, lines);
    g.pose().popPose();
  }

  private void wrappedPlain(GuiGraphics g, String text, int cx, int y, int w, int color, int lines) {
    var parts = font.getSplitter().splitLines(text, w, net.minecraft.network.chat.Style.EMPTY);
    for (int i = 0; i < Math.min(lines, parts.size()); i++) {
      String line = parts.get(i).getString();
      if (i == lines - 1 && parts.size() > lines) line = font.plainSubstrByWidth(line, w - font.width("…")) + "…";
      g.drawCenteredString(font, line, cx, y + i * 9, color);
    }
  }

  @Override
  protected void renderCanvas(GuiGraphics g, int mx, int my, float partial) {
    g.fill(0, 0, width, height, ZianTheme.PANEL);
    int x = left(), w = cw(), top = oy();
    // The title never runs under the header buttons (a season id can be long).
    int room = w - 64 - (state.previousId().isEmpty() ? 1 : 2) * (GAP + 78) - GAP;
    g.drawString(font, font.plainSubstrByWidth(Tr.s("zianutilities.pase.ui.title_season", "Pase de batalla · %s", state.seasonId()), room), x, top + MARGIN + (HEAD_H - 8) / 2, ZianTheme.GOLD);
    drawProgress(g, x, top + PROG_Y, w);
    int py = top + PANEL_Y, pb = panelBottom();
    box(g, x, py, w, pb - py);
    List<Component> tip = List.of();
    if (tab == 0) tip = drawPass(g, py, mx, my);
    else drawMissions(g, x + PAD + 2, missionsTop(), w - 2 * PAD - 4);
    if (!tip.isEmpty()) queueTooltip(tip);
    super.renderCanvas(g, mx, my, partial);
    if (tab == 0) drawNotice(g, x, w);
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
    g.pose().popPose();
    // Right: two lines, right aligned.
    int rw = 200, rr = x + w - 8;
    String days = Tr.s("zianutilities.pase.ui.days_left", "Quedan %s días", state.daysLeft()) + " · ";
    String prem = state.premium() ? Tr.s("zianutilities.pase.ui.premium_on", "Premium activo") : Tr.s("zianutilities.pase.ui.premium_off", "Tienda");
    int pw = font.width(prem);
    g.drawString(font, prem, rr - pw, cy - 10, state.premium() ? LILAC : ZianTheme.TEXT_MUTED);
    g.drawString(font, days, rr - pw - font.width(days), cy - 10, ZianTheme.TEXT);
    String today = Tr.s("zianutilities.pase.ui.today_xp", "XP de hoy: %s / %s", num(state.today()), num(state.capTotal())) + " · ";
    String boost = state.boost() ? Tr.s("zianutilities.pase.ui.boost_on", "x2 activo") : Tr.s("zianutilities.pase.ui.boost_off", "x2 inactivo");
    int bw = font.width(boost);
    g.drawString(font, boost, rr - bw, cy + 2, state.boost() ? ZianTheme.GOLD : ZianTheme.TEXT_MUTED);
    g.drawString(font, today, rr - bw - font.width(today), cy + 2, ZianTheme.TEXT);
    // Center: bar with the XP text under it.
    int bx = ix + 8 + font.width(lvl) * 2, bwid = rr - rw - 8 - bx, by = cy - 9;
    long into = complete ? state.extraInto() : state.xpInto(), per = complete ? state.extraXp() : state.xpPerLevel();
    g.fill(bx, by, bx + bwid, by + 10, ZianTheme.BUTTON);
    g.fill(bx, by, bx + (int) (bwid * Math.min(1.0, per == 0 ? 0 : (double) into / per)), by + 10, ZianTheme.GOLD_DARK);
    g.renderOutline(bx, by, bwid, 10, ZianTheme.GOLD_DARK);
    String xp = complete
        ? Tr.s("zianutilities.pase.ui.xp_extra", "%s / %s XP para el extra %s", num(into), num(per), state.extra() + 1)
        : Tr.s("zianutilities.pase.ui.xp_next", "%s / %s XP para el nivel %s", num(into), num(per), state.level() + 1);
    g.drawCenteredString(font, xp, bx + bwid / 2, by + 14, ZianTheme.TEXT);
  }

  private List<Component> drawPass(GuiGraphics g, int py, int mx, int my) {
    boolean extra = state.page().extra();
    int cw = cardW(), x0 = cardsX();
    int curLevel = extra ? state.extra() : state.level();
    List<Row> rows = state.page().rows();
    /* The header is as tall as its tallest column (level, "(tú)", "hito"), plus a small gap; the block is centered in the panel. */
    int hdrLines = 1;
    for (Row r : rows) hdrLines = Math.max(hdrLines, 1 + (r.level() == curLevel && curLevel > 0 ? 1 : 0) + (!extra && r.level() % 10 == 0 ? 1 : 0));
    int hdrH = hdrLines * 9, block = hdrH + 5 + CARD_H + (extra ? 0 : GAP + CARD_H);
    int hy = py + Math.max(PAD, (panelBottom() - py - block) / 2), fy = hy + hdrH + 5, sy = fy + CARD_H + GAP;
    for (int i = 0; i < rows.size(); i++) {
      Row row = rows.get(i);
      int cx = x0 + i * (cw + GAP) + cw / 2;
      boolean hito = !extra && row.level() % 10 == 0, you = row.level() == curLevel && curLevel > 0;
      String h = extra ? Tr.s("zianutilities.pase.ui.hdr_extra", "Extra %s", row.level()) : Tr.s("zianutilities.pase.ui.hdr_level", "Nivel %s", row.level());
      int color = you || hito ? ZianTheme.GOLD : ZianTheme.TEXT_MUTED, ly = hy + 1;
      // The level, then (you) and milestone each on their own line so no word is split.
      wrapped(g, h, cx, ly, cw, color, 1);
      if (you) wrapped(g, Tr.s("zianutilities.pase.ui.hdr_you", "(tú)"), cx, ly += 9, cw, color, 1);
      if (hito) wrapped(g, Tr.s("zianutilities.pase.ui.hdr_milestone", "hito"), cx, ly + 9, cw, color, 1);
    }
    int lx = left() + PAD + LABEL_W / 2, paidY = extra ? fy : sy;
    if (!extra) g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.row_free", "GRATIS"), lx, fy + CARD_H / 2 - 4, ZianTheme.GOLD);
    g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.row_premium", "PREMIUM"), lx, paidY + CARD_H / 2 - 4, LILAC);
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
    var lines = font.split(Component.literal(text), w - CLAIM_W - 2 * NAV_W - 4 * GAP);
    int n = Math.min(2, lines.size()), ty = footY() + (FOOT_H - n * 9) / 2 + 1;
    for (int i = 0; i < n; i++) g.drawString(font, lines.get(i), x, ty + i * 9, ORANGE);
  }

  private static List<Component> merge(List<Component> a, List<Component> b) { return b.isEmpty() ? a : b; }

  private List<Component> card(GuiGraphics g, Cell c, int level, boolean paid, boolean hito, int x, int y, int w, int mx, int my) {
    int h = CARD_H, track = paid ? LILAC : ZianTheme.GOLD;
    CellState st = c.state();
    if (st == CellState.NONE) {
      g.renderOutline(x, y, w, h, ZianTheme.BUTTON);
      return List.of();
    }
    int border = switch (st) {
      case AVAILABLE -> ZianTheme.GOLD;
      case REVIEW -> ORANGE;
      default -> hito ? track : ZianTheme.BUTTON_DISABLED;
    };
    g.fill(x, y, x + w, y + h, ZianTheme.BUTTON);
    g.renderOutline(x, y, w, h, border);
    if (hito) g.renderOutline(x + 1, y + 1, w - 2, h - 2, border);
    g.fill(x, y, x + w, y + 3, track);
    int cx = x + w / 2, inner = w - 6;
    boolean dim = st == CellState.CLAIMED || st == CellState.FUTURE || st == CellState.LOCKED;
    g.drawCenteredString(font, String.valueOf(level), cx, y + 5, hito ? ZianTheme.GOLD : ZianTheme.TEXT_MUTED);
    int bx = cx - 10, by = y + 15;
    g.fill(bx, by, bx + 20, by + 20, ZianTheme.PANEL);
    g.renderOutline(bx, by, 20, 20, ZianTheme.BUTTON_DISABLED);
    Reward first = c.rewards().get(0);
    ItemStack stack = first.kind() == Kind.ITEM ? item(first.text()) : ItemStack.EMPTY;
    if (!stack.isEmpty()) g.renderItem(stack, bx + 2, by + 2);
    else g.drawCenteredString(font, switch (first.kind()) { case COINS -> "$"; case POKEMON -> "P"; default -> "?"; }, cx, by + 6, ZianTheme.GOLD);
    String name = shortName(first, stack) + (c.rewards().size() > 1 ? " +" + (c.rewards().size() - 1) : "");
    wrapped(g, name, cx, y + 38, inner, dim ? ZianTheme.TEXT_MUTED : ZianTheme.TEXT, 3);
    if (st == CellState.CLAIMED) g.fill(x + 1, y + 3, x + w - 1, y + h - 1, CLAIMED_SCRIM);
    int sc = switch (st) {
      case CLAIMED -> GREEN;
      case AVAILABLE -> ZianTheme.GOLD;
      case REVIEW -> ORANGE;
      default -> ZianTheme.TEXT_MUTED;
    };
    String label = switch (st) {
      case CLAIMED -> Tr.s("zianutilities.pase.ui.card_claimed", "Reclamada");
      case AVAILABLE -> Tr.s("zianutilities.pase.ui.card_available", "Disponible");
      case REVIEW -> Tr.s("zianutilities.pase.ui.card_pending", "Pendiente");
      case LOCKED -> Tr.s("zianutilities.pase.ui.card_shop", "Bloqueado · tienda");
      default -> Tr.s("zianutilities.pase.ui.card_locked", "Bloqueada");
    };
    int lines = Math.min(2, font.split(Component.literal(label), inner).size());
    wrapped(g, label, cx, y + h - 3 - lines * 9, inner, sc, 2);
    if (mx < x || mx >= x + w || my < y || my >= y + h) return List.of();
    List<Component> tip = new ArrayList<>();
    for (Reward r : c.rewards()) tip.add(Component.literal(describe(r)));
    tip.add(Component.literal(stateText(st)));
    return tip;
  }

  private String shortName(Reward r, ItemStack stack) {
    return switch (r.kind()) {
      case ITEM -> (stack.isEmpty() ? nice(r.text()) : stack.getHoverName().getString()) + (r.amount() > 1 ? " ×" + r.amount() : "");
      case COINS -> num(r.amount()) + " " + itemName(r.text());
      case POKEMON -> r.text().isEmpty() ? Tr.s("zianutilities.pase.ui.pokemon_random", "Pokémon al azar") : nice(r.text());
      case HIDDEN -> Tr.s("zianutilities.pase.ui.reward_hidden", "Premio sorpresa");
    };
  }

  private static ItemStack item(String id) {
    ResourceLocation key = ResourceLocation.tryParse(id);
    return key == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(key).map(ItemStack::new).orElse(ItemStack.EMPTY);
  }

  private String describe(Reward r) {
    return switch (r.kind()) {
      case ITEM -> {
        ItemStack s = item(r.text());
        yield (r.amount() > 1 ? r.amount() + "x " : "") + (s.isEmpty() ? nice(r.text()) : s.getHoverName().getString());
      }
      case COINS -> num(r.amount()) + " " + itemName(r.text());
      case POKEMON -> (r.text().isEmpty() ? Tr.s("zianutilities.pase.ui.pokemon_random", "Pokémon al azar") : nice(r.text())) + " " + Tr.s("zianutilities.pase.ui.pokemon_level", "(nivel %s)", r.amount());
      case HIDDEN -> Tr.s("zianutilities.pase.ui.reward_hidden", "Premio sorpresa");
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
      case NONE -> "";
    };
  }

  private int missionsTop() { return oy() + PANEL_Y + PAD + 2; }

  private int missionStep(int y) { return Math.min(28, Math.max(16, (panelBottom() - PAD - 2 - y) / Math.max(1, state.missions().size()))); }

  /** Left edge of the progress bar; the Deliver button sits to its left. */
  private int missionBarX() {
    int x = left() + PAD + 2, w = cw() - 2 * PAD - 4;
    return x + w - 6 - font.width(Tr.s("zianutilities.pase.ui.mission_xp", "+%s XP", num(9_999))) - 8 - Math.max(40, w / 3);
  }

  private void drawMissions(GuiGraphics g, int x, int top, int w) {
    int y = top;
    long left = Math.max(0, state.resetSeconds() - (System.nanoTime() - received) / 1_000_000_000L);
    String reset = Tr.s("zianutilities.pase.ui.reset", "Reinicio en %s", String.format(Locale.ROOT, "%02d:%02d:%02d", left / 3600, left / 60 % 60, left % 60));
    g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.missions_title", "Misiones de hoy"), width / 2, y, ZianTheme.GOLD);
    g.drawCenteredString(font, reset, width / 2, y + 11, ZianTheme.TEXT_MUTED);
    y += 28;
    if (state.missions().isEmpty()) {
      g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.no_missions", "Hoy no hay misiones."), width / 2, y + 6, ZianTheme.TEXT_MUTED);
      return;
    }
    int step = missionStep(y);
    for (PaseNetwork.Mission m : state.missions()) {
      int h = step - 4;
      g.fill(x, y, x + w, y + h, ZianTheme.BUTTON);
      g.renderOutline(x, y, w, h, m.done() ? ZianTheme.GOLD : ZianTheme.BUTTON_DISABLED);
      int ty = y + (h - 8) / 2;
      String xp = Tr.s("zianutilities.pase.ui.mission_xp", "+%s XP", num(m.xp()));
      int xpW = font.width(xp), barW = Math.max(40, w / 3), barX = missionBarX();
      int nameRoom = barX - (m.type() == MissionType.DELIVER_ITEMS && !m.done() ? GAP + DELIVER_W : 0) - GAP - (x + 6);
      String name = m.name().getString();
      if (font.width(name) > nameRoom) name = font.plainSubstrByWidth(name, Math.max(1, nameRoom - font.width("…"))) + "…";
      g.drawString(font, name, x + 6, ty, m.done() ? ZianTheme.GOLD_TEXT : ZianTheme.TEXT);
      g.fill(barX, y + h / 2 - 4, barX + barW, y + h / 2 + 4, ZianTheme.PANEL);
      g.fill(barX, y + h / 2 - 4, barX + barW * Math.min(m.progress(), m.target()) / Math.max(1, m.target()), y + h / 2 + 4, ZianTheme.GOLD_DARK);
      String prog = m.done() ? "✔" : num(m.progress()) + "/" + num(m.target());
      g.drawCenteredString(font, prog, barX + barW / 2, y + h / 2 - 4, ZianTheme.TEXT);
      g.drawString(font, xp, x + w - 6 - xpW, ty, ZianTheme.GOLD);
      y += step;
    }
  }

  private static String num(long n) {
    String lang = Minecraft.getInstance().options.languageCode;
    String s = String.format(Locale.ROOT, "%,d", n);
    return lang != null && lang.toLowerCase(Locale.ROOT).startsWith("es") ? s.replace(',', '.') : s;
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

    Btn(int x, int y, int w, int h, String label, boolean gold, boolean enabled, Runnable action) {
      super(x, y, w, h, Component.literal(label));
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
