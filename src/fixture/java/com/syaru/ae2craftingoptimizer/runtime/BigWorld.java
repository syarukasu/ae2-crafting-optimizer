package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.AEKeyFilter;
import appeng.api.config.FuzzyMode;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.inv.NetworkCraftingSimulationState;
import com.syaru.ae2craftingoptimizer.unified.plan.NormalOrders;
import com.syaru.ae2craftingoptimizer.unified.plan.VmPlans;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * A crafting network without a game: keys (plain, unordered variants and range-searchable variants),
 * patterns with substitutes and container items, emitters, stock, and AE2's own
 * {@link CraftingCalculation} run on it synchronously.
 */
public final class BigWorld {
    public static final AEKeyType ITEMS = new Type("big_items", 8);
    static final AEKeyType FLUIDS = new Type("big_fluids", 8000);
    /** The threads that must never ask the crafting service or a pattern input (the planner threads of {@link PlanWorldFixture}). */
    static final Set<Thread> FORBIDDEN = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public final Map<AEKey, List<IPatternDetails>> patterns = new LinkedHashMap<>();
    final Set<AEKey> emitters = new HashSet<>();
    final KeyCounter stock = new KeyCounter();
    private final KeyCounter craftable = new KeyCounter();
    final ICraftingService service = proxy(ICraftingService.class, this::service);

    void add(Pattern pattern) {
        for (GenericStack output : pattern.outputs) {
            patterns.computeIfAbsent(output.what(), k -> new ArrayList<>()).add(pattern);
            craftable.add(output.what(), 1);
        }
    }

    private Object service(Method method, Object[] args) {
        notAsked("the crafting service");
        return switch (method.getName()) {
            case "getCraftingFor" -> patterns.getOrDefault((AEKey) args[0], List.of());
            case "canEmitFor" -> emitters.contains((AEKey) args[0]);
            case "getFuzzyCraftable" -> fuzzyCraftable((AEKey) args[0], (AEKeyFilter) args[1]);
            default -> throw new AssertionError("unexpected crafting service call " + method.getName());
        };
    }

    /** As {@code CraftingService}: the first craftable fuzzy match the filter accepts. */
    private AEKey fuzzyCraftable(AEKey what, AEKeyFilter filter) {
        for (var entry : craftable.findFuzzy(what, FuzzyMode.IGNORE_ALL)) {
            if (filter.matches(entry.getKey())) {
                return entry.getKey();
            }
        }
        return null;
    }

    /** AE2's calculation, run on this thread without pausing. */
    ICraftingPlan ae2(AEKey what, long amount, boolean craftLess) throws ReflectiveOperationException {
        CraftingCalculation calculation = calculation(what, amount, craftLess);
        field(CraftingCalculation.class, "running").setBoolean(calculation, true);
        field(CraftingCalculation.class, "time").setInt(calculation, Integer.MAX_VALUE);
        Method compute = CraftingCalculation.class.getDeclaredMethod("computePlan");
        compute.setAccessible(true);
        try {
            return (ICraftingPlan) compute.invoke(calculation);
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw e;
        }
    }

