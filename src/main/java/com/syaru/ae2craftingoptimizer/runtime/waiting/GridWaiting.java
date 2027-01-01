package com.syaru.ae2craftingoptimizer.runtime.waiting;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.api.CpuLogicOwner;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.audit.FrontMixins;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

/**
 * The {@code insertIntoCpus} gate of one grid. It returns 0 without visiting any CPU when the grid has no
 * CPU at all, or when no tracked CPU anywhere waits for the key and the grid has no CPU that accepts keys
 * outside its exact {@code waitingFor} list (unknown CPU types, CPUs with a job that the crafting service's
 * CPU list leaves out, pending overload claims, unknown foreign mixins). While the grid has no such CPU, it
 * delivers the key itself to the CPUs it tracks, in the order and with the amounts {@code insertIntoCpus}
 * would, instead of running the method (whose Advanced AE and add-on versions rebuild their CPU lists). The grid's v3
 * jobs were offered the key before, so only what CPU logics wait for themselves counts here ({@link WaitingBitMask#LOGICS}).
 */
public final class GridWaiting {
    /** {@link #route}: the gate cannot stand in, {@code insertIntoCpus} runs. */
    public static final long METHOD = -1;
    private static final Logger LOG = LogUtils.getLogger();
    /** Causes already reported, so each is logged once. */
    private static final ObjectOpenHashSet<String> REPORTED = new ObjectOpenHashSet<>();
    private static final int ELIGIBLE = 1;
    private static final int DIRECT = 2;
    private final Tracked tracked;
    private final CpuCensus census;
    private final Class<?> serviceType;
    private final Census stamp = new Census();
    private int specialWaiters;
    /** The verdict of the last {@link #bypass}: {@link #ELIGIBLE} and {@link #DIRECT} bits. */
    private int verdict;

    /** The CPUs the gate stands for, and how many are offered every key ({@link CpuWaiting.Host#aco$awaitsAside}). */
    private static final class Tracked {
        private final ReferenceArrayList<CpuWaiting.Host> cpus = new ReferenceArrayList<>();
        /** Of {@link #cpus}, those that run a job themselves: only such a CPU comes to new overload claims. */
        private final ReferenceArrayList<CpuWaiting.Host> own = new ReferenceArrayList<>();
        /** Whether the method visits the CPUs in an order that is not {@link #cpus}'. */
        private final boolean sorted;
        private int asides;
        private boolean overloaded;

        Tracked(boolean sorted) {
            this.sorted = sorted;
        }

        void clear() {
            cpus.clear();
            own.clear();
            asides = 0;
            overloaded = false;
        }

        void add(CpuWaiting.Host cpu) {
            cpus.add(cpu);
            asides += cpu.aco$awaitsAside() ? 1 : 0;
            if (cpu.aco$hasJob()) {
                own.add(cpu);
            } else {
                overloaded |= Overload.ACTIVE && Overload.pending(cpu);
            }
        }

        /** Whether a CPU may take keys beyond its list for an overload claim. */
        boolean overloaded() {
            for (int i = 0; Overload.ACTIVE && !overloaded && i < own.size(); i++) {
                if (Overload.pending(own.get(i))) {
                    return true;
                }
            }
            return overloaded;
        }

        /** Whether any CPU can take the key of global id {@code id}. */
        boolean wants(int id) {
            return asides > 0 || WaitingBitMask.LOGICS.isWaited(id);
        }

        /** Whether the order of the visits decides who gets the key, and it is not known here. */
        boolean contested(int id) {
            int takers = 0;
            for (int i = 0; sorted && wants(id) && takers < 2 && i < cpus.size(); i++) {
                takers += takes(cpus.get(i), id) ? 1 : 0;
            }
            return takers > 1;
        }

        static boolean takes(CpuWaiting.Host host, int id) {
            return host.aco$cpuWaiting().waits(id) || host.aco$awaitsAside();
        }
    }

    public GridWaiting(Object service, CpuCensus census) {
        this(service, census, ForeignMixins.sortsCpus(service.getClass()));
    }

    /** {@code sorted}: whether the service's method visits its CPUs in an order of its own. */
    public GridWaiting(Object service, CpuCensus census, boolean sorted) {
        this.serviceType = service.getClass();
        this.tracked = new Tracked(sorted);
        this.census = census;
    }

    /** A CPU logic's job was started, read back or ended: {@code waiting} mirrors {@code job}'s keys, null for none. */
    public static void replaced(CpuWaiting waiting, Object job) {
        waiting.resync(CpuWaiting.of(job));
        bumpEpoch();
    }

    /** A job started, finished or was restored somewhere: every grid recounts before its next skip. */
    public static void bumpEpoch() {
        Census.bump();
    }

