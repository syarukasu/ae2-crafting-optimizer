package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.storage.MEStorage;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Identity and priority order of one native NetworkStorage listing. */
public final class OrderedMountLayout<N> {
    public interface Owner {
        OrderedMountLayout<MEStorage> aco$orderedMountLayout(NavigableMap<Integer, List<MEStorage>> priorities);
    }
    private record Group<N>(int priority, List<N> list, Object[] mounts) {}

    private final NavigableMap<Integer, List<N>> source;
    private final List<Group<N>> groups;

    private OrderedMountLayout(NavigableMap<Integer, List<N>> source, List<Group<N>> groups) {
        this.source = source;
        this.groups = groups;
    }

    public static <N> OrderedMountLayout<N> capture(NavigableMap<Integer, List<N>> source) {
        if (source == null || source.getClass() != TreeMap.class) return null;
        List<Group<N>> groups = new ArrayList<>(source.size());
        for (var entry : source.entrySet()) {
            var mounts = entry.getValue();
            if (mounts == null || mounts.getClass() != ArrayList.class) return null;
            groups.add(new Group<>(entry.getKey(), mounts, mounts.toArray()));
        }
        return new OrderedMountLayout<>(source, groups);
    }

    public boolean matches(NavigableMap<Integer, List<N>> current) {
        if (current != source || current.size() != groups.size()) return false;
        int index = 0;
        for (var entry : current.entrySet()) {
            var expected = groups.get(index++);
            var list = entry.getValue();
            if (entry.getKey() != expected.priority() || list != expected.list()
                    || list.size() != expected.mounts().length) return false;
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) != expected.mounts()[i]) return false;
            }
        }
        return true;
    }
}