    /** AE2's calculation of an order on this network as {@code beginCraftingCalculation} makes it, not run yet. */
    CraftingCalculation calculation(AEKey what, long amount, boolean craftLess) throws ReflectiveOperationException {
        IStorageService storage = proxy(IStorageService.class, (m, a) -> {
            throw new AssertionError("storage is not read without an action source");
        });
        IGrid[] grid = new IGrid[1];
        IGridNode node = proxy(IGridNode.class, (m, a) -> grid[0]);
        grid[0] = proxy(IGrid.class, (m, a) -> switch (m.getName()) {
            case "getStorageService" -> storage;
            case "getCraftingService" -> service;
            default -> throw new AssertionError("unexpected grid call " + m.getName());
        });
        ICraftingSimulationRequester requester = proxy(ICraftingSimulationRequester.class,
                (m, a) -> "getGridNode".equals(m.getName()) ? node : null);
        CraftingCalculation calculation = new CraftingCalculation(null, grid[0], requester,
                new GenericStack(what, amount),
                craftLess ? CalculationStrategy.CRAFT_LESS : CalculationStrategy.REPORT_MISSING_ITEMS);
        NetworkCraftingSimulationState network = (NetworkCraftingSimulationState) field(CraftingCalculation.class,
                "networkInv").get(calculation);
        // As NetworkCraftingSimulationState's constructor fills it (AE2 15.4.10): the cached inventory in
        // its own order, one add per positive amount. KeyCounter.addAll would copy the variant maps' slot
        // layout instead, an order AE2 never plans with (Issue #262: seed 1935 under -XX:hashCode=2).
        KeyCounter list = (KeyCounter) field(NetworkCraftingSimulationState.class, "list").get(network);
        for (Object2LongMap.Entry<AEKey> entry : stock) {
            if (entry.getLongValue() > 0) {
                list.add(entry.getKey(), entry.getLongValue());
            }
        }
        return calculation;
    }

    /**
     * An order on this network as {@code beginCraftingCalculation} is asked it (VM orders build their plan on it,
     * {@link VmPlans}): the grid's storage service must not be read, the requester has an action source of its own.
     */
    NormalOrders.Request request(AEKey what, long amount) {
        IStorageService storage = proxy(IStorageService.class, (m, a) -> {
            throw new AssertionError("a VM plan's calculation reads no storage");
        });
        IGrid[] grid = new IGrid[1];
        IGridNode node = proxy(IGridNode.class, (m, a) -> grid[0]);
        grid[0] = proxy(IGrid.class, (m, a) -> switch (m.getName()) {
            case "getStorageService" -> storage;
            case "getCraftingService" -> service;
            default -> throw new AssertionError("unexpected grid call " + m.getName());
        });
        ICraftingSimulationRequester requester = proxy(ICraftingSimulationRequester.class,
                (m, a) -> "getGridNode".equals(m.getName()) ? node : source());
        return new NormalOrders.Request(grid[0], null, requester, new GenericStack(what, amount));
    }

    private static appeng.api.networking.security.IActionSource source() {
        return proxy(appeng.api.networking.security.IActionSource.class, (m, a) -> java.util.Optional.empty());
    }

    /** The VM's plan of an order on this network as AE2's ({@link VmPlans}), asked with or without crafting less. */
    appeng.crafting.CraftingPlan built(AEKey what, long amount, boolean craftLess,
            com.syaru.ae2craftingoptimizer.big.BigPlan plan) {
        return VmPlans.build(request(what, amount),
                craftLess ? CalculationStrategy.CRAFT_LESS : CalculationStrategy.REPORT_MISSING_ITEMS, plan);
    }

    /**
     * An order's calculation on this network whose own run throws {@code failure}, as AE2's tree recursion may throw a
     * {@code StackOverflowError} (Part A of 3.0.2: the order's future must end, not hang).
     */
    CraftingCalculation failing(AEKey what, Error failure) {
        return calculation(what, () -> {
            throw failure;
        });
    }

    /** An AE2 calculation of {@code what} whose run is {@code run}. */
    CraftingCalculation calculation(AEKey what, java.util.function.Supplier<ICraftingPlan> run) {
        IGrid[] grid = new IGrid[1];
        IStorageService storage = proxy(IStorageService.class, (m, a) -> null);
        grid[0] = proxy(IGrid.class, (m, a) -> "getStorageService".equals(m.getName()) ? storage : service);
        ICraftingSimulationRequester requester = proxy(ICraftingSimulationRequester.class, (m, a) -> null);
        return new CraftingCalculation(null, grid[0], requester, new GenericStack(what, 1),
                CalculationStrategy.REPORT_MISSING_ITEMS) {
            @Override
            public ICraftingPlan run() {
                return run.get();
            }
        };
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    public interface Handler {
        Object call(Method method, Object[] args);
    }

    public static <T> T proxy(Class<T> type, Handler handler) {
        InvocationHandler invocation = (self, method, args) -> switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(self);
            case "equals" -> self == args[0];
            case "toString" -> type.getSimpleName();
            default -> handler.call(method, args);
        };
        return type.cast(Proxy.newProxyInstance(BigWorld.class.getClassLoader(), new Class<?>[] {type}, invocation));
    }

