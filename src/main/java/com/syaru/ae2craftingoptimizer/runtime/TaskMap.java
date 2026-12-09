package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * An AE2 job's task map, wrapped in place: every call goes to the job's own map, so its order and
 * contents stay AE2's. Only the first {@code entrySet()} of an armed {@code executeCrafting} pass (the
 * task loop's) is filtered: tasks that cannot push in this tick are left out of the loop before AE2
 * extracts their inputs, asks for their providers or reinjects (see {@link LoopGuard#skips}).
 */
public final class TaskMap implements Map<IPatternDetails, Object> {
    private final Map<IPatternDetails, Object> inner;
    private LoopGuard armed;

    /** AE2's task maps hold their own task class as values; this map hands them out as they are. */
    TaskMap(Map<IPatternDetails, ?> inner) {
        this.inner = cast(inner);
    }

    private static Map<IPatternDetails, Object> cast(Map<IPatternDetails, ?> map) {
        return (Map<IPatternDetails, Object>) map;
    }

    /** The job's own map, wrapped once. */
    static TaskMap of(Map<IPatternDetails, ?> tasks) {
        return tasks instanceof TaskMap wrapped ? wrapped : new TaskMap(tasks);
    }

    /** The next {@code entrySet()} is the task loop of {@code gate}'s pass; null disarms. */
    void arm(LoopGuard gate) {
        armed = gate;
    }

    @Override
    public Set<Entry<IPatternDetails, Object>> entrySet() {
        LoopGuard gate = armed;
        if (gate == null) {
            return inner.entrySet();
        }
        armed = null;
        return new Loop(gate, new ObjectArrayList<>(inner.entrySet()));
    }

    @Override
    public int size() {
        return inner.size();
    }

    @Override
    public boolean isEmpty() {
        return inner.isEmpty();
    }

    @Override
    public boolean containsKey(Object key) {
        return inner.containsKey(key);
    }

    @Override
    public boolean containsValue(Object value) {
        return inner.containsValue(value);
    }

    @Override
    public Object get(Object key) {
        return inner.get(key);
    }

    @Override
    public Object put(IPatternDetails key, Object value) {
        return inner.put(key, value);
    }

    @Override
    public Object remove(Object key) {
        return inner.remove(key);
    }

    @Override
    public void putAll(Map<? extends IPatternDetails, ?> map) {
        inner.putAll(map);
    }

    @Override
    public void clear() {
        inner.clear();
    }

    @Override
    public Set<IPatternDetails> keySet() {
        return inner.keySet();
    }

    @Override
    public Collection<Object> values() {
        return inner.values();
    }

    @Override
    public boolean equals(Object other) {
        return inner.equals(other);
    }

    @Override
    public int hashCode() {
        return inner.hashCode();
    }

    @Override
    public String toString() {
        return inner.toString();
    }

    /**
     * The loop's tasks, taken when the loop starts. A task is left out when the loop reaches it, so a
     * pass AE2 ends early ({@code maxPatterns} pushed) leaves the tasks behind it untouched, as AE2 does;
     * a removal removes from the job's map.
     */
    private final class Loop extends AbstractSet<Entry<IPatternDetails, Object>> {
        private final LoopGuard gate;
        private final ObjectArrayList<Entry<IPatternDetails, Object>> tasks;

        Loop(LoopGuard gate, ObjectArrayList<Entry<IPatternDetails, Object>> tasks) {
            this.gate = gate;
            this.tasks = tasks;
        }

        @Override
        public Iterator<Entry<IPatternDetails, Object>> iterator() {
            return new Iterator<>() {
                private int next;
                private Entry<IPatternDetails, Object> last;

                @Override
                public boolean hasNext() {
                    while (next < tasks.size() && gate.skips(tasks.get(next).getKey(), tasks.get(next).getValue())) {
                        next++;
                    }
                    return next < tasks.size();
                }

                @Override
                public Entry<IPatternDetails, Object> next() {
                    if (!hasNext()) {
                        throw new NoSuchElementException();
                    }
                    last = tasks.get(next++);
                    gate.looping(last.getKey());
                    return last;
                }

                @Override
                public void remove() {
                    if (last == null) {
                        throw new IllegalStateException();
                    }
                    inner.remove(last.getKey());
                    last = null;
                }
            };
        }

        @Override
        public int size() {
            return tasks.size();
        }
    }
}
