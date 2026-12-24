package com.syaru.ae2craftingoptimizer.runtime.ledger;

import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DelegatingMEInventory;
import appeng.me.storage.MEInventoryHandler;
import com.syaru.ae2craftingoptimizer.api.InfinityCellView;

/**
 * M3: {@code MEInventoryHandler.isPreferredStorageFor} over an ExtendedAE Plus cell in O(1).
 *
 * <p>AE2 15.4.10 answers: whitelisted and listed, else {@code delegate.extract(what, 1, SIMULATE) > 0}
 * (a super call, so no subclass extract runs), else the delegate's own answer. ExtendedAE Plus 1.5.5
 * returns more than 0 from that SIMULATE call exactly when its storage holds a positive amount of
 * {@code what}, with no side effect; the cell's cached storage answers that without the NBT UUID read
 * and two registry lookups. Same order, same result. Fail-closed on foreign mixins.</p>
 */
public final class PreferredStorage {
    private static final boolean HANDLERS_VETOED = ForeignMixins.ledgerVetoed(MEInventoryHandler.class)
            | ForeignMixins.ledgerVetoed(DelegatingMEInventory.class);

    private PreferredStorage() {
    }

    /** Whether the handler's delegate is an infinity cell and nothing foreign changes either class. */
    public static boolean applies(MEStorage delegate) {
        return AcoFlags.ENABLE_FLAT_LEDGER && delegate instanceof InfinityCellView && !HANDLERS_VETOED
                && !ForeignMixins.ledgerVetoed(delegate.getClass());
    }

    /** AE2's second and third test for a delegate that {@link #applies}. */
    public static boolean held(MEStorage delegate, AEKey what, IActionSource source) {
        return delegate instanceof InfinityCellView cell && cell.aco$holds(what)
                || delegate.isPreferredStorageFor(what, source);
    }
}
