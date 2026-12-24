package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.Arrays;

/**
 * The master problem of the border's column generation ({@link RecipeBorder}), solved exactly: the mix {@code λ} of the
 * plans kept (plan {@code v} needing {@code a[v][j]} times the stock of key {@code j}) whose most needed stock
 * {@code t = max_j Σ_v λ_v a[v][j]} is least, the value of the game between plans and keys. Solved as the covering
 * program {@code min Σ_j x_j}, {@code Σ_j a[v][j] x_j ≥ 1} per plan, of value {@code 1/t}: the keys' weights are
 * {@code x t}, the shares its dual. A new plan is one more row in the current basis (its surplus basic), which stays
 * dual feasible, so the dual simplex goes on from it: the row furthest below zero leaves, and after as many pivots as
 * the program has columns, Bland's rule, which never cycles; should rounding still keep it going, a solve stops after
 * {@value #PIVOTS} pivots per column (far past any solve), the basis dual feasible as ever. A plan idle for
 * {@value #IDLE} solves leaves the game ({@link #idle}), so the tableau stays the size of the plans that matter.
 */
final class RecipeGame {
    private static final double EPS = 1e-11;
    private static final int IDLE = 16;
    private static final int ROOM = 32;
    private static final int PIVOTS = 1024;
    private final int keys;
    private Table table;
    private int count;

    /** The tableau: per row its coefficients, value and basic variable; per plan the solves it has been idle. */
    private record Table(double[][] rows, double[] rhs, double[] reduced, int[] basic, int[] idle) {
        Table(int keys, int room) {
            this(new double[room][keys + room], new double[room], new double[keys + room], new int[room], new int[room]);
        }
    }

    RecipeGame(int keys) {
        this.keys = keys;
        this.table = new Table(keys, ROOM);
        Arrays.fill(table.reduced(), 0, keys, 1);
    }

    /** Adds a plan needing {@code loads[j]} times the stock of key {@code j} (some positive), written in the basis. */
    void add(double[] loads) {
        if (count == table.rows().length) {
            grow();
        }
        double[] row = table.rows()[count];
        Arrays.fill(row, 0);
        for (int key = 0; key < keys; key++) {
            row[key] = -loads[key];
        }
        double value = -1;
        for (int at = 0; at < count; at++) {
            int basic = table.basic()[at];
            double factor = basic < keys ? -loads[basic] : 0;
            value -= factor * table.rhs()[at];
            subtract(row, table.rows()[at], factor, keys + count);
        }
        row[keys + count] = 1;
        table.rhs()[count] = value;
        table.basic()[count] = keys + count;
        table.idle()[count] = 0;
        count++;
    }

    /** {@code row} less {@code factor} times {@code other}, over {@code width} columns. */
    private static void subtract(double[] row, double[] other, double factor, int width) {
        if (factor == 0) {
            return;
        }
        for (int column = 0; column < width; column++) {
            row[column] -= factor * other[column];
        }
    }

    /** Twice the room, the surplus columns kept where they were. */
    private void grow() {
        Table grown = new Table(keys, table.rows().length * 2);
        for (int at = 0; at < count; at++) {
            System.arraycopy(table.rows()[at], 0, grown.rows()[at], 0, keys + count);
        }
        System.arraycopy(table.rhs(), 0, grown.rhs(), 0, count);
        System.arraycopy(table.reduced(), 0, grown.reduced(), 0, keys + count);
        System.arraycopy(table.basic(), 0, grown.basic(), 0, count);
        System.arraycopy(table.idle(), 0, grown.idle(), 0, count);
        table = grown;
    }

    /** Pivots until every plan's row is covered (or the pivots run out), then counts the plans' idle solves. */
    void solve() throws PlanCancelled {
        int pivots = 0;
        long most = (long) PIVOTS * (keys + count);
        int leave = leaving(false);
        int enter = leave < 0 ? -1 : entering(table.rows()[leave]);
        while (enter >= 0 && pivots < most) {
            PlanCancelled.check();
            pivot(leave, enter);
            pivots++;
            leave = leaving(pivots > keys + count);
            enter = leave < 0 ? -1 : entering(table.rows()[leave]);
        }
        idled();
    }

    /** Per plan, one more idle solve where its surplus is basic (the mix needs it at no share), else none. */
    private void idled() {
        boolean[] slack = new boolean[count];
        for (int at = 0; at < count; at++) {
            int basic = table.basic()[at];
            if (basic >= keys) {
                slack[basic - keys] = true;
            }
        }
        for (int plan = 0; plan < count; plan++) {
            table.idle()[plan] = slack[plan] ? table.idle()[plan] + 1 : 0;
        }
    }

