package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.CpuWaitingHost;
import com.syaru.ae2craftingoptimizer.api.InsertVersioned;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import com.syaru.ae2craftingoptimizer.api.TaskState;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

/**
 * One crafting CPU and its providers, driven like AE2 15.4.10: {@code tickCraftingLogic} calls
 * {@code executeCrafting} while it pushes and operations remain, and {@code executeCrafting} follows
 * the bytecode of {@code CraftingCpuLogic} (task walk, extraction, provider round robin with the busy
 * and energy checks, push, outputs and containers into waitingFor, re-extraction, reinjection).
 * In ACO mode the hooks are called where the mixins inject: pass start, task {@code next()},
 * extraction HEAD and RETURN, reinjection bracket, push RETURN true, pass RETURN.
 */
final class CpuWorld {
    final boolean aco;
    final Inventory inventory = new Inventory();
    final ListCraftingInventory waitingFor = new ListCraftingInventory(key -> { });
    final LinkedHashMap<IPatternDetails, Task> tasks = new LinkedHashMap<>();
    /** The job's task map as the CPU sees it: ACO wraps {@link #tasks} in place on the first pass. */
    Map<IPatternDetails, ?> taskView = tasks;
    /** {@code getProviders} calls of the task loop and of {@code machines$inputs}-like wrappers. */
    int providerLookups;
    final Map<IPatternDetails, RoundRobin> providers = new HashMap<>();
    final List<Provider> allProviders = new ArrayList<>();
    final Energy energy = new Energy();
    final List<Integer> opsPerTick = new ArrayList<>();
    final TaskGate gate;
    final CpuPushGuard pushGuard = new CpuPushGuard();
    private final Cpu cpu = new Cpu();
    long tick;
    int passes;
    private int patterns;
    int extractionAttempts;
    /** Extraction attempts per task pattern (those that reached AE2's extraction code). */
    final Map<IPatternDetails, Integer> extractionsByTask = new HashMap<>();

    CpuWorld(boolean aco) {
        this.aco = aco;
        this.gate = new TaskGate(this::classify);
    }

    /** {@link Lanes#classify} without the mixin-only preconditions; the sink is AE2's adapter path. */
    private DispatchLane classify(Object provider, IPatternDetails details) {
        FlatPattern flat = FlatPatterns.build(details);
        return flat != FlatPattern.NONE && provider instanceof Provider plain && !plain.isBusy()
                ? new DispatchLane.FastBatch(flat, new AdapterSink(plain, plain.machine, plain.side, plain.position))
                : DispatchLane.SLOW;
    }

    Pattern pattern(GenericStack[] outputs, Input... inputs) {
        return new Pattern("pattern" + patterns++, inputs, outputs);
    }

    void task(Pattern pattern, long count, Provider... targets) {
        tasks.put(pattern, new Task(count));
        RoundRobin list = new RoundRobin();
        for (Provider provider : targets) {
            list.add(provider);
        }
        providers.put(pattern, list);
    }

    Provider provider(long position) {
        return provider(position, new Machine());
    }

    /** A provider facing {@code machine}; two providers may face the same machine. */
    Provider provider(long position, Machine machine) {
        Provider provider = new Provider(position, machine);
        allProviders.add(provider);
        return provider;
    }

    /** {@code tickCraftingLogic}: operations are spent until a pass pushes nothing. */
    void tick(int operations) {
        tick++;
        int remaining = operations;
        while (remaining > 0) {
            int pushed = executeCrafting(remaining);
            if (pushed <= 0) {
                break;
            }
            remaining -= pushed;
        }
        if (aco) {
            gate.tickEnd();
        }
        opsPerTick.add(operations - remaining);
    }

