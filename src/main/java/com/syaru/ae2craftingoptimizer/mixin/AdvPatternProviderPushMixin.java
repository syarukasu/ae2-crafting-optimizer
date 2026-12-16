package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import com.syaru.ae2craftingoptimizer.compat.AdvPatternProviderPorts;
import com.syaru.ae2craftingoptimizer.runtime.BulkTargets;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

/**
 * AdvancedAE's pattern provider takes a whole batch into its one target in one call ({@link BulkPort});
 * everything is decided in {@link AdvPatternProviderPorts}.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic", remap = false)
public abstract class AdvPatternProviderPushMixin implements BulkPort {
    @Unique
    private BulkTargets aco$targets;

    @Override
    public boolean aco$bulkReady(IPatternDetails details, long tick) {
        return AdvPatternProviderPorts.ready(this, details)
                && AdvPatternProviderPorts.single(aco$bulkTargets(tick));
    }

    @Override
    public BulkTargets aco$bulkTargets(long tick) {
        if (aco$targets == null) {
            aco$targets = new BulkTargets();
        }
        return AdvPatternProviderPorts.targets(this, aco$targets, tick);
    }

    @Override
    public int aco$bulkRotation() {
        return AdvPatternProviderPorts.rotation(this);
    }

    @Override
    public boolean aco$bulkBusy() {
        return AdvPatternProviderPorts.busy(this);
    }

    @Override
    public void aco$bulkQueue(AEKey what, long amount, Direction side) {
        AdvPatternProviderPorts.queue(this, what, amount, side);
    }

    @Override
    public void aco$bulkPushed(Direction side, int advance) {
        AdvPatternProviderPorts.pushed(this, side, advance);
    }

    @Override
    public void aco$bulkPushed(Direction side, int advance, long copies) {
        AdvPatternProviderPorts.pushed(this, side, copies);
    }

    @Override
    public void aco$bulkRefused() {
        AdvPatternProviderPorts.refused(this);
    }
}
