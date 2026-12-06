package com.syaru.ae2craftingoptimizer.integration;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingPlan;
import com.syaru.ae2craftingoptimizer.access.PhysicalCraftingCpuOwner;
import com.syaru.ae2craftingoptimizer.engine.BigIntegerCraftingPlan;
import com.syaru.ae2craftingoptimizer.engine.ExactCraftingJobLedger;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;

/** A private plan copy lets the native code allocate its CPU, link, and pattern identities. */
public final class AdvancedAeWideSubmission implements AutoCloseable {
    private static final ThreadLocal<AdvancedAeWideSubmission> CURRENT = new ThreadLocal<>();
    private static final ClassValue<java.lang.reflect.Method> AQE_OWNER = new ClassValue<>() {
        @Override protected java.lang.reflect.Method computeValue(Class<?> cpu) {
            try {
                return cpu.getMethod("aqe$hasBigIntegerQuantumCore");
            } catch (NoSuchMethodException | RuntimeException unavailable) {
                return null;
            }
        }
    };
    private static final ClassValue<java.lang.reflect.Method> AQE_PHYSICAL_JOB = new ClassValue<>() {
        @Override protected java.lang.reflect.Method computeValue(Class<?> logic) {
            try {
                return logic.getMethod("aqe$hasPhysicalExecution");
            } catch (NoSuchMethodException | RuntimeException unavailable) {
                return null;
            }
        }
    };

    private final Object cluster;
    private final BigIntegerCraftingPlan plan;
    private final CraftingPlan facade;
    private PhysicalCraftingCpuOwner assigned;

    public AdvancedAeWideSubmission(Object cluster, BigIntegerCraftingPlan plan) {
        this.cluster = cluster;
        this.plan = plan;
        if (CURRENT.get() != null) throw new IllegalStateException("nested exact AdvancedAE submission");
        Map<IPatternDetails, Long> patterns = new LinkedHashMap<>();
        for (var pattern : plan.exactPatternTimes().keySet()) patterns.put(pattern, 1L);
        facade = new CraftingPlan(plan.finalOutput(), ExactCraftingJobLedger.saturatedLong(plan.exactBytes()),
                false, false, new KeyCounter(), new KeyCounter(), new KeyCounter(), Map.copyOf(patterns));
        CURRENT.set(this);
    }

    public static AdvancedAeWideSubmission current() { return CURRENT.get(); }

    public static boolean belongsToAqe(Object cluster) {
        if (!CraftingMaterialFlowOwnership.advancedAqePresent()) return false;
        try {
            var predicate = AQE_OWNER.get(cluster.getClass());
            return predicate == null || !Boolean.FALSE.equals(predicate.invoke(cluster));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return true;
        }
    }

    public static boolean hasAqePhysicalJob(Object logic) {
        if (!CraftingMaterialFlowOwnership.advancedAqePresent()) return false;
        try {
            var predicate = AQE_PHYSICAL_JOB.get(logic.getClass());
            return predicate == null || !Boolean.FALSE.equals(predicate.invoke(logic));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return true;
        }
    }

    public static BigInteger capacity(BigInteger storage, BigInteger multipliers, BigInteger reserved) {
        return storage.multiply(multipliers.max(BigInteger.ONE)).subtract(reserved).max(BigInteger.ZERO);
    }

    public boolean owns(Object candidate, ICraftingPlan offered) { return candidate == cluster && facade == offered; }
    public boolean ownsCluster(Object candidate) { return candidate == cluster; }
    public CraftingPlan facade() { return facade; }
    public BigIntegerCraftingPlan plan() { return plan; }
    public PhysicalCraftingCpuOwner assigned() { return assigned; }

    public void assign(PhysicalCraftingCpuOwner owner) {
        if (assigned != null) throw new IllegalStateException("exact AdvancedAE submission allocated multiple CPUs");
        assigned = owner;
    }

    @Override public void close() { CURRENT.remove(); }
}
