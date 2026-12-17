package com.zianblk.zianutilities.neoforge.tragaperras.client;

import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.client.ResponsiveScreen;
import com.zianblk.zianutilities.neoforge.client.ZianTheme;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotNetwork;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** The player's screen of a machine: reels, price, last own prize and the spin button. The animation is only a picture of what the server decided. */
public final class SlotGameScreen extends ResponsiveScreen {
  private static final int W = 300, H = 210, REEL = 64, GAP = 8;
  private static final long REVEAL_MS = 1400, STAGGER_MS = 380, MIN_READY_MS = 2600, WAIT_ANSWER_MS = 5000;

  private final SlotNetwork.Game game;
  private int[] reels;
  private SlotNetwork.PrizeView shown;
  private SlotNetwork.PrizeView last;
  private String error = "";
  private long spinStart = -1, readyAt, askedAt = -1;
  private SpinButton button;

  private SlotGameScreen(SlotNetwork.Game game) {
    super(Component.translatableWithFallback("zianutilities.tragaperras.gui.title", "Tragaperras"));
    this.game = game;
    this.last = game.last();
  }

  public static void open(SlotNetwork.Game game) {
    Minecraft mc = Minecraft.getInstance();
    mc.execute(() -> mc.setScreen(new SlotGameScreen(game)));
  }

  public static void result(SlotNetwork.Result r) {
    Minecraft mc = Minecraft.getInstance();
    mc.execute(() -> {
      if (!(mc.screen instanceof SlotGameScreen s) || !s.game.pos().equals(r.pos())) return;
      s.askedAt = -1;
      if (!r.ok()) {
        s.error = Tr.decS(r.message());
        return;
      }
      long now = Util.getMillis();
      s.error = "";
      s.reels = new int[] {r.r0(), r.r1(), r.r2()};
      s.shown = r.prize();
      s.spinStart = now;
      s.readyAt = now + Math.max(MIN_READY_MS, s.game.cooldownTicks() * 50L);
    });
  }

  @Override
  public boolean isPauseScreen() { return false; }

  @Override
  protected void init() {
    fitViewport(W, H);
    button = addRenderableWidget(new SpinButton((width - 120) / 2, (height - H) / 2 + 138, 120, 20));
  }

  private int left() { return (width - W) / 2; }

  private int top() { return (height - H) / 2; }

  private boolean ready(long now) { return game.closed().isEmpty() && askedAt < 0 && now >= readyAt; }

  private void spin() {
    long now = Util.getMillis();
    if (!ready(now)) return;
    askedAt = now;
    error = "";
    reels = null;
    shown = null;
    spinStart = -1;
    SlotNetwork.request(SlotNetwork.SPIN, game.pos(), "");
  }

  private long revealAt(int reel) { return spinStart + REVEAL_MS + reel * STAGGER_MS; }

  /** Draws its own background: no NeoForge menu blur behind the panel (same as the other Zian screens). */
  @Override
  public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {}

