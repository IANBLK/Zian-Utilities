package com.zianblk.zianutilities.neoforge.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TooltipPlacementTest {
  private static final int W = 480, H = 270;

  @Test void goesRightOfThePointerAndUnderTheControl() {
    int[] at = ResponsiveScreen.placeTooltip(W, H, 100, 50, 120, 40, new int[] {80, 44, 100, 18});
    assertEquals(112, at[0]);
    assertEquals(44 + 18 + 6, at[1], "under the control, so it never covers it");
  }

  @Test void withoutRoomUnderItGoesAboveTheControlNotOnIt() {
    int[] at = ResponsiveScreen.placeTooltip(W, H, 100, 250, 120, 40, new int[] {80, 244, 100, 18});
    assertTrue(at[1] + 40 <= 244, "ends above the control");
  }

  @Test void flipsLeftOfThePointerNearTheRightEdge() {
    int[] at = ResponsiveScreen.placeTooltip(W, H, 440, 100, 120, 40, new int[] {400, 94, 70, 18});
    assertEquals(440 - 12 - 120, at[0]);
  }

  @Test void staysInsideTheScreen() {
    int[] at = ResponsiveScreen.placeTooltip(W, H, 470, 100, 200, 60, new int[] {400, 94, 70, 18});
    assertTrue(at[0] + 200 <= W && at[0] >= 0);
    assertTrue(at[1] + 60 <= H && at[1] >= 0);
    assertArrayEquals(new int[] {6, 6}, ResponsiveScreen.placeTooltip(100, 100, 0, 0, 500, 500, null), "bigger than the screen: pinned to the corner");
  }

  @Test void theDelayAndWidthAreTheAgreedOnes() {
    assertEquals(600, ResponsiveScreen.TOOLTIP_DELAY_MS);
    assertEquals(200, ResponsiveScreen.TOOLTIP_MAX_WIDTH);
  }
}
