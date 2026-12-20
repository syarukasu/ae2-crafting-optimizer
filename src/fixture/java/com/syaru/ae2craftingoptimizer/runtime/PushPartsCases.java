package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BytesProbe;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;

/**
 * The copy's key types answered by lookup equal a walk over its keys; a copy whose amounts saturate a long pushes no
 * whole copy; the exact bytes' double is the quotient's, never NaN, infinite only past a double's range.
 */
final class PushPartsCases {
    private PushPartsCases() {
    }

    static void run() {
        keyTypes();
        overflow();
        bytes();
    }

    private static void keyTypes() {
        List<AEKey> pool = List.of(AEItemKey.of(Items.STONE), AEItemKey.of(Items.DIRT), AEFluidKey.of(Fluids.WATER),
                AEFluidKey.of(Fluids.LAVA), AEItemKey.of(Items.COBBLESTONE));
        Random random = new Random(20261220L);
        for (int c = 0; c < 2_000; c++) {
            CopyInputs copy = new CopyInputs();
            List<AEKey> keys = new ArrayList<>();
            for (int i = 0, n = 1 + random.nextInt(8); i < n; i++) {
                AEKey key = pool.get(random.nextInt(pool.size()));
                copy.add(key, 1 + random.nextInt(64));
                if (!keys.contains(key)) {
                    keys.add(key);
                }
            }
            check(copy.size() == keys.size(), "one row per key");
            int types = 0;
            for (int i = 0; i < keys.size(); i++) {
                int same = 0;
                int first = -1;
                int other = -1;
                for (int j = 0; j < keys.size(); j++) {
                    if (keys.get(j).getType() == keys.get(i).getType()) {
                        same++;
                        first = first < 0 ? j : first;
                        other = other < 0 && j != i ? j : other;
                    }
                }
                types += first == i ? 1 : 0;
                check(copy.sameType(i) == same && copy.leader(i) == first, "same type and leader by lookup: " + c);
                int partner = keys.get(i) instanceof AEItemKey ? -1 : other;
                check(copy.partner(i) == partner, "the probe's partner is the type's first other key: " + c);
            }
            check(copy.types() == types, "types by lookup: " + c);
        }
    }

    private static void overflow() {
        CopyInputs copy = new CopyInputs();
        AEKey stone = AEItemKey.of(Items.STONE);
        copy.add(stone, Long.MAX_VALUE - 5);
        copy.add(AEItemKey.of(Items.DIRT), 3);
        check(copy.maxCopies() == 1L, "one copy of a near-long amount");
        copy.add(stone, 10);
        check(copy.amount(0) == Long.MAX_VALUE && copy.maxCopies() == 0L,
                "a key whose amount saturates a long: no whole copy is pushed");
    }

    private static void bytes() {
        check(BytesProbe.nearest(BigInteger.valueOf(5), 8, BigInteger.valueOf(24)) == 8.0, "5 + 24/8");
        check(BytesProbe.nearest(BigInteger.ZERO, 3, BigInteger.ONE) == 1.0 / 3.0, "one third, divided once");
        BigInteger huge = BigInteger.TEN.pow(400);
        double past = BytesProbe.nearest(huge, 8, huge);
        check(Double.isInfinite(past) && !Double.isNaN(past), "past a double's range: infinite, never NaN");
        BigInteger wide = BigInteger.ONE.shiftLeft(80).add(BigInteger.ONE);
        double divided = BytesProbe.nearest(BigInteger.ZERO, 8, wide.multiply(BigInteger.valueOf(8)));
        check(divided == wide.doubleValue(), "a quotient past 2^53 rounded once");
    }
}
