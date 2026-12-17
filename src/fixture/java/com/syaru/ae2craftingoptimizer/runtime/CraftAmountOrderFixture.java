package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.menu.me.crafting.CraftingPlanSummary;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.order.AmountExpression;
import com.syaru.ae2craftingoptimizer.order.AmountText;
import com.syaru.ae2craftingoptimizer.order.BigWire;
import com.syaru.ae2craftingoptimizer.order.OrderAmounts;
import com.syaru.ae2craftingoptimizer.order.PlanEntry;
import com.syaru.ae2craftingoptimizer.order.PlanSummary;
import io.netty.buffer.Unpooled;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.DecimalFormat;
import net.minecraft.network.FriendlyByteBuf;

/**
 * The craft amount screen's orders beyond AE2's int: every notation ACO 1.x and 2.x took parses to the
 * exact BigInteger up to {@code 10^1024} (and nothing past it), the amount crosses the wire unchanged,
 * and a {@code 10^21} order becomes an exact BigInteger plan whose summary keeps every digit while AE2's
 * own summary is saturated.
 */
public final class CraftAmountOrderFixture {
    private static final DecimalFormat FORMAT = AmountExpression.rootFormat();
    private static final BigInteger E21 = BigInteger.TEN.pow(21);
    private static final BigInteger MAX = BigInteger.TEN.pow(1024);

