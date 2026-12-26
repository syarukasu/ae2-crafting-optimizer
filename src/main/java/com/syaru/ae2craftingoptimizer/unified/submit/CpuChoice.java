package com.syaru.ae2craftingoptimizer.unified.submit;

import appeng.api.config.CpuSelectionMode;
import appeng.api.networking.security.IActionSource;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import java.util.Comparator;

/**
 * Which CPU an order takes on automatic, as {@code CraftingService.submitJob} picks one for the terminal: none that is
 * set to take the other kind of orders (of players, or of machines); a quantum computer before any other, as Advanced AE
 * asks them first; then one set to take this kind of orders; then the one with the most co-processors, and of these the
 * one with the least free storage.
 */
final class CpuChoice {
    private CpuChoice() {
    }

    /** Whether {@code host} takes an order of {@code source} by itself ({@code canBeAutoSelectedFor}). */
    static boolean takes(UnifiedHost host, IActionSource source) {
        CpuSelectionMode mode = host.aco$selectionMode();
        return mode == null || mode == CpuSelectionMode.ANY
                || source.player().isPresent() == (mode == CpuSelectionMode.PLAYER_ONLY);
    }

    /** The order of the CPUs that take an order by themselves, the best first. */
    static Comparator<UnifiedHost> order() {
        return Comparator.comparing(UnifiedHost::aco$ordersOnCluster)
                .thenComparing(CpuChoice::set)
                .thenComparingInt(UnifiedHost::aco$coProcessors).reversed()
                .thenComparing(UnifiedSubmit::capacity);
    }

    /** Whether {@code host}, one that takes the order, is set to its kind of orders ({@code isPreferredFor}). */
    private static boolean set(UnifiedHost host) {
        return host.aco$selectionMode() != null && host.aco$selectionMode() != CpuSelectionMode.ANY;
    }
}