    /** Fails when a {@link #FORBIDDEN} thread asks. */
    static void notAsked(String what) {
        if (FORBIDDEN.contains(Thread.currentThread())) {
            throw new AssertionError(what + " asked from the planner thread");
        }
    }

    /** A pattern input: its substitutes, multiplier, container item and whether variants are accepted. */
    public record Input(GenericStack[] possible, long multiplier, AEKey remaining, boolean variants)
            implements IPatternDetails.IInput {
        @Override
        public GenericStack[] getPossibleInputs() {
            return possible;
        }

        @Override
        public long getMultiplier() {
            return multiplier;
        }

        @Override
        public boolean isValid(AEKey key, Level level) {
            notAsked("isValid");
            for (GenericStack stack : possible) {
                if (stack.what() == key || variants && stack.what().getPrimaryKey() == key.getPrimaryKey()) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public AEKey getRemainingKey(AEKey template) {
            notAsked("getRemainingKey");
            return remaining;
        }
    }

    public static final class Pattern implements IPatternDetails {
        final String name;
        final GenericStack[] outputs;
        final Input[] inputs;

        public Pattern(String name, GenericStack[] outputs, Input[] inputs) {
            this.name = name;
            this.outputs = outputs;
            this.inputs = inputs;
        }

        @Override
        public AEItemKey getDefinition() {
            return null;
        }

        @Override
        public IInput[] getInputs() {
            return inputs;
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

    private static final class Type extends AEKeyType {
        private final int perByte;

        Type(String name, int perByte) {
            super(ResourceLocation.tryBuild("aco_fixture", name), Key.class, Component.literal(name));
            this.perByte = perByte;
        }

        @Override
        public int getAmountPerByte() {
            return perByte;
        }

        @Override
        public AEKey readFromPacket(FriendlyByteBuf input) {
            throw new AssertionError("never serialized");
        }

        @Override
        public AEKey loadKeyFromTag(CompoundTag tag) {
            throw new AssertionError("never serialized");
        }
    }

    /**
     * A key of a family: keys of one family share their primary key, and so are fuzzy variants of each
     * other; {@code range > 0} makes the family range-searchable (AE2's sorted variant map).
     */
    public static final class Key extends AEKey {
        private final String name;
        private final AEKeyType type;
        private final Object family;
        private final int value;
        private final int range;

        public Key(String name, AEKeyType type, Object family, int value, int range) {
            this.name = name;
            this.type = type;
            this.family = family == null ? this : family;
            this.value = value;
            this.range = range;
        }

        @Override
        public Object getPrimaryKey() {
            return family;
        }

        @Override
        public int getFuzzySearchValue() {
            return value;
        }

        @Override
        public int getFuzzySearchMaxValue() {
            return range;
        }

        @Override
        public AEKey dropSecondary() {
            return this;
        }

        @Override
        public AEKeyType getType() {
            return type;
        }

        @Override
        public CompoundTag toTag() {
            throw unexpected();
        }

        @Override
        public ResourceLocation getId() {
            throw unexpected();
        }

        @Override
        public void writeToPacket(FriendlyByteBuf buffer) {
            throw unexpected();
        }

        @Override
        protected Component computeDisplayName() {
            return Component.literal(name);
        }

        @Override
        public void addDrops(long amount, List<ItemStack> drops, Level level, BlockPos pos) {
            throw unexpected();
        }

        @Override
        public String toString() {
            return name;
        }

        private AssertionError unexpected() {
            return new AssertionError("fixture key " + name + " supports identity and type only");
        }
    }
}
