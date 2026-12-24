package com.syaru.ae2craftingoptimizer.runtime.bulk;

import com.syaru.ae2craftingoptimizer.runtime.BulkWorld;
import com.syaru.ae2craftingoptimizer.runtime.CpuWorld;
import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.unified.exec.FastLaneProbe;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.Direction;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

/**
 * 3.0.1, 7.2b: a target that throws in the middle of a push whose inputs the executor took out before, as
 * AE2 takes a copy's inputs out before {@code pushPattern}. A direct sink and a bulk insert name the key in
 * flight; the keys handed over before it and the key in flight stay out, as AE2 puts nothing back when
 * it throws; keys never reached come back; the job gives up its fast lane; nothing is awaited.
 */
public final class FailClosedFixture {
    private static final AEKeyType ITEMS = FixtureSupport.type("fc_items", 1);
    private static final AEKeyType FLUIDS = FixtureSupport.type("fc_fluids", 1000);
    private static final AEKeyType GASES = FixtureSupport.type("fc_gases", 1000);
    private static final AEKey X = new FixtureSupport.Key("fc_x", ITEMS);
    private static final AEKey F = new FixtureSupport.Key("fc_f", FLUIDS);
    private static final AEKey G = new FixtureSupport.Key("fc_g", GASES);
    private static final AEKey Z = new FixtureSupport.Key("fc_z", ITEMS);
    private static final long COPIES = 4L;

    private FailClosedFixture() {
    }

    public static void main(String[] args) {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true: the fixture reads the diagnostic counters");
        directSinkBooksWhatWent();
        bulkInsertNamesTheKeyInFlight();
        completedChunkSurvivesFailure();
        singleFaceRechecksAndReserves();
        provisionalInputsRollback();
        System.out.println("Fail-closed fixture passed (a throwing target: keys handed over and the key in "
                + "flight stay out, keys never reached come back, the fast lane is given up)");
    }

    private static void directSinkBooksWhatWent() {
        CpuWorld world = new CpuWorld();
        CpuWorld.Provider provider = world.provider(1);
        IPatternDetails details = world.pattern(new GenericStack[] {new GenericStack(Z, 1)},
                new CpuWorld.Input(new GenericStack(X, 1), 3, null), new CpuWorld.Input(new GenericStack(F, 1), 2, null),
                new CpuWorld.Input(new GenericStack(G, 1), 1, null));
        FlatPattern flat = FlatPatterns.build(details);
        Throwing target = new Throwing(F);
        AdapterSink sink = new AdapterSink(provider, target, provider.side, 7);
        UnifiedJob job = job(details);
        BigCountTable held = job.cpuInventory();
        FastLaneProbe lane = FastLaneProbe.of(job);
        long stranded = Diag.get(Diag.Counter.BATCH_STRANDED);
        check(threw(() -> lane.insert(sink, flat, COPIES)), "the target's exception goes on");
        int inFlight = index(flat, F);
        check(sink.keysReached() == inFlight + 1, "the sink names the key in flight");
        for (int i = 0; i < flat.inputCount(); i++) {
            long left = held.getLongClamped(flat.inputKeyId(i));
            check(left == (i <= inFlight ? 0L : COPIES * flat.inputPerExec(i)),
                    "keys handed over and the key in flight stay out, keys never reached come back: " + i);
        }
        check(lane.demoted() && Diag.get(Diag.Counter.BATCH_STRANDED) == stranded + 1,
                "the job gives up its fast lane and the stranded inputs are counted");
        check(job.waitingFor().getLongClamped(KeyIndex.GLOBAL.idOf(Z)) == 0L, "no output is awaited");
    }

    private static void bulkInsertNamesTheKeyInFlight() {
        CopyInputs inputs = new CopyInputs();
        inputs.add(X, 3);
        inputs.add(F, 2);
        inputs.add(G, 1);
        Throwing target = new Throwing(F);
        ProviderBulk bulk = new ProviderBulk(inputs);
        Port port = new Port(target);
        check(threw(() -> bulk.push(port, COPIES, 1L)), "the target's exception goes on");
        check(bulk.pushed() == 0L && bulk.strandedCopies() == 1L && bulk.strandedKeys() == 2,
                "no copy counts as pushed; the copy in flight (keys of three types: the first copy goes alone) and the "
                        + "keys begun are known");
        check(target.inserted == 3, "the key before the one in flight went whole");
        check(bulk.push(new Port(new Throwing(null)), COPIES, 2L) == COPIES && bulk.strandedCopies() == 0L,
                "a push that returns strands nothing");
    }

    /** A second insert on the same side fails after the first chunk has already landed. */
    private static void completedChunkSurvivesFailure() {
        CopyInputs inputs = new CopyInputs();
        inputs.add(X, 1);
        inputs.add(F, 1);
        inputs.add(G, 1);
        Throwing target = new Throwing(F);
        target.chunked = true;
        ProviderBulk bulk = new ProviderBulk(inputs);
        Port port = new Port(target);
        check(threw(() -> bulk.push(port, COPIES, 1L)), "the second chunk failed");
        check(target.inserted == 2L, "the second chunk began after one completed");
        check(bulk.pushed() == 1L, "already delivered chunk must not be refunded");
        check(bulk.strandedCopies() == 1L && bulk.strandedKeys() == 2, "only the in-flight chunk is stranded");
        // AE2's push per copy: the first copy leaves the index at 1; the call that threw had reduced it modulo the one
        // face (to 0) before its insert threw, so the provider is left at 0, its send side the completed chunk's.
        check(port.side == Direction.NORTH && port.ended == 0,
                "the completed chunk is booked on its side, the index as AE2's call that threw leaves it");
    }

