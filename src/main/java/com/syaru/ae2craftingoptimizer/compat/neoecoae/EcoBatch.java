package com.syaru.ae2craftingoptimizer.compat.neoecoae;

import appeng.api.stacks.GenericStack;
import cn.dancingsnow.neoecoae.api.me.ECOFastPathFacade;
import cn.dancingsnow.neoecoae.api.me.provider.ECOIndeterminateBatchException;
import com.mojang.logging.LogUtils;
import java.util.List;
import org.slf4j.Logger;

/** A batch NeoECOAE prepared ({@link EcoCrafting#prepare}): nothing was taken for it yet. */
public final class EcoBatch {
    private static final Logger LOG = LogUtils.getLogger();
    /** The caller draws the energy when it books the batch, as it does for every push. */
    private static final ECOFastPathFacade.Reservation PAID_LATER = new ECOFastPathFacade.Reservation() {
        @Override
        public void commit() {
            // drawn at the booking
        }

        @Override
        public void refund() {
            // nothing was drawn
        }
    };
    private final ECOFastPathFacade.PreparedBatch batch;

    EcoBatch(ECOFastPathFacade.PreparedBatch batch) {
        this.batch = batch;
    }

    /** What became of a batch handed over. */
    public enum Outcome {
        TAKEN,
        REFUSED,
        /** The provider broke off in the middle: nobody knows whether it holds the inputs. */
        UNKNOWN
    }

    /** The crafts it is for, two at least. */
    public long crafts() {
        return batch.craftCount();
    }

    /** What all its crafts take. */
    public List<GenericStack> inputs() {
        return batch.inputTotal();
    }

    /** What all its crafts make. */
    public List<GenericStack> outputs() {
        return batch.outputs();
    }

    /** What all its crafts leave of their inputs: containers, worn tools. */
    public List<GenericStack> remainders() {
        return batch.remainders();
    }

    /** Hands it over. A provider that throws took nothing, as NeoECOAE has it, but where it says it does not know. */
    public Outcome submit() {
        try {
            return batch.submit(amount -> PAID_LATER) ? Outcome.TAKEN : Outcome.REFUSED;
        } catch (ECOIndeterminateBatchException unknown) {
            LOG.error("ACO: NeoECOAE broke off in the middle of a batch of {} crafts", crafts(), unknown);
            return Outcome.UNKNOWN;
        } catch (RuntimeException refused) {
            LOG.warn("ACO: NeoECOAE refused a batch of {} crafts", crafts(), refused);
            return Outcome.REFUSED;
        }
    }
}
