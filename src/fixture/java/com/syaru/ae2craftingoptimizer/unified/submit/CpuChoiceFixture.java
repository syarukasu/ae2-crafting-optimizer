package com.syaru.ae2craftingoptimizer.unified.submit;

import appeng.api.config.CpuSelectionMode;
import appeng.api.networking.security.IActionSource;
import com.syaru.ae2craftingoptimizer.runtime.BigWorld;
import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * The CPU an order takes on automatic ({@link CpuChoice}) is the one AE2 and Advanced AE pick: never one set to the other
 * kind of orders; a quantum computer first, then one set to this kind, then the most co-processors, then the least
 * storage. The order the CPUs are listed in does not matter.
 */
public final class CpuChoiceFixture {
    private CpuChoiceFixture() {
    }

    private record Cpu(String name, boolean quantum, CpuSelectionMode mode, int coProcessors, long bytes) {
        UnifiedHost host() {
            return BigWorld.proxy(UnifiedHost.class, (m, a) -> switch (m.getName()) {
                case "aco$ordersOnCluster" -> quantum;
                case "aco$selectionMode" -> mode;
                case "aco$coProcessors" -> coProcessors;
                case "aco$freeBytes" -> bytes;
                default -> throw new AssertionError(m.getName());
            });
        }
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        IActionSource machine = IActionSource.empty();
        IActionSource player = BigWorld.proxy(IActionSource.class,
                (m, a) -> "player".equals(m.getName()) ? Optional.of("a player") : Optional.empty());
        Cpu players = new Cpu("players", false, CpuSelectionMode.PLAYER_ONLY, 1, 9_000);
        Cpu machines = new Cpu("machines", false, CpuSelectionMode.MACHINE_ONLY, 1, 9_000);
        Cpu fast = new Cpu("fast", false, CpuSelectionMode.ANY, 64, 8_000);
        Cpu fastSmall = new Cpu("fast, small", false, CpuSelectionMode.ANY, 64, 4_000);
        Cpu roomy = new Cpu("roomy", false, CpuSelectionMode.ANY, 2, 1_000_000);
        Cpu quantum = new Cpu("quantum", true, CpuSelectionMode.ANY, 0, 5_000_000);
        picks(player, "quantum", players, machines, fast, fastSmall, roomy, quantum);
        picks(player, "players", players, machines, fast, fastSmall, roomy);
        picks(machine, "machines", players, machines, fast, fastSmall, roomy);
        picks(player, "fast, small", machines, fast, fastSmall, roomy);
        picks(machine, "roomy", players, roomy);
        picks(machine, null, players);
        picks(player, null, machines);
        System.out.println("CPU choice fixture passed");
    }

    private static void picks(IActionSource source, String expected, Cpu... cpus) {
        List<Cpu> listed = new ArrayList<>(List.of(cpus));
        for (int turn = 0; turn < listed.size(); turn++) {
            Cpu best = null;
            UnifiedHost bestHost = null;
            for (Cpu cpu : listed) {
                UnifiedHost host = cpu.host();
                if (CpuChoice.takes(host, source) && (best == null || CpuChoice.order().compare(host, bestHost) < 0)) {
                    best = cpu;
                    bestHost = host;
                }
            }
            String name = best == null ? null : best.name();
            FixtureSupport.check(java.util.Objects.equals(name, expected), "picked " + name + ", not " + expected);
            Collections.rotate(listed, 1);
        }
    }
}