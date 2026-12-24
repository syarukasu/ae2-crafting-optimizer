package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.exec.JobInventory;
import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.SlowLaneProbe;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The slow lane's inputs. The job inventory's fuzzy lookup reads one primary key's bucket of held keys,
 * in the order they came, kept exact by the table's zero/positive transitions and clear, never by a walk
 * over the table, however many of its slots are empty. One push's inputs are searched for and extracted
 * once: the readiness check takes them, a refusing provider leaves them for the next, and the push sends
 * them as taken; substitutes and fuzzy variants are chosen as AE2 would, container items (tools,
 * buckets) are awaited back, and what no provider took returns to the inventory unchanged.
 */
public final class SlowLaneInputsFixture {
    private static final int EMPTY_SLOTS = 1 << 22;
    private static final int LOOKUPS = 20_000;

    private SlowLaneInputsFixture() {
    }

    public static void main(String[] args) {
        indexReadsOneBucket();
        reservationReusesOnlyEmptyBuckets();
        repeatedPromotions();
        substitutesAndToolsTakenOnPush();
        System.out.println("Slow lane inputs fixture passed (primary-key index without table walks, "
                + "substitutes and variants as AE2, tools awaited back, only taken copies leave the inventory)");
    }

    private static void reservationReusesOnlyEmptyBuckets() {
        Object primary = new Object();
        AEKey a = key("reserved", primary);
        AEKey b = key("nested", primary);
        AEKey other = key("other", null);
        BigCountTable table = new BigCountTable();
        JobInventory inventory = new JobInventory(table);
        table.addLong(id(a), 1);
        table.adjustReservation(id(a), -1);
        check(fuzzy(inventory, a).isEmpty(), "a provisional debit is visible");
        table.addLong(id(other), 1);
        check(fuzzy(inventory, a).isEmpty() && fuzzy(inventory, other).equals(List.of(other)),
                "a reused bucket cannot cross primary keys");
        table.addLong(id(b), 2);
        table.adjustReservation(id(a), 1);
        check(fuzzy(inventory, a).equals(List.of(b, a)), "reentrant supply precedes the returned key");
        table.clearAll();
        check(SlowLaneProbe.heldPrimaryKeys(inventory) == 0, "no retained keys after clear");
    }

    private static void repeatedPromotions() {
        Object family = new Object();
        AEKey a = key("singleA", family);
        AEKey b = key("singleB", family);
        BigCountTable table = new BigCountTable();
        JobInventory inventory = new JobInventory(table);
        table.setExact(id(a), BigInteger.TEN.pow(1024));
        for (int i = 0; i < 500; i++) {
            table.addLong(id(b), 1L);
            check(fuzzy(inventory, b).equals(List.of(a, b)), "original variant stays first");
            table.setExact(id(a), BigInteger.ZERO);
            check(fuzzy(inventory, a).equals(List.of(b)), "surviving key is canonical");
            table.setExact(id(a), BigInteger.TEN.pow(1024));
            check(fuzzy(inventory, a).equals(List.of(b, a)), "reinserted variant goes last");
            table.subtractUpToLong(id(b), 1L);
            check(fuzzy(inventory, b).equals(List.of(a)), "single candidate after churn");
        }
    }

    private static AEKey key(String name, Object family) {
        return new BigWorld.Key(name, BigWorld.ITEMS, family, 0, 0);
    }

    private static int id(AEKey key) {
        return KeyIndex.GLOBAL.idOf(key);
    }

    private static List<AEKey> fuzzy(JobInventory inventory, AEKey input) {
        List<AEKey> found = new ArrayList<>();
        inventory.findFuzzyTemplates(input).forEach(found::add);
        return found;
    }