    /**
     * AE2's {@code executeCrafting} as compiled, with the ACO hooks where the mixins put them: the HEAD
     * inject (gate, push guard) and the RETURN inject; {@code maxPatterns} is AE2's own. The task loop's
     * {@code next()} and the provider's {@code pushPattern} call are not redirected.
     */
    int executeCrafting(int maxPatterns) {
        passes++;
        if (aco) {
            gate.begin(cpu, inventory, providers::get, tick);
            pushGuard.begin(maxPatterns, tick);
        }
        int pushed = 0;
        Iterator<? extends Map.Entry<IPatternDetails, ?>> it = taskView.entrySet().iterator();
        outer:
        while (it.hasNext()) {
            Map.Entry<IPatternDetails, ?> entry = it.next();
            Task task = (Task) entry.getValue();
            if (task.value <= 0) {
                it.remove();
                continue;
            }
            Pattern details = (Pattern) entry.getKey();
            KeyCounter outputs = new KeyCounter();
            KeyCounter containers = new KeyCounter();
            KeyCounter[] inputs = extract(details, outputs, containers);
            providerLookups++;
            Iterator<Provider> candidates = providers.get(details).iterator();
            while (candidates.hasNext()) {
                Provider provider = candidates.next();
                if (inputs == null) {
                    break;
                }
                if (provider.isBusy()) {
                    continue;
                }
                double power = power(inputs);
                if (energy.extractAEPower(power, Actionable.SIMULATE, PowerMultiplier.CONFIG) < power - 0.01) {
                    break;
                }
                if (provider.pushPattern(details, inputs)) {
                    energy.extractAEPower(power, Actionable.MODULATE, PowerMultiplier.CONFIG);
                    pushed++;
                    for (Object2LongMap.Entry<AEKey> output : outputs) {
                        waitingFor.insert(output.getKey(), output.getLongValue(), Actionable.MODULATE);
                    }
                    for (Object2LongMap.Entry<AEKey> container : containers) {
                        waitingFor.insert(container.getKey(), container.getLongValue(), Actionable.MODULATE);
                    }
                    task.value--;
                    if (task.value <= 0) {
                        it.remove();
                        continue outer;
                    }
                    if (pushed == maxPatterns) {
                        return finish(pushed);
                    }
                    outputs.reset();
                    containers.reset();
                    inputs = extract(details, outputs, containers);
                }
            }
            if (inputs != null) {
                reinject(inputs);
            }
        }
        return finish(pushed);
    }

    private int finish(int pushed) {
        if (!aco) {
            return pushed;
        }
        return pushed + BatchExecutor.finishPass(gate, pushGuard, pushed, energy);
    }

    /** {@code CraftingCpuHelper.extractPatternInputs}: all inputs or nothing (taken ones reinjected). */
    private KeyCounter[] extract(Pattern details, KeyCounter outputs, KeyCounter containers) {
        if (aco && PassContext.skipExtraction(inventory, details)) {
            return null;
        }
        extractionAttempts++;
        extractionsByTask.merge(details, 1, Integer::sum);
        KeyCounter[] taken = new KeyCounter[details.inputs.length];
        boolean complete = true;
        for (int i = 0; i < taken.length && complete; i++) {
            Input input = details.inputs[i];
            long wanted = input.stack.amount() * input.multiplier;
            long got = inventory.extract(input.stack.what(), wanted, Actionable.MODULATE);
            taken[i] = new KeyCounter();
            if (got > 0) {
                taken[i].add(input.stack.what(), got);
            }
            complete = got == wanted;
            if (complete && input.remaining != null) {
                containers.add(input.remaining, wanted);
            }
        }
        if (!complete) {
            reinject(taken);
            taken = null;
        } else {
            for (GenericStack output : details.outputs) {
                outputs.add(output.what(), output.amount());
            }
        }
        if (aco) {
            PassContext.onExtracted(inventory, details, taken == null);
        }
        return taken;
    }

    private void reinject(KeyCounter[] inputs) {
        PassContext.reinjecting(inventory);
        for (KeyCounter slot : inputs) {
            if (slot != null) {
                for (Object2LongMap.Entry<AEKey> row : slot) {
                    inventory.insert(row.getKey(), row.getLongValue(), Actionable.MODULATE);
                }
            }
        }
        PassContext.reinjecting(null);
    }

    private static double power(KeyCounter[] inputs) {
        double sum = 0;
        for (KeyCounter slot : inputs) {
            for (Object2LongMap.Entry<AEKey> row : slot) {
                sum += (double) row.getLongValue() / row.getKey().getAmountPerOperation();
            }
        }
        return sum;
    }

    /** Everything observable after the run, for the A/B comparison. */
    Map<String, Object> state() {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("inventory", FixtureSupport.snapshot(inventory.list));
        state.put("waitingFor", FixtureSupport.snapshot(waitingFor.list));
        Map<String, Long> remaining = new LinkedHashMap<>();
        tasks.forEach((pattern, task) -> remaining.put(pattern.toString(), task.value));
        state.put("tasks", remaining);
        state.put("ops", opsPerTick);
        for (Provider provider : allProviders) {
            state.put("machine@" + provider.position, new HashMap<>(provider.machine.contents));
            state.put("sendList@" + provider.position, new HashMap<>(provider.sendList));
            state.put("firstTouch@" + provider.position, provider.machine.firstTouch);
        }
        Map<String, Integer> cursors = new LinkedHashMap<>();
        providers.forEach((pattern, list) -> cursors.put(pattern.toString(), list.cursor));
        state.put("cursors", cursors);
        state.put("energy", Math.round(energy.stored * 1e6) / 1e6);
        return state;
    }

    static void assertSame(CpuWorld vanilla, CpuWorld batched, String scenario) {
        Map<String, Object> expected = vanilla.state();
        Map<String, Object> actual = batched.state();
        check(expected.equals(actual), scenario + ": ACO differs from AE2\n  AE2: " + expected + "\n  ACO: " + actual);
    }

