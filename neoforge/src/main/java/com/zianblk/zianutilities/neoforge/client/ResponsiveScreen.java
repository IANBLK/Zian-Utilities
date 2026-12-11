package com.zianblk.zianutilities.neoforge.client;

import com.zianblk.zianutilities.core.gui.ResponsiveLayout;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** 1.21.1 adaptation: one render transform, inverse input, native unscaled tooltips. */
public abstract class ResponsiveScreen extends Screen {
  private ResponsiveLayout layout;
  private List<Component> tooltip = List.of();
  private net.minecraft.world.item.ItemStack itemTooltip;

  protected ResponsiveScreen(Component title) {
    super(title);
  }

  protected final void fitViewport(int minimumWidth, int minimumHeight) {
    // Rebuilding widgets must read the real logical viewport, never rescale the previous virtual
    // one.
    layout =
        ResponsiveLayout.fit(
            minecraft.getWindow().getGuiScaledWidth(),
            minecraft.getWindow().getGuiScaledHeight(),
            minimumWidth,
            minimumHeight);
    width = layout.width();
    height = layout.height();
  }

  /** Top margin of the header buttons: 4 canvas px of top bar plus 6 GUI px of margin, whatever the fit scale. */
  protected final int headerY() {
    return Math.max(9, 4 + (int) Math.ceil(6 / layout.scale()));
  }

  protected void renderCanvas(GuiGraphics graphics, int mouseX, int mouseY, float partial) { renderWidgets(graphics,mouseX,mouseY,partial); }

  protected final void renderWidgets(GuiGraphics g, int x, int y, float partial) {
    super.render(g, x, y, partial);
  }

  /** A tooltip shows after the pointer rests this long on the same control, is at most this wide (GUI px) and is split into lines. */
  public static final long TOOLTIP_DELAY_MS = 600;
  public static final int TOOLTIP_MAX_WIDTH = 200;
  private int[] tooltipRect;
  private String tooltipKey;
  private long tooltipSince;

  /** Without the control's box the tooltip sits right of and under the pointer. */
  protected final void queueTooltip(List<Component> lines) {
    tooltip = List.copyOf(lines);
    tooltipRect = null;
  }

  /** {@code x, y, w, h}: the box of the hovered control in canvas coordinates; the tooltip goes under it so it never covers it. */
  protected final void queueTooltip(List<Component> lines, int x, int y, int w, int h) {
    tooltip = List.copyOf(lines);
    tooltipRect = new int[] {x, y, w, h};
  }

  /** True once the same tooltip has been asked for during {@link #TOOLTIP_DELAY_MS}; a different or no tooltip restarts the wait. */
  private boolean tooltipReady(String key) {
    if (key == null) {
      tooltipKey = null;
      return false;
    }
    long now = System.nanoTime() / 1_000_000;
    if (!key.equals(tooltipKey)) {
      tooltipKey = key;
      tooltipSince = now;
    }
    return now - tooltipSince >= TOOLTIP_DELAY_MS;
  }

  /** Under the control (above only when there is no room), right of the pointer, always inside the screen. */
  static int[] placeTooltip(int screenW, int screenH, int mouseX, int mouseY, int tipW, int tipH, int[] rect) {
    int margin = 6;
    int x = mouseX + 12 + tipW + margin <= screenW ? mouseX + 12 : mouseX - 12 - tipW;
    x = Math.min(x, screenW - tipW - margin);
    int y = rect == null ? mouseY + 14 : rect[1] + rect[3] + margin;
    if (y + tipH + margin > screenH) y = rect == null ? mouseY - tipH - margin : rect[1] - tipH - margin;
    return new int[] {Math.max(margin, x), Math.max(margin, Math.min(y, screenH - tipH - margin))};
  }

