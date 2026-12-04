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
                && mode == Actionable.SIMULATE && NativeTarget.OWNED.get(target.getClass())) {
            return lanes.simulateAdmission(key, amount, owner.aco$receiptSource());
        }
        return target.insert(key, amount, mode);
    }

    private static final class NativeTarget {
        private static final Set<String> OWNERS = Set.of("ae2_crafting_optimizer.mixins.json:ReceiptTargetMixin");
        private static final ClassValue<Boolean> OWNED = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                var name = type.getName();
                var path = name.replace('.', '/') + ".class";
                boolean nativeInsert = switch (name) {
                    case "appeng.helpers.patternprovider.PatternProviderTargetCache$1" ->
                        OptionalAddonMixinContracts.matchesClass("ae2", path,
                                "a6035bbf68b220cb585fa243026155aeaee005b9641ea0a98951f0dbfe37bf17");
                    case "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache$1" ->
                        OptionalAddonMixinContracts.matchesClass("advanced_ae", path,
                                "d29849e7e82e04ea93ed356a59bd872a98d9b51aad91193a17ac44032e505a2e");
                    default -> false;
                };
                return nativeInsert && ScopedTransformOwners.matchesPhysical(name, OWNERS, OWNERS);
            }
        };
    }
}