    record Input(GenericStack stack, long multiplier, AEKey remaining) {
    }

    /** A processing pattern as AE2 encodes it: one candidate per slot, amount as multiplier. */
    static final class Pattern implements IPatternDetails {
        final Input[] inputs;
        final GenericStack[] outputs;
        private final String name;

        Pattern(String name, Input[] inputs, GenericStack[] outputs) {
            this.name = name;
            this.inputs = inputs;
            this.outputs = outputs;
        }

        @Override
        public AEItemKey getDefinition() {
            return null;
        }

        @Override
        public IInput[] getInputs() {
            IInput[] result = new IInput[inputs.length];
            for (int i = 0; i < inputs.length; i++) {
                Input input = inputs[i];
                result[i] = new IInput() {
                    @Override
                    public GenericStack[] getPossibleInputs() {
                        return new GenericStack[] {input.stack};
                    }

                    @Override
                    public long getMultiplier() {
                        return input.multiplier;
                    }

                    @Override
                    public boolean isValid(AEKey key, Level level) {
                        return key == input.stack.what();
                    }

                    @Override
                    public AEKey getRemainingKey(AEKey key) {
                        return input.remaining;
                    }
                };
            }
            return result;
        }

        @Override
        public GenericStack[] getOutputs() {
            return outputs;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static final class Task implements TaskState {
        long value;
        long failedVersion;
        long failedTick;
        long dormantTick;

        Task(long value) {
            this.value = value;
        }

        @Override
        public long aco$value() {
            return value;
        }

        @Override
        public void aco$consume(long copies) {
            value -= copies;
        }

        @Override
        public long aco$failedVersion() {
            return failedVersion;
        }

        @Override
        public long aco$failedTick() {
            return failedTick;
        }

        @Override
        public void aco$markFailed(long versionPlusOne, long at) {
            failedVersion = versionPlusOne;
            failedTick = at;
        }

        @Override
        public long aco$dormantTick() {
            return dormantTick;
        }

        @Override
        public void aco$markDormant(long tickPlusOne) {
            dormantTick = tickPlusOne;
        }
    }

    /** The CPU inventory with the insert version of the ListCraftingInventory mixin. */
    static final class Inventory extends ListCraftingInventory implements InsertVersioned {
        private long version;

        Inventory() {
            super(key -> { });
        }

        @Override
        public void insert(AEKey what, long amount, Actionable mode) {
            version += PassContext.versionStep(this, amount, mode);
            super.insert(what, amount, mode);
        }

        @Override
        public long aco$insertVersion() {
            return version;
        }
    }

    /** {@code NetworkCraftingProviders.CraftingProviderList}: a persistent cycle, limited to one round. */
    static final class RoundRobin implements Iterable<Provider> {
        final List<Provider> list = new ArrayList<>();
        int cursor;

        void add(Provider provider) {
            list.add(provider);
        }

        @Override
        public Iterator<Provider> iterator() {
            return new Iterator<>() {
                private int left = list.size();

                @Override
                public boolean hasNext() {
                    return left > 0;
                }

                @Override
                public Provider next() {
                    left--;
                    Provider provider = list.get(cursor);
                    cursor = (cursor + 1) % list.size();
                    return provider;
                }
            };
        }
    }

    /** A machine behind one provider face: capacity per key, recorded MODULATE inserts. */
    static final class Machine implements PatternProviderTarget {
        final Object2LongOpenHashMap<AEKey> contents = new Object2LongOpenHashMap<>();
        final Map<AEKey, Long> capacity = new HashMap<>();
        final List<AEKey> firstTouch = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        long defaultCapacity = Long.MAX_VALUE / 4;

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            long room = capacity.getOrDefault(what, defaultCapacity) - contents.getLong(what);
            long inserted = Math.max(0, Math.min(amount, room));
            if (mode == Actionable.MODULATE && inserted > 0) {
                contents.addTo(what, inserted);
                events.add(what + "x" + inserted);
                if (!firstTouch.contains(what)) {
                    firstTouch.add(what);
                }
            }
            return inserted;
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> inputs) {
            return false;
        }
    }

    /**
     * A pattern provider pushing into one machine like {@code PatternProviderLogic.pushPattern}: every
     * input must be accepted by a SIMULATE insert, the MODULATE remainder goes to the send list, and a
     * non-empty send list makes the provider busy.
     */
    final class Provider implements ProviderAccess, ICraftingProvider {
        final Machine machine;
        final Object2LongOpenHashMap<AEKey> sendList = new Object2LongOpenHashMap<>();
        final long position;
        final Direction side = Direction.NORTH;
        Direction sendDirection;
        RuntimeException failure;
        int pushCalls;

        Provider(long position, Machine machine) {
            this.position = position;
            this.machine = machine;
        }

