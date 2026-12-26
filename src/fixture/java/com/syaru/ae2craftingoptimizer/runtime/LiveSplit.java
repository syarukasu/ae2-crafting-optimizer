package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.google.gson.internal.UnsafeAllocator;
import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.cover.CoverBehavior;
import com.gregtechceu.gtceu.api.machine.MachineCoverContainer;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank;
import com.gregtechceu.gtceu.api.transfer.fluid.CustomFluidTank;
import com.gregtechceu.gtceu.api.transfer.fluid.IFluidHandlerModifiable;
import com.syaru.ae2craftingoptimizer.runtime.bulk.BulkPort;
import com.syaru.ae2craftingoptimizer.runtime.bulk.PatternProviderPorts;
import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallReason;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.LiveRegistry;

/**
 * AE2's own pattern provider beside a hatch with GTCEu's own tanks. A craft with more of a fluid than one tank holds: AE2
 * alone fills one tank and keeps the rest for good; with ACO it goes in whole, into several tanks, or waits with nothing
 * put in and nothing left over. Every craft that fits a tank, and one no number of tanks holds, is pushed with ACO as
 * without: the lines of the two runs are compared ({@code LiveFixture}).
 */
public final class LiveSplit {
    static {
        // The fluids below are read from the game's registries.
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
    }

    private static final BlockPos POS = new BlockPos(5, 64, -7);
    private static final int TANK = 64_000;
    private static final AEFluidKey WATER = AEFluidKey.of(Fluids.WATER);
    private static final AEFluidKey LAVA = AEFluidKey.of(Fluids.LAVA);
    private static final AEKey STONE = AEItemKey.of(Items.STONE);
    private static final AEKey DIRT = AEItemKey.of(Items.DIRT);
    private static final AEKey MADE = AEItemKey.of(Items.DIAMOND);

    private LiveSplit() {
    }

    public static void main(String[] args) throws Exception {
        fluids();
        boolean aco = Arrays.asList(args).contains("aco");
        ordinary();
        alone(aco);
        if (aco) {
            wholeOrNotYet();
            besideOthers();
            itemsToo();
            leftToGtceu();
            order();
        }
    }

