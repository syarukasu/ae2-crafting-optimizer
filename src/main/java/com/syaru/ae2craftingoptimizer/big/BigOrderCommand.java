package com.syaru.ae2craftingoptimizer.big;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEItemKey;
import com.mojang.brigadier.CommandDispatcher;
import com.syaru.ae2craftingoptimizer.api.BigOrderHolder;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.math.BigInteger;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * {@code /aco order <pos> <item> <amount>} queues a big order of any size on the idle CPU with the most
 * storage of the grid at {@code pos}; {@code /aco orders <pos>} lists the grid's big orders and
 * {@code /aco cancel <pos>} cancels them.
 */
public final class BigOrderCommand {
    private static final String POS = "pos";

    private BigOrderCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext context) {
        dispatcher.register(Commands.literal("aco").requires(source -> source.hasPermission(2))
                .then(Commands.literal("order").then(Commands.argument(POS, BlockPosArgument.blockPos())
                        .then(Commands.argument("item", ItemArgument.item(context))
                                .then(Commands.argument("amount", StringArgumentType.word())
                                        .executes(BigOrderCommand::order)))))
                .then(Commands.literal("orders").then(Commands.argument(POS, BlockPosArgument.blockPos())
                        .executes(BigOrderCommand::list)))
                .then(Commands.literal("cancel").then(Commands.argument(POS, BlockPosArgument.blockPos())
                        .executes(BigOrderCommand::cancel))));
    }

    private static int order(CommandContext<CommandSourceStack> context) {
        BigInteger amount = amount(StringArgumentType.getString(context, "amount"));
        if (amount == null) {
            return fail(context, "amount must be a positive integer");
        }
        IGrid grid = grid(context);
        if (grid == null) {
            return fail(context, "no grid at that position");
        }
        AEItemKey what = AEItemKey.of(ItemArgument.getItem(context, "item").getItem());
        BigOrderHolder holder = idleHolder(grid);
        if (holder == null || !BigOrders.submit(holder, what, amount)) {
            return fail(context, "no idle crafting CPU");
        }
        String message = "queued " + amount + " x " + what;
        context.getSource().sendSuccess(() -> Component.literal(message), true);
        return 1;
    }

    /**
     * The usable CPU with the most free storage: an AE2 CPU that is idle, or a quantum computer
     * (which runs windows next to its other jobs), without big orders yet.
     */
    private static BigOrderHolder idleHolder(IGrid grid) {
        BigOrderHolder best = null;
        long bestFree = -1;
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            BigOrderHolder holder = BigOrders.holder(cpu);
            if (usable(cpu, holder) && ((WindowHost) holder).windowFreeBytes() > bestFree) {
                best = holder;
                bestFree = ((WindowHost) holder).windowFreeBytes();
            }
        }
        return best;
    }

    private static boolean usable(ICraftingCPU cpu, BigOrderHolder holder) {
        return holder instanceof WindowHost && holder.aco$bigOrders().isEmpty()
                && (!(holder instanceof ICraftingCPU) || !cpu.isBusy());
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        IGrid grid = grid(context);
        if (grid == null) {
            return fail(context, "no grid at that position");
        }
        int count = 0;
        for (BigOrderHolder holder : holders(grid)) {
            for (BigOrder order : holder.aco$bigOrders().orders()) {
                String line = order.remaining() + " x " + order.what() + " (status " + order.status() + ", window "
                        + order.window() + ")";
                context.getSource().sendSuccess(() -> Component.literal(line), false);
                count++;
            }
        }
        int total = count;
        context.getSource().sendSuccess(() -> Component.literal(total + " big order(s)"), false);
        return total;
    }

    private static int cancel(CommandContext<CommandSourceStack> context) {
        IGrid grid = grid(context);
        if (grid == null) {
            return fail(context, "no grid at that position");
        }
        int cancelled = 0;
        for (BigOrderHolder holder : holders(grid)) {
            cancelled += BigOrders.count(holder);
            BigOrders.cancel(holder);
        }
        int total = cancelled;
        context.getSource().sendSuccess(() -> Component.literal("cancelled " + total + " big order(s)"), true);
        return total;
    }

    /** Each CPU or cluster of the grid that carries big orders, once. */
    private static ReferenceLinkedOpenHashSet<BigOrderHolder> holders(IGrid grid) {
        ReferenceLinkedOpenHashSet<BigOrderHolder> holders = new ReferenceLinkedOpenHashSet<>();
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            BigOrderHolder holder = BigOrders.holder(cpu);
            if (holder != null) {
                holders.add(holder);
            }
        }
        return holders;
    }

    static BigInteger amount(String text) {
        if (!text.matches("[0-9]{1,4000}")) {
            return null;
        }
        BigInteger amount = new BigInteger(text);
        return amount.signum() > 0 ? amount : null;
    }

    private static IGrid grid(CommandContext<CommandSourceStack> context) {
        BlockPos pos;
        try {
            pos = BlockPosArgument.getLoadedBlockPos(context, POS);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return null;
        }
        IInWorldGridNodeHost host = GridHelper.getNodeHost(context.getSource().getLevel(), pos);
        IGridNode node = host == null ? null : host.getGridNode(null);
        return node == null ? null : node.getGrid();
    }

    private static int fail(CommandContext<CommandSourceStack> context, String message) {
        context.getSource().sendFailure(Component.literal(message));
        return 0;
    }
}
