package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** Thread-safe central registry backing {@code AcoV5} for all 4 API v5 contracts. */
public final class AcoV5Registry {

    private static final Comparator<AcoBatchTargetSpi> BATCH_ORDER =
            Comparator.comparingInt(AcoBatchTargetSpi::priority).reversed()
                    .thenComparing(AcoBatchTargetSpi::id);

    private static final Comparator<AcoPlannerPolicySpi> POLICY_ORDER =
            Comparator.comparingInt(AcoPlannerPolicySpi::priority).reversed()
                    .thenComparing(AcoPlannerPolicySpi::id);

    private final CopyOnWriteArrayList<AcoCapacityContract.PhysicalCapacityProvider> capacityProviders =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<AcoBatchTargetSpi> batchAdapters =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<AcoPlannerPolicySpi> plannerPolicies =
            new CopyOnWriteArrayList<>();

    public void registerCapacityProvider(final AcoCapacityContract.PhysicalCapacityProvider provider) {
        Objects.requireNonNull(provider, "provider");
        this.capacityProviders.addIfAbsent(provider);
    }

    public Optional<BigInteger> resolvePhysicalCapacity(final Object cpuOrCluster) {
        if (cpuOrCluster == null) {
            return Optional.empty();
        }
        for (final AcoCapacityContract.PhysicalCapacityProvider provider : this.capacityProviders) {
            final BigInteger cap = provider.physicalCapacityOf(cpuOrCluster);
            if (cap != null && cap.signum() >= 0) {
                return Optional.of(cap);
            }
        }
        return Optional.empty();
    }

    public void registerBatchTarget(final AcoBatchTargetSpi adapter) {
        Objects.requireNonNull(adapter, "adapter");
        this.batchAdapters.removeIf(existing -> existing.id().equals(adapter.id()));
        this.batchAdapters.add(adapter);
        this.batchAdapters.sort(BATCH_ORDER);
    }

    public Optional<AcoBatchTargetSpi> batchTarget(final String id) {
        for (final AcoBatchTargetSpi adapter : this.batchAdapters) {
            if (adapter.id().equals(id)) {
                return Optional.of(adapter);
            }
        }
        return Optional.empty();
    }

    public List<AcoBatchTargetSpi> batchTargets() {
        return Collections.unmodifiableList(new ArrayList<>(this.batchAdapters));
    }

    public Optional<AcoBatchTargetSpi> findBatchTarget(
            final Object provider,
            final Object pattern,
            final Object target) {
        for (final AcoBatchTargetSpi adapter : this.batchAdapters) {
            final Object resolvedTarget = adapter.resolveProviderOwnedTarget(provider).orElse(target);
            if (adapter.supports(provider, pattern, resolvedTarget)) {
                return Optional.of(adapter);
            }
        }
        return Optional.empty();
    }

    public void registerPlannerPolicy(final AcoPlannerPolicySpi policy) {
        Objects.requireNonNull(policy, "policy");
        this.plannerPolicies.removeIf(existing -> existing.id().equals(policy.id()));
        this.plannerPolicies.add(policy);
        this.plannerPolicies.sort(POLICY_ORDER);
    }

    public List<AcoPlannerPolicySpi> plannerPolicies() {
        return Collections.unmodifiableList(new ArrayList<>(this.plannerPolicies));
    }

    public List<AcoPlannerSession> openPlannerSessions(final Object grid, final Object rootKey) {
        final List<AcoPlannerSession> active = new ArrayList<>();
        for (final AcoPlannerPolicySpi policy : this.plannerPolicies) {
            policy.openSession(grid, rootKey).ifPresent(active::add);
        }
        return Collections.unmodifiableList(active);
    }
}
