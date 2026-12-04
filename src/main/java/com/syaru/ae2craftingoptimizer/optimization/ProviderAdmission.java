package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.me.storage.CompositeStorage;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeDirectionalTargetStorage;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import java.util.IdentityHashMap;
import java.util.Set;

/** Uses the actual external lane wrapper for every native AE2 preflight row. */
public final class ProviderAdmission {
    private ProviderAdmission() {}

    public static long simulate(PatternProviderTarget target, AEKey key, long amount, Actionable mode) {
        if (mode == Actionable.SIMULATE && OrderedExecutionFeatures.crafting()
                && target instanceof MekanismPatternReceipt.Target owner && NativeTarget.OWNED.get(target.getClass())) {
            if (owner.aco$privateExternalStorage() instanceof AdvancedAeDirectionalTargetStorage lanes) {
                return lanes.simulateAdmission(key, amount, owner.aco$receiptSource());
            }
            var storage = owner.aco$traceStorage();
            if (storage != null && storage.getClass() == CompositeStorage.class && amount > 0 && key != null
                    && (key.getClass() == AEItemKey.class && CraftingMaterialFlowOwnership.orderedItemKeyConfirmed()
                        || VerifiedChemicalKey.matchesDirectDebit(key))
                    && CompositeLanes.OWNED
                    && storage instanceof MekanismPatternReceipt.Lanes lanes
                    && lanes.aco$receiptLanes() instanceof IdentityHashMap<?, ?> observed
                    && observed.getClass() == IdentityHashMap.class) {
                // The original wrapper resolves the lane at each row. Keep that live read
                // so a permission callback can change the next row's destination.
                if (observed.get(key.getType()) instanceof appeng.api.storage.MEStorage lane) {
                    long admitted = MekanismPatternReceipt.inspectLiveLane(lane, key, amount);
                    if (admitted != MekanismPatternReceipt.USE_NATIVE_LANE) return admitted;
                }
            }
        }
        return target.insert(key, amount, mode);
    }

    private static final class CompositeLanes {
        private static final String NAME = "appeng.me.storage.CompositeStorage";
        private static final String ACCESS = "ae2_crafting_optimizer.mixins.json:ReceiptCompositeMixin";
        private static final String PUBLICATION = "ae2_crafting_optimizer.mixins.json:CompositeStoragePublicationMixin";
        private static final boolean OWNED = OptionalAddonMixinContracts.matchesClass("ae2",
                NAME.replace('.', '/') + ".class", "8823a1827bd0dfddb3c7093e15f614864d9838688c842f0ea9279f62984218c9")
                && (ScopedTransformOwners.matchesSingleWovenMixin(NAME, ACCESS)
                    || ScopedTransformOwners.matchesPhysical(NAME, Set.of(ACCESS), Set.of(ACCESS, PUBLICATION)));
    }

    private static final class NativeTarget {
        private static final String OWNER = "ae2_crafting_optimizer.mixins.json:ReceiptTargetMixin";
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
                return nativeInsert && ScopedTransformOwners.matchesSingleWovenMixin(name, OWNER);
            }
        };
    }
}
