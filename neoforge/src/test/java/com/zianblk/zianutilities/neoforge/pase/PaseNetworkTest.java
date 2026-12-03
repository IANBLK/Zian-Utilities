package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class PaseNetworkTest {
  @Test
  void packetLengthsAreBounded() {
    assertEquals(10, PaseNetwork.bounded(10, 10));
    assertThrows(IllegalArgumentException.class, () -> PaseNetwork.bounded(11, 10));
    assertThrows(IllegalArgumentException.class, () -> PaseNetwork.bounded(-1, 10));
  }
}
