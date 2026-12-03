package com.zianblk.zianutilities.neoforge.economy;

import static org.junit.jupiter.api.Assertions.*;

import com.zianblk.zianutilities.core.economy.EconomyBalanceResult;
import com.zianblk.zianutilities.core.economy.EconomyMutationResult;
import com.zianblk.zianutilities.core.economy.EconomyOperation;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LazyAvecoinsEconomyPortTest {
    @Test
    void missingProviderRejectsWithoutThrowingAndRetriesLater() {
        int[] calls = {0};
        var lazy = new LazyAvecoinsEconomyPort(() -> {
            calls[0]++;
            throw new IllegalStateException("no avecoins");
        });
        var op = new EconomyOperation(UUID.randomUUID(), UUID.randomUUID(), "avecoins:coppercoin", 1);
        assertEquals(new EconomyMutationResult.Rejected("provider_unavailable"), lazy.credit(op));
        assertEquals(new EconomyBalanceResult.Unavailable("provider_unavailable"), lazy.balance(op.getPlayerId(), "x"));
        assertEquals(2, calls[0]);
    }
}
