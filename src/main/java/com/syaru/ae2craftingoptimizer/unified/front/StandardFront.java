package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.features.IPlayerRegistry;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.AEKeyTypes;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.core.sync.network.NetworkHandler;
import appeng.core.sync.packets.CraftingJobStatusPacket;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.compat.neoecoae.EcoCrafting;
import com.syaru.ae2craftingoptimizer.unified.codec.MadePatterns;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.exec.SinkContext;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.TargetSink;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.math.BigInteger;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * A standard craft running as a v3 job, seen through its CPU logic ({@link FrontLogic}) as AE2 sees its own
 * job: the final output goes to the crafting link (and from there to a requester) as it arrives, the CPU
 * shows what is left of it, the owner is told when the job starts and ends, and open menus hear of every
 * key that changed. Server thread only.
 */
public final class StandardFront implements TargetSink, SinkContext.Craft {
    private static final long NANOS_PER_TICK = 50_000_000L;
    private final FrontLogic logic;
    private final FrontInfo info;
    private final ObjectOpenHashSet<AEKey> shown = new ObjectOpenHashSet<>();
    private UnifiedJob job;
    private long menuStamp = Long.MIN_VALUE;
    private boolean asDone;

    public StandardFront(FrontLogic logic, FrontInfo info) {
        this.logic = logic;
        this.info = info;
    }

    @Override
    public UUID jobId() {
        return info.link().getCraftingID();
    }

    public FrontInfo info() {
        return info;
    }

    /** Whether another mod's hooks on the logic may await items beside the job ({@link FrontInfo#aside}). */
    boolean aside() {
        return info.aside();
    }

    /** The v3 job, or null while its CPU has not restored it yet. */
    public UnifiedJob job() {
        return job;
    }

    /** {@code restored} is this front's job: its final output goes to the link from now on. */
    public void attach(UnifiedJob restored) {
        this.job = restored;
        this.menuStamp = Long.MIN_VALUE;
        restored.deliverTargetTo(this);
        ShownJob.bind(logic, restored);
        BigInteger left = restored.meta().remainingTarget();
        logic.aco$updateOutput(left.signum() > 0
                ? new GenericStack(info.output().what(), AmountMath.clampToLong(left)) : null);
    }

    /** As AE2's {@code insert} gives an arrived final output to the job's link, and shows what is left. */
    @Override
    public BigInteger deliver(int keyId, BigInteger amount, boolean simulate) {
        AEKey key = KeyIndex.GLOBAL.keyOf(keyId);
        if (key == null) {
            return BigInteger.ZERO;
        }
        long taken = info.link().insert(key, AmountMath.clampToLong(amount),
                simulate ? Actionable.SIMULATE : Actionable.MODULATE);
        if (!simulate) {
            logic.aco$changed(key);
            BigInteger left = job == null ? BigInteger.ZERO : job.meta().remainingTarget();
            logic.aco$updateOutput(left.signum() > 0
                    ? new GenericStack(info.output().what(), AmountMath.clampToLong(left)) : null);
            logic.aco$touch();
        }
        return BigInteger.valueOf(Math.max(0, taken));
    }

    /**
     * As AE2's {@code finishJob} leaves in its CPU what {@code storeItems} could not insert: what the network did not
     * take back of the ended job ({@code leftovers}) stays in the logic's inventory, up to a long per key, where AE2's
     * logic offers it to the network again every tick; the rest stays in {@code leftovers}. A logic that keeps nothing
     * ({@link HeldReturns}) leaves it all there.
     */
    void keepUnstored(BigCountTable leftovers) {
        if (logic instanceof HeldReturns held) {
            leftovers.forEachNonZero(id -> keep(held, leftovers, id));
        }
    }

