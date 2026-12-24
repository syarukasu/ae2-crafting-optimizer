package com.syaru.ae2craftingoptimizer.runtime.bulk;

import com.syaru.ae2craftingoptimizer.runtime.BigWorld;
import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.UnifiedJobFixture;
import com.syaru.ae2craftingoptimizer.runtime.ledger.StoreOwners;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.api.FlatPatternHolder;
import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.FixtureTicks;
import com.syaru.ae2craftingoptimizer.unified.JobCodec;
import com.syaru.ae2craftingoptimizer.unified.JobCodecs;
import com.syaru.ae2craftingoptimizer.unified.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.ServerIds;
import com.syaru.ae2craftingoptimizer.unified.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.unified.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/**
 * 3.0.3: when the server stops (its jobs, CPUs, tickers and return store gone), the server-wide key ids
 * ({@code KeyIndex.GLOBAL}) and pattern ids ({@code PatternIds}) are released with the waits counted over them, so the
 * keys and patterns of a world left are not kept until the process ends. Nothing reads an old id afterwards: a job saved
 * before reads back by its keys' and patterns' tags onto fresh ids, and a world entered again hands out ids from 0, its
 * jobs running to the end as on a fresh server.
 */
public final class ServerIdsFixture {
    private ServerIdsFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        UnifiedJobFixture.World first = new UnifiedJobFixture.World();
        check(UnifiedSubmit.submit(first.grid, first.plan(first.top, 10), -1, 0).isAccepted(), "submitted");
        FixtureTicks.serverTick(1);
        Names names = new Names(first);
        CompoundTag saved = JobCodec.write(first.slot.job(), names);
        java.util.Set<String> budgets = budgets(first.slot.job());
        check(!budgets.isEmpty(), "the plan gave the job's slots their keys");
        int topId = KeyIndex.GLOBAL.lookup(first.top);
        first.tickUntilIdle(500);
        check(!first.slot.busy() && first.stock(first.top).intValue() == 10, "the first world's job ran to the end");
        check(KeyIndex.GLOBAL.size() > 0 && PatternIds.details(0) != null, "ids were handed out");
        stop();
        released(first, topId);
        savedJobReadsBack(saved, names, first, budgets);
        stop();
        secondWorldStartsAtZero(first);
        stop();
        flatFormBuiltAgain();
        System.out.println("Server ids fixture passed (key and pattern ids released when the server stops, a saved job "
                + "read back onto fresh ids with its slot budgets, a world entered again counts from 0 and runs its jobs, a pattern object's "
                + "flat form built again on the new ids)");
    }

    /** As {@code ServerStoppedEvent}: CPUs and tickers forgotten, the return store detached, then the ids released. */
    private static void stop() {
        UnifiedTicker.clear();
        ReturnStores.detach();
        StoreOwners.clear();
        ServerIds.release();
    }

    private static void released(UnifiedJobFixture.World first, int topId) {
        check(KeyIndex.GLOBAL.size() == 0 && KeyIndex.GLOBAL.lookup(first.top) == KeyIndex.ABSENT,
                "no key of the world left is kept");
        check(PatternIds.details(0) == null && PatternIds.flat(0) == null, "no pattern of the world left is kept");
        check(!WaitingBitMask.SHARED.isWaited(topId), "no wait is counted over an old id");
        check(AcoV5.keyOf(topId) == null, "an old target id names no key");
    }

    /**
     * A job saved before the stop reads back by its tags, its keys and patterns on ids from 0, each task with what its
     * slots may still take of each key ({@code SlotBudget}).
     */
    private static void savedJobReadsBack(CompoundTag saved, Names names, UnifiedJobFixture.World first,
            java.util.Set<String> budgets) {
        UnifiedJob back = JobCodec.read(saved, 3, null, names);
        check(budgets(back).equals(budgets), "the slot budgets read back: " + budgets(back) + " for " + budgets);
        check(KeyIndex.GLOBAL.keyOf(back.meta().targetKeyId()) == first.top, "the target reads back by its tag");
        check(back.meta().targetKeyId() < KeyIndex.GLOBAL.size(), "on a fresh id");
        for (TaskState task : back.tasks()) {
            IPatternDetails details = PatternIds.details(task.patternId());
            check(details != null && first.planner.patterns.values().stream().anyMatch(list -> list.contains(details)),
                    "a task's pattern reads back by its tag: " + details);
        }
        check(PatternIds.details(0) != null, "pattern ids start from 0 again");
    }

    /** Every task's slot budget left, by pattern, slot and key (named, not by id). */
    private static java.util.Set<String> budgets(UnifiedJob job) {
        java.util.Set<String> rows = new java.util.TreeSet<>();
        for (TaskState task : job.tasks()) {
            var left = task.budget() == null ? null : task.budget().remaining();
            for (int row = 0; left != null && row < left.size(); row++) {
                rows.add(PatternIds.details(task.patternId()) + " slot " + left.slot(row) + " "
                        + KeyIndex.GLOBAL.keyOf(left.key(row)) + "=" + left.amount(row));
            }
        }
        return rows;
    }

    /** A world entered again: every id it hands out is its own, from 0, and its job runs to the end. */
    private static void secondWorldStartsAtZero(UnifiedJobFixture.World first) {
        UnifiedJobFixture.World second = new UnifiedJobFixture.World();
        check(UnifiedSubmit.submit(second.grid, second.plan(second.top, 10), -1, 0).isAccepted(), "submitted again");
        check(KeyIndex.GLOBAL.size() > 0 && PatternIds.details(0) != null, "ids handed out from 0");
        for (int id = 0; id < KeyIndex.GLOBAL.size(); id++) {
            AEKey key = KeyIndex.GLOBAL.keyOf(id);
            check(!key.toString().endsWith("#" + first.number), "id " + id + " is the new world's: " + key);
        }
        second.tickUntilIdle(500);
        check(!second.slot.busy() && second.runtime.jobs().size() == 0, "the job ends and the CPU is free");
        check(second.stock(second.top).intValue() == 10 && second.pushes == 30, "10 top in 30 pushes, as on a fresh server");
        check(!WaitingBitMask.SHARED.isWaited(KeyIndex.GLOBAL.lookup(second.top)), "no wait left");
    }

    /**
     * A processing pattern object AE2 reuses across the stop keeps its flat form ({@code ProcessingPatternFlatMixin});
     * the form holds key ids, so a form of an earlier key index generation is built again on the new ids, and kept
     * while the generation holds. (Fixtures apply no mixins: the pattern here carries the holder the mixin adds to
     * {@code AEProcessingPattern}, and goes through the same cache {@code FlatPatterns.of} uses.)
     */
    private static void flatFormBuiltAgain() {
        AEKey ingot = new BigWorld.Key("flat-ingot", BigWorld.ITEMS, null, 0, 0);
        AEKey plate = new BigWorld.Key("flat-plate", BigWorld.ITEMS, null, 0, 0);
        HeldPattern pattern = new HeldPattern(new BigWorld.Pattern("plate", new GenericStack[] {new GenericStack(plate, 1)},
                new BigWorld.Input[] {new BigWorld.Input(new GenericStack[] {new GenericStack(ingot, 1)}, 2, null, false)}));
        KeyIndex.GLOBAL.idOf(new BigWorld.Key("flat-first", BigWorld.ITEMS, null, 0, 0));
        FlatPattern before = FlatPatterns.cached(pattern, pattern);
        check(before != null && before.inputKeyId(0) == KeyIndex.GLOBAL.lookup(ingot)
                && before.primaryOutputKeyId() == KeyIndex.GLOBAL.lookup(plate), "the form is built on this server's ids");
        check(FlatPatterns.cached(pattern, pattern) == before, "and kept while the generation holds");
        int oldIngot = before.inputKeyId(0);
        stop();
        KeyIndex.GLOBAL.idOf(new BigWorld.Key("flat-other", BigWorld.ITEMS, null, 0, 0));
        KeyIndex.GLOBAL.idOf(new BigWorld.Key("flat-another", BigWorld.ITEMS, null, 0, 0));
        FlatPattern after = FlatPatterns.cached(pattern, pattern);
        check(after != before && pattern.generation == KeyIndex.GLOBAL.generation(), "built again after the release");
        check(after.inputKeyId(0) == KeyIndex.GLOBAL.lookup(ingot) && after.inputKeyId(0) != oldIngot
                && KeyIndex.GLOBAL.keyOf(after.inputKeyId(0)) == ingot, "on the new ids: " + after.inputKeyId(0));
        check(KeyIndex.GLOBAL.keyOf(after.primaryOutputKeyId()) == plate, "its output too");
        check(after.inputPerExec(0) == 2, "the same form otherwise");
        stop();
    }

    /** A pattern carrying the flat form cache {@code ProcessingPatternFlatMixin} adds to AE2's processing pattern. */
    private static final class HeldPattern implements IPatternDetails, FlatPatternHolder {
        private final IPatternDetails pattern;
        private FlatPattern flat;
        private int generation;

        HeldPattern(IPatternDetails pattern) {
            this.pattern = pattern;
        }

        @Override
        public AEItemKey getDefinition() {
            return pattern.getDefinition();
        }

        @Override
        public IInput[] getInputs() {
            return pattern.getInputs();
        }

        @Override
        public GenericStack[] getOutputs() {
            return pattern.getOutputs();
        }

        @Override
        public FlatPattern aco$flat() {
            return flat;
        }

        @Override
        public int aco$flatGeneration() {
            return generation;
        }

        @Override
        public void aco$flat(FlatPattern form, int formGeneration) {
            flat = form;
            generation = formGeneration;
        }
    }

    /** A save's names for the first world's keys and patterns, read back without the ids. */
    private record Names(UnifiedJobFixture.World world) implements JobCodecs {
        @Override
        public CompoundTag keyTag(AEKey key) {
            CompoundTag tag = new CompoundTag();
            tag.putString("n", key.toString());
            return tag;
        }

        @Override
        public AEKey key(CompoundTag tag) {
            for (AEKey key : List.of(world.top, world.mid, world.leaf, world.bucket, world.subA, world.subB)) {
                if (key.toString().equals(tag.getString("n"))) {
                    return key;
                }
            }
            return null;
        }

        @Override
        public CompoundTag patternTag(IPatternDetails details) {
            CompoundTag tag = new CompoundTag();
            tag.putString("n", details.toString());
            return tag;
        }

        @Override
        public IPatternDetails pattern(CompoundTag tag, Level level) {
            for (List<IPatternDetails> list : world.planner.patterns.values()) {
                for (IPatternDetails details : list) {
                    if (details.toString().equals(tag.getString("n"))) {
                        return details;
                    }
                }
            }
            return null;
        }
    }
}
