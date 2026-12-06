package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;

public final class NativeKey {
    private NativeKey() {}

    public static boolean known(AEKey key) {
        return key != null
                && (key.getClass() == AEItemKey.class
                || key.getClass() == AEFluidKey.class && !((AEFluidKey) key).hasTag()
                || VerifiedChemicalKey.matches(key));
    }
}
