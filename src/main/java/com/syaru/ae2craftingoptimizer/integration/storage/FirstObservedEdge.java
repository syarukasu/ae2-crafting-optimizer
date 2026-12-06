package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class FirstObservedEdge {
    private static final int LIMIT = 48; // Caps inspected nodes and, separately, groups (including empty ones).

    private record Visit<N>(Integer key, List<N> group, int index, N node) {}

    private FirstObservedEdge() {}

    /** Server-thread confined. Predicates must be pure. Returns null if no proof can be made. */
    public static <N> BooleanSupplier capture(Supplier<NavigableMap<Integer, List<N>>> source, N candidate,
            List<N> expectedGroup, int expectedIndex, Predicate<? super N> precedingIsPureEmpty, Predicate<? super N> candidateStillEmpty) {
        try {
            NavigableMap<Integer, List<N>> map = source.get();
            List<Visit<N>> proof = walk(map, candidate);
            if (proof == null) return null;
            var last = proof.get(proof.size() - 1);
            if (last.group() != expectedGroup || last.index() != expectedIndex) return null;
            BooleanSupplier check = () -> {
                try {
                    if (source.get() != map || !matchesPrefix(map, proof)) return false;
                    // Candidate first, so that every predecessor is judged after its check has run.
                    if (!candidateStillEmpty.test(candidate)) return false;
                    for (int i = 0; i < proof.size() - 1; i++) {
                        Visit<N> visit = proof.get(i);
                        if (visit.index() >= 0 && !precedingIsPureEmpty.test(visit.node())) return false;
                    }
                    // Reject structural changes made while the predicates were running.
                    return source.get() == map && matchesPrefix(map, proof);
                } catch (RuntimeException failure) {
                    return false;
                }
            };
            return check.getAsBoolean() ? check : null;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    /** Records each group header and child, ending at the first occurrence of the candidate. */
    private static <N> List<Visit<N>> walk(NavigableMap<Integer, List<N>> map, N candidate) {
        if (candidate == null || map == null || map.getClass() != TreeMap.class) return null;
        List<Visit<N>> trace = new ArrayList<>();
        int groups = 0, nodes = 0;
        for (Map.Entry<Integer, List<N>> entry : map.entrySet()) {
            List<N> group = entry.getValue();
            if (++groups > LIMIT || group == null || group.getClass() != ArrayList.class) return null;
            trace.add(new Visit<>(entry.getKey(), group, -1, null));
            for (int i = 0; i < group.size(); i++) {
                if (++nodes > LIMIT) return null;
                N node = group.get(i);
                trace.add(new Visit<>(entry.getKey(), group, i, node));
                if (node == candidate) return trace;
            }
        }
        return null;
    }

    /** Check the live prefix on each use without building a second snapshot of all its mounts. */
    private static <N> boolean matchesPrefix(NavigableMap<Integer, List<N>> map, List<Visit<N>> proof) {
        int cursor = 0;
        for (var entry : map.entrySet()) {
            Visit<N> header = proof.get(cursor++);
            List<N> group = entry.getValue();
            if (header.index() != -1 || header.group() != group || !Objects.equals(header.key(), entry.getKey())) return false;
            for (int i = 0; i < group.size(); i++) {
                Visit<N> visit = proof.get(cursor++);
                if (visit.group() != group || visit.index() != i || visit.node() != group.get(i)) return false;
                if (cursor == proof.size()) return true;
            }
        }
        return false;
    }
}
