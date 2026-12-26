package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.plan.UnifiedPlanner;
import com.syaru.ae2craftingoptimizer.unified.returns.GridLookup;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoApiVersion;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import java.math.BigInteger;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.network.chat.Component;

/**
 * {@code /aco order <pos> <item> <amount>} plans an amount up to {@code 10^1024} off the server thread
 * and runs it as one v3 job on the CPU of the grid at {@code pos} AE2 would pick for the player who asks
 * (an idle AE2 CPU, or a quantum computer beside its other jobs); {@code /aco orders <pos>} lists the
 * grid's jobs (v3 and AE2's own); {@code /aco cancel <pos>} cancels the grid's v3 jobs and
 * {@code /aco cancel <pos> <job>} one job of either kind; {@code /aco stuck <pos>} and {@code /aco stuck <pos> <job>} say
 * why the grid's v3 jobs, or one of them, do not go on ({@link StuckReport}).
 */
public final class UnifiedCommand {
    private static final String POS = "pos";
    private static final String JOB = "job";

    private UnifiedCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext context) {
        dispatcher.register(Commands.literal("aco").requires(source -> source.hasPermission(2))
                .then(Commands.literal("order").then(Commands.argument(POS, BlockPosArgument.blockPos())
                        .then(Commands.argument("item", ItemArgument.item(context))
                                .then(Commands.argument("amount", StringArgumentType.word())
                                        .executes(UnifiedCommand::order)))))
                .then(Commands.literal("orders").then(Commands.argument(POS, BlockPosArgument.blockPos())
                        .executes(UnifiedCommand::list)))
                .then(Commands.literal("stuck").then(Commands.argument(POS, BlockPosArgument.blockPos())
                        .executes(UnifiedCommand::stuck)
                        .then(Commands.argument(JOB, UuidArgument.uuid()).executes(UnifiedCommand::stuckOne))))
                .then(Commands.literal("cancel").then(Commands.argument(POS, BlockPosArgument.blockPos())
                        .executes(UnifiedCommand::cancelAll)
                        .then(Commands.argument(JOB, UuidArgument.uuid()).executes(UnifiedCommand::cancelOne)))));
    }

    private static int order(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        BigInteger amount = amount(StringArgumentType.getString(context, "amount"));
        if (amount == null) {
            return fail(context.getSource(), "amount must be a positive integer up to 10^1024");
        }
        IGrid grid = grid(context);
        if (grid == null) {
            return fail(context.getSource(), "no grid at that position");
        }
        AEKey what = AEItemKey.of(ItemArgument.getItem(context, "item").getItem());
        CommandSourceStack source = context.getSource();
        UnifiedPlanner.calculate(grid, what, amount).whenCompleteAsync(
                (plan, error) -> submit(source, grid, plan), source.getServer());
        source.sendSuccess(() -> Component.literal("planning " + amount + " x " + what), false);
        return 1;
    }

    /** Server thread: submits the finished plan, or says why not. */
    private static void submit(CommandSourceStack source, IGrid grid, BigPlan plan) {
        String problem = problem(plan);
        UnifiedPlan unified = problem == null ? convert(plan) : null;
        if (unified == null) {
            fail(source, problem != null ? problem : "rejected: " + AcoSubmitResult.Status.AMOUNT_EXCEEDS_LIMIT);
            return;
        }
        if (!unified.isComplete()) {
            fail(source, "missing items: " + plan.items().missing().entries().size() + " kind(s), nothing submitted");
            return;
        }
        report(source, plan, UnifiedSubmit.submit(grid, unified, -1, asker(source), RuntimeHost.now()));
    }

    private static IActionSource asker(CommandSourceStack source) {
        return source.getPlayer() == null ? IActionSource.empty() : IActionSource.ofPlayer(source.getPlayer());
    }

    private static String problem(BigPlan plan) {
        if (plan == null) {
            return "planning failed";
        }
        return plan.known() ? null : "the plan was cancelled or kept going stale";
    }

    /** The plan over v3 ids, or null when an amount is beyond {@code 10^1024}. */
    private static UnifiedPlan convert(BigPlan plan) {
        try {
            return UnifiedPlanner.convert(plan);
        } catch (ArithmeticException | IllegalArgumentException e) {
            return null;
        }
    }

    private static void report(CommandSourceStack source, BigPlan plan, AcoSubmitResult result) {
        if (result.isAccepted()) {
            String message = "job " + result.jobIdOrNull() + ": " + plan.amount() + " x " + plan.what();
            source.sendSuccess(() -> Component.literal(message), true);
        } else {
            fail(source, "rejected: " + result.status());
        }
    }

    private static int list(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        IGrid grid = grid(context);
        if (grid == null) {
            return fail(context.getSource(), "no grid at that position");
        }
        int count = 0;
        for (AcoJobSnapshot job : AcoV5.api().snapshotGrid(grid)) {
            String line = job.jobId() + " cpu " + job.cpuSlotId() + ": " + job.remainingAmount() + " of "
                    + job.totalAmount() + " x " + AcoV5.keyOf(job.targetKeyId()) + ", " + job.elapsedTicks() + " ticks";
            context.getSource().sendSuccess(() -> Component.literal(line), false);
            count++;
        }
        int total = count;
        context.getSource().sendSuccess(() -> Component.literal(total + " job(s)"), false);
        return total;
    }

    private static int stuck(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        IGrid grid = grid(context);
        return grid == null ? fail(context.getSource(), "no grid at that position")
                : StuckReport.grid(AcoV5.api().diagnoseGrid(grid), line(context.getSource()));
    }

    private static int stuckOne(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        IGrid grid = grid(context);
        return grid == null ? fail(context.getSource(), "no grid at that position")
                : StuckReport.job(AcoV5.api().diagnoseJob(grid, UuidArgument.getUuid(context, JOB)), line(context.getSource()));
    }

    private static Consumer<Component> line(CommandSourceStack source) {
        return line -> source.sendSuccess(() -> line, false);
    }

    private static int cancelAll(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        IGrid grid = grid(context);
        if (grid == null) {
            return fail(context.getSource(), "no grid at that position");
        }
        int cancelled = 0;
        for (UnifiedHost host : UnifiedSubmit.hosts(grid)) {
            cancelled += UnifiedJobs.cancel(host) ? 1 : 0;
        }
        int total = cancelled;
        context.getSource().sendSuccess(() -> Component.literal("cancelled " + total + " ACO job(s)"), true);
        return total;
    }

    private static int cancelOne(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        IGrid grid = grid(context);
        UUID id = UuidArgument.getUuid(context, JOB);
        if (grid == null || !AcoV5.api().cancel(grid, id)) {
            return fail(context.getSource(), "no such job on that grid");
        }
        context.getSource().sendSuccess(() -> Component.literal("cancelled " + id), true);
        return 1;
    }

    /** A positive decimal integer up to {@code 10^1024}, or null. */
    public static BigInteger amount(String text) {
        if (!text.matches("[0-9]{1,1025}")) {
            return null;
        }
        BigInteger amount = new BigInteger(text);
        return amount.signum() > 0 && amount.compareTo(AcoApiVersion.MAX_AMOUNT) <= 0 ? amount : null;
    }

    private static IGrid grid(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return GridLookup.at(context.getSource().getLevel(), BlockPosArgument.getLoadedBlockPos(context, POS));
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}