    private static void keep(HeldReturns held, BigCountTable leftovers, int id) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        long amount = leftovers.getLongClamped(id);
        if (key != null && amount > 0L) {
            held.aco$keepUnstored(key, amount);
            leftovers.subtractUpToLong(id, amount);
        }
    }

    /** Whether the logic keeps AE2's job for other mods to read ({@link ShownJob}). */
    @Override
    public boolean shows() {
        return ShownJob.shows(logic);
    }

    /** Whether the player paused the craft, on AE2-UELM's CPU screen or with another mod's button. */
    boolean paused() {
        return logic instanceof FrontLogic.Pausable pausable && pausable.aco$paused() || EcoCrafting.paused(ShownJob.held(logic));
    }

    /** Pauses it as that button does; whether it could. */
    @Override
    public boolean pause() {
        return EcoCrafting.pause(ShownJob.held(logic));
    }

    /** What other mods put into the logic's inventory is the job's ({@link ShownJob#sweep}). */
    void sweep() {
        ShownJob.sweep(logic, job);
    }

    /** As AE2's {@code finishJob}: the link is done or cancelled, the owner told, the CPU free again. */
    void ended(boolean success) {
        logic.aco$front(null);
        boolean done = success || asDone;
        if (!ShownJob.finish(logic, job, done)) {
            finish(done);
        }
        logic.aco$updateOutput(null);
        for (AEKey key : shown) {
            logic.aco$changed(key);
        }
        shown.clear();
        logic.aco$touch();
    }

    /** What AE2's {@code finishJob} does, on a logic that holds no AE2 job. */
    private void finish(boolean success) {
        if (success) {
            info.link().markDone();
        } else {
            info.link().cancel();
        }
        notifyOwner(success ? CraftingJobStatusPacket.Status.FINISHED : CraftingJobStatusPacket.Status.CANCELLED);
    }

    /** Whether the job, ended early now, ends as done ({@link UnifiedJobs#finish}). */
    void endAsDone(boolean done) {
        this.asDone = done;
    }

    /** The pattern of the shown job that is {@code crafts} crafts of {@code encoded} in one, or null. */
    IPatternDetails madePattern(IPatternDetails encoded, long crafts) {
        JobAccess held = ShownJob.held(logic);
        return held == null ? null : MadePatterns.find(held.aco$tasks().keySet(), encoded, crafts);
    }

    /** As AE2's {@code notifyJobOwner}: the owner, if online, hears of the job's state. */
    public void notifyOwner(CraftingJobStatusPacket.Status status) {
        MinecraftServer server = logic.aco$level() == null ? null : logic.aco$level().getServer();
        ServerPlayer player = server == null || info.playerId() < 0 ? null
                : IPlayerRegistry.getConnected(server, info.playerId());
        if (player != null) {
            long left = job == null ? info.output().amount() : AmountMath.clampToLong(job.meta().remainingTarget());
            NetworkHandler.instance().sendTo(new CraftingJobStatusPacket(jobId(), info.output().what(),
                    info.output().amount(), left, status), player);
        }
    }

    /**
     * Open menus hear of every key the job holds, awaits or will make, and of each key shown before that
     * is gone: AE2 posts each change as it happens, the v3 job's changes are posted once per tick, and only
     * in a tick that committed a push or an arrival (the job's held or awaited items moved). A menu that
     * opens reads the whole CPU itself, as AE2's does.
     */
    void refreshMenus() {
        if (!logic.aco$watched()) {
            shown.clear();
            menuStamp = Long.MIN_VALUE;
            return;
        }
        long stamp = job == null ? 0L : job.cpuInventory().version() + job.waitingFor().version();
        if (stamp == menuStamp) {
            return;
        }
        menuStamp = stamp;
        KeyCounter now = new KeyCounter();
        FrontView.addAll(job, now);
        ObjectOpenHashSet<AEKey> current = new ObjectOpenHashSet<>();
        for (var entry : now) {
            current.add(entry.getKey());
        }
        shown.addAll(current);
        for (AEKey key : shown) {
            logic.aco$changed(key);
        }
        shown.retainAll(current);
    }

    /**
     * The elapsed-time tracker's saved form (AE2's and Advanced AE's trackers read the same tags): the
     * time since the job started, the work started per key type, and the work done (started less left).
     */
    public CompoundTag trackerTag() {
        CompoundTag tag = new CompoundTag();
        long ticks = job == null ? 0 : Math.max(0, RuntimeHost.now() - job.meta().startedGameTick());
        tag.putLong("elapsedTime", ticks * NANOS_PER_TICK);
        tag.put("startedWork", info.startedWork().copy());
        CompoundTag completed = new CompoundTag();
        var left = FrontView.remainingByType(job);
        for (AEKeyType type : AEKeyTypes.getAll()) {
            String id = type.getId().toString();
            long started = info.startedWork().getLong(id);
            long remaining = AmountMath.clampToLong(left.getOrDefault(type, BigInteger.ZERO));
            completed.putLong(id, Math.max(0, started - remaining));
        }
        tag.put("completedWork", completed);
        return tag;
    }

    /**
     * A CPU logic that keeps what the network could not take back in its own inventory, as AE2's logic keeps what its
     * {@code storeItems} could not insert: the logic then offers it to the network again every tick it is active, shows it
     * in its menu and saves it with the CPU. Implemented for AE2's crafting CPU logic.
     */
    public interface HeldReturns {
        /** Keeps {@code amount} (positive) of {@code key} in the logic's inventory. */
        void aco$keepUnstored(AEKey key, long amount);
    }
}