    private static void indexReadsOneBucket() {
        Object family = new Object();
        AEKey[] f = new AEKey[5];
        for (int i = 0; i < f.length; i++) {
            f[i] = key("f" + i, family);
            id(f[i]);
        }
        BigCountTable table = new BigCountTable(EMPTY_SLOTS);
        table.addLong(id(f[2]), 1);
        JobInventory inventory = new JobInventory(table);
        check(fuzzy(inventory, f[0]).equals(List.of(f[2])), "keys held before the inventory are indexed");
        inventory.insert(f[3], 2, Actionable.MODULATE);
        inventory.insert(f[0], 1, Actionable.MODULATE);
        inventory.insert(f[4], 5, Actionable.SIMULATE);
        inventory.insert(f[4], 5, Actionable.MODULATE);
        check(fuzzy(inventory, f[1]).equals(List.of(f[2], f[3], f[0], f[4])),
                "a lookup gives the held keys of the primary key in the order they came, not by id: "
                        + fuzzy(inventory, f[1]));
        check(inventory.extract(f[0], 1, Actionable.SIMULATE) == 1 && fuzzy(inventory, f[1]).contains(f[0]),
                "a simulated extraction changes nothing");
        inventory.extract(f[0], 1, Actionable.MODULATE);
        table.subtractUpToLong(id(f[2]), 1);
        check(fuzzy(inventory, f[1]).equals(List.of(f[3], f[4])), "a key whose count turns zero leaves");
        inventory.insert(f[0], 3, Actionable.MODULATE);
        table.setExact(id(f[2]), BigInteger.TEN.pow(1000));
        check(fuzzy(inventory, f[1]).equals(List.of(f[3], f[4], f[0], f[2])),
                "a key back above zero joins at the end, also when others change the table (10^1000)");
        for (int i = 0; i < 2_000; i++) {
            AEKey churn = key("churn" + i, null);
            inventory.insert(churn, 1, Actionable.MODULATE);
            inventory.extract(churn, 1, Actionable.MODULATE);
            table.addLong(id(key("held" + i, null)), 1);
        }
        check(SlowLaneProbe.heldPrimaryKeys(inventory) == 1 + 2_000, "only primary keys with held keys are kept: "
                + SlowLaneProbe.heldPrimaryKeys(inventory));
        timeLookups(table, inventory, f[1]);
        table.clearAll();
        check(fuzzy(inventory, f[1]).isEmpty() && SlowLaneProbe.heldPrimaryKeys(inventory) == 0,
                "clearing the table empties the index");
        inventory.insert(f[1], 1, Actionable.MODULATE);
        check(fuzzy(inventory, f[3]).equals(List.of(f[1])), "the index fills again after a clear");
    }

    /** A walk over the table's slots for every lookup would take thousands of times longer. */
    private static void timeLookups(BigCountTable table, JobInventory inventory, AEKey input) {
        long walkStart = System.nanoTime();
        int[] nonZero = new int[1];
        table.forEachNonZero(slot -> nonZero[0]++);
        long walkNanos = System.nanoTime() - walkStart;
        long start = System.nanoTime();
        int found = 0;
        for (int i = 0; i < LOOKUPS; i++) {
            for (AEKey ignored : inventory.findFuzzyTemplates(input)) {
                found++;
            }
        }
        long millis = (System.nanoTime() - start) / 1_000_000L;
        check(found == LOOKUPS * 4, "every lookup finds the bucket's 4 keys");
        check(millis < 1_000, LOOKUPS + " lookups over " + table.capacity() + " slots take " + millis + " ms");
        System.out.println("  index: " + LOOKUPS + " lookups over " + table.capacity() + " slots (" + nonZero[0]
                + " held) in " + millis + " ms; one walk of the table takes " + walkNanos / 1_000L + " us");
    }

