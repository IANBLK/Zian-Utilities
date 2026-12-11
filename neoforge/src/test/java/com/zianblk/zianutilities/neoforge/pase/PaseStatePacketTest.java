package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.zianblk.zianutilities.core.pase.PaseScreenModel;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Cell;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.CellState;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Kind;
import com.zianblk.zianutilities.core.pase.PaseScreenModel.Reward;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

class PaseStatePacketTest {
  @Test void aPokemonCardKeepsItsMarksAndIvRangeThroughThePacket() {
    var mon = new Reward(Kind.POKEMON, "", 30, List.of(), Reward.SHINY | Reward.LEGENDARY_ONLY, 20, 31);
    var row = new PaseScreenModel.Row(100, new Cell(CellState.AVAILABLE, List.of(mon)), new Cell(CellState.NONE, List.of()));
    var page = new PaseScreenModel.Page(14, 29, false, true, List.of(row));
    var state = new PaseNetwork.State(false, "s", 0, "temporada-1", "", 5, 0, 800, 200, 0, 0, 0, 1500, true, false, 0, 4000, 10, 100, 1, page, List.of(), List.of(), 0, 0, 0, 0, 0, 0, List.of(), true);
    var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
    PaseNetwork.State.CODEC.encode(buf, state);
    var back = PaseNetwork.State.CODEC.decode(buf);
    assertEquals(true, back.canEdit());
    assertEquals(mon, back.page().rows().get(0).free().rewards().get(0));
  }
}
