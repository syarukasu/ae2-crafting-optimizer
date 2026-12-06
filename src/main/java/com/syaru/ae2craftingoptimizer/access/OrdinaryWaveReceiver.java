package com.syaru.ae2craftingoptimizer.access;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.optimization.GtReceiverProgram;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** A fixed resident sink whose individual calls have no external observer. */
public interface OrdinaryWaveReceiver {
    Reservation aco$prepareOrdinaryWaves(IPatternDetails pattern);

    record Reservation(GtReceiverProgram program, Object identity, long capacity, BooleanSupplier valid,
            IntConsumer write) {
        public boolean isCurrent() { return valid.getAsBoolean(); }
        public void commit(int waves) { write.accept(waves); }
    }
}
