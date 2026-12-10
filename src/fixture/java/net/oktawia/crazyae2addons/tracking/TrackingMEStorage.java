package net.oktawia.crazyae2addons.tracking;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import net.minecraft.network.chat.Component;

/**
 * Fixture mirror of Crazy AE2 Addons 3.2.5's {@code TrackingMEStorage} (the wrapper it puts around the
 * inventory an ME interface shows a storage bus) as ACO's view mixin leaves it: the same class name and
 * the same {@code private final MEStorage delegate} field (read from the 3.2.5 bytecode), listing, insert
 * and extract passed to the delegate, and {@link DelegateView} as the mixin adds it.
 */
public class TrackingMEStorage implements MEStorage, DelegateView {
    private final MEStorage delegate;

    public TrackingMEStorage(MEStorage delegate) {
        this.delegate = delegate;
    }

    @Override
    public long insert(AEKey what, long amount, Actionable mode, IActionSource source) {
        return delegate.insert(what, amount, mode, source);
    }

    @Override
    public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
        return delegate.extract(what, amount, mode, source);
    }

    @Override
    public void getAvailableStacks(KeyCounter out) {
        delegate.getAvailableStacks(out);
    }

    @Override
    public Component getDescription() {
        return Component.literal("tracking");
    }

    @Override
    public MEStorage aco$delegate() {
        return delegate;
    }
}