    /** Forge's fluid registry, which a fluid stack asks for its fluid. */
    private static void fluids() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) field.get(null);
        Field registry = ForgeRegistries.class.getDeclaredField("FLUIDS");
        LiveRegistry<Fluid> fluids = LiveRegistry.of(List.of(Fluids.WATER, Fluids.LAVA),
                fluid -> fluid.builtInRegistryHolder().key().location(), Fluid::builtInRegistryHolder);
        unsafe.putObject(unsafe.staticFieldBase(registry), unsafe.staticFieldOffset(registry), fluids);
    }

    /** A pattern of {@code inputs} for one diamond. */
    private record Recipe(GenericStack... inputs) implements IPatternDetails {
        @Override
        public AEItemKey getDefinition() {
            return AEItemKey.of(Items.PAPER);
        }

        @Override
        public IInput[] getInputs() {
            return Arrays.stream(inputs).map(Slot::new).toArray(IInput[]::new);
        }

        @Override
        public GenericStack[] getOutputs() {
            return new GenericStack[] {new GenericStack(MADE, 1)};
        }

        KeyCounter[] counters() {
            return Arrays.stream(inputs).map(input -> {
                KeyCounter counter = new KeyCounter();
                counter.add(input.what(), input.amount());
                return counter;
            }).toArray(KeyCounter[]::new);
        }
    }

    private record Slot(GenericStack stack) implements IPatternDetails.IInput {
        @Override
        public GenericStack[] getPossibleInputs() {
            return new GenericStack[] {new GenericStack(stack.what(), 1)};
        }

        @Override
        public long getMultiplier() {
            return stack.amount();
        }

        @Override
        public boolean isValid(AEKey input, Level level) {
            return stack.what().equals(input);
        }

        @Override
        public AEKey getRemainingKey(AEKey template) {
            return null;
        }
    }

    private static Recipe recipe(Object... what) {
        GenericStack[] inputs = new GenericStack[what.length / 2];
        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = new GenericStack((AEKey) what[2 * i], ((Number) what[2 * i + 1]).longValue());
        }
        return new Recipe(inputs);
    }

    /** GTCEu's machine as far as a push asks it: its traits and its covers. */
    private static final class Hatch extends MetaMachine {
        private List<MachineTrait> held;
        private Covers covers;

        private Hatch() {
            super(null);
        }

        @Override
        public void attachTraits(MachineTrait trait) {
            held.add(trait);
        }

        @Override
        public List<MachineTrait> getTraits() {
            return held;
        }

        @Override
        public MachineCoverContainer getCoverContainer() {
            return covers;
        }
    }

    private static final class Covers extends MachineCoverContainer {
        private CoverBehavior cover;

        private Covers() {
            super(null);
        }

        @Override
        public CoverBehavior getCoverAtSide(Direction side) {
            return cover;
        }
    }

    /** The hatch's block, with GTCEu's own fluid handler over its tanks. */
    private static final class Block extends MetaMachineBlockEntity {
        private Hatch hatch;
        private IItemHandler items;

        private Block() {
            super(null, null, null);
        }

        @Override
        public MetaMachine getMetaMachine() {
            return hatch;
        }

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> capability, Direction side) {
            if (capability == ForgeCapabilities.ITEM_HANDLER && items != null) {
                return LazyOptional.of(() -> items).cast();
            }
            return LazyOptional.empty();
        }
    }

    /** AE2's adapter of the block: a fluid through the handler's fill, an item slot by slot. */
    private record Adapter(Block block) implements PatternProviderTarget {
        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            if (what instanceof AEFluidKey fluid) {
                return block.hatch.getFluidHandlerCap(LiveProviders.SIDE.getOpposite(), true).fill(fluid.toStack((int) amount),
                        mode == Actionable.SIMULATE ? IFluidHandler.FluidAction.SIMULATE : IFluidHandler.FluidAction.EXECUTE);
            }
            ItemStack rest = ((AEItemKey) what).toStack((int) amount);
            for (int slot = 0; block.items != null && slot < block.items.getSlots(); slot++) {
                rest = block.items.insertItem(slot, rest, mode == Actionable.SIMULATE);
            }
            return amount - rest.getCount();
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> inputs) {
            return false;
        }
    }

    /** A provider below a hatch of {@code count} tanks. */
    private static final class Place {
        final Block block = make(Block.class);
        final CustomFluidTank[] tanks;
        final LiveProviders.Provider provider;

        Place(LiveWorld world, int count, IPatternDetails pattern) throws Exception {
            block.hatch = make(Hatch.class);
            block.hatch.held = new ArrayList<>();
            block.hatch.covers = make(Covers.class);
            tanks = new NotifiableFluidTank(block.hatch, count, TANK, IO.IN).getStorages();
            LiveProviders providers = new LiveProviders(world);
            providers.beside(block);
            provider = providers.over(POS, pattern, new Adapter(block));
        }

        PatternProviderLogic logic() {
            return provider.logic();
        }

        boolean push(Recipe recipe) {
            return logic().pushPattern(recipe, recipe.counters());
        }

        void holds(int... amounts) {
            for (int i = 0; i < amounts.length; i++) {
                tanks[i].setFluid(amounts[i] == 0 ? FluidStack.EMPTY : WATER.toStack(amounts[i]));
            }
        }

        String state() throws Exception {
            StringBuilder state = new StringBuilder();
            for (CustomFluidTank tank : tanks) {
                state.append(tank.getFluid().getFluid() == Fluids.LAVA ? "lava " : "").append(tank.getFluidAmount()).append(' ');
            }
            for (int slot = 0; block.items != null && slot < block.items.getSlots(); slot++) {
                state.append(block.items.getStackInSlot(slot)).append(' ');
            }
            return state + "| kept " + LiveProviders.kept(logic());
        }

        /** What the machine's recipe takes, tank after tank ({@code handleRecipeInner}); whether it was all there. */
        boolean craft(int water) {
            int there = 0;
            for (CustomFluidTank tank : tanks) {
                there += tank.getFluidAmount();
            }
            int rest = there < water ? 0 : water;
            for (CustomFluidTank tank : tanks) {
                rest -= tank.drain(rest, IFluidHandler.FluidAction.EXECUTE).getAmount();
            }
            return there >= water;
        }
    }

    private static Place place(int count, Recipe recipe) throws Exception {
        return new Place(new LiveWorld(), count, recipe);
    }

    /** Crafts that fit a tank each, or that all the tanks together do not hold, while a machine takes from the tanks. */
    private static void ordinary() throws Exception {
        Random random = new Random(20_261_227L);
        for (int c = 0; c < 400; c++) {
            int count = 1 + random.nextInt(9);
            boolean tooMuch = random.nextInt(5) == 0;
            int water = tooMuch ? count * TANK + 1 + random.nextInt(TANK) : 1 + random.nextInt(TANK);
            Recipe recipe = random.nextBoolean() ? recipe(WATER, water) : recipe(WATER, water, LAVA, 1 + random.nextInt(TANK));
            Place place = place(count, recipe);
            StringBuilder course = new StringBuilder();
            for (int turn = 0; turn < 12; turn++) {
                course.append(place.push(recipe) ? "+ " : "- ").append(place.state()).append("; ");
                place.tanks[random.nextInt(count)].drain(random.nextInt(TANK), IFluidHandler.FluidAction.EXECUTE);
                LiveProviders.send(place.logic());
            }
            System.out.println("LIVE ordinary " + c + " " + count + " tanks " + Arrays.toString(recipe.inputs()) + ": " + course);
        }
    }

    /** The case of the issue: 200,000 into four tanks of 64,000. */
    private static void alone(boolean aco) throws Exception {
        Recipe recipe = recipe(WATER, 200_000);
        Place place = place(4, recipe);
        check(place.push(recipe), "pushed");
        for (int i = 0; i < 20; i++) {
            LiveProviders.send(place.logic());
        }
        String state = place.state();
        check(state.equals(aco ? "64000 64000 64000 8000 | kept 0" : "64000 0 0 0 | kept 136000"),
                (aco ? "with ACO" : "AE2 alone") + ": " + state);
        check(place.craft(200_000) == aco, "the machine starts with ACO alone");
    }

    private static void wholeOrNotYet() throws Exception {
        Recipe recipe = recipe(WATER, 200_000);
        Place place = place(4, recipe);
        check(place.push(recipe) && !place.push(recipe) && place.state().equals("64000 64000 64000 8000 | kept 0"),
                "the second waits: " + place.state());
        place.holds(0, 0, 50_000, 0);
        check(place.push(recipe), "14,000 beside and three empty tanks: " + place.state());
        place.holds(64_000, 0, 0, 0);
        String before = place.state();
        check(!place.push(recipe) && place.state().equals(before), "192,000 free: nothing goes in, nothing is kept: " + place.state());
        place.holds(0, 0, 0, 0);
        check(place.push(recipe) && place.craft(200_000) && place.push(recipe), "again once it is empty: " + place.state());
        for (int amount : new int[] {TANK + 1, 2 * TANK, 4 * TANK}) {
            Recipe other = recipe(WATER, amount);
            Place fresh = place(4, other);
            check(fresh.push(other) && fresh.craft(amount) && fresh.state().endsWith("kept 0"), amount + ": " + fresh.state());
        }
    }

    /** Two fluids share the tanks: each has its own, or neither goes in. */
    private static void besideOthers() throws Exception {
        Recipe recipe = recipe(WATER, 150_000, LAVA, 64_000);
        Place place = place(4, recipe);
        check(place.push(recipe) && place.state().equals("64000 64000 22000 lava 64000 | kept 0"), "beside: " + place.state());
        Recipe turned = recipe(LAVA, 64_000, WATER, 150_000);
        Place other = place(4, turned);
        check(other.push(turned) && other.state().equals("lava 64000 64000 64000 22000 | kept 0"), "turned: " + other.state());
        Place taken = place(4, recipe);
        taken.tanks[1].setFluid(LAVA.toStack(1));
        check(!taken.push(recipe) && taken.state().equals("0 lava 1 0 0 | kept 0"), "a tank too few: " + taken.state());
        Recipe over = recipe(WATER, 200_000, LAVA, 64_000);
        Place full = place(4, over);
        check(full.push(over) && full.state().equals("64000 lava 64000 0 0 | kept 136000"),
                "more than all the tanks hold, as AE2 pushes it: " + full.state());
    }

    /** Items go in beside the fluid, all of them or none. */
    private static void itemsToo() throws Exception {
        Recipe recipe = recipe(STONE, 70, WATER, 100_000, DIRT, 1);
        Place place = place(4, recipe);
        place.block.items = new ItemStackHandler(3);
        check(place.push(recipe) && place.state().startsWith("64000 36000 0 0 64 stone 6 stone 1 dirt"), "with items: "
                + place.state());
        Place narrow = place(4, recipe);
        narrow.block.items = new ItemStackHandler(2);
        check(!narrow.push(recipe) && narrow.state().startsWith("0 0 0 0 0 air 0 air | kept 0"),
                "each item alone fits, both do not: " + narrow.state());
    }

    /** One tank, a cover on the face, a face for outputs: GTCEu's own fill alone, as without ACO. */
    private static void leftToGtceu() throws Exception {
        Recipe recipe = recipe(WATER, 200_000);
        Place one = place(1, recipe);
        check(one.push(recipe) && one.state().equals("64000 | kept 136000"), "one tank: " + one.state());
        Place covered = place(4, recipe);
        covered.block.hatch.covers.cover = make(Pass.class);
        check(covered.push(recipe) && covered.state().equals("64000 0 0 0 | kept 136000"), "a cover: " + covered.state());
        Place two = place(4, recipe);
        new NotifiableFluidTank(two.block.hatch, 2, TANK, IO.IN);
        check(two.push(recipe) && two.state().startsWith("64000 0 0 0 |"), "two inputs: " + two.state());
    }

    /** A cover that lets everything through. */
    private static final class Pass extends CoverBehavior {
        private Pass() {
            super(null, null, null);
        }

        @Override
        public IFluidHandlerModifiable getFluidHandlerCap(IFluidHandlerModifiable all) {
            return all;
        }
    }
    /** An order on ACO's engine: each craft whole, none kept back, the batch lane not taken, the wait told as a full machine. */
    private static void order() throws Exception {
        Recipe recipe = recipe(WATER, 200_000);
        LiveWorld world = new LiveWorld();
        Place place = new Place(world, 4, recipe);
        CraftingCPUCluster cpu = world.cpu(3);
        world.stock.put(WATER, 1_000_000L);
        BulkPort port = (BulkPort) place.logic();
        check(!PatternProviderPorts.pushable(port.aco$bulkTargets(1L), recipe)
                && PatternProviderPorts.pushable(port.aco$bulkTargets(1L), recipe(WATER, 64_000)), "such a craft alone leaves the batch");
        world.service.onServerEndTick();
        check(world.submit(LiveWorld.plan(MADE, 5, Map.of(WATER, 1_000_000L), Map.of(recipe, 5L)), null, cpu).successful(),
                "submitted");
        int made = 0;
        for (int tick = 0; tick < 200 && cpu.isBusy(); tick++) {
            world.tick();
            check(place.state().endsWith("kept 0"), "tick " + tick + ": " + place.state());
            if (tick % 10 == 5) {
                var stalls = AcoV5.api().diagnoseGrid(world.grid);
                check(made >= 4 || stalls.get(0).reason() == AcoStallReason.TARGET_FULL, "full until the machine is done: " + stalls);
                if (place.craft(200_000)) {
                    made++;
                    world.machine.add(new GenericStack(MADE, 1));
                }
            }
        }
        check(made == 5 && !cpu.isBusy() && world.stock(MADE) == 5 && world.stock(WATER) == 0,
                "five made: " + made + ", " + world.stock + ", " + place.state());
    }

    private static <T> T make(Class<T> type) {
        try {
            return UnsafeAllocator.INSTANCE.newInstance(type);
        } catch (Exception failed) {
            throw new AssertionError(failed);
        }
    }

    private static void check(boolean holds, String what) {
        if (!holds) {
            throw new AssertionError(what);
        }
    }
}
