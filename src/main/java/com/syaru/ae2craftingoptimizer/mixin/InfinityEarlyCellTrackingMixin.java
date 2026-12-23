package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.InfinityCellView;
import com.syaru.ae2craftingoptimizer.runtime.InfinityRows;
import com.syaru.ae2craftingoptimizer.runtime.TrackedCell;
import com.syaru.ae2craftingoptimizer.runtime.TrackedCellState;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M3: ExtendedAE Plus 1.5.1 to 1.5.3 infinity cells, each of which holds its rows itself ({@code InfinityShapes}):
 * their MODULATE insert and extract journal the keys they moved. Later builds have {@link InfinityCellTrackingMixin}
 * and {@link InfinitySplitCellTrackingMixin} instead.
 */
@Pseudo
@Mixin(targets = "com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory", remap = false)
public abstract class InfinityEarlyCellTrackingMixin implements TrackedCell, InfinityCellView {
    @Unique
    private final TrackedCellState aco$state = new TrackedCellState();

    @Shadow
    private Object2ObjectMap<AEKey, BigInteger> getCellStoredMap() {
        throw new AssertionError();
    }

    @Override
    public TrackedCellState aco$trackState() {
        return aco$state;
    }

    @Override
    public long aco$listedAmount(AEKey key) {
        return InfinityRows.clamp(getCellStoredMap().get(key));
    }

    @Override
    public long aco$listInto(long listed, AEKey key) {
        return InfinityRows.listInto(listed, getCellStoredMap().get(key));
    }

    /** No other inventory shares its rows. */
    @Override
    public Object aco$storeIdentity() {
        return this;
    }

    @Override
    public boolean aco$holds(AEKey key) {
        return aco$exactAmount(key).signum() > 0;
    }

    @Override
    public BigInteger aco$exactAmount(AEKey key) {
        BigInteger amount = getCellStoredMap().get(key);
        return amount == null || amount.signum() <= 0 ? BigInteger.ZERO : amount;
    }

    @Override
    public Map<AEKey, BigInteger> aco$uncachedRows() {
        return getCellStoredMap();
    }

    @Inject(method = {"insert", "extract"}, at = @At("RETURN"), require = 2)
    private void aco$moved(AEKey what, long amount, Actionable mode, IActionSource source,
            CallbackInfoReturnable<Long> cir) {
        if (mode == Actionable.MODULATE && cir.getReturnValue() > 0) {
            aco$state.onMutation(what);
        }
    }
}
