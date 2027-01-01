package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.bulk.BulkPort;
import com.syaru.ae2craftingoptimizer.runtime.bulk.BulkTargets;
import com.syaru.ae2craftingoptimizer.runtime.bulk.FullMark;
import com.syaru.ae2craftingoptimizer.runtime.bulk.PatternProviderPorts;
import com.syaru.ae2craftingoptimizer.runtime.target.SinkTargets;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Caches a pattern provider's target verdict (whether its target takes the v3 fast lane) and makes the
 * provider a {@link BulkPort}: a unified job pushes a whole batch into it in one call, with its targets
 * resolved once per tick. The provider's {@code pushPattern} itself is not hooked: every other push,
 * and every push a bulk push cannot stand for, runs AE2's own as compiled; one for a unified job finds the adapters the
 * tick has looked up already.
 */
@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderPushMixin implements SinkTargets.VerdictHolder, BulkPort {
    @Unique
    private SinkTargets.Verdict aco$verdict;
    @Unique
    private BulkTargets aco$targets;
    /** The targets of the tick while the provider's own push for a job runs, else null. */
    @Unique
    private BulkTargets aco$found;
    /** An adapter is being looked up as AE2 does it. */
    @Unique
    private boolean aco$looking;

    /** AE2's push looks each adapter up again for every copy, and once more to send out what is mostly nothing. */
    @Inject(method = "findAdapter", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$foundInTick(Direction side, CallbackInfoReturnable<PatternProviderTarget> cir) {
        if (aco$looking) {
            return;
        }
        PatternProviderTarget known = PatternProviderPorts.found(this, aco$targets, aco$found, side);
        if (known != null) {
            cir.setReturnValue(known);
        }
    }

    @Override
    public PatternProviderTarget aco$look(Direction side) {
        boolean outer = aco$looking;
        aco$looking = true;
        try {
            return PatternProviderPorts.look(this, side);
        } finally {
            aco$looking = outer;
        }
    }

    @Override
    public boolean aco$push(IPatternDetails details, KeyCounter[] inputs, long tick) {
        BulkTargets outer = aco$found;
        aco$found = PatternProviderPorts.lends(this) ? aco$bulkTargets(tick) : null;
        try {
            return ((PatternProviderLogic) (Object) this).pushPattern(details, inputs);
        } finally {
            aco$found = outer;
        }
    }

    @Override
    public SinkTargets.Verdict aco$verdict() {
        if (aco$verdict == null) {
            aco$verdict = new SinkTargets.Verdict();
        }
        return aco$verdict;
    }

    @Override
    public boolean aco$bulkReady(IPatternDetails details, long tick) {
        return PatternProviderPorts.ready(this, details) && PatternProviderPorts.pushable(aco$bulkTargets(tick), details);
    }

    @Override
    public boolean aco$bulkFull(CopyInputs inputs, IPatternDetails details, long tick, FullMark mark) {
        return aco$targets != null && PatternProviderPorts.full(this, aco$targets, inputs, details, tick, mark);
    }

    @Override
    public boolean aco$stillFull(IPatternDetails details, long tick, FullMark mark) {
        return aco$targets != null && PatternProviderPorts.stillFull(this, aco$targets, details, tick, mark);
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
    public boolean aco$bulkEdged(IPatternDetails details) {
        return PatternProviderPorts.ends(this, details);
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
