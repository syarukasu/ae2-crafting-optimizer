package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Standalone comparison with no AE2 or Minecraft initialization. */
public final class StorageBusReadSetFixture {
    public static void main(String[] args) {
        var first = new CompositeStoragePublication<String>();
        var second = new CompositeStoragePublication<String>();
        var previous = quantities("iron", 18L, "gold", 7L);
        var changed = quantities("iron", 20L, "copper", 3L);
        publish(first, Map.of(), previous);
        publish(second, Map.of(), Map.of("iron", 6L));

        var initial = observe(first, second, first);
        check(initial.stayedPublished(), "initial publications");
        publish(first, previous, previous);
        publish(second, Map.of("iron", 6L), Map.of("iron", 6L));
        var unchanged = observe(first, second, first);
        check(unchanged.followsUnchanged(initial), "unchanged duplicate mounts");
        check(!observe(second, first, first).followsUnchanged(initial), "remount order");
        check(!observe(first, second).followsUnchanged(initial), "unmount one duplicate");

        publish(first, previous, changed);
        check(first.latest().changes().equals(List.of(
                new CompositeStoragePublication.Change<>("iron", 18L, 20L),
                new CompositeStoragePublication.Change<>("copper", 0L, 3L),
                new CompositeStoragePublication.Change<>("gold", 7L, 0L))), "ordered complete changes");
        var applied = new LinkedHashMap<>(previous);
        for (var change : first.latest().changes()) {
            if (change.after() == 0L) {
                applied.remove(change.key());
            } else {
                applied.put(change.key(), change.after());
            }
        }
        check(applied.equals(changed), "delta equals full rebuild");
        check(!unchanged.stayedPublished(), "synchronous rebuild during a read");
        var updatedMounts = observe(first, second, first);
        check(!updatedMounts.followsUnchanged(unchanged), "changed mount");
        var network = quantities("iron", 42L, "gold", 14L);
        check(updatedMounts.collectChangesSince(unchanged, change -> {
            network.merge(change.key(), change.after() - change.before(), Long::sum);
            return true;
        }), "contiguous network changes");
        network.values().removeIf(amount -> amount == 0L);
        check(network.equals(Map.of("iron", 46L, "copper", 6L)), "network sum includes both copies of the mount");

        var beforeFailure = observe(first, second, first);
        var beforeFailureSingle = observe(first);
        check(first.beginUpdate(), "exception scenario enters update");
        check(first.latest() == null, "no partially updated publication");
        first.record("iron", 20L, 1L);
        first.finishUpdate(false);
        check(!beforeFailure.stayedPublished(), "failed rebuild invalidates previous proof");
        publish(first, changed, changed);
        check(!observe(first, second, first).followsUnchanged(beforeFailure), "failure gap");

        check(first.beginUpdate() && !first.beginUpdate(), "reentrant update");
        first.record("iron", 20L, 1L);
        first.finishUpdate(true);
        check(first.latest() == null, "reentrant build cannot prove complete changes");
        publish(first, changed, changed);
        check(first.latest().previousGeneration() < 0L, "reentry gap");

        var oneGeneration = observe(first);
        publish(first, changed, changed);
        publish(first, changed, changed);
        var gap = observe(first);
        check(!oneGeneration.stayedPublished(), "empty updates still make an in-progress read stale");
        check(gap.followsUnchanged(oneGeneration), "content stays unchanged across observation gaps");
        check(gap.collectChangesSince(oneGeneration, change -> {
            throw new AssertionError("empty polls supplied a change");
        }), "empty observation gap is bridgeable");
        check(!gap.collectChangesSince(beforeFailureSingle, change -> {
            throw new AssertionError("failure gap supplied a change");
        }), "empty observations cannot heal failure or reentry");

        var oneBefore = observe(first, second, first);
        publish(first, changed, changed);
        publish(first, changed, previous);
        var realChanges = first.latest().changes();
        publish(first, previous, previous);
        publish(first, previous, previous);
        var oneAfter = observe(first, second, first);
        var replayed = new ArrayList<CompositeStoragePublication.Change<String>>();
        check(oneAfter.collectChangesSince(oneBefore, replayed::add), "one real update across empty observations");
        var expected = new ArrayList<>(realChanges);
        expected.addAll(realChanges);
        check(replayed.equals(expected), "a repeated mount applies the original delta for each occurrence");

        publish(first, previous, changed);
        var secondRealChanges = first.latest().changes();
        publish(first, changed, changed);
        replayed.clear();
        expected = new ArrayList<>(realChanges);
        expected.addAll(secondRealChanges);
        expected.addAll(realChanges);
        expected.addAll(secondRealChanges);
        check(observe(first, second, first).collectChangesSince(oneBefore, replayed::add),
                "multiple actual updates can cross empty observations");
        check(replayed.equals(expected), "updates replay in chronological order within each repeated mount");

        checkBridgeValidationIsAtomic();
        checkRetainedHistoryBoundary();
        System.out.println("SB01 publication and mount comparison fixture passed");
    }

