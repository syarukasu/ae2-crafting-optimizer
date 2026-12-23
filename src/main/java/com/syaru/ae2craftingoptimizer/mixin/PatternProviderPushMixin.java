package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.BulkPort;
import com.syaru.ae2craftingoptimizer.runtime.BulkTargets;
import com.syaru.ae2craftingoptimizer.runtime.PatternProviderPorts;
import com.syaru.ae2craftingoptimizer.runtime.TargetVerdict;
import com.syaru.ae2craftingoptimizer.runtime.TargetVerdictHolder;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Caches a pattern provider's target verdict (whether its target takes the v3 fast lane) and makes the
 * provider a {@link BulkPort}: a unified job pushes a whole batch into it in one call, with its targets
 * resolved once per tick. The provider's {@code pushPattern} itself is not hooked: every other push,
 * and every push a bulk push cannot stand for, runs AE2's own as compiled.
 */
@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderPushMixin implements TargetVerdictHolder, BulkPort {
    @Unique
    private TargetVerdict aco$verdict;
    @Unique
    private BulkTargets aco$targets;

    @Override
    public TargetVerdict aco$verdict() {
        if (aco$verdict == null) {
            aco$verdict = new TargetVerdict();
        }
        return aco$verdict;
    }

    @Override
    public boolean aco$bulkReady(IPatternDetails details, long tick) {
        return PatternProviderPorts.ready(this, details) && PatternProviderPorts.pushable(aco$bulkTargets(tick));
    }

    @Override
    public BulkTargets aco$bulkTargets(long tick) {
        if (aco$targets == null) {
            aco$targets = new BulkTargets();
        }
        return PatternProviderPorts.targets(this, aco$targets, tick);
    }

    @Override
    public int aco$bulkRotation() {
        return PatternProviderPorts.rotation(this);
    }

    @Override
    public boolean aco$bulkBusy() {
        return PatternProviderPorts.busy(this);
    }

    @Override
    public void aco$bulkQueue(AEKey what, long amount, Direction side) {
        PatternProviderPorts.queue(this, what, amount, side);
    }

    @Override
    public void aco$bulkPushed(IPatternDetails details, Direction side, int advance) {
        PatternProviderPorts.pushed(this, details, side, advance);
    }

    @Override
    public void aco$bulkRotated(int advance) {
        PatternProviderPorts.rotated(this, advance);
    }

    @Override
    public long aco$bulkLimit() {
        return PatternProviderPorts.limit(this);
    }

    @Override
    public boolean aco$bulkEdged() {
        return PatternProviderPorts.edged(this);
    }

    @Override
    public void aco$bulkRepeated(IPatternDetails details, long times) {
        PatternProviderPorts.repeated(this, details, times);
    }

    @Override
    public boolean aco$bulkBlocking() {
        return PatternProviderPorts.blocking(this);
    }

    @Override
    public boolean aco$bulkHolds(PatternProviderTarget target) {
        return PatternProviderPorts.holds(this, target);
    }
}
