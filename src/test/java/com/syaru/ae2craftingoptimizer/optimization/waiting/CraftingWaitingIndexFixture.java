package com.syaru.ae2craftingoptimizer.optimization.waiting;

import appeng.api.config.Actionable;
import appeng.api.config.CpuSelectionMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CraftingJobStatus;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.IStorageProvider;
import appeng.api.storage.MEStorage;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.google.common.collect.ImmutableSet;
import com.syaru.ae2craftingoptimizer.access.CraftingJobTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.WaitingKeyHost;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Patch 3 boundaries for the waiting index, with no AE2 or Minecraft initialization. */
public final class CraftingWaitingIndexFixture {
    private static final Set<CraftingCPUCluster> NO_CLUSTERS = Set.of();
    private static final AEKey A = new FixtureKey();
    private static final AEKey B = new FixtureKey();

    public static void main(String[] args) {
        WaitingIndexAudit.record(WaitingIndexAudit.SERVICE, true);
        WaitingIndexAudit.record(WaitingIndexAudit.STANDARD_CPU, true);
        FixtureService service = new FixtureService();
        FixtureCpu first = new FixtureCpu(WaitingIndexAudit.STANDARD_CPU);
        FixtureCpu second = new FixtureCpu(WaitingIndexAudit.STANDARD_CPU);
        service.cpus = ImmutableSet.of(first, second);
        CraftingWaitingIndex index = new CraftingWaitingIndex(service);
        if (WaitingIndexDiagnostics.ENABLED) {
            diagnostics(service, index);
        } else {
            waitingLifecycle(index, first, second);
            nbtRestore(service, index, first);
            specialFallback(service, index, first);
        }
        System.out.println("CraftingWaitingIndexFixture: all checks passed (diagnostics="
                + WaitingIndexDiagnostics.ENABLED + ")");
    }

    private static void waitingLifecycle(CraftingWaitingIndex index, FixtureCpu first, FixtureCpu second) {
        check(gate(index, A), "nothing waits: immediate 0");
        check(index.specialWaiterCount() == 0, "idle verified CPUs are not special");
        first.submit();
        first.push(A, 4);
        check(index.waitingCount(A) == 1 && !gate(index, A), "added key reaches the CPUs");
        check(gate(index, B), "other keys stay blocked");
        first.collect(A, 3);
        check(!gate(index, A), "partial collection keeps waiting");
        first.collect(A, 1);
        check(index.waitingCount(A) == 0 && gate(index, A), "collected key blocks again");
        first.push(A, 2);
        second.submit();
        second.push(A, 1);
        check(index.waitingCount(A) == 2, "two CPUs wait for one key");
        first.finish();
        check(index.waitingCount(A) == 1 && !gate(index, A), "finish removes one waiter");
        second.cancelJob();
        check(index.waitingCount(A) == 0 && gate(index, A), "cancel returns to 0");
        check(index.specialWaiterCount() == 0, "no special waiter after finish and cancel");
    }

    private static void nbtRestore(FixtureService service, CraftingWaitingIndex index, FixtureCpu first) {
        first.load(B);
        check(index.waitingCount(B) == 1 && !gate(index, B), "NBT load on a bound CPU");
        first.finish();
        FixtureCpu restored = new FixtureCpu(WaitingIndexAudit.STANDARD_CPU);
        service.cpus = ImmutableSet.of(first, restored);
        index.markDirty();
        restored.load(A);
        check(!gate(index, A) && index.waitingCount(A) == 1, "rebuild restores loaded keys");
        FixtureCpu removed = first;
        service.cpus = ImmutableSet.of(restored);
        index.markDirty();
        check(gate(index, B), "rebuild drops removed CPUs");
        removed.submit();
        removed.push(B, 1);
        check(index.waitingCount(B) == 0 && gate(index, B), "stale epoch does not report");
        restored.finish();
        check(gate(index, A), "restored job finished");
    }

    private static void specialFallback(FixtureService service, CraftingWaitingIndex index, FixtureCpu first) {
        FixtureCpu unverified = new FixtureCpu(WaitingIndexAudit.ADVANCED_CPU);
        service.cpus = ImmutableSet.of(first, unverified);
        index.markDirty();
        check(gate(index, A), "idle unverified CPU is not special");
        unverified.submit();
        check(index.specialWaiterCount() == 1 && !gate(index, A), "unverified job keeps native path");
        unverified.finish();
        check(index.specialWaiterCount() == 0 && gate(index, A), "special count returns to 0");
        service.cpus = ImmutableSet.of(first, new UntrackedCpu());
        index.markDirty();
        check(!gate(index, A) && index.specialWaiterCount() == 1, "untracked CPU forces native path");
        WaitingIndexAudit.record(WaitingIndexAudit.SERVICE, false);
        service.cpus = ImmutableSet.of(first);
        index.markDirty();
        check(!gate(index, A), "unproven service keeps native path");
        WaitingIndexAudit.record(WaitingIndexAudit.SERVICE, true);
    }