    private static void substitutesAndToolsTakenOnPush() {
        Object metal = new Object();
        AEKey plate = key("plate", metal);
        AEKey plateVariant = key("plate_variant", metal);
        AEKey sub1 = key("sub1", null);
        AEKey sub2 = key("sub2", null);
        AEKey hammer = key("hammer", null);
        AEKey gear = key("gear", null);
        IPatternDetails details = new BigWorld.Pattern("gear", new GenericStack[] {new GenericStack(gear, 1)},
                new BigWorld.Input[] {
                    new BigWorld.Input(new GenericStack[] {new GenericStack(plate, 1)}, 2, hammer, true),
                    new BigWorld.Input(new GenericStack[] {new GenericStack(sub1, 1), new GenericStack(sub2, 1)},
                            1, null, false)});
        int patternId = PatternIds.id(details);
        FlatPattern flat = PatternIds.flat(patternId);
        UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 3, new UnifiedPlanBuilder(id(gear), BigInteger.TWO)
                .addTask(patternId, BigInteger.TWO).build(BigInteger.ONE, false), 0L);
        BigCountTable held = job.cpuInventory();
        held.addLong(id(plateVariant), 10);
        held.addLong(id(sub2), 5);
        List<KeyCounter[]> offered = new ArrayList<>();
        boolean[] accept = {false};
        ICraftingProvider refusing = provider(offered, new boolean[] {false});
        ICraftingProvider accepting = provider(offered, accept);
        JobSink sink = SlowLaneProbe.sink(job, grid(), List.of(refusing, accepting), new WaitingBitMask());
        held.drainRaised(key -> { });
        long version = held.version();
        check(sink.slowInputsReady(flat) && held.version() == version,
                "a variant of the plate and the second substitute are there; nothing is taken to know it");
        List<ProviderBinding> bindings = sink.providersFor(patternId);
        check(bindings.size() == 2, "two providers");
        check(!sink.pushSlowSingle(bindings.get(0), flat) && held.version() == version,
                "a refusing provider changes nothing: nothing was taken, nothing is put back");
        accept[0] = true;
        check(sink.pushSlowSingle(bindings.get(1), flat), "the next provider takes the copy");
        check(held.getLongClamped(id(plateVariant)) == 8 && held.getLongClamped(id(sub2)) == 4,
                "only the copy a provider took left the inventory, once");
        check(held.drainRaised(key -> { }) == 0, "no rollback looked like a supply: no waiting task is woken");
        check(offered.size() == 2 && offered.get(0) != offered.get(1),
                "each provider got fresh per-slot inputs (a provider may keep them)");
        KeyCounter[] inputs = offered.get(1);
        check(inputs[0].get(plateVariant) == 2 && inputs[0].get(plate) == 0 && inputs[1].get(sub2) == 1
                && inputs[1].get(sub1) == 0, "the variant and the substitute were chosen as AE2 would");
        check(offered.get(0)[0].get(plateVariant) == 2 && offered.get(0)[1].get(sub2) == 1,
                "the refusing provider was offered the same choice");
        BigCountTable waiting = job.waitingFor();
        check(waiting.getLongClamped(id(hammer)) == 2 && waiting.getLongClamped(id(gear)) == 1,
                "the tool comes back: the hammer (one per plate) and the output are awaited");
        sink.releaseSlowInputs();
        check(held.getLongClamped(id(plateVariant)) == 8, "ending the step puts nothing back: nothing is held");
        check(sink.slowInputsReady(flat) && held.getLongClamped(id(plateVariant)) == 8, "a second copy is covered");
        sink.releaseSlowInputs();
        held.subtractUpToLong(id(sub2), 4);
        check(!sink.slowInputsReady(flat) && held.getLongClamped(id(plateVariant)) == 8,
                "with no substitute held, nothing is covered");
        check(offered.size() == 2, "and nothing is pushed");
    }

    private static ICraftingProvider provider(List<KeyCounter[]> offered, boolean[] accept) {
        return BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "pushPattern" -> {
                offered.add((KeyCounter[]) a[1]);
                yield accept[0];
            }
            case "isBusy" -> false;
            default -> throw new AssertionError(m.getName());
        });
    }

    private static IGrid grid() {
        IEnergyService energy = BigWorld.proxy(IEnergyService.class, (m, a) -> a[0]);
        return BigWorld.proxy(IGrid.class, (m, a) -> switch (m.getName()) {
            case "getEnergyService" -> energy;
            case "getCraftingService", "getStorageService" -> null;
            default -> throw new AssertionError(m.getName());
        });
    }
}
