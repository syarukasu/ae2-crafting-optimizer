package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * Tools that a craft leaves worn (a saw, a hammer): planned for as many crafts as each lasts, as AE2's own calculation goes on
 * with the worn one, whatever patterns share it, and every plan runs to its end.
 */
public final class ToolPlanFixture {
    private static final int SEEDS = 20_000;
    /** A wear of 1 and 2 in turn. */
    private static final int UNEVEN = 9;
    private static final int BOTH = 0;
    private static final int NEITHER = 1;
    private static final int ONLY_ACO = 2;
    private static final int ONLY_AE2 = 3;
    private static final int STUCK = 4;
    private final BigWorld world = new BigWorld();
    private final Map<String, AEKey> keys = new HashMap<>();
    private final Map<String, Integer> most = new HashMap<>();

    private ToolPlanFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        lasting();
        real();
        uneven();
        choice();
        shared();
        given();
        huge();
        random();
        System.out.println("Tool plan fixture passed");
    }

    /** One slot: a key, or tools any of which it takes, each craft wearing them by {@code wear}. */
    private record Slot(ToolPlanFixture net, AEKey[] keys, long count, int wear) implements IPatternDetails.IInput {
        @Override
        public GenericStack[] getPossibleInputs() {
            return Arrays.stream(keys).map(key -> new GenericStack(key, 1)).toArray(GenericStack[]::new);
        }

        @Override
        public long getMultiplier() {
            return count;
        }

        @Override
        public boolean isValid(AEKey key, Level level) {
            return Arrays.stream(keys).anyMatch(own -> own == key || wear > 0 && own.getPrimaryKey().equals(key.getPrimaryKey()));
        }

        @Override
        public AEKey getRemainingKey(AEKey key) {
            int now = key.getFuzzySearchValue();
            int worn = now + (wear == UNEVEN ? 1 + now % 3 % 2 : wear);
            return wear == 0 || worn >= key.getFuzzySearchMaxValue() ? null : net.tool((String) key.getPrimaryKey(), worn);
        }
    }

    private record Recipe(String name, GenericStack[] outputs, Slot[] inputs) implements IPatternDetails {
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

    static ToolPlanFixture empty() {
        return new ToolPlanFixture();
    }

    KeyCounter stock() {
        return world.stock;
    }

    List<IPatternDetails> patterns() {
        return world.patterns.values().stream().flatMap(List::stream).toList();
    }

    /** Tools {@code name} that break at {@code damage}. */
    void tools(String name, int damage) {
        most.put(name, damage);
    }

    AEKey key(String name) {
        return keys.computeIfAbsent(name, made -> new BigWorld.Key(made, BigWorld.ITEMS, null, keys.size(), 0));
    }

    AEKey tool(String name, int damage) {
        return keys.computeIfAbsent(name + "#" + damage,
                made -> new BigWorld.Key(made, BigWorld.ITEMS, name.intern(), damage, most.get(name)));
    }

    /** {@code 2log saw|axe*1>plank}: 2 log and a saw or an axe, worn by 1, make a plank. */
    void recipe(String text) {
        String[] sides = text.split(">");
        Slot[] slots = Arrays.stream(sides[0].split(" ")).map(this::slot).toArray(Slot[]::new);
        AEKey made = most.containsKey(sides[1]) ? tool(sides[1], 0) : key(sides[1]);
        world.patterns.computeIfAbsent(made, ignored -> new ArrayList<>())
                .add(new Recipe(text, new GenericStack[] {new GenericStack(made, 1)}, slots));
    }

    private Slot slot(String text) {
        int star = text.indexOf('*');
        if (star < 0) {
            return new Slot(this, new AEKey[] {key(text.substring(1))}, text.charAt(0) - '0', 0);
        }
        AEKey[] tools = Arrays.stream(text.substring(0, star).split("\\|")).map(name -> tool(name, 0)).toArray(AEKey[]::new);
        return new Slot(this, tools, 1, Integer.parseInt(text.substring(star + 1)));
    }

    private BigPlan plan(AEKey what, BigInteger amount) {
        return new BigCalculation(world.service, null, BigStock.of(world.stock), what).run(amount, false);
    }

    /** A tool of 1 to 300 uses, in stock whole and worn: exactly as many crafts as they last. */
    private static void lasting() throws ReflectiveOperationException {
        for (int uses : new int[] {1, 2, 5, 31, 32, 33, 34, 36, 64, 299, 300}) {
            for (int wear = 1; wear <= 3; wear++) {
                ToolPlanFixture net = new ToolPlanFixture();
                net.most.put("saw", uses);
                net.recipe("1log saw*" + wear + ">plank");
                net.world.stock.add(net.key("log"), 10_000);
                net.world.stock.add(net.tool("saw", 0), 3);
                net.world.stock.add(net.tool("saw", uses / 2), 2);
                long whole = 3L * ((uses + wear - 1) / wear) + 2L * ((uses - uses / 2 + wear - 1) / wear);
                BigPlan plan = net.plan(net.key("plank"), BigInteger.valueOf(whole));
                check(!plan.is(BigPlan.SIMULATION), uses + " by " + wear + " x" + whole + " lacks " + plan.items().missing().entries()
                        + ", took " + plan.items().used().entries());
                check(net.plan(net.key("plank"), BigInteger.valueOf(whole + 1)).is(BigPlan.SIMULATION), "no more: " + uses);
                check(!net.world.ae2(net.key("plank"), whole, false).simulation()
                        && net.world.ae2(net.key("plank"), whole + 1, false).simulation(), "as AE2: " + uses);
            }
        }
    }

    /** An item of 250 damage that breaks where its item says, a use later, or long before. */
    private static void real() {
        AEKey log = AEItemKey.of(Items.OAK_LOG);
        AEKey plank = AEItemKey.of(Items.OAK_PLANKS);
        AEKey saw = AEItemKey.of(Items.IRON_PICKAXE);
        for (int[] tool : new int[][] {{250, 250}, {251, 251}, {240, 32}}) {
            BigWorld world = new BigWorld();
            IPatternDetails.IInput wood = new BigWorld.Input(new GenericStack[] {new GenericStack(log, 1)}, 1, null, false);
            IPatternDetails.IInput wears = BigWorld.proxy(IPatternDetails.IInput.class, (m, a) -> switch (m.getName()) {
                case "getPossibleInputs" -> new GenericStack[] {new GenericStack(saw, 1)};
                case "getMultiplier" -> 1L;
                case "isValid" -> ((AEKey) a[0]).getPrimaryKey() == saw.getPrimaryKey();
                default -> {
                    ItemStack worn = ((AEItemKey) a[0]).toStack();
                    worn.setDamageValue(worn.getDamageValue() + 1);
                    yield worn.getDamageValue() < tool[0] ? AEItemKey.of(worn) : null;
                }
            });
            IPatternDetails recipe = BigWorld.proxy(IPatternDetails.class, (m, a) -> switch (m.getName()) {
                case "getInputs" -> new IPatternDetails.IInput[] {wood, wears};
                case "getOutputs" -> new GenericStack[] {new GenericStack(plank, 1)};
                default -> null;
            });
            world.patterns.put(plank, List.of(recipe));
            world.stock.add(log, 10_000);
            world.stock.add(saw, 2);
            for (int more = 0; more < 2; more++) {
                BigPlan plan = new BigCalculation(world.service, null, BigStock.of(world.stock), plank)
                        .run(BigInteger.valueOf(2L * tool[1] + more), false);
                check(plan.is(BigPlan.SIMULATION) == (more > 0), "a pickaxe of " + tool[0] + " uses counts for " + tool[1]);
            }
        }
    }

    /** A tool that wears by 1 and 2 in turn is asked use by use. */
    private static void uneven() {
        ToolPlanFixture net = new ToolPlanFixture();
        net.most.put("saw", 20);
        net.recipe("1log saw*" + UNEVEN + ">plank");
        net.world.stock.add(net.key("log"), 100);
        net.world.stock.add(net.tool("saw", 0), 1);
        check(!net.plan(net.key("plank"), BigInteger.valueOf(14)).is(BigPlan.SIMULATION), "0 1 3 4 6 ... 18 19: 14 uses");
        check(net.plan(net.key("plank"), BigInteger.valueOf(15)).is(BigPlan.SIMULATION), "and no more");
        net.most.put("axe", 100);
        net.recipe("1log axe*" + UNEVEN + ">stick");
        net.world.stock.add(net.tool("axe", 0), 1);
        check(!net.plan(net.key("stick"), BigInteger.valueOf(32)).is(BigPlan.SIMULATION), "of 67 uses those asked count");
        check(net.plan(net.key("stick"), BigInteger.valueOf(68)).is(BigPlan.SIMULATION), "never more than it has");
    }

    /** Two ways to make a plank, each with a tool of 5 uses: ten planks take both, and are not said to be impossible. */
    private static void choice() throws ReflectiveOperationException {
        ToolPlanFixture net = new ToolPlanFixture();
        net.most.putAll(Map.of("saw", 5, "axe", 5));
        net.recipe("1log saw*1>plank");
        net.recipe("1log axe*1>plank");
        net.recipe("1plank>top");
        net.world.stock.add(net.key("log"), 100);
        net.world.stock.add(net.tool("saw", 0), 1);
        net.world.stock.add(net.tool("axe", 0), 1);
        for (int more = 0; more < 2; more++) {
            boolean lacks = net.plan(net.key("top"), BigInteger.valueOf(10 + more)).is(BigPlan.SIMULATION);
            check(lacks == net.world.ae2(net.key("top"), 10 + more, false).simulation() && lacks == more > 0, "10 planks: " + lacks);
        }
        BigPlan less = new BigCalculation(net.world.service, null, BigStock.of(net.world.stock), net.key("top"))
                .run(BigInteger.valueOf(15), true);
        long ae2 = net.world.ae2(net.key("top"), 15, true).finalOutput().amount();
        check(ae2 == 10 && less.amount().longValueExact() == 10, "of 15 as many as the tools make: " + less.amount() + ", AE2 " + ae2);
    }

    /** One file of 70 uses is enough for two recipes, whether it is a slot's first choice or its second. */
    private static void shared() throws ReflectiveOperationException {
        for (String plank : new String[] {"1log file*1>plank", "1log saw|file*1>plank"}) {
            for (String stick : new String[] {"2plank file*1>stick", "2plank saw|file*1>stick"}) {
                shared(plank, stick, 0);
                shared(plank, stick, 1, 69);
            }
        }
    }

    private static void shared(String plank, String stick, int... worn) throws ReflectiveOperationException {
        ToolPlanFixture net = new ToolPlanFixture();
        net.most.putAll(Map.of("file", 70, "saw", 3));
        net.recipe(plank);
        net.recipe(stick);
        net.world.stock.add(net.key("log"), 1_000);
        for (int damage : worn) {
            net.world.stock.add(net.tool("file", damage), 1);
        }
        BigPlan plan = net.plan(net.key("stick"), BigInteger.valueOf(23));
        check(!net.world.ae2(net.key("stick"), 23, false).simulation(), "AE2 makes 23 sticks of 46 planks");
        check(!plan.is(BigPlan.SIMULATION), plank + ", " + stick + " lacks " + plan.items().missing().entries());
        check(net.plan(net.key("stick"), BigInteger.valueOf(24)).is(BigPlan.SIMULATION), "72 uses of 70");
    }

    /** A recipe that takes a saw worn once gets those another gives back only where they are not worn on. */
    private static void given() throws ReflectiveOperationException {
        ToolPlanFixture net = new ToolPlanFixture();
        net.most.put("saw", 2);
        net.recipe("1log saw*1>plank");
        Slot worn = new Slot(net, new AEKey[] {net.tool("saw", 1)}, 1, 0);
        AEKey top = net.key("top");
        net.world.patterns.put(top, List.of(new Recipe("worn saw>top", new GenericStack[] {new GenericStack(top, 1)},
                new Slot[] {net.slot("1plank"), worn})));
        net.world.stock.add(net.key("log"), 10);
        net.world.stock.add(net.tool("saw", 0), 1);
        check(net.world.ae2(top, 2, false).simulation() && net.plan(top, BigInteger.TWO).is(BigPlan.SIMULATION), "one saw, one top");
    }

    /** 10^20 planks, a saw of 1,000 uses each made with a hammer of 50: 10^17 saws, 2 * 10^15 hammers. */
    private static void huge() {
        ToolPlanFixture net = new ToolPlanFixture();
        net.most.put("saw", 1_000);
        net.most.put("hammer", 50);
        net.recipe("1log saw*1>plank");
        net.recipe("2iron hammer*1>saw");
        net.recipe("5iron>hammer");
        BigInteger planks = BigInteger.TEN.pow(20);
        BigPlan plan = net.plan(net.key("plank"), planks);
        BigInteger iron = plan.items().missing().get(net.key("iron"));
        check(iron.equals(BigInteger.TEN.pow(17).multiply(BigInteger.TWO).add(BigInteger.TEN.pow(16))), "iron " + iron);
        System.out.println("  10^20 crafts wear out 10^17 saws, made by 2 * 10^15 hammers");
    }

    /**
     * Random recipes that share tools, each tool worn the same by every recipe: every plan runs to its end, and only an order
     * whose slot could take a tool made for another is AE2's alone. Of tools worn unevenly (every eighth network) a plan may
     * leave a job a tool short of its last use, as AE2's.
     */
    private static void random() throws ReflectiveOperationException {
        int[] counts = new int[5];
        for (int seed = 0; seed < SEEDS; seed++) {
            Random random = new Random(seed);
            boolean even = seed % 8 != 7;
            ToolPlanFixture net = new ToolPlanFixture();
            String text = net.fill(random, even);
            long amount = 1 + random.nextInt(40);
            boolean ae2 = !net.world.ae2(net.key("top"), amount, false).simulation();
            BigPlan plan = net.plan(net.key("top"), BigInteger.valueOf(amount));
            boolean aco = plan.known() && !plan.is(BigPlan.SIMULATION);
            String stuck = aco ? PlanExecution.check(plan, plan.what(), plan.amount()) : null;
            check(stuck == null || !even, "seed " + seed + " top x" + amount + ": " + text + ": " + stuck);
            counts[ae2 ? aco ? BOTH : ONLY_AE2 : aco ? ONLY_ACO : NEITHER]++;
            counts[STUCK] += stuck == null ? 0 : 1;
        }
        System.out.println("  random tools: both " + counts[BOTH] + ", neither " + counts[NEITHER] + ", only ACO " + counts[ONLY_ACO]
                + ", only AE2 " + counts[ONLY_AE2] + ", stuck where worn unevenly " + counts[STUCK]);
        check(counts[BOTH] > SEEDS / 5 && counts[ONLY_AE2] * 50 < counts[BOTH] && counts[STUCK] * 200 < counts[BOTH], "too many");
    }

    /** One to three tools, some made (at times with another), and three recipes in a row that share them. */
    String fill(Random random, boolean even) {
        String[] tools = {"saw", "hammer", "file"};
        int[] wears = random.ints(tools.length, 1, 3).toArray();
        List<String> recipes = new ArrayList<>();
        for (int i = 0; i < tools.length; i++) {
            most.put(tools[i], random.nextInt(8) == 0 ? 40 + random.nextInt(60) : 1 + random.nextInt(9));
            if (random.nextInt(3) == 0) {
                String with = i > 0 && random.nextBoolean() ? " " + tools[i - 1] + "*" + wears[i - 1] : "";
                recipes.add((1 + random.nextInt(3)) + "iron" + with + ">" + tools[i]);
            }
        }
        String[] row = {"log", "plank", "stick", "top"};
        for (int i = 1; i < row.length; i++) {
            int tool = random.nextInt(tools.length);
            int other = random.nextInt(tools.length);
            boolean either = random.nextInt(4) == 0 && other != tool && wears[other] == wears[tool];
            int wear = even ? wears[tool] : 1 + random.nextInt(2);
            String use = " " + tools[tool] + (either ? "|" + tools[other] : "") + "*" + wear;
            recipes.add((1 + random.nextInt(2)) + row[i - 1] + (random.nextInt(4) > 0 ? use : "") + ">" + row[i]);
        }
        recipes.forEach(this::recipe);
        world.stock.add(key("log"), 50 + random.nextInt(400));
        world.stock.add(key("iron"), random.nextInt(40));
        StringBuilder stock = new StringBuilder();
        for (String tool : tools) {
            for (int i = random.nextInt(4); i > 0; i--) {
                AEKey held = tool(tool, random.nextBoolean() ? 0 : random.nextInt(most.get(tool)));
                long count = 1 + random.nextInt(4);
                world.stock.add(held, count);
                stock.append(' ').append(held).append('=').append(count);
            }
        }
        return recipes + " last " + most + " iron " + world.stock.get(key("iron")) + " log " + world.stock.get(key("log")) + stock;
    }
}