    private static void diagnostics(FixtureService service, CraftingWaitingIndex index) {
        check(gate(index, A), "blocked call confirmed by the native probe");
        service.rogue = B;
        check(!gate(index, B), "false negative keeps the native path");
        long[] counts = WaitingIndexDiagnostics.snapshot();
        check(counts[0] == 2 && counts[1] == 1 && counts[4] == 1, "calls, blocked and false negatives are counted");
    }

    /** Mirrors the HEAD handler of CraftingServiceWaitingIndexMixin. */
    private static boolean gate(CraftingWaitingIndex index, AEKey what) {
        if (index.isDirty()) {
            index.rebuild(NO_CLUSTERS);
        }
        return index.skips(what, 1);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /** The native insert loop is replaced by one rogue key that a CPU accepts without waiting. */
    private static final class FixtureService extends CraftingService {
        private ImmutableSet<ICraftingCPU> cpus = ImmutableSet.of();
        private AEKey rogue;

        FixtureService() { super(null, new FixtureStorage(), null); }

        @Override
        public ImmutableSet<ICraftingCPU> getCpus() {
            return cpus;
        }

        @Override
        public long insertIntoCpus(AEKey what, long amount, Actionable type) {
            return what.equals(rogue) ? amount : 0L;
        }
    }

    private static final class FixtureCpu extends UntrackedCpu implements WaitingKeyHost {
        private final WaitingKeyTracker tracker;
        private FixtureJob job;

        FixtureCpu(int kind) {
            tracker = new WaitingKeyTracker(kind);
        }

        @Override
        public boolean aco$bindWaiting(CraftingWaitingIndex index, int epoch) {
            tracker.bind(index, epoch, job);
            return true;
        }

        void submit() {
            job = new FixtureJob(this);
            tracker.resync(job, null);
        }

        /** readFromNBT: the restored list notifies before the job field is assigned. */
        void load(AEKey key) {
            FixtureJob loaded = new FixtureJob(this);
            loaded.waitingFor.insert(key, 1, Actionable.MODULATE);
            job = loaded;
            tracker.resync(job, null);
        }

        void push(AEKey key, long amount) { job.waitingFor.insert(key, amount, Actionable.MODULATE); }

        void collect(AEKey key, long amount) { job.waitingFor.extract(key, amount, Actionable.MODULATE); }

        void finish() {
            job.waitingFor.clear();
            job = null;
            tracker.resync(null, null);
        }

        @Override public void cancelJob() { finish(); }

        void changed(AEKey key) { tracker.onChange(key, job); }
    }

    private static final class FixtureJob implements CraftingJobTransactionAccess {
        private final ListCraftingInventory waitingFor;

        FixtureJob(FixtureCpu cpu) { waitingFor = new ListCraftingInventory(cpu::changed); }

        @Override public Map<IPatternDetails, Object> aco$getTasks() { return Map.of(); }
        @Override public ICraftingInventory aco$getWaitingFor() { return waitingFor; }
        @Override public long aco$getWaitingForAmount(AEKey key) { return waitingFor.list.get(key); }
        @Override public UUID aco$getCraftingJobId() { return null; }
    }

    /** A CPU type the index cannot track: it counts as a special waiter. */
    private static class UntrackedCpu implements ICraftingCPU {
        @Override public boolean isBusy() { return false; }
        @Override public CraftingJobStatus getJobStatus() { return null; }
        @Override public void cancelJob() { }
        @Override public long getAvailableStorage() { return 0L; }
        @Override public int getCoProcessors() { return 0; }
        @Override public Component getName() { return null; }
        @Override public CpuSelectionMode getSelectionMode() { return CpuSelectionMode.ANY; }
    }

    private static final class FixtureStorage implements IStorageService {
        @Override public MEStorage getInventory() { return null; }
        @Override public KeyCounter getCachedInventory() { return null; }
        @Override public void addGlobalStorageProvider(IStorageProvider provider) { }
        @Override public void removeGlobalStorageProvider(IStorageProvider provider) { }
        @Override public void refreshNodeStorageProvider(IGridNode node) { }
        @Override public void refreshGlobalStorageProvider(IStorageProvider provider) { }
        @Override public void invalidateCache() { }
    }

    private static final class FixtureKey extends AEKey {
        @Override public Object getPrimaryKey() { return this; }
        @Override public AEKey dropSecondary() { return this; }
        @Override public AEKeyType getType() { throw unexpected(); }
        @Override public CompoundTag toTag() { throw unexpected(); }
        @Override public ResourceLocation getId() { throw unexpected(); }
        @Override public void writeToPacket(FriendlyByteBuf buffer) { throw unexpected(); }
        @Override protected Component computeDisplayName() { throw unexpected(); }
        @Override public void addDrops(long amount, List<ItemStack> drops, Level level, BlockPos pos) {
            throw unexpected();
        }

        private static AssertionError unexpected() {
            return new AssertionError("the waiting index needs only key identity");
        }
    }
}
