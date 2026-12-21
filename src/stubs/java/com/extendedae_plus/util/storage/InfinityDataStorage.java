package com.extendedae_plus.util.storage;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;

/**
 * Compile-only signatures of ExtendedAE Plus ({@code GaLicn/ExtendedAE_Plus},
 * {@code src/main/java/com/extendedae_plus/util/storage/InfinityDataStorage.java}). Never bundled. No build has all
 * three maps: 1.5.5 has {@code amounts} (read only by {@code InfinityCellTrackingMixin}), 1.6.4 has
 * {@code longAmounts} and {@code bigAmounts} (read only by {@code InfinitySplitCellTrackingMixin}); the structural
 * checks apply each mixin only to its own build.
 */
public class InfinityDataStorage {
    /** 1.5.5: every row. */
    public final Object2ObjectMap<AEKey, BigInteger> amounts = null;
    /** 1.6.4: the rows of up to 63 bits. */
    public final Object2LongMap<AEKey> longAmounts = null;
    /** 1.6.4: the rows beyond {@code Long.MAX_VALUE}. */
    public final Object2ObjectMap<AEKey, BigInteger> bigAmounts = null;
}
