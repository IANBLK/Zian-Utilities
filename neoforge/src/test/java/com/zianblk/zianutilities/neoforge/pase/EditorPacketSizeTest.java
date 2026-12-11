package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

/** The editor state packet with every one of 200 levels full, on both tracks, must fit the 1 MiB a clientbound payload may carry. */
class EditorPacketSizeTest {
  private static int size(int rowsPerCell, int textLength) {
    var rows = new ArrayList<PaseEditorNetwork.RowView>();
    for (int i = 0; i < rowsPerCell; i++) rows.add(new PaseEditorNetwork.RowView("reward-" + i, (byte) 0, ItemStack.EMPTY, "x".repeat(textLength), 16, 1, true, ""));
    List<PaseEditorNetwork.LevelView> levels = new ArrayList<>();
    for (int n = 1; n <= 200; n++) levels.add(new PaseEditorNetwork.LevelView(n, rows, rows));
    var missions = new PaseEditorNetwork.MissionsView(List.of(), List.of(), 4, 2, 1400, 8000, 3000, 4, 0, 1, true, List.of(), List.of(), 0, 0, false, 0, "", List.of("", "", "", "", "", "", ""), "");
    var state = new PaseEditorNetwork.State("s".repeat(36), "temporada-1", 200, 5, true, false, levels, List.of(), 0, "", "", true, missions, true, List.of(), PaseEditorNetwork.CalView.NONE);
    var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
    PaseEditorNetwork.State.CODEC.encode(buf, state);
    System.out.println("EDITOR-PACKET rows/cell=" + rowsPerCell + " text=" + textLength + " bytes=" + buf.readableBytes());
    return buf.readableBytes();
  }

  @Test void twoHundredFullLevelsFitOneMebibyte() {
    assertTrue(size(4, 30) < 1_048_576, "typical: 4 rewards per cell");
    assertTrue(size(4, 200) < 1_048_576, "worst case: 4 rewards per cell with 200-character texts");
  }
}
