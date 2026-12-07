package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.api.batch.CountedPatternBatchTarget;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingJobAccess;
import com.syaru.ae2craftingoptimizer.engine.BigIntegerCraftingPlan;
import com.syaru.ae2craftingoptimizer.engine.ExactCraftingJobState;
import com.syaru.ae2craftingoptimizer.fallback.OverrideInspector;
import com.syaru.ae2craftingoptimizer.mixin.CountedProviderListMixin;
import com.syaru.ae2craftingoptimizer.mixin.UnorderedCraftingCandidatesMixin;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Standalone calls against the Forge AE2 API without initializing the game. */
public final class SingleCraftingProviderExecutionFixture {
    public static void main(String[] args) throws ReflectiveOperationException {
        verifyProviderCursor();
        verifyAcceptanceCallback();
        verifyOwnershipCheck();
        verifyRemainderContinuation();
        verifyUnorderedCraftingCandidates();
        verifyRouterEntryOwnership();
        verifyLiveReservation();
        System.out.println("R01 provider cursor, acceptance, remainder and input candidate fixture passed");
    }

    private static void verifyRouterEntryOwnership() {
        check(OverrideInspector.ownsProviderEntry(PatternProviderLogic.class), "the native provider owns its entry");
        check(OverrideInspector.ownsProviderEntry(InheritedProviderLogic.class), "inherited entry keeps its native owner");
        check(!OverrideInspector.ownsProviderEntry(OverriddenProviderLogic.class), "a new owner keeps its override");
    }

    private static void verifyLiveReservation() {
        var offer = new LiveInputReservation<String>(1);
        check(offer.take(0, "iron", 4, 6) == 4, "the first material reserves real capacity");
        check(offer.take(0, "gold", 1, 6) == 0, "a different material cannot reserve the same slot");
        check(offer.take(0, "iron", 4, 6) == 2, "a second row sees only unreserved capacity");
        offer.clear();
        check(offer.take(0, "iron", 4, 0) == 0, "the next offer sees capacity consumed by a live external insert");
    }

    private abstract static class InheritedProviderLogic extends PatternProviderLogic {
        InheritedProviderLogic() { super(null, null); }
    }

    private abstract static class OverriddenProviderLogic extends InheritedProviderLogic {
        @Override public boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputs) { return false; }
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

    private static void verifyRemainderContinuation() {
        var ingredient = new FixtureKey();
        var container = new FixtureKey();
        var calls = new ArrayList<AEKey>();
        var validityCalls = new ArrayList<AEKey>();
        var input = new IPatternDetails.IInput() {
            @Override public GenericStack[] getPossibleInputs() { return new GenericStack[0]; }
            @Override public long getMultiplier() { return 1; }
            @Override public boolean isValid(AEKey key, Level level) {
                validityCalls.add(key);
                return validityCalls.size() == 1;
            }
            @Override public AEKey getRemainingKey(AEKey key) {
                calls.add(key);
                return key == ingredient && calls.size() == 1 ? container : null;
            }
        };
        var attempt = new CraftingInputObservations(null, null);
        check(attempt.remainder(input, ingredient) == container, "counted precheck sees a returned container");
        for (int candidate = 0; candidate < 2; candidate++) {
            var preview = new CraftingInputObservations.Extraction(attempt, null, new KeyCounter(), false);
            check(preview.valid(input, ingredient) && preview.remainder(input, ingredient) == container,
                    "each preview keeps the first validity and container answers");
        }
        var nativeInputs = new CraftingInputObservations.Extraction(attempt, null, new KeyCounter(), true);
        check(nativeInputs.valid(input, ingredient) && nativeInputs.remainder(input, ingredient) == container
                        && validityCalls.equals(List.of(ingredient)) && calls.equals(List.of(ingredient)),
                "single continuation keeps both answers without repeating either callback");
        check(!nativeInputs.valid(input, ingredient) && nativeInputs.remainder(input, ingredient) == null
                        && validityCalls.equals(List.of(ingredient, ingredient))
                        && calls.equals(List.of(ingredient, ingredient)),
                "another native occurrence is a new callback");
    }

    private static void verifyUnorderedCraftingCandidates() {
        var map = new UnorderedCraftingCandidatesMixin() {};
        var first = new FixtureKey();
        var second = new FixtureKey();
        var replacement = new FixtureKey();
        check(map.aco$unorderedCraftingKeys().isEmpty(), "the empty native group has no candidates");
        map.put(first, 1);
        map.put(second, 4);
        List<AEKey> original = new ArrayList<>(map.keySet());
        var snapshot = map.aco$unorderedCraftingKeys();
        check(snapshot.equals(original), "candidate identities and native hash order match");
        map.addTo(second, 20);
        map.put(first, 0);
        check(map.aco$unorderedCraftingKeys() == snapshot, "quantity writes including zero reuse the key snapshot");
        map.removeLong(first);
        map.put(replacement, 2);
        check(map.aco$unorderedCraftingKeys().equals(new ArrayList<>(map.keySet())),
                "removal and insertion with the same size use the new native order");
        check(snapshot.equals(original), "already-enumerated input slots keep their original snapshot");
        for (int index = 0; index < 64; index++) map.put(new FixtureKey(), index);
        check(map.aco$unorderedCraftingKeys() == null, "large groups use native enumeration");
        map.clear();
        map.put(second, 1);
        map.put(null, 1);
        check(map.aco$unorderedCraftingKeys() == null, "the reserved null key uses native enumeration");
        map.removeLong(null);
        check(map.aco$unorderedCraftingKeys().equals(List.of(second)), "query after reset sees only the live key");
    }

    private static final class FixtureKey extends AEKey {
        @Override public Object getPrimaryKey() { return this; }
        @Override public AEKey dropSecondary() { return this; }
        @Override public AEKeyType getType() { throw unexpectedKeyAccess(); }
        @Override public CompoundTag toTag() { throw unexpectedKeyAccess(); }
        @Override public ResourceLocation getId() { throw unexpectedKeyAccess(); }
        @Override public void writeToPacket(FriendlyByteBuf buffer) { throw unexpectedKeyAccess(); }
        @Override protected Component computeDisplayName() { throw unexpectedKeyAccess(); }
        @Override public void addDrops(long amount, List<ItemStack> drops, Level level, BlockPos pos) {
            throw unexpectedKeyAccess();
        }
        private AssertionError unexpectedKeyAccess() {
            return new AssertionError("input continuation needs only key identity");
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