    private CraftAmountOrderFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        notations();
        bounds();
        units();
        wire();
        text();
        plans();
        System.out.println("Craft amount order fixture passed");
    }

    private static BigInteger parse(String text) {
        return AmountExpression.parse(text, FORMAT, 1);
    }

    private static void expect(String text, BigInteger expected) {
        BigInteger actual = parse(text);
        check(expected == null ? actual == null : expected.equals(actual),
                "'" + text.substring(0, Math.min(40, text.length())) + "' parses to " + expected + ", got " + actual);
    }

    private static void notations() {
        expect("10^21", E21);
        expect("1e21", E21);
        expect("1E21", E21);
        expect("1E+21", E21);
        expect("1e+21", E21);
        expect("=10^21", E21);
        expect("=1e21", E21);
        expect(" 10 ^ 21 ", E21);
        expect("1000000000000000000000", E21);
        expect("2.5e3", BigInteger.valueOf(2500));
        expect("25e-1*2", BigInteger.valueOf(5));
        expect("2^70", BigInteger.TWO.pow(70));
        expect("2^63*4", BigInteger.TWO.pow(65));
        expect("9223372036854775808", BigInteger.TWO.pow(63));
        expect("(2+3)*4", BigInteger.valueOf(20));
        expect("2^3^2", BigInteger.valueOf(64));
        expect("-2^2+5", BigInteger.ONE);
        expect("10^2000/10^1000", BigInteger.TEN.pow(1000));
        expect("7/7", BigInteger.ONE);
        expect("2147483647", OrderAmounts.VANILLA_MAX);
        expect("2147483648", OrderAmounts.VANILLA_MAX.add(BigInteger.ONE));
        System.out.println("  notations: 10^21, 1e21, 1E+21, =, ^, * /, ( ), unary -, decimals and exponents");
    }

    private static void bounds() {
        expect("10^1024", MAX);
        expect("1e1024", MAX);
        expect("10^1024+1", null);
        expect("10^1025", null);
        expect("1e1025", null);
        expect("1e99999999", null);
        expect("2^100000", null);
        for (String invalid : new String[] {"", "=", "0", "-1", "1-1", "1.5", "1e-3", "1e", "1e+", "2^-1", "2^0.5",
            "abc", "1)", "((1)", "1 e21", "1/0", "+", "1+", "*2"}) {
            expect(invalid, null);
        }
        expect("1".repeat(AmountExpression.MAX_CHARACTERS + 1), null);
        expect("9".repeat(1024), MAX.subtract(BigInteger.ONE));
        check(OrderAmounts.isOrder(MAX) && !OrderAmounts.isOrder(MAX.add(BigInteger.ONE)), "10^1024 is the last order");
        check(!OrderAmounts.beyondVanilla(OrderAmounts.VANILLA_MAX)
                && OrderAmounts.beyondVanilla(OrderAmounts.VANILLA_MAX.add(BigInteger.ONE)),
                "AE2's int path ends at 2147483647");
        check(OrderAmounts.saturated(E21) == Long.MAX_VALUE && OrderAmounts.saturated(BigInteger.TEN) == 10,
                "AE2's long fields saturate");
        System.out.println("  bounds: (0, 10^1024], whole amounts only, 4096 characters");
    }

    private static void units() {
        check(BigInteger.valueOf(1500).equals(AmountExpression.parse("1.5", FORMAT, 1000)),
                "1.5 buckets are 1500 mB");
        check(BigInteger.ONE.equals(AmountExpression.parse("0.0001", FORMAT, 1000)), "a part of a mB rounds up");
        check(E21.multiply(BigInteger.valueOf(1000)).equals(AmountExpression.parse("1e21", FORMAT, 1000)),
                "10^21 buckets are 10^24 mB");
        check(AmountExpression.parse("10^1024", FORMAT, 1000) == null, "10^1024 buckets exceed 10^1024 mB");
        System.out.println("  units: display units times amountPerUnit, rounded up");
    }

    private static void wire() {
        for (BigInteger value : new BigInteger[] {BigInteger.ZERO, BigInteger.ONE, E21, MAX, MAX.multiply(MAX)}) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            BigWire.write(buffer, value);
            check(value.equals(BigWire.read(buffer)) && buffer.readableBytes() == 0, "wire round trip of " + value);
        }
        FriendlyByteBuf negative = new FriendlyByteBuf(Unpooled.buffer());
        BigWire.write(negative, BigInteger.ONE.negate());
        check(rejected(negative), "a negative amount is rejected");
        FriendlyByteBuf huge = new FriendlyByteBuf(Unpooled.buffer());
        BigWire.write(huge, BigInteger.ONE.shiftLeft(BigWire.MAX_BYTES * 8));
        check(rejected(huge), "an amount past the wire bound is rejected");
        System.out.println("  wire: exact round trip up to 10^2048, negatives and oversize rejected");
    }

    private static boolean rejected(FriendlyByteBuf buffer) {
        try {
            BigWire.read(buffer);
            return false;
        } catch (RuntimeException expected) {
            return true;
        }
    }

    private static void text() {
        check("1,000,000,000,000,000,000,000".equals(AmountText.readable(new BigDecimal(E21))), "10^21 grouped");
        check("1E40".equals(AmountText.readable(new BigDecimal(BigInteger.TEN.pow(40)))), "10^40 as a power");
        check("1E1024".equals(AmountText.readable(new BigDecimal(MAX))), "10^1024 as a power");
        check("1.23E4".equals(AmountText.compact(new BigDecimal(12345))), "a cell's short form");
        check("1.5".equals(AmountText.readable(AmountText.units(BigInteger.valueOf(1500), 1000))), "1500 mB in buckets");
        check(AmountText.exact(MAX).length() == 1025, "the exact text keeps every digit");
        System.out.println("  text: grouped digits, powers of ten past 36 digits, exact digits for the clipboard");
    }

    /** top <- 2 leaf; 5 leaf in stock; {@code 10^21} top is a BigInteger plan, missing all but 5 of 2 * 10^21 leaf. */
    private static void plans() {
        BigWorld world = new BigWorld();
        AEKey top = new BigWorld.Key("top", BigWorld.ITEMS, null, 0, 0);
        AEKey leaf = new BigWorld.Key("leaf", BigWorld.ITEMS, null, 0, 0);
        world.add(new BigWorld.Pattern("top", new GenericStack[] {new GenericStack(top, 1)},
                new BigWorld.Input[] {new BigWorld.Input(new GenericStack[] {new GenericStack(leaf, 1)}, 2, null,
                        false)}));
        world.stock.add(leaf, 5);
        BigInteger amount = parse("10^21");
        BigPlan plan = new BigCalculation(world.service, null, BigStock.of(world.stock), top).run(amount, false,
                400_000);
        check(plan.amount().equals(E21) && !plan.is(BigPlan.LONG_SAFE), "the order is planned whole: " + plan.amount());
        PlanSummary summary = PlanSummary.of(plan);
        check(summary.requested().equals(E21) && summary.what() == top, "the summary keeps the exact request");
        check(summary.simulation() && !PlanSummary.startable(plan), "a plan with missing items cannot start");
        check(summary.bytes().equals(plan.bytes()) && summary.bytes().compareTo(E21) > 0,
                "the exact bytes: " + summary.bytes());
        PlanEntry first = summary.entries().get(0);
        check(first.what() == leaf && first.missing().equals(E21.shiftLeft(1).subtract(BigInteger.valueOf(5)))
                && first.stored().equals(BigInteger.valueOf(5)), "leaf: 5 stored, 2 * 10^21 - 5 missing, first: " + first);
        PlanEntry second = summary.entries().get(1);
        check(second.what() == top && second.craft().equals(E21) && second.missing().signum() == 0,
                "top: 10^21 to craft: " + second);
        CraftingPlanSummary ae2 = summary.toAe2();
        check(ae2.getUsedBytes() == Long.MAX_VALUE && ae2.isSimulation()
                && ae2.getEntries().get(0).getMissingAmount() == Long.MAX_VALUE
                && ae2.getEntries().get(1).getCraftAmount() == Long.MAX_VALUE, "AE2's summary saturates");
        BigPlan small = new BigCalculation(world.service, null, BigStock.of(world.stock), top).run(BigInteger.TWO,
                false, 400_000);
        check(PlanSummary.startable(small) && !PlanSummary.of(small).simulation(), "a complete plan can start");
        System.out.println("  plans: 10^21 -> exact BigInteger plan, bytes " + summary.bytes() + ", "
                + summary.entries().size() + " rows");
    }
}
