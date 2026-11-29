package com.zianblk.zianutilities.neoforge.economy;

import com.zianblk.zianutilities.core.economy.EconomyBalanceResult;
import com.zianblk.zianutilities.core.economy.EconomyMutationResult;
import com.zianblk.zianutilities.core.economy.EconomyOperation;
import com.zianblk.zianutilities.core.economy.EconomyPort;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Builds the AVECOINS port on first use, so a server without AVECOINS can still initialize its modules.
 * While the provider cannot be built nothing was touched, so credit/debit are a certain rejection.
 */
public final class LazyAvecoinsEconomyPort implements EconomyPort {
    private final Supplier<EconomyPort> factory;
    private EconomyPort port;

    public LazyAvecoinsEconomyPort() { this(AvecoinsEconomyPort::new); }

    LazyAvecoinsEconomyPort(Supplier<EconomyPort> factory) { this.factory = factory; }

    private synchronized EconomyPort port() {
        if (port == null) {
            try {
                port = factory.get();
            } catch (RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
        return port;
    }

    @Override public String getProviderId() { return "avecoins"; }

    @Override
    public EconomyBalanceResult balance(UUID playerId, String currencyId) {
        EconomyPort p = port();
        return p == null ? new EconomyBalanceResult.Unavailable("provider_unavailable") : p.balance(playerId, currencyId);
    }

    @Override
    public EconomyMutationResult credit(EconomyOperation operation) {
        EconomyPort p = port();
        return p == null ? new EconomyMutationResult.Rejected("provider_unavailable") : p.credit(operation);
    }

    @Override
    public EconomyMutationResult debit(EconomyOperation operation) {
        EconomyPort p = port();
        return p == null ? new EconomyMutationResult.Rejected("provider_unavailable") : p.debit(operation);
    }
}
