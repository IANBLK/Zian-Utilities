package com.zianblk.zianutilities.neoforge;

import com.zianblk.zianutilities.neoforge.quests.GlobalQuestNetwork;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PayloadSafeTest {
    private static RegistryFriendlyByteBuf buf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
    }

    @Test void aTooLongOrNullStringIsTrimmedInsteadOfThrowing() {
        var b = buf();
        PayloadSafe.utf(b, "x".repeat(500), 128);
        PayloadSafe.utf(b, null, 128);
        assertEquals(128, b.readUtf(128).length());
        assertEquals("", b.readUtf(128));
    }

    @Test void theGlobalQuestStateWithOversizedTextsStillRoundTrips() {
        var long200 = "g".repeat(200);
        var state = new GlobalQuestNetwork.State(true, 1L, 2L, long200, long200, true, false, 3, true, long200, 5L, long200, 6L);
        var b = buf();
        GlobalQuestNetwork.State.CODEC.encode(b, state);
        var back = GlobalQuestNetwork.State.CODEC.decode(b);
        assertEquals(128, back.targetSpecies().length());
        assertEquals(128, back.generationIds().length());
        assertEquals(3, back.battleWins());
        assertEquals(6L, back.battleAmount());
    }
}
