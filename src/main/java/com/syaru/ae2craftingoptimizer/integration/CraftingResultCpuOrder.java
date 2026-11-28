package com.syaru.ae2craftingoptimizer.integration;

import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster;

public final class CraftingResultCpuOrder {
    private CraftingResultCpuOrder() {}

    public static <T> List<T> sortActiveCpus(Object cluster, List<T> active, Comparator<? super T> order) {
        if (cluster.getClass() == AdvCraftingCPUCluster.class && active != null
                && active.getClass() == ArrayList.class && order != null && ACOConfig.enableNativeExecutionQueries()) {
            // The pinned getter returns a fresh list after all native cleanup.
            active.sort(order);
            return active;
        }
        return active.stream().sorted(order).toList();
    }
}