  @Override
  protected void renderCanvas(GuiGraphics g, int mouseX, int mouseY, float partial) {
    long now = Util.getMillis();
    if (askedAt >= 0 && now - askedAt > WAIT_ANSWER_MS) askedAt = -1;
    button.active = ready(now);
    int x = left(), y = top();
    g.fill(0, 0, width, height, ZianTheme.OVERLAY);
    g.fill(x, y, x + W, y + H, ZianTheme.PANEL);
    g.renderOutline(x, y, W, H, ZianTheme.GOLD_DARK);
    g.fill(x, y, x + W, y + 3, ZianTheme.GOLD);
    String name = game.name().isEmpty() ? title.getString() : game.name();
    g.drawCenteredString(font, name, x + W / 2, y + 12, ZianTheme.GOLD);
    g.drawCenteredString(font, Tr.s("zianutilities.tragaperras.gui.subtitle", "Tragaperras"), x + W / 2, y + 25, ZianTheme.TEXT_MUTED);
    int startX = x + (W - (REEL * 3 + GAP * 2)) / 2;
    for (int i = 0; i < 3; i++) drawReel(g, i, startX + i * (REEL + GAP), y + 44, now);
    if (game.priceAmount() > 0) {
      Component what = SlotText.itemName(game.priceId());
      g.drawCenteredString(font, Tr.c("zianutilities.tragaperras.gui.price", "Precio: %s × %s", SlotText.fmt(game.priceAmount()), what), x + W / 2, y + 118, ZianTheme.TEXT_MUTED);
    }
    Component footer;
    int color = ZianTheme.TEXT_MUTED;
    boolean revealed = reels != null && now >= revealAt(2);
    if (!game.closed().isEmpty()) {
      footer = Tr.dec(game.closed());
      color = ZianTheme.WARNING;
    } else if (!error.isEmpty()) {
      footer = Component.literal(error);
      color = 0xFFFF6B6B;
    } else if (revealed) {
      Component prize = SlotText.prize(shown);
      footer = prize == null ? Tr.c("zianutilities.tragaperras.gui.no_prize", "Sin premio esta vez") : Tr.c("zianutilities.tragaperras.gui.won", "¡Has ganado %s!", prize);
      color = prize == null ? ZianTheme.TEXT_MUTED : ZianTheme.GOLD_TEXT;
      if (reels != null && prize != null) last = shown;
    } else if (reels != null || askedAt >= 0) {
      footer = Tr.c("zianutilities.tragaperras.gui.spinning", "Girando…");
    } else if (SlotText.prize(last) != null) {
      footer = Tr.c("zianutilities.tragaperras.gui.last", "Último premio: %s", SlotText.prize(last));
    } else {
      footer = Tr.c("zianutilities.tragaperras.gui.idle", "¡Buena suerte!");
    }
    g.drawCenteredString(font, footer, x + W / 2, y + 168, color);
    g.drawCenteredString(font, Tr.s("zianutilities.tragaperras.gui.close_hint", "ESC para cerrar"), x + W / 2, y + 190, 0xFF6A6A72);
    renderWidgets(g, mouseX, mouseY, partial);
  }

  private void drawReel(GuiGraphics g, int index, int x, int y, long now) {
    boolean middle = index == 1;
    boolean rolling = spinStart >= 0 && now < revealAt(index) || askedAt >= 0 && reels == null;
    boolean revealed = reels != null && now >= revealAt(index);
    g.fill(x, y, x + REEL, y + REEL, middle ? ZianTheme.BUTTON_GOLD : ZianTheme.BUTTON);
    g.renderOutline(x, y, REEL, REEL, middle ? ZianTheme.GOLD_DARK : ZianTheme.BUTTON_HOVER);
    int symbol = -1;
    if (revealed) symbol = reels[index];
    else if (rolling) symbol = (int) ((now / 90L + index * 3L) % 6);
    else if (reels == null) symbol = 0;
    if (symbol < 0) return;
    ItemStack item = SlotText.symbolItem(symbol);
    g.pose().pushPose();
    g.pose().translate(x + REEL / 2.0F, y + REEL / 2.0F, 0);
    if (item.isEmpty()) {
      g.pose().scale(4.0F, 4.0F, 1.0F);
      g.drawCenteredString(font, "7", 0, -4, rolling || revealed ? 0xFFFF5555 : ZianTheme.GOLD_DARK);
    } else {
      g.pose().scale(2.0F, 2.0F, 1.0F);
      g.renderItem(item, -8, -8);
    }
    g.pose().popPose();
  }

  private final class SpinButton extends AbstractButton {
    SpinButton(int x, int y, int w, int h) { super(x, y, w, h, Component.translatable("zianutilities.tragaperras.gui.spin")); }

    @Override public void onPress() { spin(); }

    @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

    @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
      boolean hot = isHovered && active;
      g.fill(getX(), getY(), getX() + width, getY() + height, hot ? ZianTheme.BUTTON_GOLD_HOVER : ZianTheme.BUTTON_GOLD);
      g.renderOutline(getX(), getY(), width, height, active ? ZianTheme.GOLD : ZianTheme.BUTTON_DISABLED);
      g.drawCenteredString(font, Tr.s("zianutilities.tragaperras.gui.spin", "GIRAR"), getX() + width / 2, getY() + (height - 8) / 2, active ? ZianTheme.GOLD_TEXT : ZianTheme.TEXT_DISABLED);
      if (isHovered) queueTooltip(java.util.List.of(Tr.c("zianutilities.tragaperras.gui.spin_tip", "Paga el precio y gira los rodillos. El resultado lo decide el servidor.")), getX(), getY(), width, height);
    }
  }
}
