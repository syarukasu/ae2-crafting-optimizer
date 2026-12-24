package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.api.TaskProgressAccess;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.PushScope;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * The task map of a shown AE2 job ({@link ShownJob}): the v3 job's tasks as AE2 keeps its own, each pattern with the AE2
 * job's progress object, whose count is written from the v3 task when it is asked for. A task that is done is not in it,
 * as AE2 takes it out; within a push, the copies the provider already took are counted off ({@link PushScope}), as AE2
 * counts them off one by one. It costs nothing until another mod reads it.
 */
final class ShownTasks extends AbstractMap<IPatternDetails, Object> {
    private final UnifiedJob job;
    private final Object2ObjectLinkedOpenHashMap<IPatternDetails, Row> rows = new Object2ObjectLinkedOpenHashMap<>();

    /** A task and AE2's progress object of its pattern. */
    private record Row(TaskState task, TaskProgressAccess progress) {
    }

    /** The tasks of {@code job}, over the AE2 job's own map {@code own}; a pattern that map lacks is not shown. */
    ShownTasks(UnifiedJob job, Map<IPatternDetails, ?> own) {
        this.job = job;
        for (TaskState task : job.tasks()) {
            show(task, own);
        }
    }

    private void show(TaskState task, Map<IPatternDetails, ?> own) {
        IPatternDetails details = PatternIds.details(task.patternId());
        if (own.get(details) instanceof TaskProgressAccess progress) {
            rows.put(details, new Row(task, progress));
        }
    }

    private long left(Row row) {
        return AmountMath.clampToLong(row.task().remainingExecutions()) - PushScope.taken(job, row.task().patternId());
    }

    /** AE2's progress object of the row, its count written now; null once the task is done. */
    private Object shown(Row row) {
        long left = row == null ? 0L : left(row);
        if (left <= 0L) {
            return null;
        }
        row.progress().aco$value(left);
        return row.progress();
    }

    @Override
    public Object get(Object pattern) {
        return shown(rows.get(pattern));
    }

    @Override
    public boolean containsKey(Object pattern) {
        return get(pattern) != null;
    }

    @Override
    public Set<Map.Entry<IPatternDetails, Object>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public Iterator<Map.Entry<IPatternDetails, Object>> iterator() {
                return new Live();
            }

            @Override
            public int size() {
                int size = 0;
                for (Row row : rows.values()) {
                    size += left(row) > 0L ? 1 : 0;
                }
                return size;
            }
        };
    }

    /** The rows not done, each count written as it is reached. */
    private final class Live implements Iterator<Map.Entry<IPatternDetails, Object>> {
        private final Iterator<Map.Entry<IPatternDetails, Row>> all = rows.entrySet().iterator();
        private Map.Entry<IPatternDetails, Object> next = advance();

        private Map.Entry<IPatternDetails, Object> advance() {
            while (all.hasNext()) {
                Map.Entry<IPatternDetails, Row> entry = all.next();
                Object progress = shown(entry.getValue());
                if (progress != null) {
                    return new SimpleImmutableEntry<>(entry.getKey(), progress);
                }
            }
            return null;
        }

        @Override
        public boolean hasNext() {
            return next != null;
        }

        @Override
        public Map.Entry<IPatternDetails, Object> next() {
            if (next == null) {
                throw new NoSuchElementException();
            }
            Map.Entry<IPatternDetails, Object> found = next;
            next = advance();
            return found;
        }
    }
}