    /** The row furthest below zero (with {@code bland}: of the least basic variable), or -1. */
    private int leaving(boolean bland) {
        int leave = -1;
        double[] rhs = table.rhs();
        int[] basic = table.basic();
        for (int at = 0; at < count; at++) {
            boolean before = leave < 0 || (bland ? basic[at] < basic[leave] : rhs[at] < rhs[leave]);
            if (rhs[at] < -EPS && before) {
                leave = at;
            }
        }
        return leave;
    }

    /** The column of the least {@code reduced / -row} below zero in {@code row}, a reduced cost below zero as 0. */
    private int entering(double[] row) {
        int enter = -1;
        double best = Double.POSITIVE_INFINITY;
        double[] reduced = table.reduced();
        for (int column = 0; column < keys + count; column++) {
            if (row[column] < -EPS) {
                double ratio = Math.max(0, reduced[column]) / -row[column];
                if (enter < 0 || ratio < best - EPS * Math.max(1, best)) {
                    best = ratio;
                    enter = column;
                }
            }
        }
        return enter;
    }

    private void pivot(int leave, int enter) {
        double[][] rows = table.rows();
        double[] row = rows[leave];
        double scale = row[enter];
        int width = keys + count;
        for (int column = 0; column < width; column++) {
            row[column] /= scale;
        }
        double[] rhs = table.rhs();
        rhs[leave] /= scale;
        for (int at = 0; at < count; at++) {
            double factor = at == leave ? 0 : rows[at][enter];
            rhs[at] -= factor * rhs[leave];
            subtract(rows[at], row, factor, width);
        }
        subtract(table.reduced(), row, table.reduced()[enter], width);
        table.basic()[leave] = enter;
    }

    /**
     * Takes out every plan that has been idle (its surplus basic: the mix needs it at no share) for {@value #IDLE}
     * solves in a row: the row holding its surplus and the surplus's column go (no other row holds that column, its
     * variable being basic), so the other plans' rows are as they were. The positions, in the order plans were added,
     * of those taken out, last first.
     */
    IntArrayList idle() {
        IntArrayList out = new IntArrayList();
        for (int plan = count - 1; plan >= 0; plan--) {
            int at = row(keys + plan);
            if (at >= 0 && table.idle()[plan] >= IDLE) {
                remove(at, plan);
                out.add(plan);
            }
        }
        return out;
    }

    /** The row whose basic variable is {@code column}, or -1. */
    private int row(int column) {
        for (int at = 0; at < count; at++) {
            if (table.basic()[at] == column) {
                return at;
            }
        }
        return -1;
    }

    /** Takes out row {@code gone}, whose basic variable is the surplus of {@code plan}, and that surplus's column. */
    private void remove(int gone, int plan) {
        int column = keys + plan;
        int width = keys + count;
        double[][] rows = table.rows();
        double[] cut = rows[gone];
        System.arraycopy(rows, gone + 1, rows, gone, count - gone - 1);
        rows[count - 1] = cut;
        for (int at = 0; at < count - 1; at++) {
            System.arraycopy(rows[at], column + 1, rows[at], column, width - column - 1);
            rows[at][width - 1] = 0;
        }
        double[] reduced = table.reduced();
        System.arraycopy(reduced, column + 1, reduced, column, width - column - 1);
        reduced[width - 1] = 0;
        System.arraycopy(table.rhs(), gone + 1, table.rhs(), gone, count - gone - 1);
        System.arraycopy(table.idle(), plan + 1, table.idle(), plan, count - plan - 1);
        int[] basic = table.basic();
        System.arraycopy(basic, gone + 1, basic, gone, count - gone - 1);
        for (int at = 0; at < count - 1; at++) {
            basic[at] = basic[at] > column ? basic[at] - 1 : basic[at];
        }
        count--;
    }

    /** The value of the game: the least share of the most needed stock a mix of the plans needs. */
    double value() {
        double total = 0;
        for (int at = 0; at < count; at++) {
            total += table.basic()[at] < keys ? table.rhs()[at] : 0;
        }
        return total > 0 ? 1 / total : Double.POSITIVE_INFINITY;
    }

    /** The keys' weights, summing to one: what each key's stock is worth to a plan, per share of it. */
    double[] weights() {
        double[] weights = new double[keys];
        double value = value();
        for (int at = 0; at < count; at++) {
            if (table.basic()[at] < keys) {
                weights[table.basic()[at]] = Math.max(0, table.rhs()[at]) * value;
            }
        }
        return weights;
    }

    /** The plans' shares of the best mix, summing to one, in the order the plans in the game were added. */
    double[] shares() {
        double[] shares = new double[count];
        double value = value();
        for (int plan = 0; plan < count; plan++) {
            shares[plan] = Math.max(0, table.reduced()[keys + plan]) * value;
        }
        return shares;
    }
}
