package com.syaru.ae2craftingoptimizer.live;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * AE2's (and Advanced AE's) classes with the mixins of ACO, of an add-on as others write them ({@code net.example.addon}),
 * of both and of none, a JVM each: what became of every craft, the add-on's hooks included, is the same with ACO as
 * without. With arguments it is one of those JVMs: the class to run, then what is applied.
 */
public final class LiveFixture {
    private static final String RUNTIME = "com.syaru.ae2craftingoptimizer.runtime.";
    private static final String RESULT = "LIVE ";
    private static final List<String> ADVANCED = List.of("AdvCraftingBlockEntityBreakMixin", "AdvCraftingCpuClusterAccessor",
            "AdvCraftingCpuClusterUnifiedMixin", "AdvCraftingCpuLogicCancelMixin", "AdvCraftingCpuLogicFrontMixin",
            "AdvCraftingCpuLogicOwnerMixin", "AdvCraftingCpuLogicShownMixin", "AdvCraftingCpuLogicWaitingMixin",
            "AdvExecutingCraftingJobAccessor", "AdvTaskProgressAccessor", "CraftingServiceQuantumWaitsMixin");

    private LiveFixture() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            run(args[0], new TreeSet<>(List.of(args).subList(1, args.length)));
            return;
        }
        List<Mix> mixes = new ArrayList<>();
        mixes.add(new Mix("LiveAddons", "known", start("LiveAddons", "known"), start("LiveAddons", "known", "aco")));
        for (String name : List.of("LiveOrders", "LiveQuantum")) {
            for (String addon : List.of("", "addon")) {
                mixes.add(new Mix(name, addon, start(name, addon), start(name, addon, "aco")));
            }
        }
        for (Mix mix : mixes) {
            mix.compare();
        }
        System.out.println("Live fixture passed");
    }

    private record Mix(String name, String addon, Process alone, Process aco) {
        void compare() throws Exception {
            List<String> with = results(aco);
            List<String> without = results(alone);
            if (without.isEmpty() || !with.containsAll(without)) {
                throw new AssertionError(name + " " + addon + "\nwithout ACO " + without + "\nwith ACO " + with);
            }
            System.out.println("  " + name + " " + addon + ": " + with.size() + " crafts end as without ACO");
        }
    }

    private static Process start(String... args) throws IOException {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-ea", "-Xmx512m", "-cp", System.getProperty("java.class.path"), LiveFixture.class.getName()));
        for (String arg : args) {
            if (!arg.isEmpty()) {
                command.add(arg);
            }
        }
        return new ProcessBuilder(command).redirectErrorStream(true).start();
    }

    private static List<String> results(Process process) throws Exception {
        String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.waitFor() != 0) {
            throw new AssertionError(out);
        }
        return out.lines().filter(line -> line.startsWith(RESULT)).toList();
    }

    private static void run(String name, Set<String> with) throws Exception {
        boolean quantum = "LiveQuantum".equals(name);
        LiveMixins mixins = new LiveMixins();
        List<String> configs = new ArrayList<>();
        if (quantum) {
            mixins.config("live.aae.json", "net.pedroksl.advanced_ae.mixins.cpu", List.of("MixinCraftingService"));
            configs.add("live.aae.json");
        }
        if (with.contains("aco")) {
            configs.add("ae2_crafting_optimizer.mixins.json");
            // The compat config asks the running game whether Advanced AE is there.
            mixins.config("live.quantum.json", "com.syaru.ae2craftingoptimizer.mixin", ADVANCED, LivePlugin.class);
            configs.add(quantum ? "live.quantum.json" : "ae2_crafting_optimizer.compat.mixins.json");
        }
        if (with.contains("addon")) {
            mixins.config("live.addon.json", "net.example.addon.mixin",
                    quantum ? List.of("QuantumLogicMixin") : List.of("LogicMixin", "JobPatternsMixin", "JobTasks", "TaskCount"));
            configs.add("live.addon.json");
        }
        if (with.contains("known")) {
            mixins.config("live.eco.json", "cn.dancingsnow.neoecoae.mixins.ae2.crafting",
                    List.of("Ae2CraftingCpuFastPathMixin", "ExternalJobMixin"));
            mixins.config("live.utility.json", "com.lhy.ae2utility.mixin",
                    List.of("MixinCraftingCpuHelper", "MixinCraftingCpuLogicGroup"));
            mixins.config("live.tasks.json", "net.example.addon.mixin", List.of("JobTasks", "TaskCount"));
            configs.addAll(List.of("live.eco.json", "live.utility.json", "live.tasks.json"));
        }
        Class<?> main = Class.forName(RUNTIME + name, true, mixins.start(configs));
        try {
            main.getMethod("main", String[].class).invoke(null, (Object) with.toArray(new String[0]));
        } catch (InvocationTargetException failed) {
            failed.getCause().printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }
}
