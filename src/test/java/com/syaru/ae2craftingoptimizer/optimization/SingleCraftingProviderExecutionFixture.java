package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.batch.CountedPatternBatchTarget;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingJobAccess;
import com.syaru.ae2craftingoptimizer.engine.BigIntegerCraftingPlan;
import com.syaru.ae2craftingoptimizer.engine.ExactCraftingJobState;
import com.syaru.ae2craftingoptimizer.mixin.CountedProviderListMixin;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;

/** Standalone calls against the Forge AE2 API without initializing the game. */
public final class SingleCraftingProviderExecutionFixture {
    public static void main(String[] args) throws ReflectiveOperationException {
        verifyProviderCursor();
        verifyAcceptanceCallback();
        verifyOwnershipCheck();
        System.out.println("R01 provider cursor and single acceptance fixture passed");
    }

    private static void verifyProviderCursor() throws ReflectiveOperationException {
        Class<?> type = Class.forName("appeng.me.service.helpers.NetworkCraftingProviders$CraftingProviderList");
        var constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        @SuppressWarnings("unchecked")
        var nativeList = (Iterable<ICraftingProvider>) constructor.newInstance();
        var add = type.getDeclaredMethod("add", ICraftingProvider.class);
        add.setAccessible(true);
        var one = new CountedProvider();
        var other = new Provider();
        var two = new CountedProvider();
        add.invoke(nativeList, one);
        add.invoke(nativeList, other);
        add.invoke(nativeList, two);

        var nativeProviders = type.getDeclaredField("providers");
        nativeProviders.setAccessible(true);
        var scope = new CountedProviderListMixin() {};
        var mixinProviders = CountedProviderListMixin.class.getDeclaredField("providers");
        mixinProviders.setAccessible(true);
        mixinProviders.set(scope, nativeProviders.get(nativeList));

        check(nativeList.iterator().next() == one, "the first selection starts the native cycle");
        check(scope.aco$countedProviderCount() == -1, "mixed routes decline structurally");
        check(scope.aco$copyProviderOrderWithoutRotation().equals(List.of(one, other, two)),
                "V2 classification reads the structural list without rotating the native route");
        check(nativeList.iterator().next() == other, "mixed decline leaves the next provider unchanged");
        check(nativeList.iterator().next() == two, "native order and cursor are retained");

        var remove = type.getDeclaredMethod("remove", ICraftingProvider.class);
        remove.setAccessible(true);
        remove.invoke(nativeList, other);
        check(scope.aco$countedProviderCount() == 2, "the full counted route is eligible");
        check(nativeList.iterator().next() == one, "eligibility check does not consume the counted first provider");

        var attempt = new CraftingProviderAttempt();
        var route = attempt.new Route(nativeList);
        var counted = route.candidates().iterator();
        check(counted.hasNext(), "one position remains after the native rotation");
        var declined = counted.next();
        check(declined.provider() == two && !declined.isBusy(), "counted admission at the current cursor");
        var ordinary = route.nativeProviders().iterator();
        check(ordinary.next() == two && !route.nativeBusy(two) && two.busyCalls == 1,
                "single continuation reuses the declined provider admission");
        check(ordinary.hasNext() && ordinary.next() == one && !route.nativeBusy(one) && one.busyCalls == 1,
                "ordinary continues at the next provider in the same cycle");
        check(!ordinary.hasNext() && nativeList.iterator().next() == two, "no second native cycle was consumed");
    }

    private static void verifyAcceptanceCallback() {
        var provider = new Provider();
        var inputs = new KeyCounter[0];
        var failures = new IllegalStateException("provider acceptance failed");
        for (boolean accepted : new boolean[] {false, true}) {
            provider.accept = accepted;
            boolean expected = provider.pushPattern(null, inputs);
            check(SingleCraftingProviderExecution.push(provider, null, inputs) == expected, "ordinary return value");
            check(GTCountedInputPush.push(provider, null, inputs) == expected, "counted API return value");
        }
        check(provider.calls.size() == 6 && provider.calls.stream().allMatch(call -> call == inputs),
                "each call reaches the same provider and payload once");
        provider.failure = failures;
        try {
            SingleCraftingProviderExecution.push(provider, null, inputs);
            throw new AssertionError("provider failure was swallowed");
        } catch (IllegalStateException thrown) {
            check(thrown == failures && provider.calls.size() == 7, "fault is propagated without retry");
        }
    }

    private static void verifyOwnershipCheck() {
        check(!SingleCraftingProviderExecution.isOwnedByExactExecution(null), "idle CPU");
        check(!SingleCraftingProviderExecution.isOwnedByExactExecution(new Object()), "ordinary owner");
        for (boolean exact : new boolean[] {false, true}) {
            check(SingleCraftingProviderExecution.isOwnedByExactExecution(new Job(exact)) == exact,
                    "exact owner predicate");
        }
    }

    private record Job(boolean exact) implements ExactCraftingJobAccess {
        @Override public boolean aco$isExactJob() { return exact; }
        @Override public void aco$installExactState(BigIntegerCraftingPlan plan) { throw unexpectedJobAccess(); }
        @Override public void aco$loadExactState(CompoundTag owner) { throw unexpectedJobAccess(); }
        @Override public void aco$writeExactState(CompoundTag owner) { throw unexpectedJobAccess(); }
        @Override public ExactCraftingJobState aco$getExactState() { throw unexpectedJobAccess(); }
        @Override public Map<AEItemKey, BigInteger> aco$getExactRemainingTasks() { throw unexpectedJobAccess(); }
        @Override public Map<AEKey, BigInteger> aco$getExactWaitingFor() { throw unexpectedJobAccess(); }
        @Override public BigInteger aco$getExactRemainingOutput() { throw unexpectedJobAccess(); }
        @Override public boolean aco$isExactAccountingBalanced() { throw unexpectedJobAccess(); }
        @Override public void aco$reconcileExactAccounting(Map<AEItemKey, BigInteger> dispatchedTasks,
                Map<AEKey, BigInteger> introducedOutputs, Map<AEKey, BigInteger> creditedOutputs,
                BigInteger remainingOutput) {
            throw unexpectedJobAccess();
        }

        private AssertionError unexpectedJobAccess() {
            return new AssertionError("classification must not read or mutate exact accounting");
        }
    }

    private static class Provider implements ICraftingProvider {
        final List<KeyCounter[]> calls = new ArrayList<>();
        boolean accept;
        RuntimeException failure;

        @Override public List<IPatternDetails> getAvailablePatterns() {
            throw new AssertionError("eligibility called the provider");
        }

        @Override public boolean isBusy() {
            throw new AssertionError("eligibility read live provider state");
        }

        @Override public boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputs) {
            calls.add(inputs);
            if (failure != null) throw failure;
            return accept;
        }
    }

    private static final class CountedProvider extends Provider implements CountedPatternBatchTarget {
        int busyCalls;

        @Override public boolean isBusy() {
            if (++busyCalls > 1) throw new AssertionError("provider admission was replayed");
            return false;
        }

        @Override public long aco$countedExecutionLimit(IPatternDetails pattern, Map<AEKey, BigInteger> inputs,
                long offered) {
            throw new AssertionError("eligibility probed live headroom");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
