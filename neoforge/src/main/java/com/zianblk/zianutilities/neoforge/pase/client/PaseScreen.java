package com.zianblk.zianutilities.neoforge.pase.client;

import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Cell;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.CellState;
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
  static final int VIEW_W = 400, VIEW_H = 312, MARGIN = 6, ROW = 16, ROWS = 10, FOOT_H = 18;
  private static final int LEVEL_COL = 44, TAB_H = 16, TAB_Y = 18, INFO_Y = 40, GRID_Y = 82;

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

  private int cw() { return Math.min(width - 2 * MARGIN, VIEW_W - 2 * MARGIN); }

  private int left() { return (width - cw()) / 2; }

  private int footY() { return height - MARGIN - FOOT_H; }

  private int gridBottom() { return GRID_Y + 12 + ROWS * ROW; }

  private void ask(byte kind, int season, int page) {
    PaseNetwork.send(state, kind, season, page);
  }

  @Override
  protected void init() {
    fitViewport(VIEW_W, VIEW_H);
    int x = left(), w = cw();
    // Tabs: pass, missions and (when offered) the previous season, centered as a group.
    List<Object[]> tabs = new ArrayList<>();
    tabs.add(new Object[] {Tr.s("zianutilities.pase.ui.tab_pass", "Pase"), 0, 0});
    tabs.add(new Object[] {Tr.s("zianutilities.pase.ui.tab_missions", "Misiones"), 1, 0});
    if (!state.previousId().isEmpty()) tabs.add(new Object[] {Tr.s("zianutilities.pase.ui.tab_previous", "Anterior"), 0, 1});
    int tw = Math.min(110, (w - 12) / tabs.size()), total = tabs.size() * tw + (tabs.size() - 1) * 6, tx = (width - total) / 2;
    for (int i = 0; i < tabs.size(); i++) {
      Object[] t = tabs.get(i);
      int target = (Integer) t[1], season = (Integer) t[2];
      boolean selected = season == 1 ? state.season() == 1 && tab == 0 : tab == target && (target == 1 || state.season() == 0);
      addRenderableWidget(new Btn(tx + i * (tw + 6), TAB_Y, tw, TAB_H, (String) t[0], selected, true, () -> {
        tab = target;
        if (target == 0 && state.season() != season) ask(PaseNetwork.KIND_PAGE, season, lastPage[season]);
        else rebuildWidgets();
      }));
    }
    // Footer: page buttons, claim, close; one row, centered.
    boolean passTab = tab == 0;
    int pages = state.page().pages(), idx = state.page().index();
    int nav = 24, label = 72, claim = 120, close = 60, gap = 6;
    int block = nav + gap + label + gap + nav + 2 * gap + claim + gap + close, fx = (width - block) / 2, fy = footY();
    addRenderableWidget(new Btn(fx, fy, nav, FOOT_H, "<", false, passTab && idx > 0, () -> ask(PaseNetwork.KIND_PAGE, state.season(), idx - 1)));
    int lx = fx + nav + gap;
    int rx = lx + label + gap;
    addRenderableWidget(new Btn(rx, fy, nav, FOOT_H, ">", false, passTab && idx + 1 < pages, () -> ask(PaseNetwork.KIND_PAGE, state.season(), idx + 1)));
    int cx = rx + nav + 2 * gap;
    long n = state.claimable();
    addRenderableWidget(new Btn(cx, fy, claim, FOOT_H, n > 0 ? Tr.s("zianutilities.pase.ui.claim", "Reclamar (%s)", n) : Tr.s("zianutilities.pase.ui.claim_none", "Reclamar"), n > 0, n > 0,
        () -> ask(PaseNetwork.KIND_CLAIM, state.season(), idx)));
    addRenderableWidget(new Btn(cx + claim + gap, fy, close, FOOT_H, Tr.s("ui.zianutilities.4b0816bbd5e9", "Cerrar"), false, true, this::onClose));
  }

  @Override
  public void renderBackground(GuiGraphics g, int mx, int my, float partial) {}

  @Override
  protected void renderCanvas(GuiGraphics g, int mx, int my, float partial) {
    g.fill(0, 0, width, height, ZianTheme.PANEL);
    g.fill(0, 0, width, 4, ZianTheme.GOLD);
    g.drawCenteredString(font, title, width / 2, 7, ZianTheme.GOLD);
    int x = left(), w = cw();
    // Level, bar and today's XP.
    String premium = state.premium() ? Tr.s("zianutilities.pase.view.premium_yes", "sí") : Tr.s("zianutilities.pase.view.premium_no", "no");
    boolean complete = state.level() >= state.maxLevel();
    String head = complete
        ? Tr.s("zianutilities.pase.ui.level_extra", "Completado · extra %s/%s · %s · Premium: %s", state.extra(), state.maxExtra(), state.seasonId(), premium)
        : Tr.s("zianutilities.pase.ui.level", "Nivel %s/%s · %s · Premium: %s", state.level(), state.maxLevel(), state.seasonId(), premium);
    g.drawCenteredString(font, head, width / 2, INFO_Y, ZianTheme.TEXT);
    long into = complete ? state.extraInto() : state.xpInto(), per = complete ? state.extraXp() : state.xpPerLevel();
    int by = INFO_Y + 12;
    g.fill(x, by, x + w, by + 11, ZianTheme.BUTTON);
    g.fill(x, by, x + (int) (w * Math.min(1.0, per == 0 ? 0 : (double) into / per)), by + 11, ZianTheme.GOLD_DARK);
    g.renderOutline(x, by, w, 11, ZianTheme.GOLD_DARK);
    g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.xp", "XP %s/%s", num(into), num(per)), width / 2, by + 2, ZianTheme.TEXT);
    String today = state.boost()
        ? Tr.s("zianutilities.pase.ui.today_boost", "XP de hoy: %s / %s · ventana x2 activa", num(state.today()), num(state.capTotal()))
        : Tr.s("zianutilities.pase.ui.today", "XP de hoy: %s / %s · ventana x2 inactiva", num(state.today()), num(state.capTotal()));
    g.drawCenteredString(font, today, width / 2, by + 15, state.boost() ? ZianTheme.GOLD_TEXT : ZianTheme.TEXT_MUTED);
    List<Component> tip = List.of();
    if (tab == 0) tip = drawPass(g, x, w, mx, my);
    else drawMissions(g, x, w);
    if (!tip.isEmpty()) queueTooltip(tip);
    super.renderCanvas(g, mx, my, partial);
    // Page label sits between the page buttons, drawn after the widgets so nothing covers it.
    int nav = 24, label = 72, claim = 120, close = 60, gap = 6, block = nav + gap + label + gap + nav + 2 * gap + claim + gap + close;
    g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.page", "Página %s/%s", state.page().index() + 1, state.page().pages()), (width - block) / 2 + nav + gap + label / 2, footY() + (FOOT_H - 8) / 2, tab == 0 ? ZianTheme.TEXT : ZianTheme.TEXT_DISABLED);
  }

  private List<Component> drawPass(GuiGraphics g, int x, int w, int mx, int my) {
    int cellW = (w - LEVEL_COL - 2 * 4) / 2, freeX = x + LEVEL_COL + 4, paidX = freeX + cellW + 4;
    boolean extra = state.page().extra();
    g.drawCenteredString(font, extra ? Tr.s("zianutilities.pase.ui.col_extra", "Extra") : Tr.s("zianutilities.pase.ui.col_level", "Nivel"), x + LEVEL_COL / 2, GRID_Y, ZianTheme.GOLD);
    g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.col_free", "Gratis"), freeX + cellW / 2, GRID_Y, ZianTheme.GOLD);
    g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.col_paid", "De pago"), paidX + cellW / 2, GRID_Y, ZianTheme.GOLD);
    List<Component> tip = List.of();
    int y = GRID_Y + 12;
    for (Row row : state.page().rows()) {
      boolean mine = !extra && row.level() == state.level() + 1;
      g.fill(x, y, x + w, y + ROW - 1, mine ? ZianTheme.BUTTON_GOLD_HOVER : ZianTheme.BUTTON_GOLD);
      g.drawCenteredString(font, String.valueOf(row.level()), x + LEVEL_COL / 2, y + (ROW - 1 - 8) / 2, ZianTheme.GOLD_TEXT);
      tip = merge(tip, cell(g, row.free(), freeX, y, cellW, mx, my));
      tip = merge(tip, cell(g, row.paid(), paidX, y, cellW, mx, my));
      y += ROW;
    }
    // Notices go between the grid and the footer, centered in whatever room is left.
    List<String> notes = new ArrayList<>();
    if (!state.page().available()) notes.add(Tr.s("zianutilities.pase.ui.notice_unavailable", "Los premios de esta temporada aún no están disponibles"));
    if (extra) notes.add(Tr.s("zianutilities.pase.ui.notice_extra", "Los niveles extra son solo del pase de pago"));
    if (!state.premium()) notes.add(Tr.s("zianutilities.pase.ui.notice_buy", "La pista de pago se compra en la tienda del servidor"));
    int room = footY() - gridBottom(), top = gridBottom() + Math.max(0, (room - notes.size() * 10) / 2);
    for (int i = 0; i < notes.size(); i++) g.drawCenteredString(font, notes.get(i), width / 2, top + i * 10, ZianTheme.WARNING);
    return tip;
  }

  private static List<Component> merge(List<Component> a, List<Component> b) { return b.isEmpty() ? a : b; }

  private List<Component> cell(GuiGraphics g, Cell c, int x, int y, int w, int mx, int my) {
    int h = ROW - 1;
    if (c.state() == CellState.NONE) {
      g.fill(x, y, x + w, y + h, ZianTheme.PANEL);
      return List.of();
    }
    int border = switch (c.state()) {
      case AVAILABLE -> ZianTheme.GOLD;
      case REVIEW -> ZianTheme.WARNING;
      case CLAIMED -> ZianTheme.GOLD_DARK;
      default -> ZianTheme.BUTTON_DISABLED;
    };
    g.fill(x, y, x + w, y + h, c.state() == CellState.LOCKED ? ZianTheme.PANEL : ZianTheme.BUTTON);
    g.renderOutline(x, y, w, h, border);
    boolean dim = c.state() == CellState.FUTURE || c.state() == CellState.CLAIMED;
    if (c.state() == CellState.LOCKED) {
      g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.locked", "Bloqueado"), x + w / 2, y + (h - 8) / 2, ZianTheme.TEXT_DISABLED);
    } else {
      int cx = x + 3, right = x + w - (c.state() == CellState.CLAIMED ? 14 : 3);
      for (Reward r : c.rewards()) {
        int used = chip(g, r, cx, y, right - cx, dim);
        if (used <= 0) {
          g.drawString(font, "…", cx, y + (h - 8) / 2, ZianTheme.TEXT_MUTED);
          break;
        }
        cx += used + 4;
      }
      if (c.state() == CellState.CLAIMED) g.drawString(font, "✔", x + w - 11, y + (h - 8) / 2, ZianTheme.INFO);
    }
    if (mx < x || mx >= x + w || my < y || my >= y + h) return List.of();
    List<Component> tip = new ArrayList<>();
    for (Reward r : c.rewards()) tip.add(Component.literal(describe(r)));
    tip.add(Component.literal(stateText(c.state())));
    return tip;
  }

  /** Draws one reward and returns its width, or 0 if it does not fit in {@code room}. */
  private int chip(GuiGraphics g, Reward r, int x, int y, int room, boolean dim) {
    int color = dim ? ZianTheme.TEXT_MUTED : ZianTheme.TEXT;
    ItemStack stack = r.kind() == com.zianblk.zianutilities.core.pase.PaseScreenModel.Kind.ITEM ? item(r.text()) : ItemStack.EMPTY;
    if (!stack.isEmpty()) {
      String count = r.amount() > 1 ? "x" + r.amount() : "";
      int wd = 14 + (count.isEmpty() ? 0 : 2 + font.width(count));
      if (wd > room) return 0;
      g.pose().pushPose();
      g.pose().translate(x, y, 0);
      g.pose().scale(0.875f, 0.875f, 1);
      g.renderItem(stack, 0, 0);
      g.pose().popPose();
      if (!count.isEmpty()) g.drawString(font, count, x + 16, y + (ROW - 1 - 8) / 2, color);
      return wd;
    }
    String text = short_(r);
    int wd = font.width(text);
    if (wd > room) return 0;
    g.drawString(font, text, x, y + (ROW - 1 - 8) / 2, color);
    return wd;
  }

  private static ItemStack item(String id) {
    ResourceLocation key = ResourceLocation.tryParse(id);
    return key == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(key).map(ItemStack::new).orElse(ItemStack.EMPTY);
  }

  private String short_(Reward r) {
    return switch (r.kind()) {
      case ITEM -> r.amount() > 1 ? r.amount() + "x " + nice(r.text()) : nice(r.text());
      case COINS -> num(r.amount()) + " " + nice(r.text());
      case POKEMON -> r.text().isEmpty() ? Tr.s("zianutilities.pase.ui.pokemon_random", "Pokémon al azar") : nice(r.text());
      case HIDDEN -> Tr.s("zianutilities.pase.ui.reward_hidden", "Premio sorpresa");
    };
  }

  private String describe(Reward r) {
    return switch (r.kind()) {
      case ITEM -> {
        ItemStack s = item(r.text());
        yield (r.amount() > 1 ? r.amount() + "x " : "") + (s.isEmpty() ? nice(r.text()) : s.getHoverName().getString());
      }
      case COINS -> num(r.amount()) + " " + nice(r.text());
      case POKEMON -> (r.text().isEmpty() ? Tr.s("zianutilities.pase.ui.pokemon_random", "Pokémon al azar") : nice(r.text())) + " " + Tr.s("zianutilities.pase.ui.pokemon_level", "(nivel %s)", r.amount());
      case HIDDEN -> Tr.s("zianutilities.pase.ui.reward_hidden", "Premio sorpresa");
    };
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

  private void drawMissions(GuiGraphics g, int x, int w) {
    int y = GRID_Y;
    long left = Math.max(0, state.resetSeconds() - (System.nanoTime() - received) / 1_000_000_000L);
    String reset = Tr.s("zianutilities.pase.ui.reset", "Reinicio en %s", String.format(Locale.ROOT, "%02d:%02d:%02d", left / 3600, left / 60 % 60, left % 60));
    g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.missions_title", "Misiones de hoy"), width / 2, y, ZianTheme.GOLD);
    g.drawCenteredString(font, reset, width / 2, y + 11, ZianTheme.TEXT_MUTED);
    y += 26;
    if (state.missions().isEmpty()) {
      g.drawCenteredString(font, Tr.s("zianutilities.pase.ui.no_missions", "Hoy no hay misiones."), width / 2, y + 6, ZianTheme.TEXT_MUTED);
      return;
    }
    int step = Math.min(ROW + 8, Math.max(ROW, (footY() - 6 - y) / state.missions().size()));
    for (PaseNetwork.Mission m : state.missions()) {
      int h = step - 3;
      g.fill(x, y, x + w, y + h, ZianTheme.BUTTON_GOLD);
      g.renderOutline(x, y, w, h, m.done() ? ZianTheme.GOLD : ZianTheme.BUTTON_DISABLED);
      int ty = y + (h - 8) / 2;
      g.drawString(font, missionName(m.type()), x + 6, ty, m.done() ? ZianTheme.GOLD_TEXT : ZianTheme.TEXT);
      String xp = Tr.s("zianutilities.pase.ui.mission_xp", "+%s XP", num(m.xp()));
      int xpW = font.width(xp), barW = Math.max(40, w / 3), barX = x + w - 6 - xpW - 8 - barW;
      g.fill(barX, y + h / 2 - 4, barX + barW, y + h / 2 + 4, ZianTheme.BUTTON);
      g.fill(barX, y + h / 2 - 4, barX + barW * Math.min(m.progress(), m.target()) / Math.max(1, m.target()), y + h / 2 + 4, ZianTheme.GOLD_DARK);
      String prog = m.done() ? "✔" : num(m.progress()) + "/" + num(m.target());
      g.drawCenteredString(font, prog, barX + barW / 2, y + h / 2 - 4, ZianTheme.TEXT);
      g.drawString(font, xp, x + w - 6 - xpW, ty, ZianTheme.GOLD);
      y += step;
    }
  }

  private static String missionName(MissionType t) {
    return switch (t) {
      case BREAK_BLOCKS -> Tr.s("zianutilities.pase.mission_short.break_blocks", "Minar bloques");
      case HARVEST_CROPS -> Tr.s("zianutilities.pase.mission_short.harvest_crops", "Cosechar cultivos");
      case KILL_MOBS -> Tr.s("zianutilities.pase.mission_short.kill_mobs", "Matar monstruos");
      case BREED_ANIMALS -> Tr.s("zianutilities.pase.mission_short.breed_animals", "Criar animales");
      case TRADE -> Tr.s("zianutilities.pase.mission_short.trade", "Comerciar");
      case EXPLORE -> Tr.s("zianutilities.pase.mission_short.explore", "Explorar");
      case FISH -> Tr.s("zianutilities.pase.mission_short.fish", "Pescar");
    };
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
