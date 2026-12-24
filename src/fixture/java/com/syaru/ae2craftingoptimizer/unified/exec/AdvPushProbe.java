package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import java.util.List;

/**
 * A slow-lane push through the real {@link PushStep} into an AdvancedAE provider: {@link ProviderPort} picks
 * {@link ProviderPort#ADV_DIRECTIONAL}, the batch books its copies in the receipt, AE2's push per copy goes on from
 * there, and the booking returns to the job exactly what was not handed over.
 */
public final class AdvPushProbe {
    private AdvPushProbe() {
    }

    /** The port the slow lane picks for {@code details} into {@code provider}. */
    public static String port(ICraftingProvider provider, IPatternDetails details) {
        return ProviderPort.slow(provider, details, 1L).name();
    }

    /**
     * Pushes {@code copies} copies of {@code details} from a job holding exactly their inputs; returns the copies
     * taken followed by what the job holds of each key afterwards.
     */
    public static long[] push(ICraftingProvider provider, IPatternDetails details, List<AEKey> keys, long[] amounts,
            long copies) {
        BigCountTable table = new BigCountTable();
        for (int i = 0; i < keys.size(); i++) {
            table.addLong(KeyIndex.GLOBAL.idOf(keys.get(i)), copies * amounts[i]);
        }
        SlowInputs slow = new SlowInputs(table);
        long covered = slow.cover(1, details, null, copies);
        PushStep step = new PushStep(slow);
        long taken = step.push(provider, details, covered, 1L);
        slow.finish(step.receipt());
        long[] result = new long[keys.size() + 1];
        result[0] = taken;
        for (int i = 0; i < keys.size(); i++) {
            result[i + 1] = table.getLongClamped(KeyIndex.GLOBAL.idOf(keys.get(i)));
        }
        return result;
    }
}