    private static void checkRetainedHistoryBoundary() {
        var source = new CompositeStoragePublication<String>();
        publish(source, Map.of(), Map.of("iron", 1L));
        var tooOld = observe(source);
        publish(source, Map.of("iron", 1L), Map.of("iron", 2L));
        var boundary = observe(source);
        var expected = new ArrayList<CompositeStoragePublication.Change<String>>();
        for (long before = 2; before < 258; before++) {
            publish(source, Map.of("iron", before), Map.of("iron", before + 1));
            expected.add(new CompositeStoragePublication.Change<>("iron", before, before + 1));
        }
        var current = observe(source);
        check(!current.collectChangesSince(tooOld, change -> {
            throw new AssertionError("evicted history supplied a partial delta");
        }), "readers before the eviction boundary use a full read");
        var actual = new ArrayList<CompositeStoragePublication.Change<String>>();
        check(current.collectChangesSince(boundary, actual::add) && actual.equals(expected),
                "the full retained history replays at the eviction boundary");
    }

    private static void checkBridgeValidationIsAtomic() {
        var first = new CompositeStoragePublication<String>();
        var second = new CompositeStoragePublication<String>();
        var lots = new LinkedHashMap<String, Long>();
        for (int i = 0; i < 257; i++) lots.put("key-" + i, 1L);
        publish(first, Map.of(), Map.of("iron", 1L));
        publish(second, Map.of(), Map.of());
        var baseline = observe(first, second);
        publish(first, Map.of("iron", 1L), Map.of("iron", 2L));
        publish(first, Map.of("iron", 2L), Map.of("iron", 2L));
        publish(second, Map.of(), lots);
        publish(second, lots, lots);
        check(!observe(first, second).collectChangesSince(baseline, change -> {
            throw new AssertionError("an earlier mount escaped before the full read set was proven");
        }), "large skipped change falls back before publishing partial work");
    }

    private static Map<String, Long> quantities(String first, long firstAmount, String second, long secondAmount) {
        var result = new LinkedHashMap<String, Long>();
        result.put(first, firstAmount);
        result.put(second, secondAmount);
        return result;
    }

    @SafeVarargs
    private static StorageBusReadSet<String> observe(CompositeStoragePublication<String>... sources) {
        var result = new StorageBusReadSet<String>();
        for (var source : sources) {
            check(result.add(source), "source origin must be available");
        }
        return result;
    }

    private static void publish(CompositeStoragePublication<String> source, Map<String, Long> before,
            Map<String, Long> after) {
        check(source.beginUpdate(), "update started");
        after.forEach((key, amount) -> source.record(key, before.getOrDefault(key, 0L), amount));
        before.forEach((key, amount) -> {
            if (!after.containsKey(key)) {
                source.record(key, amount, 0L);
            }
        });
        source.finishUpdate(true);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
