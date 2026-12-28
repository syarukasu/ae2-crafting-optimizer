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
    /** How many mixes run at once, two JVMs each. */
    private static final int AT_ONCE = 4;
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
        List<Mix> mixes = new ArrayList<>(List.of(new Mix("LiveAddons", "known"), new Mix("LiveDeal", ""), new Mix("LiveFactory", "slots"), new Mix("LiveSpread", ""),
                new Mix("LiveSplit", "tanks"), new Mix("LiveBuffer", "buffer"),
                new Mix("LivePause", "pause"),
                new Mix("LivePause", "pause addon")));
        for (String name : List.of("LiveOrders", "LiveQuantum")) {
            for (String addon : List.of("", "addon")) {
                mixes.add(new Mix(name, addon));
            }
        }
        Process stalls = start("LiveStalls", "pause", "aco");
        Process claims = start("LiveClaims", "loop", "aco");
        Process holds = start("LiveHold", "aco");
        Process shown = start("LiveHold", "addon", "aco");
        Process tools = start("LiveTools", "aco");
        Process eco = start("LiveEco", "known", "aco");
        Process big = start("LiveBigHold", "aco");
        Process bigShown = start("LiveBigHold", "addon", "aco");
        for (int from = 0; from < mixes.size(); from += AT_ONCE) {
            List<Mix> together = mixes.subList(from, Math.min(from + AT_ONCE, mixes.size()));
            List<Process> alone = new ArrayList<>();
            List<Process> aco = new ArrayList<>();
            for (Mix mix : together) {
                alone.add(mix.start(""));
                aco.add(mix.start("aco"));
            }
            for (int i = 0; i < together.size(); i++) {
                together.get(i).compare(alone.get(i), aco.get(i));
            }
        }
        for (Process alone : List.of(stalls, claims, holds, shown, big, bigShown, tools, eco)) {
            if (results(alone).size() != 1) {
                throw new AssertionError("LiveStalls, LiveClaims, LiveHold, LiveBigHold, LiveTools or LiveEco ended early");
            }
        }
        System.out.println("  LiveStalls: every reason told apart, asking changes nothing");
        System.out.println("  LiveClaims: an add-on's providers that push as AE2's run on ACO's engine");
        System.out.println("  LiveHold: the items of a slow plan are held until it starts, or are back");
        System.out.println("  LiveBigHold: so are those of an order beyond AE2's int");
        System.out.println("  LiveTools: tools given back worn last as long as the plan said");
        System.out.println("  LiveEco: whole batches leave the other tasks their inputs, and end with one that broke off");
        System.out.println("Live fixture passed");
    }

    private record Mix(String name, String addon) {
        Process start(String more) throws IOException {
            return LiveFixture.start((name + " " + addon + " " + more).split(" "));
        }

        void compare(Process alone, Process aco) throws Exception {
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
        if (with.contains("tanks")) {
            mixins.replaced(CapabilityTypes.TOKEN, CapabilityTypes.token());
        }
        if (with.contains("pause")) {
            mixins.replaced(PauseButton.LOGIC + ".class", PauseButton.logic());
        }
        if (with.contains("aco")) {
            configs.add("ae2_crafting_optimizer.mixins.json");
            // The compat config asks the running game which mods are there, AE2 and its version included.
            mixins.config("live.quantum.json", "com.syaru.ae2craftingoptimizer.mixin", ADVANCED, LivePlugin.class);
            mixins.config("live.pause.json", "com.syaru.ae2craftingoptimizer.mixin", List.of("CraftingCpuLogicPauseMixin"),
                    LivePlugin.class);
            if (with.contains("slots")) {
                mixins.config("live.factory.json", "com.syaru.ae2craftingoptimizer.mixin.compat", List.of("MekFactorySortMixin"),
                        LivePlugin.class);
                configs.add("live.factory.json");
            }
            if (with.contains("tanks")) {
                mixins.config("live.tanks.json", "com.syaru.ae2craftingoptimizer.mixin", List.of("GtSplitTanksMixin"),
                        LivePlugin.class);
                configs.add("live.tanks.json");
            }
            if (with.contains("buffer")) {
                mixins.config("live.buffer.json", "com.syaru.ae2craftingoptimizer.mixin.compat",
                        List.of("GtBufferMixin", "GtBufferSlotMixin"), LivePlugin.class);
                configs.add("live.buffer.json");
            }
            if ("LiveStalls".equals(name)) {
                mixins.config("live.providers.json", "com.syaru.ae2craftingoptimizer.mixin", List.of("AdvDirectionalBatchMixin"),
                        LivePlugin.class);
                configs.add("live.providers.json");
            }
            if (name.endsWith("Hold")) {
                mixins.config("live.extraction.json", "com.syaru.ae2craftingoptimizer.mixin", List.of("NetworkExtractionMixin"),
                        LivePlugin.class);
                configs.add("live.extraction.json");
            }
            String compat = with.contains("pause") ? "live.pause.json" : "ae2_crafting_optimizer.compat.mixins.json";
            configs.add(quantum ? "live.quantum.json" : compat);
        }
        if (with.contains("addon")) {
            mixins.config("live.addon.json", "net.example.addon.mixin",
                    quantum ? List.of("QuantumLogicMixin") : List.of("LogicMixin", "JobPatternsMixin", "JobTasks", "TaskCount"));
            configs.add("live.addon.json");
        }
        if (with.contains("addon") && name.endsWith("Hold")) {
            mixins.config("live.tree.json", "net.example.addon.mixin", List.of("TreeMixin"));
            configs.add("live.tree.json");
        }
        if (with.contains("loop")) {
            mixins.config("live.loop.json", "net.example.addon.mixin", List.of("LoopMixin"));
            configs.add("live.loop.json");
        }
        if (with.contains("slots")) {
            mixins.config("live.slots.json", "net.example.addon.mixin", List.of("BigSlotsMixin"));
            configs.add("live.slots.json");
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
