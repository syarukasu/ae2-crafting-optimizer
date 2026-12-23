package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Arrays;

/**
 * The plans a mix is made of ({@link RecipeMix}, {@link RecipeBorder}): each plan's items per process, and how many
 * times its stock it needs of each key (a leaf's demand, a key's back slots and seeds, {@link RecipeFlow.Need#alone}).
 * The keys any plan needs are the rows of the master game ({@link RecipeGame}); a plan that needs a key no plan needed
 * before builds the game again over the wider rows. A plan already kept is not kept twice, and a plan that needs no
 * stock at all is the whole mix by itself.
 */
final class RecipeColumns {
    private final int procs;
    private final ObjectArrayList<Column> columns = new ObjectArrayList<>();
    private final int[] row;
    private final IntArrayList nodes = new IntArrayList();
    private RecipeGame game;
    private Column free;

    /** One plan: its processes with items and those items, the keys it needs and how many times their stock. */
    private record Column(int[] procs, double[] items, int[] keys, double[] loads, int hash) {
        boolean same(Column other) {
            return hash == other.hash && Arrays.equals(procs, other.procs) && Arrays.equals(items, other.items)
                    && Arrays.equals(keys, other.keys) && Arrays.equals(loads, other.loads);
        }
    }

    /** The best mix of the plans kept: the most it needs of a key's stock, the keys' weights by node, its shares. */
    record Master(double value, double[] weights, double[] shares) {
    }

    /** The plans of a graph of {@code size} keys and {@code procs} processes, none yet. */
    RecipeColumns(int size, int procs) {
        this.procs = procs;
        this.row = new int[size];
        Arrays.fill(row, -1);
    }

    /**
     * Keeps the plan that made {@code made} (items per process) and needs {@code loads} (times the stock, per node);
     * false where it was kept already.
     */
    boolean add(double[] made, double[] loads) {
        Column column = column(made, loads);
        if (free != null || kept(column)) {
            return false;
        }
        if (column.keys().length == 0) {
            free = column;
            return true;
        }
        columns.add(column);
        if (rows(column) || game == null) {
            build();
        } else {
            game.add(dense(column));
        }
        return true;
    }

    private boolean kept(Column column) {
        for (Column kept : columns) {
            if (kept.same(column)) {
                return true;
            }
        }
        return false;
    }

    private static Column column(double[] made, double[] loads) {
        IntArrayList procs = new IntArrayList();
        IntArrayList keys = new IntArrayList();
        for (int proc = 0; proc < made.length; proc++) {
            if (made[proc] > 0) {
                procs.add(proc);
            }
        }
        for (int node = 0; node < loads.length; node++) {
            if (loads[node] > 0) {
                keys.add(node);
            }
        }
        double[] items = pick(made, procs);
        double[] needs = pick(loads, keys);
        int hash = 31 * Arrays.hashCode(items) + Arrays.hashCode(needs);
        return new Column(procs.toIntArray(), items, keys.toIntArray(), needs, hash);
    }

    private static double[] pick(double[] values, IntArrayList at) {
        double[] picked = new double[at.size()];
        for (int index = 0; index < picked.length; index++) {
            picked[index] = values[at.getInt(index)];
        }
        return picked;
    }

    /** Gives a row to every key {@code column} needs that had none; whether any did. */
    private boolean rows(Column column) {
        boolean wider = false;
        for (int node : column.keys()) {
            if (row[node] < 0) {
                row[node] = nodes.size();
                nodes.add(node);
                wider = true;
            }
        }
        return wider;
    }

    /** The game over every row, every plan kept in it. */
    private void build() {
        game = new RecipeGame(nodes.size());
        for (Column column : columns) {
            game.add(dense(column));
        }
    }

    /** {@code column}'s loads by row. */
    private double[] dense(Column column) {
        double[] loads = new double[nodes.size()];
        for (int at = 0; at < column.keys().length; at++) {
            loads[row[column.keys()[at]]] = column.loads()[at];
        }
        return loads;
    }

    /**
     * The best mix of the plans kept (a plan that needs no stock: that plan alone), after the plans the game found idle
     * leave it ({@link RecipeGame#idle}): a plan that comes back is kept again, so it costs one more round at most.
     */
    Master solve() throws PlanCancelled {
        if (free != null) {
            return new Master(0, new double[row.length], new double[0]);
        }
        for (int gone : game.idle()) {
            columns.remove(gone);
        }
        game.solve();
        double[] byRow = game.weights();
        double[] weights = new double[row.length];
        for (int at = 0; at < byRow.length; at++) {
            weights[nodes.getInt(at)] = byRow[at];
        }
        return new Master(game.value(), weights, game.shares());
    }

    /** What a plan needing {@code loads} (times the stock, per node) costs at the keys' {@code weights}. */
    static double cost(double[] loads, double[] weights) {
        double cost = 0;
        for (int node = 0; node < loads.length; node++) {
            cost += loads[node] * weights[node];
        }
        return cost;
    }

    /** The shares of {@code master}'s mix: its plans' items per process, weighed by their shares. */
    RecipeShares shares(Master master, int[] chosen) {
        double[] made = new double[procs];
        if (free != null) {
            spread(made, free, 1);
            return new RecipeShares(made, chosen);
        }
        for (int at = 0; at < master.shares().length; at++) {
            spread(made, columns.get(at), master.shares()[at]);
        }
        return new RecipeShares(made, chosen);
    }

    /** Adds {@code share} of {@code column}'s items to {@code made}. */
    private static void spread(double[] made, Column column, double share) {
        for (int index = 0; share > 0 && index < column.procs().length; index++) {
            made[column.procs()[index]] += share * column.items()[index];
        }
    }
}