    private static void singleFaceRechecksAndReserves() {
        CopyInputs inputs = new CopyInputs();
        inputs.add(X, 3L);
        BulkWorld.Target target = new BulkWorld.Target(false);
        BulkWorld.Port port = new BulkWorld.Port().add(target);
        long[] debits = {0L, 0L};
        ProviderBulk bulk = new ProviderBulk(inputs, copies -> {
            debits[1] = copies;
            return ++debits[0] > 1L;
        });
        check(bulk.push(port, 4L, 1L) == 0L && debits[0] == 0L, "a full face needs no debit");
        target.room(X, 12L);
        check(bulk.push(port, 4L, 1L) == 0L && debits[0] == 1L && debits[1] == 4L, "recheck in the same tick, reserve the requested copies once");
        check(target.modulates == 0L && port.bulkPushes == 0 && port.held(X) == 0L, "a failed debit leaves the provider alone");
        target.room(X, 2L);
        check(bulk.push(port, 4L, 1L) == 1L && debits[0] == 2L && debits[1] == 1L, "a partial copy debits one copy only");
        // One partial insertion, then AE2's sendStacksOut offers the queued remainder to the full target once more.
        check(target.modulates == 2L && target.held.getLong(X) == 2L && port.sendList.getLong(X) == 1L,
                "one partial insertion queues its exact remainder");
        check(port.sendDirection == port.cache.side(0) && port.bulkPushes == 1, "the queue is on its own side");
        check(bulk.push(port, 4L, 1L) == 0L && debits[0] == 2L, "a busy provider needs no debit");
    }

    private static void provisionalInputsRollback() {
        BigCountTable held = new BigCountTable();
        BigInteger huge = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE);
        held.addBig(3, huge);
        held.drainRaised(id -> { });
        held.drainDirty(id -> { });
        long before = held.version();
        held.adjustReservation(3, -1L);
        check(!held.isOverflow(3) && held.getLongClamped(3) == Long.MAX_VALUE, "the provider sees the debit");
        held.adjustReservation(3, 1L);
        check(held.version() == before && held.getBig(3).equals(huge), "the undone debit is invisible");
        check(held.drainRaised(id -> { }) == 0 && held.drainDirty(id -> { }) == 0, "no false wake or dirty key");
        held.adjustReservation(3, -1L);
        held.addLong(3, 4L);
        held.adjustReservation(3, 1L);
        check(held.getBig(3).equals(huge.add(BigInteger.valueOf(4L))) && held.drainRaised(id -> { }) == 1,
                "an actual nested delivery survives the refund");
        held.restoreBig(3, huge);
        check(held.drainRaised(id -> { }) == 0, "even a fast rollback over a long is not a supply");
    }

    private static UnifiedJob job(IPatternDetails details) {
        int patternId = PatternIds.id(details);
        int out = KeyIndex.GLOBAL.idOf(Z);
        return new UnifiedJob(UUID.randomUUID(), 1, new UnifiedPlanBuilder(out, BigInteger.valueOf(COPIES))
                .addTask(patternId, BigInteger.valueOf(COPIES)).build(BigInteger.ONE, false), 0L);
    }

    private static int index(FlatPattern flat, AEKey key) {
        for (int i = 0; i < flat.inputCount(); i++) {
            if (flat.inputKey(i).equals(key)) {
                return i;
            }
        }
        throw new AssertionError("key not in the pattern: " + key);
    }

    private static boolean threw(Runnable push) {
        try {
            push.run();
        } catch (IllegalStateException expected) {
            return "target failed".equals(expected.getMessage());
        }
        return false;
    }

    /** A target that takes everything and throws on the first real insert of {@code failing}. */
    private static final class Throwing implements PatternProviderTarget {
        private final AEKey failing;
        private long inserted;
        private boolean chunked;

        Throwing(AEKey failing) {
            this.failing = failing;
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            if (chunked && mode == Actionable.SIMULATE) {
                return 1L;
            }
            if (mode == Actionable.MODULATE && what.equals(failing) && (!chunked || inserted > 1L)) {
                throw new IllegalStateException("target failed");
            }
            if (mode == Actionable.MODULATE && what.equals(X)) {
                inserted += amount;
            }
            return amount;
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> inputs) {
            return false;
        }
    }

    /** A pattern provider with one target, ready for a bulk push. */
    private static final class Port implements BulkPort {
        private final BulkTargets targets = new BulkTargets();
        private int ended;
        private Direction side;

        Port(PatternProviderTarget target) {
            targets.begin(0L);
            targets.add(Direction.NORTH, target);
        }

        @Override
        public boolean aco$bulkReady(IPatternDetails details, long tick) {
            return true;
        }

        @Override
        public BulkTargets aco$bulkTargets(long tick) {
            return targets;
        }

        @Override
        public int aco$bulkRotation() {
            return 0;
        }

        @Override
        public boolean aco$bulkBusy() {
            return false;
        }

        @Override
        public void aco$bulkQueue(AEKey what, long amount, Direction side) {
            throw new AssertionError("nothing is queued: the target takes everything");
        }

        @Override
        public void aco$bulkPushed(appeng.api.crafting.IPatternDetails details, Direction side, int advance) {
            this.ended += advance;
            this.side = side;
        }

        @Override
        public void aco$bulkRotated(int advance) {
            this.ended += advance;
        }
    }
}
