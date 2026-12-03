package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeDirectionalTargetStorage;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import java.util.Set;

/** Uses the actual external lane wrapper for every native AE2 preflight row. */
public final class ProviderAdmission {
    private ProviderAdmission() {}

    public static long simulate(PatternProviderTarget target, AEKey key, long amount, Actionable mode) {
        if (OrderedExecutionFeatures.crafting() && target instanceof MekanismPatternReceipt.Target owner
                && owner.aco$privateExternalStorage() instanceof AdvancedAeDirectionalTargetStorage lanes
                && mode == Actionable.SIMULATE && NativeTarget.VERIFIED && target.getClass() == NativeTarget.TYPE) {
            return lanes.simulateAdmission(key, amount, owner.aco$receiptSource());
        }
        return target.insert(key, amount, mode);
    }

    private static final class NativeTarget {
        private static final String NAME = "appeng.helpers.patternprovider.PatternProviderTargetCache$1";
        private static final Class<?> TYPE = targetType();
        private static final boolean VERIFIED = verified();

        private static Class<?> targetType() {
            try {
                return Class.forName(NAME, false, ProviderAdmission.class.getClassLoader());
            } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) {
                return null;
            }
        }

        private static boolean verified() {
            var owners = Set.of("ae2_crafting_optimizer.mixins.json:ReceiptTargetMixin");
            return TYPE != null && OptionalAddonMixinContracts.matchesClass("ae2", NAME.replace('.', '/') + ".class",
                    "a6035bbf68b220cb585fa243026155aeaee005b9641ea0a98951f0dbfe37bf17")
                    && ScopedTransformOwners.matchesPhysical(NAME, owners, owners);
        }
    }
}
