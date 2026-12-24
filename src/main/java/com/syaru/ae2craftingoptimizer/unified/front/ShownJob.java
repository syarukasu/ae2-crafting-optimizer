package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.runtime.audit.FrontMixins;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The AE2 job a CPU logic keeps while its craft runs on the v3 engine, where another mod looks at the logic ({@link
 * FrontMixins#watched}): AE2's {@code trySubmitJob} made it, the v3 engine took over its items and awaited outputs, its
 * task map shows the v3 job's tasks ({@link ShownTasks}), it is saved with the CPU as AE2 saves it (other mods' hooks on
 * its saved form included) and AE2's own {@code finishJob} ends it. The logic never runs it. Server thread only.
 */
public final class ShownJob {
    private static final String SHOWN = "shown";
    private static final String JOB = "job";

    private ShownJob() {
    }

    /** Whether another mod looks at {@code logic}, so that it is to keep and show its AE2 job. */
    public static boolean wanted(FrontLogic logic) {
        return logic instanceof FrontLogic.Shown && FrontMixins.watched(logic.getClass());
    }

    /** Whether {@code logic} holds an AE2 job that only shows its v3 job. */
    static boolean shows(FrontLogic logic) {
        return logic instanceof FrontLogic.Shown shown && shown.aco$shows();
    }

    /** The AE2 job {@code logic} shows, or null. */
    static JobAccess held(FrontLogic logic) {
        return shows(logic) ? ((FrontLogic.Shown) logic).aco$held() : null;
    }

    /** The v3 engine took the logic's own job over: the logic keeps the job, emptied, to show the v3 job. */
    public static void keep(FrontLogic logic, FrontLogic.OwnJob own) {
        if (logic instanceof FrontLogic.Shown shown) {
            own.job().aco$waitingFor().clear();
            own.inventory().clear();
            shown.aco$shows(true);
        }
    }

    /** What other mods put into the inventory of a logic that shows {@code job} is the job's: it takes it over. */
    static void sweep(FrontLogic logic, UnifiedJob job) {
        ListCraftingInventory inventory = shows(logic) ? ((FrontLogic.Shown) logic).aco$inventory() : null;
        if (inventory == null || inventory.list.isEmpty()) {
            return;
        }
        for (var entry : inventory.list) {
            if (entry.getLongValue() > 0L) {
                job.cpuInventory().addLong(KeyIndex.GLOBAL.idOf(entry.getKey()), entry.getLongValue());
            }
        }
        inventory.clear();
    }

    /** What other mods await on {@code logic} beside its v3 job, or null for a craft that has no such ({@link FrontInfo#aside}). */
    static KeyCounter aside(FrontLogic logic) {
        StandardFront front = logic.aco$front();
        return front != null && front.aside() && shows(logic) ? ((FrontLogic.Shown) logic).aco$aside() : null;
    }

    /**
     * What {@code shown} says it awaits, as AE2 wrote it while the logic has no front: from the emptied job, then the other
     * mods' hooks.
     */
    static KeyCounter answers(FrontLogic.Shown shown) {
        FrontLogic logic = (FrontLogic) shown;
        StandardFront front = logic.aco$front();
        logic.aco$front(null);
        try {
            Set<AEKey> keys = new ObjectOpenHashSet<>();
            shown.getAllWaitingFor(keys);
            KeyCounter aside = new KeyCounter();
            for (AEKey key : keys) {
                aside.add(key, shown.getWaitingFor(key));
            }
            return aside;
        } finally {
            logic.aco$front(front);
        }
    }

    /** The logic's shown job, if any, shows {@code job}'s tasks from now on. */
    static void bind(FrontLogic logic, UnifiedJob job) {
        JobAccess held = held(logic);
        if (held != null && !(held.aco$tasks() instanceof ShownTasks)) {
            held.aco$tasks(new ShownTasks(job, held.aco$tasks()));
        }
    }

    /**
     * The craft ended: AE2's {@code finishJob} ends the shown job (its link done or cancelled, its owner told, other mods'
     * hooks run) and the logic holds none. Whether there was one.
     */
    static boolean finish(FrontLogic logic, UnifiedJob job, boolean success) {
        if (!shows(logic)) {
            return false;
        }
        FrontLogic.Shown shown = (FrontLogic.Shown) logic;
        shown.aco$shows(false);
        if (job != null) {
            shown.aco$held().aco$remainingAmount(AmountMath.clampToLong(job.meta().remainingTarget()));
        }
        shown.aco$finishHeld(success);
        return true;
    }

    /**
     * After AE2's {@code writeToNBT}: a shown job goes with the front's data, never where AE2, or ACO without this front,
     * would read a job to run.
     */
    static void save(FrontLogic logic, CompoundTag data, CompoundTag front) {
        if (shows(logic)) {
            front.put(SHOWN, data.getCompound(JOB));
            data.remove(JOB);
        }
    }

    /** Before AE2's {@code readFromNBT}: AE2 reads the shown job back as it reads its own. */
    static void unpack(FrontLogic logic, CompoundTag data) {
        CompoundTag front = data.getCompound(FrontInfo.TAG);
        if (front.contains(SHOWN, Tag.TAG_COMPOUND) && !data.contains(JOB) && wanted(logic)) {
            data.put(JOB, front.getCompound(SHOWN).copy());
        }
    }

    /**
     * After AE2's {@code readFromNBT} of a CPU whose craft the v3 engine runs: the job read back, if any, shows it, and
     * its link is the front's.
     */
    static FrontInfo read(FrontLogic logic, CompoundTag data, FrontInfo info) {
        JobAccess held = info == null || !(logic instanceof FrontLogic.Shown shown) ? null : shown.aco$held();
        if (held == null) {
            return info;
        }
        data.remove(JOB);
        ((FrontLogic.Shown) logic).aco$shows(true);
        return new FrontInfo(held.aco$link(), info.playerId(), info.output(), info.startedWork(), info.aside());
    }
}