        @Override
        public boolean isBusy() {
            return !sendList.isEmpty();
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of();
        }

        /** {@code PatternProviderLogic.pushPattern} with the HEAD and RETURN injects of the push mixin. */
        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            if (aco && PassContext.refuses(this, details)) {
                return false;
            }
            pushCalls++;
            boolean pushed = push(inputs);
            if (aco && pushed) {
                PassContext.onPushed(this, details);
            } else if (aco) {
                PassContext.onRefused(this, details);
            }
            return pushed;
        }

        private boolean push(KeyCounter[] inputs) {
            if (failure != null) {
                throw failure;
            }
            for (KeyCounter slot : inputs) {
                for (Object2LongMap.Entry<AEKey> row : slot) {
                    if (machine.insert(row.getKey(), row.getLongValue(), Actionable.SIMULATE) == 0) {
                        return false;
                    }
                }
            }
            for (KeyCounter slot : inputs) {
                for (Object2LongMap.Entry<AEKey> row : slot) {
                    long inserted = machine.insert(row.getKey(), row.getLongValue(), Actionable.MODULATE);
                    if (inserted < row.getLongValue()) {
                        aco$appendToSendList(row.getKey(), row.getLongValue() - inserted);
                    }
                }
            }
            sendDirection = side;
            flush();
            return true;
        }

        /**
         * {@code sendStacksOut}, the provider's tick: the send list is flushed when the machine has room.
         * As in AE2 a non-empty send list without a side is a broken provider state and throws.
         */
        void flush() {
            if (sendDirection == null) {
                if (!sendList.isEmpty()) {
                    throw new IllegalStateException("Invalid pattern provider state, this is a bug.");
                }
                return;
            }
            for (AEKey key : new ArrayList<>(sendList.keySet())) {
                long left = sendList.getLong(key) - machine.insert(key, sendList.getLong(key), Actionable.MODULATE);
                if (left == 0) {
                    sendList.removeLong(key);
                } else {
                    sendList.put(key, left);
                }
            }
            if (sendList.isEmpty()) {
                sendDirection = null;
            }
        }

        @Override
        public Set<Direction> aco$activeSides() {
            throw new AssertionError("the fixture classifies lanes itself");
        }

        @Override
        public PatternProviderTarget aco$findAdapter(Direction side) {
            throw new AssertionError("the fixture classifies lanes itself");
        }

        @Override
        public void aco$appendToSendList(AEKey what, long amount) {
            sendList.addTo(what, amount);
        }

        @Override
        public PatternProviderLogicHost aco$host() {
            throw new AssertionError("the fixture classifies lanes itself");
        }

        @Override
        public boolean aco$sendsPending() {
            return isBusy();
        }

        @Override
        public Direction aco$sendDirection() {
            return sendDirection;
        }

        @Override
        public void aco$setSendDirection(Direction direction) {
            sendDirection = direction;
        }
    }

    final class Cpu implements CpuWaitingHost, JobAccess {
        private final CpuWaiting waiting = new CpuWaiting();

        @Override
        public CpuWaiting aco$cpuWaiting() {
            return waiting;
        }

        @Override
        public boolean aco$hasJob() {
            return true;
        }

        @Override
        public Object aco$job() {
            return this;
        }

        @Override
        public ListCraftingInventory aco$waitingFor() {
            return waitingFor;
        }

        @Override
        public Map<IPatternDetails, ?> aco$tasks() {
            return taskView;
        }

        @Override
        public void aco$tasks(Map<IPatternDetails, ?> view) {
            taskView = view;
        }

        @Override
        public long aco$remainingAmount() {
            return 0;
        }

        @Override
        public appeng.crafting.CraftingLink aco$link() {
            return null;
        }
    }

    /** Grid energy: SIMULATE answers what MODULATE would take. */
    static final class Energy implements IEnergyService {
        double stored = 1e9;

        @Override
        public double extractAEPower(double amount, Actionable mode, PowerMultiplier multiplier) {
            double taken = Math.min(stored, amount);
            if (mode == Actionable.MODULATE) {
                stored -= taken;
            }
            return taken;
        }

        @Override
        public double getIdlePowerUsage() {
            return 0;
        }

        @Override
        public double getChannelPowerUsage() {
            return 0;
        }

        @Override
        public double getAvgPowerUsage() {
            return 0;
        }

        @Override
        public double getAvgPowerInjection() {
            return 0;
        }

        @Override
        public boolean isNetworkPowered() {
            return true;
        }

        @Override
        public double injectPower(double amount, Actionable mode) {
            return amount;
        }

        @Override
        public double getStoredPower() {
            return stored;
        }

        @Override
        public double getMaxStoredPower() {
            return stored;
        }

        @Override
        public double getEnergyDemand(double amount) {
            return 0;
        }
    }
}