    /** CPU membership of this grid may have changed. */
    public void markDirty() {
        stamp.invalidate();
    }

    /**
     * HEAD of {@code insertIntoCpus}: what the call returns, or {@link #METHOD} when the method must run.
     * 0 without visiting any CPU when none can take {@code what}; otherwise, while every CPU that can take
     * it is tracked, what those CPUs take ({@link #deliver}).
     */
    public long route(AEKey what, long amount, Actionable type, long tick) {
        if (!AcoFlags.ENABLE_WAITING_MASK) {
            return METHOD;
        }
        if (bypass(what, tick)) {
            return 0;
        }
        return direct() && !tracked.contested(KeyIndex.GLOBAL.lookup(what)) ? deliver(what, amount, type) : METHOD;
    }

    /**
     * True when no CPU of this grid can take {@code what}. When false, {@link #direct()} tells whether
     * {@link #deliver} may stand in for the method.
     */
    public boolean bypass(AEKey what, long tick) {
        if (stamp.due(tick)) {
            recount();
        }
        if (tracked.cpus.isEmpty() && specialWaiters == 0) {
            verdict = ELIGIBLE;
            return true;
        }
        verdict = judge(what);
        if (AcoFlags.ENABLE_DIAG) {
            Diag.waitingCall(eligible());
            return false;
        }
        return eligible();
    }

    /** After a {@link #bypass} that returned false: whether every CPU that can take the key is tracked. */
    public boolean direct() {
        return (verdict & DIRECT) != 0;
    }

    /**
     * {@code insertIntoCpus} over the tracked CPUs, in the crafting service's CPU order, each offered what
     * the CPUs before it left; a CPU that does not wait for the key takes nothing and is not called.
     */
    public long deliver(AEKey what, long amount, Actionable type) {
        int id = KeyIndex.GLOBAL.lookup(what);
        long inserted = 0;
        if (tracked.wants(id)) {
            for (int i = 0; i < tracked.cpus.size(); i++) {
                CpuWaiting.Host host = tracked.cpus.get(i);
                if (Tracked.takes(host, id)) {
                    inserted += host.aco$insert(what, amount - inserted, type);
                }
            }
        }
        afterInsert(inserted);
        return inserted;
    }

    /** RETURN of {@code insertIntoCpus} in diagnostics mode: a skip-eligible call that inserted is a false negative. */
    public void afterInsert(long inserted) {
        if (AcoFlags.ENABLE_DIAG && eligible() && inserted > 0) {
            Diag.waitingFalseNegative();
        }
    }

    /** Special waiters seen by the last recount (fixtures). */
    public int specialWaiters() {
        return specialWaiters;
    }

    /** CPUs tracked by the last recount (fixtures). */
    public int trackedCpus() {
        return tracked.cpus.size();
    }

    /**
     * AE2 clusters that {@code insertIntoCpus} visits but {@code getCpus} leaves out (inactive or destroyed)
     * and that may hold a job.
     */
    public static int hiddenJobs(Iterable<CraftingCPUCluster> clusters) {
        int hidden = 0;
        for (CraftingCPUCluster cluster : clusters) {
            hidden += hidden(cluster) ? 1 : 0;
        }
        return hidden;
    }

    private static boolean hidden(CraftingCPUCluster cluster) {
        boolean listed = cluster.isActive() && !cluster.isDestroyed();
        return !listed && (!(cluster.craftingLogic instanceof CpuWaiting.Host host) || host.aco$hasJob());
    }

    private boolean eligible() {
        return (verdict & ELIGIBLE) != 0;
    }

    /** Every CPU that can take a key is tracked unless a special waiter or a pending overload exists. */
    private int judge(AEKey what) {
        if (specialWaiters != 0 || tracked.overloaded()) {
            return 0;
        }
        return tracked.wants(KeyIndex.GLOBAL.lookup(what)) ? DIRECT : DIRECT | ELIGIBLE;
    }

    private void recount() {
        tracked.clear();
        specialWaiters = 0;
        if (ForeignMixins.waitingVetoed(serviceType)) {
            special(serviceType, "a foreign mixin on the crafting service");
        }
        for (ICraftingCPU cpu : census.aco$cpus()) {
            CpuWaiting.Host host = trackable(cpu);
            if (host == null) {
                special(cpu.getClass(), "a CPU whose waiting list is not mirrored");
            } else {
                tracked.add(host);
            }
        }
        int hidden = census.aco$hiddenJobs();
        if (hidden > 0) {
            specialWaiters += hidden;
            report("an inactive or destroyed CPU cluster that holds a job", serviceType);
        }
    }

    private void special(Class<?> cause, String what) {
        specialWaiters++;
        report(what, cause);
    }