  @Override
  public final void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
    tooltip = List.of();
    itemTooltip = null;
    g.pose().pushPose();
    try {
      g.pose().translate(layout.x(), layout.y(), 0);
      g.pose().scale((float) layout.scale(), (float) layout.scale(), 1);
      renderCanvas(
          g,
          (int) Math.floor(layout.mouseX(mouseX)),
          (int) Math.floor(layout.mouseY(mouseY)),
          partial);
    } finally {
      g.pose().popPose();
    }
    /* The tooltip is drawn with the canvas scale (like the buttons), and placed and wrapped in canvas coordinates. */
    /* The wait belongs to the control under the pointer (its box), not to the text, which may change live; item tooltips come out at once, as in vanilla. */
    String key = itemTooltip != null || tooltip.isEmpty() ? null : tooltipRect != null ? java.util.Arrays.toString(tooltipRect) : tooltip.get(0).getString();
    if (itemTooltip == null && !tooltipReady(key)) return;
    int cx = (int) Math.floor(layout.mouseX(mouseX)), cy = (int) Math.floor(layout.mouseY(mouseY));
    g.pose().pushPose();
    try {
      g.pose().translate(layout.x(), layout.y(), 0);
      g.pose().scale((float) layout.scale(), (float) layout.scale(), 1);
      if (itemTooltip != null) g.renderTooltip(font, itemTooltip, cx, cy);
      else {
        List<net.minecraft.util.FormattedCharSequence> lines = new java.util.ArrayList<>();
        /* Room on the better side of the pointer: a tooltip that fits neither side is wrapped to the room there is (never off any edge). */
        int canvasW = layout.width(), canvasH = layout.height(), room = Math.max(cx - 12, canvasW - cx - 12) - 12;
        int wrapW = Math.max(40, Math.min(TOOLTIP_MAX_WIDTH, Math.min(room, canvasW - 12)));
        for (Component c : tooltip) {
          var wrapped = font.split(c, wrapW);
          if (wrapped.isEmpty()) lines.add(net.minecraft.util.FormattedCharSequence.EMPTY);
          else lines.addAll(wrapped);
        }
        int[] rect = tooltipRect;
        g.renderTooltip(font, lines, (sw, sh, mx, my, tw, th) -> {
          int[] at = placeTooltip(canvasW, canvasH, mx, my, tw, th, rect);
          return new org.joml.Vector2i(at[0], at[1]);
        }, cx, cy);
      }
    } finally {
      g.pose().popPose();
    }
  }

  @Override
  public final boolean mouseClicked(double x, double y, int button) {
    return canvasMouseClicked(layout.mouseX(x), layout.mouseY(y), button);
  }

  @Override
  public final boolean mouseReleased(double x, double y, int button) {
    return canvasMouseReleased(layout.mouseX(x), layout.mouseY(y), button);
  }

  @Override
  public final void mouseMoved(double x, double y) {
    canvasMouseMoved(layout.mouseX(x), layout.mouseY(y));
  }

  @Override
  public final boolean mouseDragged(double x, double y, int button, double dx, double dy) {
    return canvasMouseDragged(
        layout.mouseX(x), layout.mouseY(y), button, dx / layout.scale(), dy / layout.scale());
  }

  @Override
  public final boolean mouseScrolled(double x, double y, double dx, double dy) {
    return canvasMouseScrolled(layout.mouseX(x), layout.mouseY(y), dx, dy);
  }

  protected boolean canvasMouseClicked(double x,double y,int button){return super.mouseClicked(x,y,button);}
  protected boolean canvasMouseReleased(double x,double y,int button){return super.mouseReleased(x,y,button);}
  protected boolean canvasMouseDragged(double x,double y,int button,double dx,double dy){return super.mouseDragged(x,y,button,dx,dy);}
  protected boolean canvasMouseScrolled(double x,double y,double dx,double dy){return super.mouseScrolled(x,y,dx,dy);}
  protected void canvasMouseMoved(double x,double y){super.mouseMoved(x,y);}
  protected final void canvasScissor(GuiGraphics g,int left,int top,int right,int bottom){
    g.enableScissor((int)Math.floor(layout.x()+left*layout.scale()),(int)Math.floor(layout.y()+top*layout.scale()),(int)Math.ceil(layout.x()+right*layout.scale()),(int)Math.ceil(layout.y()+bottom*layout.scale()));
  }
  @Override public void setTooltipForNextRenderPass(java.util.List<net.minecraft.util.FormattedCharSequence> lines,net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner positioner,boolean replace){
    super.setTooltipForNextRenderPass(lines,net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner.INSTANCE,replace);
  }
  protected final void queueItemTooltip(net.minecraft.world.item.ItemStack stack){itemTooltip=stack;}
}
