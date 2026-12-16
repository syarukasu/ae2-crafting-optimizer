package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;
import com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine;
import com.syaru.ae2craftingoptimizer.runtime.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.PatternProviderPorts;
import java.util.function.Predicate;

/**
 * When GTCEu's ME pattern buffer takes a batch ({@link GtBufferBatch}): the buffer's own class, neither it nor
 * its internal slot carrying a foreign mixin, and every gate of its {@code pushPattern} open (formed, grid node
 * active, the pattern listed) for AE2's plain processing pattern. GTCEu 7.5.3 has no blocking mode and no busy
 * state; {@code isBusy} is still asked. Anything else keeps the buffer's own push, once per copy.
 */
public final class GtBufferPorts {
    private static final boolean KEEPS = keeps(ForeignMixins::providerVetoed);

    private GtBufferPorts() {
    }

    /** Whether {@code buffer} may take a batch of {@code details} now. */
    public static boolean ready(Object buffer, IPatternDetails details) {
        return KEEPS && exact(buffer) && buffer instanceof GtBufferHost host
                && buffer instanceof GtBufferAccess access && admits(host, access, details);
    }

    /** The buffer's own class: a subclass may override its push or its slots. */
    static boolean exact(Object buffer) {
        return buffer.getClass() == MEPatternBufferPartMachine.class;
    }

    /** Whether neither the buffer's class nor its internal slot's class carries a mixin {@code vetoed} names. */
    static boolean keeps(Predicate<Class<?>> vetoed) {
        return !vetoed.test(MEPatternBufferPartMachine.class)
                && !vetoed.test(MEPatternBufferPartMachine.InternalSlot.class);
    }

    /** The gates of the buffer's {@code pushPattern} for the pattern itself; the keys are asked per batch. */
    static boolean admits(GtBufferHost host, GtBufferAccess access, IPatternDetails details) {
        return PatternProviderPorts.plainPattern(details) && host.isFormed() && !host.isBusy()
                && host.getMainNode().isActive() && access.aco$gtSlots().containsKey(details);
    }
}
