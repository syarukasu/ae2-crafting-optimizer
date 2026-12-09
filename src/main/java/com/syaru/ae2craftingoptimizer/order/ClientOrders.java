package com.syaru.ae2craftingoptimizer.order;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.math.BigInteger;

/**
 * What the server sent the client about its big orders, on the client thread: the exact summary of the
 * open confirm menu's plan, and an amount to put back into the amount field of a reopened amount menu.
 * Each belongs to one menu ({@code containerId}) and is ignored for any other.
 */
public final class ClientOrders {
    private static final Object2ObjectOpenHashMap<AEKey, PlanEntry> ROWS = new Object2ObjectOpenHashMap<>();
    private static int planMenu = -1;
    private static PlanSummary plan;
    private static int restoreMenu = -1;
    private static BigInteger restore;

    private ClientOrders() {
    }

    static void acceptPlan(int containerId, PlanSummary summary) {
        planMenu = containerId;
        plan = summary;
        ROWS.clear();
        for (PlanEntry entry : summary.entries()) {
            ROWS.put(entry.what(), entry);
        }
    }

    static void acceptRestore(int containerId, BigInteger amount) {
        restoreMenu = containerId;
        restore = amount;
    }

    /** The exact plan of menu {@code containerId}, or null. */
    public static PlanSummary plan(int containerId) {
        return containerId == planMenu ? plan : null;
    }

    /** The exact row of {@code key} in the plan of menu {@code containerId}, or null. */
    public static PlanEntry row(int containerId, AEKey key) {
        return containerId == planMenu ? ROWS.get(key) : null;
    }

    /** The amount to restore into menu {@code containerId}'s field, once; null when there is none. */
    public static BigInteger takeRestore(int containerId) {
        if (containerId != restoreMenu) {
            return null;
        }
        restoreMenu = -1;
        return restore;
    }
}