    /**
     * The CPU's logic when its {@code waitingFor} list is mirrored and no unknown mixin acts on its insert: a callback
     * there takes keys for the logic's own job, and leaves an insert alone while the logic runs none.
     */
    private static CpuWaiting.Host trackable(ICraftingCPU cpu) {
        Object logic = cpu instanceof CpuLogicOwner owner ? owner.aco$craftingLogic() : null;
        return logic instanceof CpuWaiting.Host host && mirrored(host) ? host : null;
    }

    private static boolean mirrored(CpuWaiting.Host host) {
        Class<?> logic = host.getClass();
        return !ForeignMixins.waitingVetoed(logic) || !host.aco$hasJob() && !FrontMixins.vetoed(logic);
    }

    /** One INFO line the first time a cause keeps {@code insertIntoCpus} on the original method. */
    static void report(String what, Class<?> cause) {
        String name = cause.getName();
        boolean first;
        synchronized (REPORTED) {
            first = REPORTED.add(what + '|' + name);
        }
        if (first) {
            LOG.info("ACO runs insertIntoCpus unchanged while a grid has {} ({})", what, name);
        }
    }

    /** The CPUs {@code insertIntoCpus} can reach, as listed by the grid's crafting service. */
    @FunctionalInterface
    public interface CpuCensus {
        Iterable<ICraftingCPU> aco$cpus();

        /** CPUs {@code insertIntoCpus} visits that hold a job although {@link #aco$cpus} does not list them. */
        default int aco$hiddenJobs() {
            return 0;
        }
    }

    /**
     * A skip that one call hands to the very next call it makes of the same method, and to no other: armed
     * just before the call, spent at that call's head (whatever it is spent on), cleared once the call
     * returns or throws. A call nested inside the next one (the same key or another) finds it spent.
     */
    public static final class NestedSkip {
        private boolean armed;

        /** The next call is to skip. */
        public void arm() {
            armed = true;
        }

        /** At a call's head: whether this call is the one armed for; the skip is spent either way. */
        public boolean spend() {
            boolean skip = armed;
            armed = false;
            return skip;
        }

        /** The armed call returned or threw: nothing is left armed. */
        public void disarm() {
            armed = false;
        }
    }

    /** The crafting service of one grid. */
    public interface Host {
        GridWaiting aco$gridWaiting();
    }

    /**
     * When a grid's CPU census was last taken: a recount is due once per tick and after any job started,
     * finished or was restored anywhere (the server-wide epoch), or after the grid's CPU membership changed.
     */
    private static final class Census {
        private static int epoch;

        private int seenEpoch = -1;
        private long seenTick = -1;

        /** A job started, finished or was restored somewhere: every grid recounts before its next skip. */
        static void bump() {
            epoch++;
        }

        /** This grid's CPU membership may have changed: recount before the next skip. */
        void invalidate() {
            seenEpoch = -1;
        }

        /** Whether a recount is due at {@code tick}; if so, the census is stamped as taken now. */
        boolean due(long tick) {
            if (seenEpoch == epoch && seenTick == tick) {
                return false;
            }
            seenEpoch = epoch;
            seenTick = tick;
            return true;
        }
    }

    /**
     * Whether a CPU has pending overload claims of Thunderbolt or AE2 Lightning Tech. Such a CPU accepts
     * keys beyond its exact {@code waitingFor} list, so the insert gate must visit every CPU while one
     * is pending. Thunderbolt 2 leaves the claims to AE2 Lightning Tech and has no such class: nothing is pending there (what
     * else may hook an insert is {@link ForeignMixins#waitingVetoed}'s). Any other linkage problem with those mods is treated
     * as "pending" for good.
     */
    private static final class Overload {
        private static final boolean THUNDERBOLT = loaded("thunderbolt")
                && ForeignMixins.present("com.moakiee.thunderbolt.ae2.overload.cpu.OverloadCpuStateManager");
        private static final boolean AE2LT = loaded("ae2lt");
        public static final boolean ACTIVE = THUNDERBOLT || AE2LT;
        private static boolean broken;

        private Overload() {
        }

        public static boolean pending(Object logic) {
            if (broken) {
                return true;
            }
            try {
                return THUNDERBOLT && com.moakiee.thunderbolt.ae2.overload.cpu.OverloadCpuStateManager.INSTANCE
                        .hasAnyPending(logic)
                        || AE2LT && com.moakiee.ae2lt.overload.runtime.cpu.OverloadCpuStateManager.INSTANCE
                        .hasAnyPending(logic);
            } catch (LinkageError error) {
                broken = true;
                GridWaiting.report("an overload probe that failed to link: " + error, error.getClass());
                return true;
            }
        }

        private static boolean loaded(String modId) {
            ModList mods = ModList.get();
            return mods != null && mods.isLoaded(modId);
        }
    }
}
